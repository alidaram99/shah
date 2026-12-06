package io.miro.shah.core.data.sync

import io.miro.shah.core.data.db.transaction
import io.miro.shah.core.chess.Pgn
import io.miro.shah.core.chess.PgnReadResult
import io.miro.shah.core.chess.Position
import io.miro.shah.core.data.Keys
import io.miro.shah.core.data.Outcomes
import io.miro.shah.core.data.Times
import io.miro.shah.core.data.db.AnalysisSource
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.GameOrigin
import io.miro.shah.core.data.db.KvEntity
import io.miro.shah.core.data.db.ProfileSnapshotEntity
import io.miro.shah.core.data.db.ShahDatabase
import io.miro.shah.core.data.db.SnapshotKind
import io.miro.shah.core.data.db.SyncMonthEntity
import io.miro.shah.core.data.importer.ImportedAnalysisVerifier
import io.miro.shah.core.data.profile.OpeningNames
import io.miro.shah.core.data.profile.OpeningStatsCache
import io.miro.shah.core.sources.chesscom.ArchiveMonth
import io.miro.shah.core.sources.chesscom.ChessComClient
import io.miro.shah.core.sources.chesscom.ChessComGame
import io.miro.shah.core.sources.chesscom.GameOutcome
import io.miro.shah.core.sources.http.SourceResult
import io.miro.shah.core.sources.http.Validators
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

data class SyncReport(
    val status: Status,
    /** Games Shah did not have. */
    val newGames: Int = 0,
    /** Known games whose Chess.com data changed (e.g. accuracies added by a Game Review). */
    val updatedGames: Int = 0,
    /** Imported chesskey games that received their PGN in this sync (joined by Chess.com uuid). */
    val joinedImports: Int = 0,
    val monthsFetched: Int = 0,
    val monthsNotModified: Int = 0,
    /** Closed months not requested at all. */
    val monthsSkipped: Int = 0,
    /** Rows ignored: variants, not the user's game, unfinished/unreadable PGN. */
    val skippedGames: Int = 0,
    val failedMonths: List<String> = emptyList(),
    val retryAtMillis: Long? = null,
    val message: String? = null,
) {
    /** [PAUSED]: the user paused Chess.com (S1); nothing was requested. */
    enum class Status { OK, NO_USERNAME, NOT_FOUND, RATE_LIMITED, FAILED, PAUSED }
}

data class SyncProgress(val monthsDone: Int, val monthsTotal: Int, val newGames: Int)

/**
 * Incremental Chess.com sync. The archive list and every month are fetched conditionally with their stored
 * ETags; a month fetched after it ended (+1 day) is *closed* and never requested again, so a normal sync costs
 * one archive request plus the current (and any still-open) month. Newest months first. Each month is written in
 * its own transaction, so an interrupted sync keeps what it got and resumes from there.
 *
 * Games are keyed `chesscom:<uuid>`, the same key as the chesskey import bundle: an imported game receives its PGN,
 * players and result here, and its pending chesskey analysis is verified (FORMAT §7.3).
 */
class ChessComSync(
    private val db: ShahDatabase,
    private val client: ChessComClient,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    @Serializable
    private data class StoredMonth(val year: Int, val month: Int, val url: String)

    private val json = Json { ignoreUnknownKeys = true }

    private companion object {
        val SYNC_LOCK = kotlinx.coroutines.sync.Mutex()
    }

    /** One sync at a time per process (the hourly worker, sync-on-open and "Sync now" can overlap). */
    suspend fun sync(username: String? = null, onProgress: (SyncProgress) -> Unit = {}): SyncReport = SYNC_LOCK.withLock { syncLocked(username, onProgress) }

    private suspend fun syncLocked(username: String?, onProgress: (SyncProgress) -> Unit): SyncReport = withContext(Dispatchers.IO) {
        // The one guard for every entry point (worker, sync on open, onboarding, pull-to-refresh, "Sync now", Settings).
        if (db.sync().get(Keys.KV_SYNC_PAUSED)?.toBooleanStrictOrNull() == true) {
            return@withContext SyncReport(SyncReport.Status.PAUSED, message = "Chess.com sync is paused")
        }
        val user = (username ?: db.sync().get(Keys.KV_USERNAME))?.let(ChessComClient::normalizeUsername)
            ?: return@withContext SyncReport(SyncReport.Status.NO_USERNAME, message = "no Chess.com username linked")
        db.sync().put(KvEntity(Keys.KV_LAST_SYNC_ATTEMPT, clock().toString()))
        val months = when (val r = archives(user)) {
            is Either.Left -> return@withContext r.value
            is Either.Right -> r.value
        }
        val stored = db.sync().months(user).associateBy { it.year * 100 + it.month }
        val todo = months.sortedDescending().filter { stored[it.year * 100 + it.month]?.closed != true }
        var fetched = 0; var notModified = 0; var newGames = 0; var updated = 0; var joined = 0; var skipped = 0
        val failed = ArrayList<String>()
        onProgress(SyncProgress(0, todo.size, 0))
        for ((i, month) in todo.withIndex()) {
            val prev = stored[month.year * 100 + month.month]
            val validators = if (prev == null) Validators.NONE else Validators(prev.etag, prev.lastModified)
            val now = clock()
            val closed = now >= monthEnd(month) + Times.DAY_MS
            when (val r = client.monthGames(user, month, validators)) {
                is SourceResult.Success -> {
                    val counts = db.transaction {
                        val c = storeMonth(user, r.value)
                        db.sync().putMonth(SyncMonthEntity(user, month.year, month.month, month.url, r.validators.etag, r.validators.lastModified, now, r.value.size, closed))
                        c
                    }
                    for (key in counts.joinedKeys) ImportedAnalysisVerifier.verifyPending(db, key)
                    fetched++; newGames += counts.new; updated += counts.updated; joined += counts.joinedKeys.size; skipped += counts.skipped
                }
                is SourceResult.NotModified -> {
                    notModified++
                    prev?.let { db.sync().putMonth(it.copy(fetchedAt = now, closed = closed)) }
                }
                is SourceResult.NotFound -> {
                    db.sync().putMonth(SyncMonthEntity(user, month.year, month.month, month.url, null, null, now, 0, closed))
                }
                is SourceResult.RateLimited -> return@withContext finish(
                    SyncReport(SyncReport.Status.RATE_LIMITED, newGames, updated, joined, fetched, notModified,
                        months.size - todo.size, skipped, failed, r.retryAtMillis, "Chess.com asked us to wait"),
                )
                is SourceResult.Unauthorized, is SourceResult.Failure -> failed += month.key
            }
            onProgress(SyncProgress(i + 1, todo.size, newGames))
        }
        val status = if (failed.isNotEmpty() && fetched + notModified == 0) SyncReport.Status.FAILED else SyncReport.Status.OK
        finish(
            SyncReport(status, newGames, updated, joined, fetched, notModified, months.size - todo.size, skipped, failed,
                message = if (failed.isEmpty()) null else "months failed: ${failed.joinToString()}"),
        )
    }

    private suspend fun finish(report: SyncReport): SyncReport {
        if (report.newGames + report.updatedGames + report.joinedImports > 0) OpeningStatsCache.rebuild(db, clock())
        if (report.status == SyncReport.Status.OK) db.sync().put(KvEntity(Keys.KV_LAST_SYNC_AT, clock().toString()))
        return report
    }

    private sealed interface Either<out L, out R> {
        data class Left<L>(val value: L) : Either<L, Nothing>
        data class Right<R>(val value: R) : Either<Nothing, R>
    }

    private suspend fun archives(user: String): Either<SyncReport, List<ArchiveMonth>> {
        val etagKey = Keys.archivesEtag(user)
        val listKey = "chesscom.archives.list.$user"
        val storedList = db.sync().get(listKey)?.let { text ->
            runCatching { json.decodeFromString(ListSerializer(StoredMonth.serializer()), text) }.getOrNull()
        }
        val etag = if (storedList != null) db.sync().get(etagKey) else null
        return when (val r = client.archives(user, Validators(etag = etag))) {
            is SourceResult.Success -> {
                db.sync().put(KvEntity(etagKey, r.validators.etag))
                db.sync().put(KvEntity(listKey, json.encodeToString(ListSerializer(StoredMonth.serializer()), r.value.map { StoredMonth(it.year, it.month, it.url) })))
                Either.Right(r.value)
            }
            is SourceResult.NotModified -> Either.Right(storedList.orEmpty().map { ArchiveMonth(it.year, it.month, it.url) })
            is SourceResult.NotFound -> Either.Left(SyncReport(SyncReport.Status.NOT_FOUND, message = "Chess.com user not found"))
            is SourceResult.RateLimited -> Either.Left(SyncReport(SyncReport.Status.RATE_LIMITED, retryAtMillis = r.retryAtMillis))
            is SourceResult.Unauthorized -> Either.Left(SyncReport(SyncReport.Status.FAILED, message = "HTTP ${r.status}"))
            is SourceResult.Failure -> Either.Left(SyncReport(SyncReport.Status.FAILED, message = r.message))
        }
    }

    private class MonthCounts(var new: Int = 0, var updated: Int = 0, var skipped: Int = 0, val joinedKeys: MutableList<String> = ArrayList())

    private suspend fun storeMonth(user: String, games: List<ChessComGame>): MonthCounts {
        val c = MonthCounts()
        val now = clock()
        for (g in games) {
            val fresh = toEntity(user, g, now)
            if (fresh == null) { c.skipped++; continue }
            val existing = db.games().get(fresh.key)
            if (existing == null) {
                db.games().insert(fresh); c.new++; continue
            }
            val merged = merge(existing, fresh)
            if (merged != existing) {
                db.games().update(merged.copy(updatedAt = now))
                if (existing.pgn == null && merged.pgn != null) c.joinedKeys += merged.key else c.updated++
            }
        }
        return c
    }

    /** Chess.com data is authoritative for Chess.com fields; Shah/chesskey accuracies and identity are kept. */
    private fun merge(e: GameEntity, f: GameEntity): GameEntity {
        val keepAcc = e.accuracySource == AnalysisSource.SHAH_ENGINE || e.accuracySource == AnalysisSource.CHESSKEY_IMPORT
        return e.copy(
            chesscomUuid = f.chesscomUuid, chesscomId = f.chesscomId ?: e.chesscomId, url = f.url ?: e.url,
            pgn = f.pgn ?: e.pgn, white = f.white, black = f.black, whiteRating = f.whiteRating, blackRating = f.blackRating,
            myColor = f.myColor, timeClass = f.timeClass, timeControl = f.timeControl, rated = f.rated,
            result = f.result, myOutcome = f.myOutcome, termination = f.termination ?: e.termination,
            startFen = f.startFen ?: e.startFen, plies = f.plies ?: e.plies, endTimeMs = f.endTimeMs ?: e.endTimeMs,
            openingName = f.openingName ?: e.openingName, eco = f.eco ?: e.eco,
            chesscomAccuracyWhite = f.chesscomAccuracyWhite, chesscomAccuracyBlack = f.chesscomAccuracyBlack,
            myAccuracy = if (keepAcc) e.myAccuracy else f.myAccuracy,
            opponentAccuracy = if (keepAcc) e.opponentAccuracy else f.opponentAccuracy,
            accuracySource = if (keepAcc) e.accuracySource else f.accuracySource,
            human = f.human ?: e.human,
        )
    }

    /** Null for rows Shah does not keep: variants, someone else's game, unknown or unfinished result, bad PGN. */
    internal fun toEntity(user: String, g: ChessComGame, now: Long): GameEntity? {
        if (!g.isStandard) return null
        val uuid = g.uuid ?: return null
        val pg = g.forPlayer(user) ?: return null
        val result = when {
            g.white.result == "win" -> "1-0"
            g.black.result == "win" -> "0-1"
            g.white.result in GameOutcome.DRAW_CODES || g.black.result in GameOutcome.DRAW_CODES -> "1/2-1/2"
            else -> return null // not finished (or unknown): never stored, never analysed
        }
        var plies: Int? = null
        var startFen: String? = null
        var eco: String? = null
        var ecoUrl: String? = g.eco
        var termination: String? = null
        if (g.pgn != null) {
            when (val parsed = Pgn.read(g.pgn!!).firstOrNull()) {
                is PgnReadResult.Ok -> {
                    val game = parsed.game
                    if (game.result.pgn != result) return null
                    plies = game.plyCount
                    startFen = game.startFen.takeIf { it != Position.START_FEN }
                    eco = game.tag("ECO")
                    ecoUrl = ecoUrl ?: game.tag("ECOUrl")
                    termination = game.termination
                }
                else -> return null
            }
        }
        val color = pg.color.name.lowercase()
        val myAcc = pg.myAccuracy
        return GameEntity(
            key = Keys.chesscomKey(uuid), chesscomUuid = uuid, chesscomId = Keys.chesscomIdFromUrl(g.url), url = g.url,
            origin = GameOrigin.CHESSCOM_SYNC, pgn = g.pgn,
            white = g.white.username, black = g.black.username, whiteRating = g.white.rating, blackRating = g.black.rating,
            myColor = color, timeClass = g.timeClassRaw, timeControl = g.timeControl, rated = g.rated,
            result = result, myOutcome = Outcomes.of(result, color), termination = termination,
            startFen = startFen, plies = plies, endTimeMs = g.endTime?.let { it * 1000 },
            openingName = OpeningNames.fromChessComUrl(ecoUrl), eco = eco,
            myAccuracy = myAcc, opponentAccuracy = if (myAcc != null) pg.opponentAccuracy else null,
            accuracySource = if (myAcc != null) "chesscom" else null,
            chesscomAccuracyWhite = g.accuracies?.white, chesscomAccuracyBlack = g.accuracies?.black,
            createdAt = now, updatedAt = now,
            human = !io.miro.shah.core.data.library.BotDetector.isBotName(if (color == "white") g.black.username else g.white.username),
        )
    }

    /** Stores the current Chess.com rating per time class as a snapshot (when it changed). */
    suspend fun refreshRatings(username: String? = null): Boolean = withContext(Dispatchers.IO) {
        val user = (username ?: db.sync().get(Keys.KV_USERNAME))?.let(ChessComClient::normalizeUsername) ?: return@withContext false
        val stats = (client.stats(user) as? SourceResult.Success)?.value ?: return@withContext false
        val now = clock()
        for ((tc, block) in stats.ratings) {
            val rating = block.last?.rating ?: continue
            val prev = db.profile().latestRating(SnapshotKind.CHESSCOM_RATING, tc.apiName)
            if (prev?.rating == rating && now - prev.takenAt < Times.DAY_MS) continue
            db.profile().insert(ProfileSnapshotEntity(kind = SnapshotKind.CHESSCOM_RATING, takenAt = now, timeClass = tc.apiName, rating = rating))
        }
        true
    }

    private fun monthEnd(m: ArchiveMonth): Long =
        LocalDate.of(m.year, m.month, 1).plusMonths(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
}

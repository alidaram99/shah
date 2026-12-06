package io.miro.shah.core.data.library

import io.miro.shah.core.chess.Game
import io.miro.shah.core.chess.Pgn
import io.miro.shah.core.chess.PgnReadResult
import io.miro.shah.core.chess.PgnRejectCode
import io.miro.shah.core.chess.Position
import io.miro.shah.core.data.Keys
import io.miro.shah.core.data.Outcomes
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.GameOrigin
import io.miro.shah.core.data.db.ImportBatchEntity
import io.miro.shah.core.data.db.ImportIssueEntity
import io.miro.shah.core.data.db.ShahDatabase
import io.miro.shah.core.data.db.transaction
import io.miro.shah.core.data.profile.OpeningNames
import io.miro.shah.core.data.profile.OpeningStatsCache
import java.io.File
import java.security.MessageDigest
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What one record of a PGN file is, before anything is stored. */
enum class PgnEntryKind {
    /** A finished standard game Shah can keep and analyse. */
    GAME,
    /** Result `*` or missing: possibly a game still being played. Refused (fair play, hard rule 2). */
    UNFINISHED,
    /** The game's link is one of the user's Chess.com games still in progress. Refused (fair play). */
    IN_PROGRESS,
    /** Chess960, crazyhouse, …: kept verbatim in the import report, not analysed. */
    VARIANT,
    /** Unreadable text, an illegal move or an impossible position. Kept verbatim in the import report. */
    UNREADABLE,
}

/** A whole file or paste, classified (shown before importing: "12 games, 1 still in progress"). */
data class PgnPreview(
    val entries: List<Entry>,
) {
    data class Entry(val index: Int, val kind: PgnEntryKind, val raw: String, val game: Game?, val detail: String?)

    val games: Int get() = entries.count { it.kind == PgnEntryKind.GAME }
    val unfinished: Int get() = entries.count { it.kind == PgnEntryKind.UNFINISHED || it.kind == PgnEntryKind.IN_PROGRESS }
    val variants: Int get() = entries.count { it.kind == PgnEntryKind.VARIANT }
    val unreadable: Int get() = entries.count { it.kind == PgnEntryKind.UNREADABLE }
    val isEmpty: Boolean get() = entries.isEmpty()
}

data class PgnImportReport(
    val status: Status,
    val added: Int = 0,
    /** Already in Shah (same moves and players, or the same Chess.com game already synced). */
    val duplicates: Int = 0,
    /** Refused: unfinished or still in progress (fair play). */
    val refusedUnfinished: Int = 0,
    /** Variants: kept verbatim in the report, not added. */
    val variants: Int = 0,
    val unreadable: Int = 0,
    val total: Int = 0,
    val encoding: PgnEncoding? = null,
    val batchId: Long? = null,
    /** Key of the first added game (to open it directly when only one game was imported). */
    val firstKey: String? = null,
    val originalSha: String? = null,
) {
    enum class Status { OK, EMPTY, TOO_LARGE }
}

/**
 * PGN import (C2 file, C3 paste, A5 shared/opened files): multi-game files up to 16 MiB with variations, comments,
 * NAGs and SetUp/FEN (all read by `:core:chess`). Every record is classified ([preview]) and then:
 * - finished standard games are added with the user's declaration of where they come from (F18), the record text
 *   exactly as written (`GameEntity.pgn`), bot detection (D6) and the owner's side when a known name plays;
 * - unfinished games and games still in progress are refused (C7) and listed, verbatim, in the report;
 * - variants and unreadable records are listed verbatim in the report (C6: nothing is lost);
 * - duplicates (same moves + players, or a Chess.com game already synced) are not added twice;
 * - the original bytes are kept once in `originals/<sha256>.pgn` (C8).
 */
class PgnImporter(
    private val db: ShahDatabase,
    private val originalsDir: () -> File?,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** Classifies [text] (see [PgnClassifier]). */
    fun preview(text: String, ongoingLinks: Set<String> = emptySet()): PgnPreview = PgnClassifier.preview(text, ongoingLinks)

    /**
     * Imports [text] (already decoded from [bytes] with [encoding]; for a paste, [bytes] is null and the UTF-8 of
     * [text] is kept as the original). [declared] is a [DeclaredSource] value; [ownerNames] are the user's known
     * handles (linked Chess.com name, chesskey owner), compared without case.
     */
    suspend fun import(
        text: String,
        bytes: ByteArray?,
        encoding: PgnEncoding?,
        origin: String,
        sourceName: String?,
        declared: String,
        ownerNames: Set<String> = emptySet(),
        ongoingLinks: Set<String> = emptySet(),
    ): PgnImportReport = withContext(Dispatchers.IO) {
        require(origin in GameOrigin.PGN_IMPORTS) { "origin must be a PGN import" }
        require(declared in DeclaredSource.all) { "unknown declaration '$declared'" }
        val original = bytes ?: text.toByteArray(Charsets.UTF_8)
        if (original.size > PgnDecoder.MAX_BYTES || text.length > PgnDecoder.MAX_BYTES) return@withContext PgnImportReport(PgnImportReport.Status.TOO_LARGE, encoding = encoding)
        val preview = preview(text, ongoingLinks)
        if (preview.isEmpty) return@withContext PgnImportReport(PgnImportReport.Status.EMPTY, encoding = encoding)

        val sha = sha256(original)
        keepOriginal(sha, original)
        val owners = ownerNames.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        val started = clock()
        val batchId = db.imports().insertBatch(
            ImportBatchEntity(
                startedAt = started, finishedAt = null, fileName = sourceName, formatVersion = null, bundleCreatedAt = null,
                status = "running", imported = 0, updated = 0, skipped = 0, failed = 0, pendingPgn = 0, message = null,
                kind = origin, encoding = encoding?.charsetName, originalSha = sha, declaredSource = declared,
            ),
        )
        var added = 0; var duplicates = 0; var firstKey: String? = null
        val issues = ArrayList<ImportIssueEntity>()
        for (chunk in preview.entries.chunked(CHUNK)) {
            db.transaction {
                for (e in chunk) {
                    when (e.kind) {
                        PgnEntryKind.GAME -> {
                            val game = e.game!!
                            val entity = toEntity(game, e.raw, origin, sourceName, declared, owners, batchId, sha, clock())
                            val dupe = db.games().get(entity.key) ?: entity.chesscomId?.let { db.games().byChesscomId(it) }
                            if (dupe != null) {
                                duplicates++
                                issues += ImportIssueEntity(batchId = batchId, gameKey = dupe.key, kind = "duplicate", reason = label(game))
                            } else {
                                db.games().insert(entity)
                                added++
                                if (firstKey == null) firstKey = entity.key
                            }
                        }
                        PgnEntryKind.UNFINISHED -> issues += issue(batchId, "unfinished", e)
                        PgnEntryKind.IN_PROGRESS -> issues += issue(batchId, "in-progress", e)
                        PgnEntryKind.VARIANT -> issues += issue(batchId, "variant", e)
                        PgnEntryKind.UNREADABLE -> issues += issue(batchId, "unreadable", e)
                    }
                }
            }
        }
        val report = PgnImportReport(
            status = PgnImportReport.Status.OK, added = added, duplicates = duplicates,
            refusedUnfinished = preview.unfinished, variants = preview.variants, unreadable = preview.unreadable,
            total = preview.entries.size, encoding = encoding, batchId = batchId, firstKey = firstKey, originalSha = sha,
        )
        db.transaction {
            if (issues.isNotEmpty()) db.imports().insertIssues(issues)
            db.imports().batch(batchId)?.let {
                db.imports().updateBatch(
                    it.copy(
                        finishedAt = clock(), status = "ok", imported = added, skipped = duplicates,
                        failed = preview.unfinished + preview.variants + preview.unreadable,
                        message = "games=${preview.entries.size}",
                    ),
                )
            }
        }
        if (added > 0) OpeningStatsCache.rebuild(db, clock())
        report
    }

    private fun issue(batchId: Long, kind: String, e: PgnPreview.Entry) = ImportIssueEntity(
        batchId = batchId, gameKey = null, kind = kind, reason = "game ${e.index + 1}: ${e.detail ?: kind}", rawPgn = e.raw,
    )

    private fun keepOriginal(sha: String, bytes: ByteArray) {
        val dir = originalsDir() ?: return
        runCatching {
            dir.mkdirs()
            val f = File(dir, "$sha.pgn")
            if (!f.exists()) {
                val tmp = File(dir, "$sha.pgn.tmp")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(f)) tmp.delete()
            }
        }
    }

    companion object {
        private const val CHUNK = 200
        private val DATE = DateTimeFormatter.ofPattern("yyyy.MM.dd")

        fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        /** Same moves from the same position, same result and players = the same game. */
        fun keyOf(game: Game): String {
            val identity = listOf(game.startFen, game.uciMoves.joinToString(" "), game.result.pgn,
                game.white.orEmpty().trim().lowercase(), game.black.orEmpty().trim().lowercase(), game.date.orEmpty())
                .joinToString("|")
            return "pgn:" + sha256(identity.toByteArray(Charsets.UTF_8)).take(24)
        }

        fun linkOf(game: Game): String? =
            listOfNotNull(game.tag("Link"), game.tag("Site"), game.tag("GameURL")).map { it.trim() }
                .firstOrNull { it.startsWith("http://") || it.startsWith("https://") }

        /** "1. White – Black" for the report. */
        fun label(game: Game): String = "${game.white ?: "?"} – ${game.black ?: "?"}"

        /** Date (+ time) tags → epoch ms (UTC); "????.??.??" → null. */
        fun endTime(game: Game): Long? {
            val dateText = game.tag("EndDate") ?: game.tag("UTCDate") ?: game.tag("Date") ?: return null
            val date = runCatching { LocalDate.parse(dateText.trim(), DATE) }.getOrNull() ?: return null
            val timeText = game.tag("EndTime") ?: game.tag("UTCTime")
            val time = timeText?.let { t -> runCatching { LocalTime.parse(t.trim().take(8)) }.getOrNull() } ?: LocalTime.NOON
            return date.atTime(time).toInstant(ZoneOffset.UTC).toEpochMilli()
        }

        internal fun toEntity(
            game: Game, raw: String, origin: String, sourceName: String?, declared: String,
            owners: Set<String>, batchId: Long?, sha: String?, now: Long,
        ): GameEntity {
            val white = game.white?.trim()?.takeIf { it.isNotEmpty() && it != "?" }
            val black = game.black?.trim()?.takeIf { it.isNotEmpty() && it != "?" }
            val myColor = when {
                white != null && white.lowercase() in owners -> "white"
                black != null && black.lowercase() in owners -> "black"
                else -> null
            }
            val opponent = when (myColor) { "white" -> black; "black" -> white; else -> null }
            val bot = if (myColor != null) {
                val title = game.tag(if (myColor == "white") "BlackTitle" else "WhiteTitle")
                val type = game.tag(if (myColor == "white") "BlackType" else "WhiteType")
                BotDetector.isBotName(opponent) || title.equals("BOT", true) || type.equals("program", true)
            } else BotDetector.isBotGame(white, black, game::tag)
            val link = linkOf(game)
            val chesscomId = link?.takeIf { "chess.com/" in it }?.let(Keys::chesscomIdFromUrl)
            return GameEntity(
                key = keyOf(game), chesscomId = chesscomId, url = link, origin = origin, pgn = raw,
                white = white, black = black, whiteRating = game.whiteElo, blackRating = game.blackElo,
                myColor = myColor, timeClass = TimeClasses.of(game.tag("TimeControl")), timeControl = game.tag("TimeControl"),
                rated = null, result = game.result.pgn, myOutcome = Outcomes.of(game.result.pgn, myColor),
                termination = game.termination, startFen = game.startFen.takeIf { it != Position.START_FEN },
                plies = game.plyCount, endTimeMs = endTime(game),
                openingName = game.tag("Opening")?.takeIf { it.isNotBlank() && it != "?" } ?: OpeningNames.fromChessComUrl(game.tag("ECOUrl")),
                eco = game.tag("ECO")?.takeIf { it.isNotBlank() && it != "?" },
                createdAt = now, updatedAt = now,
                human = !bot, declaredSource = declared, sourceName = sourceName, importBatchId = batchId, originalSha = sha,
            )
        }
    }
}

/**
 * Pure classification of PGN text into games, unfinished/in-progress games (refused, fair play), variants and
 * unreadable records. [ongoingLinks]: URLs of the user's Chess.com games still being played (lower case).
 */
object PgnClassifier {
    fun preview(text: String, ongoingLinks: Set<String> = emptySet()): PgnPreview {
        if (text.length > PgnDecoder.MAX_BYTES) return PgnPreview(emptyList())
        val records = Pgn.read(text, allowUnfinished = false)
        return PgnPreview(records.map { r ->
            when (r) {
                is PgnReadResult.Ok -> {
                    val link = PgnImporter.linkOf(r.game)?.lowercase()?.trimEnd('/')
                    if (link != null && ongoingLinks.any { it.trimEnd('/') == link }) PgnPreview.Entry(r.index, PgnEntryKind.IN_PROGRESS, r.raw, null, link)
                    else PgnPreview.Entry(r.index, PgnEntryKind.GAME, r.raw, r.game, null)
                }
                is PgnReadResult.Failed -> PgnPreview.Entry(
                    r.index,
                    when (r.code) {
                        PgnRejectCode.UNFINISHED -> PgnEntryKind.UNFINISHED
                        PgnRejectCode.UNSUPPORTED_VARIANT -> PgnEntryKind.VARIANT
                        else -> PgnEntryKind.UNREADABLE
                    },
                    r.raw, null, "${r.code}: ${r.detail}".take(300),
                )
            }
        })
    }
}

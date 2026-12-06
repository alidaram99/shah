package io.miro.shah.core.data.importer

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import io.miro.shah.core.data.analysis.EvidenceRank
import io.miro.shah.core.data.db.transaction
import io.miro.shah.core.data.Keys
import io.miro.shah.core.data.Outcomes
import io.miro.shah.core.data.Times
import io.miro.shah.core.data.db.AnalysisEntity
import io.miro.shah.core.data.db.AnalysisSource
import io.miro.shah.core.data.db.AnalysisStatus
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.GameOrigin
import io.miro.shah.core.data.db.ImportBatchEntity
import io.miro.shah.core.data.db.ImportIssueEntity
import io.miro.shah.core.data.db.KvEntity
import io.miro.shah.core.data.db.MomentEntity
import io.miro.shah.core.data.db.MoveEntity
import io.miro.shah.core.data.db.ProfileSnapshotEntity
import io.miro.shah.core.data.db.ShahDatabase
import io.miro.shah.core.data.db.SnapshotKind
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Outcome of one import. Counts are per game entry of the bundle. */
data class ImportReport(
    val status: Status,
    /** Games that were new to Shah. */
    val imported: Int = 0,
    /** Games already present that gained data (new chesskey evidence, PGN, players…). */
    val updated: Int = 0,
    /** Games already present with the same evidence: nothing to do (re-import). */
    val skipped: Int = 0,
    /** Entries that could not be read; see [issues]. */
    val failed: Int = 0,
    /** Games whose chesskey analysis waits for the PGN from Chess.com sync. */
    val pendingPgn: Int = 0,
    /** Games with a usable (verified) chesskey analysis after this import. */
    val withAnalysis: Int = 0,
    /** Imported analyses that did not match the game's PGN (game kept, analysis not shown). */
    val rejectedAnalyses: Int = 0,
    val totalInBundle: Int? = null,
    val formatVersion: Int? = null,
    val owner: String? = null,
    val message: String? = null,
    val issues: List<Issue> = emptyList(),
    val batchId: Long? = null,
) {
    enum class Status {
        OK,
        /** Not gzip/JSON, or not a `shah.chesskey-import` bundle ("This file isn't a chesskey export"). */
        NOT_A_BUNDLE,
        /** A `formatVersion` this build cannot read ("We can't read this chesskey version yet"). */
        UNSUPPORTED_VERSION,
        /** The bundle contradicts itself (e.g. `stats.games` ≠ number of games): nothing was written. */
        INCONSISTENT,
        /** I/O or database failure: nothing was written. */
        ERROR,
    }

    data class Issue(val gameKey: String?, val kind: String, val reason: String)

    val ok: Boolean get() = status == Status.OK
}

data class ImportProgress(val done: Int, val total: Int?)

/**
 * Imports a `shah.chesskey-import` v1 bundle (docs/import/FORMAT.md §7). One transaction: a whole-file problem
 * (not a bundle, unknown version, inconsistent counts, I/O) writes nothing; a bad game entry is skipped and reported.
 *
 * Idempotent: games are upserted by `key`; an analysis with the same `(key, evidenceKey)` is a no-op, a different
 * evidenceKey replaces the earlier *chesskey-imported* analysis only. Shah's own analyses are never touched, and
 * chesskey labels are stored as-is with `source = chesskey-import` and full engine provenance.
 * The bundle is read as a stream and never copied (no staging file to delete).
 */
class BundleImporter(
    private val db: ShahDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    companion object {
        const val FORMAT = "shah.chesskey-import"
        const val SUPPORTED_VERSION = 1
        private const val PROGRESS_EVERY = 10
    }

    private class Abort(val status: ImportReport.Status, message: String, val formatVersion: Int? = null) : Exception(message)

    suspend fun importFile(file: File, onProgress: (ImportProgress) -> Unit = {}): ImportReport =
        withContext(Dispatchers.IO) { file.inputStream().use { import(it, file.name, onProgress) } }

    /** A bundle picked with the Storage Access Framework (`ACTION_OPEN_DOCUMENT`). */
    suspend fun importUri(context: Context, uri: Uri, onProgress: (ImportProgress) -> Unit = {}): ImportReport =
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val name = runCatching {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull()
            val input = try {
                resolver.openInputStream(uri)
            } catch (e: Exception) {
                return@withContext ImportReport(ImportReport.Status.ERROR, message = "cannot open file: ${e.message}")
            } ?: return@withContext ImportReport(ImportReport.Status.ERROR, message = "cannot open file")
            input.use { import(it, name, onProgress) }
        }

    /** A bundle shipped as an app asset (tests, demo data). */
    suspend fun importAsset(context: Context, path: String, onProgress: (ImportProgress) -> Unit = {}): ImportReport =
        withContext(Dispatchers.IO) { context.assets.open(path).use { import(it, path.substringAfterLast('/'), onProgress) } }

    suspend fun import(input: InputStream, fileName: String?, onProgress: (ImportProgress) -> Unit = {}): ImportReport =
        withContext(Dispatchers.IO) {
            val started = clock()
            val report = try {
                db.transaction { run(input, onProgress) }
            } catch (a: Abort) {
                ImportReport(a.status, message = a.message, formatVersion = a.formatVersion)
            } catch (e: BundleReader.FormatException) {
                ImportReport(ImportReport.Status.NOT_A_BUNDLE, message = "not valid JSON: ${e.message}")
            } catch (e: IOException) {
                ImportReport(ImportReport.Status.NOT_A_BUNDLE, message = "unreadable file: ${e.message}")
            }
            val batchId = db.imports().insertBatch(
                ImportBatchEntity(
                    startedAt = started, finishedAt = clock(), fileName = fileName, formatVersion = report.formatVersion,
                    bundleCreatedAt = null, status = if (report.ok) "ok" else "failed",
                    imported = report.imported, updated = report.updated, skipped = report.skipped,
                    failed = report.failed, pendingPgn = report.pendingPgn, message = report.message ?: report.status.name,
                    kind = "bundle",
                ),
            )
            if (report.issues.isNotEmpty()) {
                db.imports().insertIssues(report.issues.map { ImportIssueEntity(batchId = batchId, gameKey = it.gameKey, kind = it.kind, reason = it.reason) })
            }
            report.copy(batchId = batchId)
        }

    private suspend fun run(input: InputStream, onProgress: (ImportProgress) -> Unit): ImportReport {
        val reader = BundleReader(BundleReader.open(input))
        val early = decodeHeader(reader.begin())
        if (early.format != FORMAT) throw Abort(ImportReport.Status.NOT_A_BUNDLE, "format is '${early.format}', expected '$FORMAT'")
        if (early.formatVersion != SUPPORTED_VERSION) {
            throw Abort(ImportReport.Status.UNSUPPORTED_VERSION, "formatVersion ${early.formatVersion} (supported: $SUPPORTED_VERSION)", early.formatVersion)
        }
        val total = early.stats?.games
        val sourceKinds = early.sources.associate { it.id to it.kind }
        val counts = Counts()
        var index = 0
        onProgress(ImportProgress(0, total))
        while (true) {
            val raw = reader.nextGame() ?: break
            val dto = try {
                BundleJson.decodeFromString(GameDto.serializer(), raw)
            } catch (e: SerializationException) {
                counts.fail(null, "entry ${index + 1}: unreadable (${e.message?.take(120)})")
                null
            } catch (e: IllegalArgumentException) {
                counts.fail(null, "entry ${index + 1}: unreadable (${e.message?.take(120)})")
                null
            }
            if (dto != null) importGame(dto, early, sourceKinds, counts)
            index++
            if (index % PROGRESS_EVERY == 0) onProgress(ImportProgress(index, total))
        }
        val header = decodeHeader(reader.finish())
        val declared = header.stats?.games
        if (declared != null && declared != index) {
            throw Abort(ImportReport.Status.INCONSISTENT, "stats.games = $declared but the bundle holds $index games", SUPPORTED_VERSION)
        }
        storeOwnerAndProfile(header)
        onProgress(ImportProgress(index, total ?: index))
        return ImportReport(
            status = ImportReport.Status.OK,
            imported = counts.imported, updated = counts.updated, skipped = counts.skipped, failed = counts.failed,
            pendingPgn = counts.pending, withAnalysis = counts.ready, rejectedAnalyses = counts.rejected,
            totalInBundle = index, formatVersion = SUPPORTED_VERSION, owner = header.owner?.username,
            issues = counts.issues,
        )
    }

    private class Counts {
        var imported = 0; var updated = 0; var skipped = 0; var failed = 0
        var pending = 0; var ready = 0; var rejected = 0
        val issues = ArrayList<ImportReport.Issue>()
        fun fail(key: String?, reason: String) { failed++; issues += ImportReport.Issue(key, "failed", reason) }
    }

    private fun decodeHeader(map: Map<String, String>): BundleHeader {
        val text = map.entries.joinToString(",", "{", "}") { (k, v) -> JsonPrimitive(k).toString() + ":" + v }
        return try {
            BundleJson.decodeFromString(BundleHeader.serializer(), text)
        } catch (e: SerializationException) {
            throw Abort(ImportReport.Status.NOT_A_BUNDLE, "header unreadable: ${e.message?.take(200)}")
        } catch (e: IllegalArgumentException) {
            throw Abort(ImportReport.Status.NOT_A_BUNDLE, "header unreadable: ${e.message?.take(200)}")
        }
    }

    private suspend fun importGame(dto: GameDto, header: BundleHeader, sourceKinds: Map<String, String?>, counts: Counts) {
        val key = dto.key?.trim()
        if (key.isNullOrEmpty() || !(key.startsWith("chesscom:") || key.startsWith("chesskey:"))) {
            counts.fail(key, "missing or unknown game key"); return
        }
        val uuid = dto.chesscom?.uuid ?: key.takeIf { it.startsWith("chesscom:") }?.removePrefix("chesscom:")
        if (dto.ownerColor != null && dto.ownerColor != "white" && dto.ownerColor != "black") {
            counts.fail(key, "ownerColor '${dto.ownerColor}'"); return
        }
        // Build everything first so a bad entry writes nothing.
        val now = clock()
        val existing = db.games().get(key) ?: uuid?.let { db.games().getByUuid(it) }
        val prepared = try {
            dto.analysis?.let { prepareAnalysis(it, dto, key, header, sourceKinds) }
        } catch (e: InvalidEntry) {
            counts.fail(key, e.message ?: "invalid analysis"); return
        }
        val merged = mergeGame(existing, dto, key, uuid, prepared, now)
        val gameChanged = existing == null || merged != existing
        if (existing == null) db.games().insert(merged) else if (gameChanged) db.games().update(merged)

        var analysisChanged = false
        var status: String? = null
        if (prepared != null) {
            val previous = db.analyses().get(merged.key, AnalysisSource.CHESSKEY_IMPORT)
            if (previous != null && previous.evidenceKey == prepared.analysis.evidenceKey) {
                status = previous.status
                if (status == AnalysisStatus.PENDING_PGN && merged.pgn != null) {
                    status = ImportedAnalysisVerifier.verifyPending(db, merged.key)
                    analysisChanged = true
                }
            } else {
                val moves0 = prepared.moves
                val verdict = if (merged.pgn == null) null else ImportedAnalysisVerifier.check(merged, prepared.analysis, moves0)
                val candidateStatus = when {
                    merged.pgn == null -> AnalysisStatus.PENDING_PGN
                    verdict == null -> AnalysisStatus.READY
                    else -> AnalysisStatus.REJECTED
                }
                // E8: a newer export that is weaker (shallower pass, fewer labelled moves, unusable) never replaces
                // what is stored; the stored review stays and the report says why.
                if (previous != null) {
                    val stored = EvidenceRank.of(previous, db.analyses().moves(previous.id).count { it.classification != null }, merged.plies)
                    val incoming = EvidenceRank.of(prepared.analysis.copy(status = candidateStatus), moves0.count { it.classification != null }, merged.plies)
                    if (!EvidenceRank.mayReplace(stored, incoming)) {
                        counts.issues += ImportReport.Issue(merged.key, "kept-stronger", "kept the stronger analysis already stored")
                        when (previous.status) {
                            AnalysisStatus.PENDING_PGN -> counts.pending++
                            AnalysisStatus.READY -> counts.ready++
                            AnalysisStatus.REJECTED -> counts.rejected++
                        }
                        if (existing == null) counts.imported++ else if (gameChanged) counts.updated++ else counts.skipped++
                        return
                    }
                    db.analyses().delete(previous.id)
                }
                status = candidateStatus
                val id = db.analyses().insert(prepared.analysis.copy(gameKey = merged.key, status = status, statusReason = verdict))
                db.analyses().insertMoves(moves0.map { it.copy(analysisId = id, gameKey = merged.key) })
                db.analyses().insertMoments(prepared.moments.map { it.copy(analysisId = id, gameKey = merged.key) })
                analysisChanged = true
                if (verdict != null) counts.issues += ImportReport.Issue(merged.key, "rejected-analysis", verdict)
            }
        }
        when (status) {
            AnalysisStatus.PENDING_PGN -> counts.pending++
            AnalysisStatus.READY -> counts.ready++
            AnalysisStatus.REJECTED -> counts.rejected++
        }
        when {
            existing == null -> counts.imported++
            gameChanged || analysisChanged -> counts.updated++
            else -> { counts.skipped++ }
        }
    }

    private class InvalidEntry(message: String) : Exception(message)

    private class Prepared(val analysis: AnalysisEntity, val moves: List<MoveEntity>, val moments: List<MomentEntity>)

    private fun prepareAnalysis(a: AnalysisDto, game: GameDto, key: String, header: BundleHeader, sourceKinds: Map<String, String?>): Prepared {
        val level = a.level
        if (level != "full" && level != "classifications") throw InvalidEntry("analysis level '$level'")
        val evidence = a.evidenceKey ?: throw InvalidEntry("analysis without evidenceKey")
        val engine = a.engineRef?.let { header.engines[it] ?: throw InvalidEntry("unknown engineRef '$it'") }
        val now = clock()
        val analysis = AnalysisEntity(
            gameKey = key, source = AnalysisSource.CHESSKEY_IMPORT, level = level, status = AnalysisStatus.PENDING_PGN,
            engineId = engine?.engineId, engineName = engine?.name, engineVersion = engine?.version, engineDevice = engine?.device,
            nodesPerPosition = engine?.nodesPerPosition, engineQuality = engine?.quality, multiPv = engine?.multipv,
            pass = a.pass, classifier = a.classifier, accuracyVersion = a.accuracyVersion, knowledgeVersion = a.knowledgeVersion,
            evidenceKey = evidence, publishedAtMs = Times.parseIso(a.publishedAt),
            sourceKinds = game.sourceIds.mapNotNull { sourceKinds[it] }.distinct().joinToString(",").ifEmpty { null },
            accuracyWhite = a.accuracy?.white, accuracyBlack = a.accuracy?.black, accuracyOwner = a.accuracy?.owner,
            phaseAccuracyJson = a.phaseAccuracy?.toString(),
            winGraphJson = a.winGraph?.let { g -> g.joinToString(",", "[", "]") { it?.toString() ?: "null" } },
            ownerFindingsJson = a.ownerFindings.takeIf { it.isNotEmpty() }?.let { BundleJson.encodeToString(JsonObject.serializer(), JsonObject(it.mapValues { (_, v) -> JsonPrimitive(v) })) },
            createdAt = now,
        )
        val standardStart = game.startFen == null || game.startFen.startsWith("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w")
        val seen = HashSet<Int>()
        val moves = a.moves.map { m ->
            if (m.ply < 1) throw InvalidEntry("move ply ${m.ply}")
            if (!seen.add(m.ply)) throw InvalidEntry("duplicate ply ${m.ply}")
            if (m.classification != null && m.classification !in CHESSKEY_CLASSES) throw InvalidEntry("ply ${m.ply}: classification '${m.classification}'")
            if (m.state != null && m.state !in CHESSKEY_STATES) throw InvalidEntry("ply ${m.ply}: state '${m.state}'")
            val side = m.side ?: if (standardStart) (if (m.ply % 2 == 1) "white" else "black") else throw InvalidEntry("ply ${m.ply}: side unknown")
            if (side != "white" && side != "black") throw InvalidEntry("ply ${m.ply}: side '$side'")
            if (m.owner && game.ownerColor != null && side != game.ownerColor) throw InvalidEntry("ply ${m.ply}: owner move by $side but owner is ${game.ownerColor}")
            val best = m.lines.sortedBy { it.rank ?: Int.MAX_VALUE }.firstOrNull()
            MoveEntity(
                analysisId = 0, ply = m.ply, gameKey = key, source = AnalysisSource.CHESSKEY_IMPORT, side = side, owner = m.owner,
                uci = m.uci, san = m.san, fenBefore = m.fenBefore, classification = m.classification, state = m.state,
                previousClassification = m.previousClassification,
                evalBeforeCp = m.evalBefore?.cp, evalBeforeMate = m.evalBefore?.mate,
                evalAfterCp = m.evalAfter?.cp, evalAfterMate = m.evalAfter?.mate,
                winBefore = m.winBefore, winAfter = m.winAfter, loss = m.loss, accuracy = m.accuracy,
                bestUci = m.bestUci ?: best?.pv?.firstOrNull(), pv = best?.pv?.takeIf { it.isNotEmpty() }?.joinToString(" "),
                linesJson = m.lines.takeIf { it.isNotEmpty() }?.let { BundleJson.encodeToString(ListSerializer(LineDto.serializer()), it) },
                playedRank = m.playedRank, depth = m.depth, phase = m.phase?.uppercase(),
                themes = m.themes.takeIf { it.isNotEmpty() }?.joinToString(" "), opening = m.opening,
                clockMsAfter = m.clockMsAfter, spentMs = m.spentMs,
            )
        }
        val byPly = moves.associateBy { it.ply }
        val moments = a.moments.map { mo ->
            val mv = byPly[mo.ply]
            MomentEntity(
                analysisId = 0, gameKey = key, source = AnalysisSource.CHESSKEY_IMPORT, ply = mo.ply,
                side = mv?.side ?: if (standardStart) (if (mo.ply % 2 == 1) "white" else "black") else null,
                kind = mo.kind ?: "unknown", origin = mo.source, moveClass = mo.classification ?: mv?.classification,
                loss = mv?.loss, explained = false, themes = mo.theme ?: mv?.themes,
                fen = mo.fen ?: mv?.fenBefore, playedUci = mo.playedUci ?: mv?.uci,
                bestUci = mo.solutions.firstOrNull() ?: mv?.bestUci,
                solutions = mo.solutions.takeIf { it.isNotEmpty() }?.joinToString(" "),
                line = mo.line.takeIf { it.isNotEmpty() }?.joinToString(" ") ?: mv?.pv,
            )
        }
        return Prepared(analysis, moves, moments)
    }

    /** Chess.com-synced values win; the bundle fills what is missing and always updates chesskey identity. */
    private fun mergeGame(existing: GameEntity?, d: GameDto, key: String, uuid: String?, prepared: Prepared?, now: Long): GameEntity {
        val result = d.result?.takeIf { it == "1-0" || it == "0-1" || it == "1/2-1/2" }
        val ownerAcc = prepared?.analysis?.accuracyOwner
        val oppAcc = when (d.ownerColor) {
            "white" -> prepared?.analysis?.accuracyBlack
            "black" -> prepared?.analysis?.accuracyWhite
            else -> null
        }
        val opening = prepared?.moves?.lastOrNull { it.opening != null && it.phase == "OPENING" }?.opening
            ?: prepared?.moves?.firstOrNull { it.opening != null }?.opening
        val base = existing ?: GameEntity(key = key, origin = GameOrigin.CHESSKEY_IMPORT, createdAt = now, updatedAt = now)
        val keepAccuracy = base.accuracySource == AnalysisSource.SHAH_ENGINE && base.myAccuracy != null
        val color = base.myColor ?: d.ownerColor
        val res = base.result ?: result
        val merged = base.copy(
            chesscomUuid = base.chesscomUuid ?: uuid,
            chesscomId = base.chesscomId ?: d.chesscom?.numericId ?: Keys.chesscomIdFromUrl(d.chesscom?.url),
            url = base.url ?: d.chesscom?.url,
            chesskeyGameId = d.chesskey?.gameId ?: base.chesskeyGameId,
            chesskeyRevision = d.chesskey?.revision ?: base.chesskeyRevision,
            pgn = base.pgn ?: d.pgn,
            white = base.white ?: d.white?.name,
            black = base.black ?: d.black?.name,
            whiteRating = base.whiteRating ?: d.white?.rating,
            blackRating = base.blackRating ?: d.black?.rating,
            myColor = color,
            timeClass = base.timeClass ?: d.timeClass,
            timeControl = base.timeControl ?: d.timeControl,
            rated = base.rated ?: d.rated,
            result = res,
            myOutcome = base.myOutcome ?: Outcomes.of(res, color),
            termination = base.termination ?: d.termination,
            startFen = base.startFen ?: d.startFen,
            plies = base.plies ?: d.plies,
            endTimeMs = base.endTimeMs ?: d.endTimeMs ?: Times.parseIso(d.endTime),
            openingName = base.openingName ?: opening,
            myAccuracy = if (keepAccuracy || ownerAcc == null) base.myAccuracy else ownerAcc,
            opponentAccuracy = if (keepAccuracy || ownerAcc == null) base.opponentAccuracy else oppAcc,
            accuracySource = if (keepAccuracy || ownerAcc == null) base.accuracySource else AnalysisSource.CHESSKEY_IMPORT,
        )
        return if (existing != null && merged == existing) existing else merged.copy(updatedAt = now)
    }

    private suspend fun storeOwnerAndProfile(header: BundleHeader) {
        val owner = header.owner
        if (owner?.platform == "chess.com" && !owner.username.isNullOrBlank()) {
            db.sync().put(KvEntity(Keys.KV_IMPORT_OWNER, owner.username))
            if (db.sync().get(Keys.KV_USERNAME) == null) db.sync().put(KvEntity(Keys.KV_USERNAME, owner.username.lowercase()))
        }
        val stats = header.profile?.get("chesskeyStatistics") ?: return
        val payload = stats.toString()
        val latest = db.profile().latest(SnapshotKind.CHESSKEY_STATISTICS)
        if (latest?.payloadJson != payload) {
            db.profile().insert(ProfileSnapshotEntity(kind = SnapshotKind.CHESSKEY_STATISTICS, takenAt = clock(), payloadJson = payload))
        }
    }
}

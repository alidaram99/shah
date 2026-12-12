package io.miro.shah.core.data.learning

import io.miro.shah.core.data.Keys
import io.miro.shah.core.data.db.CardKind
import io.miro.shah.core.data.db.CardState
import io.miro.shah.core.data.db.DailySessionEntity
import io.miro.shah.core.data.db.FactProvenance
import io.miro.shah.core.data.db.KvEntity
import io.miro.shah.core.data.db.PatternTrend
import io.miro.shah.core.data.db.PlayerFactEntity
import io.miro.shah.core.data.db.PlayerPatternEntity
import io.miro.shah.core.data.db.Rating
import io.miro.shah.core.data.db.RecurrenceEventEntity
import io.miro.shah.core.data.db.RecurrenceOutcome
import io.miro.shah.core.data.db.ReviewCardEntity
import io.miro.shah.core.data.db.ReviewLogEntity
import io.miro.shah.core.data.db.ReviewSource
import io.miro.shah.core.data.db.SessionStepEntity
import io.miro.shah.core.data.db.SessionStepKind
import io.miro.shah.core.data.db.ShahDatabase
import io.miro.shah.core.data.db.StepStatus
import io.miro.shah.core.data.db.transaction
import io.miro.shah.core.data.profile.ProfileAggregates
import java.io.InputStream
import java.io.OutputStream
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/*
 * Learning-history backup, format "shah.learning/v1" (JSON, UTF-8). Holds only the v3 learning tables and the two
 * learning settings — no games, no PGN, no usernames. Rows refer to each other by stable keys (card = kind + refKey,
 * game = game key), never by database ids, so a file restores into any install.
 */

@Serializable
data class LearningBackupFile(
    val schema: String = LearningBackup.SCHEMA,
    val exportedAt: Long,
    /** Shah's version name, informative only. */
    val app: String? = null,
    val settings: Settings = Settings(),
    val cards: List<Card> = emptyList(),
    val logs: List<Log> = emptyList(),
    val patterns: List<Pattern> = emptyList(),
    val facts: List<Fact> = emptyList(),
    val recurrences: List<Recurrence> = emptyList(),
    val sessions: List<Session> = emptyList(),
    /** Patterns the user hid (M3). Added with the memory UI; older files simply do not have it. */
    val hiddenPatterns: List<String> = emptyList(),
    /** Course lesson progress. Added with the lesson player; older files do not have it and older builds ignore it. */
    val lessons: List<LessonProgress> = emptyList(),
    /** Saved opening repertoire lines and recall schedule. Older files omit this field and default to empty. */
    val repertoire: List<RepertoireLine> = emptyList(),
    /** Nemesis 3-seal progression records (`nemesis.seals.v1`). Older files omit this field and default to empty. */
    val nemeses: List<NemesisSealRecord> = emptyList(),
    /** Historic & Master Games learning preferences and progress (`master_games.v1`). Older files omit this field. */
    val masterGames: MasterGamesBackup? = null,
) {
    /** [goalMinutes] is legacy (v0.2 daily session): older files may carry it; it is never written or restored. */
    @Serializable data class Settings(val retention: Double? = null, val goalMinutes: Int? = null)

    @Serializable data class Card(
        val kind: String, val refKey: String, val patternKey: String? = null, val gameKey: String? = null, val ply: Int? = null,
        val due: Long, val stability: Double, val difficulty: Double, val reps: Int, val lapses: Int, val lastReview: Long? = null,
        val state: String, val suspended: Boolean = false, val createdAt: Long, val updatedAt: Long,
    )

    @Serializable data class Log(
        val cardKind: String, val cardRef: String, val rating: String, val state: String, val elapsedDays: Int, val scheduledDays: Int,
        val stability: Double, val difficulty: Double, val previousDue: Long? = null, val reviewedAt: Long, val source: String,
        val gameKey: String? = null,
    )

    @Serializable data class Pattern(
        val patternKey: String, val occurrences: Int, val games: Int, val firstSeen: Long? = null, val lastSeen: Long? = null,
        val lastGame: String? = null, val trend: String, val recentRate: Double, val previousRate: Double,
        val trainedSince: Long? = null, val lastRepeatedAt: Long? = null, val cleanGames: Int = 0, val masteredAt: Long? = null,
        val updatedAt: Long,
    )

    @Serializable data class Fact(val key: String, val value: String, val provenance: String, val confidence: Double, val sourceGames: String? = null, val updatedAt: Long)

    @Serializable data class Recurrence(
        val patternKey: String, val gameKey: String, val ply: Int? = null, val outcome: String, val repeatedCount: Int = 0,
        val avoidedCount: Int = 0, val gameEndMs: Long? = null, val detectedAt: Long,
    )

    @Serializable data class Session(
        val date: String, val goalMinutes: Int, val seed: Long, val createdAt: Long, val completedAt: Long? = null, val streak: Int = 0,
        val updatedAt: Long, val steps: List<Step> = emptyList(),
    )

    @Serializable data class Step(val kind: String, val position: Int, val status: String, val payloadJson: String, val completedAt: Long? = null)
}


/** How a restore treats what is already on the phone (B3b). */
enum class RestoreMode { MERGE, REPLACE }

/** Headline numbers of a learning record, in the words of the B3b summary list. "Positions" = moment + puzzle cards. */
data class BackupSummary(
    val exportedAt: Long?,
    val app: String?,
    val positions: Int,
    /** Patterns the coach has trained or mastered (the ones that carry learning state). */
    val patterns: Int,
    val hiddenPatterns: Int,
    val lessons: Int = 0,
    val repertoire: Int = 0,
    val nemeses: Int = 0,
    val masterGames: Int = 0,
)

/**
 * B3b: what restoring a file would do. [file] describes the file, [phone] what is there now (what Replace would
 * remove). For Merge: [newPositions] added, [updatedPositions] replaced by a newer copy, [upToDatePositions] kept,
 * [pendingLinks] positions (of the new/updated) whose game is not on the phone yet (they link after a sync).
 * [status] ≠ OK ⇒ nothing else is meaningful.
 */
data class RestorePreview(
    val status: RestoreReport.Status,
    val message: String? = null,
    val file: BackupSummary? = null,
    val phone: BackupSummary? = null,
    val newPositions: Int = 0,
    val updatedPositions: Int = 0,
    val upToDatePositions: Int = 0,
    val pendingLinks: Int = 0,
    /** The file holds no positions and no patterns (B3e "empty"). */
    val emptyFile: Boolean = false,
    /** Merging would change nothing (B3e "same as phone"). */
    val nothingToMerge: Boolean = false,
    val lessons: MergeCount = MergeCount(),
    val repertoire: MergeCount = MergeCount(),
    val nemeses: MergeCount = MergeCount(),
    val masterGames: MergeCount = MergeCount(),
)

/** Counts per table: rows added, rows replaced by a newer copy, rows kept because the local copy was newer/equal, rows refused. */
data class MergeCount(val added: Int = 0, val replaced: Int = 0, val kept: Int = 0, val rejected: Int = 0)

data class RestoreReport(
    val status: Status,
    val message: String? = null,
    val cards: MergeCount = MergeCount(),
    val logs: MergeCount = MergeCount(),
    val patterns: MergeCount = MergeCount(),
    val facts: MergeCount = MergeCount(),
    val recurrences: MergeCount = MergeCount(),
    val sessions: MergeCount = MergeCount(),
    val repertoire: MergeCount = MergeCount(),
    val lessons: MergeCount = MergeCount(),
    val nemeses: MergeCount = MergeCount(),
    val masterGames: MergeCount = MergeCount(),
) {
    enum class Status { OK, NOT_A_BACKUP, UNSUPPORTED_VERSION, INVALID }
}

/**
 * Export/restore of the learning history. Restore is a **merge** in one transaction (a broken file writes nothing):
 * - a row that is not on the phone is added;
 * - a row that is on the phone is replaced only by a strictly **newer** copy (cards, patterns, facts, sessions by
 *   `updatedAt`; "did it repeat?" verdicts by `detectedAt`) — a restore never overwrites newer local data;
 * - review logs are a union (same card + time + source = the same log);
 * - settings are taken only when the phone has none;
 * - rows with unknown enum values are refused and counted.
 */
class LearningBackup internal constructor(private val db: ShahDatabase, private val clock: () -> Long) {
    private val dao get() = db.learning()

    suspend fun export(appVersion: String? = null): LearningBackupFile {
        val cards = dao.cards()
        val byId = cards.associateBy { it.id }
        return LearningBackupFile(
            exportedAt = clock(), app = appVersion,
            settings = LearningBackupFile.Settings(
                db.sync().get(Keys.KV_RETENTION)?.toDoubleOrNull(), goalMinutes = null,
            ),
            cards = cards.map { c ->
                LearningBackupFile.Card(c.kind, c.refKey, c.patternKey, c.gameKey, c.ply, c.due, c.stability, c.difficulty, c.reps,
                    c.lapses, c.lastReview, c.state, c.suspended, c.createdAt, c.updatedAt)
            },
            logs = dao.allLogs().mapNotNull { l ->
                val c = byId[l.cardId] ?: return@mapNotNull null
                LearningBackupFile.Log(c.kind, c.refKey, l.rating, l.state, l.elapsedDays, l.scheduledDays, l.stability, l.difficulty,
                    l.previousDue, l.reviewedAt, l.source, l.gameKey)
            },
            patterns = dao.patterns().map { p ->
                LearningBackupFile.Pattern(p.patternKey, p.occurrences, p.games, p.firstSeen, p.lastSeen, p.lastGame, p.trend, p.recentRate,
                    p.previousRate, p.trainedSince, p.lastRepeatedAt, p.cleanGames, p.masteredAt, p.updatedAt)
            },
            // MEASURED facts (ratings, openings, results…) are derived from the games and re-made on the phone; they never leave it. A rating the user typed himself (`rating.*`) stays too.
            facts = dao.facts().filter { it.provenance != FactProvenance.MEASURED.name && !it.key.startsWith("rating.") }.map { LearningBackupFile.Fact(it.key, it.value, it.provenance, it.confidence, it.sourceGames, it.updatedAt) },
            recurrences = dao.recurrences().map {
                LearningBackupFile.Recurrence(it.patternKey, it.gameKey, it.ply, it.outcome, it.repeatedCount, it.avoidedCount, it.gameEndMs, it.detectedAt)
            },
            sessions = dao.sessions().map { s ->
                LearningBackupFile.Session(s.date, s.goalMinutes, s.seed, s.createdAt, s.completedAt, s.streak, s.updatedAt,
                    dao.steps(s.date).map { LearningBackupFile.Step(it.kind, it.position, it.status, it.payloadJson, it.completedAt) })
            },
            hiddenPatterns = MemoryControls.parseHidden(db.sync().get(Keys.KV_HIDDEN_PATTERNS)).toList(),
            lessons = LessonProgressRepository.decode(db.sync().get(LessonProgressRepository.KEY)).values.sortedBy { it.lessonId },
            repertoire = RepertoireRepository.decode(db.sync().get(RepertoireRepository.KEY)).sortedBy { it.id },
            nemeses = NemesisRepository.decode(db.sync().get(NemesisRepository.KEY)).values.sortedBy { it.patternKey },
            masterGames = MasterGameRepository.decode(db.sync().get(MasterGameRepository.KEY)).toBackupOrNull(),
        )
    }

    suspend fun exportJson(appVersion: String? = null): String = JSON.encodeToString(LearningBackupFile.serializer(), export(appVersion))

    /** Writes the JSON to [out] (the caller closes it; e.g. a SAF `ACTION_CREATE_DOCUMENT` stream). */
    suspend fun exportTo(out: OutputStream, appVersion: String? = null) {
        out.write(exportJson(appVersion).toByteArray(Charsets.UTF_8))
        out.flush()
    }

    suspend fun restoreFrom(input: InputStream, mode: RestoreMode = RestoreMode.MERGE): RestoreReport =
        restore(input.readBytes().toString(Charsets.UTF_8), mode)

    /** Result of reading a backup file's text: the parsed [file], or the [failure] report. */
    class Parsed internal constructor(val file: LearningBackupFile?, val failure: RestoreReport?)

    /** Reads and validates the structure only; writes nothing. */
    fun parse(text: String): Parsed {
        val root = try {
            JSON.parseToJsonElement(text).jsonObject
        } catch (e: Exception) {
            return Parsed(null, RestoreReport(RestoreReport.Status.NOT_A_BACKUP, "not JSON"))
        }
        val schema = runCatching { root["schema"]?.jsonPrimitive?.content }.getOrNull()
            ?: return Parsed(null, RestoreReport(RestoreReport.Status.NOT_A_BACKUP, "no schema"))
        if (!schema.startsWith(SCHEMA_PREFIX)) return Parsed(null, RestoreReport(RestoreReport.Status.NOT_A_BACKUP, "schema $schema"))
        if (schema != SCHEMA) return Parsed(null, RestoreReport(RestoreReport.Status.UNSUPPORTED_VERSION, "schema $schema"))
        return try {
            Parsed(JSON.decodeFromJsonElement(LearningBackupFile.serializer(), root), null)
        } catch (e: SerializationException) {
            Parsed(null, RestoreReport(RestoreReport.Status.INVALID, e.message?.take(200)))
        } catch (e: IllegalArgumentException) {
            Parsed(null, RestoreReport(RestoreReport.Status.INVALID, e.message?.take(200)))
        }
    }

    /**
     * Restores [text]. [RestoreMode.MERGE] (default) adds to what is on the phone; [RestoreMode.REPLACE] first deletes
     * the whole learning record, then loads the file — both in one transaction (a broken file writes nothing).
     */
    suspend fun restore(text: String, mode: RestoreMode = RestoreMode.MERGE): RestoreReport {
        val parsed = parse(text)
        return parsed.failure ?: merge(parsed.file!!, mode)
    }

    /**
     * What a restore of [text] would do, without writing anything (B3b). Status ≠ OK for files that cannot be restored.
     * [RestorePreview.merge] is exact (it runs the real merge in a transaction that is rolled back).
     */
    suspend fun preview(text: String): RestorePreview {
        val parsed = parse(text)
        val file = parsed.file ?: return RestorePreview(parsed.failure!!.status, parsed.failure.message)
        val localGames = db.games().all().mapTo(HashSet()) { it.key }
        val localCards = dao.cards().filter { it.kind in POSITION_KINDS }
        // Positions: exact classification of the file's positions against the phone.
        var new = 0; var updated = 0; var same = 0; var pending = 0
        for (c in file.cards.filter { it.kind in POSITION_KINDS && valid<CardState>(it.state) }) {
            val local = dao.card(c.kind, c.refKey)
            when {
                local == null -> new++
                c.updatedAt > local.updatedAt -> updated++
                else -> same++
            }
            if ((local == null || c.updatedAt > local.updatedAt) && c.gameKey != null && c.gameKey !in localGames) pending++
        }
        val hiddenBefore = MemoryControls.parseHidden(db.sync().get(Keys.KV_HIDDEN_PATTERNS))
        val localLessons = LessonProgressRepository.decode(db.sync().get(LessonProgressRepository.KEY))
        val localRepertoire = RepertoireRepository.decodePreserving(db.sync().get(RepertoireRepository.KEY)).lines
        val localNemeses = NemesisRepository.decodePreserving(db.sync().get(NemesisRepository.KEY)).records
        val localMasterGames = MasterGameRepository.decodePreserving(db.sync().get(MasterGameRepository.KEY)).state.progress
        val changes = dryRun(file)
        val mergeChanges = changes.cards.added + changes.cards.replaced + changes.logs.added + changes.patterns.added +
            changes.patterns.replaced + changes.facts.added + changes.facts.replaced + changes.recurrences.added +
            changes.recurrences.replaced + changes.sessions.added + changes.sessions.replaced +
            changes.repertoire.added + changes.repertoire.replaced +
            changes.nemeses.added + changes.nemeses.replaced +
            changes.masterGames.added + changes.masterGames.replaced +
            (file.hiddenPatterns.toSet() - hiddenBefore).size + changes.lessons.added + changes.lessons.replaced
        return RestorePreview(
            status = RestoreReport.Status.OK, message = null,
            file = BackupSummary(
                exportedAt = file.exportedAt, app = file.app,
                positions = file.cards.count { it.kind in POSITION_KINDS },
                patterns = file.patterns.count { it.trainedSince != null || it.masteredAt != null },
                hiddenPatterns = file.hiddenPatterns.size,
                lessons = file.lessons.size, repertoire = file.repertoire.size, nemeses = file.nemeses.size,
                masterGames = file.masterGames?.progress?.size ?: 0,
            ),
            phone = BackupSummary(
                exportedAt = null, app = null,
                positions = localCards.size,
                patterns = dao.patterns().count { it.trainedSince != null || it.masteredAt != null },
                hiddenPatterns = hiddenBefore.size,
                lessons = localLessons.size, repertoire = localRepertoire.size, nemeses = localNemeses.size,
                masterGames = localMasterGames.size,
            ),
            newPositions = new, updatedPositions = updated, upToDatePositions = same, pendingLinks = pending,
            emptyFile = file.cards.none { it.kind in POSITION_KINDS } && file.patterns.isEmpty() && file.lessons.isEmpty() &&
                file.repertoire.isEmpty() && file.nemeses.isEmpty() && (file.masterGames == null || file.masterGames.isEmpty),
            nothingToMerge = mergeChanges == 0,
            lessons = changes.lessons, repertoire = changes.repertoire, nemeses = changes.nemeses, masterGames = changes.masterGames,
        )
    }

    /** Runs the merge for real inside a transaction and rolls it back, returning exactly what it would have done. */
    private suspend fun dryRun(file: LearningBackupFile): RestoreReport {
        var report: RestoreReport? = null
        try {
            db.transaction {
                report = mergeLocked(file)
                throw DryRunDone()
            }
        } catch (_: DryRunDone) {
            // rolled back on purpose
        }
        return report!!
    }

    private class DryRunDone : RuntimeException()

    /** Deletes the whole learning record (cards, logs, patterns, facts, verdicts, sessions, hidden set). Used by replace and undo. */
    suspend fun wipe() { db.transaction { wipeLocked() } }

    private suspend fun wipeLocked() {
        dao.deleteAllLogs(); dao.deleteAllCards(); dao.deleteAllPatterns(); dao.deleteAllFacts(); dao.deleteAllRecurrences()
        dao.deleteAllSteps(); dao.deleteAllSessions()
        db.sync().put(KvEntity(Keys.KV_HIDDEN_PATTERNS, ""))
        db.sync().remove(LessonProgressRepository.KEY)
        db.sync().remove(RepertoireRepository.KEY)
        db.sync().remove(NemesisRepository.KEY)
        db.sync().remove(MasterGameRepository.KEY)
    }

    suspend fun merge(file: LearningBackupFile, mode: RestoreMode = RestoreMode.MERGE): RestoreReport = db.transaction {
        if (mode == RestoreMode.REPLACE) {
            wipeLocked()
            // settings are "only when the phone has none": after a replace the file's win
            db.sync().remove(Keys.KV_RETENTION); db.sync().remove(Keys.KV_GOAL_MINUTES)
        }
        mergeLocked(file)
    }

    private suspend fun mergeLocked(file: LearningBackupFile): RestoreReport {
        // ---- settings: only when the phone has none ----
        file.settings.retention?.let { if (db.sync().get(Keys.KV_RETENTION) == null) db.sync().put(KvEntity(Keys.KV_RETENTION, ReviewRepository.clampRetention(it).toString())) }

        // ---- cards ----
        var cards = MergeCount()
        for (c in file.cards) {
            if (!valid<CardKind>(c.kind) || !valid<CardState>(c.state)) { cards = cards.copy(rejected = cards.rejected + 1); continue }
            val local = dao.card(c.kind, c.refKey)
            val row = ReviewCardEntity(local?.id ?: 0, c.kind, c.refKey, c.patternKey, c.gameKey, c.ply, c.due, c.stability, c.difficulty,
                c.reps, c.lapses, c.lastReview, c.state, c.suspended, c.createdAt, c.updatedAt)
            cards = when {
                local == null -> { dao.insertCard(row); cards.copy(added = cards.added + 1) }
                c.updatedAt > local.updatedAt -> { dao.updateCard(row); cards.copy(replaced = cards.replaced + 1) }
                else -> cards.copy(kept = cards.kept + 1)
            }
        }

        // ---- logs (union) ----
        var logs = MergeCount()
        for (l in file.logs) {
            val card = dao.card(l.cardKind, l.cardRef)
            if (card == null || !valid<Rating>(l.rating) || !valid<CardState>(l.state) || !valid<ReviewSource>(l.source)) {
                logs = logs.copy(rejected = logs.rejected + 1); continue
            }
            val id = dao.insertLog(ReviewLogEntity(0, card.id, l.rating, l.state, l.elapsedDays, l.scheduledDays, l.stability, l.difficulty,
                l.previousDue, l.reviewedAt, l.source, l.gameKey))
            logs = if (id > 0) logs.copy(added = logs.added + 1) else logs.copy(kept = logs.kept + 1)
        }

        // ---- patterns ----
        var patterns = MergeCount()
        for (p in file.patterns) {
            if (!valid<PatternTrend>(p.trend)) { patterns = patterns.copy(rejected = patterns.rejected + 1); continue }
            val local = dao.pattern(p.patternKey)
            val row = PlayerPatternEntity(p.patternKey, p.occurrences, p.games, p.firstSeen, p.lastSeen, p.lastGame, p.trend, p.recentRate,
                p.previousRate, p.trainedSince, p.lastRepeatedAt, p.cleanGames, p.masteredAt, p.updatedAt)
            patterns = when {
                local == null -> { dao.putPatterns(listOf(row)); patterns.copy(added = patterns.added + 1) }
                p.updatedAt > local.updatedAt -> { dao.putPatterns(listOf(row)); patterns.copy(replaced = patterns.replaced + 1) }
                else -> patterns.copy(kept = patterns.kept + 1)
            }
        }

        // ---- facts ----
        var facts = MergeCount()
        for (f in file.facts) {
            if (!valid<FactProvenance>(f.provenance)) { facts = facts.copy(rejected = facts.rejected + 1); continue }
            val local = dao.fact(f.key)
            val row = PlayerFactEntity(f.key, f.value, f.provenance, f.confidence.coerceIn(0.0, 1.0), f.sourceGames, f.updatedAt)
            facts = when {
                local == null -> { dao.putFacts(listOf(row)); facts.copy(added = facts.added + 1) }
                f.updatedAt > local.updatedAt -> { dao.putFacts(listOf(row)); facts.copy(replaced = facts.replaced + 1) }
                else -> facts.copy(kept = facts.kept + 1)
            }
        }

        // ---- recurrences ----
        var rec = MergeCount()
        for (r in file.recurrences) {
            if (!valid<RecurrenceOutcome>(r.outcome)) { rec = rec.copy(rejected = rec.rejected + 1); continue }
            val local = dao.recurrence(r.patternKey, r.gameKey)
            val row = RecurrenceEventEntity(local?.id ?: 0, r.patternKey, r.gameKey, r.ply, r.outcome, r.repeatedCount, r.avoidedCount, r.gameEndMs, r.detectedAt)
            rec = when {
                local == null -> { dao.putRecurrence(listOf(row)); rec.copy(added = rec.added + 1) }
                r.detectedAt > local.detectedAt -> { dao.putRecurrence(listOf(row)); rec.copy(replaced = rec.replaced + 1) }
                else -> rec.copy(kept = rec.kept + 1)
            }
        }

        // ---- sessions (with their steps) ----
        var sessions = MergeCount()
        for (s in file.sessions) {
            val stepsOk = s.steps.all { valid<SessionStepKind>(it.kind) && valid<StepStatus>(it.status) &&
                runCatching { StepPayload.decode(it.payloadJson) }.isSuccess }
            if (!stepsOk || runCatching { java.time.LocalDate.parse(s.date) }.isFailure) { sessions = sessions.copy(rejected = sessions.rejected + 1); continue }
            val local = dao.session(s.date)
            if (local != null && s.updatedAt <= local.updatedAt) { sessions = sessions.copy(kept = sessions.kept + 1); continue }
            val row = DailySessionEntity(s.date, s.goalMinutes, s.seed, s.createdAt, s.completedAt, s.streak, s.updatedAt)
            if (local == null) dao.insertSession(row) else dao.updateSession(row)
            dao.deleteSteps(s.date)
            dao.putSteps(s.steps.map { SessionStepEntity(s.date, it.kind, it.position, it.status, it.payloadJson, it.completedAt) })
            sessions = if (local == null) sessions.copy(added = sessions.added + 1) else sessions.copy(replaced = sessions.replaced + 1)
        }
        // ---- hidden patterns: union ----
        val hiddenNow = MemoryControls.parseHidden(db.sync().get(Keys.KV_HIDDEN_PATTERNS))
        val hiddenAll = hiddenNow + file.hiddenPatterns.filter { it.isNotBlank() }
        if (hiddenAll != hiddenNow) db.sync().put(KvEntity(Keys.KV_HIDDEN_PATTERNS, hiddenAll.sorted().joinToString(",")))
        val lessons = mergeLessons(file.lessons)
        val repertoire = mergeRepertoire(file.repertoire)
        val nemeses = mergeNemeses(file.nemeses)
        val masterGames = mergeMasterGames(file.masterGames)
        return RestoreReport(RestoreReport.Status.OK, null, cards, logs, patterns, facts, rec, sessions, repertoire, lessons, nemeses, masterGames)
    }

    /**
     * Merges backed-up Historic & Master Games preferences and progress into `master_games.v1` without
     * overwriting unreadable rows. Completions, higher progress, runs, and studied moments are preserved
     * across devices; newer (or non-default over default) preferences win cleanly (R10).
     */
    private suspend fun mergeMasterGames(incoming: MasterGamesBackup?): MergeCount {
        if (incoming == null || incoming.isEmpty) return MergeCount()
        val decoded = MasterGameRepository.decodePreserving(db.sync().get(MasterGameRepository.KEY))
        if (decoded.corruptRoot) return MergeCount(rejected = incoming.progress.size.coerceAtLeast(1))

        val localState = decoded.state
        val localPrefs = localState.preferences.normalized()
        val incomingPrefs = incoming.preferences.normalized()
        val nextPrefs = when {
            incomingPrefs.updatedAt > localPrefs.updatedAt -> incomingPrefs
            localPrefs.updatedAt == 0L && localPrefs.isDefaultSettings && !incomingPrefs.isDefaultSettings -> incomingPrefs
            else -> localPrefs
        }
        val prefsSettingsChanged = nextPrefs.copy(updatedAt = 0L) != localPrefs.copy(updatedAt = 0L)

        val localById = localState.progressMap()
        val merged = localById.toMutableMap()
        var count = MergeCount()
        for (raw in incoming.progress) {
            if (raw.gameId.isBlank() || raw.lastPly < 0 || raw.runs < 0) {
                count = count.copy(rejected = count.rejected + 1)
                continue
            }
            val rec = raw.copy(studiedMomentPlies = raw.studiedMomentPlies.filter { it >= 1 }.sorted().toSet())
            val local = merged[rec.gameId]
            if (local == null) {
                merged[rec.gameId] = rec
                count = count.copy(added = count.added + 1)
            } else {
                val nextSkipped = when {
                    rec.updatedAt > local.updatedAt -> rec.skippedDay
                    local.updatedAt > rec.updatedAt -> local.skippedDay
                    else -> rec.skippedDay ?: local.skippedDay
                }
                val next = local.copy(
                    startedAt = listOfNotNull(local.startedAt, rec.startedAt).minOrNull(),
                    lastPly = maxOf(local.lastPly, rec.lastPly),
                    completedAt = listOfNotNull(local.completedAt, rec.completedAt).minOrNull(),
                    studiedMomentPlies = (local.studiedMomentPlies + rec.studiedMomentPlies).sorted().toSet(),
                    runs = maxOf(local.runs, rec.runs),
                    skippedDay = nextSkipped,
                    updatedAt = maxOf(local.updatedAt, rec.updatedAt),
                )
                if (next != local) {
                    merged[rec.gameId] = next
                    count = count.copy(replaced = count.replaced + 1)
                } else {
                    count = count.copy(kept = count.kept + 1)
                }
            }
        }

        val nextState = localState.copy(
            preferences = nextPrefs,
            progress = merged.values.sortedBy { it.gameId },
        )
        if (nextState != localState) {
            db.sync().put(KvEntity(MasterGameRepository.KEY, MasterGameRepository.encode(nextState, decoded.preservedProgress)))
            MasterGameFacts.from(nextState.progress, clock())?.let { dao.putFacts(listOf(it)) }
        }
        return if (prefsSettingsChanged && count.added == 0 && count.replaced == 0) {
            count.copy(replaced = 1)
        } else {
            count
        }
    }

    /**
     * Merges backed-up Nemesis seal records into `nemesis.seals.v1` without overwriting unreadable rows.
     * Higher cycle wins (preserving max timesBroken); within the same cycle seals are unioned so progress
     * earned on either device is never lost (R10).
     */
    private suspend fun mergeNemeses(incoming: List<NemesisSealRecord>): MergeCount {
        if (incoming.isEmpty()) return MergeCount()
        val state = NemesisRepository.decodePreserving(db.sync().get(NemesisRepository.KEY))
        if (state.corruptRoot) return MergeCount(rejected = incoming.size)
        val localByKey = state.records.associateBy { it.patternKey }
        val merged = localByKey.toMutableMap()
        var count = MergeCount()
        for (raw in incoming) {
            if (raw.patternKey.isBlank() || raw.cycle < 1 || raw.timesBroken < 0) {
                count = count.copy(rejected = count.rejected + 1)
                continue
            }
            val key = ProfileAggregates.pattern(raw.patternKey)
            val rec = raw.copy(patternKey = key)
            val local = merged[key]
            if (local == null) {
                merged[key] = rec
                count = count.copy(added = count.added + 1)
            } else {
                val cycleState = when {
                    rec.cycle > local.cycle -> rec.copy(timesBroken = maxOf(local.timesBroken, rec.timesBroken))
                    local.cycle > rec.cycle -> local.copy(timesBroken = maxOf(local.timesBroken, rec.timesBroken))
                    else -> {
                        val unionSeals = local.seals + rec.seals
                        val evidence = LinkedHashMap<NemesisSeal, String>()
                        val preferIncoming = rec.updatedAt > local.updatedAt
                        for (s in unionSeals) {
                            val chosen = if (preferIncoming) rec.evidence[s] ?: local.evidence[s] else local.evidence[s] ?: rec.evidence[s]
                            if (chosen != null) evidence[s] = chosen
                        }
                        val broken = unionSeals.size >= NemesisRules.MAX_POWER
                        val brokenAt = if (broken) {
                            listOfNotNull(local.brokenAt, rec.brokenAt).minOrNull() ?: maxOf(local.updatedAt, rec.updatedAt)
                        } else null
                        val timesBroken = when {
                            !broken -> maxOf(local.timesBroken, rec.timesBroken)
                            local.broken || rec.broken -> maxOf(local.timesBroken, rec.timesBroken, 1)
                            else -> maxOf(local.timesBroken, rec.timesBroken) + 1
                        }
                        local.copy(
                            seals = unionSeals,
                            evidence = evidence,
                            brokenAt = brokenAt,
                            timesBroken = timesBroken,
                            updatedAt = maxOf(local.updatedAt, rec.updatedAt),
                        )
                    }
                }
                val firstBreak = listOfNotNull(local.knownFirstBreak, rec.knownFirstBreak, cycleState.knownFirstBreak).minOrNull()
                val next = cycleState.copy(firstBrokenAt = firstBreak)
                if (next != local) {
                    merged[key] = next
                    count = count.copy(replaced = count.replaced + 1)
                } else {
                    count = count.copy(kept = count.kept + 1)
                }
            }
        }
        if (merged != localByKey) {
            db.sync().put(KvEntity(NemesisRepository.KEY, NemesisRepository.encode(merged.values, state.preserved)))
        }
        return count
    }

    /**
     * Merges backed-up repertoire lines into local storage without deleting unreadable rows.
     * Matching lines (by move order + side, or by id) keep the copy with the newer review history.
     */
    private suspend fun mergeRepertoire(incoming: List<RepertoireLine>): MergeCount {
        if (incoming.isEmpty()) return MergeCount()
        val state = RepertoireRepository.decodePreserving(db.sync().get(RepertoireRepository.KEY))
        if (state.corruptRoot) return MergeCount(rejected = incoming.size)
        val merged = state.lines.toMutableList()
        var count = MergeCount()
        for (line in incoming) {
            val valid = runCatching { line.positions; line.answers.isNotEmpty() }.getOrDefault(false)
            if (!valid) {
                count = count.copy(rejected = count.rejected + 1)
                continue
            }
            val byMoves = merged.indexOfFirst { it.sameMoves(line) }
            val byId = merged.indexOfFirst { it.id == line.id }
            val idx = if (byMoves >= 0) byMoves else byId
            if (idx < 0) {
                merged += line
                count = count.copy(added = count.added + 1)
            } else {
                val local = merged[idx]
                val incomingReview = line.lastReview ?: -1L
                val localReview = local.lastReview ?: -1L
                val newer = incomingReview > localReview || (incomingReview == localReview && line.reps > local.reps)
                if (newer) {
                    merged[idx] = if (byMoves >= 0) line.copy(id = local.id) else line
                    count = count.copy(replaced = count.replaced + 1)
                } else {
                    count = count.copy(kept = count.kept + 1)
                }
            }
        }
        if (merged != state.lines) {
            db.sync().put(KvEntity(RepertoireRepository.KEY, RepertoireRepository.encode(merged, state.preserved)))
        }
        return count
    }

    /** The newer copy of a lesson wins; a completion, a pass and the best score are never lost by either side. */
    private suspend fun mergeLessons(file: List<LessonProgress>): MergeCount {
        if (file.isEmpty()) return MergeCount()
        val local = LessonProgressRepository.decode(db.sync().get(LessonProgressRepository.KEY))
        val merged = local.toMutableMap()
        var count = MergeCount()
        for (l in file) {
            if (l.lessonId.isBlank()) {
                count = count.copy(rejected = count.rejected + 1)
                continue
            }
            val mine = merged[l.lessonId]
            val next = if (mine == null) l else {
                val newer = if (l.updatedAt > mine.updatedAt) l else mine
                newer.copy(
                    completedAt = listOfNotNull(mine.completedAt, l.completedAt).minOrNull(),
                    bestScore = listOfNotNull(mine.bestScore, l.bestScore).maxOrNull(),
                    passed = mine.passed || l.passed,
                    runs = maxOf(mine.runs, l.runs),
                )
            }
            count = when {
                mine == null -> count.copy(added = count.added + 1)
                next != mine -> count.copy(replaced = count.replaced + 1)
                else -> count.copy(kept = count.kept + 1)
            }
            merged[l.lessonId] = next
        }
        if (merged != local) db.sync().put(KvEntity(LessonProgressRepository.KEY, LessonProgressRepository.encode(merged.values)))
        dao.putFacts(LessonFacts.from(merged.values, clock()))
        return count
    }

    companion object {
        const val SCHEMA = "shah.learning/v1"
        private const val SCHEMA_PREFIX = "shah.learning/"
        val JSON = Json { encodeDefaults = true; ignoreUnknownKeys = true; prettyPrint = false }

        private inline fun <reified E : Enum<E>> valid(name: String): Boolean = enumValues<E>().any { it.name == name }

        /** Card kinds the player sees as "review positions" (a pattern card is bookkeeping; lesson cards are counted with their lessons). */
        internal val POSITION_KINDS = setOf(CardKind.MOMENT.name, CardKind.PUZZLE.name)
    }
}

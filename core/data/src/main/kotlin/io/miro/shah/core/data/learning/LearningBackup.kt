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
) {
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
                db.sync().get(Keys.KV_RETENTION)?.toDoubleOrNull(), db.sync().get(Keys.KV_GOAL_MINUTES)?.toIntOrNull(),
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
            facts = dao.facts().map { LearningBackupFile.Fact(it.key, it.value, it.provenance, it.confidence, it.sourceGames, it.updatedAt) },
            recurrences = dao.recurrences().map {
                LearningBackupFile.Recurrence(it.patternKey, it.gameKey, it.ply, it.outcome, it.repeatedCount, it.avoidedCount, it.gameEndMs, it.detectedAt)
            },
            sessions = dao.sessions().map { s ->
                LearningBackupFile.Session(s.date, s.goalMinutes, s.seed, s.createdAt, s.completedAt, s.streak, s.updatedAt,
                    dao.steps(s.date).map { LearningBackupFile.Step(it.kind, it.position, it.status, it.payloadJson, it.completedAt) })
            },
        )
    }

    suspend fun exportJson(appVersion: String? = null): String = JSON.encodeToString(LearningBackupFile.serializer(), export(appVersion))

    /** Writes the JSON to [out] (the caller closes it; e.g. a SAF `ACTION_CREATE_DOCUMENT` stream). */
    suspend fun exportTo(out: OutputStream, appVersion: String? = null) {
        out.write(exportJson(appVersion).toByteArray(Charsets.UTF_8))
        out.flush()
    }

    suspend fun restoreFrom(input: InputStream): RestoreReport = restore(input.readBytes().toString(Charsets.UTF_8))

    suspend fun restore(text: String): RestoreReport {
        val root = try {
            JSON.parseToJsonElement(text).jsonObject
        } catch (e: Exception) {
            return RestoreReport(RestoreReport.Status.NOT_A_BACKUP, "not JSON")
        }
        val schema = runCatching { root["schema"]?.jsonPrimitive?.content }.getOrNull()
            ?: return RestoreReport(RestoreReport.Status.NOT_A_BACKUP, "no schema")
        if (!schema.startsWith(SCHEMA_PREFIX)) return RestoreReport(RestoreReport.Status.NOT_A_BACKUP, "schema $schema")
        if (schema != SCHEMA) return RestoreReport(RestoreReport.Status.UNSUPPORTED_VERSION, "schema $schema")
        val file = try {
            JSON.decodeFromJsonElement(LearningBackupFile.serializer(), root)
        } catch (e: SerializationException) {
            return RestoreReport(RestoreReport.Status.INVALID, e.message?.take(200))
        } catch (e: IllegalArgumentException) {
            return RestoreReport(RestoreReport.Status.INVALID, e.message?.take(200))
        }
        return merge(file)
    }

    suspend fun merge(file: LearningBackupFile): RestoreReport = db.transaction {
        // ---- settings: only when the phone has none ----
        file.settings.retention?.let { if (db.sync().get(Keys.KV_RETENTION) == null) db.sync().put(KvEntity(Keys.KV_RETENTION, ReviewRepository.clampRetention(it).toString())) }
        file.settings.goalMinutes?.let { if (db.sync().get(Keys.KV_GOAL_MINUTES) == null) db.sync().put(KvEntity(Keys.KV_GOAL_MINUTES, SessionRules.goal(it).toString())) }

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
        RestoreReport(RestoreReport.Status.OK, null, cards, logs, patterns, facts, rec, sessions)
    }

    companion object {
        const val SCHEMA = "shah.learning/v1"
        private const val SCHEMA_PREFIX = "shah.learning/"
        val JSON = Json { encodeDefaults = true; ignoreUnknownKeys = true; prettyPrint = false }

        private inline fun <reified E : Enum<E>> valid(name: String): Boolean = enumValues<E>().any { it.name == name }
    }
}

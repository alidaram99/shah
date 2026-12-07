package io.miro.shah.coach

import io.miro.shah.core.coach.Coach
import io.miro.shah.core.coach.agent.CoachAttachment
import io.miro.shah.core.coach.agent.CoachEvent
import io.miro.shah.core.coach.agent.CoachMode
import io.miro.shah.core.coach.agent.CoachSession
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.trust.TrustStore
import io.miro.shah.core.coach.trust.UsageGuard
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.db.AnalysisSource
import io.miro.shah.core.data.db.AnalysisStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** A finished AI report for one game (M12 "automatic AI report"), kept on the phone only. */
@Serializable
data class AutoReport(val gameKey: String, val atMillis: Long, val text: String)

/** A game whose Shah analysis just finished. */
data class ReportCandidate(val gameKey: String, val analysedAtMs: Long)

/** Which game gets the next automatic report: only analyses finished after the option was switched on. */
object AutoReportPlanner {
    /**
     * No separate per-day count of reports (R8: no fixed caps). Each report is a normal AI question, so the user's own
     * adjustable caps (questions per day, spending per day / month, each with "No limit") are what bound them; the
     * caller checks those through [UsageGuard] before every report.
     */
    fun pick(candidates: List<ReportCandidate>, attempted: Set<String>, sinceMs: Long): ReportCandidate? {
        if (sinceMs <= 0) return null
        return candidates.filter { it.gameKey !in attempted && it.analysedAtMs >= sinceMs }.minByOrNull { it.analysedAtMs }
    }
}

/** Reports, "attempted" keys and the switch-on time, in the private trust file. */
class AutoReportStore(private val store: TrustStore, private val clock: () -> Long = System::currentTimeMillis) {
    private val json = Json { ignoreUnknownKeys = true }
    private val _reports = MutableStateFlow(load())
    val reports: StateFlow<List<AutoReport>> = _reports.asStateFlow()

    var since: Long
        get() = store.read(SINCE)?.toLongOrNull() ?: 0L
        set(v) = store.write(SINCE, v.toString())

    val attempted: Set<String>
        get() = store.read(ATTEMPTED)?.let { runCatching { json.decodeFromString(SetSerializer(String.serializer()), it) }.getOrNull() }.orEmpty()

    fun markAttempted(key: String) =
        store.write(ATTEMPTED, json.encodeToString(SetSerializer(String.serializer()), (attempted + key).toList().takeLast(200).toSet()))

    fun add(report: AutoReport) {
        val next = (listOf(report) + _reports.value.filter { it.gameKey != report.gameKey }).take(KEEP)
        store.write(REPORTS, json.encodeToString(ListSerializer(AutoReport.serializer()), next))
        _reports.value = next
    }

    fun reportsToday(zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): Int {
        val today = java.time.Instant.ofEpochMilli(clock()).atZone(zone).toLocalDate()
        return _reports.value.count { java.time.Instant.ofEpochMilli(it.atMillis).atZone(zone).toLocalDate() == today }
    }

    private fun load(): List<AutoReport> = store.read(REPORTS)
        ?.let { runCatching { json.decodeFromString(ListSerializer(AutoReport.serializer()), it) }.getOrNull() }.orEmpty()

    companion object {
        const val REPORTS = "ai.autoreports"
        const val ATTEMPTED = "ai.autoreports.attempted"
        const val SINCE = "ai.autoreports.since"
        const val KEEP = 10
    }
}

/**
 * M12: after Shah's own analysis of a game finishes, asks the AI coach for a short report — only if the user turned
 * it on, allowed the provider and game history, and the spending limits have room. Counts as a normal AI question
 * (daily limit, meter, consent, minimiser all apply). Reports older than the switch-on time are never generated, so
 * switching it on does not spend money on the whole archive.
 */
class AutoReports(
    private val scope: CoroutineScope,
    private val data: () -> ShahData,
    private val coach: () -> Coach,
    private val settings: () -> CoachSettings,
    private val settingsChanges: kotlinx.coroutines.flow.Flow<CoachSettings>,
    private val guard: UsageGuard,
    val store: AutoReportStore,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val started = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Idempotent: starts watching finished analyses (called at app start and when the switch is turned on). */
    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            combine(settingsChanges, data().games.observeGameList()) { s, games -> s to games }.conflate().collect { (s, games) ->
                if (!s.autoReport) { if (store.since != 0L) store.since = 0L; return@collect }
                if (store.since == 0L) store.since = clock()
                if (!eligible(s)) return@collect
                // Only studied games (the coach cannot see practice, bot or example games, so a report would only waste a question).
                val study = io.miro.shah.core.data.library.StudyFilter(data().account.timeClasses())
                val candidates = games.mapNotNull { g ->
                    if (!study.studied(g.game)) return@mapNotNull null
                    val a = g.shownAnalysis ?: return@mapNotNull null
                    if (a.source != AnalysisSource.SHAH_ENGINE || a.status != AnalysisStatus.READY) null
                    else ReportCandidate(g.game.key, a.createdAt)
                }
                val next = AutoReportPlanner.pick(candidates, store.attempted, store.since) ?: return@collect
                runReport(next.gameKey, s)
            }
        }
    }

    /** All the gates in one place (also what the Settings screen explains when the switch is disabled). */
    fun eligible(s: CoachSettings): Boolean = s.autoReport && coach().usesAi(s) && s.sharing.allows(s.provider) &&
        s.sharing.gameHistory && guard.questionBlock() == null

    private suspend fun runReport(key: String, s: CoachSettings) {
        store.markAttempted(key)
        val prompt = if (s.language == CoachLanguage.AR)
            "اكتب لي تقريراً قصيراً عن هذه المباراة: أهم ثلاث لحظات وشيئاً واحداً أتمرّن عليه."
        else "Write a short report on this game: the three most important moments and one thing for me to practise."
        try {
            coach().ask(CoachSession(), prompt, CoachAttachment(gameId = key)).collect { ev ->
                if (ev is CoachEvent.Done && ev.reply.mode == CoachMode.AI && ev.reply.text.isNotBlank()) {
                    store.add(AutoReport(key, clock(), ev.reply.text))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Not retried automatically (it is marked as attempted); the user can still ask in Coach.
        }
    }
}

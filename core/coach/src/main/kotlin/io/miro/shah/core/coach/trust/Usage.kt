package io.miro.shah.core.coach.trust

import io.miro.shah.core.coach.config.Provider
import io.miro.shah.core.coach.llm.ChatItem
import io.miro.shah.core.coach.llm.LlmError
import io.miro.shah.core.coach.llm.LlmException
import io.miro.shah.core.coach.llm.LlmRequest
import io.miro.shah.core.coach.llm.Usage
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** Small string storage for the meter and diagnostics; `:app` backs it with private SharedPreferences. */
interface TrustStore {
    fun read(key: String): String?
    fun write(key: String, value: String)
}

class InMemoryTrustStore : TrustStore {
    val map = HashMap<String, String>()
    override fun read(key: String) = synchronized(map) { map[key] }
    override fun write(key: String, value: String) { synchronized(map) { map[key] = value } }
}

@Serializable
data class ModelUsage(val requests: Int = 0, val inputTokens: Long = 0, val outputTokens: Long = 0, val costMicros: Long = 0) {
    operator fun plus(o: ModelUsage) = ModelUsage(requests + o.requests, inputTokens + o.inputTokens,
        outputTokens + o.outputTokens, costMicros + o.costMicros)
}

/** One local day. [models] keys are "PROVIDER/model-id". */
@Serializable
data class DayUsage(val day: String, val questions: Int = 0, val models: Map<String, ModelUsage> = emptyMap())

/** Totals for a period (today or this month). */
data class UsageTotals(val questions: Int = 0, val byModel: Map<String, ModelUsage> = emptyMap()) {
    val requests: Int get() = byModel.values.sumOf { it.requests }
    val inputTokens: Long get() = byModel.values.sumOf { it.inputTokens }
    val outputTokens: Long get() = byModel.values.sumOf { it.outputTokens }
    val costMicros: Long get() = byModel.values.sumOf { it.costMicros }
}

/**
 * The usage meter (M19/R3): questions, model calls, tokens and estimated cost per local day, kept ~2 months.
 * Thread-safe; written through to [store] on every change.
 */
class UsageLedger(
    private val store: TrustStore = InMemoryTrustStore(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val days: MutableList<DayUsage> = load().toMutableList()

    fun today(): LocalDate = Instant.ofEpochMilli(clock()).atZone(zone()).toLocalDate()

    fun recordQuestion() = mutate(today()) { it.copy(questions = it.questions + 1) }

    fun recordCall(provider: Provider, model: String, usage: Usage, costMicros: Long) = mutate(today()) { d ->
        val key = "${provider.name}/$model"
        val add = ModelUsage(1, usage.inputTokens.toLong(), usage.outputTokens.toLong(), costMicros)
        d.copy(models = d.models + (key to ((d.models[key] ?: ModelUsage()) + add)))
    }

    fun todayTotals(): UsageTotals = totals { it == today() }

    fun monthTotals(): UsageTotals {
        val t = today()
        return totals { it.year == t.year && it.month == t.month }
    }

    fun clear() = synchronized(days) { days.clear(); save() }

    private fun totals(filter: (LocalDate) -> Boolean): UsageTotals = synchronized(days) {
        val chosen = days.filter { runCatching { filter(LocalDate.parse(it.day)) }.getOrDefault(false) }
        val byModel = HashMap<String, ModelUsage>()
        chosen.forEach { d -> d.models.forEach { (k, v) -> byModel[k] = (byModel[k] ?: ModelUsage()) + v } }
        UsageTotals(chosen.sumOf { it.questions }, byModel)
    }

    private fun mutate(day: LocalDate, change: (DayUsage) -> DayUsage) = synchronized(days) {
        val key = day.toString()
        val i = days.indexOfFirst { it.day == key }
        if (i >= 0) days[i] = change(days[i]) else days += change(DayUsage(key))
        val oldest = day.minusDays(KEEP_DAYS)
        days.removeAll { runCatching { LocalDate.parse(it.day).isBefore(oldest) }.getOrDefault(true) }
        save()
    }

    private fun load(): List<DayUsage> = store.read(KEY)
        ?.let { runCatching { json.decodeFromString(ListSerializer(DayUsage.serializer()), it) }.getOrNull() }
        .orEmpty()

    private fun save() = store.write(KEY, json.encodeToString(ListSerializer(DayUsage.serializer()), days))

    companion object {
        const val KEY = "ai.usage.days"
        const val KEEP_DAYS = 62L
    }
}

enum class LimitKind { PAUSED, DAILY_QUESTIONS, DAILY_COST, MONTHLY_COST }

/** A worst-case hold on the budget for one model call, settled with the real usage afterwards (R3). */
class Reservation internal constructor(val provider: Provider, val model: String, val micros: Long, val inputTokensEstimate: Long)

/**
 * Hard stop (M19/R3): before every model call the worst case (estimated input + the full output cap, at the
 * listed price or the dearest one) is reserved; the call is refused when that could pass the daily or monthly
 * cap. After the call the reservation is settled with the real token counts. Questions are counted separately
 * against the daily question limit (M12).
 */
class UsageGuard(
    val ledger: UsageLedger,
    private val limits: () -> SpendingLimits,
) {
    private var reservedMicros = 0L

    /** Null when another AI question may start now; else why not. */
    fun questionBlock(): LlmError.LimitReached? {
        val l = limits()
        if (l.paused) return LlmError.LimitReached(LimitKind.PAUSED, 0.0)
        val today = ledger.todayTotals()
        if (l.questionsCapped && today.questions >= l.dailyQuestions) return LlmError.LimitReached(LimitKind.DAILY_QUESTIONS, l.dailyQuestions.toDouble())
        val reserved = synchronized(this) { reservedMicros }
        if (today.costMicros + reserved >= l.dailyMicros) return LlmError.LimitReached(LimitKind.DAILY_COST, l.dailyUsd)
        if (ledger.monthTotals().costMicros + reserved >= l.monthlyMicros) return LlmError.LimitReached(LimitKind.MONTHLY_COST, l.monthlyUsd)
        return null
    }

    /** Counts one AI question, or throws [LlmException] with [LlmError.LimitReached]. */
    fun beginQuestion() {
        synchronized(this) {
            questionBlock()?.let { throw LlmException(it) }
            ledger.recordQuestion()
        }
    }

    fun reserve(provider: Provider, model: String, request: LlmRequest, enforceDailyCost: Boolean = true): Reservation = synchronized(this) {
        val l = limits()
        if (l.paused) throw LlmException(LlmError.LimitReached(LimitKind.PAUSED, 0.0))
        val input = estimateInputTokens(request)
        val output = (request.maxOutputTokens ?: request.settings.maxOutputTokens).toLong()
        val worst = CoachPrices.estimate(provider, model, input, output).micros
        val today = ledger.todayTotals().costMicros + reservedMicros + worst
        if (enforceDailyCost && today > l.dailyMicros) throw LlmException(LlmError.LimitReached(LimitKind.DAILY_COST, l.dailyUsd))
        val month = ledger.monthTotals().costMicros + reservedMicros + worst
        if (month > l.monthlyMicros) throw LlmException(LlmError.LimitReached(LimitKind.MONTHLY_COST, l.monthlyUsd))
        reservedMicros += worst
        Reservation(provider, model, worst, input)
    }

    /** Settles with the provider's reported usage. Returns the recorded cost. */
    fun settle(r: Reservation, usage: Usage): Long = synchronized(this) {
        reservedMicros = (reservedMicros - r.micros).coerceAtLeast(0)
        val cost = CoachPrices.estimate(r.provider, r.model, usage).micros
        ledger.recordCall(r.provider, r.model, usage, cost)
        cost
    }

    /**
     * The call failed or was cancelled. [started] = the provider had begun answering (it may bill the input), so the
     * estimated input is recorded; otherwise nothing is.
     */
    fun release(r: Reservation, started: Boolean): Long = synchronized(this) {
        reservedMicros = (reservedMicros - r.micros).coerceAtLeast(0)
        if (!started) return@synchronized 0L
        val usage = Usage(r.inputTokensEstimate.toInt(), 0)
        val cost = CoachPrices.estimate(r.provider, r.model, usage).micros
        ledger.recordCall(r.provider, r.model, usage, cost)
        cost
    }

    companion object {
        /**
         * Conservative input estimate without a tokenizer: about 3 characters per token for Latin text (Arabic
         * text and JSON usually use more tokens per character, so they are counted at 2), plus tool definitions.
         */
        fun estimateInputTokens(request: LlmRequest): Long {
            var chars = request.system.length.toLong()
            var arabic = 0L
            fun add(s: String) { chars += s.length; arabic += s.count { it in '؀'..'ۿ' } }
            request.items.forEach { item ->
                when (item) {
                    is ChatItem.User -> add(item.text)
                    is ChatItem.Assistant -> { add(item.text); item.toolCalls.forEach { add(it.input.toString()) }; item.native?.let { add(it.items.toString()) } }
                    is ChatItem.ToolResults -> item.results.forEach { add(it.content) }
                }
            }
            request.tools.forEach { chars += it.name.length + it.description.length + it.schema.toString().length }
            return (chars - arabic) / 3 + arabic / 2 + 64
        }
    }
}

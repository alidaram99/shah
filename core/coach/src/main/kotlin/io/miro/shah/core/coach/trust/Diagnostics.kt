package io.miro.shah.core.coach.trust

import io.miro.shah.core.coach.config.Provider
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * One model call as seen by the coach diagnostics (M24). Deliberately content-free: no prompt, no answer text, no
 * headers, no key — only what helps debugging (who, how long, how big, which tools, what went wrong).
 */
@Serializable
data class CallTrace(
    val atMillis: Long,
    val provider: Provider,
    val model: String,
    /** "official" or the custom endpoint's host (never a path, query or credentials). */
    val endpoint: String,
    val latencyMs: Long,
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val toolCalls: List<String> = emptyList(),
    val stopReason: String? = null,
    /** Error class and HTTP status, e.g. "RateLimited 429". */
    val error: String? = null,
    val costMicros: Long = 0,
)

/** The last [capacity] calls, newest first, persisted in [store]. */
class CoachDiagnostics(private val store: TrustStore = InMemoryTrustStore(), private val capacity: Int = 20) {
    private val json = Json { ignoreUnknownKeys = true }
    private val list: MutableList<CallTrace> = store.read(KEY)
        ?.let { runCatching { json.decodeFromString(ListSerializer(CallTrace.serializer()), it) }.getOrNull() }
        .orEmpty().toMutableList()

    val calls: List<CallTrace> get() = synchronized(list) { list.toList() }

    fun record(trace: CallTrace) = synchronized(list) {
        list.add(0, trace)
        while (list.size > capacity) list.removeAt(list.lastIndex)
        store.write(KEY, json.encodeToString(ListSerializer(CallTrace.serializer()), list))
    }

    fun clear() = synchronized(list) { list.clear(); store.write(KEY, "[]") }

    /** Plain-text report for "Copy diagnostics". Same content-free fields as the screen. */
    fun report(appVersion: String, zone: ZoneId = ZoneId.systemDefault()): String = buildString {
        val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(zone)
        append("Shah coach diagnostics · app ").append(appVersion).append(" · prices ").append(CoachPrices.AS_OF).append('\n')
        val c = calls
        if (c.isEmpty()) append("No AI calls recorded.\n")
        c.forEach { t ->
            append(fmt.format(Instant.ofEpochMilli(t.atMillis))).append(" | ")
            append(t.provider.name).append(" ").append(t.model).append(" @ ").append(t.endpoint).append(" | ")
            append(t.latencyMs).append(" ms | in ").append(t.inputTokens).append(" / out ").append(t.outputTokens)
            append(" | ").append(formatUsd(t.costMicros))
            if (t.toolCalls.isNotEmpty()) append(" | tools ").append(t.toolCalls.joinToString(","))
            t.stopReason?.let { append(" | stop ").append(it) }
            t.error?.let { append(" | error ").append(it) }
            append('\n')
        }
    }

    companion object {
        const val KEY = "ai.diagnostics.calls"
    }
}

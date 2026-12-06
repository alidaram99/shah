package io.miro.shah.core.coach.llm

import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.config.Provider
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/**
 * Provider-neutral conversation items. A session is an append-only list of these; each client turns them into
 * its own wire format. [Assistant.native] keeps the provider's own blocks (Anthropic thinking blocks with their
 * signatures, OpenAI encrypted reasoning items) so they can be replayed unchanged on the next call of the same
 * provider, as both APIs require during a tool loop.
 */
@Serializable
sealed interface ChatItem {
    @Serializable
    data class User(val text: String) : ChatItem

    @Serializable
    data class Assistant(
        val text: String,
        val toolCalls: List<ToolCall> = emptyList(),
        val native: NativeBlocks? = null,
    ) : ChatItem

    @Serializable
    data class ToolResults(val results: List<ToolResult>) : ChatItem
}

/** The provider's raw output blocks/items for one assistant turn, replayed verbatim to the same provider. */
@Serializable
data class NativeBlocks(val provider: Provider, val model: String, val items: JsonArray)

@Serializable
data class ToolCall(val id: String, val name: String, val input: JsonObject)

@Serializable
data class ToolResult(val callId: String, val name: String, val content: String, val isError: Boolean = false)

/** A function the model may call. [schema] is a JSON Schema object (type=object). */
data class ToolSpec(val name: String, val description: String, val schema: JsonObject)

data class LlmRequest(
    val system: String,
    val items: List<ChatItem>,
    val tools: List<ToolSpec>,
    val settings: CoachSettings,
    /** False on the last allowed step: tools stay declared (history references them) but the model must answer. */
    val allowTools: Boolean = true,
    /** Overrides [CoachSettings.maxOutputTokens] (used by the connection test). */
    val maxOutputTokens: Int? = null,
    /** The S2 "Test connection" ping: carries no user data, so it needs no sharing consent (still metered). */
    val connectionTest: Boolean = false,
)

enum class StopReason { END_TURN, TOOL_USE, MAX_TOKENS, REFUSAL, OTHER }

data class Usage(val inputTokens: Int = 0, val outputTokens: Int = 0) {
    operator fun plus(o: Usage) = Usage(inputTokens + o.inputTokens, outputTokens + o.outputTokens)
}

/** Streaming events, in order: any number of [TextDelta]/[ToolCallStarted], then exactly one [Completed]. */
sealed interface LlmEvent {
    data class TextDelta(val text: String) : LlmEvent
    /** The model started a tool call (UI: "Asking the engine…"). Arguments arrive with [Completed]. */
    data class ToolCallStarted(val id: String, val name: String) : LlmEvent
    data class Completed(
        val text: String,
        val toolCalls: List<ToolCall>,
        val stopReason: StopReason,
        val usage: Usage,
        val native: NativeBlocks?,
        /** Tool calls whose argument JSON could not be parsed: answered with an error result, never executed. */
        val invalidToolCalls: List<InvalidToolCall> = emptyList(),
    ) : LlmEvent
}

data class InvalidToolCall(val id: String, val name: String, val rawArguments: String)

data class ModelInfo(val id: String, val displayName: String?)

/**
 * One provider. [stream] is cold; cancelling the collector cancels the HTTP call. Failures are thrown as
 * [LlmException] carrying an [LlmError] class (never the key).
 */
interface LlmClient {
    val provider: Provider
    fun stream(request: LlmRequest): Flow<LlmEvent>
    /** Models visible to this key (S2 model dropdown). */
    suspend fun listModels(): List<ModelInfo>
}

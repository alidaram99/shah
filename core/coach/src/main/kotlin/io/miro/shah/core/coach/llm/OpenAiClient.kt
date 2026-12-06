package io.miro.shah.core.coach.llm

import io.miro.shah.core.coach.config.CoachModels
import io.miro.shah.core.coach.config.Provider
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * OpenAI Responses API (`POST /v1/responses`) over raw HTTP. Stateless (`store: false`): every call sends the
 * whole conversation, and each assistant turn's output items (reasoning items with `encrypted_content`, messages,
 * function calls) are replayed unchanged, as the reasoning guide requires for tool loops. Instructions go in a
 * leading `developer` item (GPT-6.2 places top-level `instructions` after the input, which breaks caching).
 */
class OpenAiClient(
    private val apiKey: () -> String?,
    private val http: OkHttpClient = CoachHttp.defaultOkHttp(),
    baseUrl: String? = null,
) : LlmClient {
    override val provider = Provider.OPENAI
    private val base: HttpUrl = (baseUrl?.takeIf { it.isNotBlank() } ?: CoachModels.OPENAI_BASE_URL).toHttpUrl()

    override fun stream(request: LlmRequest): Flow<LlmEvent> {
        val req = Request.Builder()
            .url(base.newBuilder().addPathSegments("v1/responses").build())
            .headers(headers())
            .header("accept", "text/event-stream")
            .post(requestBody(request).toString().toRequestBody(JSON_MEDIA))
            .build()
        return sseFlow(http, req, ::mapError) { StreamParser(request.settings.model) }
    }

    override suspend fun listModels(): List<ModelInfo> {
        val req = Request.Builder().url(base.newBuilder().addPathSegments("v1/models").build()).headers(headers()).get().build()
        val json = CoachJson.parseToJsonElement(http.getJson(req, ::mapError)).jsonObject
        return json["data"]?.jsonArray.orEmpty().mapNotNull { (it as? JsonObject)?.str("id") }.map { ModelInfo(it, null) }
    }

    private fun headers(): Headers {
        val key = apiKey() ?: throw LlmException(LlmError.InvalidKey(null, "no key stored"))
        return Headers.Builder().add("authorization", "Bearer $key").add("content-type", "application/json").build()
    }

    internal fun requestBody(request: LlmRequest): JsonObject {
        val s = request.settings
        return buildJsonObject {
            put("model", s.model)
            put("stream", true)
            put("store", false)
            put("include", buildJsonArray { add("reasoning.encrypted_content") })
            putJsonObject("stream_options") { put("include_obfuscation", false) }
            put("max_output_tokens", (request.maxOutputTokens ?: s.maxOutputTokens).coerceAtLeast(16))
            put("input", input(request.system, request.items))
            if (request.tools.isNotEmpty()) {
                put("tools", buildJsonArray {
                    request.tools.forEach { t ->
                        add(buildJsonObject {
                            put("type", "function"); put("name", t.name); put("description", t.description)
                            put("parameters", t.schema); put("strict", false)
                        })
                    }
                })
                put("tool_choice", if (request.allowTools) "auto" else "none")
                put("parallel_tool_calls", true)
            }
            s.effectiveEffort?.let { e -> putJsonObject("reasoning") { put("effort", e.wire) } }
            s.effectiveTemperature?.let { put("temperature", it) }
        }
    }

    internal fun input(system: String, items: List<ChatItem>): JsonArray = buildJsonArray {
        if (system.isNotBlank()) add(buildJsonObject { put("role", "developer"); put("content", system) })
        for (item in items) when (item) {
            is ChatItem.User -> add(buildJsonObject { put("role", "user"); put("content", item.text) })
            is ChatItem.ToolResults -> item.results.forEach { r ->
                add(buildJsonObject {
                    put("type", "function_call_output"); put("call_id", r.callId)
                    put("output", if (r.isError) "ERROR: ${r.content}" else r.content)
                })
            }
            is ChatItem.Assistant -> {
                val native = item.native
                if (native != null && native.provider == Provider.OPENAI) native.items.forEach { add(it) }
                else {
                    if (item.text.isNotBlank()) add(buildJsonObject { put("role", "assistant"); put("content", item.text) })
                    item.toolCalls.forEach { c ->
                        add(buildJsonObject {
                            put("type", "function_call"); put("call_id", c.id); put("name", c.name); put("arguments", c.input.toString())
                        })
                    }
                }
            }
        }
    }

    private class StreamParser(private val model: String) : SseHandler {
        private val items = sortedMapOf<Int, JsonObject>()
        private var finalResponse: JsonObject? = null

        override fun onEvent(event: SseEvent, emit: (LlmEvent) -> Unit) {
            val data = runCatching { CoachJson.parseToJsonElement(event.data).jsonObject }.getOrNull() ?: return
            when (data.str("type") ?: event.event) {
                "response.output_item.added" -> {
                    val item = data["item"] as? JsonObject ?: return
                    if (item.str("type") == "function_call") emit(LlmEvent.ToolCallStarted(item.str("call_id").orEmpty(), item.str("name").orEmpty()))
                }
                "response.output_text.delta" -> data.str("delta")?.let { emit(LlmEvent.TextDelta(it)) }
                "response.output_item.done" -> {
                    val idx = data.int("output_index") ?: items.size
                    (data["item"] as? JsonObject)?.let { items[idx] = it }
                }
                "response.completed", "response.incomplete" -> finalResponse = data["response"] as? JsonObject
                "response.failed" -> {
                    val err = (data["response"] as? JsonObject)?.get("error") as? JsonObject
                    throw LlmException(mapCode(null, err?.str("code"), err?.str("message"), null))
                }
                "error" -> throw LlmException(mapCode(null, data.str("code"), data.str("message"), null))
            }
        }

        override fun finish(emit: (LlmEvent) -> Unit) {
            val response = finalResponse ?: throw LlmException(LlmError.Server(null, "stream ended before response.completed"))
            val output: List<JsonObject> = (response["output"] as? JsonArray)?.mapNotNull { it as? JsonObject }
                ?.takeIf { it.isNotEmpty() } ?: items.values.toList()
            val text = StringBuilder()
            var refused = false
            val calls = ArrayList<ToolCall>()
            val invalid = ArrayList<InvalidToolCall>()
            for (item in output) when (item.str("type")) {
                "message" -> (item["content"] as? JsonArray)?.forEach { part ->
                    val p = part as? JsonObject ?: return@forEach
                    when (p.str("type")) {
                        "output_text" -> text.append(p.str("text").orEmpty())
                        "refusal" -> refused = true
                    }
                }
                "function_call" -> {
                    val id = item.str("call_id").orEmpty(); val name = item.str("name").orEmpty()
                    val args = item.str("arguments").orEmpty().ifBlank { "{}" }
                    val parsed = runCatching { CoachJson.parseToJsonElement(args) as? JsonObject }.getOrNull()
                    if (parsed != null) calls += ToolCall(id, name, parsed) else invalid += InvalidToolCall(id, name, args)
                }
            }
            val usage = response["usage"] as? JsonObject
            val incomplete = (response["incomplete_details"] as? JsonObject)?.str("reason")
            val reason = when {
                refused || incomplete == "content_filter" -> StopReason.REFUSAL
                incomplete == "max_output_tokens" -> StopReason.MAX_TOKENS
                calls.isNotEmpty() || invalid.isNotEmpty() -> StopReason.TOOL_USE
                response.str("status") == "completed" -> StopReason.END_TURN
                else -> StopReason.OTHER
            }
            emit(LlmEvent.Completed(text.toString(), calls, reason,
                Usage(usage?.int("input_tokens") ?: 0, usage?.int("output_tokens") ?: 0),
                NativeBlocks(Provider.OPENAI, model, JsonArray(output.map<JsonObject, JsonElement> { it })), invalid))
        }
    }

    companion object {
        private val QUOTA_CODES = setOf(
            "insufficient_quota", "credit_balance_exhausted", "organization_spend_limit_exceeded",
            "project_spend_limit_exceeded", "api_key_spend_limit_exceeded", "organization_usage_limit_exceeded",
        )

        internal fun mapError(code: Int, headers: Headers, body: String): LlmError {
            val e = parseErrorBody(body)
            return mapCode(code, e.code ?: e.type, e.message, headers, e.type)
        }

        internal fun mapCode(status: Int?, code: String?, message: String?, headers: Headers?, type: String? = null): LlmError {
            val lower = message.orEmpty().lowercase()
            return when {
                status == 401 || status == 403 || code == "invalid_api_key" -> LlmError.InvalidKey(status, message)
                code == "model_not_found" || status == 404 -> LlmError.ModelNotFound(status, message)
                code in QUOTA_CODES || type == "insufficient_quota" -> LlmError.Quota(status, message)
                status == 429 || code == "rate_limit_exceeded" || code == "slow_down" || type == "rate_limit_error" ->
                    LlmError.RateLimited(status, message, headers?.let(::retryAfterSeconds))
                code == "context_length_exceeded" || "context window" in lower || "context length" in lower ->
                    LlmError.ContextTooLong(status, message)
                status == null && (code == "server_error" || code == "server_is_overloaded") -> LlmError.Server(null, message)
                status != null && status >= 500 -> LlmError.Server(status, message)
                status == 400 -> LlmError.BadRequest(status, message)
                else -> LlmError.Unknown(status, message)
            }
        }
    }
}

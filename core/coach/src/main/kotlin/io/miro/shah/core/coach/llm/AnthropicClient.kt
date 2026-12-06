package io.miro.shah.core.coach.llm

import io.miro.shah.core.coach.config.CoachModels
import io.miro.shah.core.coach.config.Provider
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Claude Messages API over raw HTTP (OkHttp; the project uses no vendor SDKs). Streaming SSE, client tools,
 * adaptive thinking (default; `thinking` is omitted) with `output_config.effort`, thinking blocks replayed
 * verbatim, `anthropic-version: 2026-10-21` (no sampling parameters). See [CoachModels] for the model rules.
 */
class AnthropicClient(
    private val apiKey: () -> String?,
    private val http: OkHttpClient = CoachHttp.defaultOkHttp(),
    baseUrl: String? = null,
) : LlmClient {
    override val provider = Provider.ANTHROPIC
    private val base: HttpUrl = (baseUrl?.takeIf { it.isNotBlank() } ?: CoachModels.ANTHROPIC_BASE_URL).toHttpUrl()
    /** Beta-only fields (fallbacks, eager tool streaming) are sent only to the official API, not to proxies. */
    private val official = base.host == "api.anthropic.com"

    override fun stream(request: LlmRequest): Flow<LlmEvent> {
        val body = requestBody(request)
        val builder = Request.Builder()
            .url(base.newBuilder().addPathSegments("v1/messages").build())
            .headers(headers())
            .header("accept", "text/event-stream")
            .post(body.toString().toRequestBody(JSON_MEDIA))
        if (body["fallbacks"] != null) builder.header("anthropic-beta", CoachModels.ANTHROPIC_FALLBACK_BETA)
        return sseFlow(http, builder.build(), ::mapError) { StreamParser(request.settings.model) }
    }

    override suspend fun listModels(): List<ModelInfo> {
        val req = Request.Builder().url(base.newBuilder().addPathSegments("v1/models").addQueryParameter("limit", "100").build())
            .headers(headers()).get().build()
        val json = CoachJson.parseToJsonElement(http.getJson(req, ::mapError)).jsonObject
        return json["data"]?.jsonArray.orEmpty().map {
            val o = it.jsonObject
            ModelInfo(o.str("id").orEmpty(), o.str("display_name"))
        }.filter { it.id.isNotEmpty() }
    }

    private fun headers(): Headers {
        val key = apiKey() ?: throw LlmException(LlmError.InvalidKey(null, "no key stored"))
        return Headers.Builder()
            .add("x-api-key", key)
            .add("anthropic-version", CoachModels.ANTHROPIC_API_VERSION)
            .add("content-type", "application/json")
            .build()
    }

    /** The JSON body (internal for contract tests). */
    internal fun requestBody(request: LlmRequest): JsonObject {
        val s = request.settings
        val preset = s.preset
        return buildJsonObject {
            put("model", s.model)
            put("max_tokens", request.maxOutputTokens ?: s.maxOutputTokens)
            put("stream", true)
            if (request.system.isNotBlank()) {
                put("system", buildJsonArray {
                    add(buildJsonObject {
                        put("type", "text"); put("text", request.system)
                        putJsonObject("cache_control") { put("type", "ephemeral") }
                    })
                })
            }
            put("messages", messages(request.items))
            if (request.tools.isNotEmpty()) {
                put("tools", buildJsonArray {
                    request.tools.forEach { t ->
                        add(buildJsonObject {
                            put("name", t.name); put("description", t.description); put("input_schema", t.schema)
                            if (official) put("eager_input_streaming", true)
                        })
                    }
                })
                put("tool_choice", buildJsonObject { put("type", if (request.allowTools) "auto" else "none") })
            }
            s.effectiveEffort?.let { e -> putJsonObject("output_config") { put("effort", e.wire) } }
            // Temperature is never sent: API version 2026-10-21 rejects sampling parameters on every model.
            if (official && preset?.serverFallback == true) put("fallbacks", "default")
        }
    }

    internal fun messages(items: List<ChatItem>): JsonArray {
        val out = ArrayList<Pair<String, MutableList<JsonElement>>>()
        fun add(role: String, blocks: List<JsonElement>) {
            if (blocks.isEmpty()) return
            val last = out.lastOrNull()
            if (last != null && last.first == role) last.second += blocks else out += role to blocks.toMutableList()
        }
        for (item in items) when (item) {
            is ChatItem.User -> add("user", listOf(textBlock(item.text)))
            is ChatItem.ToolResults -> add("user", item.results.map { r ->
                buildJsonObject {
                    put("type", "tool_result"); put("tool_use_id", r.callId); put("content", r.content)
                    if (r.isError) put("is_error", true)
                }
            })
            is ChatItem.Assistant -> {
                val native = item.native
                if (native != null && native.provider == Provider.ANTHROPIC) add("assistant", native.items.toList())
                else add("assistant", buildList {
                    if (item.text.isNotBlank()) add(textBlock(item.text))
                    item.toolCalls.forEach { c ->
                        add(buildJsonObject { put("type", "tool_use"); put("id", c.id); put("name", c.name); put("input", c.input) })
                    }
                })
            }
        }
        return JsonArray(out.map { (role, blocks) -> buildJsonObject { put("role", role); put("content", JsonArray(blocks)) } })
    }

    private fun textBlock(text: String) = buildJsonObject { put("type", "text"); put("text", text) }

    /** Accumulates one streamed message. */
    private class StreamParser(private val model: String) : SseHandler {
        private class Block(var json: JsonObject) {
            val text = StringBuilder()
            val partialJson = StringBuilder()
            val thinking = StringBuilder()
            var signature: String? = null
        }

        private val blocks = sortedMapOf<Int, Block>()
        private var stop: String? = null
        private var input = 0
        private var output = 0
        private var stopped = false

        override fun onEvent(event: SseEvent, emit: (LlmEvent) -> Unit) {
            val data = runCatching { CoachJson.parseToJsonElement(event.data).jsonObject }.getOrNull() ?: return
            when (data.str("type") ?: event.event) {
                "message_start" -> data["message"]?.jsonObject?.get("usage")?.jsonObject?.let {
                    // Cached tokens are reported separately by the API; they are counted as input so the meter
                    // (spending limits) never under-reports (cache reads are billed lower, so this errs high).
                    input = (it.int("input_tokens") ?: 0) + (it.int("cache_creation_input_tokens") ?: 0) +
                        (it.int("cache_read_input_tokens") ?: 0)
                    output = it.int("output_tokens") ?: output
                }
                "content_block_start" -> {
                    val idx = data.int("index") ?: return
                    val cb = data["content_block"]?.jsonObject ?: return
                    blocks[idx] = Block(cb)
                    if (cb.str("type") == "tool_use") emit(LlmEvent.ToolCallStarted(cb.str("id").orEmpty(), cb.str("name").orEmpty()))
                    if (cb.str("type") == "text") cb.str("text")?.takeIf { it.isNotEmpty() }?.let {
                        blocks[idx]!!.text.append(it); emit(LlmEvent.TextDelta(it))
                    }
                }
                "content_block_delta" -> {
                    val b = blocks[data.int("index") ?: return] ?: return
                    val d = data["delta"]?.jsonObject ?: return
                    when (d.str("type")) {
                        "text_delta" -> d.str("text")?.let { b.text.append(it); emit(LlmEvent.TextDelta(it)) }
                        "input_json_delta" -> d.str("partial_json")?.let { b.partialJson.append(it) }
                        "thinking_delta" -> d.str("thinking")?.let { b.thinking.append(it) }
                        "signature_delta" -> b.signature = d.str("signature")
                    }
                }
                "message_delta" -> {
                    data["delta"]?.jsonObject?.str("stop_reason")?.let { stop = it }
                    data["usage"]?.jsonObject?.int("output_tokens")?.let { output = it }
                }
                "message_stop" -> stopped = true
                "error" -> {
                    val e = data["error"]?.jsonObject
                    throw LlmException(mapStreamError(e?.str("type"), e?.str("message")))
                }
            }
        }

        override fun finish(emit: (LlmEvent) -> Unit) {
            if (!stopped) throw LlmException(LlmError.Server(null, "stream ended before message_stop"))
            val finalBlocks = blocks.values.map { b -> b to finalize(b) }
            // After a mid-output fallback, blocks before the last `fallback` block (except text) are not replayed or run.
            val lastFallback = finalBlocks.indexOfLast { it.second.str("type") == "fallback" }
            val kept = finalBlocks.filterIndexed { i, (_, json) ->
                i >= lastFallback || json.str("type") == "text" || json.str("type") == "fallback"
            }
            val text = kept.filter { it.second.str("type") == "text" }.joinToString("") { it.first.text }
            val calls = ArrayList<ToolCall>()
            val invalid = ArrayList<InvalidToolCall>()
            kept.forEach { (b, json) ->
                if (json.str("type") != "tool_use") return@forEach
                val id = json.str("id").orEmpty(); val name = json.str("name").orEmpty()
                val parsed = json["input"] as? JsonObject
                if (parsed != null) calls += ToolCall(id, name, parsed) else invalid += InvalidToolCall(id, name, b.partialJson.toString())
            }
            val reason = when (stop) {
                "end_turn", "stop_sequence" -> StopReason.END_TURN
                "tool_use" -> StopReason.TOOL_USE
                "max_tokens", "model_context_window_exceeded" -> StopReason.MAX_TOKENS
                "refusal" -> StopReason.REFUSAL
                else -> StopReason.OTHER
            }
            emit(LlmEvent.Completed(text, calls, reason, Usage(input, output),
                NativeBlocks(Provider.ANTHROPIC, model, JsonArray(kept.map { it.second })), invalid))
        }

        /** The block as the API expects it back (tool input parsed; thinking text and signature filled in). */
        private fun finalize(b: Block): JsonObject {
            val type = b.json.str("type")
            val m = b.json.toMutableMap()
            when (type) {
                "text" -> m["text"] = JsonPrimitive(b.text.toString())
                "tool_use" -> {
                    val raw = b.partialJson.toString().ifBlank { "{}" }
                    val parsed = runCatching { CoachJson.parseToJsonElement(raw) as? JsonObject }.getOrNull()
                    if (parsed != null) m["input"] = parsed else m.remove("input")
                }
                "thinking" -> {
                    m["thinking"] = JsonPrimitive(b.thinking.toString().ifEmpty { b.json.str("thinking").orEmpty() })
                    (b.signature ?: b.json.str("signature"))?.let { m["signature"] = JsonPrimitive(it) }
                }
            }
            return JsonObject(m)
        }
    }

    companion object {
        internal fun mapError(code: Int, headers: Headers, body: String): LlmError {
            val e = parseErrorBody(body)
            val msg = e.message
            val lower = msg.orEmpty().lowercase()
            return when {
                code == 401 || code == 403 || e.type == "authentication_error" || e.type == "permission_error" ->
                    LlmError.InvalidKey(code, msg)
                code == 404 || e.type == "not_found_error" -> LlmError.ModelNotFound(code, msg)
                code == 402 || e.type == "billing_error" || "credit balance" in lower || "spend" in lower && code == 429 ->
                    LlmError.Quota(code, msg)
                code == 429 || e.type == "rate_limit_error" -> LlmError.RateLimited(code, msg, retryAfterSeconds(headers))
                code == 413 || "prompt is too long" in lower || "context window" in lower -> LlmError.ContextTooLong(code, msg)
                code == 529 || code >= 500 -> LlmError.Server(code, msg)
                code == 400 -> LlmError.BadRequest(code, msg)
                else -> LlmError.Unknown(code, msg)
            }
        }

        internal fun mapStreamError(type: String?, message: String?): LlmError = when (type) {
            "overloaded_error", "api_error" -> LlmError.Server(null, message)
            "rate_limit_error" -> LlmError.RateLimited(null, message)
            "authentication_error", "permission_error" -> LlmError.InvalidKey(null, message)
            "not_found_error" -> LlmError.ModelNotFound(null, message)
            "billing_error" -> LlmError.Quota(null, message)
            "invalid_request_error" -> LlmError.BadRequest(null, message)
            else -> LlmError.Unknown(null, message)
        }
    }
}

internal fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
internal fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

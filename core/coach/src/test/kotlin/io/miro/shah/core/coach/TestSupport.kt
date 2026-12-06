package io.miro.shah.core.coach

import io.miro.shah.core.analysis.EngineEval
import io.miro.shah.core.analysis.EvalRequest
import io.miro.shah.core.analysis.PvLine
import io.miro.shah.core.analysis.Score
import io.miro.shah.core.chess.Position
import io.miro.shah.core.coach.config.Provider
import io.miro.shah.core.coach.llm.LlmClient
import io.miro.shah.core.coach.llm.LlmEvent
import io.miro.shah.core.coach.llm.LlmRequest
import io.miro.shah.core.coach.llm.ModelInfo
import io.miro.shah.core.coach.ports.CoachEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.mockwebserver.MockResponse

/** Obviously fake; no real key is ever used in tests. */
const val FAKE_KEY = "test-key-not-real-0000"

fun sseResponse(events: List<Pair<String, JsonObject>>): MockResponse = MockResponse()
    .setHeader("content-type", "text/event-stream")
    .setBody(events.joinToString("") { (name, data) -> "event: $name\ndata: $data\n\n" })

fun jsonResponse(code: Int, body: String): MockResponse =
    MockResponse().setResponseCode(code).setHeader("content-type", "application/json").setBody(body)

fun obj(block: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) = buildJsonObject(block)

/** Anthropic Messages API SSE pieces. */
object Anth {
    fun start(input: Int = 100) = "message_start" to obj {
        put("type", "message_start")
        put("message", obj {
            put("id", "msg_test"); put("type", "message"); put("role", "assistant"); put("model", "claude-sonnet-5-5")
            put("content", kotlinx.serialization.json.JsonArray(emptyList()))
            put("usage", obj { put("input_tokens", input); put("output_tokens", 1) })
        })
    }

    fun text(index: Int, vararg chunks: String) = buildList {
        add("content_block_start" to obj { put("type", "content_block_start"); put("index", index); put("content_block", obj { put("type", "text"); put("text", "") }) })
        chunks.forEach { c ->
            add("content_block_delta" to obj { put("type", "content_block_delta"); put("index", index); put("delta", obj { put("type", "text_delta"); put("text", c) }) })
        }
        add("content_block_stop" to obj { put("type", "content_block_stop"); put("index", index) })
    }

    fun thinking(index: Int, signature: String) = listOf(
        "content_block_start" to obj { put("type", "content_block_start"); put("index", index); put("content_block", obj { put("type", "thinking"); put("thinking", ""); put("signature", "") }) },
        "content_block_delta" to obj { put("type", "content_block_delta"); put("index", index); put("delta", obj { put("type", "signature_delta"); put("signature", signature) }) },
        "content_block_stop" to obj { put("type", "content_block_stop"); put("index", index) },
    )

    fun tool(index: Int, id: String, name: String, inputJson: String) = buildList {
        add("content_block_start" to obj {
            put("type", "content_block_start"); put("index", index)
            put("content_block", obj { put("type", "tool_use"); put("id", id); put("name", name); put("input", obj { }) })
        })
        val mid = inputJson.length / 2
        listOf(inputJson.substring(0, mid), inputJson.substring(mid)).forEach { part ->
            add("content_block_delta" to obj { put("type", "content_block_delta"); put("index", index); put("delta", obj { put("type", "input_json_delta"); put("partial_json", part) }) })
        }
        add("content_block_stop" to obj { put("type", "content_block_stop"); put("index", index) })
    }

    fun block(index: Int, block: JsonObject) = listOf(
        "content_block_start" to obj { put("type", "content_block_start"); put("index", index); put("content_block", block) },
        "content_block_stop" to obj { put("type", "content_block_stop"); put("index", index) },
    )

    fun stop(reason: String, output: Int = 50) = listOf(
        "message_delta" to obj { put("type", "message_delta"); put("delta", obj { put("stop_reason", reason) }); put("usage", obj { put("output_tokens", output) }) },
        "message_stop" to obj { put("type", "message_stop") },
    )

    fun message(vararg parts: List<Pair<String, JsonObject>>): MockResponse = sseResponse(listOf(start()) + parts.toList().flatten())
}

/** OpenAI Responses API SSE pieces. */
object OAI {
    fun messageItem(id: String, text: String) = obj {
        put("type", "message"); put("id", id); put("role", "assistant"); put("status", "completed")
        put("content", kotlinx.serialization.json.JsonArray(listOf(obj { put("type", "output_text"); put("text", text) })))
    }

    fun callItem(id: String, callId: String, name: String, args: String) = obj {
        put("type", "function_call"); put("id", id); put("call_id", callId); put("name", name); put("arguments", args); put("status", "completed")
    }

    fun reasoningItem(id: String, encrypted: String) = obj {
        put("type", "reasoning"); put("id", id); put("encrypted_content", encrypted)
        put("summary", kotlinx.serialization.json.JsonArray(emptyList()))
    }

    fun stream(items: List<JsonObject>, status: String = "completed", incomplete: String? = null, textChunks: Map<String, List<String>> = emptyMap()): MockResponse {
        val ev = ArrayList<Pair<String, JsonObject>>()
        ev += "response.created" to obj { put("type", "response.created"); put("response", obj { put("id", "resp_1"); put("status", "in_progress") }) }
        items.forEachIndexed { i, item ->
            val added = if (item["type"].toString() == "\"function_call\"") JsonObject(item + ("arguments" to kotlinx.serialization.json.JsonPrimitive(""))) else item
            ev += "response.output_item.added" to obj { put("type", "response.output_item.added"); put("output_index", i); put("item", added) }
            textChunks[(item["id"] as kotlinx.serialization.json.JsonPrimitive).content]?.forEach { c ->
                ev += "response.output_text.delta" to obj { put("type", "response.output_text.delta"); put("output_index", i); put("content_index", 0); put("delta", c) }
            }
            ev += "response.output_item.done" to obj { put("type", "response.output_item.done"); put("output_index", i); put("item", item) }
        }
        val type = if (status == "completed") "response.completed" else "response.incomplete"
        ev += type to obj {
            put("type", type)
            put("response", obj {
                put("id", "resp_1"); put("status", status)
                put("output", kotlinx.serialization.json.JsonArray(items))
                if (incomplete != null) put("incomplete_details", obj { put("reason", incomplete) })
                put("usage", obj { put("input_tokens", 90); put("output_tokens", 40) })
            })
        }
        return sseResponse(ev)
    }
}

/** Scripted model for harness tests: each call gets the next script entry; requests are recorded. */
class FakeLlm(private vararg val script: (LlmRequest) -> List<LlmEvent>) : LlmClient {
    override val provider = Provider.ANTHROPIC
    val requests = ArrayList<LlmRequest>()
    override fun stream(request: LlmRequest): Flow<LlmEvent> = flow {
        requests += request
        val step = script.getOrNull(requests.size - 1) ?: error("model called ${requests.size} times; script has ${script.size}")
        step(request).forEach { emit(it) }
    }
    override suspend fun listModels() = listOf(ModelInfo("fake", null))
}

/**
 * Engine stand-in: fixed answers per position (by FEN prefix), else a quiet "+0.3" line whose first move is the first
 * legal move. Shaped like Stockfish output; no real engine runs in unit tests.
 */
class FakeEngine(private val answers: Map<String, (Position) -> EngineEval> = emptyMap()) : CoachEngine {
    val calls = ArrayList<String>()
    override suspend fun evaluate(fen: String, request: EvalRequest): EngineEval {
        calls += fen
        val pos = Position.fromFen(fen)
        answers.entries.firstOrNull { fen.startsWith(it.key) }?.let { return it.value(pos) }
        val m = pos.legalMoves().first().uci
        return EngineEval(pos.fen, listOf(PvLine(1, Score.Cp(30), listOf(m), 18)))
    }
}

/**
 * The mock server as a loopback URL. `server.url("/")` uses the reverse-DNS host name (on some machines not
 * "localhost"), which the custom-endpoint rule (https only, except this phone) would rightly reject.
 */
fun localUrl(server: okhttp3.mockwebserver.MockWebServer): String = "http://127.0.0.1:${server.port}/"

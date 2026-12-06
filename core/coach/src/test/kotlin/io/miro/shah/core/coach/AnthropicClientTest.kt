package io.miro.shah.core.coach

import io.miro.shah.core.coach.config.CoachModels
import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.config.Effort
import io.miro.shah.core.coach.config.Provider
import io.miro.shah.core.coach.llm.AnthropicClient
import io.miro.shah.core.coach.llm.ChatItem
import io.miro.shah.core.coach.llm.LlmError
import io.miro.shah.core.coach.llm.LlmEvent
import io.miro.shah.core.coach.llm.LlmException
import io.miro.shah.core.coach.llm.LlmRequest
import io.miro.shah.core.coach.llm.StopReason
import io.miro.shah.core.coach.llm.ToolResult
import io.miro.shah.core.coach.tools.CoachToolbox
import io.miro.shah.core.coach.ports.CoachPorts
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class AnthropicClientTest {
    private val server = MockWebServer()
    private val settings = CoachSettings(provider = Provider.ANTHROPIC, effort = Effort.HIGH, temperature = 0.7)
    private val tools = CoachToolbox(CoachPorts()).specs
    private lateinit var client: AnthropicClient

    @Before fun setUp() { server.start(); client = AnthropicClient({ FAKE_KEY }, baseUrl = server.url("/").toString()) }
    @After fun tearDown() = server.shutdown()

    private fun request(items: List<ChatItem> = listOf(ChatItem.User("Why was Bd3 bad?")), allowTools: Boolean = true) =
        LlmRequest("You are a coach.", items, tools, settings, allowTools)

    @Test fun requestShape_headersBodyToolsEffort_noTemperature() = runBlocking {
        server.enqueue(Anth.message(Anth.text(0, "Hi"), Anth.stop("end_turn")))
        client.stream(request()).toList()
        val r = server.takeRequest()
        assertEquals("/v1/messages", r.path)
        assertEquals(FAKE_KEY, r.getHeader("x-api-key"))
        assertEquals(CoachModels.ANTHROPIC_API_VERSION, r.getHeader("anthropic-version"))
        assertEquals("2026-10-21", r.getHeader("anthropic-version"))
        assertNull("no beta header for a custom endpoint", r.getHeader("anthropic-beta"))
        val body = Json.parseToJsonElement(r.body.readUtf8()).jsonObject
        assertEquals("claude-sonnet-5-5", body["model"]!!.jsonPrimitive.content)
        assertEquals("true", body["stream"].toString())
        assertEquals(settings.maxOutputTokens.toString(), body["max_tokens"].toString())
        assertEquals("high", body["output_config"]!!.jsonObject["effort"]!!.jsonPrimitive.content)
        assertFalse("sampling parameters are rejected on API version 2026-10-21", "temperature" in body)
        assertFalse("thinking is adaptive by default; never sent", "thinking" in body)
        assertEquals("auto", body["tool_choice"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        val sys = body["system"]!!.jsonArray[0].jsonObject
        assertEquals("You are a coach.", sys["text"]!!.jsonPrimitive.content)
        assertEquals("ephemeral", sys["cache_control"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        val t = body["tools"]!!.jsonArray.map { it.jsonObject }
        assertEquals(tools.map { it.name }, t.map { it["name"]!!.jsonPrimitive.content })
        assertTrue(t.all { "input_schema" in it && "description" in it })
        assertTrue(t.none { "eager_input_streaming" in it })
        assertFalse("fallbacks" in body)
        val msg = body["messages"]!!.jsonArray.single().jsonObject
        assertEquals("user", msg["role"]!!.jsonPrimitive.content)
    }

    @Test fun officialEndpoint_addsServerFallbackAndEagerToolStreaming_notForHaiku() {
        val official = AnthropicClient({ FAKE_KEY })
        val body = official.requestBody(request())
        assertEquals("default", body["fallbacks"]!!.jsonPrimitive.content)
        assertTrue(body["tools"]!!.jsonArray.all { it.jsonObject["eager_input_streaming"].toString() == "true" })
        val haiku = official.requestBody(LlmRequest("s", listOf(ChatItem.User("x")), emptyList(), settings.copy(modelId = "claude-haiku-5-5")))
        assertFalse("Haiku 5.5 has no server-side fallback", "fallbacks" in haiku)
        assertFalse("no tools -> no tool_choice", "tool_choice" in haiku)
        val last = official.requestBody(request(allowTools = false))
        assertEquals("none", last["tool_choice"]!!.jsonObject["type"]!!.jsonPrimitive.content)
    }

    @Test fun streaming_textToolUseAndThinking_parsed() = runBlocking {
        server.enqueue(Anth.message(
            Anth.thinking(0, "sig-abc"),
            Anth.text(1, "Let me ", "ask the engine."),
            Anth.tool(2, "toolu_1", "analyse_position", """{"fen": "8/8/8/8/8/8/8/K6k w - - 0 1", "lines": 2}"""),
            Anth.stop("tool_use", 77),
        ))
        val events = client.stream(request()).toList()
        val deltas = events.filterIsInstance<LlmEvent.TextDelta>().joinToString("") { it.text }
        assertEquals("Let me ask the engine.", deltas)
        assertEquals("analyse_position", events.filterIsInstance<LlmEvent.ToolCallStarted>().single().name)
        val done = events.last() as LlmEvent.Completed
        assertEquals(StopReason.TOOL_USE, done.stopReason)
        assertEquals(77, done.usage.outputTokens)
        assertEquals(100, done.usage.inputTokens)
        val call = done.toolCalls.single()
        assertEquals("toolu_1", call.id)
        assertEquals("8/8/8/8/8/8/8/K6k w - - 0 1", call.input["fen"]!!.jsonPrimitive.content)
        val native = done.native!!.items.map { it.jsonObject }
        assertEquals(listOf("thinking", "text", "tool_use"), native.map { it["type"]!!.jsonPrimitive.content })
        assertEquals("sig-abc", native[0]["signature"]!!.jsonPrimitive.content)
        assertEquals("2", native[2]["input"]!!.jsonObject["lines"].toString())
    }

    @Test fun toolCallRoundTrip_replaysNativeBlocksAndToolResult() = runBlocking {
        server.enqueue(Anth.message(Anth.thinking(0, "sig-1"), Anth.tool(1, "toolu_9", "get_profile", "{}"), Anth.stop("tool_use")))
        server.enqueue(Anth.message(Anth.text(0, "You often leave pieces unprotected."), Anth.stop("end_turn")))
        val first = client.stream(request()).toList().last() as LlmEvent.Completed
        val items = listOf(
            ChatItem.User("What should I study?"),
            ChatItem.Assistant(first.text, first.toolCalls, first.native),
            ChatItem.ToolResults(listOf(ToolResult("toolu_9", "get_profile", """{"games_analysed":20}"""))),
        )
        val second = client.stream(request(items)).toList().last() as LlmEvent.Completed
        assertEquals(StopReason.END_TURN, second.stopReason)
        assertEquals("You often leave pieces unprotected.", second.text)
        server.takeRequest()
        val body = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        val msgs = body["messages"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("user", "assistant", "user"), msgs.map { it["role"]!!.jsonPrimitive.content })
        val assistant = msgs[1]["content"]!!.jsonArray.map { it.jsonObject }
        assertEquals("thinking block replayed with its signature", "sig-1", assistant[0]["signature"]!!.jsonPrimitive.content)
        assertEquals("tool_use", assistant[1]["type"]!!.jsonPrimitive.content)
        val result = msgs[2]["content"]!!.jsonArray.single().jsonObject
        assertEquals("tool_result", result["type"]!!.jsonPrimitive.content)
        assertEquals("toolu_9", result["tool_use_id"]!!.jsonPrimitive.content)
    }

    @Test fun messages_mergeConsecutiveUserTurns_andConvertOtherProviderTurns() {
        val other = io.miro.shah.core.coach.llm.NativeBlocks(Provider.OPENAI, "gpt-6.2-sol", JsonArray(listOf(obj { put("type", "reasoning") })))
        val msgs = client.messages(listOf(
            ChatItem.User("a"),
            ChatItem.Assistant("calling", listOf(io.miro.shah.core.coach.llm.ToolCall("c1", "get_profile", JsonObject(emptyMap()))), other),
            ChatItem.ToolResults(listOf(ToolResult("c1", "get_profile", "{}", isError = true))),
            ChatItem.User("b"),
        )).map { it.jsonObject }
        assertEquals(listOf("user", "assistant", "user"), msgs.map { it["role"]!!.jsonPrimitive.content })
        val asst = msgs[1]["content"]!!.jsonArray.map { it.jsonObject["type"]!!.jsonPrimitive.content }
        assertEquals("OpenAI reasoning items are not sent to Anthropic", listOf("text", "tool_use"), asst)
        val user = msgs[2]["content"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("tool_result", "text"), user.map { it["type"]!!.jsonPrimitive.content })
        assertEquals("true", user[0]["is_error"].toString())
    }

    @Test fun refusal_andFallbackBoundary() = runBlocking {
        server.enqueue(Anth.message(Anth.text(0, ""), Anth.stop("refusal")))
        assertEquals(StopReason.REFUSAL, (client.stream(request()).toList().last() as LlmEvent.Completed).stopReason)

        // Mid-output fallback: a tool_use before the fallback block is neither run nor replayed; text is kept.
        server.enqueue(Anth.message(
            Anth.text(0, "Partial "),
            Anth.tool(1, "toolu_old", "get_profile", "{}"),
            Anth.block(2, obj { put("type", "fallback"); put("from", obj { put("model", "claude-sonnet-5-5") }); put("to", obj { put("model", "claude-sonnet-5") }) }),
            Anth.text(3, "answer."),
            Anth.stop("end_turn"),
        ))
        val done = client.stream(request()).toList().last() as LlmEvent.Completed
        assertTrue(done.toolCalls.isEmpty())
        assertEquals("Partial answer.", done.text)
        assertEquals(listOf("text", "fallback", "text"), done.native!!.items.map { it.jsonObject["type"]!!.jsonPrimitive.content })
    }

    private fun errorOf(response: MockResponse): LlmError = runBlocking {
        server.enqueue(response)
        try { client.stream(request()).toList(); fail("expected an error"); throw AssertionError() } catch (e: LlmException) { e.error }
    }

    private fun apiError(code: Int, type: String, message: String) =
        jsonResponse(code, """{"type":"error","error":{"type":"$type","message":"$message"},"request_id":"req_1"}""")

    @Test fun errorMapping() {
        assertTrue(errorOf(apiError(401, "authentication_error", "invalid x-api-key")) is LlmError.InvalidKey)
        assertTrue(errorOf(apiError(403, "permission_error", "nope")) is LlmError.InvalidKey)
        assertTrue(errorOf(apiError(404, "not_found_error", "model: claude-x")) is LlmError.ModelNotFound)
        val rl = errorOf(apiError(429, "rate_limit_error", "slow down").setHeader("retry-after", "17"))
        assertTrue(rl is LlmError.RateLimited); assertEquals(17L, (rl as LlmError.RateLimited).retryAfterSeconds)
        assertTrue(errorOf(apiError(400, "invalid_request_error", "Your credit balance is too low to access the API")) is LlmError.Quota)
        assertTrue(errorOf(apiError(402, "billing_error", "billing")) is LlmError.Quota)
        assertTrue(errorOf(apiError(400, "invalid_request_error", "prompt is too long: 1200000 tokens")) is LlmError.ContextTooLong)
        assertTrue(errorOf(apiError(529, "overloaded_error", "Overloaded")) is LlmError.Server)
        assertTrue(errorOf(apiError(400, "invalid_request_error", "messages: bad")) is LlmError.BadRequest)
        // Error event in the middle of a 200 stream.
        val mid = errorOf(sseResponse(listOf(Anth.start()) + Anth.text(0, "Hel") +
            listOf("error" to obj { put("type", "error"); put("error", obj { put("type", "overloaded_error"); put("message", "Overloaded") }) })))
        assertTrue(mid is LlmError.Server)
        // Stream cut before message_stop.
        assertTrue(errorOf(sseResponse(listOf(Anth.start()) + Anth.text(0, "Hel"))) is LlmError.Server)
        // Nothing listening (connection refused): no network.
        val refused = runBlocking {
            try { AnthropicClient({ FAKE_KEY }, baseUrl = "http://127.0.0.1:1/").stream(request()).toList(); null }
            catch (e: LlmException) { e.error }
        }
        assertTrue(refused.toString(), refused is LlmError.NoNetwork)
    }

    @Test fun errorDetailNeverContainsKey() {
        val e = errorOf(apiError(401, "authentication_error", "invalid x-api-key"))
        assertFalse(e.toString().contains(FAKE_KEY))
    }

    @Test fun noKeyStored_isInvalidKeyWithoutNetwork() = runBlocking {
        val none = AnthropicClient({ null }, baseUrl = server.url("/").toString())
        try { none.stream(request()).toList(); fail() } catch (e: LlmException) { assertTrue(e.error is LlmError.InvalidKey) }
        assertEquals(0, server.requestCount)
    }

    @Test fun listModels() = runBlocking {
        server.enqueue(jsonResponse(200, """{"data":[{"type":"model","id":"claude-sonnet-5-5","display_name":"Claude Sonnet 5.5"},{"type":"model","id":"claude-haiku-5-5","display_name":"Claude Haiku 5.5"}],"has_more":false}"""))
        val models = client.listModels()
        assertEquals(listOf("claude-sonnet-5-5", "claude-haiku-5-5"), models.map { it.id })
        val r = server.takeRequest()
        assertEquals("/v1/models?limit=100", r.path)
        assertEquals(FAKE_KEY, r.getHeader("x-api-key"))
    }
}

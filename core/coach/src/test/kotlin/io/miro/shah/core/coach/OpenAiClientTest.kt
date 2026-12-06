package io.miro.shah.core.coach

import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.config.Effort
import io.miro.shah.core.coach.config.Provider
import io.miro.shah.core.coach.llm.ChatItem
import io.miro.shah.core.coach.llm.LlmError
import io.miro.shah.core.coach.llm.LlmEvent
import io.miro.shah.core.coach.llm.LlmException
import io.miro.shah.core.coach.llm.LlmRequest
import io.miro.shah.core.coach.llm.OpenAiClient
import io.miro.shah.core.coach.llm.StopReason
import io.miro.shah.core.coach.llm.ToolResult
import io.miro.shah.core.coach.ports.CoachPorts
import io.miro.shah.core.coach.tools.CoachToolbox
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class OpenAiClientTest {
    private val server = MockWebServer()
    private val settings = CoachSettings(provider = Provider.OPENAI, effort = Effort.LOW, temperature = 0.4)
    private val tools = CoachToolbox(CoachPorts()).specs
    private lateinit var client: OpenAiClient

    @Before fun setUp() { server.start(); client = OpenAiClient({ FAKE_KEY }, baseUrl = server.url("/").toString()) }
    @After fun tearDown() = server.shutdown()

    private fun request(items: List<ChatItem> = listOf(ChatItem.User("Explain my last game")), s: CoachSettings = settings, allowTools: Boolean = true) =
        LlmRequest("You are a coach.", items, tools, s, allowTools)

    @Test fun requestShape() = runBlocking {
        server.enqueue(OAI.stream(listOf(OAI.messageItem("msg_1", "Hi")), textChunks = mapOf("msg_1" to listOf("Hi"))))
        client.stream(request()).toList()
        val r = server.takeRequest()
        assertEquals("/v1/responses", r.path)
        assertEquals("Bearer $FAKE_KEY", r.getHeader("authorization"))
        val body = Json.parseToJsonElement(r.body.readUtf8()).jsonObject
        assertEquals("gpt-6.2-sol", body["model"]!!.jsonPrimitive.content)
        assertEquals("false", body["store"].toString())
        assertEquals("true", body["stream"].toString())
        assertEquals("reasoning.encrypted_content", body["include"]!!.jsonArray.single().jsonPrimitive.content)
        assertEquals("low", body["reasoning"]!!.jsonObject["effort"]!!.jsonPrimitive.content)
        assertFalse("GPT-6.2: omit temperature on Responses", "temperature" in body)
        assertEquals(settings.maxOutputTokens.toString(), body["max_output_tokens"].toString())
        assertEquals("auto", body["tool_choice"]!!.jsonPrimitive.content)
        val input = body["input"]!!.jsonArray.map { it.jsonObject }
        assertEquals("developer", input[0]["role"]!!.jsonPrimitive.content)
        assertEquals("You are a coach.", input[0]["content"]!!.jsonPrimitive.content)
        assertEquals("user", input[1]["role"]!!.jsonPrimitive.content)
        val t = body["tools"]!!.jsonArray.map { it.jsonObject }
        assertTrue(t.all { it["type"]!!.jsonPrimitive.content == "function" && "parameters" in it })
        assertEquals(tools.map { it.name }, t.map { it["name"]!!.jsonPrimitive.content })

        val old = client.requestBody(request(s = settings.copy(modelId = "gpt-4.1"), allowTools = false))
        assertEquals("0.4", old["temperature"].toString())
        assertFalse("reasoning" in old)
        assertEquals("none", old["tool_choice"]!!.jsonPrimitive.content)
    }

    @Test fun streaming_textAndFunctionCall() = runBlocking {
        server.enqueue(OAI.stream(listOf(
            OAI.reasoningItem("rs_1", "ENCRYPTED"),
            OAI.messageItem("msg_1", "Checking."),
            OAI.callItem("fc_1", "call_1", "get_game", """{"game_id":"g42"}"""),
        ), textChunks = mapOf("msg_1" to listOf("Check", "ing."))))
        val events = client.stream(request()).toList()
        assertEquals("Checking.", events.filterIsInstance<LlmEvent.TextDelta>().joinToString("") { it.text })
        assertEquals("call_1", events.filterIsInstance<LlmEvent.ToolCallStarted>().single().id)
        val done = events.last() as LlmEvent.Completed
        assertEquals(StopReason.TOOL_USE, done.stopReason)
        assertEquals("g42", done.toolCalls.single().input["game_id"]!!.jsonPrimitive.content)
        assertEquals(40, done.usage.outputTokens)
        assertEquals(3, done.native!!.items.size)
    }

    @Test fun roundTrip_replaysOutputItemsAndSendsFunctionCallOutput() = runBlocking {
        server.enqueue(OAI.stream(listOf(OAI.reasoningItem("rs_1", "ENC"), OAI.callItem("fc_1", "call_1", "get_profile", "{}"))))
        server.enqueue(OAI.stream(listOf(OAI.messageItem("msg_2", "Work on forks.")), textChunks = mapOf("msg_2" to listOf("Work on forks."))))
        val first = client.stream(request()).toList().last() as LlmEvent.Completed
        val items = listOf(
            ChatItem.User("What should I study?"),
            ChatItem.Assistant(first.text, first.toolCalls, first.native),
            ChatItem.ToolResults(listOf(ToolResult("call_1", "get_profile", """{"games_analysed":3}"""))),
        )
        val second = client.stream(request(items)).toList().last() as LlmEvent.Completed
        assertEquals("Work on forks.", second.text)
        assertEquals(StopReason.END_TURN, second.stopReason)
        server.takeRequest()
        val input = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["input"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("developer", "user"), input.take(2).map { it["role"]!!.jsonPrimitive.content })
        assertEquals("reasoning", input[2]["type"]!!.jsonPrimitive.content)
        assertEquals("ENC", input[2]["encrypted_content"]!!.jsonPrimitive.content)
        assertEquals("function_call", input[3]["type"]!!.jsonPrimitive.content)
        assertEquals("function_call_output", input[4]["type"]!!.jsonPrimitive.content)
        assertEquals("call_1", input[4]["call_id"]!!.jsonPrimitive.content)
    }

    @Test fun incompleteAtCap_isMaxTokens_andBadArgumentsAreInvalidCalls() = runBlocking {
        server.enqueue(OAI.stream(listOf(OAI.messageItem("m", "Half")), status = "incomplete", incomplete = "max_output_tokens"))
        assertEquals(StopReason.MAX_TOKENS, (client.stream(request()).toList().last() as LlmEvent.Completed).stopReason)
        server.enqueue(OAI.stream(listOf(OAI.callItem("fc", "call_x", "get_game", """{"game_id": "g1"""))))
        val done = client.stream(request()).toList().last() as LlmEvent.Completed
        assertTrue(done.toolCalls.isEmpty())
        assertEquals("call_x", done.invalidToolCalls.single().id)
    }

    private fun errorOf(response: MockResponse): LlmError = runBlocking {
        server.enqueue(response)
        try { client.stream(request()).toList(); fail(); throw AssertionError() } catch (e: LlmException) { e.error }
    }

    private fun apiError(code: Int, type: String?, codeStr: String?, message: String) = jsonResponse(code,
        """{"error":{"message":"$message","type":${type?.let { "\"$it\"" } ?: "null"},"param":null,"code":${codeStr?.let { "\"$it\"" } ?: "null"}}}""")

    @Test fun errorMapping() {
        assertTrue(errorOf(apiError(401, "invalid_request_error", "invalid_api_key", "Incorrect API key provided")) is LlmError.InvalidKey)
        assertTrue(errorOf(apiError(404, "invalid_request_error", "model_not_found", "The model does not exist")) is LlmError.ModelNotFound)
        assertTrue(errorOf(apiError(429, "insufficient_quota", "credit_balance_exhausted", "You exceeded your current quota")) is LlmError.Quota)
        assertTrue(errorOf(apiError(429, "insufficient_quota", null, "quota")) is LlmError.Quota)
        assertTrue(errorOf(apiError(429, "rate_limit_error", "slow_down", "Slow down")) is LlmError.RateLimited)
        assertTrue(errorOf(apiError(429, null, null, "Rate limit reached for requests")) is LlmError.RateLimited)
        assertTrue(errorOf(apiError(400, "invalid_request_error", "context_length_exceeded", "too long")) is LlmError.ContextTooLong)
        assertTrue(errorOf(apiError(503, "service_unavailable_error", "server_is_overloaded", "busy")) is LlmError.Server)
        val failed = errorOf(sseResponse(listOf("response.failed" to obj {
            put("type", "response.failed"); put("response", obj { put("status", "failed"); put("error", obj { put("code", "server_error"); put("message", "boom") }) })
        })))
        assertTrue(failed is LlmError.Server)
        assertTrue(errorOf(sseResponse(listOf("error" to obj { put("type", "error"); put("code", "rate_limit_exceeded"); put("message", "slow") }))) is LlmError.RateLimited)
    }

    @Test fun listModels() = runBlocking {
        server.enqueue(jsonResponse(200, """{"object":"list","data":[{"id":"gpt-6.2-sol","object":"model"},{"id":"gpt-6-luna","object":"model"}]}"""))
        assertEquals(listOf("gpt-6.2-sol", "gpt-6-luna"), client.listModels().map { it.id })
        assertEquals("/v1/models", server.takeRequest().path)
    }
}

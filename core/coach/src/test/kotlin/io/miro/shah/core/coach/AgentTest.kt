package io.miro.shah.core.coach

import io.miro.shah.core.coach.agent.AgentLimits
import io.miro.shah.core.coach.agent.CoachAction
import io.miro.shah.core.coach.agent.CoachAgent
import io.miro.shah.core.coach.agent.CoachAttachment
import io.miro.shah.core.coach.agent.CoachEvent
import io.miro.shah.core.coach.agent.CoachMode
import io.miro.shah.core.coach.agent.CoachSession
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.config.Dialect
import io.miro.shah.core.coach.config.Provider
import io.miro.shah.core.coach.llm.AnthropicClient
import io.miro.shah.core.coach.llm.ChatItem
import io.miro.shah.core.coach.llm.InvalidToolCall
import io.miro.shah.core.coach.llm.LlmError
import io.miro.shah.core.coach.llm.LlmEvent
import io.miro.shah.core.coach.llm.LlmException
import io.miro.shah.core.coach.llm.StopReason
import io.miro.shah.core.coach.llm.ToolCall
import io.miro.shah.core.coach.llm.Usage
import io.miro.shah.core.coach.ports.LiveGameCheck
import io.miro.shah.core.coach.security.InMemorySecretStore
import io.miro.shah.core.coach.llm.LlmClientFactory
import io.miro.shah.core.analysis.EngineEval
import io.miro.shah.core.analysis.EvalRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentTest {
    private val settings = CoachSettings(provider = Provider.ANTHROPIC, language = CoachLanguage.EN,
        sharing = io.miro.shah.core.coach.trust.DataSharing.all(Provider.ANTHROPIC))
    private val fen = Fixtures.AFTER_NF3.fen

    private fun completed(text: String = "", calls: List<ToolCall> = emptyList(), stop: StopReason = if (calls.isEmpty()) StopReason.END_TURN else StopReason.TOOL_USE,
                          invalid: List<InvalidToolCall> = emptyList()) =
        LlmEvent.Completed(text, calls, stop, Usage(100, 50), null, invalid)

    private fun analyse(id: String = "t1") = ToolCall(id, "analyse_position", obj { put("fen", fen) })

    @Test fun toolLoop_groundedAnswer() = runBlocking {
        val llm = FakeLlm(
            { listOf(LlmEvent.TextDelta("Let me check. "), LlmEvent.ToolCallStarted("t1", "analyse_position"), completed("Let me check. ", listOf(analyse()))) },
            { req ->
                val result = (req.items.last() as ChatItem.ToolResults).results.single()
                assertTrue(result.content.contains("\"eval\":\"+0.3\""))
                val answer = "The engine likes 2... Nc6 3. Bb5 a6 here, White is only +0.3. Not +2.5 as people say. Avoid 2... Qh4 3. Qxh7 ideas."
                answer.chunked(7).map { LlmEvent.TextDelta(it) } + completed(answer)
            },
        )
        val engine = FakeEngine(Fixtures.engineAnswers)
        val session = CoachSession()
        val events = CoachAgent(llm, settings, Fixtures.ports(engine)).ask(session, "Who is better here?", CoachAttachment(fen = fen)).toList()
        assertTrue(events.first() is CoachEvent.Thinking)
        assertTrue(events.any { it is CoachEvent.ToolRunning && it.tool == "analyse_position" && it.label == "Asking the engine…" })
        val done = events.last() as CoachEvent.Done
        val text = done.reply.text
        assertEquals(text, events.filterIsInstance<CoachEvent.Text>().joinToString("") { it.text }.trim())
        assertTrue(text, text.contains("2... Nc6 3. Bb5 a6") && text.contains("+0.3"))
        assertTrue("invented eval removed", text.contains("Not [?] as"))
        assertTrue("illegal line removed", text.contains("[illegal moves removed]"))
        assertTrue(done.reply.lines.single().engineBacked)
        assertEquals(2, done.reply.issues.size)
        assertEquals(listOf("analyse_position"), done.reply.toolsUsed)
        assertEquals(2, done.reply.steps)
        assertEquals(CoachMode.AI, done.reply.mode)
        assertEquals(listOf(fen), engine.calls)
        // Tools were offered, the system prompt is the coach persona, the attachment reached the model.
        assertTrue(llm.requests[0].tools.size == 8 && llm.requests[0].allowTools)
        assertTrue(llm.requests[0].system.contains("Never help during a live game"))
        assertTrue((llm.requests[0].items.first() as ChatItem.User).text.contains("position FEN $fen"))
        // Session memory: user, assistant(tool call), tool results, assistant(answer).
        assertEquals(listOf("User", "Assistant", "ToolResults", "Assistant"), session.items.map { it::class.simpleName })
    }

    @Test fun stepCap_lastStepHasToolsDisabled() = runBlocking {
        val llm = FakeLlm(
            { listOf(completed("", listOf(analyse("a")))) },
            { listOf(completed("", listOf(analyse("b")))) },
        )
        val session = CoachSession()
        val events = CoachAgent(llm, settings, Fixtures.ports(), limits = AgentLimits(maxSteps = 2)).ask(session, "Analyse").toList()
        assertTrue(llm.requests[0].allowTools)
        assertFalse(llm.requests[1].allowTools)
        val done = events.last() as CoachEvent.Done
        assertTrue(done.reply.stoppedEarly)
        // The ignored tool call was answered so the session stays valid.
        val last = session.items.last() as ChatItem.ToolResults
        assertTrue(last.results.single().isError)
    }

    @Test fun tooManyToolCallsAndInvalidJson_answeredWithErrors() = runBlocking {
        val calls = (1..6).map { analyse("t$it") }
        val llm = FakeLlm(
            { listOf(completed("", calls, invalid = listOf(InvalidToolCall("bad", "get_game", "{\"game_id\": \"g1")))) },
            { listOf(completed("Done.")) },
        )
        val engine = FakeEngine(Fixtures.engineAnswers)
        val session = CoachSession()
        CoachAgent(llm, settings, Fixtures.ports(engine), limits = AgentLimits(maxToolCallsPerStep = 4)).ask(session, "x").toList()
        val results = (session.items[2] as ChatItem.ToolResults).results
        assertEquals(7, results.size)
        assertEquals(4, engine.calls.size)
        assertTrue(results.drop(4).all { it.isError })
        assertTrue(results.last().content.contains("INVALID_JSON"))
    }

    @Test fun liveGame_refusedWithoutCallingTheModel() = runBlocking {
        val llm = FakeLlm()
        val s = settings.copy(language = CoachLanguage.AR, dialect = Dialect.IRAQI)
        val e1 = CoachAgent(llm, s, Fixtures.ports()).ask(CoachSession(), "دا ألعب هسه بمباراة، شنو أحسن نقلة؟").toList()
        val r1 = (e1.single() as CoachEvent.Done).reply
        assertTrue(r1.liveGameRefusal)
        assertTrue(r1.text.contains("ما أساعد"))
        val ports = Fixtures.ports().copy(liveGame = LiveGameCheck { f, _ -> f == fen })
        val e2 = CoachAgent(llm, settings, ports).ask(CoachSession(), "Best move?", CoachAttachment(fen = fen)).toList()
        assertTrue((e2.single() as CoachEvent.Done).reply.liveGameRefusal)
        assertTrue(llm.requests.isEmpty())
    }

    @Test fun refusal_maxTokens_andProviderErrors() = runBlocking {
        val refused = CoachAgent(FakeLlm({ listOf(completed("", listOf(analyse()), StopReason.REFUSAL)) }), settings, Fixtures.ports())
        val session = CoachSession()
        val f1 = refused.ask(session, "x").toList().last() as CoachEvent.Failed
        assertTrue(f1.error is LlmError.Refused)
        assertTrue("tool from a refused turn is never run", (session.items.last() as ChatItem.ToolResults).results.single().isError)

        val cut = CoachAgent(FakeLlm({ listOf(completed("", listOf(analyse()), StopReason.MAX_TOKENS)) }), settings, Fixtures.ports())
        val f2 = cut.ask(CoachSession(), "x").toList().last() as CoachEvent.Failed
        assertTrue(f2.error is LlmError.Truncated)

        val bad = object : io.miro.shah.core.coach.llm.LlmClient by FakeLlm() {
            override fun stream(request: io.miro.shah.core.coach.llm.LlmRequest) =
                kotlinx.coroutines.flow.flow<LlmEvent> { throw LlmException(LlmError.InvalidKey(401, "invalid x-api-key")) }
        }
        val f3 = CoachAgent(bad, settings, Fixtures.ports()).ask(CoachSession(), "x").toList().last() as CoachEvent.Failed
        assertEquals("Your AI key was rejected. Check it in Settings.", f3.message)
        assertEquals(listOf(CoachAction.SetUpKey), f3.actions)
    }

    @Test fun cancellation_closesDanglingToolCalls() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val slowEngine = io.miro.shah.core.coach.ports.CoachEngine { _, _: EvalRequest ->
            started.complete(Unit); kotlinx.coroutines.awaitCancellation()
        }
        val llm = FakeLlm({ listOf(completed("", listOf(analyse()))) })
        val session = CoachSession()
        val job = async { CoachAgent(llm, settings, Fixtures.ports().copy(engine = slowEngine)).ask(session, "x").toList() }
        withTimeout(5_000) { started.await() }
        job.cancelAndJoin()
        val last = session.items.last() as ChatItem.ToolResults
        assertTrue(last.results.single().content.contains("cancelled"))
    }

    @Test fun sessionLimit_asksForNewChat() = runBlocking {
        val session = CoachSession(items = List(3) { ChatItem.User("q$it") })
        val ev = CoachAgent(FakeLlm(), settings, Fixtures.ports(), limits = AgentLimits(maxUserTurns = 3)).ask(session, "again").toList()
        val f = ev.single() as CoachEvent.Failed
        assertTrue(f.error is LlmError.ContextTooLong)
        assertEquals(listOf(CoachAction.NewChat), f.actions)
    }

    @Test fun sessionSnapshot_roundTripsThroughJson() = runBlocking {
        val llm = FakeLlm({ listOf(completed("", listOf(analyse()))) }, { listOf(completed("Fine.")) })
        val session = CoachSession()
        CoachAgent(llm, settings, Fixtures.ports()).ask(session, "x").toList()
        val json = Json.encodeToString(io.miro.shah.core.coach.agent.SessionSnapshot.serializer(), session.snapshot())
        val back = CoachSession.restore(Json.decodeFromString(io.miro.shah.core.coach.agent.SessionSnapshot.serializer(), json))
        assertEquals(session.items, back.items)
        assertTrue(back.ledger.knowsPawns(0.3))
    }

    /** End to end with the real Anthropic client against a mock server: tool round trip through HTTP. */
    @Test fun endToEnd_anthropicOverMockServer() = runBlocking {
        val server = MockWebServer().apply { start() }
        try {
            server.enqueue(Anth.message(Anth.thinking(0, "sig-x"),
                Anth.tool(1, "toolu_7", "explain_move", """{"fen":"$fen","move":"Qh4"}"""), Anth.stop("tool_use")))
            server.enqueue(Anth.message(Anth.text(0, "2... Qh4 leaves your queen on h4 with no defender: 3. Nxh4 wins it. "),
                Anth.text(1, "Play 2... Nc6 instead."), Anth.stop("end_turn")))
            val secrets = InMemorySecretStore().apply { put(Provider.ANTHROPIC, FAKE_KEY) }
            val s = settings.copy(baseUrl = localUrl(server))
            val coach = Coach({ s }, LlmClientFactory(secrets), Fixtures.ports())
            val events = coach.ask(CoachSession(), "Why was Qh4 bad?").toList()
            val done = events.last() as CoachEvent.Done
            assertTrue(done.reply.text, done.reply.text.startsWith("2... Qh4 leaves your queen"))
            assertTrue(done.reply.issues.isEmpty())
            assertEquals(listOf("explain_move"), done.reply.toolsUsed)
            server.takeRequest()
            val second = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
            val msgs = second["messages"]!!.jsonArray.map { it.jsonObject }
            val toolResult = msgs[2]["content"]!!.jsonArray.single().jsonObject
            assertEquals("toolu_7", toolResult["tool_use_id"]!!.jsonPrimitive.content)
            assertTrue(toolResult["content"]!!.jsonPrimitive.content.contains("\"class\":\"blunder\""))
            assertEquals("sig-x", msgs[1]["content"]!!.jsonArray[0].jsonObject["signature"]!!.jsonPrimitive.content)
        } finally {
            server.shutdown()
        }
    }

    @Test fun coachFacade_usesTemplateWithoutKey() = runBlocking {
        val coach = Coach({ settings }, LlmClientFactory(InMemorySecretStore()), Fixtures.ports())
        assertFalse(coach.usesAi())
        val session = CoachSession()
        val done = coach.ask(session, "Explain my last game").toList().single() as CoachEvent.Done
        assertEquals(CoachMode.TEMPLATE, done.reply.mode)
        assertTrue(done.reply.text.contains("2... Qh4"))
        assertEquals(2, session.items.size)
    }
}

package io.miro.shah.core.coach

import io.miro.shah.core.coach.agent.CoachAction
import io.miro.shah.core.coach.agent.CoachAgent
import io.miro.shah.core.coach.agent.CoachEvent
import io.miro.shah.core.coach.agent.CoachSession
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.config.CoachModels
import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.config.Provider
import io.miro.shah.core.coach.llm.ChatItem
import io.miro.shah.core.coach.llm.ConnectionResult
import io.miro.shah.core.coach.llm.ConnectionTester
import io.miro.shah.core.coach.llm.LlmClientFactory
import io.miro.shah.core.coach.llm.LlmError
import io.miro.shah.core.coach.llm.LlmErrorText
import io.miro.shah.core.coach.llm.LlmEvent
import io.miro.shah.core.coach.llm.LlmException
import io.miro.shah.core.coach.llm.LlmRequest
import io.miro.shah.core.coach.llm.StopReason
import io.miro.shah.core.coach.llm.ToolCall
import io.miro.shah.core.coach.llm.Usage
import io.miro.shah.core.coach.security.InMemorySecretStore
import io.miro.shah.core.coach.tools.CoachToolbox
import io.miro.shah.core.coach.grounding.EvidenceLedger
import io.miro.shah.core.coach.trust.CoachDiagnostics
import io.miro.shah.core.coach.trust.CoachPrices
import io.miro.shah.core.coach.trust.DataSharing
import io.miro.shah.core.coach.trust.EndpointValidator
import io.miro.shah.core.coach.trust.EndpointValidator.Problem
import io.miro.shah.core.coach.trust.InMemoryTrustStore
import io.miro.shah.core.coach.trust.LimitKind
import io.miro.shah.core.coach.trust.MeteredLlmClient
import io.miro.shah.core.coach.trust.Minimizer
import io.miro.shah.core.coach.trust.NameBook
import io.miro.shah.core.coach.trust.SharingCategory
import io.miro.shah.core.coach.trust.SpendingLimits
import io.miro.shah.core.coach.trust.UsageGuard
import io.miro.shah.core.coach.trust.UsageLedger
import io.miro.shah.core.coach.trust.formatUsd
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TrustTest {
    private val utc: () -> ZoneId = { ZoneOffset.UTC }
    private fun at(y: Int, m: Int, d: Int, h: Int = 12) = LocalDateTime.of(y, m, d, h, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    private val shareAll = CoachSettings(provider = Provider.ANTHROPIC, language = CoachLanguage.EN, sharing = DataSharing.all(Provider.ANTHROPIC))

    private fun done(text: String = "Fine.", usage: Usage = Usage(1_000, 500), calls: List<ToolCall> = emptyList()) =
        LlmEvent.Completed(text, calls, if (calls.isEmpty()) StopReason.END_TURN else StopReason.TOOL_USE, usage, null)

    // ------------------------------------------------------------------ prices and meter math

    @Test fun prices_everyPresetListed_andMathInMicroDollars() {
        Provider.entries.forEach { p -> CoachModels.presets(p).forEach { assertNotNull(it.id, CoachPrices.price(p, it.id)) } }
        // Sonnet 5.5: 1,000 × $2/M + 500 × $10/M = $0.002 + $0.005 = 7,000 µ$.
        assertEquals(7_000L, CoachPrices.estimate(Provider.ANTHROPIC, "claude-sonnet-5-5", Usage(1_000, 500)).micros)
        // GPT-6.2 Astra: 1M in × $8 + 100k out × $40/M = $8 + $4.
        assertEquals(12_000_000L, CoachPrices.estimate(Provider.OPENAI, "gpt-6.2-astra", 1_000_000, 100_000).micros)
        // Haiku 5.5 switches to the long-context price above 100K input tokens.
        assertEquals(10_000L + 500L, CoachPrices.estimate(Provider.ANTHROPIC, "claude-haiku-5-5", 100_000, 1_000).micros)
        assertEquals(52_501L, CoachPrices.estimate(Provider.ANTHROPIC, "claude-haiku-5-5", 100_001, 1_000).micros)
        // Unknown ids are priced at the provider's dearest model (Opus 5.5 for Anthropic) and flagged.
        val unknown = CoachPrices.estimate(Provider.ANTHROPIC, "claude-future-9", Usage(1_000, 1_000))
        assertFalse(unknown.known)
        assertEquals(CoachPrices.estimate(Provider.ANTHROPIC, "claude-opus-5-5", Usage(1_000, 1_000)).micros, unknown.micros)
        assertEquals("$0.0070", formatUsd(7_000)); assertEquals("$0.250", formatUsd(250_000)); assertEquals("$12.00", formatUsd(12_000_000))
    }

    @Test fun ledger_aggregatesDayAndMonth_prunesOldDays_andPersists() {
        var now = at(2026, 12, 1)
        val store = InMemoryTrustStore()
        val ledger = UsageLedger(store, { now }, utc)
        ledger.recordQuestion()
        ledger.recordCall(Provider.ANTHROPIC, "claude-sonnet-5-5", Usage(1_000, 500), 7_000)
        ledger.recordCall(Provider.ANTHROPIC, "claude-sonnet-5-5", Usage(2_000, 100), 5_000)
        now = at(2026, 12, 6)
        ledger.recordQuestion()
        ledger.recordCall(Provider.OPENAI, "gpt-6-luna", Usage(10_000, 1_000), 1_500)
        val today = ledger.todayTotals()
        assertEquals(1, today.questions); assertEquals(1, today.requests); assertEquals(1_500L, today.costMicros)
        val month = ledger.monthTotals()
        assertEquals(2, month.questions); assertEquals(3, month.requests)
        assertEquals(13_000L, month.inputTokens); assertEquals(1_600L, month.outputTokens); assertEquals(13_500L, month.costMicros)
        assertEquals(2, month.byModel.getValue("ANTHROPIC/claude-sonnet-5-5").requests)
        // A fresh ledger over the same store sees the same numbers (survives app restarts).
        assertEquals(13_500L, UsageLedger(store, { now }, utc).monthTotals().costMicros)
        // A new month starts at zero; days older than ~2 months are dropped.
        now = at(2027, 1, 2)
        assertEquals(0L, ledger.monthTotals().costMicros)
        now = at(2027, 3, 1); ledger.recordQuestion()
        assertFalse(store.read(UsageLedger.KEY)!!.contains("2026-12-01"))
    }

    // ------------------------------------------------------------------ hard stop

    @Test fun guard_dailyQuestionLimit_isAHardStop() {
        val guard = UsageGuard(UsageLedger(clock = { at(2026, 12, 6) }, zone = utc)) { SpendingLimits(dailyQuestions = 2) }
        guard.beginQuestion(); guard.beginQuestion()
        val e = try { guard.beginQuestion(); null } catch (x: LlmException) { x.error }
        assertTrue(e is LlmError.LimitReached && e.limit == LimitKind.DAILY_QUESTIONS)
        assertEquals(2, guard.ledger.todayTotals().questions) // the refused question is not counted
        assertTrue(LlmErrorText.chat(e!!, CoachLanguage.EN).contains("2 AI questions"))
        assertTrue(LlmErrorText.chat(e, CoachLanguage.AR).contains("⁦2⁩"))
    }

    @Test fun guard_reservesWorstCase_refusesBeforeTheCap_andSettlesRealUsage() {
        val ledger = UsageLedger(clock = { at(2026, 12, 6) }, zone = utc)
        // $0.10 a day. Worst case of one call: ~small input + 8,192 output × $10/M ≈ $0.083.
        val guard = UsageGuard(ledger) { SpendingLimits(dailyUsd = 0.10, monthlyUsd = 10.0) }
        val req = LlmRequest("sys", listOf(ChatItem.User("hi")), emptyList(), shareAll)
        val r = guard.reserve(Provider.ANTHROPIC, "claude-sonnet-5-5", req)
        assertTrue(r.micros in 80_000..90_000)
        // While the first call is in flight a second one could pass the cap: refused, nothing sent.
        val second = try { guard.reserve(Provider.ANTHROPIC, "claude-sonnet-5-5", req); null } catch (x: LlmException) { x.error }
        assertTrue(second is LlmError.LimitReached && second.limit == LimitKind.DAILY_COST)
        assertEquals(7_000L, guard.settle(r, Usage(1_000, 500)))
        assertEquals(7_000L, ledger.todayTotals().costMicros)
        guard.reserve(Provider.ANTHROPIC, "claude-sonnet-5-5", req) // fits again after settling
        // Monthly cap and pause.
        val monthly = UsageGuard(ledger) { SpendingLimits(dailyUsd = 5.0, monthlyUsd = 0.05) }
        assertTrue((runCatching { monthly.reserve(Provider.ANTHROPIC, "claude-sonnet-5-5", req) }.exceptionOrNull() as LlmException).error
            .let { it is LlmError.LimitReached && it.limit == LimitKind.MONTHLY_COST })
        val paused = UsageGuard(ledger) { SpendingLimits(paused = true) }
        assertTrue(paused.questionBlock()?.limit == LimitKind.PAUSED)
    }

    @Test fun guard_noLimitChoicesTurnEachCapOff_butPauseStillStops() {
        val ledger = UsageLedger(clock = { at(2026, 12, 6) }, zone = utc)
        val off = SpendingLimits(dailyQuestions = SpendingLimits.NO_LIMIT, dailyUsd = 0.0, monthlyUsd = 0.0)
        val guard = UsageGuard(ledger) { off }
        repeat(500) { guard.beginQuestion() }
        assertEquals(500, ledger.todayTotals().questions)
        val req = LlmRequest("sys", listOf(ChatItem.User("hi")), emptyList(), shareAll)
        repeat(5) { guard.settle(guard.reserve(Provider.ANTHROPIC, "claude-sonnet-5-5", req), Usage(1_000_000, 8_000)) }
        assertTrue(ledger.todayTotals().costMicros > SpendingLimits().monthlyMicros) // past the old caps, still allowed
        assertTrue(SpendingLimits.NO_LIMIT in SpendingLimits.QUESTION_CHOICES && 0.0 in SpendingLimits.DAILY_USD_CHOICES &&
            0.0 in SpendingLimits.MONTHLY_USD_CHOICES)
        assertEquals(LimitKind.PAUSED, UsageGuard(ledger) { off.copy(paused = true) }.questionBlock()?.limit)
        // The defaults are unchanged: conservative caps until he changes them.
        assertEquals(SpendingLimits(30, 1.0, 10.0, false), SpendingLimits())
    }

    @Test fun courseCallsCanRunPastTheDailyCapAndStillRespectPauseAndMonthlySpend() {
        val ledger = UsageLedger(clock = { at(2026, 12, 6) }, zone = utc)
        var limits = SpendingLimits(dailyQuestions = 1, dailyUsd = 0.01, monthlyUsd = 10.0)
        val guard = UsageGuard(ledger) { limits }
        guard.beginQuestion()
        val request = LlmRequest("sys", listOf(ChatItem.User("design")), emptyList(), shareAll, maxOutputTokens = 32_000)
        fun reserve() = guard.reserve(Provider.OPENAI, "gpt-6.2-astra", request, enforceDailyCost = false)
        val reservation = reserve()
        assertTrue(reservation.micros > limits.dailyMicros)
        guard.settle(reservation, Usage(800, 500))
        assertEquals(1, ledger.todayTotals().requests)
        assertEquals(1, ledger.todayTotals().questions)
        limits = limits.copy(monthlyUsd = 0.10)
        assertEquals(LimitKind.MONTHLY_COST, (runCatching { reserve() }.exceptionOrNull() as LlmException)
            .error.let { it as LlmError.LimitReached }.limit)
        limits = limits.copy(paused = true)
        assertEquals(LimitKind.PAUSED, (runCatching { reserve() }.exceptionOrNull() as LlmException)
            .error.let { it as LlmError.LimitReached }.limit)
    }

    @Test fun limitReached_midTurn_stopsWithoutCallingTheModelAgain() = runBlocking {
        val ledger = UsageLedger(clock = { at(2026, 12, 6) }, zone = utc)
        val guard = UsageGuard(ledger) { SpendingLimits(dailyUsd = 0.10) }
        val fen = Fixtures.AFTER_NF3.fen
        val inner = FakeLlm(
            { listOf(done("", Usage(5_000, 2_000), listOf(ToolCall("t1", "analyse_position", obj { put("fen", fen) })))) },
            { listOf(done("never")) },
        )
        val client = MeteredLlmClient(inner, shareAll, guard, null)
        val events = CoachAgent(client, shareAll, Fixtures.ports(), guard = guard).ask(CoachSession(), "Best move?").toList()
        val failed = events.last() as CoachEvent.Failed
        assertTrue(failed.error is LlmError.LimitReached)
        assertTrue(CoachAction.UseBasic in failed.actions)
        assertEquals("second model call was refused locally", 1, inner.requests.size)
        assertEquals(1, ledger.todayTotals().requests)
    }

    // ------------------------------------------------------------------ consent gating (M20)

    @Test fun noConsent_noRequestIsBuiltOrSent() = runBlocking {
        val server = MockWebServer().apply { start() }
        try {
            val secrets = InMemorySecretStore().apply { put(Provider.ANTHROPIC, FAKE_KEY) }
            val s = CoachSettings(provider = Provider.ANTHROPIC, language = CoachLanguage.EN, baseUrl = localUrl(server))
            val guard = UsageGuard(UsageLedger(zone = utc)) { SpendingLimits() }
            val coach = Coach({ s }, LlmClientFactory(secrets, guard = guard), Fixtures.ports())
            val session = CoachSession()
            val ev = coach.ask(session, "Explain my last game").toList().single() as CoachEvent.Failed
            assertTrue(ev.error is LlmError.ConsentNeeded)
            assertEquals(listOf(CoachAction.SetUpKey, CoachAction.UseBasic), ev.actions)
            assertTrue(ev.message.startsWith("Nothing was sent"))
            assertEquals(0, server.requestCount)
            assertTrue("session untouched", session.items.isEmpty())
            assertEquals("not counted as a question", 0, guard.ledger.todayTotals().questions)

            // The agent itself refuses too (defence in depth), and so does the metered client.
            val fake = FakeLlm({ listOf(done()) })
            val agentEv = CoachAgent(fake, s, Fixtures.ports()).ask(CoachSession(), "hi").toList().single()
            assertTrue((agentEv as CoachEvent.Failed).error is LlmError.ConsentNeeded)
            assertEquals(0, fake.requests.size)
            val metered = MeteredLlmClient(fake, s, null, null)
            val thrown = runCatching { metered.stream(LlmRequest("", listOf(ChatItem.User("x")), emptyList(), s)).toList() }.exceptionOrNull()
            assertTrue((thrown as LlmException).error is LlmError.ConsentNeeded)
            assertEquals(0, fake.requests.size)

            // "Test connection" sends only "ping": allowed without consent, still metered.
            server.enqueue(Anth.message(Anth.text(0, "pong"), Anth.stop("end_turn", 2)))
            val result = ConnectionTester().test(LlmClientFactory(secrets, guard = guard).create(s)!!, s)
            assertTrue(result is ConnectionResult.Ok)
            assertEquals(1, guard.ledger.todayTotals().requests)
        } finally {
            server.shutdown()
        }
    }

    @Test fun sharingCategories_filterTools_andSharedThisTurn() = runBlocking {
        val positionsOnly = shareAll.copy(sharing = DataSharing(listOf(Provider.ANTHROPIC)))
        val tb = CoachToolbox(Fixtures.ports(), sharing = positionsOnly.sharing)
        val names = tb.specs.map { it.name }
        assertFalse("get_game" in names); assertFalse("list_recent_games" in names); assertFalse("get_profile" in names)
        assertTrue("analyse_position" in names)
        val refused = tb.execute(ToolCall("c1", "get_game", obj { put("game_id", "g1") }), EvidenceLedger())
        assertTrue(refused.isError); assertTrue(refused.content.contains("not allowed"))
        assertFalse(refused.content.contains("Opponent_A"))

        // The profile is neither in the system prompt nor fetched when not shared.
        val llm = FakeLlm({ req ->
            assertTrue(req.system.contains("Student profile: not shared"))
            assertFalse(req.system.contains("690"))
            assertTrue(req.tools.none { it.name == "get_game" })
            listOf(done())
        })
        val reply = (CoachAgent(llm, positionsOnly, Fixtures.ports(), Fixtures.profile).ask(CoachSession(), "hi").toList().last() as CoachEvent.Done).reply
        assertEquals(setOf(SharingCategory.QUESTIONS_AND_POSITIONS), reply.shared)
        assertTrue(reply.namesHidden)
    }

    // ------------------------------------------------------------------ minimiser (M21)

    @Test fun minimizer_pseudonymisesNamesAndIds_stripsLinks_restoresOnPhone() = runBlocking {
        val tb = CoachToolbox(Fixtures.ports(), sharing = shareAll.sharing.copy(playerNames = false))
        val book = NameBook()
        val m = Minimizer(keepNames = false, book = book, ownNames = listOf("ShahTester"))
        val listed = tb.execute(ToolCall("c1", "list_recent_games", obj { }), EvidenceLedger(), m)
        val game = Json.parseToJsonElement(listed.content).jsonObject["games"]!!.jsonArray.single().jsonObject
        assertEquals("opponent-1", game["white"]!!.jsonPrimitive.content)
        assertEquals(Minimizer.STUDENT, game["black"]!!.jsonPrimitive.content)
        assertEquals("game-1", game["id"]!!.jsonPrimitive.content)
        assertFalse(listed.content.contains("Opponent_A")); assertFalse(listed.content.contains("ShahTester"))
        // The model's alias resolves back to the real game; moves are untouched.
        val got = tb.execute(ToolCall("c2", "get_game", obj { put("game_id", "game-1") }), EvidenceLedger(), m)
        assertFalse(got.isError)
        assertTrue(got.content.contains("Qh4"))
        assertFalse(got.content.contains("Opponent_A"))
        // Free text: names → aliases, links and "chess.com" removed; display restores the opponent only.
        assertEquals("I lost to opponent-1, see [link] on ", m.text("I lost to Opponent_A, see https://www.chess.com/game/live/1 on chess.com"))
        assertEquals("the-student played well", m.text("ShahTester played well"))
        assertEquals("Opponent_A attacked early.", m.restore("opponent-1 attacked early."))
        // Pseudonyms survive a snapshot/restore of the chat.
        assertEquals("opponent-1", Minimizer(false, NameBook(book.snapshot())).text("Opponent_A"))
        // With names allowed, nothing is replaced.
        val keep = Minimizer(keepNames = true, ownNames = listOf("ShahTester"))
        assertEquals("ShahTester vs Opponent_A", keep.text("ShahTester vs Opponent_A"))
    }

    @Test fun minimizer_agentSendsAliases_andShowsRealNames() = runBlocking {
        val s = shareAll.copy(sharing = shareAll.sharing.copy(playerNames = false))
        val llm = FakeLlm(
            { listOf(done("", calls = listOf(ToolCall("t1", "list_recent_games", obj { })))) },
            { req ->
                val user = req.items.first() as ChatItem.User
                assertEquals("How did I do against opponent-1?", user.text)
                val result = (req.items.last() as ChatItem.ToolResults).results.single().content
                assertFalse(result.contains("Opponent_A"))
                listOf(LlmEvent.TextDelta("You lost to opponent-1. "), done("You lost to opponent-1. "))
            },
        )
        // The opponent's name in the question is only known after the first game list, so register it up front here.
        val session = CoachSession()
        Minimizer(false, session.names).name("Opponent_A", own = false)
        val events = CoachAgent(llm, s, Fixtures.ports(), ownNames = listOf("ShahTester")).ask(session, "How did I do against Opponent_A?").toList()
        val reply = (events.last() as CoachEvent.Done).reply
        assertEquals("You lost to Opponent_A.", reply.text)
        assertTrue(SharingCategory.GAME_HISTORY in reply.shared)
        assertFalse(SharingCategory.PLAYER_NAMES in reply.shared)
    }

    // ------------------------------------------------------------------ custom endpoint (R6)

    @Test fun endpointValidation() {
        fun ok(s: String) = EndpointValidator.validate(s) as EndpointValidator.Result.Valid
        fun bad(s: String?) = (EndpointValidator.validate(s) as EndpointValidator.Result.Invalid).problem
        assertEquals("https://proxy.example.org/v1/", ok("  https://proxy.example.org/v1 ").url)
        assertEquals("http://localhost:8080/", ok("http://localhost:8080").url)
        assertTrue(ok("http://127.0.0.1:11434/").local)
        assertEquals(Problem.NOT_HTTPS, bad("http://proxy.example.org/"))
        assertEquals(Problem.NOT_HTTPS, bad("http://10.0.2.2:8080/"))
        assertEquals(Problem.NOT_HTTPS, bad("ftp://example.org/"))
        assertEquals(Problem.NOT_A_URL, bad("proxy.example.org"))
        assertEquals(Problem.NOT_A_URL, bad("https://"))
        assertEquals(Problem.HAS_CREDENTIALS, bad("https://user:secret@example.org/"))
        assertEquals(Problem.HAS_QUERY, bad("https://example.org/v1?key=abc"))
        assertEquals(Problem.EMPTY, bad("  "))
        assertEquals("official", EndpointValidator.label(null))
        assertEquals("proxy.example.org", EndpointValidator.label("https://proxy.example.org/v1"))
        // The factory never builds a client for an invalid endpoint.
        val f = LlmClientFactory(InMemorySecretStore().apply { put(Provider.OPENAI, FAKE_KEY) })
        val s = CoachSettings(provider = Provider.OPENAI, baseUrl = "http://proxy.example.org/")
        assertNull(f.create(s)); assertEquals(Problem.NOT_HTTPS, f.endpointProblem(s))
        assertNotNull(f.create(s.copy(baseUrl = "https://proxy.example.org/")))
    }

    // ------------------------------------------------------------------ diagnostics (M24)

    @Test fun diagnostics_recordCalls_withoutContentOrKeys() = runBlocking {
        val server = MockWebServer().apply { start() }
        try {
            val secrets = InMemorySecretStore().apply { put(Provider.ANTHROPIC, FAKE_KEY) }
            val diag = CoachDiagnostics(InMemoryTrustStore(), capacity = 3)
            val guard = UsageGuard(UsageLedger(zone = utc)) { SpendingLimits() }
            val s = shareAll.copy(baseUrl = localUrl(server))
            server.enqueue(Anth.message(Anth.text(0, "The secret answer text."), Anth.stop("end_turn", 50)))
            server.enqueue(jsonResponse(429, """{"type":"error","error":{"type":"rate_limit_error","message":"slow down"}}"""))
            val coach = Coach({ s }, LlmClientFactory(secrets, guard = guard, diagnostics = diag), Fixtures.ports())
            coach.ask(CoachSession(), "A private question?").toList()
            coach.ask(CoachSession(), "Another one?").toList()
            val calls = diag.calls
            assertEquals(2, calls.size)
            assertEquals("RateLimited 429", calls[0].error)
            assertEquals("claude-sonnet-5-5", calls[1].model)
            assertEquals(50, calls[1].outputTokens)
            assertEquals("127.0.0.1", calls[1].endpoint)
            val report = diag.report("0.1.0", ZoneOffset.UTC)
            listOf(FAKE_KEY, "secret answer", "private question", "slow down").forEach { assertFalse(it, report.contains(it)) }
            assertTrue(report.contains("RateLimited 429"))
            repeat(5) { diag.record(calls[0]) }
            assertEquals(3, diag.calls.size)
        } finally {
            server.shutdown()
        }
    }

    @Test fun sharingModel_defaultsToNothing() {
        val d = DataSharing()
        assertFalse(d.allows(Provider.ANTHROPIC)); assertFalse(d.allows(Provider.OPENAI))
        assertFalse(d.gameHistory || d.profile || d.playerNames)
        val a = d.allow(Provider.OPENAI, true).with(SharingCategory.GAME_HISTORY, true)
        assertTrue(a.allows(Provider.OPENAI)); assertFalse(a.allows(Provider.ANTHROPIC)); assertTrue(a.gameHistory)
        assertFalse(a.allow(Provider.OPENAI, false).allows(Provider.OPENAI))
        val json = Json { ignoreUnknownKeys = true }
        // Settings saved before this version (no sharing/limits fields) load with nothing shared and default limits.
        val old = json.decodeFromString(CoachSettings.serializer(), """{"provider":"ANTHROPIC","modelId":null}""")
        assertFalse(old.sharing.allows(Provider.ANTHROPIC)); assertEquals(30, old.limits.dailyQuestions)
        assertEquals(JsonPrimitive("x"), JsonPrimitive("x"))
    }

    @Test fun anthropicCachedTokensCountAsInput_soTheMeterNeverUnderReports() = runBlocking {
        val server = MockWebServer().apply { start() }
        try {
            val start = "message_start" to obj {
                put("type", "message_start")
                put("message", obj {
                    put("id", "m"); put("type", "message"); put("role", "assistant"); put("model", "claude-sonnet-5-5")
                    put("content", kotlinx.serialization.json.JsonArray(emptyList()))
                    put("usage", obj { put("input_tokens", 10); put("cache_creation_input_tokens", 200); put("cache_read_input_tokens", 300); put("output_tokens", 1) })
                })
            }
            server.enqueue(sseResponse(listOf(start) + Anth.text(0, "hi") + Anth.stop("end_turn", 5)))
            val client = io.miro.shah.core.coach.llm.AnthropicClient({ FAKE_KEY }, baseUrl = localUrl(server))
            val done = client.stream(LlmRequest("", listOf(ChatItem.User("x")), emptyList(), shareAll)).toList().last() as LlmEvent.Completed
            assertEquals(510, done.usage.inputTokens); assertEquals(5, done.usage.outputTokens)
        } finally {
            server.shutdown()
        }
    }

    @Test fun estimateInputTokens_isConservative() {
        val s = shareAll
        val latin = UsageGuard.estimateInputTokens(LlmRequest("", listOf(ChatItem.User("a".repeat(3_000))), emptyList(), s))
        val arabic = UsageGuard.estimateInputTokens(LlmRequest("", listOf(ChatItem.User("ش".repeat(3_000))), emptyList(), s))
        assertEquals(1_064L, latin)
        assertEquals(1_564L, arabic)
        if (arabic <= latin) fail("Arabic must count as more tokens")
    }
}

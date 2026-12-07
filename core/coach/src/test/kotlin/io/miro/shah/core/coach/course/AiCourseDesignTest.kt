package io.miro.shah.core.coach.course

import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.config.Effort
import io.miro.shah.core.coach.config.Provider
import io.miro.shah.core.coach.llm.LlmClient
import io.miro.shah.core.coach.llm.LlmEvent
import io.miro.shah.core.coach.llm.LlmError
import io.miro.shah.core.coach.llm.LlmException
import io.miro.shah.core.coach.llm.ChatItem
import io.miro.shah.core.coach.llm.LlmRequest
import io.miro.shah.core.coach.llm.ModelInfo
import io.miro.shah.core.coach.llm.StopReason
import io.miro.shah.core.coach.llm.Usage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import io.miro.shah.core.coach.trust.CoachPrices
import io.miro.shah.core.coach.trust.UsageGuard
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class AiCourseDesignTest {
    private val pack = CourseFactPack(
        profile = mapOf("rating" to "800"),
        facts = listOf(CourseFact("f1", "rating_context", mapOf("rating" to "800")), CourseFact("f2", "pattern_rate", mapOf("count" to "3", "games" to "2"))),
        candidates = listOf(
            CourseCandidate("lesson:S1.C1.L01", "lesson", "Checks", emptyMap()),
            CourseCandidate("moment:g1:8", "moment", "Your game · move 12", mapOf(
                "fen" to "8/8/8/8/8/8/4K3/4k3 w - - 0 1", "moves" to "e2e3 g1f3 e1g1", "san" to "Ke3 Nf3 O-O", "loss" to "3",
            )),
            CourseCandidate("puzzle:q", "puzzle", "Pin", mapOf("rating" to "1120", "san" to "Qxd5")),
        ),
    )

    private fun draft(candidate: String = "lesson:S1.C1.L01", fact: String = "f1") = DesignedCourse(
        goal = "Build a safer scan at rating 800", whyFactIds = listOf(fact),
        chapters = listOf(DesignedChapter("Start", listOf(fact), listOf(DesignedItem(candidate, "This fits the record", "Check the opponent's reply", "Find the safe move", listOf(fact))))),
    )

    @Test fun parserAndContractKeepCandidateAndFactReferences() {
        val parsed = CourseDesignJson.parse(CourseDesignJson.encode(draft()))
        assertEquals("lesson:S1.C1.L01", parsed.chapters.single().items.single().candidateId)
        assertEquals(null, CourseDesignValidator.validate(parsed, pack))
        assertTrue(CourseDesignPrompt.render(pack).contains("candidateId"))
    }

    @Test fun persistedDesignRoundTripsWithoutChangingTheContract() {
        val saved = CourseDesignJson.encode(draft())
        val restored = CourseDesignJson.parse(saved)
        assertEquals(draft(), restored)
        assertEquals(CoachLanguage.EN, restored.writtenLanguage)
        val localized = CourseDesignJson.parse(CourseDesignJson.encode(draft().copy(language = CoachLanguage.AR)))
        assertEquals(CoachLanguage.AR, localized.writtenLanguage)
    }

    @Test fun validatorRejectsInventedCandidateFenMoveAndNumber() {
        val bad = draft(candidate = "lesson:invented").copy(
            goal = "Win 999 points",
            chapters = listOf(DesignedChapter("Start", listOf("f1"), listOf(DesignedItem(
                "lesson:invented", "Play e2e4", "Use 999", "Position 8/8/8/8/8/8/4K3/4k3 w - - 0 1", listOf("f1"),
            )))),
        )
        val failure = CourseDesignValidator.validate(bad, pack)
        assertNotNull(failure)
        assertTrue(failure!!.reasons.any { it.contains("unknown candidate") })
        assertTrue(failure.reasons.any { it.contains("invented number") })
    }

    @Test fun validatorRejectsUnknownFactsAndUnbackedMove() {
        val bad = draft(fact = "f404").copy(
            chapters = listOf(DesignedChapter("Start", listOf("f404"), listOf(DesignedItem(
                "moment:g1:8", "Play a1a2", "Watch", "Check", listOf("f404"),
            )))),
        )
        val failure = CourseDesignValidator.validate(bad, pack)
        assertTrue(failure!!.reasons.any { it.contains("f404") })
        assertTrue(failure.reasons.any { it.contains("invents move") })
    }

    @Test fun fakeLlmGetsOneRepairRetryThenFallsBack() = runTest {
        val first = CourseDesignJson.encode(draft(candidate = "lesson:invented"))
        val second = CourseDesignJson.encode(draft())
        val fake = FakeClient(listOf(first, second))
        val prepared = CourseDesignRequest(pack, CoachSettings(provider = Provider.OPENAI, language = CoachLanguage.EN))
        val result = CourseDesigner(fake, timeoutMs = 5_000).design(prepared)
        assertEquals(2, result.attempts)
        assertEquals("lesson:S1.C1.L01", result.course!!.chapters.single().items.single().candidateId)
        assertTrue((fake.requests.last().items.single() as ChatItem.User).text.contains("unknown candidate"))
    }

    @Test fun fakeLlmFailureIsSafeFallback() = runTest {
        val result = CourseDesigner(FakeClient(listOf("{\"goal\":\"no\"}")), timeoutMs = 5_000)
            .design(CourseDesignRequest(pack, CoachSettings()))
        assertTrue(result.course == null)
        assertEquals(CourseDesignProblem.REJECTED, result.failure?.problem)
        assertTrue(result.failure!!.reasons.isNotEmpty())
    }

    @Test fun validatesGoalNumbersAndUsesOnlySelectedCandidateNumbers() {
        val badGoal = draft().copy(goal = "Reach 999 points")
        assertTrue(CourseDesignValidator.validate(badGoal, pack)!!.reasons.single().contains("goal has invented number 999"))
        val moment = draft(candidate = "moment:g1:8")
        val puzzle = draft(candidate = "puzzle:q")
        assertEquals(null, CourseDesignValidator.validate(moment.withReason("Look at move 12."), pack))
        assertEquals(null, CourseDesignValidator.validate(puzzle.withReason("Puzzle rating 1,120."), pack))
        assertTrue(CourseDesignValidator.validate(moment.withReason("Puzzle rating 1120."), pack)!!.reasons.single().contains("1120"))
        assertTrue(CourseDesignValidator.validate(moment.copy(goal = "Aim at 1120"), pack)!!.reasons.single().contains("goal"))
    }

    @Test fun validatesSanWithoutRejectingSquaresOrArabicCopy() {
        val moment = draft(candidate = "moment:g1:8")
        assertEquals(null, CourseDesignValidator.validate(moment.withReason("Compare Nf3 and O-O. Look at f3 and d5."), pack))
        assertEquals(null, CourseDesignValidator.validate(moment.withReason("Castling is shown as 0-0."), pack))
        assertEquals(null, CourseDesignValidator.validate(draft(candidate = "puzzle:q").withReason("Try Qxd5."), pack))
        val invented = CourseDesignValidator.validate(moment.withReason("Play Qxd5, Nd2, O-O-O or exd5."), pack)!!
        listOf("Qxd5", "Nd2", "O-O-O", "exd5").forEach { assertTrue(invented.reasons.any { issue -> issue.endsWith(it) }) }
        val ar = DesignedCourse("حسّن دفاعك", listOf("f1"), listOf(DesignedChapter(
            "انتبه إلى المركز", listOf("f1"),
            listOf(DesignedItem("moment:g1:8", "راجع النقلة ١٢", "لاحظ المربع d5 ثم جرّب Nf3", "اشرح دفاعك", listOf("f1"))),
        )))
        assertEquals(null, CourseDesignValidator.validate(ar, pack, CoachLanguage.AR))
        assertNotNull(CourseDesignValidator.validate(ar.copy(goal = "حسّن تقييمك ٩٩٩"), pack, CoachLanguage.AR))
        assertNotNull(CourseDesignValidator.validate(ar.withReason("Play Nf3"), pack, CoachLanguage.AR))
    }

    @Test fun promptUsesAppLanguageOnBothPasses() = runTest {
        val fake = FakeClient(listOf(CourseDesignJson.encode(draft())))
        val prepared = CourseDesignRequest(pack, CoachSettings(provider = Provider.ANTHROPIC, language = CoachLanguage.AR))
        val result = CourseDesigner(fake).design(prepared)
        assertEquals(CourseDesignProblem.REJECTED, result.failure?.problem)
        assertEquals(2, fake.requests.size)
        assertTrue(fake.requests.all { (it.items.single() as ChatItem.User).text.contains("Modern Standard Arabic (ar)") })
        assertTrue(CourseDesignPrompt.render(pack, CoachLanguage.EN).contains("English (en)"))
    }

    @Test fun highEffortLeavesRoomForThinkingOnBothProvidersAndWaitsPastThirtySeconds() = runTest {
        for (provider in listOf(Provider.ANTHROPIC, Provider.OPENAI)) {
            val config = CoachSettings(provider = provider, effort = Effort.HIGH, maxOutputTokens = 4_096, language = CoachLanguage.EN)
            val prepared = CourseDesignRequest(pack, config)
            val fake = FakeClient(listOf(CourseDesignJson.encode(draft())), latency = 75_000)
            assertNotNull(CourseDesigner(fake).design(prepared).course)
            assertEquals(32_000, fake.requests.single().maxOutputTokens)
        }
    }

    @Test fun costUsesTheSerializedRequestAndBudgetsForARepair() {
        val config = CoachSettings(provider = Provider.OPENAI, language = CoachLanguage.EN)
        val prepared = CourseDesignRequest(pack, config)
        val large = CourseDesignRequest(pack.copy(profile = mapOf("context" to "أ".repeat(9_000))), config)
        val first = CoachPrices.estimate(config.provider, config.model, UsageGuard.estimateInputTokens(prepared.first),
            prepared.first.maxOutputTokens!!.toLong()).micros
        assertEquals(first, prepared.firstCallMicros)
        assertTrue(prepared.withRepairMicros > 2 * first)
        assertTrue(large.firstCallMicros > first)
        assertTrue(large.withRepairMicros > prepared.withRepairMicros)
    }

    @Test fun callFailuresHaveDistinctReasonsWithoutTheProviderDetails() = runTest {
        val prepared = CourseDesignRequest(pack, CoachSettings(provider = Provider.OPENAI))
        val known = listOf(
            LlmError.InvalidKey(401, "provider detail") to CourseDesignProblem.AUTH,
            LlmError.NoNetwork("provider detail") to CourseDesignProblem.NETWORK,
            LlmError.Timeout("provider detail") to CourseDesignProblem.TIMEOUT,
        )
        for ((error, expected) in known) {
            val result = CourseDesigner(FakeClient(emptyList(), error = error)).design(prepared)
            assertEquals(expected, result.failure?.problem)
            assertTrue(result.failure!!.reasons.isEmpty())
            assertEquals(1, result.attempts)
        }
        val timedOut = CourseDesigner(FakeClient(listOf(""), latency = 1_000), timeoutMs = 10).design(prepared)
        assertEquals(CourseDesignProblem.TIMEOUT, timedOut.failure?.problem)
        val cutOff = CourseDesigner(FakeClient(listOf(""), stop = StopReason.MAX_TOKENS)).design(prepared)
        assertEquals(CourseDesignProblem.TRUNCATED, cutOff.failure?.problem)
    }

    private fun DesignedCourse.withReason(why: String): DesignedCourse {
        val chapter = chapters.single()
        return copy(chapters = listOf(chapter.copy(items = listOf(chapter.items.single().copy(why = why)))))
    }

    private class FakeClient(
        private val answers: List<String>,
        private val latency: Long = 0,
        private val error: LlmError? = null,
        private val stop: StopReason = StopReason.END_TURN,
    ) : LlmClient {
        private var index = 0
        val requests = mutableListOf<LlmRequest>()
        override val provider = Provider.OPENAI
        override fun stream(request: LlmRequest): Flow<LlmEvent> = flow {
            requests += request
            delay(latency)
            error?.let { throw LlmException(it) }
            emit(LlmEvent.Completed(answers.getOrElse(index++) { answers.last() }, emptyList(), stop, Usage(), null))
        }
        override suspend fun listModels(): List<ModelInfo> = emptyList()
    }
}

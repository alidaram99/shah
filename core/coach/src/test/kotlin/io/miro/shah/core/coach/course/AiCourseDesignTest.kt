package io.miro.shah.core.coach.course

import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.config.Provider
import io.miro.shah.core.coach.llm.LlmClient
import io.miro.shah.core.coach.llm.LlmEvent
import io.miro.shah.core.coach.llm.ModelInfo
import io.miro.shah.core.coach.llm.StopReason
import io.miro.shah.core.coach.llm.Usage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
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
            CourseCandidate("moment:g1:8", "moment", "Your game", mapOf("fen" to "8/8/8/8/8/8/4K3/4k3 w - - 0 1", "moves" to "e2e3", "loss" to "3")),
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
        assertTrue(failure!!.reasons.any { it.contains("unknown fact") })
        assertTrue(failure.reasons.any { it.contains("invents move") })
    }

    @Test fun fakeLlmGetsOneRepairRetryThenFallsBack() = runTest {
        val first = CourseDesignJson.encode(draft(candidate = "lesson:invented"))
        val second = CourseDesignJson.encode(draft())
        val fake = FakeClient(listOf(first, second))
        val result = CourseDesigner(fake, CoachSettings(provider = Provider.OPENAI), timeoutMs = 5_000).design(pack)
        assertEquals(2, result.attempts)
        assertEquals("lesson:S1.C1.L01", result.course!!.chapters.single().items.single().candidateId)
    }

    @Test fun fakeLlmFailureIsSafeFallback() = runTest {
        val result = CourseDesigner(FakeClient(listOf("{\"goal\":\"no\"}")), CoachSettings(), timeoutMs = 5_000).design(pack)
        assertTrue(result.course == null)
        assertTrue(result.failure!!.reasons.isNotEmpty())
    }

    private class FakeClient(private val answers: List<String>) : LlmClient {
        private var index = 0
        override val provider = Provider.OPENAI
        override fun stream(request: io.miro.shah.core.coach.llm.LlmRequest): Flow<LlmEvent> = flowOf(
            LlmEvent.Completed(answers.getOrElse(index++) { answers.last() }, emptyList(), StopReason.END_TURN, Usage(), null),
        )
        override suspend fun listModels(): List<ModelInfo> = emptyList()
    }
}

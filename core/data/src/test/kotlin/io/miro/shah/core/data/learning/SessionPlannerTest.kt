package io.miro.shah.core.data.learning

import io.miro.shah.core.data.Times
import io.miro.shah.core.data.db.CardKind
import io.miro.shah.core.data.db.PatternTrend
import io.miro.shah.core.data.db.ReviewCardEntity
import io.miro.shah.core.data.db.SessionStepKind
import io.miro.shah.core.data.db.StepStatus
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionPlannerTest {
    private val now = 1_800_000_000_000L
    private val date = LocalDate.of(2027, 1, 15)
    private val planner = DefaultSessionPlanner()

    private fun status(key: String, rate: Double, mastered: Boolean = false, theme: String? = PatternKeys.puzzleTheme(key)) = PatternStatus(
        key, 5, 3, PatternTrend.STEADY, rate, 0.1, null, null, null, null, if (mastered) 1L else null, 0, theme, 0, null,
    )

    private fun model(vararg w: PatternStatus) = PlayerModel.EMPTY.copy(weaknesses = w.toList())

    private fun card(id: Long, dueDaysAgo: Int, kind: CardKind = CardKind.PATTERN, ref: String = "P$id") =
        ReviewCardEntity(id = id, kind = kind.name, refKey = ref, due = now - dueDaysAgo * Times.DAY_MS, createdAt = 0, updatedAt = 0)

    private fun moment(game: String, ply: Int, patterns: List<String>, score: Double, daysAgo: Int = 2) =
        MomentCandidate(MomentRef(game, ply), patterns, now - daysAgo * Times.DAY_MS, score)

    private val moments = listOf(
        moment("g1", 10, listOf("FORK"), 90.0),
        moment("g2", 12, listOf("HANGING_PIECE"), 50.0),
        moment("g3", 14, listOf("HANGING_PIECE", "MISSED_THREAT"), 40.0),
        moment("g4", 16, listOf("PIN"), 80.0),
    )
    private val due = listOf(
        card(1, 1), card(2, 5), card(3, 3), card(4, 0),
        card(5, 9, CardKind.MOMENT, ReviewCardEntity.momentRef("g2", 12)), // also a Fix candidate → not in Review
        card(6, -2), // not due yet
    )

    @Test fun fourStepsWithTheDocumentedRules() {
        val p = planner.plan(PlannerInput(date, now, model(status("HANGING_PIECE", 0.4), status("FORK", 0.2)), due, moments, goalMinutes = 10))
        assertEquals(listOf(SessionStepKind.FIX, SessionStepKind.LEARN, SessionStepKind.REVIEW, SessionStepKind.PLAY), p.steps.map { it.kind })
        val fix = p.step(SessionStepKind.FIX).payload as StepPayload.Fix
        assertEquals("top weakness first, then by score", listOf(MomentRef("g2", 12), MomentRef("g3", 14)), fix.moments)
        assertEquals("HANGING_PIECE", fix.pattern)
        val learn = p.step(SessionStepKind.LEARN).payload as StepPayload.Learn
        assertEquals(StepPayload.Learn("HANGING_PIECE", "hangingPiece", "top-weakness"), learn)
        val review = p.step(SessionStepKind.REVIEW).payload as StepPayload.Review
        assertEquals("most overdue first, no Fix moment, nothing not yet due", listOf(2L, 3L, 1L), review.cardIds)
        assertEquals(StepPayload.Play("rapid", "10+0", "HANGING_PIECE"), p.step(SessionStepKind.PLAY).payload)
        assertTrue(p.steps.all { it.status == StepStatus.PENDING })
        assertEquals(10, p.goalMinutes)
    }

    @Test fun goalSetsTheSize() {
        val m = model(status("HANGING_PIECE", 0.4))
        val five = planner.plan(PlannerInput(date, now, m, due, moments, goalMinutes = 5))
        assertEquals(1, (five.step(SessionStepKind.FIX).payload as StepPayload.Fix).moments.size)
        assertEquals(2, (five.step(SessionStepKind.REVIEW).payload as StepPayload.Review).cardIds.size)
        val twenty = planner.plan(PlannerInput(date, now, m, due, moments, goalMinutes = 25))
        assertEquals(20, twenty.goalMinutes)
        assertEquals(3, (twenty.step(SessionStepKind.FIX).payload as StepPayload.Fix).moments.size)
        assertEquals(4, (twenty.step(SessionStepKind.REVIEW).payload as StepPayload.Review).cardIds.size)
        assertEquals("15+10", (twenty.step(SessionStepKind.PLAY).payload as StepPayload.Play).timeControl)
    }

    @Test fun emptyDataGivesEmptyStepsAndTheDefaultIdea() {
        val p = planner.plan(PlannerInput(date, now, PlayerModel.EMPTY, emptyList(), emptyList()))
        assertEquals(StepStatus.EMPTY, p.step(SessionStepKind.FIX).status)
        assertEquals(StepStatus.EMPTY, p.step(SessionStepKind.REVIEW).status)
        assertEquals(StepPayload.Learn("HANGING_PIECE", "hangingPiece", "default"), p.step(SessionStepKind.LEARN).payload)
        assertEquals(StepPayload.Play("rapid", "10+0", null), p.step(SessionStepKind.PLAY).payload)
        assertEquals(StepStatus.PENDING, p.step(SessionStepKind.PLAY).status)
    }

    @Test fun learnVariesAfterYesterdayAndSkipsMasteredOrThemeless() {
        val m = model(status("HANGING_PIECE", 0.4), status("TIME_PRESSURE", 0.35), status("MISSED_MATE", 0.3, mastered = true), status("FORK", 0.2))
        val p = planner.plan(PlannerInput(date, now, m, emptyList(), emptyList(), recentLearn = listOf("HANGING_PIECE")))
        assertEquals(StepPayload.Learn("FORK", "fork", "next-weakness"), p.step(SessionStepKind.LEARN).payload)
        // Only one usable weakness: it is used again even if it was yesterday's.
        val one = planner.plan(PlannerInput(date, now, model(status("FORK", 0.2)), emptyList(), emptyList(), recentLearn = listOf("FORK")))
        assertEquals("FORK", (one.step(SessionStepKind.LEARN).payload as StepPayload.Learn).pattern)
    }

    @Test fun oldMomentsOnlyWhenNothingRecent() {
        val old = listOf(moment("old", 5, listOf("FORK"), 99.0, daysAgo = 200), moment("new", 6, listOf("PIN"), 1.0, daysAgo = 3))
        val p = planner.plan(PlannerInput(date, now, PlayerModel.EMPTY, emptyList(), old, goalMinutes = 5))
        assertEquals(listOf(MomentRef("new", 6)), (p.step(SessionStepKind.FIX).payload as StepPayload.Fix).moments)
        val onlyOld = planner.plan(PlannerInput(date, now, PlayerModel.EMPTY, emptyList(), old.take(1), goalMinutes = 5))
        assertEquals(listOf(MomentRef("old", 5)), (onlyOld.step(SessionStepKind.FIX).payload as StepPayload.Fix).moments)
    }

    @Test fun deterministicAndSeedOnlyBreaksTies() {
        val tied = (1..6).map { moment("t$it", it, listOf("PIN"), 10.0) }
        val m = model(status("PIN", 0.3), status("FORK", 0.3), status("SKEWER", 0.3))
        val a = planner.plan(PlannerInput(date, now, m, due, tied, seed = 1))
        assertEquals(a, planner.plan(PlannerInput(date, now, m, due, tied, seed = 1)))
        val seeds = (1L..20L).map { s ->
            val p = planner.plan(PlannerInput(date, now, m, due, tied, seed = s))
            (p.step(SessionStepKind.FIX).payload as StepPayload.Fix).moments to (p.step(SessionStepKind.LEARN).payload as StepPayload.Learn).pattern
        }
        assertTrue("different seeds break ties differently", seeds.map { it.first }.distinct().size > 1)
        assertTrue(seeds.map { it.second }.distinct().size > 1)
        // A clear winner is never changed by the seed.
        val clear = model(status("PIN", 0.9), status("FORK", 0.3))
        assertEquals(setOf("PIN"), (1L..20L).map { s -> (planner.plan(PlannerInput(date, now, clear, due, tied, seed = s)).step(SessionStepKind.LEARN).payload as StepPayload.Learn).pattern }.toSet())
        assertNotEquals(SessionRules.seedFor(date), SessionRules.seedFor(date.plusDays(1)))
    }

    @Test fun payloadJsonRoundTrip() {
        val p = planner.plan(PlannerInput(date, now, model(status("HANGING_PIECE", 0.4)), due, moments))
        p.steps.forEach { s -> assertEquals(s.payload, StepPayload.decode(StepPayload.encode(s.payload))) }
        assertTrue(StepPayload.encode(StepPayload.Review(listOf(1, 2))).contains("\"type\":\"review\""))
    }
}

package io.miro.shah.feature.review

import io.miro.shah.core.data.db.RecurrenceEventEntity
import io.miro.shah.core.data.learning.MemoryRules
import io.miro.shah.core.designsystem.components.session.RepeatOutcome
import io.miro.shah.feature.MainDispatcherRule
import io.miro.shah.feature.memory.MemoryTestData.DAY
import io.miro.shah.feature.memory.MemoryTestData.NOW
import io.miro.shah.feature.memory.MemoryTestData.event
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** D1 "Did it repeat?": absent, present, the two-state fallback, and every other state of 05-DID-IT-REPEAT. */
@OptIn(ExperimentalCoroutinesApi::class)
class RepeatCardTest {
    @get:Rule val main = MainDispatcherRule()

    private fun rows(
        events: List<RecurrenceEventEntity>, all: List<RecurrenceEventEntity> = events, hidden: Set<String> = emptySet(),
        patternGames: Int = 12, tracking: Boolean = true, studied: Boolean = true, plies: Int? = 60,
    ) = RepeatRows(events, all, hidden, patternGames, tracking, studied, plies)

    private fun ready(r: RepeatRows, analysing: Boolean = false) = RepeatCardMapper.map(r, analysing) as RepeatCardUi.Ready

    @Test fun absentWhenThereAreNoTrackedPatterns() {
        assertEquals(RepeatCardUi.Absent, RepeatCardMapper.map(rows(emptyList(), tracking = false), analysing = false))
        assertEquals(RepeatCardUi.Absent, RepeatCardMapper.map(rows(emptyList()), analysing = false))
    }

    @Test fun absentForAGameThatIsNotHis() {
        assertEquals(RepeatCardUi.Absent, RepeatCardMapper.map(rows(listOf(event("FORK", "g", "REPEATED", 5, 1)), studied = false), false))
    }

    @Test fun absentWhenEveryVerdictIsForAHiddenPattern() {
        val e = listOf(event("FORK", "g", "REPEATED", 5, 1))
        assertEquals(RepeatCardUi.Absent, RepeatCardMapper.map(rows(e, hidden = setOf("FORK")), false))
        assertEquals(1, ready(rows(e + event("PIN", "g", "AVOIDED", 7, avoided = 1), hidden = setOf("FORK"))).rows.size)
    }

    @Test fun rowsAreRepeatedFirstThenAvoidedThenDidntComeUp() {
        val e = listOf(
            event("PIN", "g", "NOT_SEEN"), event("HANGING_PIECE", "g", "AVOIDED", 12, avoided = 2),
            event("MISSED_THREAT", "g", "REPEATED", 45, repeated = 1),
        )
        val card = ready(rows(e, all = e + event("X", "h", "AVOIDED")))
        assertEquals(listOf(RepeatOutcome.Repeated, RepeatOutcome.Avoided, RepeatOutcome.Untested), card.rows.map { it.outcome })
        assertEquals(listOf(true, true, false), card.rows.map { it.tappable })
        assertEquals("the repeated row opens Moves at that ply", 45, card.rows.first().ply)
        assertTrue(card.anyRepeated); assertFalse(card.clean)
        assertFalse(card.twoStateFallback)
    }

    @Test fun moreThanThreeRowsAreFoldedBehindShowAll() {
        val e = listOf("A", "B", "C", "D", "E").map { event(it, "g", "NOT_SEEN") }
        val card = ready(rows(e))
        assertEquals(3, card.visible.size); assertEquals(2, card.more)
    }

    @Test fun mixedGameIsOneRowThatOpensTheFirstRepeat() {
        val card = ready(rows(listOf(event("FORK", "g", "REPEATED", 30, repeated = 1, avoided = 2))))
        assertEquals(RepeatOutcome.Mixed, card.rows.single().outcome); assertEquals(30, card.rows.single().ply)
    }

    @Test fun twoStateFallbackWhenNothingHasEverBeenAvoided() {
        val e = listOf(event("FORK", "g", "NOT_SEEN"), event("PIN", "g", "REPEATED", 9, 1))
        val card = ready(rows(e))
        assertTrue(card.twoStateFallback)
        assertFalse("never claims a clean game in the two-state wording", card.clean)
    }

    @Test fun allAvoidedIsACleanGame() {
        val e = listOf(event("FORK", "g", "AVOIDED", 8, avoided = 1), event("PIN", "g", "NOT_SEEN"))
        val card = ready(rows(e))
        assertTrue(card.clean); assertFalse(card.anyRepeated)
    }

    @Test fun streakCountsGamesInARowWithoutARepeat() {
        val now = NOW
        val all = listOf(
            event("FORK", "g1", "REPEATED", 5, 1, end = now - 5 * DAY), event("FORK", "g2", "AVOIDED", 5, avoided = 1, end = now - 4 * DAY),
            event("FORK", "g3", "NOT_SEEN", end = now - 3 * DAY), event("FORK", "g4", "AVOIDED", 7, avoided = 1, end = now - 2 * DAY),
            event("FORK", "g5", "AVOIDED", 7, avoided = 1, end = now - DAY),   // newer than this game: must not count
        )
        val thisGame = all.filter { it.gameKey == "g4" }
        val s = ready(rows(thisGame, all)).streak!!
        assertEquals("FORK", s.pattern); assertEquals(3, s.games)
        assertNull("a single clean game is not a streak", ready(rows(all.filter { it.gameKey == "g2" }, all)).streak)
        assertNull("a repeat ends it", ready(rows(all.filter { it.gameKey == "g1" }, all)).streak)
    }

    @Test fun shortGameWithoutRepeatsSaysTooShort() {
        assertTrue(ready(rows(listOf(event("FORK", "g", "NOT_SEEN")), plies = 14)).tooShort)
        assertFalse(ready(rows(listOf(event("FORK", "g", "REPEATED", 5, 1)), plies = 14)).tooShort)
        assertFalse(ready(rows(listOf(event("FORK", "g", "NOT_SEEN")), plies = 60)).tooShort)
    }

    @Test fun analysingShowsCheckingOnlyWhenPatternsAreTracked() {
        assertEquals(RepeatCardUi.Checking, RepeatCardMapper.map(rows(emptyList(), tracking = true), analysing = true))
        assertEquals(RepeatCardUi.Absent, RepeatCardMapper.map(rows(emptyList(), tracking = false), analysing = true))
    }

    @Test fun fewGamesExplainWhenTheCheckingStarts() {
        val ui = RepeatCardMapper.map(rows(emptyList(), patternGames = 3, tracking = false), analysing = false)
        assertEquals(RepeatCardUi.NeedMoreGames(3, MemoryRules.MIN_PATTERN_GAMES), ui)
        assertEquals(RepeatCardUi.Absent, RepeatCardMapper.map(rows(emptyList(), patternGames = 0, tracking = false), false))
    }

    @Test fun loadingAndErrorStatesAreMappedThrough() {
        assertEquals(RepeatCardUi.Loading, RepeatCardMapper.map(RepeatLoad.Loading, false))
        assertEquals(RepeatCardUi.Error, RepeatCardMapper.map(RepeatLoad.Error, false))
    }

    @Test fun viewModelReportsErrorsAndRetries() = runTest {
        var fail = true
        val source = object : RepeatSource {
            override fun observe(gameKey: String): Flow<RepeatRows> = flow { if (fail) error("db") else emit(rows(listOf(event("FORK", gameKey, "REPEATED", 4, 1)))) }
        }
        val vm = RepeatCardViewModel("g", source)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.load.collect() }
        runCurrent()
        assertEquals(RepeatLoad.Error, vm.load.value)
        fail = false; vm.retry(); runCurrent()
        assertTrue(vm.load.value is RepeatLoad.Ready)
    }
}

package io.miro.shah.feature.session

import io.miro.shah.core.data.db.CardKind
import io.miro.shah.core.data.db.CardState
import io.miro.shah.core.data.db.Rating
import io.miro.shah.core.data.db.SessionStepKind
import io.miro.shah.core.data.db.StepStatus
import io.miro.shah.feature.MainDispatcherRule
import io.miro.shah.feature.session.FakeSessionPorts.Companion.at
import io.miro.shah.feature.today.MomentKey
import io.miro.shah.feature.today.MoveJudge
import io.miro.shah.feature.today.MoveVerdict
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Fix / Review / Learn / Play step ViewModels on the fake ports (real FSRS scheduler). */
@OptIn(ExperimentalCoroutinesApi::class)
class SessionStepsTest {
    @get:Rule val main = MainDispatcherRule()
    private val day = LocalDate.of(2027, 3, 10)
    private val key = MomentKey("g1", 18)

    // ---- Fix ----

    @Test fun fixAddsThePositionToReviewsFirstDueTomorrowAndMarksTheStepDone() = runTest {
        val ports = FakeSessionPorts(nowMs = at(2027, 3, 10, 21, 30)).apply { plan(review = listOf()); moments[key] = FakeSessionPorts.moment(key) }
        val store = MemoryProgressStore()
        val vm = FixStepViewModel(ports, store)
        advanceUntilIdle()
        assertEquals(FixPhase.SOLVING, vm.state.value.phase)
        vm.onFinished(FixOutcome.FOUND, "Rxd4")
        vm.onFinished(FixOutcome.FOUND, "Rxd4") // once only
        advanceUntilIdle()
        val card = ports.added.single()
        assertEquals("g1@18", card.refKey)
        assertEquals(CardState.NEW.name, card.state)
        assertEquals(at(2027, 3, 11, 4), card.due) // 04:00 tomorrow: tomorrow's session
        assertEquals(StepStatus.DONE, ports.sessions.value.getValue(day).step(SessionStepKind.FIX).status)
        val s = vm.state.value
        assertEquals(FixPhase.DONE, s.phase)
        assertEquals(1, s.record!!.backInDays)
        assertEquals(NextTarget.Step(StepKind.LEARN), s.next)
        assertEquals("Rxd4", store.load(day.toString()).fix!!.san)

        // Clock override: tomorrow morning the card is due (moreDue = today's due cards).
        ports.nowMs = at(2027, 3, 11, 8)
        assertTrue(ports.moreDue(emptySet(), 4).any { it.id == card.id })
        // …and not before 04:00.
        ports.nowMs = at(2027, 3, 10, 23)
        assertFalse(ports.moreDue(emptySet(), 4).any { it.id == card.id })
    }

    @Test fun fixResumesAsDoneAndSkipSchedulesNothing() = runTest {
        val ports = FakeSessionPorts().apply { plan(); moments[key] = FakeSessionPorts.moment(key) }
        val store = MemoryProgressStore(DayProgress(day.toString(), fix = FixRecord("g1", 18, FixOutcome.REVEALED, "Rxd4", "Ahmed")))
        assertEquals(FixPhase.DONE, FixStepViewModel(ports, store).also { advanceUntilIdle() }.state.value.phase)

        val fresh = FakeSessionPorts().apply { plan(); moments[key] = FakeSessionPorts.moment(key) }
        val vm = FixStepViewModel(fresh, MemoryProgressStore())
        advanceUntilIdle()
        var target: NextTarget? = null
        vm.skip { target = it }
        advanceUntilIdle()
        assertEquals(StepStatus.SKIPPED, fresh.sessions.value.getValue(day).step(SessionStepKind.FIX).status)
        assertTrue(fresh.added.isEmpty())
        assertEquals(NextTarget.Step(StepKind.LEARN), target)
    }

    // ---- Review ----

    private fun reviewPorts(): Pair<FakeSessionPorts, List<Long>> {
        val ports = FakeSessionPorts()
        ports.puzzles["p1"] = FakeSessionPorts.puzzle("p1")
        ports.puzzles["p2"] = FakeSessionPorts.puzzle("p2")
        val a = ports.card(CardKind.PUZZLE, "p1", "FORK")
        val b = ports.card(CardKind.PUZZLE, "p2", "FORK")
        ports.plan(fix = StepStatus.DONE, learn = StepStatus.DONE, review = listOf(a.id, b.id))
        return ports to listOf(a.id, b.id)
    }

    @Test fun ratingRecordsOneLogAndAdvancesInOneTap() = runTest {
        val (ports, ids) = reviewPorts()
        val store = MemoryProgressStore()
        val vm = ReviewStepViewModel(ports, store, judge = null, undoDelayMs = 10, replyDelayMs = 10)
        advanceUntilIdle()
        assertEquals(ReviewPhase.SOLVING, vm.state.value.phase)
        assertEquals(ids[0], vm.state.value.task!!.card.id)
        vm.onMove("d1d8") // Rd8#: found
        advanceUntilIdle()
        val found = vm.state.value
        assertEquals(ReviewPhase.FOUND, found.phase)
        assertEquals("Rd8#", found.foundSan)
        // Live intervals from the scheduler for this card (a NEW card: 1 / 2 / 3 / 16 days with FSRS-5 defaults).
        assertEquals(mapOf(Rating.AGAIN to 1, Rating.HARD to 2, Rating.GOOD to 3, Rating.EASY to 16), found.intervals)
        vm.rate(Rating.GOOD)
        runCurrent()
        val after = vm.state.value
        assertEquals(1, ports.logs.size)
        assertEquals(Rating.GOOD.name, ports.logs.single().rating)
        assertEquals(ids[1], after.task!!.card.id) // advanced to the next position
        assertEquals(1, after.index)
        assertEquals(RatedSnack(Rating.GOOD, 3, 0, false), after.snack)
        assertEquals(mapOf(ids[0] to "GOOD"), store.load(day.toString()).review.results)
    }

    @Test fun undoRestoresTheCardAndShowsTheBarAgain() = runTest {
        val (ports, ids) = reviewPorts()
        val store = MemoryProgressStore()
        val vm = ReviewStepViewModel(ports, store, judge = null, undoDelayMs = 10, replyDelayMs = 10)
        advanceUntilIdle()
        val before = ports.cards.getValue(ids[0])
        vm.onMove("d1d8"); advanceUntilIdle()
        vm.rate(Rating.EASY); runCurrent()
        assertEquals(1, ports.logs.size)
        vm.undo(); runCurrent()
        assertTrue(ports.logs.isEmpty())
        assertEquals(before, ports.cards.getValue(ids[0]))
        val s = vm.state.value
        assertEquals(ReviewPhase.FOUND, s.phase)
        assertEquals(ids[0], s.task!!.card.id)
        assertNull(s.snack)
        assertTrue(store.load(day.toString()).review.results.isEmpty())
        // The snackbar disappears by itself after 8 s.
        vm.rate(Rating.GOOD); runCurrent()
        assertNotNull(vm.state.value.snack)
        advanceTimeBy(ReviewRules.UNDO_MS + 1); runCurrent()
        assertNull(vm.state.value.snack)
    }

    @Test fun aMissIsGradedAgainByItselfAndMisTapUndoesItOnce() = runTest {
        val (ports, ids) = reviewPorts()
        val vm = ReviewStepViewModel(ports, MemoryProgressStore(), judge = null, undoDelayMs = 10, replyDelayMs = 10)
        advanceUntilIdle()
        vm.onMove("d1d7") // wrong first move
        advanceUntilIdle()
        val missed = vm.state.value
        assertEquals(ReviewPhase.MISSED, missed.phase)
        assertEquals(Rating.AGAIN.name, ports.logs.single().rating)
        assertEquals("Rd8#", missed.answerSan)
        assertTrue(missed.misTapAvailable)
        vm.misTap(); advanceUntilIdle()
        assertTrue(ports.logs.isEmpty())
        assertEquals(ReviewPhase.SOLVING, vm.state.value.phase)
        // Second miss on the same position: no mis-tap any more.
        vm.onMove("d1d7"); advanceUntilIdle()
        assertFalse(vm.state.value.misTapAvailable)
        assertEquals(1, ports.logs.size)
        vm.nextAfterMiss(); advanceUntilIdle()
        assertEquals(ids[1], vm.state.value.task!!.card.id)
    }

    @Test fun revealGradesAgainWithoutMisTapAndHintHidesEasy() = runTest {
        val (ports, _) = reviewPorts()
        val vm = ReviewStepViewModel(ports, MemoryProgressStore(), judge = null, undoDelayMs = 10, replyDelayMs = 10)
        advanceUntilIdle()
        vm.hint()
        assertTrue(vm.state.value.hintUsed)
        vm.reveal(); advanceUntilIdle()
        assertEquals(ReviewPhase.MISSED, vm.state.value.phase)
        assertFalse(vm.state.value.misTapAvailable)
        assertEquals(Rating.AGAIN.name, ports.logs.single().rating)
        vm.nextAfterMiss(); advanceUntilIdle()
        vm.hint(); vm.onMove("d1d8"); advanceUntilIdle()
        vm.rate(Rating.EASY); runCurrent() // not offered after a hint
        assertEquals(ReviewPhase.FOUND, vm.state.value.phase)
        // Undo keeps the hint rule (3 buttons, Hard suggested) on the graded position.
        vm.rate(Rating.HARD); runCurrent()
        vm.undo(); runCurrent()
        assertEquals(ReviewPhase.FOUND, vm.state.value.phase)
        assertTrue(vm.state.value.hintUsed)
        vm.rate(Rating.HARD); advanceUntilIdle()
        assertEquals(ReviewPhase.COMPLETE, vm.state.value.phase)
        assertEquals(StepStatus.DONE, ports.sessions.value.getValue(day).step(SessionStepKind.REVIEW).status)
        assertEquals(NextTarget.Recap, vm.state.value.next)
    }

    @Test fun momentCardsAreJudgedByTheEngineAndSaveErrorsKeepTheGrade() = runTest {
        val ports = FakeSessionPorts().apply { moments[key] = FakeSessionPorts.moment(key) }
        val c = ports.card(CardKind.MOMENT, "g1@18", "HANGING_PIECE", "g1", 18)
        ports.plan(review = listOf(c.id))
        val judge = object : MoveJudge {
            override suspend fun judge(fen: String, uci: String) = MoveVerdict(uci, "d1d4", 90.0, 89.0, emptyList(), emptyList())
        }
        val vm = ReviewStepViewModel(ports, MemoryProgressStore(), judge, undoDelayMs = 10, replyDelayMs = 10)
        advanceUntilIdle()
        vm.onMove("d1d3") // not the stored answer, but within the "excellent" band → found
        advanceUntilIdle()
        assertEquals(ReviewPhase.FOUND, vm.state.value.phase)
        ports.failReview = true
        vm.rate(Rating.GOOD); advanceUntilIdle()
        assertEquals(ReviewPhase.SAVE_ERROR, vm.state.value.phase)
        ports.failReview = false
        vm.retrySave(); advanceUntilIdle()
        assertEquals(Rating.GOOD.name, ports.logs.single().rating)
        assertEquals(ReviewPhase.COMPLETE, vm.state.value.phase)
    }

    @Test fun emptyReviewStepSaysFirstDayOrNothingDue() = runTest {
        val first = FakeSessionPorts().apply { plan(review = emptyList()) }
        val vm = ReviewStepViewModel(first, MemoryProgressStore(), null)
        advanceUntilIdle()
        assertEquals(ReviewPhase.FIRST_DAY, vm.state.value.phase)
        val later = FakeSessionPorts().apply { plan(review = emptyList()); card(CardKind.PUZZLE, "p9", due = nowMs + 3 * 86_400_000L) }
        val vm2 = ReviewStepViewModel(later, MemoryProgressStore(), null)
        advanceUntilIdle()
        assertEquals(ReviewPhase.NOTHING_DUE, vm2.state.value.phase)
        assertNotNull(vm2.state.value.nextDueAfterToday)
    }

    // ---- Learn ----

    @Test fun learnPicksThreePuzzlesAndSendsMissedOnesToReviews() = runTest {
        val ports = FakeSessionPorts().apply {
            plan(fix = StepStatus.DONE)
            listOf("a", "b", "c", "d").forEach { puzzles[it] = FakeSessionPorts.puzzle(it, "fork") }
        }
        val store = MemoryProgressStore()
        val vm = LearnStepViewModel(ports, store) { _, theme -> listOf(theme) }
        advanceUntilIdle()
        assertEquals(LearnPhase.IDEA, vm.state.value.phase)
        assertEquals(listOf("a", "b", "c"), vm.state.value.puzzleSet)
        vm.showPuzzles(); advanceUntilIdle()
        assertTrue(store.load(day.toString()).learn.ideaSeen)
        vm.onPuzzleResult("a", LearnStepViewModel.outcome(revealed = false, wrongTries = 0, hint = false))
        vm.onPuzzleResult("b", LearnStepViewModel.outcome(revealed = false, wrongTries = 2, hint = false))
        vm.onPuzzleResult("c", LearnStepViewModel.outcome(revealed = false, wrongTries = 1, hint = false))
        advanceUntilIdle()
        assertEquals(listOf("b"), ports.added.map { it.refKey }) // only the missed one
        assertEquals(PuzzleOutcome.SOLVED_HINT, store.load(day.toString()).learn.results["c"])
        vm.complete(); advanceUntilIdle()
        assertEquals(StepStatus.DONE, ports.sessions.value.getValue(day).step(SessionStepKind.LEARN).status)
        assertEquals(NextTarget.Recap, vm.state.value.next) // Review is empty today
        // Resume: same puzzles, DONE.
        assertEquals(LearnPhase.DONE, LearnStepViewModel(ports, store) { _, t -> listOf(t) }.also { advanceUntilIdle() }.state.value.phase)
    }

    @Test fun learnWithoutPuzzlesOffersToSkip() = runTest {
        val ports = FakeSessionPorts().apply { plan() }
        val vm = LearnStepViewModel(ports, MemoryProgressStore()) { _, t -> listOf(t) }
        advanceUntilIdle()
        assertEquals(LearnPhase.NO_PUZZLES, vm.state.value.phase)
    }

    // ---- Play ----

    @Test fun playIsDoneWhenANewFinishedGameAppearsAfterTheStepOpened() = runTest {
        val ports = FakeSessionPorts().apply { plan(); games += FakeSessionPorts.game("old", nowMs - 3_600_000) }
        val store = MemoryProgressStore()
        val vm = PlayStepViewModel(ports, store)
        advanceUntilIdle()
        assertEquals(PlayWait.NONE, vm.state.value.wait) // the game from before the step opened doesn't count
        vm.onChessComOpened(); advanceUntilIdle()
        ports.nowMs += 30 * 60_000
        vm.onResume(); advanceUntilIdle()
        assertEquals(1, ports.syncs)
        assertEquals(PlayWait.NOT_FOUND, vm.state.value.wait)
        assertEquals(StepStatus.PENDING, ports.sessions.value.getValue(day).step(SessionStepKind.PLAY).status)
        ports.onSync += FakeSessionPorts.game("new", ports.nowMs, opponent = "Karim", timeClass = "blitz")
        vm.check(); advanceUntilIdle()
        val s = vm.state.value
        assertEquals(PlayWait.FOUND, s.wait)
        assertEquals("Karim", s.found!!.opponent)
        assertEquals("blitz", s.found!!.timeClass) // "We found a Blitz game. It counts too."
        assertEquals(0.4f, s.analysis)
        assertEquals(StepStatus.DONE, ports.sessions.value.getValue(day).step(SessionStepKind.PLAY).status)
        assertEquals("new", store.load(day.toString()).play.foundGameKey)
    }

    @Test fun playStatesOfflinePausedNoUsernameAndNotToday() = runTest {
        val offline = FakeSessionPorts().apply { plan(); this.offline = true }
        PlayStepViewModel(offline, MemoryProgressStore()).also { advanceUntilIdle(); it.check(); advanceUntilIdle() }
            .let { assertEquals(PlayWait.OFFLINE, it.state.value.wait) }
        val paused = FakeSessionPorts().apply { plan(); this.paused = true }
        PlayStepViewModel(paused, MemoryProgressStore()).also { advanceUntilIdle(); it.check(); advanceUntilIdle() }
            .let { assertEquals(PlayWait.PAUSED, it.state.value.wait); assertEquals(0, paused.syncs) }
        val anon = FakeSessionPorts().apply { plan(); username = null }
        PlayStepViewModel(anon, MemoryProgressStore()).also { advanceUntilIdle(); it.check(); advanceUntilIdle() }
            .let { assertFalse(it.state.value.hasUsername); assertEquals(0, anon.syncs) }
        // An engine game played here after the step opened counts (no sync needed).
        val engine = FakeSessionPorts().apply { plan(); username = null }
        val vm = PlayStepViewModel(engine, MemoryProgressStore())
        advanceUntilIdle()
        engine.nowMs += 20 * 60_000
        engine.games += FakeSessionPorts.game("shah:1", engine.nowMs).copy(origin = "shah-play", black = "Engine")
        vm.onResume(); advanceUntilIdle()
        assertEquals(PlayWait.FOUND, vm.state.value.wait)

        val skip = FakeSessionPorts().apply { plan() }
        val vm2 = PlayStepViewModel(skip, MemoryProgressStore())
        advanceUntilIdle()
        var closed = false
        vm2.notToday { closed = true }; advanceUntilIdle()
        assertTrue(closed)
        assertEquals(StepStatus.SKIPPED, skip.sessions.value.getValue(day).step(SessionStepKind.PLAY).status)
    }

    // ---- Strings ----

    @Test fun sessionStringsHaveTheSameKeysInArabicAndEnglish() {
        fun keys(path: String): Set<String> = Regex("""<(string|plurals) name="([^"]+)"""").findAll(File(path).readText()).map { it.groupValues[2] }.toSet()
        val en = keys("src/main/res/values/strings_session.xml")
        val ar = keys("src/main/res/values-ar/strings_session.xml")
        assertTrue(en.size > 150)
        assertEquals(en, ar)
        assertTrue(en.all { it.startsWith("session_") })
        // Arabic plurals have all six CLDR forms.
        val arText = File("src/main/res/values-ar/strings_session.xml").readText()
        listOf("zero", "one", "two", "few", "many", "other").forEach { assertTrue(it, arText.contains("quantity=\"$it\"")) }
    }
}

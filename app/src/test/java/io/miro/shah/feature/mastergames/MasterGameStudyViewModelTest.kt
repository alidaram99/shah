package io.miro.shah.feature.mastergames

import io.miro.shah.core.chess.Side
import io.miro.shah.core.data.learning.MasterGameCatalog
import io.miro.shah.core.data.learning.MasterGameProgress
import io.miro.shah.core.data.learning.MasterGamesState
import io.miro.shah.feature.MainDispatcherRule
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MasterGameStudyViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    @Test fun missingGameEmitsMissingState() = runTest {
        val vm = MasterGameStudyViewModel("does-not-exist", FakeMasterGamesPort())
        runCurrent()
        assertEquals(MasterGameStudyUi.Missing, vm.state.value)
    }

    @Test fun steppingPlaybackAndCompletionPersistProgress() = runTest {
        val game = MasterGameCatalog.byId("morphy-opera-1858")!!
        val port = FakeMasterGamesPort()
        val vm = MasterGameStudyViewModel(game.id, port)
        runCurrent()

        var s = vm.state.value as MasterGameStudyUi.Ready
        assertEquals(0, s.currentPly)
        assertEquals(game.focusSide, s.orientation)
        assertFalse(s.boardInteractive)

        // Flip toggles orientation.
        vm.flipBoard()
        assertEquals(game.focusSide.opposite, (vm.state.value as MasterGameStudyUi.Ready).orientation)

        // Step next, prev, jump to next key moment.
        vm.next()
        runCurrent()
        assertEquals(1, (vm.state.value as MasterGameStudyUi.Ready).currentPly)
        assertTrue(port.calls.any { it.startsWith("progress:${game.id}:1:") })

        vm.jumpToNextKeyMoment()
        runCurrent()
        s = vm.state.value as MasterGameStudyUi.Ready
        assertEquals(game.keyMoments.first().ply - 1, s.currentPly)
        assertNotNull(s.decisionMoment)
        assertTrue(s.isAwaitingDecision)
        assertTrue(s.boardInteractive)

        // Jump to end triggers markCompleted once.
        vm.toEnd()
        runCurrent()
        s = vm.state.value as MasterGameStudyUi.Ready
        assertEquals(game.totalPlies, s.currentPly)
        assertTrue(s.atEnd)
        assertTrue(s.completed)
        assertEquals(1, port.calls.count { it == "complete:${game.id}" })

        // Stepping away and back to end in the same session does not double-count completion.
        vm.prev()
        vm.toEnd()
        runCurrent()
        assertEquals(1, port.calls.count { it == "complete:${game.id}" })
    }

    @Test fun resumesInProgressGameAtSavedLastPly() = runTest {
        val game = MasterGameCatalog.byId("morphy-opera-1858")!!
        val port = FakeMasterGamesPort(
            initialState = MasterGamesState(
                progress = listOf(MasterGameProgress(gameId = game.id, startedAt = 10L, lastPly = 6)),
            ),
        )
        val vm = MasterGameStudyViewModel(game.id, port)
        runCurrent()
        val s = vm.state.value as MasterGameStudyUi.Ready
        assertEquals(6, s.currentPly)
    }

    @Test fun keyMomentHandlesHintAlternativeOtherMoveMasterMoveAndReveal() = runTest {
        val game = MasterGameCatalog.byId("morphy-opera-1858")!!
        val moment1 = game.keyMoments[0]
        val moment2 = game.keyMoments[1]
        val port = FakeMasterGamesPort()
        val vm = MasterGameStudyViewModel(game.id, port)
        runCurrent()

        // Jump to moment 1 decision position (ply - 1).
        vm.goToPly(moment1.ply - 1)
        runCurrent()
        var s = vm.state.value as MasterGameStudyUi.Ready
        assertTrue(s.isAwaitingDecision)

        // Request hint.
        vm.requestHint()
        s = vm.state.value as MasterGameStudyUi.Ready
        assertTrue(s.hintShown)
        assertTrue(s.candidateSans(moment1).contains(s.masterMoveSan(moment1)))

        // Play listed alternative first.
        val altUci = moment1.alternativesUci.first()
        assertTrue(vm.onBoardMove(altUci))
        runCurrent()
        s = vm.state.value as MasterGameStudyUi.Ready
        assertEquals(MomentVerdict.CANDIDATE_ALTERNATIVE, s.activeResolution?.verdict)
        assertEquals(moment1.ply - 1, s.currentPly)
        assertTrue(moment1.ply in s.studiedMomentPlies)

        // Retry and play another legal non-master, non-alternative move.
        vm.retryMoment()
        s = vm.state.value as MasterGameStudyUi.Ready
        assertTrue(s.isAwaitingDecision)
        val masterUci = s.masterMoveUci(moment1)
        val otherLegal = s.mainPosition.legalMoves()
            .map { it.uci }
            .first { it != masterUci && it !in moment1.alternativesUci }
        assertTrue(vm.onBoardMove(otherLegal))
        runCurrent()
        s = vm.state.value as MasterGameStudyUi.Ready
        assertEquals(MomentVerdict.OTHER_LEGAL_MOVE, s.activeResolution?.verdict)

        // Retry and play the master's move -> advances to moment.ply.
        vm.retryMoment()
        assertTrue(vm.onBoardMove(masterUci))
        runCurrent()
        s = vm.state.value as MasterGameStudyUi.Ready
        assertEquals(MomentVerdict.MASTER_MOVE, s.activeResolution?.verdict)
        assertEquals(moment1.ply, s.currentPly)

        // Jump to moment 2 and reveal master's move.
        vm.goToPly(moment2.ply - 1)
        vm.revealMasterMove()
        runCurrent()
        s = vm.state.value as MasterGameStudyUi.Ready
        assertEquals(MomentVerdict.REVEALED, s.activeResolution?.verdict)
        assertEquals(moment2.ply, s.currentPly)
        assertTrue(moment2.ply in s.studiedMomentPlies)
    }

    @Test fun r21StrictlyRejectsWrongSideAndNonInteractiveBoardMoves() = runTest {
        // White-focus game: morphy-opera-1858
        val whiteGame = MasterGameCatalog.byId("morphy-opera-1858")!!
        val vm = MasterGameStudyViewModel(whiteGame.id, FakeMasterGamesPort())
        runCurrent()

        // At ply 0 (non-decision), board is read-only — legal e2e4 must be rejected.
        assertFalse(vm.onBoardMove("e2e4"))
        assertEquals(0, (vm.state.value as MasterGameStudyUi.Ready).currentPly)

        // At White decision moment, a Black piece move must be rejected.
        val whiteMoment = whiteGame.keyMoments.first()
        vm.goToPly(whiteMoment.ply - 1)
        val whitePos = (vm.state.value as MasterGameStudyUi.Ready).mainPosition
        assertEquals(Side.WHITE, whitePos.sideToMove)
        assertFalse(vm.onBoardMove("a7a6"))
        assertNull((vm.state.value as MasterGameStudyUi.Ready).activeResolution)

        // Black-focus game: bernstein-capablanca-1914
        val blackGame = MasterGameCatalog.byId("bernstein-capablanca-1914")!!
        val blackVm = MasterGameStudyViewModel(blackGame.id, FakeMasterGamesPort())
        runCurrent()
        val blackMoment = blackGame.keyMoments.first()
        blackVm.goToPly(blackMoment.ply - 1)
        val blackPos = (blackVm.state.value as MasterGameStudyUi.Ready).mainPosition
        assertEquals(Side.BLACK, blackPos.sideToMove)
        // Attempting a White move on Black's turn is strictly rejected.
        assertFalse(blackVm.onBoardMove("a2a3"))
        assertNull((blackVm.state.value as MasterGameStudyUi.Ready).activeResolution)
    }

    @Test fun localExploreBranchEnforcesAlternatingTurnsAndReturnsCleanly() = runTest {
        val game = MasterGameCatalog.byId("morphy-opera-1858")!!
        val vm = MasterGameStudyViewModel(game.id, FakeMasterGamesPort())
        runCurrent()

        // Enter explore from start position (White to move).
        vm.enterExplore()
        var s = vm.state.value as MasterGameStudyUi.Ready
        assertNotNull(s.explore)
        assertTrue(s.boardInteractive)
        assertEquals(Side.WHITE, s.activePosition.sideToMove)

        // Black move on White's turn rejected (R21).
        assertFalse(vm.onBoardMove("e7e5"))
        assertTrue((vm.state.value as MasterGameStudyUi.Ready).explore!!.movesUci.isEmpty())

        // White plays e2e4 -> turn flips to Black.
        assertTrue(vm.onBoardMove("e2e4"))
        s = vm.state.value as MasterGameStudyUi.Ready
        assertEquals(Side.BLACK, s.activePosition.sideToMove)

        // Second consecutive White move rejected (R21).
        assertFalse(vm.onBoardMove("d2d4"))
        assertEquals(listOf("e2e4"), (vm.state.value as MasterGameStudyUi.Ready).explore!!.movesUci)

        // Black plays e7e5 -> turn flips back to White.
        assertTrue(vm.onBoardMove("e7e5"))
        s = vm.state.value as MasterGameStudyUi.Ready
        assertEquals(Side.WHITE, s.activePosition.sideToMove)
        assertEquals(listOf("e2e4", "e7e5"), s.explore!!.movesUci)

        // Second consecutive Black move rejected (R21).
        assertFalse(vm.onBoardMove("d7d5"))

        // 1-tap return restores main game line at anchor ply.
        vm.exitExplore()
        s = vm.state.value as MasterGameStudyUi.Ready
        assertNull(s.explore)
        assertEquals(0, s.currentPly)
    }

    @Test fun masterGamesScreensStrictlyComplyWithR21AndR22() {
        val files = listOf(
            "src/main/java/io/miro/shah/feature/mastergames/MasterGameStudyScreen.kt",
            "src/main/java/io/miro/shah/feature/mastergames/MasterGamesScreen.kt",
        )
        for (path in files) {
            val file = File(path).takeIf { it.exists() } ?: File("app/$path")
            assertTrue("Expected source file $path", file.exists())
            val src = file.readText(Charsets.UTF_8)
            assertFalse("$path must never enable allowOutOfTurn (R21)", src.contains("allowOutOfTurn = true"))
            assertFalse("$path must never use PopulationPanel (R22)", src.contains("PopulationPanel"))
            assertFalse("$path must never use populationArrows (R22)", src.contains("populationArrows"))
            assertFalse("$path must never use populationLookup (R22)", src.contains("populationLookup"))
            assertFalse("$path must never use ArrowKind.Population (R22)", src.contains("ArrowKind.Population"))
        }
    }
}

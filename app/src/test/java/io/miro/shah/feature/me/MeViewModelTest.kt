package io.miro.shah.feature.me

import io.miro.shah.core.data.Outcomes
import io.miro.shah.core.data.db.*
import io.miro.shah.feature.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MeViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    @Test fun importedClassificationsCountFromDayOneAndExplainUnknownPhase() = runTest {
        val imported = AnalysisEntity(1, "first", AnalysisSource.CHESSKEY_IMPORT, "classifications", AnalysisStatus.READY, createdAt = 1)
        val pending = imported.copy(id = 2, gameKey = "second", status = AnalysisStatus.PENDING_PGN)
        val move = MoveEntity(1, 1, "first", imported.source, "white", true, classification = "MISSED_OPPORTUNITY")
        val rows = MeRows(listOf(game("first"), game("second")), listOf(imported, pending),
            listOf(move, move.copy(ply = 2, state = "UNSETTLED"), move.copy(analysisId = 2, gameKey = "second")))
        val vm = MeViewModel { flowOf(rows) }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
        runCurrent()
        val profile = (vm.state.value as MeUi.Ready).profile
        assertEquals(1, profile.importedGames)
        assertEquals(1, profile.importedLabels)
        assertEquals(0, profile.shahGames)
        assertEquals(1, profile.summary.errorsByPhase.getValue("UNKNOWN").total)
        assertEquals(1, profile.summary.mistakeTypes.single().count)
        assertEquals(74.0, profile.summary.accuracyTrend.first().meanAccuracy, 0.0)
    }

    @Test fun shahAnalysisTakesPrecedenceAndProvidesPatternPhaseAndStrength() = runTest {
        val imported = AnalysisEntity(1, "first", AnalysisSource.CHESSKEY_IMPORT, "classifications", AnalysisStatus.READY, createdAt = 1)
        val shah = imported.copy(id = 2, source = AnalysisSource.SHAH_ENGINE, level = "full")
        val move = MoveEntity(2, 1, "first", shah.source, "white", true, classification = "MISTAKE",
            phase = "MIDDLEGAME", themes = "MISSED_TACTIC")
        val vm = MeViewModel {
            flowOf(MeRows(listOf(game("first"), game("second"), game("third")), listOf(imported, shah),
                listOf(move, move.copy(analysisId = 1, source = imported.source))))
        }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
        runCurrent()
        val profile = (vm.state.value as MeUi.Ready).profile
        assertEquals(1, profile.shahGames)
        assertEquals(0, profile.importedGames)
        assertEquals(listOf(MeInsight.Pattern("MISSED_TACTIC", 1, 1, null), MeInsight.Phase("MIDDLEGAME", 1),
            MeInsight.Strength("white", 3, 3)), profile.insights)
        assertEquals(3, profile.summary.openingsWhite.single().wins)
        vm.selectTimeClass("rapid")
        assertEquals("rapid", vm.timeClass.value)
    }

    @Test fun errorCanRetryIntoEmpty() = runTest {
        var fail = true
        val vm = MeViewModel { flow { if (fail) error("synthetic read failure") else emit(MeRows(emptyList())) } }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
        runCurrent()
        assertEquals(MeUi.Error, vm.state.value)
        fail = false
        vm.retry()
        runCurrent()
        assertEquals(MeUi.Empty, vm.state.value)
    }

    private fun game(id: String) = GameEntity(id, origin = GameOrigin.CHESSKEY_IMPORT, myColor = "white",
        timeClass = "rapid", myOutcome = Outcomes.WIN, endTimeMs = 1_700_000_000_000, openingName = "Italian Game",
        myAccuracy = 74.0, createdAt = 1, updatedAt = 1)
}

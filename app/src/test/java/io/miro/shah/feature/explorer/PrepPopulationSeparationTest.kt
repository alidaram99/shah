package io.miro.shah.feature.explorer

import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.feature.library.AnalysisBoardViewModel
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies R21 (strict side-to-move enforcement across app screens and AnalysisBoard) and
 * R22 (Lichess population DB / % arrows confined to Prep only, never in Lessons or AnalysisBoard).
 */
class PrepPopulationSeparationTest {

    private fun readSource(relativePath: String): String {
        val file = File(relativePath)
        assertTrue("Expected source file at $relativePath", file.exists())
        return file.readText(Charsets.UTF_8)
    }

    @Test fun lessonScreenDoesNotWireLichessPopulationPanelOrArrows() {
        val src = readSource("src/main/java/io/miro/shah/feature/learn/LessonScreen.kt")
        assertFalse("LessonScreen must not use PopulationPanel", src.contains("PopulationPanel"))
        assertFalse("LessonScreen must not use populationArrows", src.contains("populationArrows"))
        assertFalse("LessonScreen must not use populationLookup", src.contains("populationLookup"))
        assertFalse("LessonScreen must not use rememberPopulationStudy", src.contains("rememberPopulationStudy"))
        assertFalse("LessonScreen must not reference ArrowKind.Population", src.contains("ArrowKind.Population"))
    }

    @Test fun analysisBoardDoesNotWireLichessPopulationPanelOrArrows() {
        val src = readSource("src/main/java/io/miro/shah/feature/library/AnalysisBoard.kt")
        assertFalse("AnalysisBoard must not use PopulationPanel", src.contains("PopulationPanel"))
        assertFalse("AnalysisBoard must not use populationArrows", src.contains("populationArrows"))
        assertFalse("AnalysisBoard must not use populationLookup", src.contains("populationLookup"))
        assertFalse("AnalysisBoard must not use rememberPopulationStudy", src.contains("rememberPopulationStudy"))
        assertFalse("AnalysisBoard must not reference ArrowKind.Population", src.contains("ArrowKind.Population"))
    }

    @Test fun prepStudyKeepsLichessPopulationPanelAndArrows() {
        val src = readSource("src/main/java/io/miro/shah/feature/prep/PrepStudy.kt")
        assertTrue("PrepStudy must keep PopulationPanel", src.contains("PopulationPanel("))
        assertTrue("PrepStudy must keep populationArrows", src.contains("populationArrows("))
        assertTrue("PrepStudy must keep populationLookup", src.contains("populationLookup("))
        assertTrue("PrepStudy must keep rememberPopulationStudy", src.contains("rememberPopulationStudy()"))
    }

    @Test fun appBoardsDoNotUseAnyColourProviderOrImplicitOutOfTurn() {
        val boardFiles = listOf(
            "src/main/java/io/miro/shah/feature/prep/PrepStudy.kt",
            "src/main/java/io/miro/shah/feature/review/ReviewScreen.kt",
            "src/main/java/io/miro/shah/feature/learn/LessonScreen.kt",
            "src/main/java/io/miro/shah/feature/repertoire/RepertoireScreen.kt",
            "src/main/java/io/miro/shah/feature/today/MomentTrainerScreen.kt",
            "src/main/java/io/miro/shah/feature/library/AnalysisBoard.kt",
        )
        for (path in boardFiles) {
            val src = readSource(path)
            assertFalse("$path must not use anyColourProvider", src.contains("anyColourProvider"))
            assertFalse("$path must not use anyColourMove", src.contains("anyColourMove"))
            assertFalse("$path must not enable allowOutOfTurn", src.contains("allowOutOfTurn = true"))
        }
        assertFalse("AnyColourMoves.kt should be removed", File("src/main/java/io/miro/shah/feature/AnyColourMoves.kt").exists())
    }

    @Test fun analysisBoardViewModelStrictlyEnforcesSideToMove() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val vm = AnalysisBoardViewModel(Position.START_FEN, engine = null, scope = scope)
            // White to move: Black's move is rejected.
            vm.move("e7e5")
            assertTrue(vm.state.value.moves.isEmpty())
            assertEquals(Side.WHITE, vm.state.value.position.sideToMove)

            // White's legal move succeeds; second consecutive White move is rejected.
            vm.move("e2e4")
            assertEquals(listOf("e2e4"), vm.state.value.moves)
            assertEquals(Side.BLACK, vm.state.value.position.sideToMove)
            vm.move("d2d4")
            assertEquals(listOf("e2e4"), vm.state.value.moves)

            // Black's legal move succeeds; second consecutive Black move is rejected.
            vm.move("e7e5")
            assertEquals(listOf("e2e4", "e7e5"), vm.state.value.moves)
            assertEquals(Side.WHITE, vm.state.value.position.sideToMove)
            vm.move("d7d5")
            assertEquals(listOf("e2e4", "e7e5"), vm.state.value.moves)
        } finally {
            scope.cancel()
        }
    }
}

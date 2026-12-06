package io.miro.shah.navigation

import io.miro.shah.core.chess.Position
import io.miro.shah.core.coach.agent.CoachAttachment
import io.miro.shah.core.data.profile.ErrorType
import io.miro.shah.feature.me.MeGameFilter
import io.miro.shah.feature.puzzles.PuzzleFilter
import io.miro.shah.feature.today.MomentKey
import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellRoutesTest {
    private val fen = Position.START.fen
    private val gameId = "import/a + b?#%"

    @Test fun reviewAndMomentKeepGameKeyInOnePathSegment() {
        val review = URI(ShellRoutes.review(gameId, 0))
        assertEquals(2, review.rawPath.split('/').size)
        assertEquals("review/$gameId", review.path)
        assertEquals("0", ShellRoutes.queryArguments(review.rawQuery)["ply"])
        assertNull(URI(ShellRoutes.review(gameId)).rawQuery)
        val moment = URI(ShellRoutes.moment(MomentKey(gameId, 18)))
        assertEquals(3, moment.rawPath.split('/').size)
        assertEquals("moment/$gameId/18", moment.path)
    }

    @Test fun sessionDeepLinksOpenTheNextStepOrTheNamedStep() {
        assertEquals("session/next", ShellRoutes.externalRoute("shah://session"))
        assertEquals("session/next", ShellRoutes.externalRoute("shah://session/"))
        assertEquals("session/fix", ShellRoutes.externalRoute("shah://session/step/fix"))
        assertEquals("session/review", ShellRoutes.externalRoute("shah://session/step/review"))
        assertEquals("session/play", ShellRoutes.externalRoute("shah://session/step/play"))
        // Unknown step names fall back to "the next undone step".
        assertEquals("session/next", ShellRoutes.externalRoute("shah://session/step/../../settings"))
    }

    @Test fun coachRoundTripsPositionAndContextOrPromptAlone() {
        val attachment = CoachAttachment(fen, gameId, 7, "move + idea? & 50%")
        val prompt = "What now? #1 + #2"
        val route = URI(ShellRoutes.coach(attachment, prompt))
        val args = ShellRoutes.queryArguments(route.rawQuery) + ("fen" to route.path.substringAfter('/'))
        assertEquals(attachment, ShellRoutes.attachment(args::get))
        assertEquals(prompt, args["prompt"])
        assertEquals(mapOf("prompt" to prompt), query(ShellRoutes.coach(prompt = prompt)))
    }

    @Test fun screenFiltersKeepIdsAndProfileFields() {
        val puzzle = PuzzleFilter("fork", 600, 1400, listOf("p+1", "p,2", "p%3"))
        val puzzleArgs = query(ShellRoutes.puzzles(puzzle.theme, puzzle.minRating, puzzle.maxRating, puzzle.puzzleIds))
        assertEquals(puzzle, ShellRoutes.puzzleFilter(puzzleArgs::get))
        assertEquals(PuzzleFilter("fork"), ShellRoutes.puzzleFilter(query(ShellRoutes.puzzles("fork"))::get))
        assertNull(ShellRoutes.puzzleFilter(query(ShellRoutes.puzzles())::get))
        val games = MeGameFilter("OPENING", "HANGING_PIECE", "King's Indian + test", "black", "rapid", ErrorType.BLUNDER)
        assertEquals(games, ShellRoutes.gamesFilter(query(ShellRoutes.games(games))::get))
    }

    @Test fun externalLinksPreserveFenAndOptionalNonnegativePly() {
        val rawGame = URI(ShellRoutes.review(gameId)).rawPath.substringAfter('/')
        val rawFen = URI(ShellRoutes.position(fen)).rawPath.substringAfter('/')
        assertEquals(ShellRoutes.review(gameId, 7), ShellRoutes.externalRoute("shah://game/$rawGame?ply=7"))
        assertEquals(ShellRoutes.review(gameId), ShellRoutes.externalRoute("shah://game/$rawGame?ply=-1"))
        assertEquals(ShellRoutes.review(gameId), ShellRoutes.externalRoute("shah://game/$rawGame?ply=abc"))
        assertEquals(ShellRoutes.position(fen), ShellRoutes.externalRoute("shah://position?fen=$rawFen"))
        val formFen = rawFen.replace("%20", "+")
        assertEquals(ShellRoutes.position(fen), ShellRoutes.externalRoute("shah://position?fen=$formFen"))
        assertEquals(ShellRoutes.coach(CoachAttachment(fen)), ShellRoutes.externalRoute("shah://coach?fen=$rawFen"))
        listOf("https://game/one", "shah://game/one/two", "shah://coach", "shah://position?fen=%zz").forEach {
            assertNull(ShellRoutes.externalRoute(it))
        }
    }

    @Test fun positionSteppingKeepsOnlyTheLegalPrefix() {
        val moves = listOf("e2e4", "e7e5", "e4e7", "g1f3")
        assertEquals(moves, ShellRoutes.unpack(query(ShellRoutes.position(fen, moves))["lineUci"]))
        assertEquals(listOf(Position.START, Position.START.play("e2e4"), Position.START.play("e2e4").play("e7e5")),
            positionLine(fen, moves))
        assertTrue(positionLine("invalid", moves).isEmpty())
    }

    private fun query(route: String) = ShellRoutes.queryArguments(URI(route).rawQuery)
}

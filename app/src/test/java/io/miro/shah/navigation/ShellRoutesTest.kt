package io.miro.shah.navigation

import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.agent.CoachAttachment
import io.miro.shah.core.data.profile.ErrorType
import io.miro.shah.feature.me.MeGameFilter
import io.miro.shah.feature.puzzles.PuzzleFilter
import io.miro.shah.feature.today.MomentKey
import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test fun oldSessionLinksAndNewLinksLandOnTheMajlis() {
        // The v0.2 daily session is gone: its old notification links open the home.
        assertEquals(ShellRoutes.HOME, ShellRoutes.externalRoute("shah://session"))
        assertEquals(ShellRoutes.HOME, ShellRoutes.externalRoute("shah://session/step/review"))
        assertEquals(ShellRoutes.HOME, ShellRoutes.externalRoute("shah://majlis"))
        assertEquals(ShellRoutes.PRACTICE, ShellRoutes.externalRoute("shah://practice"))
    }

    @Test fun playFromEncodesTheFen() {
        val fen = "r1bq1rk1/pp3ppp/2n2n2/2b5/2B5/2N2N2/PPP2PPP/R1BQR1K1 w - - 0 10"
        val route = ShellRoutes.playFrom(fen)
        assertTrue(route.startsWith("play-from/"))
        assertFalse(" " in route || "/" in route.removePrefix("play-from/"))
    }

    @Test fun gamesKeepTheTabTheyWereOpenedFrom() {
        val filtered = ShellRoutes.FILTERED_GAMES
        assertEquals(ShellRoutes.OPENINGS, ShellRoutes.tabOf(filtered, ShellRoutes.OPENINGS))
        assertEquals(ShellRoutes.LEARN, ShellRoutes.tabOf(filtered, ShellRoutes.LEARN))
        assertEquals(ShellRoutes.PLAY_HUB, ShellRoutes.tabOf(ShellRoutes.GAMES, ShellRoutes.PLAY_HUB))
        // From Me (or with nothing below it) the games list stays under the home.
        assertEquals(ShellRoutes.HOME, ShellRoutes.tabOf(filtered, ShellRoutes.ME))
        assertEquals(ShellRoutes.HOME, ShellRoutes.tabOf(filtered, ShellRoutes.HOME))
        assertEquals(ShellRoutes.HOME, ShellRoutes.tabOf(filtered, null))
        // Other screens keep their old mapping.
        assertEquals(ShellRoutes.HOME, ShellRoutes.tabOf(ShellRoutes.ME, ShellRoutes.OPENINGS))
        assertEquals(ShellRoutes.LEARN, ShellRoutes.tabOf(ShellRoutes.MEMORY, ShellRoutes.HOME))
        assertEquals(ShellRoutes.OPENINGS, ShellRoutes.tabOf(ShellRoutes.OPENINGS, ShellRoutes.HOME))
    }

    @Test fun playFromCarriesTheHubStrengthOnlyWhenGiven() {
        val fen = "r1bq1rk1/pp3ppp/2n2n2/2b5/2B5/2N2N2/PPP2PPP/R1BQR1K1 w - - 0 10"
        assertEquals(null, query(ShellRoutes.playFrom(fen))["level"])
        assertEquals("6", query(ShellRoutes.playFrom(fen, 6))["level"])
        assertEquals(6, ShellRoutes.engineLevel("6"))
        assertEquals(null, ShellRoutes.engineLevel("0"))
        assertEquals(null, ShellRoutes.engineLevel("11"))
        assertEquals(null, ShellRoutes.engineLevel("x"))
        assertEquals(null, ShellRoutes.engineLevel(null))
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
        assertEquals(ShellRoutes.report(gameId), ShellRoutes.externalRoute("shah://game/$rawGame?ply=-1"))
        assertEquals(ShellRoutes.report(gameId), ShellRoutes.externalRoute("shah://game/$rawGame?ply=abc"))
        assertEquals(ShellRoutes.position(fen), ShellRoutes.externalRoute("shah://position?fen=$rawFen"))
        val formFen = rawFen.replace("%20", "+")
        assertEquals(ShellRoutes.position(fen), ShellRoutes.externalRoute("shah://position?fen=$formFen"))
        assertEquals(ShellRoutes.coach(CoachAttachment(fen)), ShellRoutes.externalRoute("shah://coach?fen=$rawFen"))
        listOf("https://game/one", "shah://game/one/two", "shah://coach", "shah://position?fen=%zz").forEach {
            assertNull(ShellRoutes.externalRoute(it))
        }
    }

    @Test fun externalCoachParsesFenDirectlyWithoutTrampoline() {
        val rawFen = URI(ShellRoutes.position(fen)).rawPath.substringAfter('/')
        assertEquals(CoachAttachment(fen = fen), ShellRoutes.externalCoach("shah://coach?fen=$rawFen"))
        val formFen = rawFen.replace("%20", "+")
        assertEquals(CoachAttachment(fen = fen), ShellRoutes.externalCoach("shah://coach?fen=$formFen"))
        listOf("shah://coach", "shah://position?fen=$rawFen", "https://coach?fen=$rawFen", "shah://coach?fen=%zz").forEach {
            assertNull(it, ShellRoutes.externalCoach(it))
        }
        val sheet = CoachSheetState()
        val req = CoachRequest(attachment = CoachAttachment(fen = fen), screen = 1)
        sheet.open(req)
        assertTrue(sheet.isOpen)
        assertEquals(1, sheet.id)
        sheet.open(req)
        assertEquals(1, sheet.id)
        sheet.close()
        assertFalse(sheet.isOpen)
    }

    @Test fun positionSteppingKeepsOnlyTheLegalPrefix() {
        val moves = listOf("e2e4", "e7e5", "e4e7", "g1f3")
        assertEquals(moves, ShellRoutes.unpack(query(ShellRoutes.position(fen, moves))["lineUci"]))
        assertEquals(listOf(Position.START, Position.START.play("e2e4"), Position.START.play("e2e4").play("e7e5")),
            positionLine(fen, moves))
        assertTrue(positionLine("invalid", moves).isEmpty())
    }

    @Test fun playShadowRouteEncodesOpponentSideRatingAndLine() {
        val line = listOf("e2e4", "c7c5", "g1f3")
        val r = ShellRoutes.playShadow("Samer_IQ", Side.WHITE, 1480, line)
        assertTrue(r.startsWith("play-shadow/Samer_IQ?"))
        val q = query(r)
        assertEquals("WHITE", q["side"])
        assertEquals("1480", q["rating"])
        assertEquals(line, ShellRoutes.unpack(q["lineUci"]))

        val minimal = ShellRoutes.playShadow("ali-baghdad")
        assertEquals("play-shadow/ali-baghdad", minimal)
    }

    @Test fun playRouteEncodesOptionalNemesisPattern() {
        assertEquals(ShellRoutes.PLAY, ShellRoutes.play())
        val targeted = ShellRoutes.play("HANGING_PIECE")
        assertEquals("play?nemesis=HANGING_PIECE", targeted)
        assertEquals("HANGING_PIECE", query(targeted)[ShellRoutes.NEMESIS_ARG])
    }

    @Test fun masterGamesRoutesDeepLinksAndLearnTabMapping() {
        assertEquals("master-games", ShellRoutes.MASTER_GAMES)
        assertEquals("master-games/morphy-opera-1858", ShellRoutes.masterGame("morphy-opera-1858"))
        assertEquals(ShellRoutes.MASTER_GAMES, ShellRoutes.externalRoute("shah://master-games"))
        assertEquals(ShellRoutes.MASTER_GAMES, ShellRoutes.externalRoute("shah://master-games/"))
        assertEquals(ShellRoutes.masterGame("morphy-opera-1858"), ShellRoutes.externalRoute("shah://master-games/morphy-opera-1858"))
        assertNull(ShellRoutes.externalRoute("shah://master-games/a/b"))
        assertEquals(ShellRoutes.LEARN, ShellRoutes.tabOf(ShellRoutes.MASTER_GAMES, ShellRoutes.LEARN))
        assertEquals(ShellRoutes.LEARN, ShellRoutes.tabOf(ShellRoutes.MASTER_GAME, ShellRoutes.MASTER_GAMES))
    }

    private fun query(route: String) = ShellRoutes.queryArguments(URI(route).rawQuery)
}

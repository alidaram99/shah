package io.miro.shah.core.data.library

import io.miro.shah.core.chess.Outcome
import io.miro.shah.core.chess.Pgn
import io.miro.shah.core.data.analysis.AnalysisPipeline
import io.miro.shah.core.data.analysis.FakeEvaluator
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.GameOrigin
import io.miro.shah.core.data.testing.TestDb
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryPolicyTest {
    private fun game(origin: String = GameOrigin.CHESSCOM_SYNC, white: String? = "me", black: String? = "Rival", myColor: String? = "white",
                     tc: String? = "rapid", human: Boolean? = null, declared: String? = null) =
        GameEntity(key = "k", origin = origin, white = white, black = black, myColor = myColor, timeClass = tc, human = human,
            declaredSource = declared, createdAt = 0, updatedAt = 0)

    @Test fun botNames() {
        listOf("Martin-BOT", "nelson_bot", "Computer", "Computer3", "Stockfish 17", "Engine L4", "komodo", "maia1500", "bot-alpha", "Leela Chess Zero")
            .forEach { assertTrue(it, BotDetector.isBotName(it)) }
        listOf("Botvinnik", "Abbott", "Robotnik", "Rival", "fixtureowner", "", null, "Hikaru", "talbot", "Maia", "Leela")
            .forEach { assertFalse("$it", BotDetector.isBotName(it)) }
    }

    @Test fun botTagsAndOpponentOnly() {
        assertTrue(BotDetector.isBotGame("a", "b") { if (it == "BlackTitle") "BOT" else null })
        assertTrue(BotDetector.isBotGame("a", "b") { if (it == "WhiteType") "program" else null })
        assertFalse(BotDetector.isBotGame("a", "b") { if (it == "WhiteType") "human" else null })
        // The owner's own name never makes a game a bot game; only the opponent counts.
        assertFalse(BotDetector.isBotOpponent(game(white = "robot_bot_fan", black = "Rival")))
        assertTrue(BotDetector.isBotOpponent(game(white = "me", black = "Martin-BOT")))
    }

    @Test fun timeClassesFromTimeControl() {
        assertEquals("bullet", TimeClasses.of("60")); assertEquals("bullet", TimeClasses.of("120+1"))
        assertEquals("blitz", TimeClasses.of("180")); assertEquals("blitz", TimeClasses.of("300+2"))
        assertEquals("rapid", TimeClasses.of("600")); assertEquals("rapid", TimeClasses.of("900+10"))
        assertEquals("daily", TimeClasses.of("1/86400"))
        assertNull(TimeClasses.of("-")); assertNull(TimeClasses.of(null)); assertNull(TimeClasses.of("?"))
        assertEquals(setOf("rapid", "blitz", "bullet", "daily"), TimeClasses.parse(null))
        assertEquals(setOf("rapid"), TimeClasses.parse("rapid,unknown"))
        assertEquals(TimeClasses.all.toSet(), TimeClasses.parse("")) // nothing valid = all (never hide everything)
        assertEquals("rapid,daily", TimeClasses.format(setOf("daily", "rapid")))
    }

    @Test fun studyFilter() {
        val rapidOnly = StudyFilter(setOf("rapid"))
        assertTrue(rapidOnly.studied(game()))
        assertFalse(rapidOnly.studied(game(tc = "blitz")))
        assertTrue(rapidOnly.studied(game(tc = null)))
        assertFalse(rapidOnly.studied(game(human = false)))
        assertFalse(rapidOnly.studied(game(black = "Martin-BOT"))) // unflagged older row: detected by name
        assertFalse(rapidOnly.studied(game(origin = GameOrigin.SHAH_PLAY, black = "Engine L4")))
        assertFalse(rapidOnly.studied(game(origin = GameOrigin.EXAMPLE)))
        assertTrue(rapidOnly.studied(game(origin = GameOrigin.PGN_FILE, tc = "blitz", declared = DeclaredSource.OWN))) // D4 is for Chess.com games
        assertFalse(rapidOnly.studied(game(origin = GameOrigin.PGN_FILE, declared = DeclaredSource.PUBLISHED)))
        assertFalse(rapidOnly.studied(game(origin = GameOrigin.PGN_PASTE, declared = DeclaredSource.PERMITTED)))
    }

    @Test fun exampleGameIsAFinishedLegalGameThatNeverCounts() = runBlocking {
        val g = Pgn.readGame(ExampleGame.PGN)
        assertEquals(13, g.plyCount)
        assertEquals(Outcome.CHECKMATE, g.boardOutcome())
        val db = TestDb.create()
        try {
            assertEquals(ExampleGame.KEY, ExampleGame.ensure(db, 1))
            ExampleGame.ensure(db, 2) // idempotent
            assertEquals(1, db.games().count())
            val e = db.games().get(ExampleGame.KEY)!!
            assertEquals("black", e.myColor); assertEquals("LOSS", e.myOutcome)
            assertFalse(StudyFilter().studied(e))
            assertTrue(AnalysisPipeline(db, FakeEvaluator(), { 3 }).pending().isEmpty())
        } finally {
            db.close()
        }
    }
}

package io.miro.shah.feature.review

import io.miro.shah.core.data.GameDetail
import io.miro.shah.core.data.db.AnalysisEntity
import io.miro.shah.core.data.db.AnalysisSource
import io.miro.shah.core.data.db.AnalysisStatus
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.GameOrigin
import io.miro.shah.core.data.db.MoveEntity
import io.miro.shah.core.data.library.DeclaredSource
import io.miro.shah.core.data.library.ExampleGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewMethodTest {
    private val pgn = """
        [White "fixtureowner"]
        [Black "Rival"]
        [Result "1-0"]

        1. e4 e5 2. Bc4 Nc6 3. Qh5 Nf6 4. Qxf7# 1-0
    """.trimIndent()
    private val uci = listOf("e2e4", "e7e5", "f1c4", "b8c6", "d1h5", "g8f6", "h5f7")

    private fun game(origin: String = GameOrigin.CHESSCOM_SYNC, white: String = "fixtureowner", myColor: String = "white") =
        GameEntity(key = "g", origin = origin, pgn = pgn.replace("fixtureowner", white), white = white, black = "Rival", myColor = myColor,
            result = "1-0", myOutcome = "WIN", createdAt = 0, updatedAt = 0)

    private val chesskey = AnalysisEntity(id = 1, gameKey = "g", source = AnalysisSource.CHESSKEY_IMPORT, level = "classifications",
        status = AnalysisStatus.READY, engineName = "Stockfish", engineVersion = "19", engineDevice = "desktop", pass = "DEEP",
        classifier = "ck-class-7", createdAt = 1)
    private val shah = AnalysisEntity(id = 2, gameKey = "g", source = AnalysisSource.SHAH_ENGINE, level = "full", status = AnalysisStatus.READY,
        engineName = "Stockfish", engineVersion = "17.1", engineDevice = "phone", depth = 16, multiPv = 3, classifier = "shah-class-1", createdAt = 2)

    private fun ckMove(ply: Int, cls: String) = MoveEntity(analysisId = 1, ply = ply, gameKey = "g", source = AnalysisSource.CHESSKEY_IMPORT,
        side = if (ply % 2 == 1) "white" else "black", owner = ply % 2 == 1, classification = cls)
    private fun shahMove(ply: Int, cls: String, cp: Int) = MoveEntity(analysisId = 2, ply = ply, gameKey = "g", source = AnalysisSource.SHAH_ENGINE,
        side = if (ply % 2 == 1) "white" else "black", owner = ply % 2 == 1, uci = uci[ply - 1], classification = cls,
        evalBeforeCp = cp, evalAfterCp = cp, bestUci = uci[ply - 1], pv = uci[ply - 1])

    @Test fun deeperImportedLabelsStayWhileShahProvidesEvals() {
        val ckMoves = listOf(ckMove(1, "BOOK"), ckMove(3, "BEST"), ckMove(5, "INACCURACY"))
        val shahMoves = (1..7).map { shahMove(it, if (it == 5) "BEST" else "GOOD", 30) }
        val detail = GameDetail(game(), listOf(chesskey, shah),
            mapOf(AnalysisSource.CHESSKEY_IMPORT to ckMoves, AnalysisSource.SHAH_ENGINE to shahMoves), emptyMap(), null)
        val g = (ReviewBuilder.build(detail) as ReviewBuild.Ok).game
        assertEquals(LabelSource.CHESSKEY, g.labelSource)
        assertEquals(MoveLabel.INACCURACY, g.plies[4].label) // chesskey's deeper label, not Shah's BEST
        assertTrue(g.hasEvals()) // Shah's evals still drive the graph and the bar
        assertEquals("d1h5", g.plies[4].bestUci)

        val m = g.method
        assertEquals(GameSourceKind.CHESSCOM, m.origin)
        assertEquals("desktop", m.labels!!.device); assertEquals("DEEP", m.labels!!.pass)
        assertEquals(4, m.labels!!.expected) // labels-only review: the owner's 4 moves
        assertEquals(3, m.labels!!.covered); assertEquals(listOf(7..7), m.labels!!.missing)
        assertEquals(LabelSource.SHAH, m.evals!!.source); assertEquals(16, m.evals!!.depth); assertEquals(7, m.evals!!.covered)
        assertTrue(m.evals!!.missing.isEmpty())
    }

    @Test fun pendingAndRejectedAnalysesAreListedWithReasons() {
        val rejected = chesskey.copy(status = AnalysisStatus.REJECTED, statusReason = "ply 3 mismatch")
        val detail = GameDetail(game(), listOf(rejected), emptyMap(), emptyMap(), null)
        val m = (ReviewBuilder.build(detail) as ReviewBuild.Ok).game.method
        assertNull(m.labels)
        assertEquals("ply 3 mismatch", m.unused.single().statusReason)
    }

    @Test fun sourcesDeclarationAndBots() {
        val file = game(GameOrigin.PGN_FILE).copy(sourceName = "club.pgn", declaredSource = DeclaredSource.PUBLISHED, originalSha = "abcdef0123456789")
        val m = (ReviewBuilder.build(GameDetail(file, emptyList(), emptyMap(), emptyMap(), null)) as ReviewBuild.Ok).game.method
        assertEquals(GameSourceKind.PGN, m.origin); assertEquals("club.pgn", m.sourceName); assertEquals(DeclaredSource.PUBLISHED, m.declared)
        assertEquals("abcdef012345", m.originalSha)
        assertFalse(m.vsComputer)
        val bot = game().copy(black = "Martin-BOT", human = false)
        assertTrue((ReviewBuilder.build(GameDetail(bot, emptyList(), emptyMap(), emptyMap(), null)) as ReviewBuild.Ok).game.method.vsComputer)
        val example = ExampleGame.entity(0)
        assertEquals(GameSourceKind.EXAMPLE, GameSourceKind.of(example))
        assertTrue(ReviewViewModel.AUTO_ANALYSED_SOURCES.containsAll(listOf(GameSourceKind.EXAMPLE, GameSourceKind.PGN, GameSourceKind.SHAH)))
    }

    @Test fun legacyPracticeNameIsNotShownAsText() {
        val practice = game(GameSourceKind.SHAH_ORIGIN, white = "Player").copy(black = "Engine L4")
        assertNull(ReviewBuilder.header(practice).myName) // the UI shows the localized "You"
        val linked = game(GameSourceKind.SHAH_ORIGIN, white = "fixtureowner").copy(black = "Engine L4")
        assertEquals("fixtureowner", ReviewBuilder.header(linked).myName)
        // A real player called "Player" on Chess.com keeps the name.
        assertEquals("Player", ReviewBuilder.header(game(white = "Player")).myName)
    }

    @Test fun ranges() {
        assertEquals(listOf(1..3, 7..7, 9..10), ReviewMethod.ranges(listOf(1, 2, 3, 7, 9, 10)))
        assertTrue(ReviewMethod.ranges(emptyList()).isEmpty())
    }
}

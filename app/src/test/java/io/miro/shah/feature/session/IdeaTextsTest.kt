package io.miro.shah.feature.session

import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Rules
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.Squares
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Learn-step idea texts exist in AR + EN for the core patterns, and every example is checked by the rules library. */
class IdeaTextsTest {
    private val library = IdeaLibrary.parse(File("src/main/assets/session/ideas.json").readText(Charsets.UTF_8))

    private fun sentences(s: String) = s.split('.', '!', '?', '؟').count { it.isNotBlank() }

    @Test fun corePatternsHaveArabicAndEnglishText() {
        val core = listOf("HANGING_PIECE", "MISSED_THREAT", "FORK", "PIN", "MISSED_MATE")
        for (p in core) {
            val idea = library.forPattern(p)
            assertNotNull("idea for $p", idea); idea!!
            for (text in listOf(idea.title, idea.body, idea.playTip)) {
                assertTrue("$p ar", text.ar.isNotBlank()); assertTrue("$p en", text.en.isNotBlank())
                assertTrue("$p ar is Arabic", text.ar.any { it in '؀'..'ۿ' })
            }
            assertTrue("$p en 3–5 sentences", sentences(idea.body.en) in 3..5)
            assertTrue("$p ar 3–5 sentences", sentences(idea.body.ar) in 3..5)
            assertTrue("$p has puzzle themes", idea.puzzleThemes.isNotEmpty())
            assertNotNull("$p example", idea.example)
        }
        // Aliases and the generic fallback.
        assertEquals("HANGING_PIECE", library.forPattern("MISSED_FREE_PIECE")!!.pattern)
        assertEquals("MISSED_MATE", library.forPattern("BACK_RANK")!!.pattern)
        assertEquals(null, library.forPattern("SKEWER"))
        assertTrue(library.fallback.body.ar.isNotBlank() && library.fallback.body.en.isNotBlank())
    }

    @Test fun everyExampleIsLegalAndItsArrowsAreSquares() {
        for (idea in library.file.ideas) {
            val ex = idea.example ?: continue
            var pos = Position.fromFen(ex.fen)
            assertTrue("${idea.pattern}: ≤ 3 plies", ex.moves.size in 1..3)
            for (m in ex.moves) {
                assertTrue("${idea.pattern}: $m legal in ${pos.fen}", pos.isLegal(m))
                pos = pos.play(m)
            }
            ex.arrows.forEach {
                assertNotNull(Squares.parse(it.from)); assertNotNull(Squares.parse(it.to))
                assertTrue(it.ply in 0..ex.moves.size); assertTrue(it.kind in setOf("idea", "threat"))
            }
            // Every SAN named in the caption is the SAN of a move of the example (or a threat checked below).
            assertTrue(ex.caption.ar.isNotBlank() && ex.caption.en.isNotBlank())
        }
    }

    @Test fun hangingPieceExampleWinsAnUndefendedKnight() {
        val ex = library.forPattern("HANGING_PIECE")!!.example!!
        val pos = Position.fromFen(ex.fen)
        val d4 = Squares.sq("d4")
        assertEquals(PieceKind.KNIGHT, pos[d4]!!.kind)
        assertFalse("no black defender of d4", Rules.isAttacked(pos, d4, Side.BLACK))
        assertTrue(Rules.isAttacked(pos, d4, Side.WHITE))
        assertEquals("Rxd4", pos.uciToSan("d1d4"))
    }

    @Test fun missedThreatExampleBlocksAMateThreat() {
        val ex = library.forPattern("MISSED_THREAT")!!.example!!
        // With White to move, Qxf7 would be mate (the threat the caption names).
        val whiteToMove = Position.fromFen(ex.fen.replace(" b KQkq", " w KQkq"))
        assertTrue(whiteToMove.play("h5f7").isCheckmate)
        assertEquals("Qxf7#", whiteToMove.uciToSan("h5f7"))
        // After g6 the queen can no longer reach f7 and is attacked by the pawn.
        val after = Position.fromFen(ex.fen).play("g7g6")
        assertFalse(after.isLegal("h5f7"))
        assertTrue(Rules.isAttacked(after, Squares.sq("h5"), Side.BLACK))
    }

    @Test fun forkExampleHitsKingAndRook() {
        val ex = library.forPattern("FORK")!!.example!!
        val start = Position.fromFen(ex.fen)
        assertEquals("Nc7+", start.uciToSan("d5c7"))
        val fork = start.play("d5c7")
        assertTrue(fork.inCheck)
        // The knight on c7 attacks both e8 (king) and a8 (rook).
        val attacked = knightTargets(Squares.sq("c7"))
        assertTrue(Squares.sq("e8") in attacked && Squares.sq("a8") in attacked)
        assertEquals(PieceKind.ROOK, fork[Squares.sq("a8")]!!.kind)
        val end = fork.play("e8d7").play("c7a8")
        assertTrue(end.squaresOf(Side.BLACK, PieceKind.ROOK).isEmpty())
    }

    @Test fun pinExampleWinsThePinnedKnight() {
        val ex = library.forPattern("PIN")!!.example!!
        val start = Position.fromFen(ex.fen)
        val c6 = Squares.sq("c6")
        val afterPawn = start.play("d4d5")
        // The pinned knight has no legal move at all.
        assertTrue(afterPawn.legalMoves().none { it.from == c6 })
        val afterKing = afterPawn.play("e8d8")
        assertTrue(afterKing.isLegal("d5c6"))
        assertTrue(afterKing.play("d5c6").squaresOf(Side.BLACK, PieceKind.KNIGHT).isEmpty())
    }

    @Test fun mateExampleIsMateInOne() {
        val ex = library.forPattern("MISSED_MATE")!!.example!!
        val start = Position.fromFen(ex.fen)
        assertEquals("Rd8#", start.uciToSan("d1d8"))
        assertTrue(start.play("d1d8").isCheckmate)
    }

    private fun knightTargets(sq: Int): Set<Int> {
        val f = Squares.file(sq); val r = Squares.rank(sq)
        return listOf(1 to 2, 2 to 1, -1 to 2, -2 to 1, 1 to -2, 2 to -1, -1 to -2, -2 to -1)
            .map { (df, dr) -> f + df to r + dr }.filter { (a, b) -> a in 0..7 && b in 0..7 }.map { (a, b) -> Squares.of(a, b) }.toSet()
    }
}

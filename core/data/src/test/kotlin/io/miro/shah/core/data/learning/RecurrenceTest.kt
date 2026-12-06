package io.miro.shah.core.data.learning

import io.miro.shah.core.data.db.MoveEntity
import io.miro.shah.core.data.db.RecurrenceOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Did it repeat?" on synthetic games (stored move rows as the pipeline writes them) and on real board positions. */
class RecurrenceTest {
    private fun mv(
        ply: Int, cls: String?, themes: String? = null, phase: String = "MIDDLEGAME", fen: String? = "fen$ply", uci: String? = "a2a3",
        owner: Boolean = true, state: String? = "VERIFIED", clock: Long? = null,
    ) = MoveEntity(analysisId = 1, ply = ply, gameKey = "g", source = "shah-engine", side = "white", owner = owner, uci = uci,
        fenBefore = fen, classification = cls, state = state, phase = phase, themes = themes, clockMsAfter = clock)

    @Test fun repeatedAvoidedAndNotSeen() {
        val probeCalls = ArrayList<Int>()
        val probe = PositionProbe { fen, _ ->
            probeCalls += fen.removePrefix("fen").toInt()
            if (fen == "fen14") setOf("MISSED_MATE") else emptySet()
        }
        val moves = listOf(
            mv(2, "GOOD", phase = "OPENING"),
            mv(10, "BLUNDER", "HANGING_PIECE"),
            mv(11, "BLUNDER", "FORK", owner = false), // the opponent's error: never the user's repeat
            mv(12, "BEST", "PLAYED_TACTIC FORK"),
            mv(14, "BEST"),
            mv(16, "EXCELLENT"),
        )
        val out = RecurrenceDetector.detect(
            listOf("HANGING_PIECE", "FORK", "MISSED_MATE", "OPENING_PHASE", "TIME_PRESSURE"), moves, probe,
        ).associateBy { it.patternKey }
        assertEquals(RecurrenceOutcome.REPEATED, out.getValue("HANGING_PIECE").outcome)
        assertEquals(10, out.getValue("HANGING_PIECE").ply)
        assertEquals(listOf(10), out.getValue("HANGING_PIECE").repeatPlies)
        assertEquals(RecurrenceOutcome.AVOIDED, out.getValue("FORK").outcome)
        assertEquals(12, out.getValue("FORK").ply)
        assertEquals(RecurrenceOutcome.AVOIDED, out.getValue("MISSED_MATE").outcome)
        assertEquals(14, out.getValue("MISSED_MATE").ply)
        assertEquals(RecurrenceOutcome.AVOIDED, out.getValue("OPENING_PHASE").outcome)
        assertEquals(RecurrenceOutcome.NOT_SEEN, out.getValue("TIME_PRESSURE").outcome)
        assertEquals(null, out.getValue("TIME_PRESSURE").ply)
        // The probe ran at most once per clean owner move, never for the blunder or the opponent's move.
        assertEquals(probeCalls.distinct(), probeCalls)
        assertFalse(10 in probeCalls || 11 in probeCalls)
    }

    @Test fun errorRulesMatchThePlayerModel() {
        val trained = listOf("HANGING_PIECE", "OPENING_PHASE")
        // UNSETTLED errors and moves without a label never count; chesskey names are mapped (LEFT_PIECE_EN_PRISE).
        val unsettled = RecurrenceDetector.detect(trained, listOf(mv(5, "BLUNDER", "HANGING_PIECE", state = "UNSETTLED")), null)
        assertEquals(RecurrenceOutcome.NOT_SEEN, unsettled.first { it.patternKey == "HANGING_PIECE" }.outcome)
        val chesskey = RecurrenceDetector.detect(trained, listOf(mv(5, "MISTAKE", "LEFT_PIECE_EN_PRISE", phase = "OPENING")), null)
        assertEquals(RecurrenceOutcome.REPEATED, chesskey.first { it.patternKey == "HANGING_PIECE" }.outcome)
        assertEquals(RecurrenceOutcome.REPEATED, chesskey.first { it.patternKey == "OPENING_PHASE" }.outcome)
        // An opening inaccuracy is not an OPENING_PHASE repeat (only mistakes/misses/blunders are).
        val inacc = RecurrenceDetector.detect(trained, listOf(mv(3, "INACCURACY", null, phase = "OPENING")), null)
        assertEquals(RecurrenceOutcome.NOT_SEEN, inacc.first { it.patternKey == "OPENING_PHASE" }.outcome)
        assertTrue(RecurrenceDetector.detect(emptyList(), listOf(mv(1, "BLUNDER", "FORK")), null).isEmpty())
    }

    @Test fun timePressureUsesTheClock() {
        val low = RecurrenceDetector.lowClockRule("600+5")
        val moves = listOf(mv(40, "GOOD", clock = 50_000), mv(42, "GOOD", clock = 59_000))
        val r = RecurrenceDetector.detect(listOf("TIME_PRESSURE"), moves, null, low).single()
        assertEquals(RecurrenceOutcome.AVOIDED, r.outcome); assertEquals(40, r.ply); assertEquals(2, r.avoided)
        val blunder = RecurrenceDetector.detect(listOf("TIME_PRESSURE"), listOf(mv(40, "BLUNDER", "TIME_PRESSURE", clock = 5_000)), null, low).single()
        assertEquals(RecurrenceOutcome.REPEATED, blunder.outcome)
        assertFalse(RecurrenceDetector.lowClockRule(null)(mv(1, "GOOD", clock = 1)))
    }

    /** The real board probe on textbook positions (no engine). */
    @Test fun boardProbeFindsTheKindOfPosition() {
        // White can take the undefended knight on a5: taking it handles MISSED_FREE_PIECE; another move does not.
        val free = "7k/8/8/n7/8/8/8/R5K1 w - - 0 1"
        assertTrue(BoardProbe.kinds(free, "a1a5").containsAll(setOf("MISSED_FREE_PIECE", "MISSED_TACTIC")))
        assertFalse("MISSED_FREE_PIECE" in BoardProbe.kinds(free, "g1g2"))
        // White's knight on e4 is attacked by a pawn: a threat and a loose piece (defensive kinds whatever is played).
        val attacked = "7k/8/8/3p4/4N3/8/8/6K1 w - - 0 1"
        val k = BoardProbe.kinds(attacked, "e4c5")
        assertTrue(k.toString(), k.containsAll(setOf("HANGING_PIECE", "MISSED_THREAT")))
        // A quiet position: nothing.
        assertTrue(BoardProbe.kinds("7k/8/8/8/8/8/8/R5K1 w - - 0 1", "a1a2").isEmpty())
        // Garbage FEN never throws.
        assertTrue(BoardProbe.kinds("not a fen", null).isEmpty())

        // End to end: the user moved the attacked knight away (a good move) → HANGING_PIECE AVOIDED.
        val moves = listOf(mv(20, "BEST", fen = attacked, uci = "e4c5"))
        assertEquals(RecurrenceOutcome.AVOIDED, RecurrenceDetector.detect(listOf("HANGING_PIECE"), moves, BoardProbe).single().outcome)
    }
}

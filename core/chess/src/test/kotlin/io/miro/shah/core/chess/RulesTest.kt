package io.miro.shah.core.chess

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RulesTest {
    private fun pos(fen: String) = Rules.position(fen)
    private fun play(p: Position, vararg sans: String): Position = sans.fold(p) { cur, san ->
        val r = Rules.parseSan(cur, san)
        assertTrue("$san in ${cur.fen}: $r", r is SanResult.Ok)
        Rules.play(cur, (r as SanResult.Ok).move)
    }

    @Test fun perftStartPosition() {
        assertEquals(20L, Rules.perft(Rules.start, 1))
        assertEquals(400L, Rules.perft(Rules.start, 2))
        assertEquals(8902L, Rules.perft(Rules.start, 3))
        assertEquals(197281L, Rules.perft(Rules.start, 4))
    }

    @Test fun perftReferencePositions() {
        val kiwipete = pos("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1")
        assertEquals(48L, Rules.perft(kiwipete, 1)); assertEquals(2039L, Rules.perft(kiwipete, 2)); assertEquals(97862L, Rules.perft(kiwipete, 3))
        val p3 = pos("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1")
        assertEquals(14L, Rules.perft(p3, 1)); assertEquals(191L, Rules.perft(p3, 2)); assertEquals(2812L, Rules.perft(p3, 3)); assertEquals(43238L, Rules.perft(p3, 4))
        val p4 = pos("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1")
        assertEquals(6L, Rules.perft(p4, 1)); assertEquals(264L, Rules.perft(p4, 2)); assertEquals(9467L, Rules.perft(p4, 3))
        val p5 = pos("rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8")
        assertEquals(44L, Rules.perft(p5, 1)); assertEquals(1486L, Rules.perft(p5, 2)); assertEquals(62379L, Rules.perft(p5, 3))
    }

    @Test fun bothCastlesProduceSanAndRookMoves() {
        val p = pos("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1")
        val short = Rules.apply(p, "e1g1") as ApplyResult.Ok
        assertEquals("O-O", short.san)
        assertEquals("r3k2r/8/8/8/8/8/8/R4RK1 b kq - 1 1", short.child.fen)
        val long = Rules.apply(short.child, "e8c8") as ApplyResult.Ok
        assertEquals("O-O-O", long.san)
        assertEquals("2kr3r/8/8/8/8/8/8/R4RK1 w - - 2 2", long.child.fen)
        assertTrue(Rules.parseSan(p, "0-0-0") is SanResult.Ok)
    }

    @Test fun cannotCastleThroughCheck() {
        val p = pos("4k3/8/8/8/8/8/5r2/R3K2R w KQ - 0 1")
        assertFalse(Rules.isLegal(p, Move.parse("e1g1")!!))
        assertTrue(Rules.isLegal(p, Move.parse("e1c1")!!))
    }

    @Test fun legalEnPassantAndNormalizedFen() {
        val ep = play(pos("4k3/2p5/8/3P4/8/8/8/4K3 b - - 0 1"), "c5")
        assertEquals("4k3/8/8/2pP4/8/8/8/4K3 w - c6 0 2", ep.fen)
        val captured = Rules.apply(ep, "d5c6") as ApplyResult.Ok
        assertEquals("dxc6", captured.san)
        assertEquals("4k3/8/2P5/8/8/8/8/4K3 b - - 0 2", captured.child.fen)
    }

    @Test fun pinnedEnPassantIsIllegalAndDroppedFromFen() {
        val p = pos("8/8/8/KPp4r/8/8/8/7k w - c6 0 2")
        assertEquals("8/8/8/KPp4r/8/8/8/7k w - - 0 2", p.fen)
        assertFalse(Rules.legalMoves(p).any { it.uci == "b5c6" })
        // A double push with no capturer leaves no en passant square.
        assertEquals("-", play(Rules.start, "e4").fen.split(' ')[3])
    }

    @Test fun underpromotionAndPromotionSan() {
        val p = pos("4k3/1P6/8/8/8/8/6p1/4K3 w - - 0 1")
        val n = Rules.apply(p, "b7b8n") as ApplyResult.Ok
        assertEquals("b8=N", n.san)
        assertTrue(Rules.parseSan(p, "b8N") is SanResult.Ok)
        assertTrue((Rules.parseSan(p, "b8") as SanResult.Illegal).reason.contains("Promotion"))
        assertEquals(4, Rules.legalMoves(p).count { it.from == Squares.parse("b7") })
    }

    @Test fun fenWithBlackToMoveKeepsPlyZero() {
        val p = pos("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1")
        assertEquals(Side.BLACK, p.sideToMove)
        assertEquals("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1", p.fen)
        val r = Rules.apply(p, "e7e5") as ApplyResult.Ok
        assertEquals("e5", r.san); assertEquals(2, r.child.fullmoveNumber)
    }

    @Test fun disambiguationByFileRankAndSquare() {
        val p = pos("4k3/8/8/8/8/8/4K3/R6R w - - 0 1")
        assertEquals("Rad1", Rules.san(p, Move.parse("a1d1")!!))
        val q = pos("4k3/8/8/8/8/Q7/8/Q3K3 w - - 0 1")
        assertEquals("Q1a2", Rules.san(q, Move.parse("a1a2")!!))
        val r = pos("4k3/8/8/8/8/Q7/8/Q1Q1K3 w - - 0 1")
        assertEquals("Qa1b2", Rules.san(r, Move.parse("a1b2")!!))
        assertTrue(Rules.parseSan(r, "Qa1b2") is SanResult.Ok)
        assertTrue(Rules.parseSan(p, "Rhd1") is SanResult.Ok)
        assertTrue((Rules.parseSan(p, "Rd1") as SanResult.Illegal).reason.contains("ambiguous"))
    }

    @Test fun terminalPositionsAndDraws() {
        val mate = play(Rules.start, "f3", "e5", "g4", "Qh4#")
        assertEquals(Outcome.CHECKMATE, Rules.status(mate).outcome)
        assertEquals(Outcome.STALEMATE, Rules.status(pos("7k/5Q2/6K1/8/8/8/8/8 b - - 0 1")).outcome)
        assertEquals(Outcome.INSUFFICIENT_MATERIAL, Rules.status(pos("8/8/8/4k3/8/8/2B5/4K3 w - - 0 1")).outcome)
        assertEquals(Outcome.ONGOING, Rules.status(pos("8/8/8/4k3/8/8/2N1N3/4K3 w - - 0 1")).outcome)
        assertTrue(Rules.status(pos("8/8/8/4k3/8/8/2R5/4K3 w - - 100 80")).fiftyMoveClaimable)
        assertEquals(Outcome.SEVENTY_FIVE_MOVES, Rules.status(pos("8/8/8/4k3/8/8/2R5/4K3 w - - 150 90")).outcome)
    }

    @Test fun invalidFensAreRejectedWithReasons() {
        listOf(
            "8/8/8/8/8/8/8/8 w - - 0 1",                        // no kings
            "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR x KQkq - 0 1",
            "4k3/8/8/8/8/8/8/4K2P w - - 0 1",                   // pawn on first rank
            "4k3/4R3/8/8/8/8/8/4K3 w - - 0 1",                  // side not to move is in check
            "4k3/8/8/8/8/8/8/4K3 w - e9 0 1",
            // State that cannot arise in a game is rejected, as python-chess's
            // is_valid() does, instead of being silently repaired:
            "4k3/8/8/8/8/8/8/4K3 w KQkq - 0 1",                 // castling rights without rooks
            "4k3/8/8/8/8/8/8/4K3 w KK - 0 1",                   // duplicated right
            "4k3/8/8/8/8/8/8/4K3 b - e3 0 1",                   // en passant square without a double-pushed pawn
            "4k3/8/8/8/4P3/8/4N3/4K3 b - e3 0 1",               // the pawn's origin square is occupied
            "4k3/8/8/8/8/2n1n3/8/3K4 w - - 0 1",                // two knights giving check at once
            "4k3/8/8/8/8/3q4/8/r2K2r1 w - - 0 1",               // three checkers
        ).forEach { assertTrue(it, Rules.parseFen(it) is FenResult.Invalid) }
        // A legal en passant square that no pawn can use is kept out of the normalized FEN, not rejected.
        assertEquals("4k3/8/8/8/4P3/8/8/4K3 b - - 0 1", pos("4k3/8/8/8/4P3/8/8/4K3 b - e3 0 1").fen)
    }

    @Test fun illegalMovesAreRejected() {
        assertTrue(Rules.apply(Rules.start, "e2e5") is ApplyResult.Illegal)
        assertTrue(Rules.apply(Rules.start, "zz") is ApplyResult.Illegal)
        assertTrue(Rules.parseSan(Rules.start, "Nf9") is SanResult.Illegal)
        assertTrue(Rules.parseSan(Rules.start, "Ke2") is SanResult.Illegal)
    }

    /** Differential check against python-chess on 16k synthetic plies (golden file from chesskey Build 58). */
    @Test fun differentialAgainstPythonChess() {
        val text = javaClass.classLoader!!.getResource("golden/differential.json")!!.readText()
        val root = Json.parseToJsonElement(text).jsonObject
        var plies = 0
        for (g in root["games"]!!.jsonArray) {
            val game = g.jsonObject
            var p = pos(game["start"]!!.jsonPrimitive.content)
            assertEquals(game["start"]!!.jsonPrimitive.content, p.fen)
            assertEquals(game["startLegal"]!!.jsonArray.map { it.jsonPrimitive.content }.sorted(), Rules.legalMoves(p).map { it.uci }.sorted())
            for (row in game["plies"]!!.jsonArray) {
                val r = row.jsonObject
                val uci = r["uci"]!!.jsonPrimitive.content
                val applied = Rules.apply(p, uci)
                assertTrue("$uci at ${p.fen}", applied is ApplyResult.Ok)
                applied as ApplyResult.Ok
                assertEquals("SAN $uci at ${p.fen}", r["san"]!!.jsonPrimitive.content, applied.san)
                assertEquals("FEN after $uci", r["fen"]!!.jsonPrimitive.content, applied.child.fen)
                val parsed = Rules.parseSan(p, applied.san) as SanResult.Ok
                assertEquals(uci, parsed.move.uci)
                p = applied.child
                assertEquals("legal count at ${p.fen}", r["legal"]!!.jsonPrimitive.int, Rules.legalMoves(p).size)
                val st = Rules.status(p)
                assertEquals(r["check"]!!.jsonPrimitive.boolean, st.inCheck)
                assertEquals(r["mate"]!!.jsonPrimitive.boolean, st.outcome == Outcome.CHECKMATE)
                assertEquals(r["stalemate"]!!.jsonPrimitive.boolean, st.outcome == Outcome.STALEMATE)
                if (r["insufficient"]!!.jsonPrimitive.boolean) assertEquals(Outcome.INSUFFICIENT_MATERIAL, st.outcome)
                plies++
            }
        }
        for (s in root["san"]!!.jsonArray) {
            val o = s.jsonObject
            val p = pos(o["fen"]!!.jsonPrimitive.content)
            for ((uci, san) in o["moves"]!!.jsonObject) assertEquals("$uci at ${p.fen}", san.jsonPrimitive.content, Rules.san(p, Move.parse(uci)!!))
        }
        assertTrue(plies > 15_000)
    }
}

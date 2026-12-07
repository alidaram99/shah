package io.miro.shah.feature.learn

import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Position
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TablebaseTest {

    private fun probe(fen: String) = Tablebase.probe(Position.fromFen(fen))!!

    /** The longest wins of these endings are well known: KQK 10 moves, KRK 16, KPK 28. */
    @Test fun longestMatesMatchTheKnownNumbers() {
        assertEquals(10, Tablebase.table(PieceKind.QUEEN).longestMate())
        assertEquals(16, Tablebase.table(PieceKind.ROOK).longestMate())
        assertEquals(28, Tablebase.table(PieceKind.PAWN).longestMate())
    }

    /** Every sampled position agrees with its own successors (win = a move to a loss, loss = all moves to wins). */
    @Test fun everySampledPositionAgreesWithItsMoves() {
        var checked = 0
        for (piece in listOf('Q', 'R', 'P', 'p')) {
            var n = 0
            for (a in 0 until 64) for (b in 0 until 64) for (c in 0 until 64) {
                if (n++ % 331 != 0 || a == b || b == c || a == c) continue
                if (piece.uppercaseChar() == 'P' && (c < 8 || c >= 56)) continue
                val cells = CharArray(64) { ' ' }
                // A black pawn means black is the strong side: its king is 'k' and the lone king is white.
                cells[a] = if (piece.isLowerCase()) 'k' else 'K'
                cells[b] = if (piece.isLowerCase()) 'K' else 'k'
                cells[c] = piece
                for (side in listOf("w", "b")) {
                    val position = (Position.parseFen("${placement(cells)} $side - - 0 1") as? io.miro.shah.core.chess.FenResult.Ok)?.position ?: continue
                    val result = Tablebase.probe(position)!!
                    val children = position.legalMoves().map { Tablebase.probe(position.play(it))!! }
                    if (children.isEmpty()) {
                        assertEquals(position.fen, if (position.inCheck) -1 else 0, result.wdl)
                    } else {
                        assertEquals(position.fen, children.maxOf { -it.wdl }, result.wdl)
                        val dtm = result.dtm
                        if (result.wdl == 1 && dtm != null) {
                            val quickest = children.filter { it.wdl == -1 }.mapNotNull { it.dtm }.minOrNull()
                            // A promotion into another ending is part of the same count.
                            assertEquals(position.fen, dtm, quickest!! + 1)
                        }
                        if (result.wdl == -1 && dtm != null) assertEquals(position.fen, dtm, children.maxOf { it.dtm!! } + 1)
                    }
                    checked++
                }
            }
        }
        assertTrue("checked $checked", checked > 3000)
    }

    private fun placement(cells: CharArray): String = (7 downTo 0).joinToString("/") { rank ->
        val row = StringBuilder()
        var empty = 0
        for (file in 0..7) {
            val ch = cells[rank * 8 + file]
            if (ch == ' ') empty++ else {
                if (empty > 0) row.append(empty).also { empty = 0 }
                row.append(ch)
            }
        }
        if (empty > 0) row.append(empty)
        row.toString()
    }

    @Test fun knownPositionsOfTheCourse() {
        // The rook pawn with the defending king in the corner is a draw (S1.E1.L08).
        assertEquals(0, probe("7k/8/6K1/7P/8/8/8/8 b - - 0 1").wdl)
        // Perfect play mates in 7 (queen), 14 (rook) from the play-out starts (the validator's Lichess numbers).
        assertEquals(13, probe("8/8/8/4k3/8/8/8/3QK3 w - - 0 1").dtm)
        assertEquals(27, probe("8/8/8/4k3/8/8/8/R3K3 w - - 0 1").dtm)
        // Colours mirrored.
        assertEquals(13, probe("3qk3/8/8/8/4K3/8/8/8 b - - 0 1").dtm)
        assertEquals(1, probe("8/8/8/3k4/8/8/8/R3K2R w - - 0 1").wdl)
        assertNull(Tablebase.probe(Position.START))
    }

    /** The content's tablebase steps were validated with Syzygy: this table must say the same about each listed move. */
    @Test fun agreesWithEveryTablebaseStepOfTheCourses() {
        var moves = 0
        for (course in BundledCourses.catalog.courses.values) for (lesson in course.lessons) for (step in lesson.steps) {
            if (step.type != StepType.FIND_MOVE || step.accept?.rule?.judge != "tablebase") continue
            val position = CourseRules.start(step)
            if (!Tablebase.covers(position)) continue
            for (uci in step.accept.moves + step.solution.first()) {
                assertEquals("${lesson.id}/${step.id} $uci", true, Tablebase.keeps(position, Move.parse(uci)!!))
                moves++
            }
            for (r in step.refutations) {
                assertEquals("${lesson.id}/${step.id} refutes ${r.move}", false, Tablebase.keeps(position, Move.parse(r.move)!!))
                moves++
            }
        }
        assertTrue("only $moves moves", moves >= 15)
    }

    /** The tablebase's own moves meet each mating or promoting play-out within its move budget. */
    @Test fun perfectPlayMeetsThePlayoutGoals() {
        var played = 0
        for (course in BundledCourses.catalog.courses.values) for (lesson in course.lessons) for (step in lesson.steps) {
            val goal = step.goal ?: continue
            if (step.opponent?.tablebase == null || goal.type == "draw") continue
            var position = CourseRules.start(step)
            if (position.squaresOf(position.sideToMove).size != 2) continue // two rooks: no distance table
            var moves = 0
            while (true) {
                val mine = Tablebase.bestMove(position)!!
                position = position.play(mine)
                moves++
                if (position.isCheckmate || (goal.type == "promote_keep_win" && mine.promotion != null)) break
                position = position.play(Tablebase.bestMove(position)!!)
                assertTrue("${lesson.id}/${step.id} over budget", moves < goal.maxMoves!!)
            }
            assertTrue("${lesson.id}/${step.id}: $moves", moves <= goal.maxMoves!!)
            played++
        }
        assertTrue(played >= 5)
    }
}

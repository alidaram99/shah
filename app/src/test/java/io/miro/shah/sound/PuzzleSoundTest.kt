package io.miro.shah.sound

import io.miro.shah.core.chess.Position
import io.miro.shah.feature.today.BoardMotion
import io.miro.shah.feature.today.BoardUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PuzzleSoundTest {
    private val start = Position.START
    private val afterE4 = start.play("e2e4")

    @Test fun silentSetupThenSoundsForSolverAndReply_undoAndHintsAreSilent() {
        val t = PuzzleSoundTracker()
        assertNull(t.onBoard(BoardUi(start.fen)))                                           // nothing shown yet
        assertNull(t.onBoard(BoardUi(afterE4.fen, "e2e4", interactive = true)))             // puzzle set-up (the game's last move)
        // solver plays e7e5 (version 1)
        val afterE5 = afterE4.play("e7e5")
        assertEquals(BoardSound.MOVE, t.onBoard(BoardUi(afterE5.fen, "e7e5", BoardMotion.USER, 1)))
        assertNull(t.onBoard(BoardUi(afterE5.fen, "e7e5", BoardMotion.USER, 1)))            // same board again
        // the reply is a capture-free move: Nf3
        val afterNf3 = afterE5.play("g1f3")
        assertEquals(BoardSound.MOVE, t.onBoard(BoardUi(afterNf3.fen, "g1f3", BoardMotion.OPPONENT, 2, interactive = true)))
    }

    @Test fun wrongMovePlaysItsSoundAndTheUndoIsSilent() {
        val t = PuzzleSoundTracker()
        t.onBoard(BoardUi(afterE4.fen, "e2e4", interactive = true))
        val wrong = afterE4.play("d7d5")
        assertEquals(BoardSound.MOVE, t.onBoard(BoardUi(wrong.fen, "d7d5", BoardMotion.USER, 1)))
        assertNull(t.onBoard(BoardUi(afterE4.fen, "d7d5", BoardMotion.UNDO, 2)))
        // after the undo the next move is read from the restored position: exd5 is a capture
        val capture = wrong.play("e4d5")
        assertEquals(BoardSound.MOVE, t.onBoard(BoardUi(afterE4.play("d7d5").fen, "d7d5", BoardMotion.USER, 3)))
        assertEquals(BoardSound.CAPTURE, t.onBoard(BoardUi(capture.fen, "e4d5", BoardMotion.OPPONENT, 4)))
    }

    @Test fun mateEndsWithTheEndSound() {
        val t = PuzzleSoundTracker()
        val fen = "6k1/5ppp/8/8/8/8/5PPP/R5K1 w - - 0 1"
        val p = Position.fromFen(fen)
        t.onBoard(BoardUi(fen, null, interactive = true))
        assertEquals(BoardSound.GAME_END, t.onBoard(BoardUi(p.play("a1a8").fen, "a1a8", BoardMotion.USER, 1)))
    }
}

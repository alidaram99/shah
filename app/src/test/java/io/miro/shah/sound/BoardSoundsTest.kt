package io.miro.shah.sound

import io.miro.shah.core.chess.GameMove
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.feature.play.FinishReason
import io.miro.shah.feature.play.PlayResult
import io.miro.shah.feature.play.PlaySession
import io.miro.shah.feature.play.PlayState
import io.miro.shah.feature.play.PlayTurn
import org.junit.Assert.*
import org.junit.Test

class BoardSoundsTest {
    @Test fun soundForMove_followsSanSuffixes() {
        assertEquals(BoardSound.MOVE, BoardSound.forMove("Nf3"))
        assertEquals(BoardSound.MOVE, BoardSound.forMove("e4"))
        assertEquals(BoardSound.CAPTURE, BoardSound.forMove("exd5"))
        assertEquals(BoardSound.CAPTURE, BoardSound.forMove("Qxf7"))
        assertEquals(BoardSound.CHECK, BoardSound.forMove("Bb5+"))
        assertEquals(BoardSound.CHECK, BoardSound.forMove("Qxf7+")) // check wins over capture
        assertEquals(BoardSound.CASTLE, BoardSound.forMove("O-O"))
        assertEquals(BoardSound.CASTLE, BoardSound.forMove("O-O-O"))
        assertEquals(BoardSound.GAME_END, BoardSound.forMove("Qxf7#"))
        assertEquals(BoardSound.GAME_END, BoardSound.forMove("e4", gameOver = true))
    }

    @Test fun synthesis_isDeterministic_audible_andNotClipping() {
        BoardSound.entries.forEach { sound ->
            val a = BoardSoundSynth.render(sound)
            assertArrayEquals(sound.name, a, BoardSoundSynth.render(sound))
            assertTrue("${sound.name} is short (≤ 0.6 s)", a.size in 1..(BoardSoundSynth.SAMPLE_RATE * 6 / 10))
            val peak = a.maxOf { kotlin.math.abs(it.toInt()) }
            assertTrue("${sound.name} audible, peak $peak", peak > 4_000)
            assertTrue("${sound.name} below full scale, peak $peak", peak <= 26_000)
            assertTrue("${sound.name} ends quietly", kotlin.math.abs(a.last().toInt()) < 1_500)
        }
        assertTrue(BoardSoundSynth.render(BoardSound.CAPTURE).size > BoardSoundSynth.render(BoardSound.MOVE).size)
    }

    private fun turns(n: Int): List<PlayTurn> = List(n) { i ->
        PlayTurn(Position.fromFen(Position.START_FEN), if (i == 0) null else GameMove("e2e4", sanAt(i)), null, null)
    }
    private fun sanAt(i: Int) = listOf("e4", "e5", "Nxe5", "Bb5+", "O-O", "Qh5#").getOrElse(i - 1) { "a3" }
    private fun state(n: Int, result: PlayResult? = null, id: String = "g1") =
        PlayState(session = PlaySession(id, Side.WHITE, turns(n), 0L, result))

    @Test fun playTracker_firstStateIsSilent_thenOneSoundPerMove_andGameEnd() {
        val t = PlaySoundTracker()
        assertNull(t.onState(PlayState()))                    // no game
        assertNull(t.onState(state(1)))                       // game starts: silent
        assertEquals(BoardSound.MOVE, t.onState(state(2)))    // 1. e4
        assertNull(t.onState(state(2)))                       // same state again
        assertEquals(BoardSound.CAPTURE, t.onState(state(4))) // latest move is Nxe5
        assertEquals(BoardSound.CHECK, t.onState(state(5)))
        assertEquals(BoardSound.GAME_END, t.onState(state(5, PlayResult(Side.WHITE, FinishReason.RESIGNED))))
        assertNull(t.onState(state(5, PlayResult(Side.WHITE, FinishReason.RESIGNED))))
        assertNull(t.onState(state(1, id = "g2")))            // a new game is silent again
        assertEquals(BoardSound.GAME_END, t.onState(state(2, PlayResult(null, FinishReason.REPETITION, savedId = null, saveFailed = false), id = "g2")))
    }
}

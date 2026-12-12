package io.miro.shah.sound

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import io.miro.shah.core.chess.Notation
import io.miro.shah.core.chess.Position
import io.miro.shah.feature.play.PlayState
import io.miro.shah.feature.review.ReviewMode
import io.miro.shah.feature.review.ReviewUiState
import io.miro.shah.feature.review.RetryFeedback
import io.miro.shah.feature.today.BoardMotion
import io.miro.shah.feature.today.BoardUi
import kotlinx.coroutines.flow.StateFlow

/** What to play after a Play-screen state change (pure, unit-tested). */
internal class PlaySoundTracker {
    private var id: String? = null
    private var turns = 0
    private var ended = false

    /** Returns the sound for the change from the previously seen state, or null. The first state of a game is silent. */
    fun onState(state: PlayState): BoardSound? {
        val session = state.session
        if (session == null) { id = null; turns = 0; ended = false; return null }
        if (session.id != id) { id = session.id; turns = session.turns.size; ended = session.result != null; return null }
        val over = session.result != null
        val sound = when {
            session.turns.size > turns -> BoardSound.forMove(session.turn.move?.san.orEmpty(), gameOver = over)
            over && !ended -> BoardSound.GAME_END
            else -> null
        }
        turns = session.turns.size
        ended = over
        return sound
    }
}

/** Plays board sounds for the moves of a game against the engine when the sounds setting is on. */
@Composable
fun PlaySoundEffect(state: StateFlow<PlayState>, enabled: () -> Boolean, sounds: BoardSounds) {
    LaunchedEffect(state) {
        val tracker = PlaySoundTracker()
        state.collect { s -> tracker.onState(s)?.takeIf { enabled() }?.let(sounds::play) }
    }
}

/**
 * O1 in Review: stepping forward one move of the game or of a best line plays that move's sound, and so does the
 * answer to "try the best move". Jumps (a key moment, the first/last button, opening at a ply), stepping back and
 * the first state of a game are silent. Pure and unit-tested; one tracker per Review screen.
 */
internal class ReviewSoundTracker {
    private var key: String? = null
    private var index = 0
    private var feedback: RetryFeedback? = null

    fun onState(state: ReviewUiState): BoardSound? {
        val game = state.game
        if (game == null) { key = null; return null }
        return when (val mode = state.mode) {
            ReviewMode.Browse -> step("browse", state.index) { game.plies.getOrNull(it - 1)?.san }
            is ReviewMode.BestLine -> step("best${mode.forPly}", mode.index) { i ->
                runCatching { Notation.sanLine(Position.fromFen(mode.startFen), mode.line.take(i))?.lastOrNull() }.getOrNull()
            }
            is ReviewMode.Line -> step("line${mode.play.forPly}${mode.play.line.kind}", mode.play.index) { i -> mode.play.line.steps.getOrNull(i - 1)?.san }
            is ReviewMode.Dialog -> { key = "dialog${mode.forPly}"; null }
            // R15: each move played or stepped forward in a free variation sounds like a game move.
            is ReviewMode.Explore -> step("explore${mode.v.startFen}", mode.v.cursor) { i -> mode.v.moves.getOrNull(i - 1)?.san }
            is ReviewMode.Story -> { key = "story${mode.story.gameId}"; null }
            is ReviewMode.Retry -> {
                val k = "retry${mode.forPly}"
                if (key != k) { key = k; feedback = mode.feedback; return null }
                val fb = mode.feedback
                val fresh = fb != null && fb !== feedback
                feedback = fb
                if (!fresh) null else when (fb) {
                    is RetryFeedback.Found -> BoardSound.forMove(fb.san)
                    is RetryFeedback.AlsoGood -> BoardSound.forMove(fb.san)
                    is RetryFeedback.Wrong -> BoardSound.forMove(fb.san)
                    is RetryFeedback.NotBest -> BoardSound.forMove(fb.san)
                    else -> null
                }
            }
        }
    }

    private fun step(k: String, now: Int, sanAt: (Int) -> String?): BoardSound? {
        val first = key != k
        val before = index
        key = k
        index = now
        if (first || now != before + 1) return null
        return sanAt(now)?.let { BoardSound.forMove(it) }
    }
}

/** Plays board sounds while stepping through a game in Review (same Sounds setting as Play). */
@Composable
fun ReviewSoundEffect(state: StateFlow<ReviewUiState>, enabled: () -> Boolean, sounds: BoardSounds) {
    LaunchedEffect(state) {
        val tracker = ReviewSoundTracker()
        state.collect { s -> tracker.onState(s)?.takeIf { enabled() }?.let(sounds::play) }
    }
}

/**
 * O1 in puzzles: the solver's move (right or wrong) and the reply play a move sound. Setting up the puzzle, an undo
 * and hints are silent. The sound follows the move that produced the new board, so it is read from the position the
 * move was played in.
 */
internal class PuzzleSoundTracker {
    private var fen: String? = null
    private var version = -1

    fun onBoard(board: BoardUi): BoardSound? {
        val before = fen
        val seen = version
        fen = board.fen
        version = board.version
        if (before == null || board.version == seen) return null
        if (board.motion != BoardMotion.USER && board.motion != BoardMotion.OPPONENT) return null
        val uci = board.lastMoveUci ?: return null
        val san = runCatching { Position.fromFen(before).uciToSan(uci) }.getOrNull() ?: return BoardSound.MOVE
        return BoardSound.forMove(san)
    }
}

/** Plays board sounds for the moves of a puzzle when the sounds setting is on. */
@Composable
fun PuzzleSoundEffect(state: StateFlow<io.miro.shah.feature.puzzles.PuzzleUi>, enabled: () -> Boolean, sounds: BoardSounds) {
    LaunchedEffect(state) {
        val tracker = PuzzleSoundTracker()
        state.collect { s -> tracker.onBoard(s.board)?.takeIf { enabled() }?.let(sounds::play) }
    }
}

package io.miro.shah.sound

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import io.miro.shah.feature.play.PlayState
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

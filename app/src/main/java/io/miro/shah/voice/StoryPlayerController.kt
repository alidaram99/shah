package io.miro.shah.voice

import io.miro.shah.core.coach.voice.GameStory
import io.miro.shah.core.coach.voice.StoryBeat
import io.miro.shah.core.coach.voice.VoicePlaybackPolicy
import io.miro.shah.core.coach.voice.VoicePlaybackSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class StoryPlayerState(val story: GameStory, val beatIndex: Int, val playing: Boolean)

/** Platform-neutral story transport. The Android speaker is only an injected completion sink. */
class StoryPlayerController(
    private val speaker: NadeemSpeaker,
    private val settings: VoicePlaybackSettings,
    private val onBeat: (StoryBeat, StoryPlayerState) -> Unit = { _, _ -> },
) {
    private val _state = MutableStateFlow<StoryPlayerState?>(null)
    val state: StateFlow<StoryPlayerState?> = _state.asStateFlow()

    fun start(story: GameStory) {
        stop()
        if (story.beats.isEmpty()) return
        setState(StoryPlayerState(story, 0, true))
        speakCurrent()
    }

    fun togglePlayPause() {
        val current = _state.value ?: return
        if (current.playing) {
            speaker.stop()
            setState(current.copy(playing = false))
        } else {
            setState(current.copy(playing = true))
            speakCurrent()
        }
    }

    fun next() = step(1)
    fun previous() = step(-1)

    private fun step(delta: Int) {
        val current = _state.value ?: return
        val index = (current.beatIndex + delta).coerceIn(0, current.story.beats.lastIndex)
        if (index == current.beatIndex) return
        speaker.stop()
        val next = current.copy(beatIndex = index)
        setState(next)
        if (next.playing) speakCurrent()
    }

    fun stop() {
        speaker.stop()
        _state.value = null
    }

    private fun speakCurrent() {
        val current = _state.value ?: return
        val beat = current.story.beats[current.beatIndex]
        val spec = VoicePlaybackPolicy.prepareUtterance(beat.speechText, current.story.language, settings)
        speaker.speak(spec) { onUtteranceComplete(current.story, current.beatIndex) }
    }

    private fun onUtteranceComplete(story: GameStory, index: Int) {
        val current = _state.value ?: return
        if (!current.playing || current.story != story || current.beatIndex != index) return
        if (index == story.beats.lastIndex) {
            setState(current.copy(playing = false))
        } else {
            val next = current.copy(beatIndex = index + 1)
            setState(next)
            speakCurrent()
        }
    }

    private fun setState(next: StoryPlayerState) {
        _state.value = next
        onBeat(next.story.beats[next.beatIndex], next)
    }
}

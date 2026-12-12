package io.miro.shah.voice

import io.miro.shah.core.coach.voice.GameStory
import io.miro.shah.core.coach.voice.SpeechLanguage
import io.miro.shah.core.coach.voice.StoryBeat
import io.miro.shah.core.coach.voice.StoryBeatKind
import io.miro.shah.core.coach.voice.UtteranceSpec
import io.miro.shah.core.coach.voice.VoicePlaybackPolicy
import io.miro.shah.core.coach.voice.VoicePlaybackSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StoryPlayerControllerTest {
    private class FakeSpeaker : NadeemSpeaker {
        private val _state = MutableStateFlow<SpeakerState>(SpeakerState.Idle)
        override val state: StateFlow<SpeakerState> = _state
        val requests = mutableListOf<UtteranceSpec>()
        var completion: (() -> Unit)? = null
        var stops = 0
        override fun speak(spec: UtteranceSpec, onComplete: (() -> Unit)?) {
            requests += spec
            completion = onComplete
            _state.value = SpeakerState.Speaking(requests.size.toString(), spec.text)
        }
        override fun stop() { stops++; completion = null; _state.value = SpeakerState.Idle }
        override fun shutdown() = stop()
        fun finish() { val callback = completion; completion = null; _state.value = SpeakerState.Idle; callback?.invoke() }
    }

    private fun story() = GameStory("g", SpeechLanguage.EN, "Game", (0..3).map { i ->
        StoryBeat("b$i", if (i == 3) StoryBeatKind.TAKEAWAY else StoryBeatKind.HIGHLIGHT,
            i * 2, "Beat $i", "Text $i", "Speech $i")
    }, 10)

    @Test fun completionAdvancesMonotonicallyAndStopsOnTakeaway() {
        val fake = FakeSpeaker()
        val seen = mutableListOf<Int>()
        val player = StoryPlayerController(fake, VoicePlaybackSettings()) { beat, _ -> if (seen.lastOrNull() != beat.ply) seen += beat.ply }
        player.start(story())
        repeat(4) { fake.finish() }
        assertEquals("seen=$seen state=${player.state.value}", listOf(0, 2, 4, 6), seen)
        assertEquals(3, player.state.value?.beatIndex)
        assertFalse(player.state.value!!.playing)
        assertEquals(4, fake.requests.size)
    }

    @Test fun pauseResumePreviousNextAndStopUseTheTransport() {
        val fake = FakeSpeaker()
        val player = StoryPlayerController(fake, VoicePlaybackSettings())
        player.start(story())
        player.togglePlayPause()
        assertFalse(player.state.value!!.playing)
        val requestsBeforeResume = fake.requests.size
        player.togglePlayPause()
        assertTrue(player.state.value!!.playing)
        assertEquals(requestsBeforeResume + 1, fake.requests.size)
        player.next()
        assertEquals(1, player.state.value!!.beatIndex)
        player.previous()
        assertEquals(0, player.state.value!!.beatIndex)
        player.stop()
        assertEquals(null, player.state.value)
        assertTrue(fake.stops >= 4)
    }

    @Test fun policyGatesAutoReviewButExplicitPlaybackRemainsAvailable() {
        val off = VoicePlaybackSettings(enabled = false, autoSpeakReview = true)
        val on = VoicePlaybackSettings(enabled = true, autoSpeakReview = true)
        assertFalse(VoicePlaybackPolicy.shouldSpeak(off, io.miro.shah.core.coach.voice.SpeechTrigger.AUTO_REVIEW))
        assertTrue(VoicePlaybackPolicy.shouldSpeak(on, io.miro.shah.core.coach.voice.SpeechTrigger.AUTO_REVIEW))
        assertTrue(VoicePlaybackPolicy.shouldSpeak(off, io.miro.shah.core.coach.voice.SpeechTrigger.EXPLICIT_PLAY))
    }
}

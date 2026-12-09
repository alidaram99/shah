package io.miro.shah.core.coach.voice

import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.config.CoachSettings
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceSettingsTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun defaultsMatchSpec() {
        val defaults = VoicePlaybackSettings()
        assertFalse(defaults.enabled)
        assertFalse(defaults.autoSpeakReview)
        assertEquals(1.0f, defaults.speechRate, 0.0001f)
        assertEquals(1.0f, defaults.effectiveSpeechRate, 0.0001f)
        assertTrue(defaults.duckOtherAudio)
        assertFalse(defaults.canAutoSpeakReview)
    }

    @Test
    fun speechRateIsSafelyClamped() {
        assertEquals(0.6f, VoicePlaybackSettings(speechRate = 0.1f).effectiveSpeechRate, 0.0001f)
        assertEquals(0.6f, VoicePlaybackSettings(speechRate = -2.0f).effectiveSpeechRate, 0.0001f)
        assertEquals(0.6f, VoicePlaybackSettings(speechRate = 0.6f).effectiveSpeechRate, 0.0001f)
        assertEquals(1.25f, VoicePlaybackSettings(speechRate = 1.25f).effectiveSpeechRate, 0.0001f)
        assertEquals(1.6f, VoicePlaybackSettings(speechRate = 1.6f).effectiveSpeechRate, 0.0001f)
        assertEquals(1.6f, VoicePlaybackSettings(speechRate = 4.0f).effectiveSpeechRate, 0.0001f)
        assertEquals(1.0f, VoicePlaybackSettings(speechRate = Float.NaN).effectiveSpeechRate, 0.0001f)
        assertEquals(1.0f, VoicePlaybackSettings(speechRate = Float.POSITIVE_INFINITY).effectiveSpeechRate, 0.0001f)
        assertEquals(1.0f, VoicePlaybackSettings(speechRate = Float.NEGATIVE_INFINITY).effectiveSpeechRate, 0.0001f)

        assertEquals(1.6f, VoicePlaybackSettings(speechRate = 9.0f).normalized().speechRate, 0.0001f)
        assertEquals(0.6f, VoicePlaybackSettings().withSpeechRate(0.2f).speechRate, 0.0001f)
    }

    @Test
    fun languageRoundTripsWithCoachLanguage() {
        assertEquals(SpeechLanguage.AR, SpeechLanguage.from(CoachLanguage.AR))
        assertEquals(SpeechLanguage.EN, SpeechLanguage.from(CoachLanguage.EN))
        assertEquals(CoachLanguage.AR, SpeechLanguage.AR.toCoachLanguage())
        assertEquals(CoachLanguage.EN, SpeechLanguage.EN.toCoachLanguage())
        assertEquals("ar", SpeechLanguage.AR.bcp47Tag)
        assertEquals("en", SpeechLanguage.EN.bcp47Tag)
    }

    @Test
    fun playbackPolicyGatesTriggersProperly() {
        val disabled = VoicePlaybackSettings(enabled = false, autoSpeakReview = true)
        assertFalse(VoicePlaybackPolicy.shouldSpeak(disabled, SpeechTrigger.AUTO_REVIEW))
        assertFalse(VoicePlaybackPolicy.shouldSpeak(disabled, SpeechTrigger.AUTO_COACH_REPLY))
        assertTrue(VoicePlaybackPolicy.shouldSpeak(disabled, SpeechTrigger.EXPLICIT_PLAY))

        val enabledNoAuto = VoicePlaybackSettings(enabled = true, autoSpeakReview = false)
        assertFalse(VoicePlaybackPolicy.shouldSpeak(enabledNoAuto, SpeechTrigger.AUTO_REVIEW))
        assertTrue(VoicePlaybackPolicy.shouldSpeak(enabledNoAuto, SpeechTrigger.AUTO_COACH_REPLY))
        assertTrue(VoicePlaybackPolicy.shouldSpeak(enabledNoAuto, SpeechTrigger.EXPLICIT_PLAY))

        val fullAuto = VoicePlaybackSettings(enabled = true, autoSpeakReview = true, duckOtherAudio = false)
        assertTrue(VoicePlaybackPolicy.shouldSpeak(fullAuto, SpeechTrigger.AUTO_REVIEW))
        assertTrue(fullAuto.canAutoSpeakReview)
        assertFalse(VoicePlaybackPolicy.shouldDuckOtherAudio(fullAuto))
    }

    @Test
    fun prepareUtteranceFormatsSpeechAndScalesDuration() {
        val slow = VoicePlaybackSettings(enabled = true, speechRate = 0.7f, duckOtherAudio = true)
        val fast = VoicePlaybackSettings(enabled = true, speechRate = 1.5f, duckOtherAudio = false)
        val raw = "**Blunder**: 14. O-O-O allows `Nxf7+` (+2.4) -> losing the rook."

        val uSlow = VoicePlaybackPolicy.prepareUtterance(raw, SpeechLanguage.EN, slow)
        val uFast = VoicePlaybackPolicy.prepareUtterance(raw, SpeechLanguage.EN, fast)

        assertFalse(uSlow.text.contains("**"))
        assertFalse(uSlow.text.contains("O-O-O"))
        assertTrue(uSlow.text.contains("castles queenside"))
        assertTrue(uSlow.text.contains("knight takes f7"))
        assertEquals(0.7f, uSlow.speechRate, 0.0001f)
        assertTrue(uSlow.duckOtherAudio)
        assertFalse(uFast.duckOtherAudio)
        assertTrue("Slower speech rate should take at least as long as faster rate", uSlow.estimatedSeconds >= uFast.estimatedSeconds)
        assertEquals(0, VoicePlaybackPolicy.estimateDurationSeconds("   ", SpeechLanguage.EN))
    }

    @Test
    fun coachSettingsBackwardsCompatibleWithOldJsonWithoutVoiceField() {
        val legacy = json.decodeFromString(CoachSettings.serializer(), """{"provider":"NONE","language":"AR"}""")
        assertEquals(VoicePlaybackSettings(), legacy.voice)

        val updated = legacy.copy(voice = VoicePlaybackSettings(enabled = true, autoSpeakReview = true, speechRate = 1.2f, duckOtherAudio = false))
        val roundTripped = json.decodeFromString(CoachSettings.serializer(), json.encodeToString(CoachSettings.serializer(), updated))
        assertEquals(updated.voice, roundTripped.voice)
    }
}

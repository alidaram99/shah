package io.miro.shah.core.coach.voice

import io.miro.shah.core.coach.config.CoachLanguage
import kotlinx.serialization.Serializable
import kotlin.math.ceil

/**
 * Spoken language supported by Nadeem's voice formatter and Review story narrator.
 * Per R14, Arabic speech uses clear Modern Standard Arabic (MSA).
 */
@Serializable
enum class SpeechLanguage(val bcp47Tag: String) {
    AR("ar"),
    EN("en");

    fun toCoachLanguage(): CoachLanguage = when (this) {
        AR -> CoachLanguage.AR
        EN -> CoachLanguage.EN
    }

    companion object {
        fun from(language: CoachLanguage): SpeechLanguage = when (language) {
            CoachLanguage.AR -> AR
            CoachLanguage.EN -> EN
        }
    }
}

/**
 * User-configurable voice playback preferences (pure Kotlin/JVM model).
 * Persisted by `:app` inside [io.miro.shah.core.coach.config.CoachSettings] and mapped onto
 * Android `TextToSpeech` + audio-focus ducking in the app layer.
 */
@Serializable
data class VoicePlaybackSettings(
    /** Master toggle for Nadeem voice playback (off by default). */
    val enabled: Boolean = false,
    /** Automatically speak Nadeem's explanation when stepping to a move/key moment in Review. */
    val autoSpeakReview: Boolean = false,
    /** Preferred speech rate; always clamped to [MIN_SPEECH_RATE]..[MAX_SPEECH_RATE] via [effectiveSpeechRate]. */
    val speechRate: Float = DEFAULT_SPEECH_RATE,
    /** Duck background music/podcasts while Nadeem is speaking. */
    val duckOtherAudio: Boolean = true,
) {
    /** Safely clamped speech rate within [MIN_SPEECH_RATE]..[MAX_SPEECH_RATE] (non-finite falls back to 1.0f). */
    val effectiveSpeechRate: Float get() = clampSpeechRate(speechRate)

    /** True only when master voice is enabled and Review auto-speak is turned on. */
    val canAutoSpeakReview: Boolean get() = enabled && autoSpeakReview

    /** Returns a copy whose [speechRate] is clamped into [MIN_SPEECH_RATE]..[MAX_SPEECH_RATE]. */
    fun normalized(): VoicePlaybackSettings = copy(speechRate = effectiveSpeechRate)

    /** Returns a copy with [rate] safely clamped into [MIN_SPEECH_RATE]..[MAX_SPEECH_RATE]. */
    fun withSpeechRate(rate: Float): VoicePlaybackSettings = copy(speechRate = clampSpeechRate(rate))

    companion object {
        const val MIN_SPEECH_RATE: Float = 0.6f
        const val MAX_SPEECH_RATE: Float = 1.6f
        const val DEFAULT_SPEECH_RATE: Float = 1.0f

        fun clampSpeechRate(rate: Float): Float =
            if (rate.isFinite()) rate.coerceIn(MIN_SPEECH_RATE, MAX_SPEECH_RATE) else DEFAULT_SPEECH_RATE
    }
}

/** What triggered a speech request, evaluated by [VoicePlaybackPolicy]. */
enum class SpeechTrigger {
    /** Automatic speech when stepping to a move or key moment in Review. */
    AUTO_REVIEW,
    /** Automatic speech when Nadeem emits a new coach reply while voice is enabled. */
    AUTO_COACH_REPLY,
    /** Explicit user tap on a "Listen" button or "Tell it to me" story playback. */
    EXPLICIT_PLAY,
}

/** Platform-neutral TTS utterance payload ready for `:app`'s Android `TextToSpeech` adapter. */
data class UtteranceSpec(
    val text: String,
    val language: SpeechLanguage,
    val speechRate: Float,
    val duckOtherAudio: Boolean,
    val estimatedSeconds: Int,
)

/**
 * Playback policy for Nadeem voice: resolves speech gating, clamps speech rate, formats text for TTS,
 * and estimates spoken duration without any Android runtime dependency.
 */
object VoicePlaybackPolicy {
    private const val WORDS_PER_SECOND_EN = 2.5
    private const val WORDS_PER_SECOND_AR = 2.1

    fun effectiveSpeechRate(settings: VoicePlaybackSettings): Float = settings.effectiveSpeechRate

    fun shouldSpeak(settings: VoicePlaybackSettings, trigger: SpeechTrigger): Boolean = when (trigger) {
        SpeechTrigger.AUTO_REVIEW -> settings.enabled && settings.autoSpeakReview
        SpeechTrigger.AUTO_COACH_REPLY -> settings.enabled
        SpeechTrigger.EXPLICIT_PLAY -> true
    }

    fun shouldDuckOtherAudio(settings: VoicePlaybackSettings): Boolean = settings.duckOtherAudio

    fun prepareUtterance(
        rawText: String,
        language: SpeechLanguage,
        settings: VoicePlaybackSettings,
    ): UtteranceSpec {
        val speech = ChessSpeechFormatter.formatForSpeech(rawText, language)
        val rate = settings.effectiveSpeechRate
        return UtteranceSpec(
            text = speech,
            language = language,
            speechRate = rate,
            duckOtherAudio = settings.duckOtherAudio,
            estimatedSeconds = estimateDurationSeconds(speech, language, rate),
        )
    }

    /** Estimates spoken duration in whole seconds for already-formatted [speechText]. */
    fun estimateDurationSeconds(
        speechText: String,
        language: SpeechLanguage,
        speechRate: Float = VoicePlaybackSettings.DEFAULT_SPEECH_RATE,
    ): Int {
        val trimmed = speechText.trim()
        if (trimmed.isEmpty()) return 0
        val words = trimmed.split(Regex("\\s+")).count { it.isNotBlank() }
        if (words == 0) return 0
        val baseWps = if (language == SpeechLanguage.AR) WORDS_PER_SECOND_AR else WORDS_PER_SECOND_EN
        val effectiveWps = baseWps * VoicePlaybackSettings.clampSpeechRate(speechRate)
        return ceil(words / effectiveWps).toInt().coerceAtLeast(1)
    }
}
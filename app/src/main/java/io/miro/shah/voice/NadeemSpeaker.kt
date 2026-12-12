package io.miro.shah.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.miro.shah.R
import io.miro.shah.core.coach.voice.SpeechLanguage
import io.miro.shah.core.coach.voice.UtteranceSpec
import io.miro.shah.core.coach.voice.VoicePlaybackPolicy
import io.miro.shah.core.coach.voice.VoicePlaybackSettings
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.ButtonSize
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.ShahButton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

sealed interface SpeakerState {
    data object Idle : SpeakerState
    data class Speaking(val utteranceId: String, val text: String) : SpeakerState
    data class Unavailable(val reason: String) : SpeakerState
    data class LanguageMissing(val language: SpeechLanguage) : SpeakerState
}

interface NadeemSpeaker {
    val state: StateFlow<SpeakerState>
    fun speak(spec: UtteranceSpec, onComplete: (() -> Unit)? = null)
    fun stop()
    fun shutdown()
}

/** Android adapter; it does not construct TextToSpeech until the first request. */
class AndroidNadeemSpeaker(context: Context) : NadeemSpeaker {
    private val app = context.applicationContext
    private val audio = app.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val sequence = AtomicLong()
    private val _state = MutableStateFlow<SpeakerState>(SpeakerState.Idle)
    override val state: StateFlow<SpeakerState> = _state.asStateFlow()
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: Pair<UtteranceSpec, (() -> Unit)?>? = null
    private var completion: (() -> Unit)? = null
    private var focusRequest: AudioFocusRequest? = null
    private var focusHeld = false
    private var stopped = false

    override fun speak(spec: UtteranceSpec, onComplete: (() -> Unit)?) {
        main.post {
            if (stopped) return@post
            stopInternal(resetState = false)
            if (tts == null) {
                pending = spec to onComplete
                tts = TextToSpeech(app) { status ->
                    main.post {
                        if (status != TextToSpeech.SUCCESS) {
                            val callback = pending?.second
                            pending = null
                            _state.value = SpeakerState.Unavailable("Text-to-speech could not start")
                            callback?.invoke()
                            return@post
                        }
                        ready = true
                        tts?.setOnUtteranceProgressListener(listener)
                        val request = pending
                        pending = null
                        request?.let { speakReady(it.first, it.second) }
                    }
                }
            } else if (ready) {
                speakReady(spec, onComplete)
            } else {
                pending = spec to onComplete
            }
        }
    }

    private fun speakReady(spec: UtteranceSpec, onComplete: (() -> Unit)?) {
        val engine = tts ?: return
        val locale = when (spec.language) {
            SpeechLanguage.AR -> Locale.forLanguageTag("ar")
            SpeechLanguage.EN -> Locale.forLanguageTag("en")
        }
        val result = runCatching { engine.setLanguage(locale) }.getOrElse {
            _state.value = SpeakerState.Unavailable("Text-to-speech language setup failed")
            onComplete?.invoke()
            return
        }
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            _state.value = SpeakerState.LanguageMissing(spec.language)
            onComplete?.invoke()
            return
        }
        engine.setSpeechRate(spec.speechRate)
        val id = "nadeem-${sequence.incrementAndGet()}"
        completion = onComplete
        if (spec.duckOtherAudio) requestFocus() else abandonFocus()
        _state.value = SpeakerState.Speaking(id, spec.text)
        val params = Bundle().apply { putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, id) }
        val resultCode = runCatching { engine.speak(spec.text, TextToSpeech.QUEUE_FLUSH, params, id) }.getOrElse { TextToSpeech.ERROR }
        if (resultCode == TextToSpeech.ERROR) {
            completion = null
            abandonFocus()
            _state.value = SpeakerState.Unavailable("Text-to-speech could not speak")
            onComplete?.invoke()
        }
    }

    private val listener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String) = Unit
        override fun onDone(utteranceId: String) { main.post { finish(utteranceId, failed = false) } }
        override fun onError(utteranceId: String) { main.post { finish(utteranceId, failed = true) } }
        @Suppress("DEPRECATION")
        override fun onError(utteranceId: String, errorCode: Int) { onError(utteranceId) }
    }

    private fun finish(utteranceId: String, failed: Boolean) {
        val speaking = _state.value as? SpeakerState.Speaking ?: return
        if (speaking.utteranceId != utteranceId) return
        val done = completion
        completion = null
        abandonFocus()
        _state.value = if (failed) SpeakerState.Unavailable("Text-to-speech playback failed") else SpeakerState.Idle
        done?.invoke()
    }

    override fun stop() { main.post { stopInternal(resetState = true) } }

    private fun stopInternal(resetState: Boolean) {
        pending = null
        completion = null
        tts?.stop()
        abandonFocus()
        if (resetState) _state.value = SpeakerState.Idle
    }

    private fun requestFocus() {
        if (focusHeld) return
        val result = if (Build.VERSION.SDK_INT >= 26) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .build()
            focusRequest = request
            audio.requestAudioFocus(request)
        } else {
            @Suppress("DEPRECATION") audio.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        }
        focusHeld = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonFocus() {
        if (!focusHeld) return
        if (Build.VERSION.SDK_INT >= 26) focusRequest?.let(audio::abandonAudioFocusRequest)
        else @Suppress("DEPRECATION") audio.abandonAudioFocus(null)
        focusRequest = null
        focusHeld = false
    }

    override fun shutdown() {
        main.post {
            stopped = true
            stopInternal(resetState = true)
            tts?.shutdown()
            tts = null
            ready = false
        }
    }
}

val LocalNadeemSpeaker = staticCompositionLocalOf<NadeemSpeaker?> { null }
val LocalNadeemVoiceSettings = staticCompositionLocalOf { VoicePlaybackSettings() }

private fun uiSpeechLanguage(context: Context): SpeechLanguage =
    if (context.resources.configuration.locales[0].language == "ar") SpeechLanguage.AR else SpeechLanguage.EN

@Composable
fun VoiceListenButton(
    text: String,
    modifier: Modifier = Modifier,
    label: String = androidx.compose.ui.res.stringResource(R.string.voice_listen),
) {
    val speaker = LocalNadeemSpeaker.current
    val settings = LocalNadeemVoiceSettings.current
    val context = LocalContext.current
    val state by (speaker?.state ?: MutableStateFlow<SpeakerState>(SpeakerState.Idle)).collectAsState()
    val speaking = state is SpeakerState.Speaking
    DisposableEffect(speaker, text) { onDispose { speaker?.stop() } }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
        ShahButton(
            if (speaking) androidx.compose.ui.res.stringResource(R.string.voice_stop) else label,
            onClick = {
                if (speaking) speaker?.stop() else speaker?.speak(
                    VoicePlaybackPolicy.prepareUtterance(text, uiSpeechLanguage(context), settings),
                )
            },
            enabled = speaker != null && text.isNotBlank(),
            variant = ButtonVariant.Ghost,
            size = ButtonSize.Small,
        )
        if (state is SpeakerState.LanguageMissing) Text(
            androidx.compose.ui.res.stringResource(R.string.voice_missing_data),
            style = ShahTheme.type.caption,
            color = ShahTheme.colors.warning,
        )
    }
}

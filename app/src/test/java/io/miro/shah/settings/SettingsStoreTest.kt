package io.miro.shah.settings

import io.miro.shah.core.coach.config.CoachModels
import io.miro.shah.core.coach.config.Dialect
import io.miro.shah.core.coach.config.Effort
import io.miro.shah.core.coach.config.Provider
import io.miro.shah.core.coach.voice.VoicePlaybackSettings
import org.junit.Assert.*
import org.junit.Test

class SettingsStoreTest {
    @Test fun appSettingsRoundTripAndRecoverUnknownEnum() {
        val backend = MapPrefsBackend()
        val store = SettingsStore(backend)
        assertEquals(AppPrefs(), store.current)
        store.update { it.copy(onboardingDone = true, language = AppLanguage.ARABIC, theme = ThemeMode.DARK,
            boardTheme = "slate", pieceSet = "merida", coordinates = Coordinates.OFF,
            notation = Notation.FIGURINES, backgroundAnalysis = false, reanalyseImported = false) }
        assertEquals(store.current, SettingsStore(backend).current)
        backend.map[SettingsStore.K_THEME] = "future-value"
        assertEquals(ThemeMode.SYSTEM, SettingsStore(backend).current.theme)
    }

    @Test fun coachSettingsRoundTripNormaliseAndRecoverCorruptJson() {
        val backend = MapPrefsBackend()
        val store = CoachSettingsStore(backend)
        val otherModel = requireNotNull(CoachModels.defaultFor(Provider.OPENAI)).id
        store.update { it.copy(provider = Provider.ANTHROPIC, modelId = otherModel,
            effort = Effort.HIGH, dialect = Dialect.IRAQI, baseUrl = "  ") }
        assertNull(store.current.modelId)
        assertNull(store.current.baseUrl)
        assertEquals(store.current, CoachSettingsStore(backend).current)
        backend.map[CoachSettingsStore.KEY] = "{broken"
        assertEquals(Provider.NONE, CoachSettingsStore(backend).current.provider)
    }
    @Test fun voiceSettingsPersistAndSpeechRateIsNormalised() {
        val backend = MapPrefsBackend()
        val store = CoachSettingsStore(backend)
        store.update { it.copy(voice = VoicePlaybackSettings(enabled = true, autoSpeakReview = true, speechRate = 9f, duckOtherAudio = false)) }
        assertEquals(VoicePlaybackSettings.MAX_SPEECH_RATE, store.current.voice.speechRate)
        assertEquals(VoicePlaybackSettings.MAX_SPEECH_RATE, CoachSettingsStore(backend).current.voice.speechRate)
        assertTrue(CoachSettingsStore(backend).current.voice.enabled)
        assertFalse(CoachSettingsStore(backend).current.voice.duckOtherAudio)
    }
}

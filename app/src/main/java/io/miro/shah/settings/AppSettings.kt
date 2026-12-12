package io.miro.shah.settings

import android.content.Context
import android.content.SharedPreferences
import io.miro.shah.core.coach.config.CoachModels
import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.config.Provider
import io.miro.shah.core.coach.trust.EndpointValidator
import io.miro.shah.core.coach.trust.TrustStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

/** "Language" in S1. [SYSTEM] follows the phone (default). */
enum class AppLanguage(val tag: String?) {
    SYSTEM(null), ARABIC("ar"), ENGLISH("en");

    companion object {
        fun fromTag(tag: String?): AppLanguage = entries.firstOrNull { it.tag != null && it.tag == tag } ?: SYSTEM
    }
}

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** S3 "Coordinates": inside the board or off (BOARD.md; "Outside" is not offered on phones). */
enum class Coordinates { INSIDE, OFF }

/** S3 "Notation": SAN letters (default, DECISIONS Q4) or figurines. */
enum class Notation { LETTERS, FIGURINES }

/**
 * Everything the user sets outside S2 (the AI coach has its own [CoachSettings]). Defaults follow SCREENS.md §8 and
 * DECISIONS.md. Keys/tokens are NEVER stored here (they live encrypted in Keystore-backed stores).
 */
data class AppPrefs(
    val onboardingDone: Boolean = false,
    val language: AppLanguage = AppLanguage.SYSTEM,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val boardTheme: String = "lapis",
    val pieceSet: String = "cburnett",
    val coordinates: Coordinates = Coordinates.INSIDE,
    val notation: Notation = Notation.LETTERS,
    val showLegalMoves: Boolean = true,
    val showEvalNumber: Boolean = false,
    val premoves: Boolean = false,
    /** O1 board sounds (move, capture, check, castle, game end). Synthesised on the phone, see `BoardSounds`. */
    val sounds: Boolean = true,
    val vibration: Boolean = true,
    val reduceMotion: Boolean = false,
    /** O3/S1 consent: analyse games in the background (WorkManager, battery-not-low ⇒ charging or battery OK). */
    val backgroundAnalysis: Boolean = true,
    /** S1 Data: add Shah's evals beside classification-only chesskey imports (FORMAT §7.6, `:core:data` switch). */
    val reanalyseImported: Boolean = true,
    /** S1: the user paused Chess.com sync (the account stays linked). Checked by every sync entry point. */
    val chessComPaused: Boolean = false,
    /** S1: the user paused the Lichess opening explorer (no position leaves the phone for opening statistics). */
    val lichessPaused: Boolean = false,
)

/** Minimal string/boolean storage; SharedPreferences on Android, a map in JVM tests. */
interface PrefsBackend {
    fun getString(key: String): String?
    fun getBoolean(key: String): Boolean?
    fun edit(block: Editor.() -> Unit)

    interface Editor {
        fun putString(key: String, value: String?)
        fun putBoolean(key: String, value: Boolean)
    }
}

class SharedPrefsBackend(private val prefs: SharedPreferences) : PrefsBackend {
    override fun getString(key: String): String? = prefs.getString(key, null)
    override fun getBoolean(key: String): Boolean? = if (prefs.contains(key)) prefs.getBoolean(key, false) else null
    override fun edit(block: PrefsBackend.Editor.() -> Unit) {
        val e = prefs.edit()
        object : PrefsBackend.Editor {
            override fun putString(key: String, value: String?) { if (value == null) e.remove(key) else e.putString(key, value) }
            override fun putBoolean(key: String, value: Boolean) { e.putBoolean(key, value) }
        }.block()
        e.apply()
    }

    companion object {
        /** Plain settings file: backed up (it holds no secrets). */
        const val FILE = "shah_settings"
        fun create(context: Context) = SharedPrefsBackend(context.getSharedPreferences(FILE, Context.MODE_PRIVATE))
    }
}

class MapPrefsBackend : PrefsBackend {
    val map = HashMap<String, Any>()
    override fun getString(key: String): String? = map[key] as? String
    override fun getBoolean(key: String): Boolean? = map[key] as? Boolean
    override fun edit(block: PrefsBackend.Editor.() -> Unit) {
        object : PrefsBackend.Editor {
            override fun putString(key: String, value: String?) { if (value == null) map.remove(key) else map[key] = value }
            override fun putBoolean(key: String, value: Boolean) { map[key] = value }
        }.block()
    }
}

/** App settings as a [StateFlow]; every change is written through immediately. */
class SettingsStore(private val backend: PrefsBackend) {
    private val _prefs = MutableStateFlow(load())
    val prefs: StateFlow<AppPrefs> = _prefs.asStateFlow()
    val current: AppPrefs get() = _prefs.value

    fun update(transform: (AppPrefs) -> AppPrefs) {
        synchronized(this) {
            val next = transform(_prefs.value)
            if (next == _prefs.value) return
            save(next)
            _prefs.value = next
        }
    }

    private fun load(): AppPrefs {
        val d = AppPrefs()
        fun b(k: String, def: Boolean) = backend.getBoolean(k) ?: def
        fun <E : Enum<E>> e(k: String, values: Array<E>, def: E) = backend.getString(k)?.let { s -> values.firstOrNull { it.name == s } } ?: def
        return AppPrefs(
            onboardingDone = b(K_ONBOARDING, d.onboardingDone),
            language = e(K_LANGUAGE, AppLanguage.entries.toTypedArray(), d.language),
            theme = e(K_THEME, ThemeMode.entries.toTypedArray(), d.theme),
            boardTheme = backend.getString(K_BOARD) ?: d.boardTheme,
            pieceSet = backend.getString(K_PIECES) ?: d.pieceSet,
            coordinates = e(K_COORDS, Coordinates.entries.toTypedArray(), d.coordinates),
            notation = e(K_NOTATION, Notation.entries.toTypedArray(), d.notation),
            showLegalMoves = b(K_LEGAL, d.showLegalMoves),
            showEvalNumber = b(K_EVAL_NUMBER, d.showEvalNumber),
            premoves = b(K_PREMOVES, d.premoves),
            sounds = b(K_SOUNDS, d.sounds),
            vibration = b(K_VIBRATION, d.vibration),
            reduceMotion = b(K_REDUCE_MOTION, d.reduceMotion),
            backgroundAnalysis = b(K_BACKGROUND, d.backgroundAnalysis),
            reanalyseImported = b(K_REANALYSE, d.reanalyseImported),
            chessComPaused = b(K_CHESSCOM_PAUSED, d.chessComPaused),
            lichessPaused = b(K_LICHESS_PAUSED, d.lichessPaused),
        )
    }

    private fun save(p: AppPrefs) = backend.edit {
        putBoolean(K_ONBOARDING, p.onboardingDone)
        putString(K_LANGUAGE, p.language.name)
        putString(K_THEME, p.theme.name)
        putString(K_BOARD, p.boardTheme)
        putString(K_PIECES, p.pieceSet)
        putString(K_COORDS, p.coordinates.name)
        putString(K_NOTATION, p.notation.name)
        putBoolean(K_LEGAL, p.showLegalMoves)
        putBoolean(K_EVAL_NUMBER, p.showEvalNumber)
        putBoolean(K_PREMOVES, p.premoves)
        putBoolean(K_SOUNDS, p.sounds)
        putBoolean(K_VIBRATION, p.vibration)
        putBoolean(K_REDUCE_MOTION, p.reduceMotion)
        putBoolean(K_BACKGROUND, p.backgroundAnalysis)
        putBoolean(K_REANALYSE, p.reanalyseImported)
        putBoolean(K_CHESSCOM_PAUSED, p.chessComPaused)
        putBoolean(K_LICHESS_PAUSED, p.lichessPaused)
    }

    companion object {
        const val K_ONBOARDING = "onboarding.done"
        const val K_LANGUAGE = "ui.language"
        const val K_THEME = "ui.theme"
        const val K_BOARD = "board.theme"
        const val K_PIECES = "board.pieces"
        const val K_COORDS = "board.coordinates"
        const val K_NOTATION = "board.notation"
        const val K_LEGAL = "board.legalMoves"
        const val K_EVAL_NUMBER = "board.evalNumber"
        const val K_PREMOVES = "board.premoves"
        const val K_SOUNDS = "sound.enabled"
        const val K_VIBRATION = "sound.vibration"
        const val K_REDUCE_MOTION = "a11y.reduceMotion"
        const val K_BACKGROUND = "analysis.background"
        const val K_REANALYSE = "analysis.reanalyseImported"
        const val K_CHESSCOM_PAUSED = "source.chesscom.paused"
        const val K_LICHESS_PAUSED = "source.lichess.paused"
    }
}

/**
 * S2 settings (provider, model, effort, answer length, dialect, endpoint) as JSON in the plain settings file. The API
 * key is not part of [CoachSettings]. A corrupt value falls back to the defaults (basic coach) instead of crashing.
 */
class CoachSettingsStore(private val backend: PrefsBackend) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<CoachSettings> = _settings.asStateFlow()
    val current: CoachSettings get() = _settings.value

    fun update(transform: (CoachSettings) -> CoachSettings) {
        synchronized(this) {
            val next = transform(_settings.value).normalised()
            if (next == _settings.value) return
            backend.edit { putString(KEY, json.encodeToString(CoachSettings.serializer(), next)) }
            _settings.value = next
        }
    }

    private fun load(): CoachSettings = backend.getString(KEY)
        ?.let { runCatching { json.decodeFromString(CoachSettings.serializer(), it) }.getOrNull() }
        ?.normalised()
        ?: CoachSettings()

    /** A model id of the other provider is dropped (back to the default); blank endpoint = official endpoint. */
    private fun CoachSettings.normalised(): CoachSettings {
        val other = Provider.entries.filter { it != provider }.flatMap { CoachModels.presets(it) }.map { it.id }.toSet()
        val model = modelId?.trim()?.takeIf { it.isNotEmpty() && provider != Provider.NONE && it !in other }
        // R6: only a valid custom endpoint is ever stored (https, or http to this phone); anything else = official.
        return copy(modelId = model, baseUrl = EndpointValidator.normalisedOrNull(baseUrl), voice = voice.normalized())
    }

    companion object {
        const val KEY = "coach.settings"
    }
}

/** Usage meter and diagnostics live in their own private file (not backed up, no keys in it). */
class SharedPrefsTrustStore(private val prefs: SharedPreferences) : TrustStore {
    override fun read(key: String): String? = prefs.getString(key, null)
    override fun write(key: String, value: String) { prefs.edit().putString(key, value).apply() }

    companion object {
        const val FILE = "shah_ai_trust"
        fun create(context: Context) = SharedPrefsTrustStore(context.getSharedPreferences(FILE, Context.MODE_PRIVATE))
    }
}

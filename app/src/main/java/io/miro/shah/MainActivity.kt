package io.miro.shah

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.core.designsystem.ShahBoardThemes
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.navigation.ShahNavigation
import io.miro.shah.feature.coach.LocalCoachConversation
import io.miro.shah.feature.coach.ShahCoachConversation
import io.miro.shah.voice.LocalNadeemSpeaker
import io.miro.shah.voice.LocalNadeemVoiceSettings
import io.miro.shah.feature.library.IncomingImports
import io.miro.shah.feature.library.IncomingPgn
import io.miro.shah.feature.library.PgnIntents
import kotlinx.coroutines.launch
import io.miro.shah.settings.AppLocale
import io.miro.shah.settings.SharedPrefsBackend
import io.miro.shah.settings.SettingsStore
import io.miro.shah.settings.ThemeMode

class MainActivity : ComponentActivity() {
    private val link = mutableStateOf<String?>(null)

    override fun attachBaseContext(base: Context) {
        val language = SettingsStore(SharedPrefsBackend.create(base)).current.language
        super.attachBaseContext(AppLocale.wrap(base, language))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = AppContainer.from(this)
        link.value = if (savedInstanceState == null) linkOf(intent) else savedInstanceState.getString("pendingLink")
        AppLocale.systemChoice(this)?.let { choice ->
            container.settings.update { it.copy(language = choice) }
        }
        setContent {
            val prefs by container.settings.prefs.collectAsStateWithLifecycle()
            val voiceSettings by container.coachSettings.settings.collectAsStateWithLifecycle()
            val dark = when (prefs.theme) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            SideEffect {
                val bar = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = bar, navigationBarStyle = bar)
            }
            ShahTheme(
                darkTheme = dark,
                boardTheme = ShahBoardThemes.byId(prefs.boardTheme),
                reduceMotionSetting = prefs.reduceMotion,
            ) {
                val inlineConversation = remember(container) {
                    ShahCoachConversation(container.coach, container::effectiveCoachSettings, container.coachPorts)
                }
                CompositionLocalProvider(
                    LocalCoachConversation provides inlineConversation,
                    LocalNadeemSpeaker provides container.voice,
                    LocalNadeemVoiceSettings provides voiceSettings.voice,
                ) {
                    ShahNavigation(container, link.value) { link.value = null }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pendingLink", link.value)
        super.onSaveInstanceState(outState)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        link.value = linkOf(intent)
    }

    /**
     * A5: a PGN file opened with Shah, or PGN text/file shared to Shah, is read now (while this activity holds the
     * read permission) into [IncomingImports]; the shell then opens the import screen (after onboarding if needed).
     * Other VIEW intents are `shah://` links.
     */
    private fun linkOf(intent: Intent?): String? {
        if (intent == null) return null
        if (PgnIntents.isImport(intent)) {
            val read = Intent(intent)
            AppContainer.from(this).appScope.launch {
                IncomingImports.offer(PgnIntents.read(applicationContext, read) ?: IncomingPgn.Unreadable(tooLarge = false))
            }
            return PgnIntents.IMPORT_LINK
        }
        return intent.data?.toString()?.takeIf { it.startsWith("shah:") }
    }

    override fun onResume() {
        super.onResume()
        AppContainer.from(this).updater.onResume()
    }
}

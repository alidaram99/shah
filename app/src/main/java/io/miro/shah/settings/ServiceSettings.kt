package io.miro.shah.settings

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.miro.shah.AppContainer
import io.miro.shah.R
import io.miro.shah.core.coach.config.*
import io.miro.shah.core.coach.llm.ConnectionResult
import io.miro.shah.core.coach.llm.LlmError
import io.miro.shah.core.data.analysis.AnalysisScheduler
import io.miro.shah.core.data.sync.SyncReport
import io.miro.shah.core.designsystem.components.PasteTrailingButton
import io.miro.shah.core.designsystem.components.ShahSwitchRow
import io.miro.shah.core.designsystem.components.ShahTextField
import io.miro.shah.security.TokenStore
import io.miro.shah.voice.SpeakerState
import io.miro.shah.core.coach.voice.SpeechLanguage
import io.miro.shah.core.coach.voice.VoicePlaybackPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun CoachSettingsScreen(c: AppContainer, open: (SettingsPage) -> Unit) {
    val settings by c.coachSettings.settings.collectAsStateWithLifecycle()
    Text(stringResource(R.string.settings_ai_intro), style = MaterialTheme.typography.bodySmall)
    Note(stringResource(R.string.settings_consent))
    Choices(R.string.settings_provider, settings.provider, listOf(
        Provider.NONE to stringResource(R.string.settings_basic),
        Provider.ANTHROPIC to "Anthropic", Provider.OPENAI to "OpenAI",
    )) { provider -> c.coachSettings.update { it.copy(provider = provider, modelId = null, baseUrl = null) } }
    Choices(R.string.settings_dialect, settings.dialect, labels(Dialect.entries,
        R.string.settings_standard, R.string.settings_iraqi)) { dialect ->
        c.coachSettings.update { it.copy(dialect = dialect) }
    }
    Text(stringResource(R.string.voice_settings_title), style = MaterialTheme.typography.titleMedium)
    SwitchRow(stringResource(R.string.voice_enabled), settings.voice.enabled, { enabled ->
        c.coachSettings.update { it.copy(voice = it.voice.copy(enabled = enabled)) }
        if (!enabled) c.voice.stop()
    }, summary = stringResource(R.string.voice_settings_sub))
    SwitchRow(stringResource(R.string.voice_auto_review), settings.voice.autoSpeakReview,
        { enabled -> c.coachSettings.update { it.copy(voice = it.voice.copy(autoSpeakReview = enabled)) } },
        enabled = settings.voice.enabled)
    Choices(R.string.voice_speed, settings.voice.effectiveSpeechRate,
        listOf(0.75f to "0.75×", 1.0f to "1.0×", 1.25f to "1.25×", 1.5f to "1.5×")) { rate ->
        c.coachSettings.update { it.copy(voice = it.voice.withSpeechRate(rate)) }
    }
    SwitchRow(stringResource(R.string.voice_duck_audio), settings.voice.duckOtherAudio,
        { enabled -> c.coachSettings.update { it.copy(voice = it.voice.copy(duckOtherAudio = enabled)) } })
    val voiceState by c.voice.state.collectAsStateWithLifecycle()
    val voiceTestSample = stringResource(R.string.voice_test_sample)
    Button(onClick = {
        if (voiceState is SpeakerState.Speaking) c.voice.stop()
        else c.voice.speak(VoicePlaybackPolicy.prepareUtterance(
            voiceTestSample, SpeechLanguage.from(settings.language), settings.voice,
        ))
    }) { Text(stringResource(if (voiceState is SpeakerState.Speaking) R.string.voice_stop else R.string.voice_test)) }
    when (voiceState) {
        is SpeakerState.LanguageMissing -> Text(stringResource(R.string.voice_missing_data), color = MaterialTheme.colorScheme.error)
        is SpeakerState.Unavailable -> Text(stringResource(R.string.voice_unavailable), color = MaterialTheme.colorScheme.error)
        else -> Unit
    }
    ShellLink(R.string.trust_sharing_title) { open(SettingsPage.AI_SHARING) }
    ShellLink(R.string.trust_usage_title) { open(SettingsPage.AI_USAGE) }
    ShellLink(R.string.trust_diag_title) { open(SettingsPage.AI_DIAGNOSTICS) }
    val provider = settings.provider
    if (provider == Provider.NONE) return
    val models = CoachModels.presets(provider).map { it.id to io.miro.shah.core.designsystem.ltrIsolate(it.id) }
    Choices(R.string.settings_model, settings.model, models) { model ->
        c.coachSettings.update { it.copy(modelId = model) }
    }
    if (settings.preset?.acceptsEffort == true) {
        Choices(R.string.settings_effort, settings.effort, labels(Effort.entries,
            R.string.settings_low, R.string.settings_medium, R.string.settings_high)) { effort ->
            c.coachSettings.update { it.copy(effort = effort) }
        }
    }
    if (settings.preset?.acceptsEffort != true) {
        Text(stringResource(R.string.settings_effort_unsupported), style = MaterialTheme.typography.bodySmall)
    }
    val length = AnswerLength.entries.firstOrNull { it.maxOutputTokens == settings.maxOutputTokens } ?: AnswerLength.NORMAL
    Choices(R.string.settings_length, length, labels(AnswerLength.entries,
        R.string.settings_short, R.string.settings_normal, R.string.settings_long)) { answer ->
        c.coachSettings.update { it.withAnswerLength(answer) }
    }
    EndpointField(c, settings)
    key(provider) {
        SecretEditor(R.string.settings_key, { c.aiKeys.get(provider) },
            { c.aiKeys.put(provider, it) }, { c.aiKeys.remove(provider) }) { hasKey, changed ->
            key(settings, changed) {
                val scope = rememberCoroutineScope()
                var testing by remember { mutableStateOf(false) }
                var result by remember { mutableStateOf<Int?>(null) }
                Button(enabled = hasKey && !testing, onClick = {
                    testing = true
                    scope.launch {
                        try {
                            val client = c.llmClients.create(settings) ?: return@launch
                            result = when (val status = c.connectionTester.test(client, settings)) {
                                is ConnectionResult.Ok -> R.string.settings_test_ok
                                is ConnectionResult.Failed -> when (status.error) {
                                    is LlmError.InvalidKey -> R.string.settings_test_key
                                    is LlmError.ModelNotFound -> R.string.settings_test_model
                                    is LlmError.Quota, is LlmError.RateLimited -> R.string.settings_test_quota
                                    is LlmError.NoNetwork, is LlmError.Timeout -> R.string.settings_test_network
                                    else -> R.string.settings_test_error
                                }
                            }
                        } finally {
                            testing = false
                        }
                    }
                }) { Text(stringResource(if (testing) R.string.settings_testing else R.string.settings_test)) }
                result?.let { Text(stringResource(it)) }
            }
        }
    }
}

@Composable
internal fun DataSettings(c: AppContainer, prefs: AppPrefs, open: (SettingsPage) -> Unit) {
    SwitchRow(stringResource(R.string.settings_upgrade), prefs.reanalyseImported, { value ->
        c.settings.update { it.copy(reanalyseImported = value) }
        c.applyReanalyseImported(value)
    })
    SwitchRow(stringResource(R.string.onb_background_title), prefs.backgroundAnalysis, { value ->
        c.settings.update { it.copy(backgroundAnalysis = value) }
        c.applyBackgroundAnalysis(value)
    }, summary = stringResource(R.string.onb_background_sub))
    ShellLink(R.string.mem_bk_title) { open(SettingsPage.BACKUP) }
    ShellLink(R.string.settings_link) { open(SettingsPage.LINK) }
    ShellLink(R.string.settings_reimport) { open(SettingsPage.IMPORT) }
    val vm = viewModel { ManualSync(c) }
    val state by vm.status.collectAsStateWithLifecycle()
    Button(enabled = state !is SyncStatus.Working, onClick = vm::start) { Text(stringResource(R.string.settings_sync)) }
    when (val status = state) {
        SyncStatus.Idle -> Unit
        is SyncStatus.Working -> {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(if (status.total > 0) stringResource(R.string.onb_sync_progress, status.done, status.total)
                else stringResource(R.string.onb_syncing))
        }
        is SyncStatus.Finished -> Text(when (status.report.status) {
            SyncReport.Status.OK -> stringResource(R.string.settings_sync_done, status.report.newGames, status.report.failedMonths.size)
            SyncReport.Status.NO_USERNAME -> stringResource(R.string.settings_sync_no_user)
            SyncReport.Status.PAUSED -> stringResource(R.string.hold_chesscom_paused)
            SyncReport.Status.NOT_FOUND -> stringResource(R.string.onb_sync_not_found)
            SyncReport.Status.RATE_LIMITED -> stringResource(R.string.onb_rate_limited)
            SyncReport.Status.FAILED -> stringResource(R.string.onb_sync_failed)
        })
        SyncStatus.Failed -> Text(stringResource(R.string.onb_sync_failed))
    }
    SecretEditor(R.string.settings_lichess, { c.tokens.get(TokenStore.LICHESS) },
        { c.tokens.put(TokenStore.LICHESS, it) }, { c.tokens.remove(TokenStore.LICHESS) })
}

private sealed interface SyncStatus {
    data object Idle : SyncStatus
    data class Working(val done: Int = 0, val total: Int = 0) : SyncStatus
    data class Finished(val report: SyncReport) : SyncStatus
    data object Failed : SyncStatus
}

private class ManualSync(private val c: AppContainer) : ViewModel() {
    val status = MutableStateFlow<SyncStatus>(SyncStatus.Idle)

    fun start() {
        if (status.value is SyncStatus.Working) return
        status.value = SyncStatus.Working()
        c.appScope.launch {
            try {
                val report = c.data.sync.sync { status.value = SyncStatus.Working(it.monthsDone, it.monthsTotal) }
                status.value = SyncStatus.Finished(report)
                if (report.status == SyncReport.Status.OK) {
                    if (report.newGames > 0 && c.settings.current.backgroundAnalysis) AnalysisScheduler.runSoon(c.app)
                    c.data.sync.refreshRatings()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (status.value is SyncStatus.Working) status.value = SyncStatus.Failed
            }
        }
    }
}

/**
 * API key / token editor (P1-12/P1-13). The saved value is never put in UI state: only its last four characters are
 * kept, shown as "••••••••3f9A" in a read-only field. A new value is typed or pasted into an LTR secret field.
 * The window is FLAG_SECURE while the editor is on screen (no screenshots, no recents thumbnail).
 */
@Composable
private fun SecretEditor(
    label: Int,
    secret: () -> String?,
    save: (String) -> Unit,
    clear: () -> Unit,
    actions: @Composable (Boolean, Int) -> Unit = { _, _ -> },
) {
    SecureWindow()
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var draft by remember { mutableStateOf("") }
    var tail by remember { mutableStateOf<String?>(null) }
    var replacing by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var changed by remember { mutableIntStateOf(0) }
    val stored = tail != null
    suspend fun refresh(operation: () -> Unit = {}) {
        try {
            tail = withContext(Dispatchers.IO) { operation(); secret()?.let { secretTail(it) } }
            draft = ""
            replacing = false
            failed = false
            changed++
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        } finally {
            busy = false
        }
    }
    LaunchedEffect(Unit) { refresh() }
    val title = stringResource(label)
    if (stored && !replacing) {
        ShahTextField(maskedSaved(tail.orEmpty()), {}, title, Modifier.fillMaxWidth(), readOnly = true, secret = true, ltr = true)
        Text(stringResource(R.string.settings_saved), style = MaterialTheme.typography.bodySmall)
    } else {
        ShahTextField(draft, { draft = it }, title, Modifier.fillMaxWidth(), enabled = !busy, secret = true, ltr = true,
            trailing = { PasteTrailingButton({ clipboard.getText()?.text?.let { draft = it.trim() } }, enabled = !busy) })
    }
    if (failed) Text(stringResource(R.string.settings_secret_error), color = MaterialTheme.colorScheme.error)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (stored && !replacing) {
            Button(enabled = !busy, onClick = { replacing = true }) { Text(stringResource(R.string.settings_replace)) }
        } else {
            Button(enabled = !busy && draft.isNotBlank(), onClick = {
                val value = draft.trim()
                busy = true
                scope.launch { refresh { save(value) } }
            }) { Text(stringResource(R.string.settings_save)) }
        }
        TextButton(enabled = !busy && stored, onClick = {
            busy = true
            scope.launch { refresh(clear) }
        }) { Text(stringResource(R.string.settings_clear)) }
    }
    actions(stored && !busy, changed)
}

/** The only part of a saved secret the UI ever holds. */
internal fun secretTail(secret: String): String = secret.takeLast(4)

/** Read-only display value for [secretTail]: the design system's last-4 mask turns it into "••••••••3f9A". */
internal fun maskedSaved(tail: String): String = "••••$tail"

/** Reference-counted FLAG_SECURE: several secret editors on one screen share one flag. */
internal class SecureWindowGate(private val apply: (Boolean) -> Unit) {
    private var holders = 0
    fun acquire() { if (holders++ == 0) apply(true) }
    fun release() { if (holders > 0 && --holders == 0) apply(false) }
}

@Composable
private fun SecureWindow() {
    val activity = LocalContext.current.findActivity() ?: return
    DisposableEffect(activity) {
        val gate = gates.getOrPut(activity) {
            SecureWindowGate { on ->
                if (on) activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
        gate.acquire()
        onDispose {
            gate.release()
        }
    }
}

private val gates = java.util.WeakHashMap<Activity, SecureWindowGate>()

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

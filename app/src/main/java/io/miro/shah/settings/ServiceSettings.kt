package io.miro.shah.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
import io.miro.shah.core.designsystem.components.ShahSwitchRow
import io.miro.shah.security.TokenStore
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
        SecretEditor(R.string.settings_key, { c.aiKeys.get(provider) != null },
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
            SyncReport.Status.NOT_FOUND -> stringResource(R.string.onb_sync_not_found)
            SyncReport.Status.RATE_LIMITED -> stringResource(R.string.onb_rate_limited)
            SyncReport.Status.FAILED -> stringResource(R.string.onb_sync_failed)
        })
        SyncStatus.Failed -> Text(stringResource(R.string.onb_sync_failed))
        SyncStatus.Paused -> Text(stringResource(R.string.hold_chesscom_paused))
    }
    SecretEditor(R.string.settings_lichess, { c.tokens.get(TokenStore.LICHESS) != null },
        { c.tokens.put(TokenStore.LICHESS, it) }, { c.tokens.remove(TokenStore.LICHESS) })
}

private sealed interface SyncStatus {
    data object Idle : SyncStatus
    data class Working(val done: Int = 0, val total: Int = 0) : SyncStatus
    data class Finished(val report: SyncReport) : SyncStatus
    data object Failed : SyncStatus
    /** S1: the user paused Chess.com sync. */
    data object Paused : SyncStatus
}

private class ManualSync(private val c: AppContainer) : ViewModel() {
    val status = MutableStateFlow<SyncStatus>(SyncStatus.Idle)

    fun start() {
        if (status.value is SyncStatus.Working) return
        if (c.settings.current.chessComPaused) { status.value = SyncStatus.Paused; return }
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

@Composable
private fun SecretEditor(
    label: Int,
    exists: () -> Boolean,
    save: (String) -> Unit,
    clear: () -> Unit,
    actions: @Composable (Boolean, Int) -> Unit = { _, _ -> },
) {
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf("") }
    var stored by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var changed by remember { mutableIntStateOf(0) }
    suspend fun refresh(operation: () -> Unit = {}) {
        try {
            stored = withContext(Dispatchers.IO) { operation(); exists() }
            draft = ""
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
    OutlinedTextField(draft, { draft = it }, modifier = Modifier.fillMaxWidth(), enabled = !busy,
        label = { Text(stringResource(label)) }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
    if (stored) Text(stringResource(R.string.settings_saved))
    if (failed) Text(stringResource(R.string.settings_secret_error), color = MaterialTheme.colorScheme.error)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(enabled = !busy && draft.isNotBlank(), onClick = {
            val value = draft.trim()
            busy = true
            scope.launch { refresh { save(value) } }
        }) { Text(stringResource(R.string.settings_save)) }
        TextButton(enabled = !busy && stored, onClick = {
            busy = true
            scope.launch { refresh(clear) }
        }) { Text(stringResource(R.string.settings_clear)) }
    }
    actions(stored && !busy, changed)
}

package io.miro.shah.update

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.R
import io.miro.shah.core.designsystem.components.ShahModalBottomSheet
import io.miro.shah.core.update.UpdateController
import io.miro.shah.core.update.UpdateState
import io.miro.shah.core.update.UpdateFailure
import io.miro.shah.core.designsystem.components.ShahSwitchRow
import android.text.format.Formatter
import io.miro.shah.core.update.android.InstallPermission
import io.miro.shah.settings.AppLocale

@Composable
internal fun UpdateStatus(controller: UpdateController) {
    val state by controller.state.collectAsStateWithLifecycle()
    var automatic by remember { mutableStateOf(controller.autoCheckEnabled) }
    if (state != UpdateState.Disabled) {
        ShahSwitchRow(stringResource(R.string.update_automatic), automatic, { enabled ->
            controller.autoCheckEnabled = enabled
            automatic = enabled
        })
    }
    when (state) {
        UpdateState.Idle -> Text(stringResource(R.string.about_version, controller.installedVersionName))
        is UpdateState.UpToDate -> Text(stringResource(R.string.update_current))
        UpdateState.Disabled -> Text(stringResource(R.string.update_disabled))
        UpdateState.Checking -> Text(stringResource(R.string.update_checking))
        is UpdateState.Failed -> Text(stringResource(R.string.update_failed))
        else -> Unit
    }
    if (state is UpdateState.Idle || state is UpdateState.UpToDate || state is UpdateState.Failed) {
        Button(onClick = { controller.checkNow() }) { Text(stringResource(R.string.update_check)) }
    }
}

@Composable
internal fun UpdateSheet(controller: UpdateController, allowed: Boolean, manual: Boolean) {
    val state by controller.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val language = AppLocale.effectiveTag(context)
    var dismissedFailure by rememberSaveable { mutableStateOf(false) }
    val current = state
    LaunchedEffect(current) { if (current !is UpdateState.Failed) dismissedFailure = false }
    val show = when (current) {
        is UpdateState.Available -> current.shouldPrompt || manual
        is UpdateState.Failed -> !dismissedFailure && (current.userInitiated || current.update != null)
        is UpdateState.Downloading, is UpdateState.Verifying,
        is UpdateState.ReadyToInstall, is UpdateState.Installing -> true
        else -> false
    }
    if (!allowed || !show) return
    val dismissible = when (current) {
        is UpdateState.Available -> !current.update.required
        is UpdateState.Failed -> current.update?.required != true
        else -> false
    }
    val dismiss: () -> Unit = {
        when (current) {
            is UpdateState.Available -> controller.later()
            is UpdateState.Failed -> dismissedFailure = true
            else -> Unit
        }
    }
    var manualSnoozed by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(current) { if (current !is UpdateState.Available) manualSnoozed = false }
    if (manual && manualSnoozed && current is UpdateState.Available && !current.shouldPrompt) return
    ShahModalBottomSheet(onDismissRequest = {
        dismiss()
        if (manual && current is UpdateState.Available) manualSnoozed = true
    }, dismissible = dismissible) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (current) {
                is UpdateState.Available -> {
                    Text(stringResource(R.string.update_available, current.update.versionName),
                        style = MaterialTheme.typography.headlineSmall)
                    Text(stringResource(R.string.update_size, Formatter.formatFileSize(context, current.update.sizeBytes)))
                    if (current.update.required) Text(stringResource(R.string.update_required))
                    val notes = current.update.notesFor(language)
                    if (notes.isNotEmpty()) {
                        Text(stringResource(R.string.update_notes), style = MaterialTheme.typography.titleMedium)
                        notes.forEach { Text("• $it") }
                    }
                    Button(onClick = { controller.startDownload() }) { Text(stringResource(R.string.update_download)) }
                    if (dismissible) TextButton(onClick = {
                        dismiss()
                        if (manual) manualSnoozed = true
                    }) { Text(stringResource(R.string.update_later)) }
                }
                is UpdateState.Downloading -> {
                    LinearProgressIndicator(progress = { current.progress }, modifier = Modifier.fillMaxWidth())
                    Text(stringResource(R.string.update_downloading, (current.progress * 100).toInt()))
                    TextButton(onClick = controller::cancelDownload) { Text(stringResource(R.string.update_cancel)) }
                }
                is UpdateState.Verifying -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(R.string.update_verify))
                }
                is UpdateState.ReadyToInstall -> {
                    if (current.needsInstallPermission) {
                        Text(stringResource(R.string.update_permission))
                        Button(onClick = {
                            controller.install()
                            context.startActivity(InstallPermission.settingsIntent(context))
                        }) { Text(stringResource(R.string.update_open_settings)) }
                    } else {
                        Button(onClick = { controller.install() }) { Text(stringResource(R.string.update_install)) }
                    }
                }
                is UpdateState.Installing -> Text(stringResource(R.string.update_installing))
                is UpdateState.Failed -> {
                    val message = when (current.reason.kind) {
                        UpdateFailure.Kind.NETWORK -> R.string.update_error_network
                        UpdateFailure.Kind.SAFETY -> R.string.update_error_safety
                        UpdateFailure.Kind.STORAGE -> R.string.update_error_storage
                        UpdateFailure.Kind.OTHER -> R.string.update_failed
                    }
                    Text(stringResource(message))
                    Button(onClick = {
                        if (current.update == null) controller.checkNow() else controller.startDownload()
                    }) { Text(stringResource(R.string.update_retry)) }
                    if (dismissible) TextButton(onClick = dismiss) { Text(stringResource(R.string.update_later)) }
                }
                else -> Unit
            }
        }
    }
}

@Composable
internal fun InstalledUpdateNotes(controller: UpdateController) {
    val pending by controller.whatsNew.collectAsStateWithLifecycle()
    val update = pending ?: return
    val arabic = AppLocale.effectiveTag(LocalContext.current) == "ar"
    val notes = if (arabic) update.notesAr.ifEmpty { update.notesEn } else update.notesEn.ifEmpty { update.notesAr }
    Card {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.update_installed_notes, update.versionName), style = MaterialTheme.typography.titleMedium)
            notes.take(5).forEach { Text("• $it") }
            TextButton(onClick = controller::acknowledgeWhatsNew) { Text(stringResource(R.string.update_dismiss)) }
        }
    }
}

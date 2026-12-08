package io.miro.shah.settings

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.miro.shah.AppContainer
import io.miro.shah.R
import io.miro.shah.core.data.learning.BackupSummary
import io.miro.shah.core.data.learning.RestoreMode
import io.miro.shah.core.data.learning.RestorePreview
import io.miro.shah.core.designsystem.ShahShape
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.BannerKind
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.InlineBanner
import io.miro.shah.core.designsystem.components.SectionHeader
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahDialog
import io.miro.shah.core.designsystem.components.ShahListRow
import io.miro.shah.core.designsystem.components.ShahModalBottomSheet
import io.miro.shah.core.designsystem.components.ShahSheetContent
import io.miro.shah.core.designsystem.formatDayCount
import io.miro.shah.core.designsystem.formatPatternCount
import io.miro.shah.core.designsystem.formatPositionCount
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.ui.common.MemoryIcons
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MAX_BACKUP_BYTES = 32 * 1024 * 1024

/** Settings › Data › Learning backup (B1). Content of a [ShellPage]. */
@Composable
internal fun ColumnScope.LearningBackupPage(c: AppContainer, openUpdates: () -> Unit, openMemory: () -> Unit) {
    val context = LocalContext.current
    val vm: LearningBackupViewModel = viewModel(factory = LearningBackupViewModel.factory(c.data, context.filesDir, ReminderStore(context)))
    val ui by vm.state.collectAsStateWithLifecycle()
    var included by remember { mutableStateOf(false) }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) vm.export(fileNameOf(context, uri) ?: vm.defaultFileName()) { bytes ->
            withContext(Dispatchers.IO) {
                (context.contentResolver.openOutputStream(uri, "wt") ?: error("no stream")).use { it.write(bytes) }
            }
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) vm.onRestoreFilePicked {
            withContext(Dispatchers.IO) {
                val stream = context.contentResolver.openInputStream(uri) ?: error("no stream")
                stream.use { s ->
                    val bytes = s.readNBytes(MAX_BACKUP_BYTES + 1)
                    check(bytes.size <= MAX_BACKUP_BYTES) { "too large" }
                    bytes.toString(Charsets.UTF_8)
                }
            }
        }
    }
    LaunchedEffect(Unit) { vm.refresh() }

    Column(
        Modifier.fillMaxWidth().background(ShahTheme.colors.primaryContainer, ShahShape.card).padding(ShahSpace.lg),
        verticalArrangement = Arrangement.spacedBy(ShahSpace.sm),
    ) {
        Text(stringResource(R.string.mem_bk_info), style = ShahTheme.type.body, color = ShahTheme.colors.onPrimaryContainer)
        ShahButton(stringResource(R.string.mem_bk_included_link), { included = true }, variant = ButtonVariant.Ghost,
            contentColor = ShahTheme.colors.onPrimaryContainer)
    }
    Text(lastBackupText(ui.lastBackupMs), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)

    when (val e = ui.export) {
        is ExportState.Saved -> InlineBanner(
            stringResource(R.string.mem_bk_saved, ltrIsolate(e.fileName), ltrIsolate(sizeLabel(e.bytes))), kind = BannerKind.Success, onDismiss = vm::dismissExportMessage)
        ExportState.Failed -> InlineBanner(stringResource(R.string.mem_bk_save_failed), kind = BannerKind.Error,
            actionLabel = stringResource(R.string.mem_try_again), onAction = { save.launch(vm.defaultFileName()) })
        else -> Unit
    }
    ShahButton(
        stringResource(R.string.mem_bk_save), { save.launch(vm.defaultFileName()) }, fullWidth = true,
        enabled = ui.nothingToSave != true, loading = ui.export is ExportState.Saving,
    )
    if (ui.nothingToSave == true) {
        Text(stringResource(R.string.mem_bk_nothing), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
    }
    SectionHeader(stringResource(R.string.mem_bk_restore_group))
    ShahListRow(
        stringResource(R.string.mem_bk_restore_row), summary = stringResource(R.string.mem_bk_restore_sub),
        leadingIcon = MemoryIcons.Upload,
        onClick = { open.launch(arrayOf("application/json", "application/octet-stream", "text/plain", "text/*")) },
    )
    if (included) IncludedSheet { included = false }
    RestoreSheet(ui.restore, vm, onPickAgain = { open.launch(arrayOf("application/json", "application/octet-stream", "text/plain", "text/*")) }, openUpdates = openUpdates, openMemory = openMemory)
}

private fun fileNameOf(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
}.getOrNull()

@Composable
private fun sizeLabel(bytes: Int): String = if (bytes < 1024) "$bytes B" else "${(bytes + 512) / 1024} KB"

@Composable
private fun lastBackupText(ms: Long?): String {
    if (ms == null) return stringResource(R.string.mem_bk_never)
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val zone = ZoneId.systemDefault()
    val date = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    val days = ChronoUnit.DAYS.between(date, java.time.LocalDate.now(zone)).toInt().coerceAtLeast(0)
    val text = io.miro.shah.feature.memory.memoryDate(ms, "d MMMM yyyy")
    val ago = when (days) {
        0 -> stringResource(R.string.mem_bk_today)
        1 -> stringResource(R.string.mem_bk_yesterday)
        else -> pluralStringResource(R.plurals.mem_bk_days_ago, days, days.toString())
    }
    return stringResource(R.string.mem_bk_last, text, ago)
}

@Composable
private fun IncludedSheet(onDismiss: () -> Unit) {
    ShahModalBottomSheet(onDismiss) {
        ShahSheetContent(
            title = stringResource(R.string.mem_bk_included_title),
            actions = { ShahButton(stringResource(R.string.mem_close), onDismiss, variant = ButtonVariant.Ghost, fullWidth = true) },
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
                Text(stringResource(R.string.mem_bk_in_head), style = ShahTheme.type.titleSmall, color = ShahTheme.colors.textPrimary, modifier = Modifier.semantics { heading() })
                listOf(R.string.mem_bk_in_1, R.string.mem_bk_in_2, R.string.mem_bk_in_3, R.string.mem_bk_in_4).forEach { Bullet(stringResource(it)) }
                Spacer(Modifier.height(ShahSpace.sm))
                Text(stringResource(R.string.mem_bk_out_head), style = ShahTheme.type.titleSmall, color = ShahTheme.colors.textPrimary, modifier = Modifier.semantics { heading() })
                listOf(R.string.mem_bk_out_1, R.string.mem_bk_out_2, R.string.mem_bk_out_3, R.string.mem_bk_out_4).forEach { Bullet(stringResource(it)) }
                Text(stringResource(R.string.mem_bk_file_caption, ltrIsolate("shah-learning-2026-12-06.json")), style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
            }
        }
    }
}

@Composable
private fun Bullet(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
        Text("•", color = ShahTheme.colors.textSecondary)
        Text(text, style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textPrimary)
    }
}

// ============================================================================================ restore sheet (B3)

@Composable
internal fun RestoreSheet(flow: RestoreFlow, vm: LearningBackupViewModel, onPickAgain: () -> Unit, openUpdates: () -> Unit, openMemory: () -> Unit) {
    if (flow == RestoreFlow.Idle) return
    val dismissible = flow != RestoreFlow.Reading && !(flow is RestoreFlow.Preview && flow.working)
    ShahModalBottomSheet(onDismissRequest = vm::closeRestore, dismissible = dismissible) {
        when (flow) {
            RestoreFlow.Idle -> Unit
            RestoreFlow.Reading -> ShahSheetContent(stringResource(R.string.mem_bk_reading)) {
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = ShahTheme.colors.primary, trackColor = ShahTheme.colors.progressTrack)
                Spacer(Modifier.height(ShahSpace.xl))
            }
            is RestoreFlow.Preview -> PreviewContent(flow, vm)
            is RestoreFlow.Failed -> FailedContent(flow, vm, onPickAgain, openUpdates)
            is RestoreFlow.Done -> DoneContent(flow, vm, openMemory)
            RestoreFlow.Undone -> ShahSheetContent(
                stringResource(R.string.mem_bk_undone),
                actions = { ShahButton(stringResource(R.string.mem_close), vm::closeRestore, fullWidth = true) },
            ) { Text(stringResource(R.string.mem_bk_undone_body), style = ShahTheme.type.body, color = ShahTheme.colors.textSecondary) }
        }
    }
}

@Composable
private fun PreviewContent(flow: RestoreFlow.Preview, vm: LearningBackupViewModel) {
    val p = flow.preview
    val file = p.file ?: return
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val saved = file.exportedAt?.let { io.miro.shah.feature.memory.memoryDate(it, "d MMMM yyyy") }
    ShahSheetContent(
        title = stringResource(R.string.mem_bk_preview_title),
        supporting = listOfNotNull(saved?.let { stringResource(R.string.mem_bk_saved_on, it) }, file.app?.let { stringResource(R.string.mem_bk_by_version, ltrIsolate(it)) })
            .joinToString(" · ").ifEmpty { null },
        actions = {
            ShahButton(stringResource(R.string.mem_bk_restore_btn), vm::confirm, fullWidth = true, loading = flow.working,
                variant = ButtonVariant.Primary)
            ShahButton(stringResource(R.string.mem_cancel), vm::closeRestore, variant = ButtonVariant.Ghost, fullWidth = true, enabled = !flow.working)
        },
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
            SummaryBox(file)
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
                ModeCard(RestoreMode.MERGE, flow.mode, stringResource(R.string.mem_bk_merge), stringResource(R.string.mem_bk_merge_body)) { vm.chooseMode(RestoreMode.MERGE) }
                ModeCard(RestoreMode.REPLACE, flow.mode, stringResource(R.string.mem_bk_replace), stringResource(R.string.mem_bk_replace_body)) { vm.chooseMode(RestoreMode.REPLACE) }
            }
            Text(stringResource(R.string.mem_bk_changes), style = ShahTheme.type.titleSmall, color = ShahTheme.colors.textPrimary, modifier = Modifier.semantics { heading() })
            ChangeLines(p, flow.mode)
        }
    }
    if (flow.confirmingReplace) {
        val phone = p.phone
        ShahDialog(
            title = stringResource(R.string.mem_bk_replace_dialog_title),
            body = stringResource(R.string.mem_bk_replace_dialog_body, formatPositionCount(phone?.positions ?: 0)),
            confirmLabel = stringResource(R.string.mem_bk_replace_confirm), onConfirm = vm::confirmReplace, onDismiss = vm::cancelReplaceDialog, destructive = true,
        )
    }
}

@Composable
private fun SummaryBox(s: BackupSummary) {
    Column(Modifier.fillMaxWidth().background(ShahTheme.colors.surfaceSunken, ShahShape.card).padding(ShahSpace.lg), verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
        Text(stringResource(R.string.mem_bk_course_counts, s.repertoire, s.lessons),
            style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textPrimary)
        Text(stringResource(R.string.mem_bk_sum_positions, formatPositionCount(s.positions)), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textPrimary)
        Text(
            if (s.hiddenPatterns > 0) stringResource(R.string.mem_bk_sum_patterns_hidden, formatPatternCount(s.patterns), s.hiddenPatterns.toString())
            else formatPatternCount(s.patterns),
            style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textPrimary,
        )
    }
}

@Composable
private fun ModeCard(mode: RestoreMode, selected: RestoreMode, title: String, body: String, onClick: () -> Unit) {
    val isOn = mode == selected
    val c = ShahTheme.colors
    val desc = stringResource(if (isOn) R.string.mem_bk_mode_selected else R.string.mem_bk_mode_not_selected, title, body)
    Row(
        Modifier.fillMaxWidth()
            .background(if (isOn) c.primaryContainer else c.surface, ShahShape.card)
            .then(if (isOn) Modifier.border2(c.primary) else Modifier.border2(c.outline))
            .selectable(isOn, role = Role.RadioButton, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = desc }
            .padding(ShahSpace.lg),
        horizontalArrangement = Arrangement.spacedBy(ShahSpace.md),
    ) {
        Box(Modifier.padding(top = 2.dp).size(20.dp).border2(if (isOn) c.primary else c.outlineStrong, circle = true), contentAlignment = Alignment.Center) {
            if (isOn) Box(Modifier.size(10.dp).background(c.primary, androidx.compose.foundation.shape.CircleShape))
        }
        Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
            Text(title, style = ShahTheme.type.titleSmall, color = if (isOn) c.onPrimaryContainer else c.textPrimary)
            Text(body, style = ShahTheme.type.bodySmall, color = if (isOn) c.onPrimaryContainer else c.textSecondary)
        }
    }
}

private fun Modifier.border2(color: androidx.compose.ui.graphics.Color, circle: Boolean = false): Modifier =
    this.then(Modifier.border(1.5.dp, color, if (circle) androidx.compose.foundation.shape.CircleShape else ShahShape.card))

@Composable
private fun ChangeLines(p: RestorePreview, mode: RestoreMode) {
    val c = ShahTheme.colors
    if (mode == RestoreMode.MERGE) {
        Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
            ChangeLine("+", pluralStringResource(R.plurals.mem_bk_new, p.newPositions, p.newPositions.toString()))
            ChangeLine("↻", pluralStringResource(R.plurals.mem_bk_updated, p.updatedPositions, p.updatedPositions.toString()))
            ChangeLine("=", pluralStringResource(R.plurals.mem_bk_same, p.upToDatePositions, p.upToDatePositions.toString()))
            ChangeLine("↻", stringResource(R.string.mem_bk_course_changes,
                p.repertoire.added + p.repertoire.replaced, p.lessons.added + p.lessons.replaced))
            if (p.pendingLinks > 0) ChangeLine("⧗", pluralStringResource(R.plurals.mem_bk_pending, p.pendingLinks, p.pendingLinks.toString()))
        }
    } else {
        val phone = p.phone
        val file = p.file
        Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
            Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                Icon(ShahIcons.Warning, null, tint = c.danger, modifier = Modifier.size(18.dp))
                Text(
                    stringResource(R.string.mem_bk_replace_removes, formatPositionCount(phone?.positions ?: 0), formatPatternCount(phone?.patterns ?: 0)),
                    style = ShahTheme.type.bodySmall, color = c.danger,
                )
            }
            ChangeLine("−", stringResource(R.string.mem_bk_course_counts, phone?.repertoire ?: 0, phone?.lessons ?: 0))
            ChangeLine("+", stringResource(R.string.mem_bk_course_counts, file?.repertoire ?: 0, file?.lessons ?: 0))
            ChangeLine("+", stringResource(R.string.mem_bk_replace_adds, formatPositionCount(file?.positions ?: 0), formatPatternCount(file?.patterns ?: 0)))
        }
    }
}

@Composable
private fun ChangeLine(mark: String, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
        Text(mark, style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary, modifier = Modifier.width(18.dp))
        Text(text, style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textPrimary)
    }
}

@Composable
private fun DoneContent(done: RestoreFlow.Done, vm: LearningBackupViewModel, openMemory: () -> Unit) {
    val r = done.result
    ShahSheetContent(
        title = stringResource(R.string.mem_bk_done_title),
        actions = {
            ShahButton(stringResource(R.string.mem_bk_done_open), { vm.closeRestore(); openMemory() }, fullWidth = true)
            if (r.canUndo) ShahButton(stringResource(R.string.mem_bk_undo), vm::undo, variant = ButtonVariant.Ghost, fullWidth = true)
        },
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
            Icon(ShahIcons.CheckCircle, null, tint = ShahTheme.colors.success, modifier = Modifier.size(48.dp))
            Text(
                if (r.mode == RestoreMode.MERGE) stringResource(R.string.mem_bk_done_merge, pluralStringResource(R.plurals.mem_bk_new, r.newPositions, r.newPositions.toString()),
                    pluralStringResource(R.plurals.mem_bk_updated_short, r.updatedPositions, r.updatedPositions.toString()))
                else stringResource(R.string.mem_bk_done_replace, formatPositionCount(r.newPositions)),
                style = ShahTheme.type.body, color = ShahTheme.colors.textPrimary,
            )
            Text(stringResource(R.string.mem_bk_course_changes, r.repertoireChanges, r.lessonChanges),
                style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textPrimary)
            if (r.pendingLinks > 0) Text(pluralStringResource(R.plurals.mem_bk_pending_after, r.pendingLinks, r.pendingLinks.toString()),
                style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
        }
    }
}

@Composable
private fun FailedContent(f: RestoreFlow.Failed, vm: LearningBackupViewModel, onPickAgain: () -> Unit, openUpdates: () -> Unit) {
    val (message, actionLabel, action) = when (f.error) {
        RestoreError.NOT_A_BACKUP -> Triple(R.string.mem_bk_err_not, R.string.mem_bk_err_other, { vm.closeRestore(); onPickAgain() })
        RestoreError.NEWER -> Triple(R.string.mem_bk_err_newer, R.string.mem_bk_err_update, { vm.closeRestore(); openUpdates() })
        RestoreError.DAMAGED -> Triple(R.string.mem_bk_err_damaged, R.string.mem_bk_err_other, { vm.closeRestore(); onPickAgain() })
        RestoreError.EMPTY -> Triple(R.string.mem_bk_err_empty, R.string.mem_close, vm::closeRestore)
        RestoreError.SAME -> Triple(R.string.mem_bk_err_same, R.string.mem_close, vm::closeRestore)
        RestoreError.WRITE_FAILED -> Triple(R.string.mem_bk_err_write, R.string.mem_try_again, vm::closeRestore)
    }
    ShahSheetContent(
        title = stringResource(R.string.mem_bk_err_title),
        actions = {
            ShahButton(stringResource(actionLabel), action, fullWidth = true)
            if (actionLabel != R.string.mem_close) ShahButton(stringResource(R.string.mem_close), vm::closeRestore, variant = ButtonVariant.Ghost, fullWidth = true)
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
            Text(stringResource(message), style = ShahTheme.type.body, color = ShahTheme.colors.textPrimary)
            if (f.error == RestoreError.DAMAGED && !f.detail.isNullOrBlank()) {
                val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
                var shown by remember { mutableStateOf(false) }
                ShahButton(stringResource(R.string.mem_bk_err_details), { shown = !shown }, variant = ButtonVariant.Ghost)
                if (shown) {
                    LtrBlock(f.detail)
                    ShahButton(stringResource(R.string.mem_bk_err_copy), { clipboard.setText(androidx.compose.ui.text.AnnotatedString(f.detail)) }, variant = ButtonVariant.Ghost)
                }
            }
        }
    }
}

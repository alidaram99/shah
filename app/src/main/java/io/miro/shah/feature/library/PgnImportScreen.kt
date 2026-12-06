package io.miro.shah.feature.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.R
import io.miro.shah.core.data.library.DeclaredSource
import io.miro.shah.core.data.library.PgnEncoding
import io.miro.shah.core.data.library.PgnImportReport
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.BannerKind
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.InlineBanner
import io.miro.shah.core.designsystem.components.LoadingState
import io.miro.shah.core.designsystem.components.SectionHeader
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.core.designsystem.components.ShahTextField
import io.miro.shah.core.designsystem.components.ShahTopBar
import io.miro.shah.core.designsystem.ltrIsolate
import kotlinx.coroutines.launch

/** Import screen: paste box, file preview with encoding chooser, "where are these games from?", report. */
@Composable
fun PgnImportScreen(
    viewModel: PgnImportViewModel,
    onBack: () -> Unit,
    onOpenGame: (String) -> Unit,
    onOpenGames: () -> Unit,
    openFilePickerFirst: Boolean = false,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pending by IncomingImports.pending.collectAsStateWithLifecycle()
    LaunchedEffect(pending) { if (pending != null) IncomingImports.take()?.let(viewModel::accept) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { viewModel.accept(PgnIntents.readUri(context, uri)) }
    }
    var pickerShown by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(openFilePickerFirst) {
        if (openFilePickerFirst && !pickerShown) { pickerShown = true; runCatching { picker.launch(PICKER_TYPES) } }
    }
    Column(Modifier.fillMaxSize().background(ShahTheme.colors.bg)) {
        ShahTopBar(stringResource(R.string.lib_import_title), onBack = onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = ShahLayout.screenPadding, vertical = ShahSpace.md),
            verticalArrangement = Arrangement.spacedBy(ShahSpace.md),
        ) {
            when (val stage = state.stage) {
                PgnImportStage.Input -> InputStage(state, viewModel) { runCatching { picker.launch(PICKER_TYPES) } }
                PgnImportStage.Reading -> LoadingState(Modifier.fillMaxWidth().heightIn(min = 160.dp), stringResource(R.string.lib_import_reading))
                is PgnImportStage.Preview -> PreviewStage(state, stage, viewModel)
                PgnImportStage.Importing -> LoadingState(Modifier.fillMaxWidth().heightIn(min = 160.dp), stringResource(R.string.lib_import_importing))
                is PgnImportStage.Done -> DoneStage(stage.report, onOpenGame, onOpenGames, viewModel::restart)
                is PgnImportStage.Failed -> {
                    InlineBanner(failedText(stage.reason), kind = BannerKind.Error)
                    ShahButton(stringResource(R.string.lib_import_again), onClick = viewModel::restart, variant = ButtonVariant.Secondary)
                }
            }
            Text(stringResource(R.string.lib_fair_play_note), style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
        }
    }
}

/** Many systems label .pgn files as plain text or binary: the picker offers everything and Shah reads the text. */
private val PICKER_TYPES = arrayOf("application/x-chess-pgn", "application/vnd.chess-pgn", "text/*", "application/octet-stream", "*/*")

@Composable
private fun ColumnScope.InputStage(state: PgnImportState, vm: PgnImportViewModel, pickFile: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    ShahButton(stringResource(R.string.lib_import_choose_file), onClick = pickFile, fullWidth = true)
    SectionHeader(stringResource(R.string.lib_import_paste_title))
    ShahTextField(
        value = state.pasteText, onValueChange = vm::setPasteText, label = stringResource(R.string.lib_import_paste_label),
        placeholder = stringResource(R.string.lib_import_paste_hint), singleLine = false, ltr = true,
        modifier = Modifier.fillMaxWidth(),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
        ShahButton(stringResource(R.string.lib_import_paste_clipboard), onClick = {
            clipboard.getText()?.text?.let(vm::setPasteText)
        }, variant = ButtonVariant.Secondary)
        ShahButton(stringResource(R.string.lib_import_read), onClick = vm::readPaste, enabled = state.pasteText.isNotBlank())
    }
}

@Composable
private fun PreviewStage(state: PgnImportState, p: PgnImportStage.Preview, vm: PgnImportViewModel) {
    val preview = p.preview
    ShahCard(Modifier.fillMaxWidth()) {
        Text(
            state.fileName?.let { stringResource(R.string.lib_import_file, ltrIsolate(it)) } ?: stringResource(R.string.lib_import_pasted),
            style = ShahTheme.type.titleSmall, color = ShahTheme.colors.textPrimary,
        )
        Text(pluralCount(R.plurals.lib_import_found, preview.games), style = ShahTheme.type.body, color = ShahTheme.colors.textPrimary)
        if (preview.unfinished > 0) Text(pluralCount(R.plurals.lib_import_will_refuse_unfinished, preview.unfinished), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
        if (preview.variants > 0) Text(pluralCount(R.plurals.lib_import_will_keep_variants, preview.variants), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
        if (preview.unreadable > 0) Text(pluralCount(R.plurals.lib_import_will_skip_unreadable, preview.unreadable), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
        if (p.sampleNames.isNotEmpty()) {
            Text(
                stringResource(R.string.lib_import_players, p.sampleNames.joinToString("، ".takeIf { isArabic() } ?: ", ") { ltrIsolate(it) }),
                style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary,
            )
        }
    }
    if (p.encoding != null) EncodingRow(p, vm)
    if (preview.games == 0) {
        InlineBanner(stringResource(R.string.lib_import_nothing_to_add), kind = BannerKind.Warning)
        ShahButton(stringResource(R.string.lib_import_again), onClick = vm::restart, variant = ButtonVariant.Secondary)
        return
    }
    SectionHeader(stringResource(R.string.lib_declare_title))
    Text(stringResource(R.string.lib_declare_body), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
    DeclaredSource.all.forEach { source ->
        val (title, body) = when (source) {
            DeclaredSource.OWN -> R.string.lib_declare_own to R.string.lib_declare_own_body
            DeclaredSource.PUBLISHED -> R.string.lib_declare_published to R.string.lib_declare_published_body
            else -> R.string.lib_declare_permitted to R.string.lib_declare_permitted_body
        }
        Row(
            Modifier.fillMaxWidth().selectable(selected = state.declared == source, role = Role.RadioButton, onClick = { vm.declare(source) })
                .padding(vertical = ShahSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = state.declared == source, onClick = null)
            Column(Modifier.padding(start = ShahSpace.sm)) {
                Text(stringResource(title), style = ShahTheme.type.body, color = ShahTheme.colors.textPrimary)
                Text(stringResource(body), style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
            }
        }
    }
    ShahButton(
        pluralCount(R.plurals.lib_import_action, preview.games), onClick = vm::import, enabled = state.canImport, fullWidth = true,
    )
    ShahButton(stringResource(R.string.lib_cancel), onClick = vm::restart, variant = ButtonVariant.Ghost)
}

@Composable
private fun EncodingRow(p: PgnImportStage.Preview, vm: PgnImportViewModel) {
    var open by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
        if (!p.encodingConfident) InlineBanner(stringResource(R.string.lib_encoding_guess), kind = BannerKind.Info)
        Box {
            ShahButton(
                stringResource(R.string.lib_encoding_current, encodingName(p.encoding!!)), onClick = { open = true },
                variant = ButtonVariant.Secondary,
            )
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                PgnEncoding.entries.forEach { e ->
                    DropdownMenuItem(text = { Text(encodingName(e)) }, onClick = { open = false; vm.chooseEncoding(e) })
                }
            }
        }
    }
}

@Composable
internal fun encodingName(e: PgnEncoding): String = stringResource(
    when (e) {
        PgnEncoding.UTF_8 -> R.string.lib_encoding_utf8
        PgnEncoding.UTF_16LE, PgnEncoding.UTF_16BE -> R.string.lib_encoding_utf16
        PgnEncoding.LATIN_1 -> R.string.lib_encoding_latin1
        PgnEncoding.WINDOWS_1252 -> R.string.lib_encoding_western
        PgnEncoding.WINDOWS_1256 -> R.string.lib_encoding_arabic
    },
) + if (e == PgnEncoding.UTF_16BE) " (BE)" else ""

@Composable
private fun DoneStage(r: PgnImportReport, onOpenGame: (String) -> Unit, onOpenGames: () -> Unit, again: () -> Unit) {
    ShahCard(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.lib_import_done_title), style = ShahTheme.type.titleSmall, color = ShahTheme.colors.textPrimary)
        Text(pluralCount(R.plurals.lib_report_added, r.added), style = ShahTheme.type.body, color = ShahTheme.colors.textPrimary)
        if (r.duplicates > 0) Text(pluralCount(R.plurals.lib_report_duplicates, r.duplicates), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
        if (r.refusedUnfinished > 0) Text(pluralCount(R.plurals.lib_report_unfinished, r.refusedUnfinished), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
        if (r.variants > 0) Text(pluralCount(R.plurals.lib_report_variants, r.variants), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
        if (r.unreadable > 0) Text(pluralCount(R.plurals.lib_report_unreadable, r.unreadable), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
        Text(stringResource(R.string.lib_report_original_kept), style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
    }
    val first = r.firstKey
    if (r.added == 1 && first != null) ShahButton(stringResource(R.string.lib_report_open_game), onClick = { onOpenGame(first) }, fullWidth = true)
    else if (r.added > 0) ShahButton(stringResource(R.string.lib_report_open_games), onClick = onOpenGames, fullWidth = true)
    ShahButton(stringResource(R.string.lib_import_more), onClick = again, variant = ButtonVariant.Secondary)
}

@Composable
private fun failedText(reason: PgnImportStage.Failed.Reason): String = stringResource(
    when (reason) {
        PgnImportStage.Failed.Reason.EMPTY -> R.string.lib_import_empty
        PgnImportStage.Failed.Reason.TOO_LARGE -> R.string.lib_import_too_large
        PgnImportStage.Failed.Reason.UNREADABLE_FILE -> R.string.lib_import_unreadable_file
        PgnImportStage.Failed.Reason.NO_GAMES -> R.string.lib_import_no_games
        PgnImportStage.Failed.Reason.ERROR -> R.string.lib_import_error
    },
)

@Composable
internal fun pluralCount(id: Int, n: Int): String = androidx.compose.ui.res.pluralStringResource(id, n, n)

@Composable
internal fun isArabic(): Boolean = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]?.language == "ar"

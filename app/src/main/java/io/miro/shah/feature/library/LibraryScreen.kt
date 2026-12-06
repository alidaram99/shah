package io.miro.shah.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.R
import io.miro.shah.core.data.library.TimeClasses
import io.miro.shah.core.data.sync.SyncReport
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.BannerKind
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.ChipRow
import io.miro.shah.core.designsystem.components.InlineBanner
import io.miro.shah.core.designsystem.components.SectionHeader
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.core.designsystem.components.ShahFilterChip
import io.miro.shah.core.designsystem.components.ShahListRow
import io.miro.shah.core.designsystem.components.ShahSheetSurface
import io.miro.shah.core.designsystem.components.ShahSwitchRow
import io.miro.shah.core.designsystem.components.ShahTextField
import io.miro.shah.core.designsystem.components.ShahTopBar
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.feature.games.timeClassLabel
import java.text.DateFormat
import java.util.Date

/**
 * "Add games" hub (reached from My games): Chess.com account (link, sync now, hourly sync, time classes,
 * disconnect), PGN file and paste import, chesskey history, a board from a FEN, and the example review.
 */
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    onBack: () -> Unit,
    onLinkAccount: () -> Unit,
    onImportFile: () -> Unit,
    onPaste: () -> Unit,
    onImportHistory: () -> Unit,
    onOpenBoard: (String) -> Unit,
    onOpenGame: (String) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var disconnectAsk by remember { mutableStateOf(false) }
    var fenOpen by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(ShahTheme.colors.bg)) {
        ShahTopBar(stringResource(R.string.lib_title), onBack = onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = ShahLayout.screenPadding, vertical = ShahSpace.md),
            verticalArrangement = Arrangement.spacedBy(ShahSpace.md),
        ) {
            SectionHeader(stringResource(R.string.lib_section_chesscom))
            ChessComCard(state, viewModel, onLinkAccount) { disconnectAsk = true }
            state.disconnected?.let { removed ->
                InlineBanner(
                    if (removed == 0) stringResource(R.string.lib_disconnected_kept) else pluralCount(R.plurals.lib_disconnected_removed, removed),
                    kind = BannerKind.Success, onDismiss = viewModel::dismissDisconnected,
                )
            }

            SectionHeader(stringResource(R.string.lib_section_import))
            ShahListRow(stringResource(R.string.lib_import_file_row), summary = stringResource(R.string.lib_import_file_summary), leadingIcon = ShahIcons.BookOpen, onClick = onImportFile)
            ShahListRow(stringResource(R.string.lib_import_paste_row), summary = stringResource(R.string.lib_import_paste_summary), leadingIcon = ShahIcons.Paste, onClick = onPaste)
            ShahListRow(stringResource(R.string.lib_import_history_row), summary = stringResource(R.string.lib_import_history_summary), leadingIcon = ShahIcons.Refresh, onClick = onImportHistory)

            SectionHeader(stringResource(R.string.lib_section_study))
            ShahListRow(stringResource(R.string.lib_board_row), summary = stringResource(R.string.lib_board_summary), leadingIcon = ShahIcons.BoardFlip, onClick = { fenOpen = true })
            ShahListRow(stringResource(R.string.lib_example_row), summary = stringResource(R.string.lib_example_summary), leadingIcon = ShahIcons.KeyMoment, onClick = { viewModel.openExample(onOpenGame) })

            Text(stringResource(R.string.lib_fair_play_note), style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
        }
    }
    if (disconnectAsk) DisconnectDialog(state.username, onDismiss = { disconnectAsk = false }) { keep ->
        disconnectAsk = false
        viewModel.disconnect(keep)
    }
    if (fenOpen) FenDialog(state, viewModel, onDismiss = { fenOpen = false; viewModel.setFen("") }) { fen ->
        fenOpen = false
        viewModel.setFen("")
        onOpenBoard(fen)
    }
}

@Composable
private fun ChessComCard(state: LibraryState, vm: LibraryViewModel, onLink: () -> Unit, onDisconnect: () -> Unit) {
    val user = state.username
    if (user == null) {
        ShahListRow(stringResource(R.string.lib_link_row), summary = stringResource(R.string.lib_link_summary), leadingIcon = ShahIcons.Games, onClick = onLink)
        return
    }
    ShahCard {
        Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
            Text(stringResource(R.string.lib_linked_as, ltrIsolate(user)), style = ShahTheme.type.titleSmall, color = ShahTheme.colors.textPrimary)
            Text(
                state.lastSyncMs?.let { stringResource(R.string.lib_last_sync, DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it))) }
                    ?: stringResource(R.string.lib_never_synced),
                style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary,
            )
            ShahButton(
                if (state.syncing && state.syncTotal > 0) stringResource(R.string.lib_syncing_progress, state.syncDone, state.syncTotal)
                else stringResource(R.string.lib_sync_now),
                onClick = vm::syncNow, loading = state.syncing, enabled = !state.syncing, fullWidth = true,
            )
            state.lastReport?.let { SyncResult(it) }
            ShahSwitchRow(
                stringResource(R.string.lib_auto_sync), state.autoSync, vm::setAutoSync,
                summary = stringResource(R.string.lib_auto_sync_summary),
            )
            Text(stringResource(R.string.lib_time_classes), style = ShahTheme.type.label, color = ShahTheme.colors.textPrimary)
            ChipRow {
                TimeClasses.all.forEach { tc ->
                    ShahFilterChip(timeClassLabel(tc), selected = tc in state.timeClasses, onClick = { vm.toggleTimeClass(tc) })
                }
            }
            Text(stringResource(R.string.lib_time_classes_summary), style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
            Text(stringResource(R.string.lib_bots_note), style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
            ShahButton(stringResource(R.string.lib_disconnect), onClick = onDisconnect, variant = ButtonVariant.Ghost)
        }
    }
}

@Composable
private fun SyncResult(r: SyncReport) {
    val text = when (r.status) {
        SyncReport.Status.OK -> if (r.newGames == 0) stringResource(R.string.lib_sync_none) else pluralCount(R.plurals.lib_sync_new, r.newGames)
        SyncReport.Status.RATE_LIMITED -> stringResource(R.string.lib_sync_wait)
        SyncReport.Status.NOT_FOUND -> stringResource(R.string.lib_sync_not_found)
        SyncReport.Status.NO_USERNAME -> stringResource(R.string.lib_sync_no_user)
        SyncReport.Status.FAILED -> stringResource(R.string.lib_sync_failed)
        SyncReport.Status.PAUSED -> stringResource(R.string.hold_chesscom_paused)
    }
    InlineBanner(text, kind = if (r.status == SyncReport.Status.OK) BannerKind.Success else BannerKind.Warning)
}

@Composable
private fun DisconnectDialog(user: String?, onDismiss: () -> Unit, onConfirm: (keepGames: Boolean) -> Unit) {
    var keep by remember { mutableStateOf(true) }
    Dialog(onDismissRequest = onDismiss) {
        ShahSheetSurface {
            Column(Modifier.padding(ShahSpace.xl), verticalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
                Text(stringResource(R.string.lib_disconnect_title, ltrIsolate(user.orEmpty())), style = ShahTheme.type.title, color = ShahTheme.colors.textPrimary)
                Text(stringResource(R.string.lib_disconnect_body), style = ShahTheme.type.body, color = ShahTheme.colors.textPrimary)
                ShahSwitchRow(stringResource(R.string.lib_disconnect_keep), keep, { keep = it },
                    summary = stringResource(if (keep) R.string.lib_disconnect_keep_on else R.string.lib_disconnect_keep_off))
                ShahButton(stringResource(R.string.lib_disconnect_confirm), onClick = { onConfirm(keep) },
                    variant = if (keep) ButtonVariant.Primary else ButtonVariant.Destructive, fullWidth = true)
                ShahButton(stringResource(R.string.lib_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost, fullWidth = true)
            }
        }
    }
}

@Composable
private fun FenDialog(state: LibraryState, vm: LibraryViewModel, onDismiss: () -> Unit, onOpen: (String) -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        ShahSheetSurface {
            Column(Modifier.padding(ShahSpace.xl), verticalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
                Text(stringResource(R.string.lib_board_title), style = ShahTheme.type.title, color = ShahTheme.colors.textPrimary)
                Text(stringResource(R.string.lib_board_body), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
                ShahTextField(
                    value = state.fenText, onValueChange = vm::setFen, label = stringResource(R.string.lib_board_fen_label),
                    placeholder = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
                    error = state.fenProblem?.let { fenProblemText(it) }, ltr = true, singleLine = false,
                    onImeAction = { vm.openFen(onOpen) }, modifier = Modifier.fillMaxWidth(),
                )
                ShahButton(stringResource(R.string.lib_board_open), onClick = { vm.openFen(onOpen) }, loading = state.checkingFen,
                    enabled = state.fenText.isNotBlank(), fullWidth = true)
                ShahButton(stringResource(R.string.lib_board_start_position), onClick = { onOpen(START_FEN) }, variant = ButtonVariant.Secondary, fullWidth = true)
                ShahButton(stringResource(R.string.lib_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost, fullWidth = true)
            }
        }
    }
}

private const val START_FEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"

@Composable
internal fun fenProblemText(p: FenProblem): String = stringResource(
    when (p) {
        FenProblem.EMPTY -> R.string.lib_fen_empty
        FenProblem.FIELDS -> R.string.lib_fen_fields
        FenProblem.BOARD -> R.string.lib_fen_board
        FenProblem.SIDE -> R.string.lib_fen_side
        FenProblem.KINGS -> R.string.lib_fen_kings
        FenProblem.PAWNS -> R.string.lib_fen_pawns
        FenProblem.MATERIAL -> R.string.lib_fen_material
        FenProblem.CASTLING -> R.string.lib_fen_castling
        FenProblem.EN_PASSANT -> R.string.lib_fen_en_passant
        FenProblem.COUNTERS -> R.string.lib_fen_counters
        FenProblem.CHECK -> R.string.lib_fen_check
        FenProblem.IN_PROGRESS -> R.string.lib_fen_in_progress
    },
)

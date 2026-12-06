package io.miro.shah.feature.games

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.R
import io.miro.shah.core.chess.Side
import io.miro.shah.core.data.db.AnalysisSource
import io.miro.shah.core.data.db.JobStatus
import io.miro.shah.core.data.sync.SyncReport
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.core.designsystem.components.ShahTextField
import io.miro.shah.core.designsystem.components.SkeletonBlock
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.feature.review.GameOutcome
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun GamesScreen(
    viewModel: GamesViewModel,
    onOpenGame: (String) -> Unit,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
    onAddGames: (() -> Unit)? = null,
    /** C16: open the example review (empty library). */
    onExample: (() -> Unit)? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val locale = LocalConfiguration.current.locales[0]
    val filters = state.filters
    val months = remember(state) { state.months() }
    var search by remember { mutableStateOf(false) }
    var timeMenu by remember { mutableStateOf(false) }
    var colorMenu by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier,
        containerColor = ShahTheme.colors.bg,
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = onPlay) { Text(stringResource(R.string.games_new)) }
        },
    ) { inset ->
        Column(Modifier.fillMaxSize().padding(inset)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(stringResource(R.string.games_title), style = ShahTheme.type.title, color = ShahTheme.colors.textPrimary)
                TextButton(onClick = {
                    search = !search
                    if (!search) viewModel.filter(filters.copy(query = ""))
                }) { Text(stringResource(R.string.games_search)) }
                TextButton(onClick = viewModel::refresh, enabled = !state.refreshing) { Text(stringResource(R.string.games_sync)) }
            }
            if (search) {
                ShahTextField(
                    value = filters.query,
                    onValueChange = { viewModel.filter(filters.copy(query = it)) },
                    label = stringResource(R.string.games_search_hint),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                )
            }
            FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(filters.results.isEmpty(), { viewModel.filter(filters.copy(results = emptySet())) }, {
                    Text(stringResource(R.string.games_all))
                })
                GameOutcome.entries.forEach { result ->
                    FilterChip(result in filters.results, {
                        viewModel.filter(filters.copy(results = filters.results.toggle(result)))
                    }, { Text(outcomeWord(result).orEmpty()) })
                }
                Box {
                    FilterChip(filters.times.isNotEmpty(), { timeMenu = true }, { Text(stringResource(R.string.games_time_filter)) })
                    DropdownMenu(timeMenu, { timeMenu = false }) {
                        DropdownMenuItem({ Text(stringResource(R.string.games_all)) }, {
                            viewModel.filter(filters.copy(times = emptySet()))
                        })
                        GamesTime.entries.forEach { time ->
                            DropdownMenuItem(
                                text = { Text(timeClassLabel(time.name)) },
                                onClick = { viewModel.filter(filters.copy(times = filters.times.toggle(time))) },
                                leadingIcon = { Checkbox(time in filters.times, onCheckedChange = null) },
                            )
                        }
                    }
                }
                Box {
                    FilterChip(filters.colors.isNotEmpty(), { colorMenu = true }, { Text(stringResource(R.string.games_color_filter)) })
                    DropdownMenu(colorMenu, { colorMenu = false }) {
                        DropdownMenuItem({ Text(stringResource(R.string.games_all)) }, {
                            viewModel.filter(filters.copy(colors = emptySet()))
                        })
                        Side.entries.forEach { side ->
                            DropdownMenuItem(
                                text = { Text(stringResource(if (side == Side.WHITE) R.string.games_white else R.string.games_black)) },
                                onClick = { viewModel.filter(filters.copy(colors = filters.colors.toggle(side))) },
                                leadingIcon = { Checkbox(side in filters.colors, onCheckedChange = null) },
                            )
                        }
                    }
                }
            }
            state.sync?.let { report ->
                val message = when (report.status) {
                    SyncReport.Status.OK -> when {
                        report.failedMonths.isNotEmpty() -> stringResource(R.string.games_sync_error)
                        report.newGames == 0 -> stringResource(R.string.games_sync_none)
                        else -> pluralStringResource(R.plurals.games_sync_count, report.newGames, report.newGames)
                    }
                    SyncReport.Status.NO_USERNAME -> stringResource(R.string.games_link_first)
                    SyncReport.Status.PAUSED -> stringResource(R.string.hold_chesscom_paused)
                    else -> stringResource(R.string.games_sync_error)
                }
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(message, Modifier.weight(1f).padding(vertical = 12.dp))
                    if (report.status != SyncReport.Status.OK && report.status != SyncReport.Status.NO_USERNAME && report.status != SyncReport.Status.PAUSED || report.failedMonths.isNotEmpty()) {
                        TextButton(onClick = viewModel::refresh) { Text(stringResource(R.string.games_retry)) }
                    }
                    if (report.status == SyncReport.Status.NO_USERNAME && onAddGames != null) {
                        TextButton(onClick = onAddGames) { Text(stringResource(R.string.games_add)) }
                    }
                    TextButton(onClick = viewModel::dismissSync) { Text(stringResource(R.string.games_dismiss)) }
                }
            }
            PullToRefreshBox(state.refreshing, viewModel::refresh, modifier = Modifier.weight(1f)) {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    // Keep the last game card scrolling clear of the Extended FAB, including at large font scales.
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 112.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (state.loadFailed) item {
                        Text(stringResource(R.string.games_load_error))
                        TextButton(onClick = viewModel::reload) { Text(stringResource(R.string.games_retry)) }
                    }
                    if (state.loading) items(5) { SkeletonBlock(400.dp, 84.dp, Modifier.fillMaxWidth()) }
                    if (!state.loading && !state.loadFailed && months.isEmpty()) item {
                        if (filters != GamesFilters()) {
                            Text(stringResource(R.string.games_filtered_empty))
                            TextButton(onClick = { viewModel.filter(GamesFilters()) }) { Text(stringResource(R.string.games_clear)) }
                        } else {
                            Text(stringResource(R.string.games_empty), style = ShahTheme.type.title, color = ShahTheme.colors.textPrimary)
                            Text(stringResource(R.string.games_empty_body), color = ShahTheme.colors.textSecondary)
                            if (onAddGames != null) Button(onClick = onAddGames) { Text(stringResource(R.string.games_add)) }
                            if (onExample != null) TextButton(onClick = onExample) { Text(stringResource(R.string.games_example)) }
                            TextButton(onClick = onPlay) { Text(stringResource(R.string.games_practice)) }
                        }
                    }
                    months.forEach { (month, rows) ->
                        stickyHeader {
                            Text(
                                month?.format(DateTimeFormatter.ofPattern("LLLL yyyy", locale))
                                    ?: stringResource(R.string.games_unknown_date),
                                Modifier.fillMaxWidth().background(ShahTheme.colors.bg).padding(vertical = 8.dp),
                                style = ShahTheme.type.labelSmall,
                                color = ShahTheme.colors.textSecondary,
                            )
                        }
                        items(rows, key = { it.item.game.key }) { row -> GameCard(row) { onOpenGame(row.item.game.key) } }
                    }
                }
            }
        }
    }
}

private fun <T> Set<T>.toggle(value: T) = if (value in this) this - value else this + value

@Composable
private fun GameCard(row: GamesRow, onClick: () -> Unit) {
    val h = row.header
    val item = row.item
    val rating = h.opponentRating?.toString()
    val title = listOfNotNull(stringResource(R.string.review_vs, opponentName(h.opponent)), rating).joinToString(" · ")
    val analysis = item.shownAnalysis
    val accuracy = analysis?.accuracyOwner ?: when (h.mySide) {
        Side.WHITE -> analysis?.accuracyWhite ?: item.game.chesscomAccuracyWhite
        Side.BLACK -> analysis?.accuracyBlack ?: item.game.chesscomAccuracyBlack
        null -> null
    } ?: item.game.myAccuracy
    val status = when {
        item.job?.status == JobStatus.RUNNING -> stringResource(R.string.review_analysing_now, (item.job!!.fraction * 100).roundToInt())
        item.job?.status == JobStatus.QUEUED -> stringResource(R.string.review_analysis_queued)
        item.job?.status == JobStatus.FAILED -> stringResource(R.string.review_analysis_failed)
        item.pendingImport -> stringResource(R.string.games_pending_import)
        analysis?.source == AnalysisSource.CHESSKEY_IMPORT -> stringResource(R.string.games_imported)
        analysis != null -> stringResource(R.string.games_analysis_done)
        else -> stringResource(R.string.review_not_analysed)
    }
    val stripe = when (h.outcome) {
        GameOutcome.WIN -> ShahTheme.colors.success
        GameOutcome.LOSS -> ShahTheme.colors.danger
        else -> ShahTheme.colors.textSecondary
    }
    // Design-system card + explicit text roles (textPrimary / textSecondary on `surface`): the old Material Card
    // inherited a grey content colour that read as disabled (v0.1.1 walkthrough).
    val colors = ShahTheme.colors
    ShahCard(onClick = onClick, modifier = Modifier.fillMaxWidth(), contentPadding = 0.dp) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Spacer(Modifier.width(4.dp).fillMaxHeight().background(stripe))
            Column(Modifier.weight(1f).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(title, Modifier.weight(1f), style = ShahTheme.type.titleSmall, color = colors.textPrimary)
                    dayLabel(h.endTimeMs)?.let { Text(it, style = ShahTheme.type.caption, color = colors.textSecondary) }
                }
                Text(listOfNotNull(outcomeWord(h.outcome), timeClassLabel(h.timeClass), GameLabels.timeControl(h.timeControl)?.let(::ltrIsolate), h.opening, sourceLabel(h.source), stringResource(R.string.games_vs_computer).takeIf { h.source != io.miro.shah.feature.review.GameSourceKind.SHAH && !io.miro.shah.core.data.library.StudyFilter.isHuman(item.game) }).joinToString(" · "), style = ShahTheme.type.bodySmall, color = colors.textPrimary)
                Text(listOfNotNull(h.myRating?.let { stringResource(R.string.games_your_rating, it) }, accuracy?.let { stringResource(R.string.games_accuracy_value, it.roundToInt()) }, analysis?.let { io.miro.shah.core.designsystem.formatMomentCount(row.keyMoments) }, status).joinToString(" · "), style = ShahTheme.type.caption, color = colors.textSecondary)
            }
        }
    }
}

package io.miro.shah.feature.me

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import io.miro.shah.feature.today.trPlural
import io.miro.shah.core.designsystem.formatGameCount
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.R
import io.miro.shah.core.data.profile.AccuracyPoint
import io.miro.shah.core.data.profile.ErrorType
import io.miro.shah.core.data.profile.OpeningRecord
import io.miro.shah.core.data.profile.ProfileAggregates
import io.miro.shah.core.designsystem.*
import io.miro.shah.core.designsystem.components.*
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.feature.today.*
import kotlin.math.roundToInt

@Composable
fun MeScreen(
    viewModel: MeViewModel,
    onOpenGames: (MeGameFilter) -> Unit,
    onOpenMoment: (MomentKey) -> Unit,
    onOpenPuzzles: (theme: String) -> Unit,
    onAskCoach: (prompt: String) -> Unit,
    onOpenSettings: () -> Unit,
    onImportHistory: () -> Unit,
    modifier: Modifier = Modifier,
    /** v0.2 M0: the "What the coach remembers" entry card (replaces "Your top patterns" while present). */
    memoryEntry: (@Composable () -> Unit)? = null,
    progress: @Composable () -> Unit = {},
    onFaceNemesis: (patternKey: String) -> Unit = {},
    onOpenPattern: (patternKey: String) -> Unit = { onOpenGames(MeGameFilter(pattern = it)) },
    milestones: @Composable () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val timeClass by viewModel.timeClass.collectAsStateWithLifecycle()
    TrainingPage(modifier) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(tr(R.string.me_title), Modifier.weight(1f).semantics { heading() }, style = ShahTheme.type.title)
            ShahButton(tr(R.string.me_settings), onOpenSettings, variant = ButtonVariant.Ghost)
        }
        milestones()
        progress()
        if (state is MeUi.Ready) memoryEntry?.invoke()
        when (val current = state) {
            MeUi.Loading -> {
                Text(tr(R.string.me_loading))
                repeat(3) { SkeletonCard(Modifier.fillMaxWidth()) }
            }
            MeUi.Empty -> EmptyState(ShahIcons.CrownDots, tr(R.string.me_empty), tr(R.string.me_empty_body),
                actionLabel = tr(R.string.me_import), onAction = onImportHistory)
            MeUi.Error -> ErrorState(tr(R.string.me_error), tr(R.string.me_error_body), viewModel::retry)
            is MeUi.Ready -> {
                val profile = current.profile
                val summary = profile.summary
                if (profile.nemeses.isNotEmpty()) {
                    NemesisSection(
                        nemeses = profile.nemeses,
                        onSolvePuzzle = onOpenPuzzles,
                        onFaceInBotGame = onFaceNemesis,
                        onSeeExamples = onOpenPattern,
                    )
                }
                profile.insights.forEach { insight ->
                    val text = when (insight) {
                        is MeInsight.Pattern -> tr(R.string.me_insight_pattern, patternName(insight.name),
                            trPlural(R.plurals.me_times, insight.count, insight.count), formatGameCount(insight.games))
                        is MeInsight.Phase -> tr(R.string.me_insight_phase, insight.errors, phaseName(insight.phase))
                        is MeInsight.Strength -> tr(R.string.me_insight_strength, colorName(insight.color), insight.wins, formatGameCount(insight.games))
                        is MeInsight.Classification -> tr(R.string.me_insight_classification, errorName(insight.type), insight.errors)
                        is MeInsight.Accuracy -> tr(R.string.me_insight_accuracy, insight.accuracy.roundToInt())
                        MeInsight.AwaitingAnalysis -> tr(R.string.me_waiting_analysis)
                    }
                    ShahCard(Modifier.fillMaxWidth(), onClick = {
                        when (insight) {
                            is MeInsight.Pattern -> insight.moment?.let(onOpenMoment) ?: onOpenGames(MeGameFilter(pattern = insight.name))
                            is MeInsight.Phase -> onOpenGames(MeGameFilter(phase = insight.phase))
                            is MeInsight.Strength -> onOpenGames(MeGameFilter(color = insight.color))
                            is MeInsight.Classification -> onOpenGames(MeGameFilter(errorType = insight.type))
                            else -> onOpenGames(MeGameFilter())
                        }
                    }) {
                        Text(text, style = ShahTheme.type.body)
                        if (insight is MeInsight.Pattern) {
                            val theme = ProfileAggregates.PUZZLE_THEME[insight.name]
                            if (theme != null) ShahButton(tr(R.string.me_train), { onOpenPuzzles(theme) }, variant = ButtonVariant.Ghost)
                        }
                        if (insight is MeInsight.Phase) {
                            val prompt = tr(R.string.me_phase_prompt, phaseName(insight.phase))
                            ShahButton(tr(R.string.me_ask), { onAskCoach(prompt) }, variant = ButtonVariant.Ghost)
                        }
                    }
                }
                SectionHeader(tr(R.string.me_rating))
                profile.username?.let { Text(san(it)) }
                val latest = profile.ratings.filter { it.rating != null }.groupBy { it.timeClass }
                    .values.mapNotNull { list -> list.maxByOrNull { it.takenAt } }
                if (latest.isEmpty()) Text(tr(R.string.me_rating_empty))
                latest.forEach { rating ->
                    Text(tr(R.string.me_rating_value, timeClassLabel(rating.timeClass), rating.rating,
                        shortDate(rating.takenAt).orEmpty()))
                }

                SectionHeader(tr(R.string.me_accuracy))
                val classes = summary.accuracyTrend.mapNotNull { it.timeClass }.distinct().sorted()
                AccuracyFilter(timeClass, classes, viewModel::selectTimeClass)
                val points = summary.accuracyTrend.filter { it.timeClass == timeClass }.takeLast(12)
                if (points.isEmpty()) Text(tr(R.string.me_accuracy_empty)) else AccuracyChart(points)

                SectionHeader(tr(R.string.me_errors))
                if (summary.errorsByPhase.isEmpty()) Text(tr(R.string.me_no_errors))
                summary.errorsByPhase.entries.sortedByDescending { it.value.total }.forEach { (phase, errors) ->
                    ShahCard(Modifier.fillMaxWidth(), onClick = { onOpenGames(MeGameFilter(phase = phase)) }) {
                        Text(tr(R.string.me_phase_count, phaseName(phase), formatMistakeCount(errors.total)))
                    }
                }
                if (memoryEntry == null) SectionHeader(tr(R.string.me_patterns))
                if (memoryEntry == null && summary.patterns.isEmpty()) Text(tr(R.string.me_no_patterns))
                if (memoryEntry == null) summary.patterns.take(5).forEach { pattern ->
                    ShahCard(Modifier.fillMaxWidth(), onClick = { onOpenGames(MeGameFilter(pattern = pattern.pattern)) }) {
                        Text(tr(R.string.me_pattern_count, patternName(pattern.pattern), trPlural(R.plurals.me_times, pattern.count, pattern.count)))
                    }
                }
                SectionHeader(tr(R.string.me_strengths))
                val strength = profile.strength
                Text(if (strength == null) tr(R.string.me_no_strength) else tr(R.string.me_insight_strength,
                    colorName(strength.color), strength.wins, formatGameCount(strength.games)))
                OpeningResults("white", summary.openingsWhite, onOpenGames)
                OpeningResults("black", summary.openingsBlack, onOpenGames)
                Text(if (profile.importedGames == 0) tr(R.string.me_provenance_shah, formatGameCount(profile.shahGames))
                    else tr(R.string.me_provenance, formatGameCount(profile.importedGames), trPlural(R.plurals.me_labels, profile.importedLabels, profile.importedLabels),
                        formatGameCount(profile.shahGames)),
                    style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
            }
        }
    }
}

@Composable
private fun AccuracyFilter(current: String?, classes: List<String>, select: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        ShahButton(current?.let { timeClassLabel(it) } ?: tr(R.string.me_all_times), { open = true }, variant = ButtonVariant.Secondary)
        DropdownMenu(open, { open = false }) {
            (listOf(null) + classes).forEach { option ->
                DropdownMenuItem(text = { Text(option?.let { timeClassLabel(it) } ?: tr(R.string.me_all_times)) }, onClick = {
                    open = false
                    select(option)
                })
            }
        }
    }
}

@Composable
private fun AccuracyChart(points: List<AccuracyPoint>) {
    val color = ShahTheme.colors.primary
    val grid = ShahTheme.colors.outline
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(Modifier.fillMaxWidth().height(90.dp)) {
        val padding = 5.dp.toPx()
        listOf(0f, .5f, 1f).forEach { y ->
            val lineY = padding + y * (size.height - 2 * padding)
            drawLine(grid, Offset(padding, lineY), Offset(size.width - padding, lineY))
        }
        val coordinates = points.mapIndexed { i, point ->
            val fraction = if (points.size == 1) .5f else i.toFloat() / points.lastIndex
            val x = if (rtl) 1 - fraction else fraction
            Offset(padding + x * (size.width - 2 * padding),
                padding + (1f - (point.meanAccuracy / 100).toFloat().coerceIn(0f, 1f)) * (size.height - 2 * padding))
        }
        coordinates.zipWithNext().forEach { (from, to) -> drawLine(color, from, to, 2.dp.toPx()) }
        coordinates.forEach { drawCircle(color, 3.dp.toPx(), it) }
    }
    points.forEach { point ->
        Text(tr(R.string.me_accuracy_point, san(point.month), point.meanAccuracy.roundToInt(), formatGameCount(point.games)), style = ShahTheme.type.caption)
    }
}

@Composable
private fun OpeningResults(color: String, openings: List<OpeningRecord>, onOpenGames: (MeGameFilter) -> Unit) {
    SectionHeader(tr(R.string.me_openings, colorName(color)))
    if (openings.isEmpty()) Text(tr(R.string.me_no_openings))
    openings.take(5).forEach { opening ->
        ShahCard(Modifier.fillMaxWidth(), onClick = { onOpenGames(MeGameFilter(opening = opening.name, color = color)) }) {
            Text(san(opening.name))
            Text(tr(R.string.me_opening_record, opening.wins, opening.draws, opening.losses), style = ShahTheme.type.caption)
        }
    }
}

@Composable
private fun colorName(color: String) = tr(if (color == "white") R.string.me_white else R.string.me_black)

@Composable
internal fun phaseName(phase: String) = tr(when (phase) {
    "OPENING" -> R.string.puzzle_theme_opening
    "MIDDLEGAME" -> R.string.puzzle_theme_middlegame
    "ENDGAME" -> R.string.puzzle_theme_endgame
    else -> R.string.me_unknown_phase
})

@Composable
private fun patternName(pattern: String) = when (pattern) {
    "MISSED_FREE_PIECE" -> tr(R.string.me_missed_piece)
    "MISSED_TACTIC" -> tr(R.string.me_missed_tactic)
    "MISSED_THREAT" -> tr(R.string.me_missed_threat)
    "MISSED_MATE" -> tr(R.string.me_missed_mate)
    else -> ProfileAggregates.PUZZLE_THEME[pattern]?.let { themeName(it) } ?: tr(R.string.me_other_pattern)
}


@Composable
private fun errorName(type: ErrorType) = tr(when (type) {
    ErrorType.INACCURACY -> R.string.me_inaccuracy
    ErrorType.MISTAKE -> R.string.me_mistake
    ErrorType.MISS -> R.string.me_miss
    ErrorType.BLUNDER -> R.string.me_blunder
})

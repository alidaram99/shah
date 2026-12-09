package io.miro.shah.feature.mastergames

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.R
import io.miro.shah.core.chess.Side
import io.miro.shah.core.data.learning.DifficultyPreference
import io.miro.shah.core.data.learning.MasterGame
import io.miro.shah.core.data.learning.MasterGamePreferences
import io.miro.shah.core.data.learning.MasterGameProgress
import io.miro.shah.core.data.learning.MasterGameSummary
import io.miro.shah.core.data.learning.RecommendedMasterGame
import io.miro.shah.core.data.learning.SelectionReason
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahShape
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.ButtonSize
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.CardStyle
import io.miro.shah.core.designsystem.components.ChipRow
import io.miro.shah.core.designsystem.components.EmptyState
import io.miro.shah.core.designsystem.components.ErrorState
import io.miro.shah.core.designsystem.components.SectionHeader
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.core.designsystem.components.ShahFilterChip
import io.miro.shah.core.designsystem.components.ShahIconButton
import io.miro.shah.core.designsystem.components.ShahSwitchRow
import io.miro.shah.core.designsystem.components.ShahTopBar
import io.miro.shah.core.designsystem.components.SkeletonCard
import io.miro.shah.core.designsystem.components.StatusChip
import io.miro.shah.core.designsystem.formatMomentCount
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.feature.memory.patternName
import io.miro.shah.feature.today.isArabicUi

@Composable
fun MasterGamesScreen(
    viewModel: MasterGamesViewModel,
    onBack: () -> Unit,
    onOpenGame: (String) -> Unit,
) {
    val ui by viewModel.state.collectAsStateWithLifecycle()
    val arabic = isArabicUi()
    val colors = ShahTheme.colors

    Column(Modifier.fillMaxSize().background(colors.bg)) {
        val controlsExpanded = (ui as? MasterGamesUi.Ready)?.controlsExpanded == true
        ShahTopBar(
            title = tr(R.string.mg_title),
            onBack = onBack,
            actions = {
                if (ui is MasterGamesUi.Ready) {
                    ShahIconButton(
                        icon = ShahIcons.Settings,
                        contentDescription = tr(if (controlsExpanded) R.string.mg_controls_close else R.string.mg_controls_open),
                        onClick = viewModel::toggleControls,
                        tint = if (controlsExpanded) colors.primary else colors.textPrimary,
                    )
                }
            },
        )

        when (val state = ui) {
            MasterGamesUi.Loading -> Column(
                Modifier.fillMaxSize().padding(ShahLayout.screenPadding),
                verticalArrangement = Arrangement.spacedBy(ShahSpace.md),
            ) {
                SkeletonCard(Modifier.fillMaxWidth())
                SkeletonCard(Modifier.fillMaxWidth())
                SkeletonCard(Modifier.fillMaxWidth())
            }

            MasterGamesUi.Failed -> Box(Modifier.fillMaxSize().padding(ShahLayout.screenPadding)) {
                ErrorState(
                    title = tr(R.string.mg_error_title),
                    body = tr(R.string.mg_error_body),
                    onRetry = viewModel::retry,
                )
            }

            is MasterGamesUi.Ready -> MasterGamesHubBody(
                state = state,
                arabic = arabic,
                viewModel = viewModel,
                onOpenGame = onOpenGame,
            )
        }
    }
}

@Composable
private fun MasterGamesHubBody(
    state: MasterGamesUi.Ready,
    arabic: Boolean,
    viewModel: MasterGamesViewModel,
    onOpenGame: (String) -> Unit,
) {
    val plan = state.plan
    val colors = ShahTheme.colors
    val pad = Modifier.padding(horizontal = ShahLayout.screenPadding)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = ShahSpace.md),
        verticalArrangement = Arrangement.spacedBy(ShahSpace.md),
    ) {
        item(key = "header-summary") {
            Row(
                pad.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusChip(
                    text = tr(R.string.mg_studied_summary, state.studiedCount, state.totalCount),
                    icon = ShahIcons.CrownDome,
                )
                ShahButton(
                    text = tr(if (state.controlsExpanded) R.string.mg_controls_close else R.string.mg_controls_open),
                    onClick = viewModel::toggleControls,
                    variant = ButtonVariant.Ghost,
                    size = ButtonSize.Small,
                    icon = ShahIcons.Settings,
                )
            }
        }

        if (state.saveError) {
            item(key = "save-error") {
                Text(
                    text = tr(R.string.mg_save_error),
                    style = ShahTheme.type.bodySmall,
                    color = colors.danger,
                    modifier = pad,
                )
            }
        }

        if (state.controlsExpanded) {
            item(key = "controls") {
                CoachControlsCard(
                    preferences = plan.preferences,
                    effectiveRating = plan.effectiveRating,
                    onToggleGuided = viewModel::setCoachGuided,
                    onSelectCount = viewModel::setDailyCount,
                    onSelectDifficulty = viewModel::setPreferredDifficulty,
                    onTogglePattern = viewModel::toggleFocusPattern,
                    onToggleTheme = viewModel::toggleFocusTheme,
                    onClearFocus = viewModel::clearFocusGoals,
                    modifier = pad,
                )
            }
        }

        // Section 1: Today's picks from Nadeem
        item(key = "today-header") {
            SectionHeader(
                text = tr(if (plan.coachGuided) R.string.mg_section_today else R.string.mg_section_today_manual),
                modifier = pad,
            )
        }

        if (plan.recommended.isEmpty()) {
            item(key = "today-empty") {
                ShahCard(pad.fillMaxWidth()) {
                    Text(tr(R.string.mg_today_empty_title), style = ShahTheme.type.titleSmall, color = colors.textPrimary)
                    Spacer(Modifier.height(ShahSpace.xs))
                    Text(tr(R.string.mg_today_empty_body), style = ShahTheme.type.bodySmall, color = colors.textSecondary)
                }
            }
        } else {
            items(plan.recommended, key = { "rec-${it.game.id}" }) { rec ->
                RecommendedGameCard(
                    item = rec,
                    arabic = arabic,
                    busy = rec.game.id in state.busyGameIds,
                    onStudy = { onOpenGame(rec.game.id) },
                    onSwap = { viewModel.swapRecommendation(rec.game.id) },
                    onSkip = { viewModel.skipForToday(rec.game.id) },
                    modifier = pad,
                )
            }
        }

        // Section 2: Full Catalog (always open, never locked per R8)
        item(key = "catalog-header") {
            SectionHeader(text = tr(R.string.mg_section_catalog), modifier = pad.padding(top = ShahSpace.sm))
        }

        item(key = "catalog-filters") {
            Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
                ChipRow {
                    MasterDifficultyFilter.entries.forEach { filter ->
                        ShahFilterChip(
                            label = difficultyFilterLabel(filter),
                            selected = state.difficultyFilter == filter,
                            onClick = { viewModel.setDifficultyFilter(filter) },
                        )
                    }
                }
                ChipRow {
                    MasterStatusFilter.entries.forEach { filter ->
                        ShahFilterChip(
                            label = statusFilterLabel(filter),
                            selected = state.statusFilter == filter,
                            onClick = { viewModel.setStatusFilter(filter) },
                        )
                    }
                }
            }
        }

        val catalog = state.filteredCatalog
        if (catalog.isEmpty()) {
            item(key = "catalog-empty") {
                EmptyState(
                    icon = ShahIcons.BookOpen,
                    title = tr(R.string.mg_catalog_empty_title),
                    body = tr(R.string.mg_catalog_empty_body),
                    modifier = pad,
                    actionLabel = tr(R.string.mg_reset_filters),
                    onAction = viewModel::resetFilters,
                )
            }
        } else {
            items(catalog, key = { "cat-${it.game.id}" }) { summary ->
                CatalogGameCard(
                    summary = summary,
                    arabic = arabic,
                    busy = summary.game.id in state.busyGameIds,
                    onStudy = { onOpenGame(summary.game.id) },
                    onPinToggle = {
                        if (summary.isPinnedToday) viewModel.unpinForToday(summary.game.id)
                        else viewModel.pinForToday(summary.game.id)
                    },
                    modifier = pad,
                )
            }
        }

        item(key = "bottom-spacer") {
            Spacer(Modifier.height(ShahSpace.lg))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CoachControlsCard(
    preferences: MasterGamePreferences,
    effectiveRating: Int,
    onToggleGuided: (Boolean) -> Unit,
    onSelectCount: (Int) -> Unit,
    onSelectDifficulty: (DifficultyPreference) -> Unit,
    onTogglePattern: (String) -> Unit,
    onToggleTheme: (String) -> Unit,
    onClearFocus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ShahTheme.colors
    ShahCard(modifier.fillMaxWidth(), style = CardStyle.Hero) {
        Text(
            text = tr(R.string.mg_controls_title),
            style = ShahTheme.type.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = colors.textPrimary,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(ShahSpace.xs))
        ShahSwitchRow(
            title = tr(R.string.mg_controls_guided_title),
            checked = preferences.coachGuided,
            onCheckedChange = onToggleGuided,
            summary = tr(R.string.mg_controls_guided_summary),
        )

        Spacer(Modifier.height(ShahSpace.sm))
        Text(tr(R.string.mg_controls_daily_count), style = ShahTheme.type.label, color = colors.textPrimary)
        Text(tr(R.string.mg_controls_daily_advisory), style = ShahTheme.type.caption, color = colors.textSecondary)
        Spacer(Modifier.height(ShahSpace.xs))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(ShahSpace.xs),
            verticalArrangement = Arrangement.spacedBy(ShahSpace.xs),
        ) {
            for (count in MasterGamePreferences.MIN_DAILY_COUNT..MasterGamePreferences.MAX_DAILY_COUNT) {
                ShahFilterChip(
                    label = ltrIsolate(count.toString()),
                    selected = preferences.dailyCount == count,
                    onClick = { onSelectCount(count) },
                )
            }
        }

        Spacer(Modifier.height(ShahSpace.md))
        Text(tr(R.string.mg_controls_difficulty), style = ShahTheme.type.label, color = colors.textPrimary)
        Spacer(Modifier.height(ShahSpace.xs))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(ShahSpace.xs),
            verticalArrangement = Arrangement.spacedBy(ShahSpace.xs),
        ) {
            DifficultyPreference.entries.forEach { pref ->
                ShahFilterChip(
                    label = difficultyPrefLabel(pref, effectiveRating),
                    selected = preferences.preferredDifficulty == pref,
                    onClick = { onSelectDifficulty(pref) },
                )
            }
        }

        Spacer(Modifier.height(ShahSpace.md))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(tr(R.string.mg_controls_focus_patterns), style = ShahTheme.type.label, color = colors.textPrimary)
            if (preferences.focusPatterns.isNotEmpty() || preferences.focusThemes.isNotEmpty()) {
                ShahButton(
                    text = tr(R.string.mg_controls_clear_focus),
                    onClick = onClearFocus,
                    variant = ButtonVariant.Ghost,
                    size = ButtonSize.Small,
                )
            }
        }
        Spacer(Modifier.height(ShahSpace.xs))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(ShahSpace.xs),
            verticalArrangement = Arrangement.spacedBy(ShahSpace.xs),
        ) {
            MasterGamesViewModel.FOCUS_PATTERNS.forEach { key ->
                ShahFilterChip(
                    label = masterPatternLabel(key),
                    selected = key in preferences.focusPatterns,
                    onClick = { onTogglePattern(key) },
                )
            }
        }

        Spacer(Modifier.height(ShahSpace.md))
        Text(tr(R.string.mg_controls_focus_themes), style = ShahTheme.type.label, color = colors.textPrimary)
        Spacer(Modifier.height(ShahSpace.xs))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(ShahSpace.xs),
            verticalArrangement = Arrangement.spacedBy(ShahSpace.xs),
        ) {
            MasterGamesViewModel.FOCUS_THEMES.forEach { theme ->
                ShahFilterChip(
                    label = masterThemeLabel(theme),
                    selected = theme in preferences.focusThemes,
                    onClick = { onToggleTheme(theme) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecommendedGameCard(
    item: RecommendedMasterGame,
    arabic: Boolean,
    busy: Boolean,
    onStudy: () -> Unit,
    onSwap: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val game = item.game
    val colors = ShahTheme.colors
    ShahCard(modifier.fillMaxWidth(), style = CardStyle.Hero, onClick = onStudy) {
        GameCardHeader(game = game, progress = item.progress, arabic = arabic)
        Spacer(Modifier.height(ShahSpace.xs))
        Text(
            text = if (arabic) game.summaryAr else game.summaryEn,
            style = ShahTheme.type.bodySmall,
            color = colors.textSecondary,
        )
        Spacer(Modifier.height(ShahSpace.sm))
        SelectionReasonChips(reason = item.reason)
        Spacer(Modifier.height(ShahSpace.md))
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
            verticalArrangement = Arrangement.spacedBy(ShahSpace.xs),
        ) {
            ShahButton(
                text = studyActionLabel(item.progress),
                onClick = onStudy,
                variant = ButtonVariant.Primary,
                size = ButtonSize.Small,
                enabled = !busy,
            )
            ShahButton(
                text = tr(R.string.mg_action_swap),
                onClick = onSwap,
                variant = ButtonVariant.Secondary,
                size = ButtonSize.Small,
                enabled = !busy,
                icon = ShahIcons.Refresh,
            )
            ShahButton(
                text = tr(R.string.mg_action_skip),
                onClick = onSkip,
                variant = ButtonVariant.Ghost,
                size = ButtonSize.Small,
                enabled = !busy,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CatalogGameCard(
    summary: MasterGameSummary,
    arabic: Boolean,
    busy: Boolean,
    onStudy: () -> Unit,
    onPinToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val game = summary.game
    val colors = ShahTheme.colors
    ShahCard(modifier.fillMaxWidth(), onClick = onStudy) {
        GameCardHeader(
            game = game,
            progress = summary.progress,
            arabic = arabic,
            extraPill = when {
                summary.isPinnedToday -> tr(R.string.mg_reason_pinned) to colors.primaryContainer
                summary.isRecommendedToday -> tr(R.string.mg_badge_picked_today) to colors.primaryContainer
                summary.isSkippedToday -> tr(R.string.mg_badge_skipped_today) to colors.surfaceSunken
                else -> null
            },
        )
        Spacer(Modifier.height(ShahSpace.xs))
        Text(
            text = if (arabic) game.summaryAr else game.summaryEn,
            style = ShahTheme.type.bodySmall,
            color = colors.textSecondary,
        )
        Spacer(Modifier.height(ShahSpace.xs))
        Text(
            text = "${focusSideLabel(game.focusSide)} · ${formatMomentCount(game.keyMoments.size)}",
            style = ShahTheme.type.caption,
            color = colors.textSecondary,
        )
        Spacer(Modifier.height(ShahSpace.sm))
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
            verticalArrangement = Arrangement.spacedBy(ShahSpace.xs),
        ) {
            ShahButton(
                text = studyActionLabel(summary.progress),
                onClick = onStudy,
                variant = ButtonVariant.Secondary,
                size = ButtonSize.Small,
                enabled = !busy,
            )
            ShahButton(
                text = tr(if (summary.isPinnedToday) R.string.mg_action_unpin else R.string.mg_action_pin),
                onClick = onPinToggle,
                variant = ButtonVariant.Ghost,
                size = ButtonSize.Small,
                enabled = !busy,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GameCardHeader(
    game: MasterGame,
    progress: MasterGameProgress?,
    arabic: Boolean,
    extraPill: Pair<String, Color>? = null,
) {
    val colors = ShahTheme.colors
    Text(
        text = if (arabic) game.titleAr else game.titleEn,
        style = ShahTheme.type.titleSmall.copy(fontWeight = FontWeight.Bold),
        color = colors.textPrimary,
    )
    Spacer(Modifier.height(ShahSpace.xxs))
    Text(
        text = tr(
            R.string.mg_meta_line,
            ltrIsolate(game.white),
            ltrIsolate(game.black),
            ltrIsolate(game.year.toString()),
            ltrIsolate(game.eco),
        ),
        style = ShahTheme.type.caption,
        color = colors.textSecondary,
    )
    Text(
        text = game.event,
        style = ShahTheme.type.caption,
        color = colors.textSecondary,
    )
    Spacer(Modifier.height(ShahSpace.sm))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(ShahSpace.xs),
        verticalArrangement = Arrangement.spacedBy(ShahSpace.xs),
    ) {
        InfoBadge(
            text = difficultyBandBadge(game),
            bg = colors.surfaceSunken,
            fg = colors.textPrimary,
        )
        StatusPill(progress = progress)
        if (extraPill != null) {
            InfoBadge(
                text = extraPill.first,
                bg = extraPill.second,
                fg = if (extraPill.second == colors.primaryContainer) colors.onPrimaryContainer else colors.textSecondary,
            )
        }
    }
}

@Composable
private fun StatusPill(progress: MasterGameProgress?) {
    val colors = ShahTheme.colors
    val (label, bg, fg) = when {
        progress?.completed == true -> Triple(tr(R.string.mg_status_studied), colors.successContainer, colors.onSuccessContainer)
        progress?.inProgress == true -> Triple(tr(R.string.mg_status_in_progress), colors.warningContainer, colors.onWarningContainer)
        else -> Triple(tr(R.string.mg_status_new), colors.surfaceSunken, colors.textSecondary)
    }
    InfoBadge(text = label, bg = bg, fg = fg)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelectionReasonChips(reason: SelectionReason) {
    val colors = ShahTheme.colors
    val badges = buildList<Triple<String, Color, Color>> {
        if (reason.pinnedByUser) {
            add(Triple(tr(R.string.mg_reason_pinned), colors.primaryContainer, colors.onPrimaryContainer))
        }
        if (reason.matchedNemesis) {
            add(Triple(tr(R.string.mg_reason_nemesis), colors.warningContainer, colors.onWarningContainer))
        }
        reason.matchedGoals.take(2).forEach { goal ->
            val label = if (goal == goal.uppercase()) masterPatternLabel(goal) else masterThemeLabel(goal)
            add(Triple(tr(R.string.mg_reason_goal, label), colors.primaryContainer, colors.onPrimaryContainer))
        }
        reason.matchedPatterns.take(2).forEach { pat ->
            add(Triple(tr(R.string.mg_reason_pattern, masterPatternLabel(pat)), colors.surfaceSunken, colors.textPrimary))
        }
        if (reason.levelMatch) {
            add(Triple(tr(R.string.mg_reason_level), colors.successContainer, colors.onSuccessContainer))
        }
    }
    if (badges.isEmpty()) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(ShahSpace.xs),
        verticalArrangement = Arrangement.spacedBy(ShahSpace.xs),
    ) {
        badges.forEach { (text, bg, fg) ->
            InfoBadge(text = text, bg = bg, fg = fg)
        }
    }
}

@Composable
internal fun InfoBadge(text: String, bg: Color, fg: Color, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(ShahShape.chip)
            .background(bg)
            .border(1.dp, ShahTheme.colors.outline.copy(alpha = 0.4f), ShahShape.chip)
            .padding(horizontal = ShahSpace.sm, vertical = ShahSpace.xxs),
    ) {
        Text(text = text, style = ShahTheme.type.labelSmall, color = fg, maxLines = 1)
    }
}

@Composable
private fun studyActionLabel(progress: MasterGameProgress?): String = when {
    progress?.completed == true -> tr(R.string.mg_action_study_again)
    progress?.inProgress == true -> tr(R.string.mg_action_continue)
    else -> tr(R.string.mg_action_study)
}

@Composable
internal fun focusSideLabel(side: Side): String =
    tr(if (side == Side.WHITE) R.string.mg_focus_side_white else R.string.mg_focus_side_black)

@Composable
internal fun difficultyBandBadge(game: MasterGame): String {
    val bandName = when {
        game.difficultyMidpoint < 900 -> tr(R.string.mg_diff_foundations)
        game.difficultyMidpoint < 1200 -> tr(R.string.mg_diff_club)
        else -> tr(R.string.mg_diff_intermediate)
    }
    val range = ltrIsolate("${game.difficultyMin}–${game.difficultyMax}")
    return tr(R.string.mg_band_range, bandName, range)
}

@Composable
private fun difficultyFilterLabel(filter: MasterDifficultyFilter): String = when (filter) {
    MasterDifficultyFilter.ALL -> tr(R.string.mg_diff_all)
    MasterDifficultyFilter.FOUNDATIONS -> tr(R.string.mg_diff_foundations)
    MasterDifficultyFilter.CLUB -> tr(R.string.mg_diff_club)
    MasterDifficultyFilter.INTERMEDIATE -> tr(R.string.mg_diff_intermediate)
}

@Composable
private fun statusFilterLabel(filter: MasterStatusFilter): String = when (filter) {
    MasterStatusFilter.ALL -> tr(R.string.mg_status_all)
    MasterStatusFilter.NEW -> tr(R.string.mg_status_new)
    MasterStatusFilter.IN_PROGRESS -> tr(R.string.mg_status_in_progress)
    MasterStatusFilter.STUDIED -> tr(R.string.mg_status_studied)
}

@Composable
private fun difficultyPrefLabel(pref: DifficultyPreference, effectiveRating: Int): String = when (pref) {
    DifficultyPreference.AUTO -> tr(R.string.mg_diff_auto, ltrIsolate(effectiveRating.toString()))
    DifficultyPreference.FOUNDATIONS_600_900 -> tr(R.string.mg_diff_foundations)
    DifficultyPreference.CLUB_900_1200 -> tr(R.string.mg_diff_club)
    DifficultyPreference.INTERMEDIATE_1200_1600 -> tr(R.string.mg_diff_intermediate)
    DifficultyPreference.ALL -> tr(R.string.mg_diff_all)
}

@Composable
internal fun masterPatternLabel(key: String): String = when (key.uppercase()) {
    "ENDGAME" -> tr(R.string.mg_pat_endgame)
    else -> patternName(key.uppercase())
}

@Composable
internal fun masterThemeLabel(theme: String): String = when (theme.lowercase()) {
    "development" -> tr(R.string.mg_theme_development)
    "pin" -> tr(R.string.mg_theme_pin)
    "fork" -> tr(R.string.mg_theme_fork)
    "back_rank" -> tr(R.string.mg_theme_back_rank)
    "king_safety" -> tr(R.string.mg_theme_king_safety)
    "king_attack" -> tr(R.string.mg_theme_king_attack)
    "queen_sacrifice" -> tr(R.string.mg_theme_queen_sacrifice)
    "sacrifice" -> tr(R.string.mg_theme_sacrifice)
    "open_file" -> tr(R.string.mg_theme_open_file)
    "center_control" -> tr(R.string.mg_theme_center_control)
    "endgame" -> tr(R.string.mg_theme_endgame)
    "pawn_structure" -> tr(R.string.mg_theme_pawn_structure)
    "strategy" -> tr(R.string.mg_theme_strategy)
    "tactics" -> tr(R.string.mg_theme_tactics)
    "trapped_piece" -> tr(R.string.mg_theme_trapped_piece)
    "discovered_attack" -> tr(R.string.mg_theme_discovered_attack)
    "calculation" -> tr(R.string.mg_theme_calculation)
    "bishop_pair" -> tr(R.string.mg_theme_bishop_pair)
    "passed_pawn" -> tr(R.string.mg_theme_passed_pawn)
    "deflection" -> tr(R.string.mg_theme_deflection)
    "knight_outpost" -> tr(R.string.mg_theme_knight_outpost)
    "space_advantage" -> tr(R.string.mg_theme_space_advantage)
    "windmill" -> tr(R.string.mg_theme_windmill)
    "double_check" -> tr(R.string.mg_theme_double_check)
    "checkmate_pattern" -> tr(R.string.mg_theme_checkmate_pattern)
    "rook_activity" -> tr(R.string.mg_theme_rook_activity)
    "open_diagonals" -> tr(R.string.mg_theme_open_diagonals)
    else -> theme.replace('_', ' ').replaceFirstChar { it.uppercase() }
}
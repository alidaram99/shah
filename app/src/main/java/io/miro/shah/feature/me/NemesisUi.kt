package io.miro.shah.feature.me

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.miro.shah.R
import io.miro.shah.core.data.learning.NemesisMappings
import io.miro.shah.core.data.learning.NemesisRules
import io.miro.shah.core.data.learning.NemesisSeal
import io.miro.shah.core.data.learning.NemesisState
import io.miro.shah.core.designsystem.ShahShape
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.ButtonSize
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.SectionHeader
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.core.designsystem.formatGameCount
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.feature.memory.memoryDate
import io.miro.shah.feature.memory.patternExplanation
import io.miro.shah.feature.memory.patternName
import io.miro.shah.feature.today.tr
import io.miro.shah.feature.today.trPlural

/** Number of completed break cycles derived from [NemesisState] without modifying `:core:data`. */
internal fun nemesisTimesBroken(state: NemesisState): Int =
    if (state.broken) state.cycle.coerceAtLeast(1) else (state.cycle - 1).coerceAtLeast(0)

/** First targeted Lichess puzzle theme for [state], consulting [NemesisMappings] as fallback. */
internal fun nemesisPrimaryPuzzleTheme(state: NemesisState): String? =
    state.puzzleThemes.firstOrNull { it.isNotBlank() }
        ?: NemesisMappings.puzzleThemesFor(state.patternKey).firstOrNull { it.isNotBlank() }

/**
 * Full Nemeses section on the Me screen: active Nemeses (with 3-seal power bars and direct actions)
 * followed by broken Nemeses (marked clearly with cycle/timesBroken metadata).
 */
@Composable
fun NemesisSection(
    nemeses: List<NemesisState>,
    onSolvePuzzle: (theme: String) -> Unit,
    onFaceInBotGame: (patternKey: String) -> Unit,
    onSeeExamples: (patternKey: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (nemeses.isEmpty()) return
    val active = nemeses.filter { !it.broken }
    val broken = nemeses.filter { it.broken }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
        if (active.isNotEmpty()) {
            SectionHeader(tr(R.string.nemesis_section_title))
            Text(
                tr(R.string.nemesis_section_sub),
                style = ShahTheme.type.bodySmall,
                color = ShahTheme.colors.textSecondary,
            )
            active.forEach { state ->
                NemesisCard(
                    state = state,
                    onSolvePuzzle = onSolvePuzzle,
                    onFaceInBotGame = onFaceInBotGame,
                    onSeeExamples = onSeeExamples,
                )
            }
        }
        if (broken.isNotEmpty()) {
            SectionHeader(tr(R.string.nemesis_broken_section))
            broken.forEach { state ->
                NemesisCard(
                    state = state,
                    onSolvePuzzle = onSolvePuzzle,
                    onFaceInBotGame = onFaceInBotGame,
                    onSeeExamples = onSeeExamples,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NemesisCard(
    state: NemesisState,
    onSolvePuzzle: (theme: String) -> Unit,
    onFaceInBotGame: (patternKey: String) -> Unit,
    onSeeExamples: (patternKey: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = ShahTheme.colors
    val timesBroken = nemesisTimesBroken(state)
    val theme = nemesisPrimaryPuzzleTheme(state)

    ShahCard(modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
            // Header row: pattern name + status / cycle badge
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(ShahSpace.xs),
                ) {
                    Icon(
                        imageVector = if (state.broken) ShahIcons.CheckCircle else ShahIcons.Target,
                        contentDescription = null,
                        tint = if (state.broken) c.success else c.danger,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        patternName(state.patternKey),
                        style = ShahTheme.type.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = c.textPrimary,
                    )
                }
                if (state.broken) {
                    NemesisBadge(
                        text = tr(R.string.nemesis_broken_badge),
                        bg = c.successContainer,
                        fg = c.onSuccessContainer,
                    )
                } else if (state.cycle > 1) {
                    NemesisBadge(
                        text = tr(R.string.nemesis_reawakened_badge, ltrIsolate(state.cycle.toString())),
                        bg = c.warningContainer,
                        fg = c.onWarningContainer,
                    )
                }
            }

            // Explanation + live stats
            Text(
                patternExplanation(state.patternKey),
                style = ShahTheme.type.bodySmall,
                color = c.textSecondary,
            )

            val metaParts = buildList {
                if (state.occurrences > 0 && state.gamesCount > 0) {
                    add(
                        tr(
                            R.string.nemesis_stats_line,
                            trPlural(R.plurals.me_times, state.occurrences, state.occurrences),
                            formatGameCount(state.gamesCount),
                        ),
                    )
                }
                if (state.broken && state.brokenAt != null) {
                    add(tr(R.string.nemesis_broken_on, memoryDate(state.brokenAt)))
                }
                if (timesBroken > 0) {
                    add(tr(R.string.nemesis_broken_count, trPlural(R.plurals.me_times, timesBroken, timesBroken)))
                }
                if (state.broken && state.cycle > 1) {
                    add(tr(R.string.nemesis_cycle_badge, ltrIsolate(state.cycle.toString())))
                }
            }
            if (metaParts.isNotEmpty()) {
                Text(
                    metaParts.joinToString(" · "),
                    style = ShahTheme.type.caption,
                    color = c.textSecondary,
                )
            }

            // Crisp 3-seal power bar (power 3 down to 0, RTL-safe)
            NemesisPowerBar(power = state.power)

            // 3 seals row: PUZZLE, BOT_GAME, REAL_GAME
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(ShahSpace.xs),
                verticalArrangement = Arrangement.spacedBy(ShahSpace.xs),
            ) {
                NemesisSealPill(
                    label = tr(R.string.nemesis_seal_puzzle),
                    earned = NemesisSeal.PUZZLE in state.earnedSeals,
                )
                NemesisSealPill(
                    label = tr(R.string.nemesis_seal_bot),
                    earned = NemesisSeal.BOT_GAME in state.earnedSeals,
                )
                NemesisSealPill(
                    label = tr(R.string.nemesis_seal_real),
                    earned = NemesisSeal.REAL_GAME in state.earnedSeals,
                )
            }

            // Direct actions
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
                verticalArrangement = Arrangement.spacedBy(ShahSpace.xs),
            ) {
                if (!state.broken) {
                    if (theme != null) {
                        ShahButton(
                            text = tr(R.string.nemesis_action_puzzle),
                            onClick = { onSolvePuzzle(theme) },
                            variant = if (NemesisSeal.PUZZLE !in state.earnedSeals) ButtonVariant.Secondary else ButtonVariant.Outline,
                            size = ButtonSize.Small,
                        )
                    }
                    ShahButton(
                        text = tr(R.string.nemesis_action_face),
                        onClick = { onFaceInBotGame(state.patternKey) },
                        variant = if (NemesisSeal.BOT_GAME !in state.earnedSeals) ButtonVariant.Primary else ButtonVariant.Secondary,
                        size = ButtonSize.Small,
                    )
                }
                ShahButton(
                    text = tr(R.string.nemesis_action_examples),
                    onClick = { onSeeExamples(state.patternKey) },
                    variant = ButtonVariant.Ghost,
                    size = ButtonSize.Small,
                )
            }
        }
    }
}

/**
 * RTL-safe 3-segment Nemesis power bar (`power` 3 down to 0).
 * Filled segments represent remaining power; emptied segments represent earned seals.
 */
@Composable
fun NemesisPowerBar(
    power: Int,
    modifier: Modifier = Modifier,
) {
    val c = ShahTheme.colors
    val clamped = power.coerceIn(0, NemesisRules.MAX_POWER)
    val fraction = ltrIsolate(
        stringResource(R.string.nemesis_power_fraction, clamped.toString(), NemesisRules.MAX_POWER.toString()),
    )
    val cd = stringResource(R.string.nemesis_power_cd, clamped.toString(), NemesisRules.MAX_POWER.toString())
    val activeFill = when (clamped) {
        3 -> c.danger
        2 -> c.warning
        1 -> c.primary
        else -> c.success
    }

    Column(
        modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = cd },
        verticalArrangement = Arrangement.spacedBy(ShahSpace.xs),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                tr(R.string.nemesis_power_label, fraction),
                style = ShahTheme.type.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = if (clamped == 0) c.success else c.textPrimary,
            )
        }
        Row(
            Modifier.fillMaxWidth().clearAndSetSemantics {},
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            repeat(NemesisRules.MAX_POWER) { idx ->
                val activeSegment = idx < clamped
                Box(
                    Modifier
                        .weight(1f)
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (activeSegment) activeFill else c.surfaceSunken)
                        .border(
                            width = 1.dp,
                            color = if (activeSegment) activeFill else c.outline,
                            shape = RoundedCornerShape(4.dp),
                        ),
                )
            }
        }
    }
}

@Composable
private fun NemesisSealPill(
    label: String,
    earned: Boolean,
) {
    val c = ShahTheme.colors
    val cd = stringResource(
        if (earned) R.string.nemesis_seal_earned_cd else R.string.nemesis_seal_remaining_cd,
        label,
    )
    Row(
        Modifier
            .clip(ShahShape.chip)
            .background(if (earned) c.successContainer else c.surfaceSunken)
            .border(1.dp, if (earned) c.success else c.outline, ShahShape.chip)
            .semantics(mergeDescendants = true) { contentDescription = cd }
            .padding(horizontal = ShahSpace.sm, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (earned) {
            Icon(
                imageVector = ShahIcons.CheckCircle,
                contentDescription = null,
                tint = c.onSuccessContainer,
                modifier = Modifier.size(14.dp),
            )
        }
        Text(
            label,
            style = ShahTheme.type.caption.copy(fontWeight = if (earned) FontWeight.SemiBold else FontWeight.Normal),
            color = if (earned) c.onSuccessContainer else c.textSecondary,
        )
    }
}

@Composable
private fun NemesisBadge(
    text: String,
    bg: androidx.compose.ui.graphics.Color,
    fg: androidx.compose.ui.graphics.Color,
) {
    Text(
        text,
        style = ShahTheme.type.caption.copy(fontWeight = FontWeight.SemiBold),
        color = fg,
        modifier = Modifier
            .clip(ShahShape.chip)
            .background(bg)
            .padding(horizontal = ShahSpace.sm, vertical = 3.dp),
    )
}

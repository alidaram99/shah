package io.miro.shah.feature.puzzles

import androidx.compose.ui.semantics.heading
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.miro.shah.R
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.designsystem.ShahShape
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.*
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.feature.games.formatPercent
import io.miro.shah.feature.today.TrainingPage
import io.miro.shah.feature.today.themeName
import io.miro.shah.feature.today.tr
import io.miro.shah.feature.today.trPlural
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PuzzleHub(
    data: ShahData,
    suggested: PuzzleFilter?,
    back: () -> Unit,
    onMode: (PuzzleMode, PuzzleFilter?) -> Unit,
) {
    var reload by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var themeFilter by remember { mutableStateOf(ThemeFilterMode.ALL) }

    val hub by produceState<PuzzleHubSnapshot?>(null, data, reload) {
        failed = false
        try {
            val themes = data.puzzles.themes()
            val base = data.profile.observeRatings("rapid").first().lastOrNull { it.rating != null }?.rating
            val today = LocalDate.now()
            val dailyPuzzle = data.puzzles.daily(today.toEpochDay())
            combine(
                data.puzzles.observeAttempts(),
                data.puzzles.observeThemeProgress(),
                data.reviews.observeCards(),
                data.db.sync().observe(PuzzleHubStats.KV_PB_SPRINT),
                data.db.sync().observe(PuzzleHubStats.KV_PB_SURVIVAL),
            ) { attempts, progress, cards, sprintKv, survivalKv ->
                HubInputs(attempts, progress, cards, sprintKv, survivalKv)
            }.collect { inputs ->
                val deviations = data.puzzles.attemptedDeviations()
                val trend = PuzzleHubStats.buildRatingTrend(inputs.attempts, base, deviationOf = { deviations[it] })
                val sprintBest = PuzzleHubStats.effectivePersonalBest(
                    inputs.sprintKv?.toIntOrNull(),
                    inputs.attempts,
                    PuzzleMode.SPRINT,
                )
                val survivalBest = PuzzleHubStats.effectivePersonalBest(
                    inputs.survivalKv?.toIntOrNull(),
                    inputs.attempts,
                    PuzzleMode.SURVIVAL,
                )
                val personalReady = PuzzleHubStats.countPersonalReady(inputs.cards, System.currentTimeMillis())
                val dailyStatus = PuzzleHubStats.dailyPuzzleStatus(dailyPuzzle, inputs.attempts, today)
                val themeStats = PuzzleHubStats.buildThemeStats(themes, inputs.progress)
                value = PuzzleHubSnapshot(
                    trend = trend,
                    sprintBest = sprintBest,
                    survivalBest = survivalBest,
                    personalReady = personalReady,
                    daily = dailyStatus,
                    themes = themeStats,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }

    val largeText = LocalDensity.current.fontScale > 1f
    TrainingPage(Modifier) {
        ShahButton(tr(R.string.puzzle_close), back, variant = ButtonVariant.Ghost)
        Text(tr(R.string.puzzle_title), style = ShahTheme.type.title, color = ShahTheme.colors.textPrimary,
            modifier = Modifier.semantics { heading() })
        if (failed) {
            ErrorState(tr(R.string.puzzle_error_title), tr(R.string.puzzle_error_body), { reload++ })
        } else if (hub == null) {
            Text(tr(R.string.puzzle_loading), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
            SkeletonCard(Modifier.fillMaxWidth())
        } else {
            val snapshot = hub!!
            PuzzleRatingHeroCard(
                trend = snapshot.trend,
                onStartRated = { onMode(PuzzleMode.RATED, null) },
            )
            if (suggested != null) {
                val label = suggested.theme?.let { themeName(it) } ?: tr(R.string.puzzle_any_theme)
                ShahButton(
                    tr(R.string.puzzle_suggested, label),
                    { onMode(PuzzleMode.THEME, suggested) },
                    variant = ButtonVariant.Secondary,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
                verticalArrangement = Arrangement.spacedBy(ShahSpace.sm),
                maxItemsInEachRow = if (largeText) 1 else 2,
            ) {
                PuzzleModeTile(
                    title = tr(R.string.puzzle_sprint),
                    subtitle = tr(R.string.puzzle_sprint_body),
                    badge = snapshot.sprintBest.takeIf { it > 0 }?.let { tr(R.string.puzzle_best_score, it) },
                    badgeSuccess = false,
                    modifier = Modifier.weight(1f).fillMaxRowHeight(),
                ) { onMode(PuzzleMode.SPRINT, null) }

                PuzzleModeTile(
                    title = tr(R.string.puzzle_survival),
                    subtitle = tr(R.string.puzzle_survival_body),
                    badge = snapshot.survivalBest.takeIf { it > 0 }?.let { tr(R.string.puzzle_best_score, it) },
                    badgeSuccess = false,
                    modifier = Modifier.weight(1f).fillMaxRowHeight(),
                ) { onMode(PuzzleMode.SURVIVAL, null) }
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
                verticalArrangement = Arrangement.spacedBy(ShahSpace.sm),
                maxItemsInEachRow = if (largeText) 1 else 2,
            ) {
                val personalSub = when {
                    snapshot.personalReady.dueNow > 0 -> trPlural(
                        R.plurals.puzzle_positions_due,
                        snapshot.personalReady.dueNow,
                        snapshot.personalReady.dueNow,
                    )
                    snapshot.personalReady.totalAvailable > 0 -> trPlural(
                        R.plurals.puzzle_positions_ready,
                        snapshot.personalReady.totalAvailable,
                        snapshot.personalReady.totalAvailable,
                    )
                    else -> tr(R.string.puzzle_from_games_body)
                }
                PuzzleModeTile(
                    title = tr(R.string.puzzle_from_games),
                    subtitle = personalSub,
                    badge = null,
                    badgeSuccess = false,
                    modifier = Modifier.weight(1f).fillMaxRowHeight(),
                ) { onMode(PuzzleMode.PERSONAL, null) }

                val dailySub = if (snapshot.daily.theme != null && snapshot.daily.rating != null) {
                    tr(
                        R.string.puzzle_daily_meta,
                        themeName(snapshot.daily.theme),
                        ltrIsolate(snapshot.daily.rating.toString()),
                    )
                } else {
                    tr(R.string.puzzle_daily_body)
                }
                // R8: "Solved today" is purely informational — the Daily tile stays clickable anytime.
                PuzzleModeTile(
                    title = tr(R.string.puzzle_daily),
                    subtitle = dailySub,
                    badge = if (snapshot.daily.solvedToday) tr(R.string.puzzle_daily_solved_today) else null,
                    badgeSuccess = true,
                    modifier = Modifier.weight(1f).fillMaxRowHeight(),
                ) { onMode(PuzzleMode.DAILY, null) }
            }

            Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
                Text(tr(R.string.puzzle_by_theme), style = ShahTheme.type.titleSmall, color = ShahTheme.colors.textPrimary)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(ShahSpace.xs),
                    verticalArrangement = Arrangement.spacedBy(ShahSpace.xs),
                ) {
                    ShahFilterChip(
                        label = tr(R.string.puzzle_themes_filter_all),
                        selected = themeFilter == ThemeFilterMode.ALL,
                        onClick = { themeFilter = ThemeFilterMode.ALL },
                    )
                    val weakLabel = if (snapshot.needsWorkCount > 0) {
                        tr(R.string.puzzle_themes_filter_needs_work_count, snapshot.needsWorkCount)
                    } else {
                        tr(R.string.puzzle_themes_filter_needs_work)
                    }
                    ShahFilterChip(
                        label = weakLabel,
                        selected = themeFilter == ThemeFilterMode.NEEDS_WORK,
                        onClick = { themeFilter = ThemeFilterMode.NEEDS_WORK },
                    )
                }
            }

            val visibleThemes = PuzzleHubStats.filterThemeStats(snapshot.themes, themeFilter)
            if (visibleThemes.isEmpty() && themeFilter == ThemeFilterMode.NEEDS_WORK) {
                ShahCard(Modifier.fillMaxWidth()) {
                    Text(
                        tr(R.string.puzzle_themes_no_weak),
                        style = ShahTheme.type.bodySmall,
                        color = ShahTheme.colors.textSecondary,
                    )
                    ShahButton(
                        tr(R.string.puzzle_themes_show_all),
                        { themeFilter = ThemeFilterMode.ALL },
                        variant = ButtonVariant.Ghost,
                    )
                }
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
                    verticalArrangement = Arrangement.spacedBy(ShahSpace.xs),
                ) {
                    visibleThemes.forEach { stat ->
                        PuzzleThemeChip(stat = stat) {
                            onMode(PuzzleMode.THEME, PuzzleFilter(stat.theme))
                        }
                    }
                }
            }
        }
        Text(tr(R.string.puzzle_source), style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
    }
}

private data class HubInputs(
    val attempts: List<io.miro.shah.core.data.db.PuzzleAttemptEntity>,
    val progress: List<io.miro.shah.core.data.puzzles.ThemeProgress>,
    val cards: List<io.miro.shah.core.data.db.ReviewCardEntity>,
    val sprintKv: String?,
    val survivalKv: String?,
)

@Composable
private fun PuzzleRatingHeroCard(
    trend: PuzzleRatingTrend,
    onStartRated: () -> Unit,
) {
    val c = ShahTheme.colors
    ShahCard(Modifier.fillMaxWidth(), style = CardStyle.Hero) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.xxs)) {
                Text(tr(R.string.puzzle_rating_label), style = ShahTheme.type.caption, color = c.textSecondary)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
                ) {
                    Text(
                        ltrIsolate(trend.currentRating.toString()),
                        style = ShahTheme.type.headline,
                        color = c.textPrimary,
                    )
                    trend.recentDelta?.let { delta ->
                        RatingDeltaPill(delta)
                    }
                }
            }
            if (trend.recentDelta != null) {
                Text(
                    tr(R.string.puzzle_trend_recent_label),
                    style = ShahTheme.type.caption,
                    color = c.textSecondary,
                )
            }
        }

        if (trend.hasTrend) {
            PuzzleRatingTrendChart(trend)
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(ShahShape.moveChip)
                    .background(c.surfaceSunken)
                    .padding(horizontal = ShahSpace.md, vertical = ShahSpace.sm),
            ) {
                Text(
                    tr(R.string.puzzle_trend_empty),
                    style = ShahTheme.type.bodySmall,
                    color = c.textSecondary,
                )
            }
        }

        ShahButton(
            tr(R.string.puzzle_rated),
            onStartRated,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun RatingDeltaPill(delta: Int) {
    val c = ShahTheme.colors
    val (bg, fg) = when {
        delta > 0 -> c.successContainer to c.onSuccessContainer
        delta < 0 -> c.dangerContainer to c.onDangerContainer
        else -> c.surfaceSunken to c.textSecondary
    }
    Box(
        modifier = Modifier
            .clip(ShahShape.chip)
            .background(bg)
            .padding(horizontal = ShahSpace.sm, vertical = ShahSpace.xxs),
    ) {
        Text(
            PuzzleHubStats.formatRatingDelta(delta),
            style = ShahTheme.type.labelSmall,
            color = fg,
        )
    }
}

@Composable
private fun PuzzleRatingTrendChart(trend: PuzzleRatingTrend) {
    val c = ShahTheme.colors
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val cd = if (trend.recentDelta != null) {
        tr(
            R.string.puzzle_trend_cd_delta,
            trend.currentRating,
            PuzzleHubStats.formatRatingDelta(trend.recentDelta),
            trend.minRating,
            trend.maxRating,
        )
    } else {
        tr(R.string.puzzle_trend_cd, trend.currentRating, trend.minRating, trend.maxRating)
    }
    Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(84.dp)
                .semantics { contentDescription = cd },
        ) {
            val pad = 6.dp.toPx()
            val usableW = (size.width - 2 * pad).coerceAtLeast(1f)
            val usableH = (size.height - 2 * pad).coerceAtLeast(1f)
            val gridColor = c.outline.copy(alpha = 0.55f)
            listOf(0f, 0.5f, 1f).forEach { frac ->
                val y = pad + frac * usableH
                drawLine(gridColor, Offset(pad, y), Offset(size.width - pad, y), strokeWidth = 1.dp.toPx())
            }

            val pts = trend.points
            val span = (trend.maxRating - trend.minRating).coerceAtLeast(0)
            val coords = pts.mapIndexed { idx, point ->
                val xFraction = if (pts.size == 1) 0.5f else idx.toFloat() / pts.lastIndex
                val xNorm = if (rtl) 1f - xFraction else xFraction
                val yNorm = if (span == 0) 0.5f else 1f - (point.rating - trend.minRating).toFloat() / span
                Offset(pad + xNorm * usableW, pad + yNorm * usableH)
            }

            val linePath = Path().apply {
                coords.forEachIndexed { i, pt ->
                    if (i == 0) moveTo(pt.x, pt.y) else lineTo(pt.x, pt.y)
                }
            }
            val fillPath = Path().apply {
                addPath(linePath)
                val baseY = pad + usableH
                lineTo(coords.last().x, baseY)
                lineTo(coords.first().x, baseY)
                close()
            }
            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(c.primary.copy(alpha = 0.22f), Color.Transparent),
                    startY = pad,
                    endY = pad + usableH,
                ),
            )
            drawPath(
                path = linePath,
                color = c.primary,
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            if (coords.size <= 14) {
                coords.dropLast(1).forEach { pt ->
                    drawCircle(color = c.primary, radius = 2.5.dp.toPx(), center = pt)
                }
            }
            val latest = coords.last()
            drawCircle(color = c.primary, radius = 4.5.dp.toPx(), center = latest)
            drawCircle(color = c.surface, radius = 2.dp.toPx(), center = latest)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                tr(R.string.puzzle_trend_min, ltrIsolate(trend.minRating.toString())),
                style = ShahTheme.type.caption,
                color = c.textSecondary,
            )
            Text(
                tr(R.string.puzzle_trend_max, ltrIsolate(trend.maxRating.toString())),
                style = ShahTheme.type.caption,
                color = c.textSecondary,
            )
        }
    }
}

@Composable
private fun PuzzleModeTile(
    title: String,
    subtitle: String,
    badge: String?,
    badgeSuccess: Boolean,
    modifier: Modifier,
    action: () -> Unit,
) {
    val c = ShahTheme.colors
    ShahCard(modifier, onClick = action) {
        Text(
            title,
            style = ShahTheme.type.titleSmall,
            color = c.textPrimary,
            maxLines = if (LocalDensity.current.fontScale > 1f) Int.MAX_VALUE else 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (badge != null) {
            val bg = if (badgeSuccess) c.successContainer else c.primaryContainer
            val fg = if (badgeSuccess) c.onSuccessContainer else c.onPrimaryContainer
            Box(
                modifier = Modifier
                    .clip(ShahShape.chip)
                    .background(bg)
                    .padding(horizontal = ShahSpace.sm, vertical = ShahSpace.xxs),
            ) {
                Text(
                    badge,
                    style = ShahTheme.type.labelSmall,
                    color = fg,
                    maxLines = if (LocalDensity.current.fontScale > 1f) Int.MAX_VALUE else 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(
            subtitle,
            style = ShahTheme.type.caption,
            color = c.textSecondary,
            maxLines = if (LocalDensity.current.fontScale > 1f) Int.MAX_VALUE else 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PuzzleThemeChip(
    stat: PuzzleThemeStat,
    onClick: () -> Unit,
) {
    val c = ShahTheme.colors
    val name = themeName(stat.theme)
    val pctText = stat.solvePercent?.let { formatPercent(it) }
    val label = if (pctText != null) tr(R.string.puzzle_theme_with_pct, name, pctText) else name
    val cd = when {
        pctText != null && stat.needsWork -> tr(R.string.puzzle_theme_weak_cd, name, pctText)
        pctText != null -> tr(R.string.puzzle_theme_stat_cd, name, pctText)
        else -> name
    }
    val fill = when {
        stat.needsWork -> c.warningContainer
        stat.attempts > 0 -> c.surface
        else -> c.surfaceSunken
    }
    val textColor = if (stat.needsWork) c.onWarningContainer else c.textPrimary
    val border = when {
        stat.needsWork -> BorderStroke(1.dp, c.warning)
        stat.attempts > 0 || c.isDark -> BorderStroke(1.dp, c.outline)
        else -> null
    }

    Row(
        modifier = Modifier
            .heightIn(min = 36.dp)
            .clip(ShahShape.chip)
            .background(fill)
            .then(if (border != null) Modifier.border(border, ShahShape.chip) else Modifier)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = cd }
            .padding(horizontal = ShahSpace.md, vertical = ShahSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ShahSpace.xs),
    ) {
        if (stat.needsWork) {
            Box(Modifier.size(6.dp).background(c.warning, CircleShape))
        }
        Text(label, style = ShahTheme.type.label, color = textColor)
    }
}

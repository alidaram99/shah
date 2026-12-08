package io.miro.shah.feature.learn

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.AppContainer
import io.miro.shah.R
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.EmptyState
import io.miro.shah.core.designsystem.components.ErrorState
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.core.designsystem.components.ShahListRow
import io.miro.shah.core.designsystem.components.SkeletonCard
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.feature.games.opponentName
import io.miro.shah.settings.ShellPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.combine

@Composable
internal fun LearnHub(
    container: AppContainer,
    personal: PersonalCourseViewModel,
    nadeem: () -> Unit,
    courses: () -> Unit,
    openings: () -> Unit,
    puzzles: () -> Unit,
    prep: () -> Unit,
    ownGames: () -> Unit,
) {
    val library by personal.library.collectAsStateWithLifecycle()
    val personalFailed by personal.failed.collectAsStateWithLifecycle()
    var retry by remember { mutableIntStateOf(0) }
    val state by produceState<LearnCounts?>(null, container, retry) {
        value = null
        try {
            val map = container.courses.catalog().map
            val curriculumIds = map.stages.flatMap { stage -> stage.courses.flatMap { it.lessons } }.map { it.id }.toSet()
            val openingIds = map.openingLibrary?.courses.orEmpty().flatMap { it.lessons }.map { it.id }.toSet()
            combine(
                container.data.lessons.observe(), container.data.puzzles.observeAttempts(),
                container.repertoire.lines, container.data.games.observeStudiedGames(),
            ) { lessons, attempts, repertoire, games ->
                LearnCounts(
                    curriculum = curriculumIds.count { lessons[it]?.done == true },
                    openings = openingIds.count { lessons[it]?.done == true },
                    repertoire = repertoire.size,
                    puzzles = attempts.asSequence().filter { it.solved }.map { it.puzzleId }.distinct().count(),
                    opponents = prepOpponents(games).size,
                    games = games.size,
                )
            }.collect { value = it }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { value = LearnCounts(failed = true) }
    }
    val summary = state?.takeUnless { it.failed }
    val status = tr(if (state?.failed == true) R.string.learn_progress_unavailable else R.string.learn_progress_loading)
    val course = library?.active
    ShellPage(R.string.tab_learn) {
        LearnSectionCard(ShahIcons.Coach, tr(R.string.learn_nadeem_title), tr(R.string.learn_nadeem_purpose),
            course?.let {
                tr(R.string.learn_nadeem_progress, it.number, it.percent)
            } ?: tr(if (personalFailed) R.string.learn_progress_unavailable else R.string.learn_progress_loading),
            featured = true, open = nadeem)
        LearnSectionCard(ShahIcons.Ladder, tr(R.string.learn_ladder_title), tr(R.string.learn_courses_purpose),
            summary?.let { tr(R.string.learn_lessons_complete, it.curriculum) } ?: status, open = courses)
        LearnSectionCard(ShahIcons.Branch, tr(R.string.tab_openings), tr(R.string.learn_openings_purpose),
            summary?.let { tr(R.string.learn_openings_progress, it.openings, it.repertoire) } ?: status, open = openings)
        LearnSectionCard(ShahIcons.Hint, tr(R.string.puzzle_title), tr(R.string.learn_puzzles_purpose),
            summary?.let { tr(R.string.learn_puzzles_progress, it.puzzles) } ?: status, open = puzzles)
        LearnSectionCard(ShahIcons.Target, tr(R.string.learn_prep_title), tr(R.string.learn_prep_purpose),
            summary?.let { tr(R.string.learn_prep_progress, it.opponents) } ?: status, open = prep)
        LearnSectionCard(ShahIcons.Games, tr(R.string.hub_section_from_games), tr(R.string.learn_games_purpose),
            summary?.let { tr(R.string.learn_games_progress, it.games) } ?: status, open = ownGames)
        if (state?.failed == true) ErrorState(tr(R.string.learn_error_title), tr(R.string.learn_error_body), { retry++ })
    }
}

@Composable
internal fun LearnSectionCard(
    icon: ImageVector, title: String, purpose: String, progress: String, featured: Boolean = false, open: () -> Unit,
) {
    val colors = ShahTheme.colors
    ShahCard(Modifier.fillMaxWidth(), onClick = open) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShahSpace.md),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).background(colors.primary.copy(alpha = if (featured) 0.18f else 0.09f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = colors.primary)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
                Text(title, style = ShahTheme.type.titleSmall, color = colors.textPrimary)
                Text(purpose, style = ShahTheme.type.bodySmall, color = colors.textSecondary)
                Text(progress, style = ShahTheme.type.labelSmall, color = if (featured) colors.primary else colors.textSecondary)
            }
            Icon(ShahIcons.ChevronEnd, null, tint = colors.textSecondary)
        }
    }
}

private data class LearnCounts(
    val curriculum: Int = 0, val openings: Int = 0, val repertoire: Int = 0, val puzzles: Int = 0,
    val opponents: Int = 0, val games: Int = 0, val failed: Boolean = false,
)

internal fun prepOpponents(games: List<GameEntity>): Map<String, List<GameEntity>> =
    games.sortedByDescending { it.endTimeMs }.mapNotNull { game ->
        val opponent = when (game.myColor) {
            "white" -> game.black
            "black" -> game.white
            else -> null
        }?.trim()?.takeIf { it.isNotEmpty() }
        opponent?.let { it to game }
    }.groupBy { it.first.lowercase() }.values.associate { group -> group.first().first to group.map { it.second } }

@Composable
internal fun OpponentPrepScreen(
    data: ShahData, opponent: String?, back: () -> Unit, addGames: () -> Unit,
    openOpponent: (String) -> Unit, openGame: (String) -> Unit,
) {
    var retry by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    val records by produceState<Map<String, List<GameEntity>>?>(null, data, retry) {
        failed = false
        try {
            data.games.observeStudiedGames().collect { value = prepOpponents(it) }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    val opponents = records
    ShellPage(R.string.learn_prep_title, back) {
        when {
            failed -> ErrorState(tr(R.string.learn_error_title), tr(R.string.learn_error_body), { retry++ })
            opponents == null -> SkeletonCard(Modifier.fillMaxWidth())
            opponents.isEmpty() -> {
                EmptyState(ShahIcons.Target, tr(R.string.learn_prep_empty), tr(R.string.learn_prep_empty_body))
                ShahListRow(tr(R.string.hub_openings_import), onClick = addGames)
            }
            opponent == null -> {
                Text(tr(R.string.learn_prep_choose), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
                opponents.forEach { (name, games) ->
                    ShahListRow(opponentName(name), summary = tr(R.string.learn_games_progress, games.size),
                        leadingIcon = ShahIcons.Me, onClick = { openOpponent(name) })
                }
            }
            else -> {
                val games = opponents.entries.firstOrNull { it.key.equals(opponent, ignoreCase = true) }?.value.orEmpty()
                if (games.isEmpty()) {
                    EmptyState(ShahIcons.Target, tr(R.string.learn_prep_empty), tr(R.string.learn_prep_empty_body))
                } else {
                    ShahCard(Modifier.fillMaxWidth()) {
                        Text(opponentName(opponent), style = ShahTheme.type.title, color = ShahTheme.colors.textPrimary)
                        Text(tr(R.string.learn_prep_sample, games.size), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
                    }
                    listOf("black", "white").forEach { yourSide ->
                        val sideGames = games.filter { it.myColor == yourSide }
                        if (sideGames.isNotEmpty()) {
                            Text(tr(if (yourSide == "black") R.string.learn_prep_opponent_white else R.string.learn_prep_opponent_black),
                                style = ShahTheme.type.titleSmall, color = ShahTheme.colors.textPrimary)
                            sideGames.groupBy { it.openingName?.takeIf(String::isNotBlank) }.entries.sortedByDescending { it.value.size }
                                .forEach { (opening, examples) ->
                                    ShahCard(Modifier.fillMaxWidth()) {
                                        Text(opening ?: tr(R.string.learn_prep_unnamed), style = ShahTheme.type.titleSmall, color = ShahTheme.colors.textPrimary)
                                        Text(tr(R.string.learn_prep_frequency, examples.size, sideGames.size),
                                            style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
                                        examples.forEachIndexed { i, game ->
                                            ShahListRow(tr(R.string.learn_prep_review_game, i + 1),
                                                leadingIcon = ShahIcons.AnalysisBoard, onClick = { openGame(game.key) })
                                        }
                                    }
                                }
                        }
                    }
                }
            }
        }
    }
}

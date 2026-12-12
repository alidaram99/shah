package io.miro.shah.feature.learn

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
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
import io.miro.shah.feature.prep.SavedOpponents
import kotlinx.coroutines.flow.catch
import io.miro.shah.core.data.learning.DailyMasterPlan
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.formatGameCount
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.ErrorState
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.settings.ShellPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

@Composable
internal fun LearnHub(
    container: AppContainer,
    personal: PersonalCourseViewModel,
    nadeem: () -> Unit,
    courses: () -> Unit,
    openings: () -> Unit,
    puzzles: () -> Unit,
    prep: () -> Unit,
    masterGames: () -> Unit,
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
                    games = games.size,
                )
            }.collect { value = it }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { value = LearnCounts(failed = true) }
    }
    val summary = state?.takeUnless { it.failed }
    val status = tr(if (state?.failed == true) R.string.learn_progress_unavailable else R.string.learn_progress_loading)
    val savedOpponents by remember(container) { SavedOpponents(container.data.db).names.catch { emit(emptyList()) } }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val masterPlan by remember(container) {
        container.data.masterGames.observeDailyPlan()
            .map<DailyMasterPlan, DailyMasterPlan?> { it }
            .catch { emit(null) }
    }.collectAsStateWithLifecycle(initialValue = null)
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
        val masterProgress = masterPlan?.let { plan ->
            val studied = plan.allGames.count { it.progress?.completed == true }
            val total = plan.allGames.size
            if (plan.recommended.isNotEmpty()) {
                tr(R.string.mg_learn_progress, formatGameCount(plan.recommended.size), studied, total)
            } else {
                tr(R.string.mg_learn_progress_catalog, studied, total)
            }
        } ?: tr(R.string.learn_progress_loading)
        LearnSectionCard(ShahIcons.CrownDome, tr(R.string.mg_title), tr(R.string.mg_learn_purpose),
            masterProgress, open = masterGames)
        LearnSectionCard(ShahIcons.Target, tr(R.string.learn_prep_title), tr(R.string.learn_prep_purpose),
            tr(R.string.learn_prep_progress, savedOpponents.size), open = prep)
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
                Text(title, style = ShahTheme.type.titleSmall, color = colors.textPrimary, modifier = Modifier.semantics { heading() })
                Text(purpose, style = ShahTheme.type.bodySmall, color = colors.textSecondary)
                Text(progress, style = ShahTheme.type.labelSmall, color = if (featured) colors.primary else colors.textSecondary)
            }
            Icon(ShahIcons.ChevronEnd, null, tint = colors.textSecondary)
        }
    }
}

private data class LearnCounts(
    val curriculum: Int = 0, val openings: Int = 0, val repertoire: Int = 0, val puzzles: Int = 0,
    val games: Int = 0, val failed: Boolean = false,
)

package io.miro.shah.feature.me

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.miro.shah.R
import io.miro.shah.core.data.learning.EarnedMilestone
import io.miro.shah.core.data.learning.MilestoneCurriculum
import io.miro.shah.core.data.learning.MilestoneKey
import io.miro.shah.core.data.learning.MilestoneKind
import io.miro.shah.core.data.learning.MilestoneRepository
import io.miro.shah.core.data.learning.MilestoneSnapshot
import io.miro.shah.core.data.learning.MilestoneTarget
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.feature.games.formatPercent
import io.miro.shah.feature.learn.Catalog
import io.miro.shah.feature.learn.CourseRepository
import io.miro.shah.feature.learn.LText
import io.miro.shah.feature.memory.patternName
import io.miro.shah.feature.today.isArabicUi
import io.miro.shah.feature.today.timeClassLabel
import io.miro.shah.feature.today.tr
import io.miro.shah.feature.today.trPlural
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow

private data class MilestonePage(val snapshot: MilestoneSnapshot, val titles: Map<MilestoneKey, LText>)

@Composable
internal fun MilestonesSection(repository: MilestoneRepository, courses: CourseRepository) {
    var retry by remember { mutableIntStateOf(0) }
    var showAll by remember { mutableStateOf(false) }
    var celebration by remember { mutableStateOf(emptyList<EarnedMilestone>()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val result by produceState<Result<MilestonePage>?>(null, repository, courses, retry, lifecycle) {
        value = null
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            flow {
                val catalog = courses.catalog()
                val courseGroups = curriculum(catalog)
                val titles = courseGroups.associate { (group, title) -> group.key to title }
                repository.observe(courseGroups.map { it.first }).collect { snapshot ->
                    val unseen = snapshot.earned.filterNot { it.celebrated }.mapTo(hashSetOf()) { it.key }
                    val claimed = if (unseen.isEmpty()) emptyList() else repository.claimCelebration(unseen)
                    celebration = celebration.filter { row -> snapshot.earned.any { it.key == row.key } } + claimed
                    emit(MilestonePage(snapshot, titles))
                }
            }.catch { value = Result.failure(it) }.collect { value = Result.success(it) }
        }
    }

    val page = result?.getOrNull()
    if (page != null && celebration.isNotEmpty()) {
        ShahCard(Modifier.fillMaxWidth()) {
            Text(tr(R.string.milestone_celebration), style = ShahTheme.type.titleSmall)
            celebration.take(3).forEach { Text(milestoneName(it.key, page.titles)) }
            if (celebration.size > 3) Text(tr(R.string.milestone_more_below))
            ShahButton(tr(R.string.milestone_dismiss), { celebration = emptyList() }, variant = ButtonVariant.Ghost)
        }
    }
    ShahCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
            Text(tr(R.string.milestone_title), style = ShahTheme.type.titleSmall)
            when {
                result == null -> Text(tr(R.string.milestone_loading))
                page == null -> {
                    Text(tr(R.string.milestone_error))
                    ShahButton(tr(R.string.progress_retry), { retry++ }, variant = ButtonVariant.Ghost)
                }
                else -> {
                    Text(tr(R.string.milestone_earned), style = ShahTheme.type.titleSmall)
                    if (page.snapshot.earned.isEmpty()) Text(tr(R.string.milestone_empty))
                    val earned = page.snapshot.earned.let { if (showAll) it else it.take(3) }
                    earned.forEach { Text(milestoneName(it.key, page.titles)) }
                    if (page.snapshot.earned.size > 3) {
                        val label = if (showAll) R.string.milestone_show_less else R.string.milestone_show_all
                        ShahButton(tr(label), { showAll = !showAll }, variant = ButtonVariant.Ghost)
                    }
                    if (page.snapshot.next.isNotEmpty()) {
                        Text(tr(R.string.milestone_next), style = ShahTheme.type.titleSmall)
                        page.snapshot.next.forEach {
                            Column {
                                Text(milestoneName(it.key, page.titles))
                                Text(milestoneProgress(it), style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun curriculum(catalog: Catalog): List<Pair<MilestoneCurriculum, LText>> = buildList {
    for (stage in catalog.map.stages + listOfNotNull(catalog.map.openingLibrary)) {
        for (course in stage.courses) {
            val ids = course.lessons.map { it.id }.toSet()
            if (ids.isNotEmpty() && ids.all { catalog.lesson(it) != null }) {
                add(MilestoneCurriculum(MilestoneKey(MilestoneKind.COURSE, course.id), ids) to course.title)
            }
        }
        if (stage == catalog.map.openingLibrary) continue
        val ids = stage.courses.flatMap { it.lessons }.map { it.id }.toSet()
        if (ids.isNotEmpty() && ids.all { catalog.lesson(it) != null }) {
            add(MilestoneCurriculum(MilestoneKey(MilestoneKind.STAGE, stage.id), ids) to stage.title)
        }
    }
}

@Composable
private fun milestoneName(key: MilestoneKey, titles: Map<MilestoneKey, LText>): String = when (key.kind) {
    MilestoneKind.NEMESIS -> tr(R.string.milestone_nemesis, patternName(key.subject))
    MilestoneKind.CLEAN_GAMES -> tr(R.string.milestone_clean)
    MilestoneKind.ACCURACY -> tr(R.string.milestone_accuracy, formatPercent(key.target))
    MilestoneKind.PUZZLE_RATING -> tr(R.string.milestone_puzzle_rating, key.target)
    MilestoneKind.CHESSCOM_RATING -> tr(R.string.milestone_chess_rating, timeClassLabel(key.subject), key.target)
    MilestoneKind.COURSE -> tr(R.string.milestone_course, titles[key]?.get(isArabicUi()) ?: key.subject)
    MilestoneKind.STAGE -> tr(R.string.milestone_stage, titles[key]?.get(isArabicUi()) ?: key.subject)
}

@Composable
private fun milestoneProgress(target: MilestoneTarget): String {
    val current = target.current ?: return tr(when (target.key.kind) {
        MilestoneKind.ACCURACY -> R.string.milestone_no_accuracy
        MilestoneKind.PUZZLE_RATING -> R.string.milestone_no_puzzle_rating
        else -> R.string.milestone_no_chess_rating
    })
    return when (target.key.kind) {
        MilestoneKind.CLEAN_GAMES -> tr(if (current > 0.0) R.string.milestone_clean_progress else R.string.milestone_no_clean_games)
        MilestoneKind.ACCURACY -> tr(R.string.milestone_best_accuracy, formatPercent(current, decimals = 2))
        MilestoneKind.PUZZLE_RATING, MilestoneKind.CHESSCOM_RATING -> tr(R.string.milestone_current_rating, current.toInt())
        MilestoneKind.NEMESIS -> trPlural(R.plurals.milestone_seals, current.toInt(), current.toInt(), target.total)
        MilestoneKind.COURSE, MilestoneKind.STAGE -> trPlural(R.plurals.milestone_lessons, current.toInt(), current.toInt(), target.total)
    }
}

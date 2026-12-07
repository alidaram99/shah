package io.miro.shah.feature.learn

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.R
import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.course.DesignedItem
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.ButtonSize
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.feature.games.opponentName
import io.miro.shah.feature.progress.SkillStrings
import io.miro.shah.core.data.profile.SkillKey
import io.miro.shah.core.data.profile.SkillKind
import io.miro.shah.feature.today.themeName

@Composable
internal fun PersonalCourseCard(
    vm: PersonalCourseViewModel,
    coachSettings: CoachSettings,
    open: (CourseItem) -> Unit,
    openCoachSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val course by vm.course.collectAsStateWithLifecycle()
    val failed by vm.failed.collectAsStateWithLifecycle()
    val designing by vm.designing.collectAsStateWithLifecycle()
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
        Text(tr(R.string.personal_course_title), Modifier.semantics { heading() }, color = ShahTheme.colors.textPrimary, style = ShahTheme.type.title)
        if (failed) {
            CourseCopy(tr(R.string.personal_course_failed))
            ShahButton(tr(R.string.personal_course_retry), vm::retry, size = ButtonSize.Small, variant = ButtonVariant.Secondary)
        }
        val ready = course
        if (ready == null) {
            if (!failed) CourseCopy(tr(R.string.personal_course_loading))
            return@Column
        }
        if (ready.design != null) {
            CourseCopy(tr(R.string.personal_course_ai_goal, ready.design.goal))
        } else {
            CourseCopy(tr(if (ready.plan.starter) R.string.personal_course_starter else R.string.personal_course_intro))
            if (!vm.isAiConfigured(coachSettings)) {
                CourseCopy(tr(R.string.personal_course_ai_key_note))
                ShahButton(tr(R.string.personal_course_ai_settings), openCoachSettings, size = ButtonSize.Small, variant = ButtonVariant.Secondary)
            } else {
                CourseCopy(tr(R.string.personal_course_ai_cost, vm.approximateCost(coachSettings)))
                ShahButton(tr(if (designing == CourseDesignState.LOADING) R.string.personal_course_ai_loading else R.string.personal_course_ai_design),
                    vm::design, size = ButtonSize.Small, enabled = designing != CourseDesignState.LOADING)
            }
        }
        if (designing == CourseDesignState.FALLBACK) CourseCopy(tr(R.string.personal_course_ai_fallback))
        CourseCopy(tr(R.string.personal_course_progress, ready.plan.items.count { it.key in ready.done }, ready.plan.items.size))
        ShahButton(tr(if (expanded) R.string.personal_course_hide else R.string.personal_course_show),
            { expanded = !expanded }, size = ButtonSize.Small, variant = ButtonVariant.Secondary)
        ready.next?.takeIf { expanded || it.key in ready.started || ready.plan.items.any { item -> item.key in ready.done } }?.let { item ->
            ShahButton(tr(R.string.personal_course_continue), { vm.open(item, open) }, size = ButtonSize.Small)
        }
        if (expanded) {
            var puzzleNumber = 0
            val designedItems = ready.design?.chapters.orEmpty().flatMap { it.items }.associateBy { it.candidateId }
            ready.plan.items.forEach { item ->
                val number = if (item.kind == CourseItemKind.PUZZLE) ++puzzleNumber else 0
                ShahCard(Modifier.fillMaxWidth(), onClick = { vm.open(item, open) }) {
                    val arabic = LocalContext.current.resources.configuration.locales[0].language == "ar"
                    val title = when (item.kind) {
                        CourseItemKind.LESSON -> item.title?.get(arabic) ?: tr(R.string.personal_course_lesson)
                        CourseItemKind.MOMENT -> tr(R.string.personal_course_moment, requireNotNull(item.moveNumber))
                        CourseItemKind.PUZZLE -> tr(R.string.personal_course_puzzle, themeName(requireNotNull(item.theme)), number)
                    }
                    Text(title, color = ShahTheme.colors.textPrimary, style = ShahTheme.type.titleSmall)
                    val candidateId = when (item.kind) {
                        CourseItemKind.LESSON -> "lesson:${item.ref}"
                        CourseItemKind.MOMENT -> "moment:${item.ref}:${item.ply}"
                        CourseItemKind.PUZZLE -> "puzzle:${item.ref}"
                    }
                    val designed = designedItems[candidateId]
                    if (designed != null) {
                        CourseCopy(designed.why)
                        CourseCopy(tr(R.string.personal_course_ai_watch, designed.watchFor))
                        CourseCopy(tr(R.string.personal_course_ai_mastery, designed.masteryCheck))
                    } else {
                        val reason = courseReason(item, ready.plan.starter)
                        val action = when (item.kind) {
                            CourseItemKind.LESSON -> tr(R.string.personal_course_action_lesson)
                            CourseItemKind.PUZZLE -> tr(R.string.personal_course_action_puzzle)
                            CourseItemKind.MOMENT -> ""
                        }
                        CourseCopy(if (item.key in ready.alternate) "$action $reason" else reason)
                    }
                    when (item.key) {
                        in ready.done -> CourseCopy(tr(R.string.personal_course_done))
                        in ready.started -> CourseCopy(tr(R.string.personal_course_started))
                    }
                }
            }
        }
    }
}

@Composable private fun CourseCopy(text: String) = Text(text, color = ShahTheme.colors.textSecondary, style = ShahTheme.type.bodySmall)

@Composable
private fun courseReason(item: CourseItem, starter: Boolean): String = when (item.kind) {
    CourseItemKind.LESSON -> when {
        item.skillSamples != null -> {
            val name = item.track?.let { SkillStrings(LocalContext.current).name(SkillKey(SkillKind.TRACK, it)) } ?: themeName(requireNotNull(item.theme))
            tr(R.string.personal_course_reason_skill, name, item.skillSamples)
        }
        item.games != null && item.theme != null -> tr(R.string.personal_course_reason_pattern, themeName(item.theme), item.games)
        item.rating != null -> tr(R.string.personal_course_reason_level, item.rating)
        starter -> tr(R.string.personal_course_reason_base)
        else -> tr(R.string.personal_course_reason_foundation)
    }
    CourseItemKind.MOMENT -> item.opponent?.let { tr(R.string.personal_course_reason_opponent, opponentName(it)) } ?: tr(R.string.personal_course_reason_game)
    CourseItemKind.PUZZLE -> tr(R.string.personal_course_reason_puzzle, themeName(requireNotNull(item.theme)))
}

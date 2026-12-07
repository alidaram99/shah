package io.miro.shah.feature.learn

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.R
import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.course.DesignedItem
import io.miro.shah.core.coach.course.CourseDesignProblem
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.llm.LlmErrorText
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
    open: (CourseItem, Boolean) -> Unit,
    openCoachSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val course by vm.course.collectAsStateWithLifecycle()
    val failed by vm.failed.collectAsStateWithLifecycle()
    val designing by vm.designing.collectAsStateWithLifecycle()
    val problem by vm.designProblem.collectAsStateWithLifecycle()
    val quote by vm.designQuote.collectAsStateWithLifecycle()
    val fake by vm.debugClient.collectAsStateWithLifecycle()
    val arabic = LocalConfiguration.current.locales[0].language == "ar"
    val language = if (arabic) CoachLanguage.AR else CoachLanguage.EN
    val config = remember(coachSettings, language, fake) {
        vm.designSettings(coachSettings.copy(language = language), fake)
    }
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
        LaunchedEffect(config, ready.plan.target, ready.plan.theme, ready.done, ready.started) {
            vm.prepare(ready, config)
        }
        val design = ready.design
        LaunchedEffect(design) {
            if (design != null) expanded = true
        }
        val localized = design?.writtenLanguage == language
        if (design != null && localized) {
            CourseCopy(tr(R.string.personal_course_ai_goal, design.goal))
        } else if (design != null) {
            CourseCopy(tr(R.string.personal_course_ai_language_changed))
        } else {
            CourseCopy(tr(if (ready.plan.starter) R.string.personal_course_starter else R.string.personal_course_intro))
        }
        if (config == null) {
            CourseCopy(tr(R.string.personal_course_ai_key_note))
            ShahButton(tr(R.string.personal_course_ai_settings), openCoachSettings, size = ButtonSize.Small, variant = ButtonVariant.Secondary)
        } else {
            val prepared = quote?.takeIf { it.request.settings == config }
            if (prepared != null) CourseCopy(tr(R.string.personal_course_ai_cost,
                LlmErrorText.ltr(prepared.firstCall), LlmErrorText.ltr(prepared.withRepair)))
            val action = when {
                designing -> R.string.personal_course_ai_loading
                prepared == null && problem == null -> R.string.personal_course_ai_preparing
                design != null -> R.string.personal_course_ai_redesign
                else -> R.string.personal_course_ai_design
            }
            ShahButton(tr(action), {
                if (prepared != null) vm.design(prepared) else vm.retryPreparation(ready, config)
            }, size = ButtonSize.Small, enabled = !designing && (prepared != null || problem != null))
        }
        problem?.let {
            CourseCopy(tr(when (it) {
                CourseDesignProblem.AUTH -> R.string.personal_course_ai_auth
                CourseDesignProblem.NETWORK -> R.string.personal_course_ai_network
                CourseDesignProblem.TIMEOUT -> R.string.personal_course_ai_timeout
                CourseDesignProblem.TRUNCATED -> R.string.personal_course_ai_truncated
                CourseDesignProblem.REJECTED -> R.string.personal_course_ai_rejected
                CourseDesignProblem.PROVIDER -> R.string.personal_course_ai_provider
                CourseDesignProblem.SPENDING_LIMIT -> R.string.personal_course_ai_spending
            }))
        }
        CourseCopy(tr(R.string.personal_course_progress, ready.plan.items.count { it.key in ready.done }, ready.total))
        ShahButton(tr(if (expanded) R.string.personal_course_hide else R.string.personal_course_show),
            { expanded = !expanded }, size = ButtonSize.Small, variant = ButtonVariant.Secondary)
        val navigate: (CourseItem) -> Unit = { open(it, design != null) }
        ready.next?.takeIf { expanded || it.key in ready.started || ready.plan.items.any { item -> item.key in ready.done } }?.let { item ->
            ShahButton(tr(R.string.personal_course_continue), { vm.open(item, navigate) }, size = ButtonSize.Small)
        }
        if (expanded) {
            var puzzleNumber = 0
            val items = ready.plan.items.associateBy { it.candidateId }
            if (design != null) {
                design.chapters.forEach { chapter ->
                    if (localized) Text(chapter.title, Modifier.semantics { heading() },
                        color = ShahTheme.colors.textPrimary, style = ShahTheme.type.titleSmall)
                    chapter.items.forEach { guidance ->
                        items[guidance.candidateId]?.let { item ->
                            if (item.kind == CourseItemKind.PUZZLE) puzzleNumber++
                            CourseItemCard(item, guidance.takeIf { localized }, ready, arabic, puzzleNumber) { vm.open(item, navigate) }
                        }
                    }
                }
            } else {
                ready.plan.items.forEach { item ->
                    if (item.kind == CourseItemKind.PUZZLE) puzzleNumber++
                    CourseItemCard(item, null, ready, arabic, puzzleNumber) { vm.open(item, navigate) }
                }
            }
        }
    }
}

@Composable
private fun CourseItemCard(
    item: CourseItem, guidance: DesignedItem?, course: PersonalCourse, arabic: Boolean, number: Int, onOpen: () -> Unit,
) {
    val unavailable = item.key in course.unavailable
    ShahCard(Modifier.fillMaxWidth(), onClick = onOpen.takeUnless { unavailable }) {
        val title = when (item.kind) {
            CourseItemKind.LESSON -> item.title?.get(arabic) ?: tr(R.string.personal_course_lesson)
            CourseItemKind.MOMENT -> item.moveNumber?.let { tr(R.string.personal_course_moment, it) }
                ?: tr(R.string.personal_course_reason_game)
            CourseItemKind.PUZZLE -> item.theme?.let { tr(R.string.personal_course_puzzle, themeName(it), number) }
                ?: tr(R.string.personal_course_candidate_puzzle, "")
        }
        Text(title, color = ShahTheme.colors.textPrimary, style = ShahTheme.type.titleSmall)
        if (guidance != null) {
            CourseCopy(guidance.why)
            CourseCopy(tr(R.string.personal_course_ai_watch, guidance.watchFor))
            CourseCopy(tr(R.string.personal_course_ai_mastery, guidance.masteryCheck))
        } else if (course.design == null) {
            CourseCopy(courseReason(item, course.plan.starter))
        }
        if (unavailable) CourseCopy(tr(R.string.personal_course_unavailable))
        when (item.key) {
            in course.done -> CourseCopy(tr(R.string.personal_course_done))
            in course.started -> if (!unavailable) CourseCopy(tr(R.string.personal_course_started))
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

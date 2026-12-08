package io.miro.shah.feature.learn

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.R
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.course.CourseDesignProblem
import io.miro.shah.core.coach.course.DesignedItem
import io.miro.shah.core.coach.llm.LlmErrorText
import io.miro.shah.core.data.profile.SkillKey
import io.miro.shah.core.data.profile.SkillKind
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.ButtonSize
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.CardStyle
import io.miro.shah.core.designsystem.components.EmptyState
import io.miro.shah.core.designsystem.components.ErrorState
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.core.designsystem.components.ShahTopBar
import io.miro.shah.core.designsystem.components.SkeletonCard
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.feature.games.opponentName
import io.miro.shah.feature.progress.SkillStrings
import io.miro.shah.feature.today.isArabicUi
import io.miro.shah.feature.today.themeName

@Composable
internal fun PersonalCourseScreen(
    vm: PersonalCourseViewModel,
    coachSettings: CoachSettings,
    historyNumber: Int? = null,
    back: () -> Unit,
    open: (CourseItem, Int, Boolean) -> Unit,
    openHistory: (Int) -> Unit,
    openCoachSettings: () -> Unit,
) {
    val library by vm.library.collectAsStateWithLifecycle()
    val failed by vm.failed.collectAsStateWithLifecycle()
    val course = if (historyNumber == null) library?.active else library?.history?.firstOrNull { it.number == historyNumber }
    val arabic = isArabicUi()
    val language = if (arabic) CoachLanguage.AR else CoachLanguage.EN
    var showHistory by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(ShahTheme.colors.bg)) {
        ShahTopBar(tr(if (historyNumber == null) R.string.learn_nadeem_title else R.string.personal_course_history), onBack = back)
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = ShahSpace.lg),
            verticalArrangement = Arrangement.spacedBy(ShahSpace.sm),
        ) {
            if (failed) item {
                ErrorState(tr(R.string.personal_course_failed), tr(R.string.learn_error_body), vm::retry)
            }
            if (course == null) {
                if (!failed) item {
                    if (library == null) SkeletonCard(Modifier.fillMaxWidth())
                    else EmptyState(ShahIcons.Ladder, tr(R.string.personal_course_empty), tr(R.string.personal_course_empty_body))
                }
                return@LazyColumn
            }
            val design = course.design?.takeIf { it.writtenLanguage == language }
            item {
                ShahCard(Modifier.fillMaxWidth(), style = CardStyle.Hero) {
                    Heading(tr(R.string.personal_course_edition, course.number))
                    CourseCopy(tr(R.string.personal_course_level, course.level))
                    CourseCopy(tr(R.string.personal_course_progress_percent, course.completedCount, course.total, course.percent))
                    LinearProgressIndicator(
                        progress = { course.percent / 100f }, modifier = Modifier.fillMaxWidth().height(6.dp),
                        color = ShahTheme.colors.primary, trackColor = ShahTheme.colors.progressTrack,
                        gapSize = 0.dp, drawStopIndicator = {},
                    )
                    if (course.complete) {
                        Text(tr(R.string.personal_course_finished), style = ShahTheme.type.label, color = ShahTheme.colors.success)
                    }
                    if (design != null) CourseCopy(design.goal)
                    else if (course.design != null) CourseCopy(tr(R.string.personal_course_ai_language_changed))
                    else CourseCopy(tr(R.string.personal_course_focus_title, themeName(course.plan.theme)))
                    course.next?.let { item ->
                        val step = course.completedStages(item) + 1
                        val number = course.plan.items.indexOf(item) + 1
                        Text(tr(R.string.personal_course_where, number, step), style = ShahTheme.type.label, color = ShahTheme.colors.primary)
                        ShahButton(tr(R.string.personal_course_continue), {
                            vm.open(course, item) { opened, replay -> open(opened, course.number, replay) }
                        }, fullWidth = true)
                    }
                }
            }
            if (!course.archived && course.complete) item {
                DesignControls(vm, course, coachSettings, language, openCoachSettings)
            }
            val history = library?.history.orEmpty()
            if (!course.archived && history.isNotEmpty()) {
                item {
                    ShahButton(tr(R.string.personal_course_history), { showHistory = !showHistory },
                        variant = ButtonVariant.Secondary, fullWidth = true)
                }
                if (showHistory) history.forEach { past ->
                    item("history-${past.number}") {
                        LearnSectionCard(
                            ShahIcons.Replay, tr(R.string.personal_course_edition, past.number),
                            tr(R.string.personal_course_level, past.level),
                            tr(R.string.personal_course_progress_percent, past.completedCount, past.total, past.percent),
                        ) { openHistory(past.number) }
                    }
                }
            }
            if (course.total == 0) item {
                EmptyState(ShahIcons.Ladder, tr(R.string.personal_course_empty), tr(R.string.personal_course_empty_body))
            }
            val guidance = design?.chapters.orEmpty().flatMap { chapter -> chapter.items }.associateBy { it.candidateId }
            val chapters = design?.chapters.orEmpty().associate { it.items.firstOrNull()?.candidateId to it.title }
            course.plan.items.forEachIndexed { index, lesson ->
                chapters[lesson.candidateId]?.let { title -> item("chapter-${lesson.key}") { Heading(title) } }
                item("${course.number}-${lesson.key}") {
                    LadderLesson(lesson, index + 1, guidance[lesson.candidateId], course, arabic) {
                        vm.open(course, lesson) { opened, replay -> open(opened, course.number, replay) }
                    }
                }
            }
            if (!course.archived && !course.complete) item {
                DesignControls(vm, course, coachSettings, language, openCoachSettings)
            }
        }
    }
}

@Composable
private fun DesignControls(
    vm: PersonalCourseViewModel, course: PersonalCourse, settings: CoachSettings,
    language: CoachLanguage, openSettings: () -> Unit,
) {
    val fake by vm.debugClient.collectAsStateWithLifecycle()
    val quote by vm.designQuote.collectAsStateWithLifecycle()
    val designing by vm.designing.collectAsStateWithLifecycle()
    val problem by vm.designProblem.collectAsStateWithLifecycle()
    val noMaterial by vm.noMaterial.collectAsStateWithLifecycle()
    val config = remember(settings, language, fake) { vm.designSettings(settings.copy(language = language), fake) }
    LaunchedEffect(course.number, course.level, course.complete, course.plan, course.design, course.done, config) {
        vm.prepare(course, config)
    }
    val prepared = quote?.takeIf { it.base.number == course.number && it.base.plan == course.plan && it.base.design == course.design &&
        it.base.complete == course.complete && it.request.settings == config }
    ShahCard(Modifier.fillMaxWidth()) {
        if (course.complete) Heading(tr(R.string.personal_course_next_title))
        if (noMaterial && course.complete) CourseCopy(tr(R.string.personal_course_no_harder))
        if (config != null) {
            if (prepared != null) CourseCopy(tr(R.string.personal_course_ai_cost,
                LlmErrorText.ltr(prepared.firstCall), LlmErrorText.ltr(prepared.withRepair)))
            if (course.complete && prepared == null && problem == null && !noMaterial && !designing) {
                CourseCopy(tr(R.string.personal_course_ai_preparing))
            }
            val action = when {
                designing -> R.string.personal_course_ai_loading
                course.complete -> R.string.personal_course_design_next
                prepared == null && problem == null -> R.string.personal_course_ai_preparing
                course.design != null -> R.string.personal_course_ai_redesign
                else -> R.string.personal_course_ai_design
            }
            ShahButton(tr(action), {
                if (prepared != null) vm.design(prepared) else vm.retryPreparation(course, config)
            }, enabled = !designing && (prepared != null || problem != null || noMaterial), fullWidth = true)
            if (course.complete && problem != null) ShahButton(
                tr(R.string.personal_course_continue_offline), { vm.nextByRules(course) },
                enabled = !designing, fullWidth = true, variant = ButtonVariant.Secondary,
            )
        } else if (course.complete) {
            ShahButton(tr(if (designing) R.string.personal_course_ai_loading else R.string.personal_course_design_next),
                { vm.nextByRules(course) }, enabled = !designing, fullWidth = true)
        } else {
            CourseCopy(tr(R.string.personal_course_ai_key_note))
            ShahButton(tr(R.string.personal_course_ai_settings), openSettings,
                size = ButtonSize.Small, variant = ButtonVariant.Secondary)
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
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun LadderLesson(
    item: CourseItem, number: Int, guidance: DesignedItem?, course: PersonalCourse, arabic: Boolean, open: () -> Unit,
) {
    val state = course.state(item)
    val current = state == CourseItemState.CURRENT
    val done = state == CourseItemState.DONE
    var expanded by rememberSaveable { mutableStateOf(current) }
    val steps = course.stages[item.key].orEmpty()
    val completed = course.completedStages(item)
    val color = when (state) {
        CourseItemState.DONE -> ShahTheme.colors.success
        CourseItemState.CURRENT -> ShahTheme.colors.primary
        else -> ShahTheme.colors.textSecondary
    }
    ShahCard(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).background(color.copy(alpha = 0.12f), CircleShape), contentAlignment = Alignment.Center) {
                Text(tr(R.string.personal_course_number, number), color = color, style = ShahTheme.type.label)
            }
            Column(Modifier.weight(1f)) {
                Text(itemTitle(item, arabic), color = ShahTheme.colors.textPrimary, style = ShahTheme.type.titleSmall)
                val status = tr(when (state) {
                    CourseItemState.DONE -> R.string.personal_course_done
                    CourseItemState.CURRENT -> R.string.personal_course_you_are_here
                    CourseItemState.UPCOMING -> R.string.personal_course_locked
                    CourseItemState.UNAVAILABLE -> R.string.personal_course_unavailable
                })
                Text(if (steps.isEmpty()) status else tr(R.string.personal_course_row_status, status, completed, steps.size),
                    color = color, style = ShahTheme.type.labelSmall)
            }
            Icon(when (state) {
                CourseItemState.DONE -> ShahIcons.CheckCircle
                CourseItemState.CURRENT -> ShahIcons.Target
                CourseItemState.UPCOMING -> ShahIcons.SmallDot
                CourseItemState.UNAVAILABLE -> ShahIcons.Warning
            }, contentDescription = null, tint = color)
        }
        if (steps.isNotEmpty()) {
            if (expanded) {
                steps.forEachIndexed { index, stage ->
                    Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                        val stageIcon = when {
                            index < completed -> ShahIcons.Check
                            current && index == completed -> ShahIcons.Target
                            else -> ShahIcons.SmallDot
                        }
                        val stageColor = when {
                            index < completed -> ShahTheme.colors.success
                            current && index == completed -> ShahTheme.colors.primary
                            else -> ShahTheme.colors.textSecondary
                        }
                        Icon(stageIcon, contentDescription = null, modifier = Modifier.size(16.dp), tint = stageColor)
                        Text(tr(R.string.personal_course_stage_number, index + 1, tr(stageLabel(stage))), color = stageColor,
                            style = ShahTheme.type.bodySmall)
                    }
                }
                if (guidance != null) {
                    CourseCopy(guidance.why)
                    CourseCopy(tr(R.string.personal_course_ai_watch, guidance.watchFor))
                    CourseCopy(tr(R.string.personal_course_ai_mastery, guidance.masteryCheck))
                } else if (course.design == null) CourseCopy(courseReason(item, course.plan.starter))
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
                if (state != CourseItemState.UNAVAILABLE) ShahButton(tr(courseItemActionLabel(item.kind, done)),
                    open, size = ButtonSize.Small, variant = if (current) ButtonVariant.Secondary else ButtonVariant.Ghost)
                ShahButton(tr(if (expanded) R.string.personal_course_hide_stages else R.string.personal_course_show_stages),
                    { expanded = !expanded }, size = ButtonSize.Small, variant = ButtonVariant.Ghost)
            }
        }
    }
}
internal fun courseItemActionLabel(kind: CourseItemKind, done: Boolean): Int = when {
    done -> R.string.personal_course_replay
    kind == CourseItemKind.LESSON -> R.string.personal_course_open_lesson
    kind == CourseItemKind.PUZZLE -> R.string.personal_course_open_puzzle
    else -> R.string.personal_course_open_moment
}

@Composable
private fun itemTitle(item: CourseItem, arabic: Boolean): String = when (item.kind) {
    CourseItemKind.LESSON -> item.title?.get(arabic) ?: tr(R.string.personal_course_lesson)
    CourseItemKind.MOMENT -> item.moveNumber?.let { tr(R.string.personal_course_moment, it) } ?: tr(R.string.personal_course_reason_game)
    CourseItemKind.PUZZLE -> item.theme?.takeIf { it.isNotBlank() }?.let { tr(R.string.personal_course_candidate_puzzle, themeName(it)) }
        ?: tr(R.string.puzzle_title)
}

private fun stageLabel(stage: String): Int = when (stage) {
    StepType.CONCEPT -> R.string.personal_course_stage_concept
    StepType.CHOOSE -> R.string.personal_course_stage_choose
    StepType.TAP_SQUARES -> R.string.personal_course_stage_squares
    StepType.SELECT_MOVES -> R.string.personal_course_stage_moves
    StepType.SAFE_OR_NOT -> R.string.personal_course_stage_safety
    StepType.FIND_PLAN -> R.string.personal_course_stage_plan
    StepType.PLAYOUT -> R.string.personal_course_stage_playout
    StepType.GUESS_MOVE -> R.string.personal_course_stage_guess
    StepType.VISUALISE -> R.string.personal_course_stage_visualise
    CourseStage.OWN_POSITION -> R.string.personal_course_stage_own
    CourseStage.PUZZLE -> R.string.personal_course_stage_puzzle
    else -> R.string.personal_course_stage_move
}

@Composable
private fun Heading(text: String) = Text(text, Modifier.semantics { heading() },
    color = ShahTheme.colors.textPrimary, style = ShahTheme.type.titleSmall)

@Composable
private fun CourseCopy(text: String) = Text(text, color = ShahTheme.colors.textSecondary, style = ShahTheme.type.bodySmall)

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
    CourseItemKind.PUZZLE -> item.theme?.let { tr(R.string.personal_course_reason_puzzle, themeName(it)) } ?: tr(R.string.personal_course_stage_puzzle)
}

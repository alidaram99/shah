package io.miro.shah.feature.learn

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.feature.anyColourProvider
import io.miro.shah.R
import io.miro.shah.feature.today.ArrowType
import io.miro.shah.feature.today.ArrowUi
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.Squares
import io.miro.shah.core.designsystem.ArrowKind
import io.miro.shah.core.designsystem.ShahHaptic
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahShape
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.coach.agent.CoachAttachment
import io.miro.shah.feature.coach.InlineCoach
import io.miro.shah.feature.coach.InlineLine
import io.miro.shah.feature.coach.InlineLines
import io.miro.shah.feature.review.ExplanationRows
import io.miro.shah.feature.review.shortRepeatsRow
import io.miro.shah.core.designsystem.components.coachText
import io.miro.shah.core.coach.coachmode.MoveContext
import io.miro.shah.core.designsystem.MoveQuality
import io.miro.shah.core.designsystem.board.ArrowLegend
import io.miro.shah.core.designsystem.board.BoardBadge
import io.miro.shah.core.designsystem.components.BoardWithEvalBar
import io.miro.shah.core.designsystem.components.Evaluation
import io.miro.shah.core.designsystem.components.shortLabel
import io.miro.shah.core.designsystem.components.VariationMoveItem
import io.miro.shah.core.designsystem.components.VariationMoveList
import io.miro.shah.core.designsystem.label
import io.miro.shah.core.designsystem.nameRes
import io.miro.shah.core.designsystem.board.BoardCircle
import io.miro.shah.core.designsystem.board.BoardInteraction
import io.miro.shah.core.designsystem.board.BoardPosition
import io.miro.shah.core.designsystem.board.ChessBoard
import io.miro.shah.core.designsystem.board.MoveInputSheet
import io.miro.shah.core.designsystem.board.rememberChessBoardState
import io.miro.shah.core.designsystem.components.ButtonSize
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.EmptyState
import io.miro.shah.core.designsystem.components.ErrorState
import io.miro.shah.core.designsystem.components.NadeemAvatar
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahTopBar
import io.miro.shah.core.designsystem.components.SkeletonCard
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.core.designsystem.rememberShahHaptics
import io.miro.shah.core.designsystem.squareLabel
import io.miro.shah.feature.today.BoardUi
import io.miro.shah.feature.today.SyncBoard
import io.miro.shah.feature.today.decorations
import io.miro.shah.feature.today.isArabicUi
import io.miro.shah.feature.today.tr
import io.miro.shah.feature.today.trPlural
import io.miro.shah.feature.explorer.PopulationPanel
import io.miro.shah.feature.explorer.populationArrows
import io.miro.shah.feature.explorer.populationLookup
import io.miro.shah.feature.explorer.rememberPopulationStudy
import kotlin.math.abs
import kotlin.math.roundToInt

/** Full-screen lesson (design-majlis lesson-*): the board is the exercise, Nadeem's card under it. */
@Composable
fun LessonScreen(
    vm: LessonViewModel, onBack: () -> Unit, openLesson: (String) -> Unit,
    nextInCourse: (() -> Unit)? = null,
    saveOpeningLine: @Composable (Int) -> Unit = {},
) {
    val s by vm.state.collectAsStateWithLifecycle()
    val arabic = isArabicUi()
    val haptics = rememberShahHaptics()
    LaunchedEffect(s.stepKey, s.status) {
        val good = s.messages.firstOrNull()?.tone == Tone.GOOD
        if (s.status == StepStatus.DONE && good) haptics.perform(ShahHaptic.Correct)
    }
    Column(Modifier.fillMaxSize().background(ShahTheme.colors.bg)) {
        ShahTopBar(
            s.title.get(arabic),
            onBack = onBack,
            subtitle = if (s.lessonNumber > 0) "${s.courseTitle.get(arabic)} · ${tr(R.string.learn_lesson_of, s.lessonNumber, s.lessonTotal)}" else null,
        )
        val scroll = rememberScrollState()
        // Reset the reading position when switching steps or opening the free board.
        LaunchedEffect(s.stepKey, s.phase, s.explore != null) { scroll.scrollTo(0) }
        // The system back gesture leaves the free board first, not the lesson.
        BackHandler(enabled = s.explore != null && s.guidedLine.isEmpty(), onBack = vm::backToLesson)
        val stepBody: @Composable () -> Unit = {
            val label = "${s.title.get(arabic)} · ${tr(R.string.lesson_step_of, s.stepIndex + 1, s.stepCount)}"
            StepContent(s, vm, arabic, vm.coachAttachment(label)) { saveOpeningLine(s.stepIndex) }
        }
        if (s.phase == LessonPhase.STEP && s.hasBoard) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                // Reserve reading space even when the board would otherwise fill a short window.
                val boardWidth = minOf(maxWidth, maxHeight * 0.65f)
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    key(s.stepKey, s.explore != null) {
                        LessonBoard(s, vm::onMove, vm::onTap, Modifier.widthIn(max = boardWidth)) { boardControls ->
                            Column(
                                Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(bottom = ShahSpace.xl),
                                verticalArrangement = Arrangement.spacedBy(ShahLayout.itemGap),
                            ) {
                                boardControls()
                                if (s.saveError) LessonSaveError()
                                stepBody()
                                if (s.guidedLine.isEmpty()) saveOpeningLine(s.stepIndex)
                            }
                        }
                    }
                }
            }
            return@Column
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll).padding(bottom = ShahSpace.xl),
            verticalArrangement = Arrangement.spacedBy(ShahLayout.itemGap),
        ) {
            val pad = Modifier.padding(horizontal = ShahLayout.screenPadding)
            if (s.saveError) LessonSaveError()
            when (s.phase) {
                LessonPhase.LOADING -> Column(pad, verticalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
                    SkeletonCard(Modifier.fillMaxWidth()); SkeletonCard(Modifier.fillMaxWidth())
                }
                LessonPhase.MISSING -> {
                    EmptyState(ShahIcons.HourglassEmpty, tr(R.string.lesson_missing_title), tr(R.string.lesson_missing_body), pad,
                        actionLabel = tr(R.string.lesson_back_path), onAction = onBack)
                }
                LessonPhase.BROKEN -> {
                    ErrorState(tr(R.string.lesson_broken_title), tr(R.string.lesson_broken_body), vm::load, pad)
                    ShahButton(tr(R.string.lesson_back_path), onBack, pad, variant = ButtonVariant.Ghost, fullWidth = true)
                }
                LessonPhase.STEP -> stepBody()
                LessonPhase.SUMMARY -> SummaryContent(s, vm, onBack, openLesson, arabic, nextInCourse)
            }
        }
    }
}

@Composable
private fun LessonSaveError() {
    Text(tr(R.string.lesson_save_error), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.danger,
        modifier = Modifier.padding(horizontal = ShahLayout.screenPadding))
}

@Composable
private fun StepContent(
    s: LessonUi, vm: LessonViewModel, arabic: Boolean, attachment: CoachAttachment?,
    saveOpeningLine: @Composable () -> Unit,
) {
    val c = ShahTheme.colors
    val pad = Modifier.padding(horizontal = ShahLayout.screenPadding)
    Progress(s)
    s.explore?.let {
        ExplorePanel(s, it, vm, arabic, attachment, saveOpeningLine)
        return
    }

    for (branch in s.branches.values) {
        Column(pad.fillMaxWidth()) {
            LessonBranchMoves(branch, active = false) { vm.reopenBranch(branch, it) }
        }
    }

    Column(
        pad.fillMaxWidth().clip(ShahShape.card).background(c.coachSurface).border(1.dp, c.coachEdge, ShahShape.card).padding(ShahLayout.cardPadding),
        verticalArrangement = Arrangement.spacedBy(ShahSpace.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
            NadeemAvatar(contentDescription = null)
            Column(Modifier.weight(1f)) {
                Text(tr(phaseName(s)), style = ShahTheme.type.titleSmall.copy(fontWeight = FontWeight.Bold), color = c.textPrimary)
                if (s.input == BoardInput.MOVE) {
                    val side = runCatching { Position.fromFen(s.board.fen).sideToMove }.getOrNull()
                    if (side != null) Text(turnText(side, s.orientation), style = ShahTheme.type.bodySmall, color = c.textSecondary)
                }
            }
        }
        StepHeader(s)
        Prompt(s, arabic)
        if (s.messages.isNotEmpty()) {
            Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
                s.messages.forEach { m ->
                    Text(messageText(m, arabic), style = ShahTheme.type.body.copy(fontWeight = if (m.tone == Tone.PLAIN) FontWeight.Normal else FontWeight.SemiBold),
                        color = when (m.tone) { Tone.GOOD -> c.success; Tone.BAD -> c.danger; Tone.PLAIN -> c.textPrimary })
                }
            }
        }
        InlineCoach(attachment, onOpen = { vm.askAboutPosition() })
        s.tried?.let { Tried(it, s.orientation, arabic, hideAnswer = it.wrong && s.status != StepStatus.DONE) }
        if (s.noThreat) Text(tr(R.string.lesson_no_threat), style = ShahTheme.type.bodySmall, color = c.textSecondary)
        Controls(s, vm, arabic)
    }
}

/** "Your move (White)": his colour is "you", the other one is the opponent. */
@Composable
private fun turnText(toMove: Side, you: Side): String =
    tr(if (toMove == you) R.string.lesson_your_move else R.string.lesson_opp_move, stringResource(toMove.nameRes))

/** The class and evaluation of the move he tried, and why it fails when the course file does not say. */
@Composable
private fun Tried(t: TriedUi, you: Side, arabic: Boolean, hideAnswer: Boolean) {
    t.quality?.let {
        MoveVerdictLine(t.san, it, t.evaluation, t.context?.parent?.play(t.uci)?.isCheckmate == true, you)
    }
    LessonExplanation(t.context, arabic, hideAnswer)
}

@Composable
private fun MoveVerdictLine(san: String, quality: MoveQuality, evaluation: Evaluation?, mate: Boolean, you: Side) {
    val parts = listOfNotNull(san, quality.label(), evaluation?.let { evalText(it, mate, you) })
    Text(parts.joinToString(" · "), style = ShahTheme.type.titleSmall.copy(fontWeight = FontWeight.Bold), color = ShahTheme.colors.textPrimary)
}

/** The evaluation from his side of the board. */
@Composable
private fun evalText(e: Evaluation, mate: Boolean, you: Side): String {
    if (mate) return tr(R.string.lesson_eval_checkmate)
    val sign = if (you == Side.WHITE) 1 else -1
    return when (e) {
        is Evaluation.Cp -> tr(R.string.lesson_eval_you, ltrIsolate(Evaluation.Cp(e.centipawns * sign).shortLabel()))
        is Evaluation.Mate -> tr(if (e.moves * sign > 0) R.string.lesson_eval_mate_you else R.string.lesson_eval_mate_opp, abs(e.moves))
    }
}

@Composable
internal fun LessonExplanation(context: MoveContext?, arabic: Boolean, hideAnswer: Boolean = false, showLead: Boolean = true) {
    if (context == null) return
    val explanation = remember(context, arabic, hideAnswer) { lessonExplanation(context, arabic, hideAnswer) }
    if (showLead && !shortRepeatsRow(explanation)) Text(coachText(explanation.short.text, null), style = ShahTheme.type.body, color = ShahTheme.colors.textPrimary,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    ExplanationRows(explanation, null)
    InlineLines(explanation.lines.map { line -> InlineLine(line.title, line.startFen, line.steps.map { it.uci },
        line.steps.map { it.caption }) }, context.you ?: context.mover)
}

/** The free board's card: what happened, where he is in the line, and the way back to the lesson. */
@Composable
private fun ExplorePanel(
    s: LessonUi, x: ExploreUi, vm: LessonViewModel, arabic: Boolean, attachment: CoachAttachment?,
    saveOpeningLine: @Composable () -> Unit,
) {
    val c = ShahTheme.colors
    val position = remember(x.fen) { Position.fromFen(x.fen) }
    val guided = s.guidedLine.isNotEmpty()
    val prefix = x.guidedPrefix(s.guidedLine)
    val onLine = x.cursor == prefix
    Column(
        Modifier.padding(horizontal = ShahLayout.screenPadding).fillMaxWidth().clip(ShahShape.card).background(c.coachSurface)
            .border(1.dp, c.coachEdge, ShahShape.card).padding(ShahLayout.cardPadding),
        verticalArrangement = Arrangement.spacedBy(ShahSpace.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
            NadeemAvatar(contentDescription = null)
            Column(Modifier.weight(1f)) {
                Text(tr(if (guided) R.string.opening_guided_title else R.string.lesson_explore_title), style = ShahTheme.type.titleSmall.copy(fontWeight = FontWeight.Bold), color = c.textPrimary,
                    modifier = Modifier.semantics { heading() })
                Text(
                    if (position.isCheckmate) tr(R.string.lesson_eval_checkmate) else turnText(position.sideToMove, s.orientation),
                    style = ShahTheme.type.bodySmall, color = c.textSecondary,
                )
            }
        }
        if (guided && x.cursor == 0) s.prompt?.let {
            Text(it.get(arabic), style = ShahTheme.type.body, color = c.textPrimary)
        }
        if (!guided && x.cursor == 0) Text(tr(R.string.lesson_explore_body), style = ShahTheme.type.body, color = c.textPrimary)
        x.tried?.let { t ->
            val quality = t.quality
            val mine = Position.fromFen(t.fenBefore).sideToMove == s.orientation
            val san = tr(if (mine) R.string.lesson_x_you else R.string.lesson_x_opp, ltrIsolate(t.san))
            if (quality != null) MoveVerdictLine(san, quality, t.evaluation, Position.fromFen(t.fenAfter).isCheckmate, s.orientation)
            else Text(san, style = ShahTheme.type.titleSmall.copy(fontWeight = FontWeight.Bold), color = c.textPrimary)
            if (t.passed) Text(tr(R.string.lesson_x_passed), style = ShahTheme.type.bodySmall, color = c.textSecondary)
            val note = s.guidedNotes[prefix.toString()].takeIf { guided && onLine }
            note?.let { Text(it.get(arabic), style = ShahTheme.type.body, color = c.textPrimary) }
            if (!guided || note == null) LessonExplanation(t.context, arabic)
        }
        x.current?.takeIf { it.byEngine && Position.fromFen(it.fenBefore).sideToMove != s.orientation }?.let {
            Text(tr(R.string.lesson_their_reply, ltrIsolate(it.san)), style = ShahTheme.type.body, color = c.textPrimary)
        }
        if (x.current?.byEngine != false && x.evaluation != null) {
            Text(evalText(x.evaluation, position.isCheckmate, s.orientation), style = ShahTheme.type.bodySmall, color = c.textSecondary)
        }
        if (guided) {
            if (onLine && prefix == s.guidedLine.size) {
                val action = if (s.stepIndex + 1 < s.stepCount) R.string.lesson_continue else R.string.opening_guided_finish
                ShahButton(tr(action), vm::next)
            } else ShahButton(tr(if (onLine) R.string.opening_guided_next else R.string.lesson_back_lesson), vm::followGuidedLine)
        }
        LessonBranchMoves(x, active = true, vm::exploreGoToNode)
        if (guided) {
            saveOpeningLine()
            if (onLine && s.guidedNotes[prefix.toString()] != null) {
                LessonExplanation(x.tried?.context, arabic, showLead = false)
            }
        }
        InlineCoach(attachment, onOpen = { vm.askAboutPosition() })
        if (x.thinking || (x.judging && x.tried?.context == null)) Text(tr(R.string.lesson_x_thinking), style = ShahTheme.type.bodySmall, color = c.textSecondary)
        if (x.noEngine) Text(tr(R.string.lesson_x_no_engine), style = ShahTheme.type.bodySmall, color = c.danger)
        Buttons {
            if (!guided) ShahButton(tr(R.string.lesson_back_lesson), vm::backToLesson)
            ShahButton(tr(R.string.lesson_x_prev), vm::exploreBack, variant = ButtonVariant.Secondary, enabled = x.cursor > 0)
            ShahButton(tr(R.string.lesson_x_next), vm::exploreForward, variant = ButtonVariant.Secondary, enabled = x.cursor < x.moves.size)
            if (x.cursor > 1) ShahButton(tr(R.string.lesson_x_start), vm::exploreStart, variant = ButtonVariant.Ghost)
            val mine = position.sideToMove == s.orientation
            if (!x.noEngine && position.legalMoves().isNotEmpty()) {
                if (mine && x.bestHidden) ShahButton(tr(R.string.lesson_x_show_best), vm::showMyBest, variant = ButtonVariant.Secondary)
                else ShahButton(tr(if (mine) R.string.lesson_x_my_best else R.string.lesson_x_their_best), vm::explorePlayBest, variant = ButtonVariant.Secondary)
            }
            if (!guided) ShahButton(tr(if (x.autoReply) R.string.lesson_x_auto_on else R.string.lesson_x_auto_off), vm::toggleAutoReply, variant = ButtonVariant.Ghost)
        }
    }
}

private fun plyOfLesson(fen: String): Int {
    val parts = fen.trim().split(Regex("\\s+"))
    val full = parts.getOrNull(5)?.toIntOrNull() ?: 1
    return (full - 1) * 2 + if (parts.getOrNull(1) == "b") 2 else 1
}

private fun phaseName(s: LessonUi): Int = when {
    s.isTest -> R.string.lesson_phase_test
    s.stepType == StepType.CONCEPT -> R.string.lesson_phase_understand
    s.stepType == StepType.VISUALISE || s.stepType == StepType.GUESS_MOVE -> R.string.lesson_phase_see
    s.stepType == StepType.PLAYOUT -> R.string.lesson_phase_play
    else -> R.string.lesson_phase_try
}

@Composable
private fun Progress(s: LessonUi) {
    val c = ShahTheme.colors
    val label = tr(R.string.lesson_step_of, s.stepIndex + 1, s.stepCount)
    val guidedComplete = s.guidedLine.isEmpty() || s.explore?.guidedPrefix(s.guidedLine) == s.guidedLine.size
    Row(
        Modifier.fillMaxWidth().padding(horizontal = ShahLayout.screenPadding).clearAndSetSemantics { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        repeat(s.stepCount) { i ->
            val color = when {
                i < s.stepIndex || (i == s.stepIndex && s.status == StepStatus.DONE && guidedComplete) -> c.success
                i == s.stepIndex -> c.primary
                else -> c.surfaceSunken
            }
            Box(Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(3.dp)).background(color))
        }
    }
}

@Composable
private fun StepHeader(s: LessonUi) {
    val c = ShahTheme.colors
    s.guess?.let { g ->
        Text(tr(R.string.lesson_game_header, ltrIsolate(g.white), ltrIsolate(g.black), g.year ?: ""), style = ShahTheme.type.bodySmall, color = c.textSecondary)
        val line = listOfNotNull(
            if (g.asked > 0) tr(R.string.lesson_game_question, g.asked, g.total) else null,
            if (g.moveLabel.isNotEmpty()) tr(R.string.lesson_game_last, ltrIsolate(g.moveLabel)) else null,
        ).joinToString(" · ")
        if (line.isNotEmpty()) Text(line, style = ShahTheme.type.bodySmall, color = c.textSecondary)
    }
    s.playout?.let { p ->
        Text(tr(when (p.goalType) {
            "mate" -> R.string.lesson_goal_mate
            "draw" -> R.string.lesson_goal_draw
            "promote_keep_win" -> R.string.lesson_goal_promote
            "hold_eval" -> R.string.lesson_goal_hold
            else -> R.string.lesson_goal_clean
        }, p.target), style = ShahTheme.type.body.copy(fontWeight = FontWeight.SemiBold), color = c.textPrimary)
        Text(tr(R.string.lesson_moves_played, p.moves), style = ShahTheme.type.bodySmall, color = c.textSecondary)
    }
    s.safe?.let { Text(tr(R.string.lesson_candidate, it.index + 1, it.total, it.san), style = ShahTheme.type.body.copy(fontWeight = FontWeight.SemiBold), color = c.textPrimary) }
}

@Composable
private fun Prompt(s: LessonUi, arabic: Boolean) {
    val c = ShahTheme.colors
    val text = when {
        s.looking -> tr(R.string.lesson_look)
        s.prompt != null -> s.prompt.get(arabic)
        s.stepType == StepType.FIND_MOVE -> tr(R.string.lesson_prompt_move)
        s.stepType == StepType.SAFE_OR_NOT -> tr(R.string.lesson_prompt_safe)
        s.stepType == StepType.PLAYOUT -> tr(R.string.lesson_prompt_playout)
        else -> null
    }
    // The goal of the lesson introduces its first step.
    // A play-out states its own goal line above.
    if (s.stepIndex == 0 && s.playout == null && (s.status != StepStatus.DONE || s.stepType == StepType.CONCEPT)) {
        Text(s.goal.get(arabic), style = ShahTheme.type.bodySmall, color = c.textSecondary)
    }
    if (text != null) Text(text, style = ShahTheme.type.body, color = c.textPrimary)
    if (s.spoken.isNotEmpty() && s.status != StepStatus.DONE) {
        Text(tr(R.string.lesson_spoken, ltrIsolate(s.spoken.joinToString("   "))), style = ShahTheme.type.titleSmall.copy(fontWeight = FontWeight.Bold), color = c.textPrimary)
    }
}

@Composable
private fun messageText(m: LessonMessage, arabic: Boolean): String = when (m) {
    is LessonMessage.Authored -> Placeholders.fill(m.text.get(arabic), m.sol, m.ref)
    is LessonMessage.Note -> noteText(m)
}

@Composable
private fun noteText(m: LessonMessage.Note): String {
    val theirReply = if (m.san.isEmpty()) "" else " " + tr(R.string.lesson_their_reply, m.san)
    return when (m.kind) {
        NoteKind.CORRECT -> if (m.san.isEmpty()) tr(R.string.lesson_correct) else tr(R.string.lesson_correct_san, m.san)
        NoteKind.ALSO_GOOD -> tr(R.string.lesson_also_good, m.san)
        NoteKind.NOT_IDEA -> tr(R.string.lesson_not_idea, m.san)
        NoteKind.WRONG -> tr(R.string.lesson_wrong, m.san)
        NoteKind.WRONG_REPLY -> tr(R.string.lesson_wrong_reply, m.san.substringBefore('|'), m.san.substringAfter('|'))
        NoteKind.ANSWER_WAS -> tr(R.string.lesson_answer_was, m.san)
        NoteKind.ANSWER_SQUARES -> tr(R.string.lesson_answer_squares, m.san)
        NoteKind.TAP_MISSED -> tr(R.string.lesson_tap_missed, m.count)
        NoteKind.TAP_EXTRA -> tr(R.string.lesson_tap_extra, m.count)
        NoteKind.FOUND_SOME -> tr(R.string.lesson_found_some, m.count, m.total)
        NoteKind.NOT_IN_SET -> tr(R.string.lesson_not_in_set, m.san)
        NoteKind.ALREADY -> tr(R.string.lesson_already, m.san)
        NoteKind.NO_ENGINE -> tr(R.string.lesson_no_engine)
        NoteKind.KEEP_GOING -> tr(R.string.lesson_keep_going)
        NoteKind.PLAN_PLAY -> tr(R.string.lesson_plan_play)
        NoteKind.PLAN_WRONG -> tr(R.string.lesson_plan_wrong)
        NoteKind.PLAN_OTHER_MOVE -> tr(R.string.lesson_plan_other_move, m.san)
        NoteKind.CHOICE_WRONG -> tr(R.string.lesson_choice_wrong)
        NoteKind.SAFE_RIGHT -> tr(R.string.lesson_safe_right, m.san)
        NoteKind.SAFE_WRONG -> tr(R.string.lesson_safe_wrong, m.san)
        NoteKind.GUESS_GAME_MOVE -> tr(R.string.lesson_guess_game, ltrIsolate(m.san.substringAfter('|')))
        NoteKind.GUESS_AS_GOOD -> tr(R.string.lesson_guess_good, m.san.substringBefore('|'), ltrIsolate(m.san.substringAfter('|')))
        NoteKind.GUESS_CLOSE -> tr(R.string.lesson_guess_close, m.san.substringBefore('|'), ltrIsolate(m.san.substringAfter('|')))
        NoteKind.GUESS_OTHER -> tr(R.string.lesson_guess_other, m.san.substringBefore('|'), ltrIsolate(m.san.substringAfter('|')))
        NoteKind.PLAY_MATE -> tr(R.string.lesson_play_mate)
        NoteKind.PLAY_DRAW -> tr(R.string.lesson_play_draw)
        NoteKind.PLAY_PROMOTED -> tr(R.string.lesson_play_promoted)
        NoteKind.PLAY_HELD -> tr(R.string.lesson_play_held)
        NoteKind.PLAY_CLEAN -> tr(R.string.lesson_play_clean)
        NoteKind.PLAY_STALEMATE -> tr(R.string.lesson_play_stalemate)
        NoteKind.PLAY_LOST_RESULT -> tr(R.string.lesson_play_lost) + theirReply
        NoteKind.PLAY_TOO_LONG -> tr(R.string.lesson_play_too_long)
        NoteKind.PLAY_EVAL -> tr(R.string.lesson_play_eval) + theirReply
        NoteKind.PLAY_HANGS -> tr(R.string.lesson_play_hangs) + theirReply
        NoteKind.PLAY_ALLOWS -> tr(R.string.lesson_play_allows) + theirReply
        NoteKind.PLAY_MATED -> tr(R.string.lesson_play_mated)
        NoteKind.PLAY_DRAWN -> tr(R.string.lesson_play_drawn)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Buttons(content: @Composable () -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm), verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
        content()
    }
}

@Composable
private fun Controls(s: LessonUi, vm: LessonViewModel, arabic: Boolean) {
    val done = s.status == StepStatus.DONE
    val busy = s.status == StepStatus.BUSY

    if (s.options.isNotEmpty() && s.input != BoardInput.MOVE) {
        s.options.forEach { o -> Option(o.text.get(arabic), s.chosen == o.id, done && o.correct, enabled = !done && !busy) { vm.choose(o.id) } }
    }
    if (done) {
        ShahButton(tr(if (s.stepIndex + 1 >= s.stepCount) R.string.lesson_finish else R.string.lesson_continue), vm::next, fullWidth = true)
        if (s.hasBoard) Buttons { BoardButtons(s, vm) }
        return
    }
    Buttons {
        when {
            s.status == StepStatus.RETRY && s.stepType != StepType.PLAYOUT -> ShahButton(tr(R.string.lesson_try_again), vm::retry)
            s.stepType == StepType.SAFE_OR_NOT && s.safe != null -> {
                if (!s.safe.answered) {
                    ShahButton(tr(R.string.lesson_safe), { vm.answerSafe(true) }, enabled = !busy)
                    ShahButton(tr(R.string.lesson_unsafe), { vm.answerSafe(false) }, variant = ButtonVariant.Secondary, enabled = !busy)
                } else ShahButton(tr(R.string.lesson_next_candidate), vm::continueItem, enabled = !busy)
            }
            s.looking -> ShahButton(tr(R.string.lesson_hide_now), vm::hide)
            s.stepType == StepType.GUESS_MOVE && s.guess?.waiting == true -> ShahButton(tr(R.string.lesson_game_continue), vm::continueItem, enabled = !busy)
            s.stepType == StepType.PLAYOUT -> {
                val p = s.playout
                if (p != null && p.takebacksLeft > 0 && p.moves > 0) ShahButton(tr(R.string.lesson_takeback, p.takebacksLeft), vm::takeback, enabled = !busy)
                if (p != null && !s.isTest && (p.moves > 0 || p.failed)) ShahButton(tr(R.string.lesson_restart), vm::restartPlayout, variant = ButtonVariant.Secondary, enabled = !busy)
                ShahButton(tr(R.string.lesson_skip), vm::skip, variant = ButtonVariant.Ghost)
            }
            s.input == BoardInput.TAP -> ShahButton(tr(R.string.lesson_check), vm::checkSquares, enabled = s.selected.isNotEmpty())
        }
        if (s.stepType == StepType.VISUALISE && !s.looking) ShahButton(tr(R.string.lesson_look_again), vm::lookAgain, variant = ButtonVariant.Secondary)
        if (s.stepType != StepType.PLAYOUT && !s.looking && s.hintsUsed < s.hintsTotal && s.guess?.waiting != true) {
            ShahButton(tr(R.string.lesson_hint_n, s.hintsUsed + 1, s.hintsTotal), vm::hint, variant = ButtonVariant.Secondary,
                icon = ShahIcons.Hint, enabled = !busy)
        }
        if (s.hasBoard && !s.looking) BoardButtons(s, vm)
        if (s.canReveal && !s.looking) ShahButton(tr(R.string.lesson_show_answer), vm::reveal, variant = ButtonVariant.Ghost, enabled = !busy)
    }
}

/** The free board and the opponent's arrows: always there when the step has a board. */
@Composable
private fun BoardButtons(s: LessonUi, vm: LessonViewModel) {
    ShahButton(tr(R.string.lesson_try_moves), vm::explore, variant = ButtonVariant.Secondary)
    if (!s.hidden) ShahButton(tr(if (s.threatOn) R.string.lesson_their_arrows_off else R.string.lesson_their_arrows), vm::toggleThreat, variant = ButtonVariant.Ghost)
}

@Composable
private fun Option(text: String, chosen: Boolean, correct: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val c = ShahTheme.colors
    val shape = RoundedCornerShape(ShahSpace.md)
    val edge = if (correct) c.success else if (chosen) c.primary else c.outlineStrong
    Box(
        Modifier.fillMaxWidth().clip(shape).background(if (correct) c.successContainer else if (chosen) c.primaryContainer else c.surface)
            .border(1.dp, edge, shape).clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .semantics { selected = chosen }.padding(horizontal = ShahSpace.md, vertical = ShahSpace.md),
    ) {
        Text(text, style = ShahTheme.type.label, color = if (correct) c.onSuccessContainer else if (chosen) c.onPrimaryContainer else c.textPrimary)
    }
}

/**
 * The lesson's board: moves of either colour (tap or drag, plus typed entry), square tapping for quizzes, arrows and
 * marked squares, the hidden-pieces view of the visualisation steps, and the free board with its evaluation bar.
 * It never mirrors in Arabic.
 */
@Composable
private fun LessonBoard(
    s: LessonUi,
    onMove: (String) -> Unit,
    onTap: (Int) -> Unit,
    modifier: Modifier,
    belowBoard: @Composable (@Composable () -> Unit) -> Unit,
) {
    val x = s.explore
    val board = if (x == null) s.board else BoardUi(x.fen, x.lastMoveUci, x.motion, x.version, arrows = x.arrows)
    val hidden = x == null && s.hidden
    val position = remember(board.fen) { Position.fromFen(board.fen) }
    val legal = remember(position) { anyColourProvider(position) }
    val state = rememberChessBoardState(BoardPosition.fromPosition(position), s.orientation)
    var typing by remember { mutableStateOf(false) }
    if (!hidden) SyncBoard(state, board)
    LaunchedEffect(hidden, board.version) { if (hidden) state.setPosition(BoardPosition.Empty) }
    // Typed entry follows the side to move: the step's answer, or either side on the free board.
    val typed = x != null || (s.input == BoardInput.MOVE && s.board.interactive)
    val badge = if (x != null) x.badge else s.badge
    val circles = if (x != null) emptyList() else s.marked.map { BoardCircle(it, ArrowKind.Best) } + s.selected.map { BoardCircle(it, ArrowKind.User) }
    val intended = x?.let { branch ->
        val prefix = branch.guidedPrefix(s.guidedLine)
        s.guidedLine.getOrNull(prefix)?.takeIf { prefix == branch.cursor && position.sideToMove != s.orientation }
    }?.let(Move::parse)
    val shown = if (x != null) {
        if (intended == null) board else board.copy(arrows = board.arrows.filterNot { it.type == ArrowType.OPPONENT } +
            ArrowUi(intended.from, intended.to, ArrowType.OPPONENT))
    } else board.copy(arrows = (board.arrows + s.opponent).distinct())
    val population = rememberPopulationStudy()
    val lookup = if (hidden) null else populationLookup(population.cell, position)
    val original = shown.decorations()
    val base = if (lookup == null) original else original.copy(
        arrows = populationArrows(original.arrows, lookup.data, addReplies = x != null),
    )
    val decorations = base.copy(circles = circles, badge = badge?.let { BoardBadge(it.first, it.second) } ?: base.badge)
    BoardWithEvalBar(x?.evaluation, s.orientation == Side.WHITE, modifier = modifier, showEvalBar = x != null) { slot ->
        Box(slot) {
            ChessBoard(
                state, Modifier.fillMaxWidth(), legal, { onMove(it.uci) },
                interaction = if (hidden) BoardInteraction.ReadOnly else BoardInteraction(),
                decorations = decorations,
                onRequestMoveInput = if (typed) ({ typing = true }) else null,
            )
            if (x == null && s.input == BoardInput.TAP) TapLayer(s, Modifier.matchParentSize(), onTap)
        }
    }
    belowBoard {
        // Named whenever the opponent has an arrow, so his best move and theirs are never confused.
        val kinds = original.arrows.map { it.kind }.distinct()
        // Lichess reply arrows are always named, so they are never mistaken for the lesson's or the engine's move.
        val shownKinds = decorations.arrows.map { it.kind }.distinct()
        if (intended != null) {
            Text(tr(R.string.opening_guided_opponent), Modifier.padding(horizontal = ShahLayout.screenPadding),
                style = ShahTheme.type.labelSmall, color = ShahTheme.colors.textSecondary)
            if (ArrowKind.Population in shownKinds) ArrowLegend(listOf(ArrowKind.Population), minItems = 1)
        } else if (ArrowKind.OpponentBest in kinds || ArrowKind.Threat in kinds || ArrowKind.Population in shownKinds) {
            ArrowLegend(shownKinds, minItems = 1)
        }
        if (lookup != null) PopulationPanel(
            population, position, lookup,
            Modifier.fillMaxWidth().padding(horizontal = ShahLayout.screenPadding),
            onPlay = onMove.takeIf { x != null },
            initiallyShowMoves = x != null,
        )
        if (typed) Row(Modifier.padding(horizontal = ShahLayout.screenPadding)) {
            ShahButton(tr(R.string.lesson_enter_move), { typing = true }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
        }
    }
    if (typing && typed) MoveInputSheet(position, { typing = false; onMove(it.uci) }, { typing = false })
}

/** 64 buttons over the board, each announcing its square and piece. */
@Composable
private fun TapLayer(s: LessonUi, modifier: Modifier, onTap: (Int) -> Unit) {
    val context = LocalContext.current
    val position = remember(s.board.fen) { Position.fromFen(s.board.fen) }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(modifier) {
            for (row in 0..7) Row(Modifier.fillMaxWidth().weight(1f)) {
                for (col in 0..7) {
                    val square = if (s.orientation == Side.WHITE) Squares.of(col, 7 - row) else Squares.of(7 - col, row)
                    val label = squareLabel(context, square, if (s.hidden) null else position[square])
                    Box(
                        Modifier.weight(1f).fillMaxHeight().clickable { onTap(square) }
                            .semantics { contentDescription = label; selected = square in s.selected },
                    )
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.SummaryContent(
    s: LessonUi, vm: LessonViewModel, onBack: () -> Unit, openLesson: (String) -> Unit,
    arabic: Boolean, nextInCourse: (() -> Unit)?,
) {
    val summary = s.summary ?: return
    val c = ShahTheme.colors
    val pad = Modifier.padding(horizontal = ShahLayout.screenPadding)
    val title = when {
        summary.isTest -> if (summary.passed) R.string.lesson_test_passed else R.string.lesson_test_failed
        summary.passed -> R.string.lesson_done_title
        else -> R.string.lesson_unfinished_title
    }
    Row(pad.padding(top = ShahSpace.lg), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
        NadeemAvatar(size = 54.dp, contentDescription = null)
        Text(tr(title), style = ShahTheme.type.headline, color = c.textPrimary, modifier = Modifier.semantics { heading() })
    }
    Text(s.goal.get(arabic), style = ShahTheme.type.body, color = c.textSecondary, modifier = pad)
    if (summary.graded > 0) Text(
        if (summary.isTest) tr(R.string.lesson_test_score, summary.clean, summary.graded, (summary.passMark * 100).roundToInt())
        else tr(R.string.lesson_score, summary.clean, summary.graded),
        style = ShahTheme.type.titleSmall.copy(fontWeight = FontWeight.Bold), color = c.textPrimary, modifier = pad,
    )
    if (summary.skipped > 0) Text(tr(R.string.lesson_unfinished_body), style = ShahTheme.type.body, color = c.textPrimary, modifier = pad)
    if (summary.cards > 0) Text(trPlural(R.plurals.lesson_cards_added, summary.cards, summary.cards), style = ShahTheme.type.bodySmall, color = c.textSecondary, modifier = pad)

    val retake = summary.isTest && !summary.passed
    if (retake) ShahButton(tr(R.string.lesson_retake), vm::restartLesson, pad, fullWidth = true)
    if (nextInCourse != null) {
        ShahButton(tr(R.string.personal_course_next), { vm.afterCompletionSaved(nextInCourse) }, pad, fullWidth = true)
    } else summary.nextLessonId?.let { next ->
        ShahButton(tr(R.string.lesson_next), { openLesson(next) }, pad,
            variant = if (retake || summary.skipped > 0) ButtonVariant.Secondary else ButtonVariant.Primary, fullWidth = true)
    }
    if (!retake) ShahButton(tr(R.string.lesson_again), vm::restartLesson, pad, variant = ButtonVariant.Secondary, fullWidth = true)
    ShahButton(tr(R.string.lesson_back_path), onBack, pad, variant = ButtonVariant.Ghost, fullWidth = true)
}

@Composable
internal fun LessonBranchMoves(x: ExploreUi, active: Boolean, onSelect: (Int) -> Unit) {
    if (x.rows().isNotEmpty()) VariationMoveList(
        moves = x.rows().map { row ->
            val m = row.node.move!!
            VariationMoveItem(
                id = row.node.id,
                ply = plyOfLesson(m.fenBefore),
                san = m.san,
                quality = m.quality,
                evaluation = m.evaluation?.shortLabel(),
                pending = !m.judged && active && x.judging,
                passed = m.passed,
                depth = row.depth,
                branch = row.branch,
                current = active && row.node.id == x.model.currentId,
                pendingLabel = tr(R.string.lesson_x_thinking),
                passedLabel = tr(R.string.lesson_x_passed),
            )
        },
        onSelect = onSelect,
    )
}

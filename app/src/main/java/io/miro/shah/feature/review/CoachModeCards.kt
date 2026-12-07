package io.miro.shah.feature.review

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.miro.shah.R
import io.miro.shah.core.chess.Squares
import io.miro.shah.core.coach.coachmode.CoachRow
import io.miro.shah.core.coach.coachmode.CoachTurn
import io.miro.shah.core.coach.coachmode.DialogStep
import io.miro.shah.core.coach.coachmode.Expect
import io.miro.shah.core.coach.coachmode.MoveExplanation
import io.miro.shah.core.coach.coachmode.RowKind
import io.miro.shah.core.designsystem.ShahShape
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.board.MoveQualityBadge
import io.miro.shah.core.designsystem.components.ButtonSize
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.ChipRow
import io.miro.shah.core.designsystem.components.CoachAvatar
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahSuggestionChip
import io.miro.shah.core.designsystem.components.coachText
import io.miro.shah.core.designsystem.label
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.feature.games.GameLabels

/**
 * Coach mode, depth 1 → 3 (COACH-MODE.md §2): the short line always; "Explain more" opens the rows
 * Why · Opponent · Better · Plan · Thinking with tap-to-define terms; the line buttons play the punishment / best line /
 * the played idea on the board with captions. Errors and good moves are explained alike.
 */
@Composable
internal fun CoachModeCard(state: ReviewUiState, vm: ReviewViewModel, ask: () -> Unit, fallback: @Composable () -> Unit) {
    val e = state.coachMode
    val p = state.currentPly
    if (p == null || (e == null && !state.coachLoading)) { fallback(); return }
    Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
        MoveHeader(p)
        if (e == null) {
            Text(stringResource(R.string.cm_preparing), style = ShahTheme.type.body, color = ShahTheme.colors.textSecondary)
            return@Column
        }
        // At depth 2, omit the short headline when its sentence already appears verbatim in the expanded rows.
        if (!state.fullDepth || !shortRepeatsRow(e)) {
            Text(coachText(e.short.text, vm::showSan), style = ShahTheme.type.body, color = ShahTheme.colors.textPrimary)
        }
        if (state.fullDepth) ExplanationRows(e, vm::showSan)
        ChipRow {
            if (e.rows.isNotEmpty()) ShahSuggestionChip(stringResource(if (state.fullDepth) R.string.cm_less else R.string.cm_more), vm::toggleDepth)
            for (l in e.lines) ShahSuggestionChip(l.title, onClick = { vm.playLine(l.kind) })
            if (p.owner && e.verdict != null && (e.verdict!!.isError || e.verdict == io.miro.shah.core.coach.coachmode.Verdict.GREAT ||
                    e.verdict == io.miro.shah.core.coach.coachmode.Verdict.BRILLIANT)) ShahSuggestionChip(stringResource(R.string.cm_quiz_me), vm::quizMe)
            if (p.label?.isError == true && state.canRetry) ShahSuggestionChip(stringResource(R.string.review_try_best), vm::tryBestMove)
            ShahSuggestionChip(stringResource(R.string.review_ask_coach), ask)
        }
        if (state.game?.shahAnalysed == true) Text(stringResource(R.string.cm_checked), style = ShahTheme.type.caption, color = ShahTheme.colors.success)
        if (p.labelSource == LabelSource.CHESSKEY) {
            Text(stringResource(R.string.review_label_from_chesskey), style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
        }
    }
}

/** True when [MoveExplanation.short] ends with a sentence already shown verbatim in [MoveExplanation.rows]. */
internal fun shortRepeatsRow(e: MoveExplanation): Boolean =
    e.rows.any { row -> row.sentences.any { s -> s.text.isNotBlank() && e.short.text.endsWith(s.text) } }

@Composable
private fun MoveHeader(ply: ReviewPly) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
        ply.label?.let { MoveQualityBadge(GameLabels.quality(it)) }
        Text(
            buildAnnotatedString {
                ply.label?.let { withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(GameLabels.quality(it).label()) }; append(" · ") }
                append(ltrIsolate(numberedMove(ply.fenBefore, ply.san)))
            },
            style = ShahTheme.type.titleSmall, color = ShahTheme.colors.textPrimary,
        )
    }
}

/** Depth 2: the reasoning rows, each with its label pill, then tap-to-define terms. */
@Composable
internal fun ExplanationRows(e: MoveExplanation, onSan: (String) -> Unit) {
    var openTerm by rememberSaveable(e.moveText) { mutableStateOf<String?>(null) }
    val density = LocalDensity.current
    val stackLabels = density.fontScale > 1.3f
    val labelStyle = ShahTheme.type.label
    val measurer = rememberTextMeasurer()
    val labels = e.rows.map { rowLabel(it.kind) }
    // Align the label column across rows at normal font scales; at large font scales (> 1.3x), stack the pill
    // above the body text so labels never clip or crowd the explanation column.
    val sharedLabelWidth = if (stackLabels) null else remember(labels, labelStyle, density) {
        val maxTextPx = labels.maxOfOrNull { measurer.measure(it, labelStyle, maxLines = 1).size.width } ?: 0
        maxOf(56.dp, with(density) { maxTextPx.toDp() } + ShahSpace.sm * 2 + 1.dp)
    }
    Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
        for (i in e.rows.indices) RowView(e.rows[i], labels[i], sharedLabelWidth, onSan)
        if (e.terms.isNotEmpty()) {
            ChipRow {
                for (t in e.terms) ShahSuggestionChip(stringResource(R.string.cm_term, t.word), onClick = { openTerm = if (openTerm == t.word) null else t.word })
            }
            e.terms.firstOrNull { it.word == openTerm }?.let { t ->
                Text(t.definition, style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textPrimary,
                    modifier = Modifier.fillMaxWidth().background(ShahTheme.colors.surfaceSunken, ShahShape.moveChip).padding(ShahSpace.sm)
                        .semantics { liveRegion = LiveRegionMode.Polite })
            }
        }
    }
}

@Composable
private fun rowLabel(kind: RowKind): String = when (kind) {
    RowKind.WHY -> stringResource(R.string.cm_row_why)
    RowKind.OPPONENT -> stringResource(R.string.cm_row_your_opponent)
    RowKind.BETTER -> stringResource(R.string.cm_row_better)
    RowKind.PLAN -> stringResource(R.string.cm_row_plan)
    RowKind.THINK -> stringResource(R.string.cm_row_think)
}

@Composable
private fun RowView(row: CoachRow, label: String, sharedLabelWidth: Dp?, onSan: (String) -> Unit) {
    val c = ShahTheme.colors
    val (fill, ink) = when (row.kind) {
        RowKind.WHY -> c.dangerContainer to c.onDangerContainer
        RowKind.OPPONENT -> c.warningContainer to c.onWarningContainer
        RowKind.BETTER -> c.successContainer to c.onSuccessContainer
        RowKind.PLAN -> c.surfaceSunken to c.textPrimary
        RowKind.THINK -> c.primaryContainer to c.onPrimaryContainer
    }
    val body = coachText(row.sentences.joinToString(" ") { it.text }, onSan)
    if (sharedLabelWidth == null) {
        Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
            Text(label, style = ShahTheme.type.label, color = ink,
                modifier = Modifier.background(fill, ShahShape.moveChip).padding(horizontal = ShahSpace.sm, vertical = 2.dp))
            Text(body, style = ShahTheme.type.body, color = c.textPrimary)
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm), verticalAlignment = Alignment.Top) {
            Text(label, style = ShahTheme.type.label, color = ink, maxLines = 1,
                modifier = Modifier.widthIn(min = sharedLabelWidth).background(fill, ShahShape.moveChip).padding(horizontal = ShahSpace.sm, vertical = 2.dp))
            Text(body, style = ShahTheme.type.body, color = c.textPrimary, modifier = Modifier.weight(1f))
        }
    }
}

/** The moment dialog card: Nadeem's line, feedback, chips, hint ladder, reveal; "just explain" always available. */
@Composable
internal fun DialogCard(state: ReviewUiState, vm: ReviewViewModel) {
    val t: CoachTurn = state.dialog ?: return
    val c = ShahTheme.colors
    val showRows = (t.step == DialogStep.EXPLAIN || t.step == DialogStep.DONE) && t.explanation != null
    val hideRepeatedHeadline = showRows && shortRepeatsRow(t.explanation!!)
    Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
        if (hideRepeatedHeadline) {
            when {
                state.dialogJudging -> Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                    CoachAvatar()
                    Text(stringResource(R.string.cm_checking), style = ShahTheme.type.bodySmall, color = c.textSecondary)
                }
                t.feedback != null -> Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm), verticalAlignment = Alignment.Top) {
                    CoachAvatar()
                    Text(coachText(t.feedback!!.text, vm::showSan), style = ShahTheme.type.body,
                        color = if (t.feedback!!.good) c.success else c.danger,
                        modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
                }
                else -> Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                    CoachAvatar()
                    val ply = state.currentPly
                    if (ply != null) MoveHeader(ply)
                    else Text(ltrIsolate(t.explanation!!.moveText), style = ShahTheme.type.titleSmall, color = c.textPrimary)
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm), verticalAlignment = Alignment.Top) {
                CoachAvatar()
                Text(coachText(t.text, vm::showSan), style = ShahTheme.type.body, color = c.textPrimary, modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
            }
            when {
                state.dialogJudging -> Text(stringResource(R.string.cm_checking), style = ShahTheme.type.bodySmall, color = c.textSecondary)
                t.feedback != null -> Text(coachText(t.feedback!!.text, vm::showSan), style = ShahTheme.type.body,
                    color = if (t.feedback!!.good) c.success else c.danger, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
        }
        if (showRows) ExplanationRows(t.explanation!!, vm::showSan)
        if (t.chips.isNotEmpty()) ChipRow {
            for (chip in t.chips) ShahSuggestionChip(chip.label, onClick = { vm.onDialogChip(chip.id) })
        }
        if (t.step == DialogStep.ASK) Text(stringResource(R.string.cm_tap_board), style = ShahTheme.type.caption, color = c.textSecondary)
        if (t.hintLevel in 1..4 && t.step == DialogStep.TRY) Text(stringResource(R.string.cm_hint_level, t.hintLevel), style = ShahTheme.type.caption, color = c.textSecondary)
        if (t.step == DialogStep.TRY && !state.engineAvailable) Text(stringResource(R.string.cm_no_engine_try), style = ShahTheme.type.caption, color = c.textSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm), verticalAlignment = Alignment.CenterVertically) {
            when (t.step) {
                DialogStep.ASK -> ShahButton(stringResource(R.string.cm_reveal), onClick = vm::dialogSkip, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                DialogStep.TRY -> {
                    if (state.dialogTried != null && !state.dialogJudging) ShahButton(stringResource(R.string.cm_try_again), onClick = vm::dialogRetry, size = ButtonSize.Small)
                    if (t.canHint) ShahButton(stringResource(R.string.cm_hint), onClick = vm::dialogHint, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
                    ShahButton(stringResource(R.string.cm_reveal), onClick = vm::dialogReveal, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                }
                DialogStep.FOLLOW_UP -> if (t.showLine != null) ShahButton(stringResource(R.string.cm_watch_line), onClick = { vm.playLine(t.showLine!!.kind) }, size = ButtonSize.Small)
                else -> Unit
            }
            if (t.step == DialogStep.ASK || t.step == DialogStep.TRY) ShahButton(stringResource(R.string.cm_just_explain), onClick = vm::dialogSkip, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
        }
    }
}

/** Depth 3: the line being played, with the caption of the current step. */
@Composable
internal fun LineCard(m: ReviewMode.Line) {
    val play = m.play
    val step = play.step
    Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.xs), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        Text(play.line.title, style = ShahTheme.type.titleSmall, color = ShahTheme.colors.textPrimary)
        if (step == null) Text(stringResource(R.string.cm_line_start), style = ShahTheme.type.body, color = ShahTheme.colors.textSecondary)
        else Text(
            buildAnnotatedString {
                append(ltrIsolate(step.numbered))
                step.caption?.let { append(" · "); append(it) }
            },
            style = ShahTheme.type.body, color = ShahTheme.colors.textPrimary,
        )
        Text(stringResource(R.string.cm_line_step, play.index, play.line.steps.size), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
        if (play.atEnd) play.line.result?.let { Text(it.text, style = ShahTheme.type.body, color = ShahTheme.colors.textPrimary) }
    }
}

/**
 * SELECT input for the dialog: a transparent tap layer over the board that reports the tapped square
 * (orientation-aware; the board itself is always laid out left-to-right).
 */
@Composable
internal fun SquareTapLayer(flipped: Boolean, onSquare: (String) -> Unit, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.cm_tap_board)
    Box(
        modifier
            .semantics { contentDescription = label }
            .pointerInput(flipped) {
                detectTapGestures { o ->
                    val col = (o.x / size.width * 8).toInt().coerceIn(0, 7)
                    val row = (o.y / size.height * 8).toInt().coerceIn(0, 7)
                    val file = if (flipped) 7 - col else col
                    val rank = if (flipped) row else 7 - row
                    onSquare(Squares.name(Squares.of(file, rank)))
                }
            },
    )
}

@Suppress("unused")
private fun Modifier.outlined(): Modifier = this

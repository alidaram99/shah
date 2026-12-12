package io.miro.shah.feature.coach

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.miro.shah.R
import io.miro.shah.core.analysis.VerifiedLine
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.agent.CoachAction
import io.miro.shah.core.coach.agent.CoachAttachment
import io.miro.shah.core.coach.agent.CoachEvent
import io.miro.shah.core.coach.agent.CoachReply
import io.miro.shah.core.coach.agent.CoachSession
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.ButtonSize
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahSuggestionChip
import io.miro.shah.core.designsystem.components.coachText
import io.miro.shah.feature.today.ArrowType
import io.miro.shah.feature.today.ArrowUi
import io.miro.shah.feature.today.BoardMotion
import io.miro.shah.feature.today.BoardUi
import io.miro.shah.feature.today.TrainingBoard
import io.miro.shah.feature.today.san
import io.miro.shah.feature.today.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collect
import io.miro.shah.voice.VoiceListenButton

internal val LocalCoachConversation = staticCompositionLocalOf<CoachConversation?> { null }

internal data class InlineCoachRequest(val question: String, val attachment: CoachAttachment?)

internal sealed interface InlineCoachAnswer {
    data object Loading : InlineCoachAnswer
    data class Failed(val message: String? = null, val useBasic: Boolean = false) : InlineCoachAnswer
    data class Ready(val reply: CoachReply) : InlineCoachAnswer
}

/** Uses the same conversation as the chat. Its output belongs to the calling card. */
internal suspend fun answerInline(
    conversation: CoachConversation,
    request: InlineCoachRequest,
    basic: Boolean = false,
): InlineCoachAnswer {
    var answer: InlineCoachAnswer = InlineCoachAnswer.Failed(useBasic = conversation.canUseBasic)
    try {
        conversation.ask(CoachSession(), request.question, request.attachment, basic).collect { event ->
            when (event) {
                is CoachEvent.Done -> answer = InlineCoachAnswer.Ready(event.reply)
                is CoachEvent.Failed -> answer = InlineCoachAnswer.Failed(event.message, CoachAction.UseBasic in event.actions || conversation.canUseBasic)
                else -> Unit
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        return InlineCoachAnswer.Failed(useBasic = conversation.canUseBasic)
    }
    return answer
}

@Composable
internal fun InlineCoach(
    attachment: CoachAttachment?,
    question: String = tr(if (attachment?.moveUci != null) R.string.coach_inline_why else R.string.coach_prompt_position),
    label: String = tr(R.string.lesson_ask_nadeem),
    onOpen: () -> Unit = {},
) {
    val conversation = LocalCoachConversation.current ?: return
    val target = remember(attachment?.fen, attachment?.moveUci, attachment?.gameId, attachment?.ply, question) { Any() }
    var submitted by remember(target) { mutableStateOf<InlineCoachRequest?>(null) }
    var attempt by remember(target) { mutableIntStateOf(0) }
    var basic by remember(target) { mutableStateOf(false) }
    var answer by remember(target) { mutableStateOf<InlineCoachAnswer?>(null) }

    LaunchedEffect(target, attempt, conversation) {
        submitted?.let {
            answer = withContext(Dispatchers.Default) { answerInline(conversation, it, basic) }
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
        if (answer == null) {
            ShahSuggestionChip(label, {
                onOpen()
                submitted = InlineCoachRequest(question, attachment)
                answer = InlineCoachAnswer.Loading
                attempt++
            })
        }
        val message = when (val current = answer) {
            null -> null
            InlineCoachAnswer.Loading -> tr(R.string.coach_inline_loading)
            is InlineCoachAnswer.Failed -> current.message?.takeIf { it.isNotBlank() } ?: tr(R.string.coach_error)
            is InlineCoachAnswer.Ready -> current.reply.text.ifBlank { tr(R.string.coach_inline_empty) }
        }
        if (message != null) {
            Text(tr(R.string.coach_title), style = ShahTheme.type.titleSmall, color = ShahTheme.colors.textPrimary)
            Text(coachText(message, null), style = ShahTheme.type.body, color = ShahTheme.colors.textPrimary,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        val ready = (answer as? InlineCoachAnswer.Ready)?.reply
        if (ready != null && ready.text.isNotBlank()) VoiceListenButton(ready.text)
        if (ready != null && ready.lines.isNotEmpty()) {
            val side = attachment?.studentSide ?: Position.fromFen(ready.lines.first().line.startFen).sideToMove
            InlineLines(ready.lines.distinctBy { it.line }.mapIndexed { i, checked ->
                InlineLine(tr(R.string.coach_inline_line, i + 1), checked.line.startFen, checked.line.uci)
            }, side)
        }
        val failure = answer as? InlineCoachAnswer.Failed
        if (failure != null || ready?.text?.isBlank() == true) {
            ShahSuggestionChip(tr(R.string.coach_retry), {
                answer = InlineCoachAnswer.Loading
                attempt++
            })
            if (failure?.useBasic == true && !basic) {
                ShahSuggestionChip(tr(R.string.coach_use_basic), {
                    basic = true
                    answer = InlineCoachAnswer.Loading
                    attempt++
                })
            }
        }
    }
}


internal data class InlineLine(
    val title: String,
    val fen: String,
    val uci: List<String>,
    val captions: List<String?> = emptyList(),
)

@Composable
internal fun InlineLines(lines: List<InlineLine>, side: Side) {
    var selected by remember(lines) { mutableStateOf<InlineLine?>(null) }
    for (line in lines) ShahSuggestionChip(line.title, { selected = if (selected == line) null else line })
    val line = selected ?: return
    var index by remember(line) { mutableIntStateOf(0) }
    val verified = remember(line) { VerifiedLine.of(Position.fromFen(line.fen), line.uci) } ?: return
    val positions = remember(verified) {
        listOf(Position.fromFen(verified.startFen)) + io.miro.shah.core.chess.Notation.walk(Position.fromFen(verified.startFen), verified.uci)
    }
    Column(Modifier.widthIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
        TrainingBoard(BoardUi(positions[index].fen, lastMoveUci = verified.uci.getOrNull(index - 1),
            arrows = inlineLineArrows(positions[index], verified.uci.getOrNull(index), side),
            motion = BoardMotion.STEP, version = index), side, {})
        verified.san.getOrNull(index - 1)?.let {
            Text(san(it), style = ShahTheme.type.titleSmall, color = ShahTheme.colors.textPrimary)
        }
        line.captions.getOrNull(index - 1)?.let {
            Text(it, style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
            ShahButton(tr(R.string.coach_inline_previous), { index-- }, enabled = index > 0, size = ButtonSize.Small, variant = ButtonVariant.Ghost)
            ShahButton(tr(R.string.cm_next), { index++ }, enabled = index < verified.size, size = ButtonSize.Small, variant = ButtonVariant.Secondary)
        }
    }
}

internal fun inlineLineArrows(position: Position, nextUci: String?, side: Side): List<ArrowUi> {
    val move = nextUci?.let(Move::parse)?.takeIf(position::isLegal) ?: return emptyList()
    val type = if (position.sideToMove == side) ArrowType.BEST else ArrowType.OPPONENT
    return listOf(ArrowUi(move.from, move.to, type))
}

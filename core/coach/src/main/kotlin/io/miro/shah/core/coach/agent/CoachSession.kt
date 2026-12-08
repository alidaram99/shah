package io.miro.shah.core.coach.agent

import io.miro.shah.core.coach.grounding.CheckedLine
import io.miro.shah.core.coach.grounding.EvidenceLedger
import io.miro.shah.core.coach.grounding.GroundingIssue
import io.miro.shah.core.coach.grounding.LedgerState
import io.miro.shah.core.coach.llm.ChatItem
import io.miro.shah.core.coach.llm.LlmError
import io.miro.shah.core.coach.llm.Usage
import io.miro.shah.core.coach.trust.NameBook
import io.miro.shah.core.coach.trust.NameBookState
import io.miro.shah.core.coach.trust.SharingCategory
import java.util.UUID
import kotlinx.serialization.Serializable

/**
 * One chat thread: an append-only list of [ChatItem]s plus the evidence its tools produced. Append-only matters:
 * both providers tie replayed reasoning to the exact earlier history. `:app` persists [snapshot] (e.g. in
 * `:core:data`) and restores it with [restore]; "New chat" = a new session.
 */
class CoachSession(
    val id: String = UUID.randomUUID().toString(),
    items: List<ChatItem> = emptyList(),
    val ledger: EvidenceLedger = EvidenceLedger(),
    /** M21 pseudonyms used toward the provider in this chat. */
    val names: NameBook = NameBook(),
) {
    private val list = items.toMutableList()

    val items: List<ChatItem> get() = synchronized(list) { list.toList() }
    val userTurns: Int get() = synchronized(list) { list.count { it is ChatItem.User } }

    fun append(item: ChatItem) = synchronized(list) { list += item }

    /** If the last assistant turn asked for tools that never got results (cancel, crash), answer them now. */
    fun closeDanglingToolCalls(reason: String) = synchronized(list) {
        val last = list.lastOrNull() as? ChatItem.Assistant ?: return@synchronized
        if (last.toolCalls.isEmpty()) return@synchronized
        list += ChatItem.ToolResults(last.toolCalls.map {
            io.miro.shah.core.coach.llm.ToolResult(it.id, it.name, """{"error":"$reason"}""", isError = true)
        })
    }

    fun snapshot() = SessionSnapshot(id, items, ledger.snapshot(), names.snapshot())

    companion object {
        fun restore(s: SessionSnapshot) = CoachSession(s.id, s.items, EvidenceLedger(s.ledger), NameBook(s.names))
    }
}

@Serializable
data class SessionSnapshot(val id: String, val items: List<ChatItem>, val ledger: LedgerState, val names: NameBookState = NameBookState())

/** A position or game the user attached to a question (composer chip, "Ask the coach" from a review). */
@Serializable
data class CoachAttachment(
    val fen: String? = null,
    val gameId: String? = null,
    val ply: Int? = null,
    val label: String? = null,
    /** R16: the colour the student plays in the attached game (texts and the LLM say "you" for it). */
    val studentSide: io.miro.shah.core.chess.Side? = null,
    /** The move being asked about and a continuation from the attached FEN (UCI). */
    val moveUci: String? = null,
    val line: List<String> = emptyList(),
    /** In-memory verified evidence for a move already judged on the board. */
    @kotlinx.serialization.Transient val moveContext: io.miro.shah.core.coach.coachmode.MoveContext? = null,
)

enum class CoachMode { TEMPLATE, AI }

/** Buttons under a coach bubble. */
sealed interface CoachAction {
    /** → S2 AI coach settings. */
    data object SetUpKey : CoachAction
    data class OpenGame(val gameId: String, val ply: Int? = null) : CoachAction
    data class Puzzles(val theme: String, val ids: List<String>) : CoachAction
    data class OpenLesson(val id: String) : CoachAction
    data object ReviewCards : CoachAction
    data object NewChat : CoachAction
    data object Retry : CoachAction
    data object UseBasic : CoachAction
}

data class CoachReply(
    val text: String,
    val mode: CoachMode,
    /** Lines in the answer, all legal; [CheckedLine.engineBacked] drives the "Checked by the engine" evidence line. */
    val lines: List<CheckedLine> = emptyList(),
    /** What the grounding guard removed (for diagnostics; the text already has markers). */
    val issues: List<GroundingIssue> = emptyList(),
    val actions: List<CoachAction> = emptyList(),
    val toolsUsed: List<String> = emptyList(),
    val usage: Usage = Usage(),
    val steps: Int = 0,
    /** The step or token cap ended the turn. */
    val stoppedEarly: Boolean = false,
    val liveGameRefusal: Boolean = false,
    /** M20 "Shared this turn": what left the phone for this answer (empty for the basic coach). */
    val shared: Set<SharingCategory> = emptySet(),
    /** Player names were replaced by pseudonyms toward the provider (M21). */
    val namesHidden: Boolean = false,
)

/** What the chat screen renders while a turn runs (SCREENS C1 states). */
sealed interface CoachEvent {
    /** "Thinking…" bubble. */
    data object Thinking : CoachEvent
    /** "Asking the engine…" activity line. */
    data class ToolRunning(val tool: String, val label: String) : CoachEvent
    /** Already-checked text to append to the bubble. */
    data class Text(val text: String) : CoachEvent
    data class Done(val reply: CoachReply) : CoachEvent
    /** Error bubble with [message] and [actions]; [partial] is any checked text that was shown before the failure. */
    data class Failed(val error: LlmError, val message: String, val actions: List<CoachAction>, val partial: String = "") : CoachEvent
}

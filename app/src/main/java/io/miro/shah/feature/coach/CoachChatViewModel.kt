package io.miro.shah.feature.coach

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.miro.shah.core.chess.FenResult
import io.miro.shah.core.chess.Position
import io.miro.shah.core.coach.Coach
import io.miro.shah.core.coach.agent.*
import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.ports.CoachPorts
import io.miro.shah.core.coach.template.TemplateChat
import io.miro.shah.core.coach.template.TemplateCoach
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.profile.ProfileSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

interface CoachConversation {
    val canUseBasic: Boolean get() = false
    fun usesAi(): Boolean
    fun ask(session: CoachSession, question: String, attachment: CoachAttachment?, basic: Boolean): Flow<CoachEvent>
}

data class CoachPromptProfile(val phase: String? = null, val opening: String? = null, val hasGames: Boolean = false)

enum class ChatPhase { THINKING, STREAMING, DONE, ERROR, STOPPED }

data class ChatTurn(
    val question: String,
    val attachment: CoachAttachment?,
    val text: String = "",
    val phase: ChatPhase = ChatPhase.THINKING,
    val toolLine: String? = null,
    val reply: CoachReply? = null,
    val error: String? = null,
    val actions: List<CoachAction> = emptyList(),
)

data class CoachChatUi(
    val usesAi: Boolean,
    val attachment: CoachAttachment? = null,
    val turns: List<ChatTurn> = emptyList(),
    val profile: CoachPromptProfile = CoachPromptProfile(),
) {
    val busy: Boolean get() = turns.lastOrNull()?.phase in setOf(ChatPhase.THINKING, ChatPhase.STREAMING)
}

class CoachChatViewModel(
    private val conversation: CoachConversation,
    profile: Flow<ProfileSummary>,
    initialAttachment: CoachAttachment? = null,
    initialPrompt: String? = null,
) : ViewModel() {
    private val mutable = MutableStateFlow(CoachChatUi(conversation.usesAi(), validate(initialAttachment)))
    val state = mutable.asStateFlow()
    private var session = CoachSession()
    private var beforeTurn = session.snapshot()
    private var answer: Job? = null

    init {
        viewModelScope.launch {
            profile.catch { /* Starter prompts still work without a profile. */ }.collect { summary ->
                val phase = summary.errorsByPhase.filterKeys { it in setOf("OPENING", "MIDDLEGAME", "ENDGAME") }
                    .maxByOrNull { it.value.total }?.key
                val opening = (summary.openingsWhite + summary.openingsBlack).maxByOrNull { it.games }?.family
                mutable.update { it.copy(profile = CoachPromptProfile(phase, opening, summary.games > 0)) }
            }
        }
        initialPrompt?.let(::send)
    }

    fun refreshMode() { mutable.update { it.copy(usesAi = conversation.usesAi()) } }

    fun detach() { mutable.update { it.copy(attachment = null) } }

    fun send(question: String) {
        val text = question.trim()
        if (text.isEmpty() || state.value.busy) return
        val turn = ChatTurn(text, state.value.attachment)
        beforeTurn = session.snapshot()
        mutable.update { it.copy(turns = it.turns + turn) }
        runTurn(turn, basic = false)
    }

    fun retry(basic: Boolean = false) {
        val last = state.value.turns.lastOrNull() ?: return
        if (last.phase != ChatPhase.ERROR && last.phase != ChatPhase.STOPPED) return
        session = CoachSession.restore(beforeTurn)
        val turn = ChatTurn(last.question, last.attachment)
        updateTurn { turn }
        runTurn(turn, basic)
    }

    fun stop() {
        if (!state.value.busy) return
        answer?.cancel()
        session = CoachSession.restore(beforeTurn)
        updateTurn { it.copy(phase = ChatPhase.STOPPED, toolLine = null) }
    }

    fun newChat() {
        answer?.cancel()
        session = CoachSession()
        beforeTurn = session.snapshot()
        mutable.update { it.copy(turns = emptyList(), attachment = null) }
        refreshMode()
    }

    private fun runTurn(turn: ChatTurn, basic: Boolean) {
        refreshMode()
        val currentSession = session
        answer = viewModelScope.launch {
            try {
                conversation.ask(currentSession, turn.question, turn.attachment, basic).collect { event ->
                    updateTurn {
                        when (event) {
                            CoachEvent.Thinking -> it
                            is CoachEvent.ToolRunning -> it.copy(toolLine = event.label)
                            is CoachEvent.Text -> it.copy(text = it.text + event.text, phase = ChatPhase.STREAMING, toolLine = null)
                            is CoachEvent.Done -> it.copy(text = event.reply.text, phase = ChatPhase.DONE, toolLine = null,
                                reply = event.reply, actions = event.reply.actions)
                            is CoachEvent.Failed -> it.copy(text = event.partial.ifBlank { it.text }, phase = ChatPhase.ERROR,
                                error = event.message, actions = event.actions.filter { action -> action != CoachAction.UseBasic || conversation.canUseBasic }, toolLine = null)
                        }
                    }
                }
                if (state.value.busy) fail()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { fail() }
            if (state.value.turns.lastOrNull()?.phase == ChatPhase.ERROR) session = CoachSession.restore(beforeTurn)
        }
    }

    private fun fail() = updateTurn { it.copy(phase = ChatPhase.ERROR, toolLine = null, actions = listOf(CoachAction.Retry)) }

    private fun updateTurn(transform: (ChatTurn) -> ChatTurn) {
        mutable.update { current -> current.copy(turns = current.turns.dropLast(1) + transform(current.turns.last())) }
    }

    companion object {
        private fun validate(attachment: CoachAttachment?): CoachAttachment? {
            val fen = attachment?.fen ?: return attachment
            return if (Position.parseFen(fen) is FenResult.Ok) attachment
            else attachment.copy(fen = null).takeIf { it.gameId != null }
        }

        fun factory(
            data: ShahData,
            coach: Coach,
            initialAttachment: CoachAttachment? = null,
            initialPrompt: String? = null,
            settings: (() -> CoachSettings)? = null,
            templatePorts: CoachPorts? = null,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                CoachChatViewModel(ShahCoachConversation(coach, settings, templatePorts),
                    data.profile.observeSummary(), initialAttachment, initialPrompt)
            }
        }
    }
}


internal class ShahCoachConversation(
    private val coach: Coach,
    private val settings: (() -> CoachSettings)?,
    private val templatePorts: CoachPorts?,
) : CoachConversation {
    override val canUseBasic: Boolean get() = settings != null && templatePorts != null

    override fun usesAi() = coach.usesAi()

    override fun ask(
        session: CoachSession, question: String, attachment: CoachAttachment?, basic: Boolean,
    ): Flow<CoachEvent> {
        if (!basic || settings == null || templatePorts == null) return coach.ask(session, question, attachment)
        return flow {
            val s = settings()
            val response = TemplateChat(TemplateCoach(s.language, s.dialect), templatePorts).reply(question, attachment)
            session.append(io.miro.shah.core.coach.llm.ChatItem.User(question))
            session.append(io.miro.shah.core.coach.llm.ChatItem.Assistant(response.text))
            emit(CoachEvent.Done(response))
        }
    }
}

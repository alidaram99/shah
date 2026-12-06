package io.miro.shah.core.coach

import io.miro.shah.core.coach.agent.AgentLimits
import io.miro.shah.core.coach.agent.CoachAgent
import io.miro.shah.core.coach.agent.CoachAttachment
import io.miro.shah.core.coach.agent.CoachEvent
import io.miro.shah.core.coach.agent.CoachSession
import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.config.Provider
import io.miro.shah.core.coach.llm.ChatItem
import io.miro.shah.core.coach.llm.LlmClientFactory
import io.miro.shah.core.coach.ports.CoachPorts
import io.miro.shah.core.coach.template.TemplateChat
import io.miro.shah.core.coach.template.TemplateCoach
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Entry point for `:app`: answers with the AI agent when a provider and key are set, otherwise with the template
 * coach. Both paths emit the same [CoachEvent]s. Settings and profile are read per question, so changes in S2
 * apply to the next question.
 */
class Coach(
    private val settings: () -> CoachSettings,
    private val clients: LlmClientFactory,
    private val ports: CoachPorts,
    private val limits: AgentLimits = AgentLimits(),
) {
    fun usesAi(s: CoachSettings = settings()): Boolean = s.provider != Provider.NONE && clients.hasKey(s.provider)

    fun ask(session: CoachSession, question: String, attachment: CoachAttachment? = null): Flow<CoachEvent> = flow {
        val s = settings()
        val client = if (usesAi(s)) clients.create(s) else null
        if (client == null) {
            val reply = TemplateChat(TemplateCoach(s.language, s.dialect), ports).reply(question, attachment)
            session.append(ChatItem.User(question))
            session.append(ChatItem.Assistant(reply.text))
            emit(CoachEvent.Done(reply))
            return@flow
        }
        val profile = ports.profile?.profile()
        CoachAgent(client, s, ports, profile, limits).ask(session, question, attachment).collect { emit(it) }
    }
}

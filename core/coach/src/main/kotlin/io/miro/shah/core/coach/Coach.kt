package io.miro.shah.core.coach

import io.miro.shah.core.coach.agent.AgentLimits
import io.miro.shah.core.coach.agent.CoachAction
import io.miro.shah.core.coach.agent.CoachAgent
import io.miro.shah.core.coach.agent.CoachAttachment
import io.miro.shah.core.coach.agent.CoachEvent
import io.miro.shah.core.coach.agent.CoachSession
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.config.Provider
import io.miro.shah.core.coach.llm.ChatItem
import io.miro.shah.core.coach.llm.LlmClientFactory
import io.miro.shah.core.coach.llm.LlmError
import io.miro.shah.core.coach.llm.LlmErrorText
import io.miro.shah.core.coach.ports.CoachPorts
import io.miro.shah.core.coach.template.TemplateChat
import io.miro.shah.core.coach.template.TemplateCoach
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Entry point for `:app`: answers with the AI agent when a provider and key are set, otherwise with the template
 * coach. Both paths emit the same [CoachEvent]s. Settings and profile are read per question, so changes in S2
 * apply to the next question.
 *
 * Trust rules (M19–M21): without the user's opt-in for the provider nothing is built or sent (a [LlmError.ConsentNeeded]
 * bubble with a Settings button instead); an invalid custom endpoint is never used; the question and every model call
 * go through the spending limits of [LlmClientFactory.guard]; the profile is read only when it is shared.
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
        if (!usesAi(s)) {
            val reply = TemplateChat(TemplateCoach(s.language, s.dialect), ports).reply(question, attachment)
            session.append(ChatItem.User(question))
            session.append(ChatItem.Assistant(reply.text))
            emit(CoachEvent.Done(reply))
            return@flow
        }
        if (!s.sharing.allows(s.provider)) {
            val e = LlmError.ConsentNeeded(s.provider)
            emit(CoachEvent.Failed(e, LlmErrorText.chat(e, s.language), listOf(CoachAction.SetUpKey, CoachAction.UseBasic)))
            return@flow
        }
        val client = clients.create(s)
        if (client == null) {
            val e = LlmError.BadRequest(null, "custom endpoint is not valid")
            emit(CoachEvent.Failed(e, endpointText(s.language), listOf(CoachAction.SetUpKey, CoachAction.UseBasic)))
            return@flow
        }
        val profile = if (s.sharing.profile) ports.profile?.profile() else null
        val own = runCatching { ports.ownNames() }.getOrDefault(emptyList())
        CoachAgent(client, s, ports, profile, limits, clients.guard, own).ask(session, question, attachment).collect { emit(it) }
    }

    private fun endpointText(lang: CoachLanguage) = if (lang == CoachLanguage.AR)
        "عنوان الخادم المخصّص غير صالح، فلم يُرسَل شيء. صحّحه أو امسحه من الإعدادات."
    else "The custom server address isn't valid, so nothing was sent. Fix or clear it in Settings."
}

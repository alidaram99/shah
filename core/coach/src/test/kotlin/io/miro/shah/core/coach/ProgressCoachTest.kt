package io.miro.shah.core.coach

import io.miro.shah.core.coach.agent.CoachAction
import io.miro.shah.core.coach.agent.CoachAgent
import io.miro.shah.core.coach.agent.CoachEvent
import io.miro.shah.core.coach.agent.CoachSession
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.config.Provider
import io.miro.shah.core.coach.llm.LlmEvent
import io.miro.shah.core.coach.llm.StopReason
import io.miro.shah.core.coach.llm.Usage
import io.miro.shah.core.coach.ports.PlayerProfile
import io.miro.shah.core.coach.ports.PlayerProfileProvider
import io.miro.shah.core.coach.ports.PlayerProgress
import io.miro.shah.core.coach.template.TemplateChat
import io.miro.shah.core.coach.template.TemplateCoach
import io.miro.shah.core.coach.trust.DataSharing
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressCoachTest {
    private val facts = "Forks: 6 puzzle samples"
    private val local = "You can practise forks. You have six puzzle samples."
    private val next = CoachAction.Puzzles("fork", emptyList())
    private val profile = PlayerProfile(progress = PlayerProgress(facts, local, next))

    @Test fun exerciseOnlyProfileInOfflineCoachHasTappablePractice() = runBlocking {
        val ports = Fixtures.ports().copy(profile = PlayerProfileProvider { profile })
        val answer = TemplateChat(TemplateCoach(CoachLanguage.EN), ports).reply("What should I practice?")
        assertEquals(local, answer.text)
        assertEquals(listOf(next), answer.actions)
    }

    @Test fun aiReceivesExerciseEvidenceAndPracticeOnlyUnderProfileSharing() = runBlocking {
        val provider = Provider.ANTHROPIC
        val sharing = DataSharing.all(provider)
        for (enabled in listOf(true, false)) {
            val settings = CoachSettings(provider = provider, language = CoachLanguage.EN, sharing = sharing.copy(profile = enabled))
            val llm = FakeLlm({ listOf(LlmEvent.Completed("Practise today.", emptyList(), StopReason.END_TURN, Usage(), null)) })
            val answer = CoachAgent(llm, settings, Fixtures.ports(), profile)
                .ask(CoachSession(), "What should I practice?").toList().last() as CoachEvent.Done
            if (enabled) assertTrue(llm.requests.single().system.contains(facts))
            else assertFalse(llm.requests.single().system.contains(facts))
            assertEquals(if (enabled) listOf(next) else emptyList(), answer.reply.actions)
        }
    }
}

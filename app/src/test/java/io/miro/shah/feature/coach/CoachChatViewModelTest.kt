package io.miro.shah.feature.coach

import io.miro.shah.core.chess.Position
import io.miro.shah.core.coach.Coach
import io.miro.shah.core.coach.agent.*
import io.miro.shah.core.coach.config.*
import io.miro.shah.core.coach.llm.*
import io.miro.shah.core.coach.ports.CoachPorts
import io.miro.shah.core.coach.security.InMemorySecretStore
import io.miro.shah.core.data.profile.ProfileAggregates
import io.miro.shah.feature.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CoachChatViewModelTest {
    @get:Rule val main = MainDispatcherRule()
    private val profile = flowOf(ProfileAggregates.summary(emptyList(), emptyList(), emptyList()))

    @Test fun streamsToolThenTextAndKeepsInitialAttachment() = runTest {
        val attachment = CoachAttachment(Position.START.fen, label = "Synthetic position")
        val fake = object : CoachConversation {
            override fun usesAi() = true
            override fun ask(session: CoachSession, question: String, attachment: CoachAttachment?, basic: Boolean) = flow {
                assertEquals("Why here?", question)
                assertEquals(Position.START.fen, attachment?.fen)
                emit(CoachEvent.Thinking)
                delay(10)
                emit(CoachEvent.ToolRunning("analyse_position", "Checking with the engine…"))
                delay(10)
                emit(CoachEvent.Text("Look at "))
                delay(10)
                emit(CoachEvent.Done(CoachReply("Look at the centre.", CoachMode.AI)))
            }
        }
        val vm = CoachChatViewModel(fake, profile, attachment, "Why here?")
        runCurrent()
        assertTrue(vm.state.value.busy)
        advanceTimeBy(10)
        runCurrent()
        assertEquals("Checking with the engine…", vm.state.value.turns.single().toolLine)
        advanceTimeBy(10)
        runCurrent()
        assertEquals(ChatPhase.STREAMING, vm.state.value.turns.single().phase)
        assertEquals("Look at ", vm.state.value.turns.single().text)
        advanceUntilIdle()
        assertEquals("Look at the centre.", vm.state.value.turns.single().text)
        assertFalse(vm.state.value.busy)
    }

    @Test fun retryRestoresConversationBeforeFailedQuestion() = runTest {
        val histories = mutableListOf<Int>()
        val fake = object : CoachConversation {
            override fun usesAi() = true
            override fun ask(session: CoachSession, question: String, attachment: CoachAttachment?, basic: Boolean) = flow {
                histories += session.userTurns
                session.append(ChatItem.User(question))
                if (histories.size == 1) emit(CoachEvent.Failed(LlmError.NoNetwork(null), "Offline", listOf(CoachAction.Retry)))
                else emit(CoachEvent.Done(CoachReply("Ready", CoachMode.AI)))
            }
        }
        val vm = CoachChatViewModel(fake, profile)
        vm.send("Study")
        advanceUntilIdle()
        assertEquals(ChatPhase.ERROR, vm.state.value.turns.single().phase)
        vm.retry()
        advanceUntilIdle()
        assertEquals(listOf(0, 0), histories)
        assertEquals(ChatPhase.DONE, vm.state.value.turns.single().phase)
    }

    @Test fun configuredProviderWithoutKeyUsesDialectAwareTemplate() = runTest {
        val settings = { CoachSettings(provider = Provider.ANTHROPIC, language = CoachLanguage.AR, dialect = Dialect.IRAQI) }
        val ports = CoachPorts()
        val coach = Coach(settings, LlmClientFactory(InMemorySecretStore()), ports)
        val vm = CoachChatViewModel(ShahCoachConversation(coach, settings, ports), profile)
        vm.send("هلا")
        advanceUntilIdle()
        assertFalse(vm.state.value.usesAi)
        val reply = requireNotNull(vm.state.value.turns.single().reply)
        assertEquals(CoachMode.TEMPLATE, reply.mode)
        assertTrue(reply.text.contains("آني"))
        vm.send("Synthetic unsupported question")
        advanceUntilIdle()
        assertTrue(CoachAction.SetUpKey in vm.state.value.turns.last().actions)
    }
}

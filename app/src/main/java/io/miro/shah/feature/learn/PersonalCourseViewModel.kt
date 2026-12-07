package io.miro.shah.feature.learn

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.viewModelScope
import io.miro.shah.AppContainer
import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.llm.ChatItem
import io.miro.shah.core.coach.llm.LlmClientFactory
import io.miro.shah.core.coach.llm.LlmEvent
import io.miro.shah.core.coach.llm.LlmRequest
import io.miro.shah.core.coach.llm.StopReason
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.lastOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal class PersonalCourseViewModel(
    private val source: PersonalCourseSource,
    private val ai: CourseWording,
) : ViewModel() {
    private val current = MutableStateFlow<PersonalCourse?>(null)
    val course = current.asStateFlow()
    private val failure = MutableStateFlow(false)
    val failed = failure.asStateFlow()
    private val wordingStatus = MutableStateFlow<WordingStatus?>(null)
    val wording = wordingStatus.asStateFlow()
    private var loading: Job? = null

    init { retry() }

    fun retry() {
        loading?.cancel()
        failure.value = false
        loading = viewModelScope.launch {
            try {
                source.observe().collect { next ->
                    val former = current.value
                    current.value = if (former?.plan == next.plan) next.copy(alternate = former.alternate) else next
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failure.value = true
            }
        }
    }

    fun open(item: CourseItem, navigate: (CourseItem) -> Unit) {
        viewModelScope.launch {
            try {
                source.remember(item)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The native player is still available if the resume pointer could not be saved.
            }
            navigate(item)
        }
    }

    fun rephrase() {
        val original = current.value ?: return
        if (wordingStatus.value == WordingStatus.LOADING) return
        wordingStatus.value = WordingStatus.LOADING
        viewModelScope.launch {
            val chosen = ai.choose(original.plan.items)
            val latest = current.value
            if (chosen != null && latest != null && latest.plan == original.plan) {
                current.value = latest.copy(alternate = chosen)
                wordingStatus.value = WordingStatus.APPLIED
            } else {
                wordingStatus.value = WordingStatus.UNAVAILABLE
            }
        }
    }

    companion object {
        fun factory(container: AppContainer) = viewModelFactory {
            initializer {
                PersonalCourseViewModel(PersonalCourseSource(container.data, container.courses, container.progress),
                    CourseWording(container::effectiveCoachSettings, container.llmClients))
            }
        }
    }
}

internal enum class WordingStatus { LOADING, APPLIED, UNAVAILABLE }

/** The provider picks between two locally written rationales per item. No model prose reaches the course. */
internal class CourseWording(
    private val settings: () -> CoachSettings,
    private val clients: LlmClientFactory,
) {
    suspend fun choose(items: List<CourseItem>): Set<String>? {
        val options = items.filter { it.kind != CourseItemKind.MOMENT }.take(8)
        if (options.isEmpty()) return null
        return try {
            val current = settings()
            if (!current.sharing.profile || !current.sharing.allows(current.provider) || !clients.hasKey(current.provider)) return null
            val client = clients.create(current) ?: return null
            // Only coarse rationale categories and request-local slot numbers leave the device.
            val menu = options.mapIndexed { index, item ->
                val evidence = when {
                    item.skillSamples != null || item.games != null -> "recorded practice"
                    item.rating != null -> "difficulty fit"
                    else -> "foundation"
                }
                "$index ${item.kind.name.lowercase()} supported by $evidence"
            }.joinToString("\n")
            val request = LlmRequest(
                system = "Select the items whose explanations should lead with what the learner will do. " +
                    "For other items, the explanation leads with the evidence. " +
                    "Reply with a comma-separated list of slot numbers or NONE. Do not write explanations.",
                items = listOf(ChatItem.User(menu)), tools = emptyList(), settings = current, allowTools = false,
                maxOutputTokens = minOf(current.maxOutputTokens, 256),
            )
            val answer = withTimeoutOrNull(20_000) {
                client.stream(request).filterIsInstance<LlmEvent.Completed>().lastOrNull()
            } ?: return null
            if (answer.stopReason != StopReason.END_TURN || answer.toolCalls.isNotEmpty() || answer.invalidToolCalls.isNotEmpty()) return null
            val latest = settings()
            if (latest.provider != current.provider || !latest.sharing.profile || !latest.sharing.allows(latest.provider)) return null
            parseWordingSlots(answer.text, options)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
}

internal fun parseWordingSlots(text: String, items: List<CourseItem>): Set<String>? {
    val answer = text.trim()
    if (answer == "NONE") return emptySet()
    if (answer.length > 40 || !Regex("[0-9]+( *, *[0-9]+)*").matches(answer)) return null
    return answer.split(',').map { token ->
        val index = token.trim().toIntOrNull() ?: return null
        items.getOrNull(index)?.key ?: return null
    }.toSet()
}


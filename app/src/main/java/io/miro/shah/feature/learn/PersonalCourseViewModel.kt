package io.miro.shah.feature.learn

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.viewModelScope
import io.miro.shah.AppContainer
import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.config.Provider
import io.miro.shah.core.coach.course.CourseDesigner
import io.miro.shah.core.coach.llm.LlmClientFactory
import io.miro.shah.core.coach.trust.CoachPrices
import io.miro.shah.core.coach.trust.formatUsd
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal class PersonalCourseViewModel(
    private val source: PersonalCourseSource,
    private val settings: () -> CoachSettings,
    private val clients: LlmClientFactory,
) : ViewModel() {
    private val current = MutableStateFlow<PersonalCourse?>(null)
    val course = current.asStateFlow()
    private val failure = MutableStateFlow(false)
    val failed = failure.asStateFlow()
    private val designState = MutableStateFlow(CourseDesignState.IDLE)
    val designing = designState.asStateFlow()
    private var loading: Job? = null
    private var designingJob: Job? = null

    init { retry() }

    fun retry() {
        loading?.cancel()
        failure.value = false
        loading = viewModelScope.launch {
            try {
                source.observe().collect { next ->
                    val former = current.value
                    current.value = if (former?.plan == next.plan) next.copy(alternate = former.alternate) else next
                    if (next.design != null && designState.value != CourseDesignState.LOADING) designState.value = CourseDesignState.DESIGNED
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { failure.value = true }
        }
    }

    fun open(item: CourseItem, navigate: (CourseItem) -> Unit) {
        viewModelScope.launch {
            try { source.remember(item) } catch (_: Exception) { /* navigation remains available */ }
            navigate(item)
        }
    }

    fun isAiConfigured(coachSettings: CoachSettings = settings()): Boolean =
        coachSettings.provider != Provider.NONE && coachSettings.sharing.profile &&
            coachSettings.sharing.allows(coachSettings.provider) && clients.hasKey(coachSettings.provider)

    fun approximateCost(coachSettings: CoachSettings = settings()): String {
        if (coachSettings.provider == Provider.NONE) return formatUsd(0)
        return formatUsd(CoachPrices.estimate(coachSettings.provider, coachSettings.model, 3_000, 1_000).micros)
    }

    fun design() {
        val base = current.value ?: return
        if (designingJob?.isActive == true) return
        designState.value = CourseDesignState.LOADING
        designingJob = viewModelScope.launch {
            try {
                val coachSettings = settings()
                val client = clients.create(coachSettings)
                if (!isAiConfigured(coachSettings) || client == null) {
                    designState.value = CourseDesignState.FALLBACK
                    return@launch
                }
                val designed = CourseDesigner(client, coachSettings).design(source.factPack(base)).course
                if (designed == null) designState.value = CourseDesignState.FALLBACK
                else {
                    current.value = source.persistDesign(base, designed)
                    designState.value = CourseDesignState.DESIGNED
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { designState.value = CourseDesignState.FALLBACK }
        }
    }

    companion object {
        fun factory(container: AppContainer) = viewModelFactory {
            initializer {
                PersonalCourseViewModel(
                    PersonalCourseSource(container.data, container.courses, container.progress),
                    container::effectiveCoachSettings,
                    container.llmClients,
                )
            }
        }
    }
}

internal enum class CourseDesignState { IDLE, LOADING, DESIGNED, FALLBACK }

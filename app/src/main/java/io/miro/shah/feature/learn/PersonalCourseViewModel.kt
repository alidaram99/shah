package io.miro.shah.feature.learn

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.viewModelScope
import io.miro.shah.AppContainer
import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.config.Provider
import io.miro.shah.core.coach.course.CourseDesignProblem
import io.miro.shah.core.coach.course.CourseDesignRequest
import io.miro.shah.core.coach.course.CourseDesigner
import io.miro.shah.core.coach.course.DesignedCourse
import io.miro.shah.core.coach.llm.LlmClient
import io.miro.shah.core.coach.llm.LlmClientFactory
import io.miro.shah.core.coach.trust.DataSharing
import io.miro.shah.core.coach.trust.formatUsd
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal class PersonalCourseViewModel(
    private val source: PersonalCourseSource,
    private val settings: () -> CoachSettings,
    private val clients: LlmClientFactory,
    internal val debugClient: StateFlow<LlmClient?>,
) : ViewModel() {
    private val current = MutableStateFlow<PersonalCourse?>(null)
    val course = current.asStateFlow()
    private val failure = MutableStateFlow(false)
    val failed = failure.asStateFlow()
    private val designBusy = MutableStateFlow(false)
    val designing = designBusy.asStateFlow()
    private val designFailure = MutableStateFlow<CourseDesignProblem?>(null)
    val designProblem = designFailure.asStateFlow()
    private val prepared = MutableStateFlow<PreparedPersonalDesign?>(null)
    val designQuote = prepared.asStateFlow()
    private var loading: Job? = null

    init { retry() }

    fun retry() {
        loading?.cancel()
        failure.value = false
        loading = viewModelScope.launch {
            try {
                source.observe().collect { current.value = it }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { failure.value = true }
        }
    }

    fun open(item: CourseItem, navigate: (CourseItem) -> Unit) {
        if (current.value?.unavailable?.contains(item.key) == true) return
        viewModelScope.launch {
            rememberOpened(item)
            navigate(item)
        }
    }

    fun advance(from: String, navigate: (CourseItem?) -> Unit) {
        val next = current.value?.nextAfter(from)
        viewModelScope.launch {
            next?.let { rememberOpened(it) }
            navigate(next)
        }
    }

    private suspend fun rememberOpened(item: CourseItem) {
        try { source.remember(item) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { /* navigation remains available */ }
    }

    fun designSettings(coachSettings: CoachSettings, fake: LlmClient?): CoachSettings? {
        if (fake != null) return CoachSettings(
            provider = fake.provider, language = coachSettings.language, sharing = DataSharing.all(fake.provider),
        )
        return coachSettings.takeIf {
            it.provider != Provider.NONE && it.sharing.profile && it.sharing.allows(it.provider) && clients.hasKey(it.provider)
        }
    }

    suspend fun prepare(base: PersonalCourse, config: CoachSettings?) {
        prepared.value = null
        if (config == null) return
        try {
            val pool = source.factPack(base, config)
            prepared.value = PreparedPersonalDesign(pool, CourseDesignRequest(pool.pack, config))
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { designFailure.value = CourseDesignProblem.PROVIDER }
    }

    fun retryPreparation(base: PersonalCourse, config: CoachSettings) {
        designFailure.value = null
        viewModelScope.launch { prepare(base, config) }
    }

    fun design(quote: PreparedPersonalDesign) {
        if (designBusy.value || prepared.value !== quote) return
        designBusy.value = true
        designFailure.value = null
        viewModelScope.launch {
            try {
                val fake = debugClient.value
                val config = designSettings(settings(), fake)
                if (config == null || config != quote.request.settings) {
                    designFailure.value = CourseDesignProblem.AUTH
                    return@launch
                }
                val client = fake ?: clients.createForCourse(config)
                designFailure.value = if (client == null) CourseDesignProblem.PROVIDER
                else designAndSave(client, quote.request) { source.persistDesign(it, quote.pool) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { designFailure.value = CourseDesignProblem.PROVIDER }
            finally { designBusy.value = false }
        }
    }

    companion object {
        fun factory(container: AppContainer) = viewModelFactory {
            initializer {
                PersonalCourseViewModel(
                    PersonalCourseSource(container.data, container.courses, container.progress, container.app),
                    container::effectiveCoachSettings, container.llmClients, container.debugCourseClient,
                )
            }
        }
    }
}

internal class PreparedPersonalDesign(val pool: PersonalCoursePool, val request: CourseDesignRequest) {
    val firstCall: String = formatUsd(request.firstCallMicros)
    val withRepair: String = formatUsd(request.withRepairMicros)
}

internal suspend fun designAndSave(
    client: LlmClient, request: CourseDesignRequest, save: suspend (DesignedCourse) -> Unit,
): CourseDesignProblem? {
    val result = CourseDesigner(client).design(request)
    result.course?.let { save(it) }
    return result.failure?.problem
}

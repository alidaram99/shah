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
    private val current = MutableStateFlow<PersonalLearning?>(null)
    val library = current.asStateFlow()
    private val failure = MutableStateFlow(false)
    val failed = failure.asStateFlow()
    private val designBusy = MutableStateFlow(false)
    val designing = designBusy.asStateFlow()
    private val designFailure = MutableStateFlow<CourseDesignProblem?>(null)
    val designProblem = designFailure.asStateFlow()
    private val prepared = MutableStateFlow<PreparedPersonalDesign?>(null)
    val designQuote = prepared.asStateFlow()
    private val exhausted = MutableStateFlow(false)
    val noMaterial = exhausted.asStateFlow()
    private var loading: Job? = null
    private var preparation: Job? = null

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

    fun open(course: PersonalCourse, item: CourseItem, navigate: (CourseItem, Boolean) -> Unit) {
        if (!course.canOpen(item)) return
        viewModelScope.launch {
            val practice = course.state(item) == CourseItemState.DONE
            if (!practice) rememberOpened(course, item)
            navigate(item, practice)
        }
    }

    fun advance(number: Int, from: String, navigate: (CourseItem?) -> Unit) {
        viewModelScope.launch {
            val active = current.value?.active?.takeIf { it.number == number }
            val refreshed = try {
                active?.let { source.refreshed(it) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { null }
            val next = refreshed?.next?.takeUnless { it.key == from }
            if (refreshed != null && next != null) {
                rememberOpened(refreshed, next)
            }
            navigate(next)
        }
    }

    private suspend fun rememberOpened(course: PersonalCourse, item: CourseItem) {
        try { source.remember(course, item) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { /* Navigation remains available when this visit cannot be saved. */ }
    }

    fun designSettings(coachSettings: CoachSettings, fake: LlmClient?): CoachSettings? {
        if (fake != null) return CoachSettings(
            provider = fake.provider, language = coachSettings.language, sharing = DataSharing.all(fake.provider),
        )
        return coachSettings.takeIf {
            it.provider != Provider.NONE && it.sharing.profile && it.sharing.allows(it.provider) && clients.hasKey(it.provider)
        }
    }

    fun prepare(base: PersonalCourse, config: CoachSettings?) {
        preparation?.cancel()
        prepared.value = null
        if (config == null) return
        preparation = viewModelScope.launch {
            try {
                val successor = if (base.complete) source.successor(base, config) else null
                if (base.complete && successor == null) {
                    exhausted.value = true
                    return@launch
                }
                val pool = successor?.pool ?: source.factPack(base, config)
                prepared.value = PreparedPersonalDesign(base, pool, CourseDesignRequest(pool.pack, config), successor)
                exhausted.value = false
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { designFailure.value = CourseDesignProblem.PROVIDER }
        }
    }

    fun retryPreparation(base: PersonalCourse, config: CoachSettings) {
        designFailure.value = null
        exhausted.value = false
        prepare(base, config)
    }

    fun nextByRules(base: PersonalCourse) {
        if (designBusy.value || !base.complete) return
        runDesign {
            val options = source.successor(base, null)
            if (options == null) exhausted.value = true
            else source.persistSuccessor(base, options, null)
            null
        }
    }

    fun design(quote: PreparedPersonalDesign) {
        if (designBusy.value || prepared.value !== quote) return
        runDesign {
            val fake = debugClient.value
            val config = designSettings(settings(), fake)
            if (config == null || config != quote.request.settings) return@runDesign CourseDesignProblem.AUTH
            if (!source.canDesign(quote.base)) return@runDesign CourseDesignProblem.PROVIDER
            val client = fake ?: clients.createForCourse(config) ?: return@runDesign CourseDesignProblem.PROVIDER
            designAndSave(client, quote.request) { design ->
                val next = quote.successor
                if (next != null) source.persistSuccessor(quote.base, next, design)
                else source.persistDesign(quote.base, design, quote.pool)
            }
        }
    }

    private fun runDesign(block: suspend () -> CourseDesignProblem?) {
        designBusy.value = true
        designFailure.value = null
        exhausted.value = false
        viewModelScope.launch {
            try { designFailure.value = block() }
            catch (e: CancellationException) { throw e }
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
internal class PreparedPersonalDesign(
    val base: PersonalCourse,
    val pool: PersonalCoursePool,
    val request: CourseDesignRequest,
    val successor: SuccessorOptions?,
) {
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

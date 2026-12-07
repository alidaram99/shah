package io.miro.shah.core.coach.trust

import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.config.Provider
import io.miro.shah.core.coach.llm.LlmClient
import io.miro.shah.core.coach.llm.LlmError
import io.miro.shah.core.coach.llm.LlmEvent
import io.miro.shah.core.coach.llm.LlmException
import io.miro.shah.core.coach.llm.LlmRequest
import io.miro.shah.core.coach.llm.ModelInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Wraps a provider client: every call is checked against the spending limits (reserve → call → settle), refused
 * without a network request when the provider is not allowed by the user, and recorded in the diagnostics.
 * All AI traffic of the app goes through this wrapper ([io.miro.shah.core.coach.llm.LlmClientFactory] applies it).
 */
class MeteredLlmClient(
    private val inner: LlmClient,
    private val settings: CoachSettings,
    private val guard: UsageGuard?,
    private val diagnostics: CoachDiagnostics?,
    private val clock: () -> Long = System::currentTimeMillis,
    private val enforceDailyCost: Boolean = true,
) : LlmClient {
    override val provider: Provider get() = inner.provider

    override fun stream(request: LlmRequest): Flow<LlmEvent> = flow {
        // Consent is checked here too (defence in depth): with the provider not allowed, nothing is built or sent.
        if (!request.connectionTest && !request.settings.sharing.allows(provider)) throw LlmException(LlmError.ConsentNeeded(provider))
        val model = request.settings.model
        val reservation = guard?.reserve(provider, model, request, enforceDailyCost)
        val start = clock()
        var started = false
        var completed: LlmEvent.Completed? = null
        try {
            inner.stream(request).collect { ev ->
                started = true
                if (ev is LlmEvent.Completed) completed = ev
                emit(ev)
            }
            val c = completed
            val cost = when {
                reservation == null -> c?.let { CoachPrices.estimate(provider, model, it.usage).micros } ?: 0
                c != null -> guard!!.settle(reservation, c.usage)
                else -> guard!!.release(reservation, started)
            }
            trace(model, start, c, null, cost)
        } catch (e: LlmException) {
            val cost = reservation?.let { guard!!.release(it, started) } ?: 0
            trace(model, start, null, "${e.error.kind}${e.error.status?.let { " $it" } ?: ""}", cost)
            throw e
        } catch (e: CancellationException) {
            val c = completed
            val cost = when {
                reservation == null -> 0
                c != null -> guard!!.settle(reservation, c.usage)
                else -> guard!!.release(reservation, started)
            }
            trace(model, start, c, "Cancelled", cost)
            throw e
        } catch (e: Exception) {
            val cost = reservation?.let { guard!!.release(it, started) } ?: 0
            trace(model, start, null, e.javaClass.simpleName, cost)
            throw e
        }
    }

    override suspend fun listModels(): List<ModelInfo> = inner.listModels()

    private fun trace(model: String, start: Long, c: LlmEvent.Completed?, error: String?, cost: Long) {
        diagnostics?.record(CallTrace(
            atMillis = start, provider = provider, model = model, endpoint = EndpointValidator.label(settings.baseUrl),
            latencyMs = clock() - start, inputTokens = c?.usage?.inputTokens ?: 0, outputTokens = c?.usage?.outputTokens ?: 0,
            toolCalls = c?.toolCalls?.map { it.name }.orEmpty() + c?.invalidToolCalls?.map { "${it.name}(invalid)" }.orEmpty(),
            stopReason = c?.stopReason?.name?.lowercase(), error = error, costMicros = cost,
        ))
    }
}

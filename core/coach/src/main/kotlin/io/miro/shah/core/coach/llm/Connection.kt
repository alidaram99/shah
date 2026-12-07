package io.miro.shah.core.coach.llm

import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.config.Provider
import io.miro.shah.core.coach.security.SecretStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withTimeout
import io.miro.shah.core.coach.trust.CoachDiagnostics
import io.miro.shah.core.coach.trust.EndpointValidator
import io.miro.shah.core.coach.trust.MeteredLlmClient
import io.miro.shah.core.coach.trust.UsageGuard
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import io.miro.shah.core.coach.course.CourseDesigner

/**
 * Builds the client for the chosen provider; the key is read from [secrets] at call time, never cached here.
 * Every client is wrapped in [MeteredLlmClient] (consent check, spending limits, diagnostics). A custom endpoint
 * that fails [EndpointValidator] is never used: [create] returns null and [endpointProblem] says why.
 */
class LlmClientFactory(
    private val secrets: SecretStore,
    private val http: OkHttpClient = CoachHttp.defaultOkHttp(),
    val guard: UsageGuard? = null,
    val diagnostics: CoachDiagnostics? = null,
) {
    private val courseHttp by lazy {
        http.newBuilder().readTimeout(CourseDesigner.CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS).build()
    }

    fun create(settings: CoachSettings): LlmClient? = create(settings, http)

    fun createForCourse(settings: CoachSettings): LlmClient? = create(settings, courseHttp, enforceDailyCost = false)

    private fun create(settings: CoachSettings, http: OkHttpClient, enforceDailyCost: Boolean = true): LlmClient? {
        if (endpointProblem(settings) != null) return null
        val base = EndpointValidator.normalisedOrNull(settings.baseUrl)
        val raw = when (settings.provider) {
            Provider.ANTHROPIC -> AnthropicClient({ secrets.get(Provider.ANTHROPIC) }, http, base)
            Provider.OPENAI -> OpenAiClient({ secrets.get(Provider.OPENAI) }, http, base)
            Provider.NONE -> null
        } ?: return null
        return MeteredLlmClient(raw, settings, guard, diagnostics, enforceDailyCost = enforceDailyCost)
    }

    /** Null when the endpoint is the official one or a valid custom URL. */
    fun endpointProblem(settings: CoachSettings): EndpointValidator.Problem? {
        val url = settings.baseUrl?.takeIf { it.isNotBlank() } ?: return null
        return (EndpointValidator.validate(url) as? EndpointValidator.Result.Invalid)?.problem
    }

    fun hasKey(provider: Provider): Boolean = provider != Provider.NONE && secrets.get(provider) != null
}

/** Result of S2 "Test connection". */
sealed interface ConnectionResult {
    data class Ok(val millis: Long, val model: String) : ConnectionResult
    data class Failed(val error: LlmError) : ConnectionResult
}

/**
 * Sends one tiny streamed request ("ping", 16 output tokens, no tools) with the chosen model. A completed
 * stream — even one cut by the 16-token cap — means key, model and quota are fine.
 */
class ConnectionTester(private val clock: () -> Long = System::currentTimeMillis) {
    suspend fun test(client: LlmClient, settings: CoachSettings, timeoutMs: Long = 30_000): ConnectionResult {
        val start = clock()
        return try {
            withTimeout(timeoutMs) {
                client.stream(LlmRequest(system = "", items = listOf(ChatItem.User("ping")), tools = emptyList(),
                    settings = settings, maxOutputTokens = 16, connectionTest = true)).collect()
            }
            ConnectionResult.Ok(clock() - start, settings.model)
        } catch (e: LlmException) {
            ConnectionResult.Failed(e.error)
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            ConnectionResult.Failed(LlmError.Timeout("no answer in ${timeoutMs / 1000} s"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ConnectionResult.Failed(LlmError.Unknown(null, e.javaClass.simpleName))
        }
    }
}

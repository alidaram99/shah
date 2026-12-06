package io.miro.shah.core.coach.llm

import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.config.Provider
import io.miro.shah.core.coach.security.SecretStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient

/** Builds the client for the chosen provider; the key is read from [secrets] at call time, never cached here. */
class LlmClientFactory(
    private val secrets: SecretStore,
    private val http: OkHttpClient = CoachHttp.defaultOkHttp(),
) {
    fun create(settings: CoachSettings): LlmClient? = when (settings.provider) {
        Provider.ANTHROPIC -> AnthropicClient({ secrets.get(Provider.ANTHROPIC) }, http, settings.baseUrl)
        Provider.OPENAI -> OpenAiClient({ secrets.get(Provider.OPENAI) }, http, settings.baseUrl)
        Provider.NONE -> null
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
                    settings = settings, maxOutputTokens = 16)).collect()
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

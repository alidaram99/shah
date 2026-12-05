package io.miro.shah.core.sources.http

import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** Polite identification sent on every request. Deliberately carries no personal information. */
const val SHAH_USER_AGENT = "Shah/0.1 (io.miro.shah)"

/**
 * Per-host politeness policy.
 *
 * @param minIntervalMillis minimum gap between the *start* of two requests to the host (requests are also
 *   strictly serialized per host: Lichess asks for "one request at a time", Chess.com allows unlimited
 *   *serial* access but may 429 parallel requests).
 * @param maxRetries retries for network errors and 5xx (not for 4xx).
 * @param baseBackoffMillis first retry delay; doubles each attempt, capped by [maxBackoffMillis].
 * @param defaultRateLimitMillis cooldown after a 429 without a usable `Retry-After` (Lichess: "wait one minute").
 */
data class HostPolicy(
    val minIntervalMillis: Long = 500,
    val maxRetries: Int = 2,
    val baseBackoffMillis: Long = 1_000,
    val maxBackoffMillis: Long = 30_000,
    val defaultRateLimitMillis: Long = 60_000,
) {
    companion object {
        val CHESS_COM = HostPolicy(minIntervalMillis = 300)
        val LICHESS = HostPolicy(minIntervalMillis = 1_000)
        val TABLEBASE = HostPolicy(minIntervalMillis = 250)
    }
}

/** Raw HTTP outcome before decoding (body as text). */
internal sealed interface RawOutcome {
    data class Body(val text: String, val validators: Validators) : RawOutcome
    data class Mapped(val result: SourceResult<Nothing>) : RawOutcome
}

/**
 * Small shared HTTP layer: User-Agent, per-host serialization + spacing, retry with exponential backoff
 * (honouring `Retry-After`), a remembered cooldown after `429` (later calls fail fast with
 * [SourceResult.RateLimited] instead of hammering the host), and conditional requests via [Validators].
 *
 * One instance should be shared by all clients of the app so the politeness state is global.
 */
class SourceHttpClient(
    okHttp: OkHttpClient = defaultOkHttp(),
    private val userAgent: String = SHAH_USER_AGENT,
    private val clock: () -> Long = System::currentTimeMillis,
    private val sleeper: suspend (Long) -> Unit = { delay(it) },
) {
    private val ok: OkHttpClient = okHttp
    private val gates = HashMap<String, Gate>()

    private class Gate {
        val mutex = Mutex()
        var lastStart = Long.MIN_VALUE / 2
        var cooldownUntil = 0L
    }

    private fun gate(host: String): Gate = synchronized(gates) { gates.getOrPut(host) { Gate() } }

    /** Epoch millis until which [host] is in a 429 cooldown (0 if none). Useful for UI/WorkManager scheduling. */
    fun cooldownUntil(host: String): Long = gate(host).cooldownUntil

    internal suspend fun get(
        url: HttpUrl,
        policy: HostPolicy,
        validators: Validators = Validators.NONE,
        accept: String = "application/json",
        bearerToken: String? = null,
    ): RawOutcome {
        val gate = gate(url.host)
        return gate.mutex.withLock { execute(url, policy, validators, accept, bearerToken, gate) }
    }

    private suspend fun execute(
        url: HttpUrl,
        policy: HostPolicy,
        validators: Validators,
        accept: String,
        bearerToken: String?,
        gate: Gate,
    ): RawOutcome {
        var attempt = 0
        while (true) {
            val now = clock()
            if (gate.cooldownUntil > now) return RawOutcome.Mapped(SourceResult.RateLimited(gate.cooldownUntil))
            val wait = gate.lastStart + policy.minIntervalMillis - now
            if (wait > 0) sleeper(wait)
            gate.lastStart = clock()

            val request = Request.Builder().url(url).get()
                .header("User-Agent", userAgent)
                .header("Accept", accept)
                .apply {
                    validators.etag?.let { header("If-None-Match", it) }
                    validators.lastModified?.let { header("If-Modified-Since", it) }
                    bearerToken?.takeIf { it.isNotBlank() }?.let { header("Authorization", "Bearer $it") }
                }
                .build()

            val outcome: Any = try {
                ok.newCall(request).await().use { resp -> classify(resp, policy, gate) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                e
            }

            val retryDelay: Long? = when (outcome) {
                is IOException -> backoff(policy, attempt)
                is Retryable -> outcome.retryAfterMillis ?: backoff(policy, attempt)
                else -> null
            }
            if (retryDelay != null && attempt < policy.maxRetries) {
                attempt++
                sleeper(retryDelay)
                continue
            }
            return when (outcome) {
                is RawOutcome -> outcome
                is IOException -> RawOutcome.Mapped(SourceResult.Failure("network: ${outcome.message}", 0, outcome))
                is Retryable -> RawOutcome.Mapped(SourceResult.Failure("HTTP ${outcome.status}", outcome.status))
                else -> error("unexpected outcome $outcome")
            }
        }
    }

    private class Retryable(val status: Int, val retryAfterMillis: Long?)

    private fun classify(resp: Response, policy: HostPolicy, gate: Gate): Any {
        val code = resp.code
        return when {
            code in 200..299 -> RawOutcome.Body(
                resp.body?.string().orEmpty(),
                Validators(resp.header("ETag"), resp.header("Last-Modified")),
            )
            code == 304 -> RawOutcome.Mapped(SourceResult.NotModified)
            code == 404 || code == 410 -> RawOutcome.Mapped(SourceResult.NotFound)
            code == 401 || code == 403 -> RawOutcome.Mapped(SourceResult.Unauthorized(code))
            code == 429 -> {
                val until = clock() + (retryAfterMillis(resp.header("Retry-After"), clock()) ?: policy.defaultRateLimitMillis)
                gate.cooldownUntil = until
                RawOutcome.Mapped(SourceResult.RateLimited(until))
            }
            code >= 500 -> Retryable(code, retryAfterMillis(resp.header("Retry-After"), clock())?.coerceAtMost(policy.maxBackoffMillis))
            else -> RawOutcome.Mapped(SourceResult.Failure("HTTP $code", code))
        }
    }

    private fun backoff(policy: HostPolicy, attempt: Int): Long =
        (policy.baseBackoffMillis shl attempt.coerceAtMost(20)).coerceAtMost(policy.maxBackoffMillis)

    companion object {
        fun defaultOkHttp(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(90, TimeUnit.SECONDS)
            .build()

        /** `Retry-After` as delta-seconds or HTTP-date → millis from [now]; null if absent/unparsable. */
        internal fun retryAfterMillis(value: String?, now: Long): Long? {
            val v = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            v.toLongOrNull()?.let { return (it.coerceAtLeast(0)) * 1000 }
            return runCatching {
                val fmt = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US)
                (fmt.parse(v)!!.time - now).coerceAtLeast(0)
            }.getOrNull()
        }
    }
}

internal suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { runCatching { cancel() } }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (!cont.isCancelled) cont.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            cont.resume(response) { _, _, _ -> response.close() }
        }
    })
}

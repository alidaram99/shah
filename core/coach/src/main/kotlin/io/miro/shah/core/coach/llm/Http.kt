package io.miro.shah.core.coach.llm

import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.BufferedSource

internal val CoachJson = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }
internal val JSON_MEDIA = "application/json".toMediaType()

object CoachHttp {
    /** One client for both providers. Long read timeout: a thinking model can be silent for a while mid-stream. */
    fun defaultOkHttp(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()
}

/** One Server-Sent Event. */
internal data class SseEvent(val event: String?, val data: String)

/** Minimal SSE reader (W3C rules we need: `event:`/`data:` fields, comments, blank-line dispatch). */
internal class SseReader(private val source: BufferedSource) {
    fun next(): SseEvent? {
        var event: String? = null
        val data = StringBuilder()
        var hasData = false
        while (true) {
            val line = source.readUtf8Line() ?: return if (hasData) SseEvent(event, data.toString()) else null
            when {
                line.isEmpty() -> if (hasData) return SseEvent(event, data.toString()) else event = null
                line.startsWith(":") -> Unit
                else -> {
                    val colon = line.indexOf(':')
                    val field = if (colon < 0) line else line.substring(0, colon)
                    var value = if (colon < 0) "" else line.substring(colon + 1)
                    if (value.startsWith(" ")) value = value.substring(1)
                    when (field) {
                        "event" -> event = value
                        "data" -> { if (hasData) data.append('\n'); data.append(value); hasData = true }
                    }
                }
            }
        }
    }
}

/** Turns provider SSE events into [LlmEvent]s; [finish] is called at end of stream (throws if incomplete). */
internal interface SseHandler {
    fun onEvent(event: SseEvent, emit: (LlmEvent) -> Unit)
    fun finish(emit: (LlmEvent) -> Unit)
}

/**
 * Runs [request] and streams its SSE body through [handler]. Cancelling the collector cancels the OkHttp call.
 * HTTP errors go through [mapHttp]; I/O errors are classified by [ioError].
 */
internal fun sseFlow(
    client: OkHttpClient,
    request: Request,
    mapHttp: (code: Int, headers: Headers, body: String) -> LlmError,
    handler: () -> SseHandler,
): Flow<LlmEvent> = callbackFlow {
    val call = client.newCall(request)
    call.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            close(if (call.isCanceled()) CancellationException("cancelled") else LlmException(ioError(e), e))
        }

        override fun onResponse(call: Call, response: Response) {
            response.use { resp ->
                try {
                    if (!resp.isSuccessful) {
                        close(LlmException(mapHttp(resp.code, resp.headers, resp.body?.string().orEmpty())))
                        return
                    }
                    val h = handler()
                    val reader = SseReader(resp.body!!.source())
                    val emit: (LlmEvent) -> Unit = { trySendBlocking(it) }
                    while (true) {
                        val ev = reader.next() ?: break
                        h.onEvent(ev, emit)
                    }
                    h.finish(emit)
                    close()
                } catch (e: LlmException) {
                    close(e)
                } catch (e: IOException) {
                    close(if (call.isCanceled()) CancellationException("cancelled") else LlmException(ioError(e), e))
                } catch (e: Exception) {
                    close(LlmException(LlmError.Unknown(null, e.message), e))
                }
            }
        }
    })
    awaitClose { call.cancel() }
}

internal suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) { cont.resumeWithException(e) }
        override fun onResponse(call: Call, response: Response) { cont.resume(response) }
    })
}

/** GET returning the body, or throwing [LlmException]. */
internal suspend fun OkHttpClient.getJson(request: Request, mapHttp: (Int, Headers, String) -> LlmError): String {
    val resp = try { newCall(request).await() } catch (e: IOException) { throw LlmException(ioError(e), e) }
    resp.use {
        val body = it.body?.string().orEmpty()
        if (!it.isSuccessful) throw LlmException(mapHttp(it.code, it.headers, body))
        return body
    }
}

internal fun ioError(e: IOException): LlmError = when (e) {
    is UnknownHostException, is ConnectException, is NoRouteToHostException -> LlmError.NoNetwork(e.javaClass.simpleName)
    is SocketTimeoutException -> LlmError.Timeout(e.message)
    is InterruptedIOException -> LlmError.Timeout(e.message)
    else -> LlmError.NoNetwork(e.message)
}

/** Parses `{"error": {"type": ..., "code": ..., "message": ...}}` (both providers use this envelope). */
internal data class ErrorBody(val type: String?, val code: String?, val message: String?)

internal fun parseErrorBody(body: String): ErrorBody = try {
    val err = CoachJson.parseToJsonElement(body).jsonObject["error"] as? JsonObject
    ErrorBody(
        err?.get("type")?.jsonPrimitive?.contentOrNull,
        err?.get("code")?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() },
        err?.get("message")?.jsonPrimitive?.contentOrNull,
    )
} catch (_: Exception) {
    ErrorBody(null, null, body.take(200).ifBlank { null })
}

internal fun retryAfterSeconds(headers: Headers): Long? = headers["retry-after"]?.trim()?.toDoubleOrNull()?.toLong()

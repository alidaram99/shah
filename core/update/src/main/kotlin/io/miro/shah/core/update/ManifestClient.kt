package io.miro.shah.core.update

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed interface ManifestResult {
    data class Found(val manifest: UpdateManifest) : ManifestResult
    /** 404: no release published yet (or no update.json asset). Treated as "up to date". */
    data object NoRelease : ManifestResult
    data class Error(val failure: UpdateFailure) : ManifestResult
}

/**
 * Fetches `update.json` from the stable "latest release asset" URL. GitHub answers with a 302 to its CDN,
 * which OkHttp follows. These asset downloads are not counted against the REST API's 60 requests/hour
 * unauthenticated limit (which is per IP and easy to hit behind mobile carrier NAT); we still handle
 * 403/429 defensively.
 */
class ManifestClient(
    private val http: OkHttpClient,
    private val manifestUrl: String,
    private val expectedApplicationId: String,
    private val userAgent: String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val requireHttps: Boolean = true,
) {
    suspend fun fetch(): ManifestResult {
        val request = Request.Builder()
            .url(manifestUrl)
            .header("User-Agent", userAgent)
            .header("Accept", "application/json, application/octet-stream")
            .header("Cache-Control", "no-cache")
            .build()
        val response = try {
            http.newCall(request).await()
        } catch (e: IOException) {
            return ManifestResult.Error(UpdateFailure.Offline)
        }
        response.use { r ->
            return when {
                r.code == 404 -> ManifestResult.NoRelease
                r.code == 429 || (r.code == 403 && r.header("X-RateLimit-Remaining") == "0") ->
                    ManifestResult.Error(UpdateFailure.RateLimited(retryAt(r)))
                !r.isSuccessful -> ManifestResult.Error(UpdateFailure.Http(r.code))
                else -> {
                    val body = try {
                        r.body?.let { b ->
                            if (b.contentLength() > MAX_MANIFEST_BYTES) null else b.string()
                        }
                    } catch (e: IOException) {
                        return ManifestResult.Error(UpdateFailure.Offline)
                    } ?: return ManifestResult.Error(UpdateFailure.InvalidManifest("empty or too large"))
                    if (body.length > MAX_MANIFEST_BYTES) {
                        return ManifestResult.Error(UpdateFailure.InvalidManifest("too large"))
                    }
                    try {
                        ManifestResult.Found(UpdateManifestParser.parse(body, expectedApplicationId, requireHttps))
                    } catch (e: InvalidManifestException) {
                        ManifestResult.Error(UpdateFailure.InvalidManifest(e.message ?: "invalid"))
                    }
                }
            }
        }
    }

    private fun retryAt(r: Response): Long {
        val now = clock()
        r.header("Retry-After")?.trim()?.toLongOrNull()?.let { return now + it * 1000 }
        r.header("X-RateLimit-Reset")?.trim()?.toLongOrNull()?.let { epochSec ->
            val at = epochSec * 1000
            if (at > now) return at
        }
        return now + DEFAULT_COOLDOWN_MS
    }

    companion object {
        const val MAX_MANIFEST_BYTES = 64 * 1024
        const val DEFAULT_COOLDOWN_MS = 60 * 60 * 1000L
    }
}

/** Suspends on an OkHttp call; cancelling the coroutine cancels the call. */
internal suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { runCatching { cancel() } }
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) {
            cont.resume(response) { _, _, _ -> response.close() }
        }

        override fun onFailure(call: Call, e: IOException) {
            if (cont.isActive) cont.resumeWithException(e)
        }
    })
}

package io.miro.shah.core.update

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

sealed interface DownloadResult {
    data class Success(val file: File) : DownloadResult
    data class Failed(val failure: UpdateFailure) : DownloadResult
}

/**
 * Downloads the APK into [dir] (the app's cache: `cacheDir/updates`), hashing while streaming.
 * Resumes a partial `.part` file with an HTTP Range request. The file only gets its final name after the
 * size and SHA-256 match the manifest; a mismatch deletes it.
 */
class ApkDownloader(
    private val http: OkHttpClient,
    private val dir: File,
    private val userAgent: String,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val freeSpace: (File) -> Long = { it.usableSpace },
) {
    fun finalFile(info: UpdateInfo) = File(dir, "shah-${info.versionCode}.apk")
    private fun partFile(info: UpdateInfo) = File(dir, "shah-${info.versionCode}.apk.part")

    suspend fun download(info: UpdateInfo, onProgress: (done: Long, total: Long) -> Unit): DownloadResult =
        withContext(io) {
            dir.mkdirs()
            val target = finalFile(info)
            if (target.isFile) {
                if (target.length() == info.sizeBytes && sha256Hex(target) == info.sha256) {
                    onProgress(info.sizeBytes, info.sizeBytes)
                    return@withContext DownloadResult.Success(target)
                }
                target.delete()
            }
            val part = partFile(info)
            if (part.length() > info.sizeBytes) part.delete()

            val first = attempt(info, part, onProgress)
            if (first !== RESTART) return@withContext first
            // The server rejected or ignored our Range request: start over once from byte 0.
            part.delete()
            val second = attempt(info, part, onProgress)
            if (second === RESTART) DownloadResult.Failed(UpdateFailure.Http(416)) else second
        }

    private suspend fun attempt(
        info: UpdateInfo,
        part: File,
        onProgress: (Long, Long) -> Unit,
    ): DownloadResult {
        val already = if (part.isFile) part.length() else 0L
        val needed = info.sizeBytes - already + STORAGE_MARGIN_BYTES
        if (freeSpace(dir) < needed) return DownloadResult.Failed(UpdateFailure.NotEnoughStorage(needed))

        val req = Request.Builder().url(info.apkUrl).header("User-Agent", userAgent).apply {
            if (already > 0) header("Range", "bytes=$already-")
        }.build()
        val response = try {
            http.newCall(req).await()
        } catch (e: IOException) {
            return DownloadResult.Failed(UpdateFailure.Offline)
        }
        response.use { r ->
            if (r.code == 416) return RESTART
            if (r.code == 429 || r.code == 403) return DownloadResult.Failed(UpdateFailure.Http(r.code))
            if (!r.isSuccessful) return DownloadResult.Failed(UpdateFailure.Http(r.code))
            val resuming = already > 0 && r.code == 206 &&
                r.header("Content-Range")?.startsWith("bytes $already-") == true
            if (already > 0 && !resuming && r.code == 206) return RESTART

            val digest = MessageDigest.getInstance("SHA-256")
            var done = 0L
            if (resuming) {
                part.inputStream().use { input -> done = feed(input, digest) }
            }
            val body = r.body ?: return DownloadResult.Failed(UpdateFailure.Http(r.code))
            try {
                FileOutputStream(part, resuming).use { out ->
                    body.byteStream().use { input ->
                        val buf = ByteArray(BUFFER)
                        var lastReported = -1L
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            done += n
                            if (done > info.sizeBytes) {
                                part.delete()
                                return DownloadResult.Failed(UpdateFailure.SizeMismatch(info.sizeBytes, done))
                            }
                            out.write(buf, 0, n)
                            digest.update(buf, 0, n)
                            if (done - lastReported >= PROGRESS_STEP || done == info.sizeBytes) {
                                lastReported = done
                                onProgress(done, info.sizeBytes)
                            }
                        }
                    }
                }
            } catch (e: IOException) {
                // Keep the .part file: the next attempt resumes with a Range request.
                if (isOutOfSpace(e)) return DownloadResult.Failed(UpdateFailure.NotEnoughStorage(info.sizeBytes - done))
                return DownloadResult.Failed(UpdateFailure.Offline)
            }
            if (done != info.sizeBytes) {
                // Connection closed early without an exception: treat as a network interruption.
                return DownloadResult.Failed(UpdateFailure.Offline)
            }
            val actual = digest.digest().toHex()
            if (actual != info.sha256) {
                part.delete()
                return DownloadResult.Failed(UpdateFailure.ChecksumMismatch(info.sha256, actual))
            }
            val target = finalFile(info)
            if (!part.renameTo(target)) {
                part.delete()
                return DownloadResult.Failed(UpdateFailure.NotEnoughStorage(info.sizeBytes))
            }
            return DownloadResult.Success(target)
        }
    }

    /** Deletes downloaded/partial APKs for versions that are not newer than the installed one. */
    fun cleanup(keepAboveVersionCode: Long) {
        dir.listFiles()?.forEach { f ->
            val code = NAME.matchEntire(f.name)?.groupValues?.get(1)?.toLongOrNull()
            if (code == null || code <= keepAboveVersionCode) f.delete()
        }
    }

    private fun isOutOfSpace(e: IOException) = e.message?.contains("ENOSPC") == true ||
        e.message?.contains("No space left", ignoreCase = true) == true

    companion object {
        /** SCREENS.md: "Free 30 MB and try again." */
        const val STORAGE_MARGIN_BYTES = 30L * 1024 * 1024
        private const val BUFFER = 64 * 1024
        private const val PROGRESS_STEP = 256L * 1024
        private val NAME = Regex("""^shah-(\d+)\.apk(?:\.part)?$""")
        private val RESTART = DownloadResult.Failed(UpdateFailure.Http(-1))

        fun sha256Hex(file: File): String {
            val d = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { feed(it, d) }
            return d.digest().toHex()
        }

        private fun feed(input: java.io.InputStream, d: MessageDigest): Long {
            val buf = ByteArray(BUFFER)
            var total = 0L
            while (true) {
                val n = input.read(buf)
                if (n < 0) return total
                d.update(buf, 0, n)
                total += n
            }
        }

        internal fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
    }
}

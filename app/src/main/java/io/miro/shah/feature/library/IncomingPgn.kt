package io.miro.shah.feature.library

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import io.miro.shah.core.data.library.PgnDecoder
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** PGN handed to Shah from outside the import screen: a file (bytes + name) or text (paste, share). */
sealed interface IncomingPgn {
    data class File(val bytes: ByteArray, val name: String?) : IncomingPgn {
        override fun equals(other: Any?) = other is File && other.name == name && other.bytes.contentEquals(bytes)
        override fun hashCode() = 31 * bytes.contentHashCode() + (name?.hashCode() ?: 0)
    }
    data class Text(val text: String) : IncomingPgn
    /** The file could not be read (permission lost, too large, gone). */
    data class Unreadable(val tooLarge: Boolean) : IncomingPgn
}

/**
 * A5: the one waiting PGN (from "Open with", "Share" or the file picker). The import screen takes it; a new one
 * replaces an old one. Process-wide; never persisted (shared content stays in memory only).
 */
object IncomingImports {
    private val _pending = MutableStateFlow<IncomingPgn?>(null)
    val pending: StateFlow<IncomingPgn?> = _pending.asStateFlow()

    fun offer(pgn: IncomingPgn) { _pending.value = pgn }

    /** Hands the waiting PGN to one consumer. */
    fun take(): IncomingPgn? = _pending.value.also { _pending.value = null }
}

/** Reading PGN out of Android intents and document URIs. */
object PgnIntents {
    /** Internal link the shell turns into the import route once onboarding is done. */
    const val IMPORT_LINK = "shah://import"

    private val pgnTypes = setOf("application/x-chess-pgn", "application/vnd.chess-pgn", "application/x-pgn")

    /** True for VIEW of a document and SEND of text or a file (the filters in the manifest). */
    fun isImport(intent: Intent?): Boolean {
        intent ?: return false
        return when (intent.action) {
            Intent.ACTION_VIEW -> intent.data?.scheme in setOf(ContentResolver.SCHEME_CONTENT, ContentResolver.SCHEME_FILE)
            Intent.ACTION_SEND -> intent.hasExtra(Intent.EXTRA_TEXT) || intent.hasExtra(Intent.EXTRA_STREAM)
            else -> false
        }
    }

    fun isPgnType(type: String?): Boolean = type?.lowercase() in pgnTypes

    /** Reads the intent's PGN (off the main thread). Null when the intent carries nothing usable. */
    suspend fun read(context: Context, intent: Intent): IncomingPgn? = withContext(Dispatchers.IO) {
        when (intent.action) {
            Intent.ACTION_VIEW -> intent.data?.let { readUri(context, it) }
            Intent.ACTION_SEND -> {
                val stream = streamUri(intent)
                if (stream != null) readUri(context, stream)
                else intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.takeIf { it.isNotBlank() }?.let(IncomingPgn::Text)
            }
            else -> null
        }
    }

    @Suppress("DEPRECATION")
    private fun streamUri(intent: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri

    /** A document chosen in the file picker or opened from another app; at most 16 MiB. */
    suspend fun readUri(context: Context, uri: Uri): IncomingPgn = withContext(Dispatchers.IO) {
        try {
            val name = displayName(context, uri)
            val bytes = context.contentResolver.openInputStream(uri)?.use { readCapped(it, PgnDecoder.MAX_BYTES) }
                ?: return@withContext IncomingPgn.Unreadable(tooLarge = false)
            bytes?.let { IncomingPgn.File(it, name) } ?: IncomingPgn.Unreadable(tooLarge = true)
        } catch (_: SecurityException) {
            IncomingPgn.Unreadable(tooLarge = false)
        } catch (_: java.io.IOException) {
            IncomingPgn.Unreadable(tooLarge = false)
        } catch (_: IllegalArgumentException) {
            IncomingPgn.Unreadable(tooLarge = false)
        }
    }

    /** Null when the stream is longer than [max]. */
    fun readCapped(input: InputStream, max: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > max) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun displayName(context: Context, uri: Uri): String? =
        if (uri.scheme == ContentResolver.SCHEME_FILE) uri.lastPathSegment
        else context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
}

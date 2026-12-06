package io.miro.shah.core.data.importer

import java.io.BufferedInputStream
import java.io.InputStream
import java.io.Reader
import java.util.zip.GZIPInputStream

/**
 * Streams a bundle (pull style): the top-level object is scanned once, every top-level value except `games` is
 * kept as raw JSON text (small), and each element of `games` is returned by [nextGame] as raw text when asked.
 * Memory therefore stays at one game plus the header, so a 50 MB raw bundle is fine (FORMAT §1).
 *
 * Use: [begin] (header keys up to the `games` array — the exporter writes all of them first), then [nextGame]
 * until it returns null, then [finish] for the complete header (including any keys after `games`).
 */
internal class BundleReader(private val reader: Reader) {
    private val buf = CharArray(1 shl 16)
    private var len = 0
    private var pos = 0
    private val header = LinkedHashMap<String, String>()
    private var inGames = false
    private var gamesFirst = true
    private var objectClosed = false

    class FormatException(message: String) : Exception(message)

    /** Reads header keys until the `games` array starts (or the object ends). */
    fun begin(): Map<String, String> {
        skipWs()
        expect('{')
        skipWs()
        if (peek() == '}') { next(); objectClosed = true; return header }
        readMembers(stopAtGames = true)
        return header
    }

    /** The next game element as raw JSON, or null at the end of the `games` array. */
    fun nextGame(): String? {
        if (!inGames) return null
        skipWs()
        if (gamesFirst) {
            gamesFirst = false
            if (peek() == ']') { next(); endGames(); return null }
        } else {
            when (val c = next()) {
                ',' -> skipWs()
                ']' -> { endGames(); return null }
                else -> throw FormatException("expected ',' or ']' in games, got '$c'")
            }
        }
        val sb = StringBuilder(4096)
        captureValue(sb)
        return sb.toString()
    }

    /** Skips any games not read yet and reads the remaining header keys. */
    fun finish(): Map<String, String> {
        while (inGames) nextGame()
        return header
    }

    private fun endGames() {
        inGames = false
        header["games"] = "[]"
        skipWs()
        when (val c = next()) {
            ',' -> readMembers(stopAtGames = false)
            '}' -> objectClosed = true
            else -> throw FormatException("expected ',' or '}' after games, got '$c'")
        }
    }

    private fun readMembers(stopAtGames: Boolean) {
        while (true) {
            skipWs()
            val key = readString()
            skipWs(); expect(':'); skipWs()
            if (stopAtGames && key == "games" && peek() == '[') {
                next()
                inGames = true
                return
            }
            val sb = StringBuilder()
            captureValue(sb)
            header[key] = sb.toString()
            skipWs()
            when (val c = next()) {
                ',' -> continue
                '}' -> { objectClosed = true; return }
                else -> throw FormatException("expected ',' or '}' at top level, got '$c'")
            }
        }
    }

    /** Copies one complete JSON value (object, array, string or literal) into [out]. */
    private fun captureValue(out: StringBuilder) {
        when (peek()) {
            '"' -> captureString(out)
            '{', '[' -> {
                var depth = 0
                while (true) {
                    val c = peek()
                    if (c == '"') { captureString(out); continue }
                    next(); out.append(c)
                    when (c) {
                        '{', '[' -> depth++
                        '}', ']' -> { depth--; if (depth == 0) return }
                    }
                }
            }
            else -> while (true) {
                val c = peekOrEnd() ?: return
                if (c == ',' || c == '}' || c == ']' || c.isWhitespace()) return
                next(); out.append(c)
            }
        }
    }

    private fun captureString(out: StringBuilder) {
        out.append(next()) // opening quote
        while (true) {
            val c = next()
            out.append(c)
            if (c == '\\') out.append(next()) else if (c == '"') return
        }
    }

    private fun readString(): String {
        expect('"')
        val sb = StringBuilder()
        while (true) {
            val c = next()
            if (c == '"') return sb.toString()
            if (c == '\\') {
                when (val e = next()) {
                    'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r')
                    'b' -> sb.append('\b'); 'f' -> sb.append('\u000C')
                    'u' -> sb.append(String(CharArray(4) { next() }).toInt(16).toChar())
                    else -> sb.append(e)
                }
            } else sb.append(c)
        }
    }

    private fun fill(): Boolean {
        if (pos < len) return true
        len = reader.read(buf, 0, buf.size)
        pos = 0
        return len > 0
    }

    private fun peekOrEnd(): Char? = if (fill()) buf[pos] else null
    private fun peek(): Char = peekOrEnd() ?: throw FormatException("unexpected end of file")
    private fun next(): Char = peek().also { pos++ }
    private fun expect(c: Char) {
        val got = next()
        if (got != c) throw FormatException("expected '$c', got '$got'")
    }

    private fun skipWs() {
        while (true) {
            val c = peekOrEnd() ?: return
            if (!c.isWhitespace()) return
            pos++
        }
    }

    companion object {
        /** Opens a bundle stream: gzip (magic 1f 8b) is decompressed, plain JSON is accepted as is. */
        fun open(input: InputStream): Reader {
            val bin = BufferedInputStream(input, 1 shl 16)
            bin.mark(2)
            val b1 = bin.read(); val b2 = bin.read()
            bin.reset()
            val stream = if (b1 == 0x1f && b2 == 0x8b) GZIPInputStream(bin, 1 shl 16) else bin
            return stream.bufferedReader(Charsets.UTF_8)
        }
    }
}

package io.miro.shah.core.data.library

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** Text encodings a PGN file can be read as (the chooser offers exactly these). */
enum class PgnEncoding(val charsetName: String) {
    UTF_8("UTF-8"),
    UTF_16LE("UTF-16LE"),
    UTF_16BE("UTF-16BE"),
    /** ISO-8859-1. */
    LATIN_1("ISO-8859-1"),
    /** Western European Windows text (what most older Windows chess programs wrote). */
    WINDOWS_1252("windows-1252"),
    /** Arabic Windows text. */
    WINDOWS_1256("windows-1256");

    val charset: Charset get() = Charset.forName(charsetName)
}

/** Decoded PGN text plus how it was decoded. */
data class DecodedPgn(
    val text: String,
    val encoding: PgnEncoding,
    /** The file started with a byte-order mark (stripped from [text]). */
    val hadBom: Boolean,
    /** False when the choice was a guess between legacy code pages (the UI then offers the chooser up front). */
    val confident: Boolean,
)

/**
 * Turns the bytes of a PGN file into text (C4). Order: byte-order mark (UTF-8, UTF-16 LE/BE); strict UTF-8;
 * UTF-16 without BOM (many NULs in alternate positions); otherwise a legacy code page: Arabic Windows-1256 when
 * the non-ASCII bytes come in runs (Arabic words) and decode to Arabic letters, else Windows-1252 (a superset of
 * Latin-1 for printable text). The user can always force another [PgnEncoding].
 */
object PgnDecoder {
    const val MAX_BYTES = 16 * 1024 * 1024

    fun decode(bytes: ByteArray, forced: PgnEncoding? = null): DecodedPgn {
        if (forced != null) {
            val (bomLen, _) = bom(bytes)
            val body = if (bomLen > 0 && bomMatches(bytes, forced)) bytes.copyOfRange(bomLen, bytes.size) else bytes
            return DecodedPgn(String(body, forced.charset).removePrefix("﻿"), forced, bomLen > 0, confident = true)
        }
        val (bomLen, bomEncoding) = bom(bytes)
        if (bomEncoding != null) {
            return DecodedPgn(String(bytes, bomLen, bytes.size - bomLen, bomEncoding.charset), bomEncoding, hadBom = true, confident = true)
        }
        strictUtf8(bytes)?.let { return DecodedPgn(it, PgnEncoding.UTF_8, hadBom = false, confident = true) }
        utf16WithoutBom(bytes)?.let { enc -> return DecodedPgn(String(bytes, enc.charset), enc, hadBom = false, confident = true) }
        val arabic = looksArabic(bytes)
        val enc = if (arabic) PgnEncoding.WINDOWS_1256 else PgnEncoding.WINDOWS_1252
        return DecodedPgn(String(bytes, enc.charset), enc, hadBom = false, confident = false)
    }

    private fun bom(b: ByteArray): Pair<Int, PgnEncoding?> = when {
        b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte() -> 3 to PgnEncoding.UTF_8
        b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte() -> 2 to PgnEncoding.UTF_16LE
        b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte() -> 2 to PgnEncoding.UTF_16BE
        else -> 0 to null
    }

    private fun bomMatches(b: ByteArray, enc: PgnEncoding) = bom(b).second == enc

    private fun strictUtf8(bytes: ByteArray): String? = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) {
        null
    }

    /** PGN is mostly ASCII: in UTF-16 every other byte is 0. */
    private fun utf16WithoutBom(b: ByteArray): PgnEncoding? {
        if (b.size < 8) return null
        val n = minOf(b.size - b.size % 2, 4096)
        var evenZero = 0; var oddZero = 0
        for (i in 0 until n step 2) {
            if (b[i] == 0.toByte()) evenZero++
            if (b[i + 1] == 0.toByte()) oddZero++
        }
        val pairs = n / 2
        return when {
            oddZero > pairs * 0.4 && evenZero < pairs * 0.05 -> PgnEncoding.UTF_16LE
            evenZero > pairs * 0.4 && oddZero < pairs * 0.05 -> PgnEncoding.UTF_16BE
            else -> null
        }
    }

    /**
     * Arabic text in Windows-1256 is runs of high bytes (letters are 0xC1–0xFE); accented Latin names in
     * Windows-1252 are mostly single high bytes between ASCII letters ("Müller", "Đukić").
     */
    internal fun looksArabic(b: ByteArray): Boolean {
        var high = 0; var inRuns = 0; var arabicLetters = 0
        val cp1256 = PgnEncoding.WINDOWS_1256.charset
        for (i in b.indices) {
            val v = b[i].toInt() and 0xFF
            if (v < 0x80) continue
            high++
            val prevHigh = i > 0 && (b[i - 1].toInt() and 0xFF) >= 0x80
            val nextHigh = i + 1 < b.size && (b[i + 1].toInt() and 0xFF) >= 0x80
            if (prevHigh || nextHigh) inRuns++
            val ch = String(byteArrayOf(b[i]), cp1256)[0]
            if (ch in '؀'..'ۿ') arabicLetters++
        }
        if (high == 0) return false
        return inRuns >= high * 0.6 && arabicLetters >= high * 0.6
    }
}

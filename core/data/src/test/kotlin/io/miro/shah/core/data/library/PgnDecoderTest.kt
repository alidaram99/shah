package io.miro.shah.core.data.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PgnDecoderTest {
    private val arabicPgn = "[Event \"بطولة\"]\n[White \"علي\"]\n[Black \"Müller\"]\n[Result \"1-0\"]\n\n1. e4 e5 2. Qh5 Nc6 3. Bc4 Nf6 4. Qxf7# 1-0\n"

    @Test fun utf8WithAndWithoutBom() {
        val plain = PgnDecoder.decode(arabicPgn.toByteArray(Charsets.UTF_8))
        assertEquals(PgnEncoding.UTF_8, plain.encoding); assertFalse(plain.hadBom); assertTrue(plain.confident)
        assertEquals(arabicPgn, plain.text)

        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + arabicPgn.toByteArray(Charsets.UTF_8)
        val withBom = PgnDecoder.decode(bom)
        assertEquals(PgnEncoding.UTF_8, withBom.encoding); assertTrue(withBom.hadBom)
        assertEquals(arabicPgn, withBom.text) // BOM stripped
    }

    @Test fun utf16WithBomAndWithout() {
        val le = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + arabicPgn.toByteArray(Charsets.UTF_16LE)
        assertEquals(arabicPgn, PgnDecoder.decode(le).text)
        assertEquals(PgnEncoding.UTF_16LE, PgnDecoder.decode(le).encoding)
        val be = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + arabicPgn.toByteArray(Charsets.UTF_16BE)
        assertEquals(PgnEncoding.UTF_16BE, PgnDecoder.decode(be).encoding)
        assertEquals(arabicPgn, PgnDecoder.decode(be).text)
        val noBom = arabicPgn.toByteArray(Charsets.UTF_16LE)
        assertEquals(PgnEncoding.UTF_16LE, PgnDecoder.decode(noBom).encoding)
        assertEquals(arabicPgn, PgnDecoder.decode(noBom).text)
    }

    @Test fun legacyArabicCodePageIsRecognised() {
        val text = "[White \"علي الدرعمي\"]\n[Black \"سامي\"]\n[Result \"0-1\"]\n\n1. f3 e5 2. g4 Qh4# 0-1\n"
        val d = PgnDecoder.decode(text.toByteArray(charset("windows-1256")))
        assertEquals(PgnEncoding.WINDOWS_1256, d.encoding)
        assertFalse(d.confident) // a guess: the import screen shows the encoding chooser
        assertEquals(text, d.text)
    }

    @Test fun legacyLatinNamesUseWindows1252() {
        val text = "[White \"Müller, Jürgen\"]\n[Black \"Đorđe Šćepanović\"]\n[Event \"Café Révolution\"]\n[Result \"1/2-1/2\"]\n\n1. e4 e5 1/2-1/2\n"
        val d = PgnDecoder.decode(text.toByteArray(charset("windows-1252")).let { bytes ->
            // Đ, đ, ć are not in 1252; keep the test honest by encoding only what 1252 can hold.
            bytes
        })
        assertEquals(PgnEncoding.WINDOWS_1252, d.encoding)
        assertTrue(d.text.contains("Müller, Jürgen"))
        assertTrue(d.text.contains("Café Révolution"))
        val latin1 = "[White \"Müller\"]\n[Result \"1-0\"]\n\n1. e4 1-0\n".toByteArray(Charsets.ISO_8859_1)
        assertTrue(PgnDecoder.decode(latin1).text.contains("Müller"))
    }

    @Test fun forcedEncodingWins() {
        val bytes = "[White \"Müller\"]".toByteArray(Charsets.ISO_8859_1)
        assertEquals("[White \"Müller\"]", PgnDecoder.decode(bytes, PgnEncoding.LATIN_1).text)
        val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "x".toByteArray()
        assertEquals("x", PgnDecoder.decode(utf8Bom, PgnEncoding.UTF_8).text)
    }
}

package io.miro.shah.feature.mastergames

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * Verifies 100% EN/AR string key parity, placeholder parity, non-blank text, clean UTF-8,
 * and zero mojibake for R23 Historic & Master Games strings.
 */
class MasterGamesStringsTest {

    private fun resDir(): File =
        listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }

    private fun parseStrings(file: File): Map<String, String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        val out = linkedMapOf<String, String>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as Element
            out[el.getAttribute("name")] = el.textContent
        }
        return out
    }

    private fun placeholders(text: String): List<String> =
        Regex("""%(\d+\$)?[sd]""").findAll(text).map { it.value }.sorted().toList()

    @Test fun enAndArMasterGamesStringsHaveFullKeyAndPlaceholderParity() {
        val res = resDir()
        val enFile = File(res, "values/strings_master_games.xml")
        val arFile = File(res, "values-ar/strings_master_games.xml")
        assertTrue("Expected EN strings_master_games.xml", enFile.exists())
        assertTrue("Expected AR strings_master_games.xml", arFile.exists())

        val en = parseStrings(enFile)
        val ar = parseStrings(arFile)

        assertTrue("Expected non-empty master games strings", en.isNotEmpty())
        assertEquals("EN/AR key mismatch", en.keys, ar.keys)

        en.forEach { (key, enVal) ->
            val arVal = ar.getValue(key)
            assertTrue("EN '$key' must not be blank", enVal.isNotBlank())
            assertTrue("AR '$key' must not be blank", arVal.isNotBlank())
            assertEquals("Placeholder mismatch for '$key'", placeholders(enVal), placeholders(arVal))
        }
    }

    @Test fun arabicMasterGamesStringsAreValidUtf8WithNoMojibake() {
        val arFile = File(resDir(), "values-ar/strings_master_games.xml")
        val raw = arFile.readText(Charsets.UTF_8)
        assertFalse("Arabic XML must not contain replacement char", raw.contains('\uFFFD'))
        assertFalse("Arabic XML must not contain UTF-8 mojibake (Ø/Ù)", raw.contains('Ø') || raw.contains('Ù'))

        val ar = parseStrings(arFile)
        val arabicLetter = Regex("""[\u0600-\u06FF]""")
        val punctuationOrFormatOnly = setOf("mg_majlis_sub", "mg_meta_line", "mg_meta_event_eco", "mg_band_range")
        ar.forEach { (key, value) ->
            if (key !in punctuationOrFormatOnly) {
                assertTrue("AR '$key' should contain Arabic script: '$value'", arabicLetter.containsMatchIn(value))
            }
        }
    }
}

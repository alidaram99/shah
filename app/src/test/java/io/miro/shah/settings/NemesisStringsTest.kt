package io.miro.shah.settings

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * Verifies 100% EN/AR string key parity for Nemesis strings and across all `:app` string files,
 * including placeholder parity and non-empty translations.
 */
class NemesisStringsTest {

    private fun resDir(): File {
        val candidates = listOf(
            File("src/main/res"),
            File("app/src/main/res"),
        )
        return candidates.first { it.isDirectory }
    }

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

    private fun collectAllStrings(dir: File): Map<String, String> {
        val out = linkedMapOf<String, String>()
        dir.listFiles { f -> f.isFile && f.name.startsWith("strings") && f.name.endsWith(".xml") }
            .orEmpty()
            .sortedBy { it.name }
            .forEach { file -> out.putAll(parseStrings(file)) }
        return out
    }

    private fun placeholders(text: String): List<String> =
        Regex("""%(\d+\$)?[sd]""").findAll(text).map { it.value }.sorted().toList()

    @Test
    fun nemesisStringsHaveFullEnArKeyAndPlaceholderParity() {
        val res = resDir()
        val en = parseStrings(File(res, "values/strings_nemesis.xml"))
        val ar = parseStrings(File(res, "values-ar/strings_nemesis.xml"))

        assertTrue("Expected Nemesis strings to be non-empty", en.isNotEmpty())
        assertEquals("EN/AR Nemesis string key mismatch", en.keys, ar.keys)
        en.forEach { (key, enValue) ->
            val arValue = ar.getValue(key)
            assertTrue("EN string '$key' must not be blank", enValue.isNotBlank())
            assertTrue("AR string '$key' must not be blank", arValue.isNotBlank())
            assertEquals("Placeholder mismatch for '$key'", placeholders(enValue), placeholders(arValue))
        }
    }

    @Test
    fun allAppStringsMaintainEnArKeyParity() {
        val res = resDir()
        val en = collectAllStrings(File(res, "values"))
        val ar = collectAllStrings(File(res, "values-ar"))
        val missingInAr = en.keys - ar.keys
        val extraInAr = ar.keys - en.keys
        assertTrue("Missing AR string keys: $missingInAr", missingInAr.isEmpty())
        assertTrue("Extra AR string keys: $extraInAr", extraInAr.isEmpty())
    }
}

package io.miro.shah.feature.puzzles

import io.miro.shah.feature.games.GameLabels
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * Verifies EN/AR parity, placeholder parity, Arabic 6-form plural hygiene, Arabic percent sign
 * hygiene, and R22 (zero Lichess population/opening-explorer DB usage in puzzles).
 */
class PuzzleStringsTest {

    private fun resDir(): File =
        listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }

    private fun srcRoot(): File =
        listOf(File("src/main/java"), File("app/src/main/java")).first { it.isDirectory }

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

    private fun parsePlurals(file: File): Map<String, Map<String, String>> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("plurals")
        val out = linkedMapOf<String, Map<String, String>>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as Element
            val items = linkedMapOf<String, String>()
            val children = el.getElementsByTagName("item")
            for (j in 0 until children.length) {
                val item = children.item(j) as Element
                items[item.getAttribute("quantity")] = item.textContent
            }
            out[el.getAttribute("name")] = items
        }
        return out
    }

    private fun placeholders(text: String): List<String> =
        Regex("""%(\d+\$)?[sd]""").findAll(text).map { it.value }.sorted().toList()

    @Test fun enAndArPuzzleStringsAndPluralsHaveFullKeyAndPlaceholderParity() {
        val res = resDir()
        val enFile = File(res, "values/strings_puzzles.xml")
        val arFile = File(res, "values-ar/strings_puzzles.xml")
        assertTrue(enFile.exists())
        assertTrue(arFile.exists())

        val enStrings = parseStrings(enFile)
        val arStrings = parseStrings(arFile)
        assertEquals("EN/AR string key mismatch", enStrings.keys, arStrings.keys)

        enStrings.forEach { (key, enVal) ->
            val arVal = arStrings.getValue(key)
            assertTrue("EN '$key' must not be blank", enVal.isNotBlank())
            assertTrue("AR '$key' must not be blank", arVal.isNotBlank())
            assertEquals("Placeholder mismatch for '$key'", placeholders(enVal), placeholders(arVal))
        }

        val enPlurals = parsePlurals(enFile)
        val arPlurals = parsePlurals(arFile)
        assertEquals("EN/AR plurals key mismatch", enPlurals.keys, arPlurals.keys)
        arPlurals.forEach { (key, forms) ->
            assertEquals(
                "Arabic plural '$key' must define all 6 CLDR forms",
                setOf("zero", "one", "two", "few", "many", "other"),
                forms.keys,
            )
            forms.values.forEach { assertTrue("AR plural '$key' item must not be blank", it.isNotBlank()) }
        }
    }

    @Test fun arabicPuzzleStringsAreCleanUtf8WithArabicPercentAndNoMojibake() {
        val arFile = File(resDir(), "values-ar/strings_puzzles.xml")
        val raw = arFile.readText(Charsets.UTF_8)
        assertFalse("Arabic XML must not contain replacement char", raw.contains('\uFFFD'))
        assertFalse("Arabic XML must not contain UTF-8 mojibake", raw.contains('Ø') || raw.contains('Ù'))
        assertFalse("Arabic puzzle strings must not use Latin %% for percent", raw.contains("%%"))

        val arStrings = parseStrings(arFile)
        val arabicLetter = Regex("""[\u0600-\u06FF]""")
        val formatOnly = setOf("puzzle_daily_meta", "puzzle_theme_with_pct")
        arStrings.forEach { (key, value) ->
            if (key !in formatOnly) {
                assertTrue("AR '$key' should contain Arabic script: '$value'", arabicLetter.containsMatchIn(value))
            }
        }

        // Theme solve percentage formatting follows app-wide Arabic U+066A / English % convention
        val arPct = GameLabels.formatPercent(72, arabic = true)
        val enPct = GameLabels.formatPercent(72, arabic = false)
        assertTrue(arPct.contains("72٪"))
        assertFalse(arPct.contains('%'))
        assertTrue(enPct.contains("72%"))
        assertFalse(enPct.contains('٪'))
    }

    @Test fun puzzlesFeatureNeverTouchesLichessPopulationExplorerDb() {
        val puzzleDir = File(srcRoot(), "io/miro/shah/feature/puzzles")
        val files = puzzleDir.listFiles { f -> f.extension == "kt" }.orEmpty()
        assertTrue("Expected puzzle source files", files.isNotEmpty())
        val forbidden = listOf("PopulationPanel", "populationArrows", "populationLookup", "rememberPopulationStudy", "ArrowKind.Population")
        files.forEach { file ->
            val src = file.readText(Charsets.UTF_8)
            forbidden.forEach { token ->
                assertFalse("R22 violation: ${file.name} must not reference $token", src.contains(token))
            }
        }
    }
}

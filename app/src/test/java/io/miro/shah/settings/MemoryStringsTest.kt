package io.miro.shah.settings

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.*
import org.junit.Test
import org.w3c.dom.Element

/** `strings_memory.xml`: identical keys in English and Arabic, all six Arabic plural forms, no `%d`, balanced format arguments. */
class MemoryStringsTest {
    private val res = File(listOf("src/main/res", "app/src/main/res").first { File(it).isDirectory })

    private class Parsed(val strings: Map<String, String>, val plurals: Map<String, Map<String, String>>)

    private fun parse(dir: String): Parsed {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(res, "$dir/strings_memory.xml"))
        val strings = mutableMapOf<String, String>(); val plurals = mutableMapOf<String, Map<String, String>>()
        val nodes = doc.documentElement.childNodes
        for (i in 0 until nodes.length) {
            val e = nodes.item(i) as? Element ?: continue
            when (e.tagName) {
                "string" -> strings[e.getAttribute("name")] = e.textContent
                "plurals" -> plurals[e.getAttribute("name")] = (0 until e.childNodes.length).mapNotNull { e.childNodes.item(it) as? Element }
                    .associate { it.getAttribute("quantity") to it.textContent }
            }
        }
        return Parsed(strings, plurals)
    }

    private val en = parse("values")
    private val ar = parse("values-ar")

    @Test fun keysAreIdentical() {
        assertEquals(en.strings.keys, ar.strings.keys)
        assertEquals(en.plurals.keys, ar.plurals.keys)
        assertTrue(en.strings.size > 200)
    }

    @Test fun arabicPluralsHaveAllSixForms() {
        for ((name, forms) in ar.plurals) assertEquals("plural $name", setOf("zero", "one", "two", "few", "many", "other"), forms.keys)
        for ((name, forms) in en.plurals) assertTrue("plural $name", setOf("one", "other").all { it in forms.keys })
    }

    @Test fun noDecimalPlaceholdersAndMatchingArguments() {
        val spec = Regex("%(\\d\\$)?[sd]")
        fun args(t: String) = spec.findAll(t).map { it.value }.toList()
        for ((k, v) in en.strings + ar.strings) assertFalse("$k uses %d", v.contains("%d"))
        for ((k, e) in en.strings) {
            val a = ar.strings.getValue(k)
            assertEquals("argument set of $k", args(e).map { it.substringBefore('$').removePrefix("%") }.toSet().let { s -> s.filter { it.length == 1 && it[0].isDigit() }.toSet() },
                args(a).map { it.substringBefore('$').removePrefix("%") }.toSet().let { s -> s.filter { it.length == 1 && it[0].isDigit() }.toSet() })
        }
    }

    @Test fun arabicIsNotLeftInEnglish() {
        val specs = Regex("%(\\d\\$)?s")
        for ((k, v) in ar.strings) if (v.replace(specs, "").any { it.isLetter() } && !k.contains("quiet_value") && !k.contains("file_caption")) {
            assertTrue("$k should contain Arabic text: $v", v.any { it in '؀'..'ۿ' })
        }
    }

    @Test fun designTitlesAreVerbatim() {
        // wave10: the character is named Nadeem / «نديم» everywhere (Majlis design), so the v0.2 title changed with it.
        assertEquals("What Nadeem remembers", en.strings["mem_title"])
        assertEquals("ما يتذكّره نديم", ar.strings["mem_title"])
        assertEquals("Did it repeat?", en.strings["mem_repeat_title"]); assertEquals("هل تكرّر؟", ar.strings["mem_repeat_title"])
        assertEquals("Study reminder", en.strings["mem_rem_title"]); assertEquals("تذكير التدريب", ar.strings["mem_rem_title"])
        assertEquals("Learning backup", en.strings["mem_bk_title"]); assertEquals("نسخة احتياطية للتعلّم", ar.strings["mem_bk_title"])
    }

    @Test fun bannedWordsDoNotAppearOnTheseScreens() {
        val banned = listOf("FSRS", "stability", "retrievability", "algorithm", "lapse", "deck")
        for ((k, v) in en.strings) for (w in banned) assertFalse("$k mentions $w", v.contains(w, ignoreCase = true))
    }
}

package io.miro.shah.settings

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * Arabic count phrases (wave 12): a count never sits in front of a fixed plural noun («%1$s مباريات» is wrong for 11, 1, 2),
 * it arrives as a ready-made phrase from a plural resource that has all six Arabic forms. The plural rule below is the
 * CLDR one Android uses for Arabic.
 */
class ArabicCountPhrasesTest {
    private val appRes = File(listOf("src/main/res", "app/src/main/res").first { File(it).isDirectory })
    private val dsRes = File(appRes, "../../../../core/designsystem/src/main/res").canonicalFile

    private class Res(val strings: Map<String, String>, val plurals: Map<String, Map<String, String>>)

    private fun parse(dir: File): Res {
        val strings = mutableMapOf<String, String>()
        val plurals = mutableMapOf<String, Map<String, String>>()
        dir.listFiles { f -> f.extension == "xml" }.orEmpty().forEach { file ->
            val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement.childNodes
            for (i in 0 until nodes.length) {
                val e = nodes.item(i) as? Element ?: continue
                when (e.tagName) {
                    "string" -> strings[e.getAttribute("name")] = e.textContent
                    "plurals" -> plurals[e.getAttribute("name")] = (0 until e.childNodes.length).mapNotNull { e.childNodes.item(it) as? Element }
                        .associate { it.getAttribute("quantity") to it.textContent }
                }
            }
        }
        return Res(strings, plurals)
    }

    private val ar = parse(File(appRes, "values-ar"))
    private val arDs = parse(File(dsRes, "values-ar"))

    private fun category(n: Int) = when {
        n == 0 -> "zero"
        n == 1 -> "one"
        n == 2 -> "two"
        n % 100 in 3..10 -> "few"
        n % 100 in 11..99 -> "many"
        else -> "other"
    }

    private fun phrase(res: Res, name: String, n: Int) =
        res.plurals.getValue(name).getValue(category(n)).replace(Regex("%\\d?\\$?[sd]"), n.toString())

    /** Count nouns that must never follow a bare number placeholder in a plain `<string>`. */
    private val nouns = listOf("مباريات", "مباراة", "أخطاء", "خطأ", "مرات", "مرة", "نقلات", "تصنيفاً", "تصنيفات", "تصنيف", "مواقف", "ألغاز", "بطاقات", "أيام", "أنماط")

    @Test fun theConvertedStringsTakeReadyMadePhrases() {
        val converted = listOf(
            "me_insight_strength", "me_accuracy_point", "me_phase_count", "me_pattern_count", "me_provenance", "me_provenance_shah",
            "mem_intro_few", "mem_few_progress_cd", "mem_entry_few", "mem_mastered_line", "mem_spark_cd", "mem_repeat_need_more",
        )
        for (key in converted) {
            val text = ar.strings.getValue(key)
            for (noun in nouns) assertTrue("$key still has a fixed plural «$noun»: $text", !Regex("%\\d\\$[sd]\\s+$noun").containsMatchIn(text))
        }
    }

    @Test fun noPlainStringPutsANumberInFrontOfAFixedPluralNoun() {
        val offenders = ar.strings.filter { (_, v) -> nouns.any { n -> Regex("%\\d\\$[sd]\\s+$n(?![\\p{L}])").containsMatchIn(v) } }
        assertEquals(emptySet<String>(), offenders.keys)
    }

    @Test fun everyArabicPluralHasAllSixForms() {
        for ((name, forms) in ar.plurals + arDs.plurals) assertEquals("plural $name", setOf("zero", "one", "two", "few", "many", "other"), forms.keys)
    }

    @Test fun timesAndLabelsReadCorrectlyForEveryRange() {
        val times = mapOf(0 to "0 مرة", 1 to "مرة واحدة", 2 to "مرتين", 3 to "3 مرات", 10 to "10 مرات", 11 to "11 مرة", 99 to "99 مرة",
            100 to "100 مرة", 102 to "102 مرة", 103 to "103 مرات", 111 to "111 مرة")
        for ((n, text) in times) assertEquals("me_times $n", text, phrase(ar, "me_times", n))
        val labels = mapOf(0 to "0 تصنيف", 1 to "تصنيف واحد", 2 to "تصنيفان", 3 to "3 تصنيفات", 10 to "10 تصنيفات", 11 to "11 تصنيفاً", 100 to "100 تصنيف", 103 to "103 تصنيفات")
        for ((n, text) in labels) assertEquals("me_labels $n", text, phrase(ar, "me_labels", n))
    }

    @Test fun gamesAndMistakesReadCorrectlyForEveryRange() {
        val games = mapOf(1 to "مباراة واحدة", 2 to "مباراتان", 3 to "3 مباريات", 10 to "10 مباريات", 11 to "11 مباراة", 25 to "25 مباراة", 102 to "102 مباراة")
        for ((n, text) in games) assertEquals("count_games $n", text, phrase(arDs, "count_games", n))
        val mistakes = phrase(arDs, "count_mistakes", 3)
        assertTrue(mistakes, mistakes.startsWith("3 أخطاء"))
        assertTrue(phrase(arDs, "count_mistakes", 12).contains("12"))
    }
}

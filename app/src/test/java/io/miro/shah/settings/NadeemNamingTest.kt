package io.miro.shah.settings

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element

/**
 * Product naming guard: the coach character is always Nadeem / «نديم» wherever user-visible.
 * Only explicit feature/mode names («المدرّب الأساسي», «المدرّب بالذكاء الاصطناعي», «مدرّب الذكاء الاصطناعي»,
 * «وضع المدرّب», «تشخيص المدرّب», and their EN counterparts) may use the generic word.
 */
class NadeemNamingTest {
    private val appRes = File(listOf("src/main/res", "app/src/main/res").first { File(it).isDirectory })
    private val dsRes = File(listOf("../core/designsystem/src/main/res", "core/designsystem/src/main/res").first { File(it).isDirectory })

    private fun parseStrings(dir: File): Map<String, String> {
        val out = linkedMapOf<String, String>()
        dir.listFiles { f -> f.name.endsWith(".xml") }.orEmpty().sortedBy { it.name }.forEach { file ->
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            val nodes = doc.documentElement.childNodes
            for (i in 0 until nodes.length) {
                val e = nodes.item(i) as? Element ?: continue
                if (e.tagName == "string") out["${file.name}:${e.getAttribute("name")}"] = e.textContent
            }
        }
        return out
    }

    @Test fun arabicUserVisibleStringsUseNadeemNotGenericCoach() {
        val allowed = listOf(
            "المدرّب بالذكاء الاصطناعي",
            "مدرّب الذكاء الاصطناعي",
            "المدرّب الأساسي",
            "للمدرّب الأساسي",
            "لمدرّب الذكاء الاصطناعي",
            "وضع المدرّب",
            "تشخيص المدرّب",
        )
        val all = parseStrings(File(appRes, "values-ar")) + parseStrings(File(dsRes, "values-ar"))
        val offenders = all.filterValues { raw ->
            var cleaned = raw
            for (phrase in allowed) cleaned = cleaned.replace(phrase, "")
            Regex("المدرّ?ب|للمدرّ?ب").containsMatchIn(cleaned)
        }
        assertEquals("Arabic strings still referring to the character as «المدرّب»", emptyMap<String, String>(), offenders)
    }

    @Test fun englishUserVisibleStringsUseNadeemNotTheCoach() {
        val allowed = listOf("AI coach", "basic coach", "Basic coach", "Coach mode", "Coach diagnostics", "your coach", "Your coach")
        val all = parseStrings(File(appRes, "values")) + parseStrings(File(dsRes, "values"))
        val offenders = all.filterValues { raw ->
            var cleaned = raw
            for (phrase in allowed) cleaned = cleaned.replace(phrase, "")
            Regex("(?i)\\bcoach\\b").containsMatchIn(cleaned)
        }
        assertEquals("English strings still referring to the character as 'coach'", emptyMap<String, String>(), offenders)
    }
}

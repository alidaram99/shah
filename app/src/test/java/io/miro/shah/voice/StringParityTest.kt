package io.miro.shah.voice

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class StringParityTest {
    @Test fun englishAndArabicResourceKeysStayInParity() {
        val root = sequenceOf(File("src/main/res"), File("app/src/main/res"))
            .firstOrNull { File(it, "values/strings.xml").isFile } ?: error("Android resources not found")
        fun keys(file: File): Set<String> {
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            return (0 until doc.documentElement.childNodes.length).mapNotNull { i ->
                doc.documentElement.childNodes.item(i).attributes?.getNamedItem("name")?.nodeValue
            }.toSet()
        }
        assertEquals(keys(File(root, "values/strings.xml")), keys(File(root, "values-ar/strings.xml")))
    }
}

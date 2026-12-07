package io.miro.shah.feature.review

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test

class CoachGlossaryCopyTest {
    @Test fun englishLoosePieceQuestionIncludesTheArticle() {
        val strings = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File("src/main/res/values/strings_coach_mode.xml")).getElementsByTagName("string")
        val question = (0 until strings.length).map { strings.item(it) }
            .single { it.attributes.getNamedItem("name").nodeValue == "cm_term" }
        assertEquals("What is a “loose piece”?", question.textContent.format("loose piece"))
    }
}

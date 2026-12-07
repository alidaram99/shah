package io.miro.shah.feature.learn

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * R16: the learner is "you" with either colour and the other side is "your opponent" / «خصمك». A lesson text does not
 * name a side by its colour, except to tell him which one is his (and that must match the board).
 */
class LessonPerspectiveTest {

    private data class Text(val where: String, val orientation: String, val en: String, val ar: String)

    private fun texts(): List<Text> = BundledCourses.list().filter { it.endsWith(".json") && it != "course-map.json" }.flatMap { file ->
        val course = Json.parseToJsonElement(BundledCourses.read(file)) as JsonObject
        (course["lessons"] as JsonArray).map { it as JsonObject }.flatMap { lesson ->
            val id = lesson.string("id")!!
            find(JsonObject(lesson - "steps"), "$id", "white") +
                (lesson["steps"] as JsonArray).map { it as JsonObject }.flatMap { step ->
                    find(step, "$id/${step.string("id")}", step.string("orientation") ?: "white")
                }
        }
    }

    private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun find(e: JsonElement, where: String, orientation: String): List<Text> = when (e) {
        is JsonObject ->
            if (e.string("en") != null) listOf(Text(where, orientation, e.string("en")!!, e.string("ar").orEmpty()))
            else e.entries.flatMap { find(it.value, where, orientation) }
        is JsonArray -> e.flatMap { find(it, where, orientation) }
        else -> emptyList()
    }

    /** Texts about the board's own conventions (how squares and notation are named). */
    private val notation = setOf("S1.C1.L01/c1", "S1.C1.L01/q3", "S1.C1.L02/m5")

    /** Telling him which colour is his. */
    private val yoursEn = Regex("(?i)(you are (Morphy with )?|\\(you are |your move as |with |the same with )(White|Black)\\)?")
    private val yoursAr = Regex("(أنت( الآن| مورفي)?|وأنت|الدور لك|الشيء نفسه) ?بال(أبيض|أسود)")

    @Test fun noLessonTextSpeaksOfEitherSideByItsColour() {
        val all = texts()
        assertTrue(all.size > 500)
        val colourEn = Regex("(?i)\\b(white|black)\\b")
        val colourAr = Regex("أبيض|أسود|بيضاء|سوداء|بيضاوا|سوداوا|بيضاوي|سوداوي")
        val bad = all.filter { it.where !in notation }.filter {
            colourEn.containsMatchIn(it.en.replace(yoursEn, "")) || colourAr.containsMatchIn(it.ar.replace(yoursAr, ""))
        }
        assertEquals(emptyList<String>(), bad.map { "${it.where}: ${it.en} | ${it.ar}" })
    }

    @Test fun theColourHeIsToldIsTheOneAtTheBottomOfHisBoard() {
        val told = Regex("(?i)(you are (?:Morphy with )?|your move as )(White|Black)")
        var white = 0
        var black = 0
        for (t in texts()) {
            told.find(t.en)?.let {
                val colour = it.groupValues[2].lowercase()
                assertEquals("${t.where}: ${t.en}", t.orientation, colour)
                if (colour == "white") white++ else black++
            }
            if ("بالأسود" in t.ar && t.where !in notation) assertEquals("${t.where}: ${t.ar}", "black", t.orientation)
            if ("بالأبيض" in t.ar && t.where !in notation) assertEquals("${t.where}: ${t.ar}", "white", t.orientation)
        }
        assertTrue("both colours are pinned", white > 5 && black > 20)
    }

    /** The words around the board: his turn and the opponent's, the answer to a wrong move, in both languages. */
    @Test fun theLessonScreensWordsCallTheOtherSideTheOpponent() {
        val res = File(listOf("src/main/res", "app/src/main/res").first { File(it).isDirectory })
        fun string(folder: String, name: String): String =
            Regex("<string name=\"$name\">(.*?)</string>").find(File(res, "$folder/strings_learn.xml").readText())!!.groupValues[1]
        for (name in listOf("lesson_your_move", "lesson_x_you")) {
            assertTrue(string("values", name).startsWith("Your "))
            assertTrue(!string("values", name).contains("opponent"))
            assertTrue(!string("values-ar", name).contains("خصم"))
        }
        for (name in listOf("lesson_opp_move", "lesson_wrong_reply", "lesson_their_reply", "lesson_eval_mate_opp", "lesson_x_their_best")) {
            assertTrue(name, string("values", name).lowercase().contains("opponent"))
            assertTrue(name, string("values-ar", name).contains("خصمك"))
        }
    }
}

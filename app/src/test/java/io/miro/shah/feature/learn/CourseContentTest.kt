package io.miro.shah.feature.learn

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** The bundled courses, read from the source tree. */
object BundledCourses : CourseSource {
    private val dir = File(listOf("src/main/assets/courses", "app/src/main/assets/courses").first { File(it).isDirectory })
    override fun list(): List<String> = dir.list().orEmpty().toList()
    override fun read(name: String): String = File(dir, name).readText(Charsets.UTF_8)
    val catalog: Catalog by lazy { CourseParser.load(this) }
}

/**
 * Rules checks of every bundled lesson. Whatever the content item adds is checked by the same test; engine and
 * tablebase checks are in tools/content/validate_courses.py.
 */
class CourseContentTest {
    private val catalog = BundledCourses.catalog

    @Test fun everyFileParses() {
        assertEquals(emptyList<String>(), catalog.broken)
        for ((id, _) in catalog.courses) assertTrue("$id.json", "$id.json" in BundledCourses.list())
    }

    @Test fun everyLessonPassesTheRulesChecks() {
        val problems = catalog.courses.values.flatMap { c -> c.lessons.flatMap { CourseRules.problems(c, it) } }
        assertEquals(emptyList<String>(), problems)
    }

    @Test fun everyWrittenLessonIsOnTheMapInOrder() {
        for (course in catalog.courses.values) {
            val map = requireNotNull(catalog.mapCourse(course.id)) { "${course.id} is not on the map" }
            val written = course.lessons.map { it.id }
            assertEquals(course.id, map.lessons.map { it.id }.filter { it in written }, written)
            assertEquals(course.stage, catalog.stageOf(course.id)!!.id)
        }
        val stages = catalog.map.stages + listOfNotNull(catalog.map.openingLibrary)
        val ids = stages.flatMap { s -> s.courses.flatMap { c -> c.lessons.map { it.id } } }
        assertEquals(ids.size, ids.distinct().size)
    }

    @Test fun theLadderHasFiveStagesAndStageOneIsTitledInBothLanguages() {
        assertEquals(listOf("S1", "S2", "S3", "S4", "S5"), catalog.map.stages.map { it.id })
        val s1 = catalog.map.stages.first().courses.flatMap { it.lessons }
        assertEquals(71, s1.size)
        assertTrue(s1.all { !it.title.ar.isNullOrBlank() && it.title.en.isNotBlank() })
        for (stage in catalog.map.stages) for (course in stage.courses) {
            assertTrue(course.id, !course.title.ar.isNullOrBlank())
            assertTrue(course.id, course.chapters.all { !it.title.ar.isNullOrBlank() })
            for (p in course.prerequisites) assertTrue("${course.id} needs $p", catalog.mapCourse(p) != null)
        }
        assertTrue(catalog.map.stages.flatMap { it.courses }.map { it.track }.all { t -> catalog.map.tracks.any { it.id == t } })
    }

    /** Update this with the content: it is the number NOTES reports. */
    @Test fun shippedLessonCount() {
        val written = catalog.courses.values.flatMap { it.lessons }
        assertEquals(70, written.count { it.id.startsWith("S1.") })
        val stageTwoPartOne = mapOf("S2.T1" to 16, "S2.T2" to 13, "S2.C1" to 11, "S2.C2" to 7, "S2.S1" to 10)
        val stageTwoPartTwo = mapOf("S2.E1" to 9, "S2.E2" to 9, "S2.O1" to 11, "S2.P1" to 6, "S2.M1" to 8)
        val stageThreePartOne = mapOf("S3.T1" to 13, "S3.C1" to 12, "S3.S1" to 13, "S3.S3" to 11)
        for ((id, count) in stageTwoPartOne + stageTwoPartTwo + stageThreePartOne) {
            val course = catalog.courses.getValue(id)
            assertEquals(id, count, course.lessons.size)
            assertEquals(id, catalog.mapCourse(id)!!.lessons.map { it.id }, course.lessons.map { it.id })
        }
        assertEquals(100, written.count { it.id.startsWith("S2.") })
        assertEquals(56, written.count { it.id.startsWith("S3.") })
        assertEquals(247, written.size)
    }

    @Test fun stageThreePartOneExercisesMatchTheTurnAndExplainTheAnswer() {
        for (id in listOf("S3.T1", "S3.C1", "S3.S1", "S3.S3")) {
            for (lesson in catalog.courses.getValue(id).lessons) {
                assertTrue(lesson.id, lesson.steps.size >= 3)
                for (step in lesson.steps) {
                    val name = "${lesson.id}/${step.id}"
                    val turn = CourseRules.start(step).sideToMove
                    assertEquals(name, turn.name.lowercase(), step.orientation)
                    if (step.type != StepType.CONCEPT) {
                        assertTrue(name, !step.explain?.en.isNullOrBlank() && !step.explain?.ar.isNullOrBlank())
                    }
                }
            }
        }
        val missedLines = catalog.courses.getValue("S3.C1").lessons.last()
        assertEquals(missedLines.title, catalog.mapCourse("S3.C1")!!.lessons.last().title)
    }

    @Test fun theContentExercisesEveryFormatButDrill() {
        val types = catalog.courses.values.flatMap { c -> c.lessons.flatMap { l -> l.steps.map { it.type } } }.toSet()
        // Drill steps are played by repeating find_move steps; spaced cards from drill-flagged steps are the other half.
        assertEquals(StepType.ALL - StepType.DRILL, types)
        assertTrue(catalog.courses.values.any { c -> c.lessons.any { it.isTest } })
        assertTrue(catalog.courses.values.any { c -> c.lessons.any { l -> l.steps.any { it.drill?.fsrsCard == true } } })
    }

    @Test fun theChecksCatchWrongContent() {
        val course = catalog.courses.getValue("S1.T1")
        val lesson = course.lessons.first()
        fun broken(change: (Step) -> Step) = CourseRules.problems(course, lesson.copy(steps = lesson.steps.map(change)))
        assertTrue(broken { if (it.type == StepType.FIND_MOVE) it.copy(solution = listOf("a1a8")) else it }.isNotEmpty())
        assertTrue(broken { if (it.type == StepType.TAP_SQUARES) it.copy(answer = it.answer!!.copy(squares = listOf("a8"))) else it }.isNotEmpty())
        assertTrue(broken { it.copy(fen = "8/8/8/8/8/8/8/8 w - - 0 1") }.isNotEmpty())
        assertTrue(broken { it.copy(type = "riddle") }.isNotEmpty())
        assertTrue(broken { it.copy(prompt = LText(en = "only english")) }.isNotEmpty())
        assertTrue(CourseRules.problems(course, lesson.copy(steps = listOf(Step(StepType.DRILL, "d1", fromSteps = listOf("S1.T1.L01/c1"))))).isNotEmpty())
    }

    /** `tr()` passes numbers as strings, so a `%d` in these files crashes on the device (no JVM test renders them). */
    @Test fun noNumberFormatInStringsReadThroughTr() {
        val res = File(listOf("src/main/res", "app/src/main/res").first { File(it).isDirectory })
        for (dir in listOf("values", "values-ar")) for (name in listOf("strings_learn.xml", "strings_majlis.xml")) {
            val bad = File(res, "$dir/$name").readLines().filter { "<string " in it && Regex("%[0-9][$]d").containsMatchIn(it) }
            assertEquals("$dir/$name", emptyList<String>(), bad)
        }
    }

    @Test fun learnStringsHaveParity() {
        val res = File(listOf("src/main/res", "app/src/main/res").first { File(it).isDirectory })
        fun parse(dir: String): Pair<Map<String, String>, Map<String, Set<String>>> {
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(res, "$dir/strings_learn.xml"))
            val strings = mutableMapOf<String, String>()
            val plurals = mutableMapOf<String, Set<String>>()
            val nodes = doc.documentElement.childNodes
            for (i in 0 until nodes.length) {
                val e = nodes.item(i) as? Element ?: continue
                if (e.tagName == "string") strings[e.getAttribute("name")] = e.textContent
                else plurals[e.getAttribute("name")] = (0 until e.childNodes.length)
                    .mapNotNull { (e.childNodes.item(it) as? Element)?.getAttribute("quantity") }.toSet()
            }
            return strings to plurals
        }
        val (en, enPlurals) = parse("values")
        val (ar, arPlurals) = parse("values-ar")
        assertEquals(en.keys, ar.keys)
        assertEquals(enPlurals.keys, arPlurals.keys)
        for (forms in arPlurals.values) assertEquals(setOf("zero", "one", "two", "few", "many", "other"), forms)
        val args = Regex("%\\d\\$[sd]")
        for ((k, v) in en) assertEquals(k, args.findAll(v).map { it.value }.toSortedSet(), args.findAll(ar.getValue(k)).map { it.value }.toSortedSet())
        for ((k, v) in ar) assertTrue("$k: $v", v.any { it in '؀'..'ۿ' })
    }
}

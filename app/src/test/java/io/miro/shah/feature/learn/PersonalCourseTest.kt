package io.miro.shah.feature.learn

import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.config.Provider
import io.miro.shah.core.coach.course.CourseCandidate
import io.miro.shah.core.coach.course.CourseDesignJson
import io.miro.shah.core.coach.course.CourseDesignProblem
import io.miro.shah.core.coach.course.CourseDesignRequest
import io.miro.shah.core.coach.course.CourseFact
import io.miro.shah.core.coach.course.CourseFactPack
import io.miro.shah.core.coach.llm.LlmClient
import io.miro.shah.core.coach.llm.LlmEvent
import io.miro.shah.core.coach.llm.LlmRequest
import io.miro.shah.core.coach.llm.ModelInfo
import io.miro.shah.core.coach.llm.StopReason
import io.miro.shah.core.coach.llm.Usage
import io.miro.shah.core.data.db.PuzzleEntity
import io.miro.shah.core.data.learning.LessonProgress
import io.miro.shah.core.data.profile.SkillEstimate
import io.miro.shah.core.data.profile.SkillKey
import io.miro.shah.core.data.profile.SkillKind
import io.miro.shah.core.data.profile.SkillSample
import io.miro.shah.core.data.profile.SkillSource
import io.miro.shah.core.data.profile.SkillStatus
import io.miro.shah.core.coach.course.DesignedChapter
import io.miro.shah.core.coach.course.DesignedCourse
import io.miro.shah.core.coach.course.DesignedItem
import io.miro.shah.feature.today.MomentKey
import io.miro.shah.feature.today.TrainingMoment
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import io.miro.shah.R
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Test

class PersonalCourseTest {
    private val lesson = CourseItem(CourseItemKind.LESSON, "S1.C1.L01")
    private val moment = CourseItem(CourseItemKind.MOMENT, "game", ply = 8)
    private val puzzle = CourseItem(CourseItemKind.PUZZLE, "puzzle")
    private val replacement = CourseItem(CourseItemKind.PUZZLE, "replacement")

    @Test fun ladderHasOneCurrentItemAndLetsYouReplayCompletedLessons() {
        val plan = PersonalPlan(false, listOf(moment, lesson, puzzle), 800, "fork")
        val course = PersonalCourse(plan, setOf(moment.key), setOf(puzzle.key),
            stages = mapOf(lesson.key to listOf(StepType.CONCEPT, StepType.FIND_MOVE, StepType.PLAYOUT)),
            lessonProgress = mapOf(lesson.ref to LessonProgress(lesson.ref, step = 1)))
        assertEquals(33, course.percent)
        assertEquals(CourseItemState.DONE, course.state(moment))
        assertTrue(course.canOpen(moment))
        assertEquals(CourseItemState.CURRENT, course.state(lesson))
        assertEquals(1, course.completedStages(lesson))
        // R19: later items are not locked; Ali can open any of them.
        assertEquals(CourseItemState.UPCOMING, course.state(puzzle))
        assertTrue(course.canOpen(puzzle))
        val missing = course.copy(unavailable = setOf(lesson.key))
        assertEquals(CourseItemState.UNAVAILABLE, missing.state(lesson))
        assertEquals(puzzle, missing.next)
    }

    @Test fun ladderActionButtonMatchesItemKindInArabicAndEnglish() {
        assertEquals(R.string.personal_course_open_lesson, courseItemActionLabel(CourseItemKind.LESSON, done = false))
        assertEquals(R.string.personal_course_open_puzzle, courseItemActionLabel(CourseItemKind.PUZZLE, done = false))
        assertEquals(R.string.personal_course_open_moment, courseItemActionLabel(CourseItemKind.MOMENT, done = false))
        for (kind in CourseItemKind.entries) {
            assertEquals(R.string.personal_course_replay, courseItemActionLabel(kind, done = true))
        }
        for ((folder, expected) in listOf(
            "values" to Triple("Open lesson", "Solve puzzle", "Open position"),
            "values-ar" to Triple("افتح الدرس", "حلّ اللغز", "افتح الوضعية"),
        )) {
            val xml = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(File("src/main/res/$folder/strings_learn_sections.xml")).getElementsByTagName("string")
            val strings = (0 until xml.length).associate { i ->
                val node = xml.item(i)
                node.attributes.getNamedItem("name").nodeValue to node.textContent
            }
            assertEquals(expected.first, strings["personal_course_open_lesson"])
            assertEquals(expected.second, strings["personal_course_open_puzzle"])
            assertEquals(expected.third, strings["personal_course_open_moment"])
        }
    }

    @Test fun continuePrefersTheLastOpenedUnfinishedItem() {
        val plan = PersonalPlan(true, listOf(lesson, puzzle), 800, "fork")
        assertEquals(puzzle, PersonalCourse(plan, emptySet(), setOf(lesson.key), lastOpened = puzzle.key).next)
        assertEquals(lesson, PersonalCourse(plan, setOf(puzzle.key), setOf(lesson.key), lastOpened = puzzle.key).next)
    }

    @Test fun legacyRulesAndAiOrderResumeAndProgressSurviveTheKvFormatChange() {
        val legacyPlan = """{"starter":false,"items":[{"kind":"LESSON","ref":"S1.C1.L01"},{"kind":"PUZZLE","ref":"puzzle"}],"target":800,"theme":"fork"}"""
        val rules = Json.decodeFromString<PersonalPlan>(legacyPlan)
        val legacyVisits = CourseVisits.read(puzzle.key)
        val seed = PersonalPlan(true, emptyList(), 700, "pin")
        val importedRules = importPersonalCourse(rules, null, legacyVisits, seed)
        assertEquals(listOf(lesson, puzzle), importedRules.active.plan.items)
        assertEquals(puzzle.key, importedRules.active.visits.last)

        val legacyAi = decodePersonalDesign(CourseDesignJson.encode(design(puzzle, lesson)))
        val imported = importPersonalCourse(rules, legacyAi, legacyVisits, seed)
        val roundTrip = Json.decodeFromString<CourseSeries>(Json.encodeToString(CourseSeries.serializer(), imported))
        assertEquals(imported, roundTrip)
        assertEquals(listOf(puzzle, lesson), roundTrip.active.plan.items)
        assertEquals(puzzle.key, roundTrip.active.visits.last)
        val progress = mapOf(lesson.ref to LessonProgress(lesson.ref, step = 2, credits = mapOf("prior" to 1.0)))
        val view = PersonalCourse(roundTrip.active.plan, setOf(puzzle.key), roundTrip.active.visits.opened,
            roundTrip.active.visits.last, roundTrip.active.design, lessonProgress = progress,
            stages = mapOf(lesson.key to listOf(StepType.CONCEPT, StepType.FIND_MOVE, StepType.PLAYOUT)))
        assertEquals(50, view.percent)
        assertEquals(lesson, view.next)
        assertEquals(2, view.completedStages(lesson))
    }

    @Test fun successorIsHarderAndArchivesTheExactPriorOrderAndResults() {
        val first = PersonalPlan(false, listOf(lesson, puzzle.copy(rating = 900)), 800, "fork")
        val series = CourseSeries(CourseEdition(1, courseLevel(first), first, visits = CourseVisits().visit(puzzle)))
        val mastered = setOf(lesson.key, puzzle.key, moment.key)
        val completed = PersonalCourse(first, mastered, emptySet(), level = 900)
        val harder = replacement.copy(rating = 1100)
        val plan = PersonalPlan(false, listOf(harder), nextCourseTarget(900, 1050), "pin")
        val next = CourseEdition(2, 1100, plan)
        assertEquals(1050, plan.target)
        assertThrows(IllegalArgumentException::class.java) { series.advance(completed, next.copy(level = 900)) }
        assertThrows(IllegalArgumentException::class.java) {
            series.advance(completed, next.copy(plan = plan.copy(items = listOf(harder, moment))))
        }
        assertThrows(IllegalArgumentException::class.java) {
            series.advance(completed, next.copy(plan = plan.copy(items = listOf(harder.copy(rating = 900)))))
        }
        assertThrows(IllegalArgumentException::class.java) { series.advance(completed.copy(done = setOf(lesson.key)), next) }
        val updated = series.advance(completed, next)
        val reopened = Json.decodeFromString<CourseSeries>(Json.encodeToString(CourseSeries.serializer(), updated))
        assertEquals(next, reopened.active)
        assertEquals(first, reopened.history.single().plan)
        assertEquals(setOf(lesson.key, puzzle.key), reopened.history.single().completed)
        assertEquals(puzzle.key, reopened.history.single().visits.last)
        assertThrows(IllegalArgumentException::class.java) { reopened.advance(completed, next) }
        val finishedSecond = PersonalCourse(plan, setOf(harder.key), emptySet(), number = 2, level = 1100)
        val third = CourseEdition(3, 1200, plan.copy(items = listOf(puzzle.copy(rating = 1200))))
        assertThrows(IllegalArgumentException::class.java) { reopened.advance(finishedSecond, third) }
    }

    @Test fun starterAndLevelUseWrittenPlayableLessons() {
        val focus = CourseFocus(null, null, "fork")
        val catalog = BundledCourses.catalog
        assertTrue(focus.starter)
        val beginner = focus.written(catalog, null)
        assertEquals(2, beginner.size)
        assertTrue(beginner.all { it.ref.startsWith("S1.") })
        assertTrue(focus.written(catalog, 1400).first().ref.startsWith("S3."))
    }

    @Test fun supportedPinWeaknessSelectsWrittenPinLessons() {
        val skill = SkillEstimate(SkillKey(SkillKind.THEME, "pin"), SkillStatus.NEEDS_PRACTICE, 30,
            mapOf(SkillSource.PUZZLE to SkillSample(8, 0, 8)))
        val items = CourseFocus(skill, null, "fork").written(BundledCourses.catalog, 850)
        assertEquals(listOf("S1.T2.L06", "S1.T2.L07"), items.map { it.ref })
        assertTrue(items.all { it.theme == "pin" && it.skillSamples == 8 })
    }

    @Test fun writtenSuccessorUsesItsOwnDifficultyWithoutMislabelingYourRating() {
        val focus = CourseFocus(null, null, "fork")
        val catalog = BundledCourses.catalog
        val items = focus.written(catalog, 830, levelTarget = 1400)
        assertTrue(items.first().ref.startsWith("S3."))
        assertTrue(items.all { it.rating == 830 })
        assertTrue(focus.written(catalog, null, levelTarget = 1400).all { it.rating == null })
    }

    @Test fun finishedLessonsMakeWayForTheNextOnes() {
        val focus = CourseFocus(null, null, "fork")
        val first = focus.written(BundledCourses.catalog, null)
        val next = focus.written(BundledCourses.catalog, null, first.map { it.key }.toSet())
        assertEquals(2, next.size)
        assertTrue(next.none { item -> first.any { it.key == item.key } })
    }

    @Test fun designSelectsNewItemsAndExcludesUnchosenRulesItemsAfterRestart() {
        val opening = CourseItem(CourseItemKind.LESSON, "OL.italian.L01")
        val design = design(puzzle, opening, moment)
        val saved = SavedPersonalDesign.select(design, listOf(lesson, moment, puzzle, opening).associateBy { it.candidateId })
        val restored = requireNotNull(decodePersonalDesign(Json.encodeToString(SavedPersonalDesign.serializer(), saved)))
        assertEquals(design.chapters, restored.design.chapters)
        assertEquals(listOf(puzzle, opening, moment), restored.items)
        assertEquals(restored.items, decodePersonalDesign(CourseDesignJson.encode(design))?.items)
        val visits = CourseVisits.read(moment.key).visit(opening)
        val restoredVisits = CourseVisits.read(Json.encodeToString(CourseVisits.serializer(), visits))
        assertEquals(setOf(moment.key, opening.key), restoredVisits.opened)
        val course = PersonalCourse(PersonalPlan(false, restored.items, 800, "fork"), setOf(puzzle.key), restoredVisits.opened,
            lastOpened = restoredVisits.last, design = restored.design)
        assertEquals(opening, course.next)
        assertEquals(moment, course.copy(done = setOf(puzzle.key, opening.key)).next)
        val unavailable = course.copy(unavailable = setOf(opening.key))
        assertEquals(2, unavailable.total)
        assertEquals(moment, unavailable.next)
        assertNull(unavailable.copy(done = setOf(puzzle.key, moment.key)).next)
        assertEquals(listOf(puzzle, opening, moment), unavailable.plan.items)
    }

    @Test fun candidatesIncludeEveryVerifiedLessonAndLocalizedOpeningProgress() {
        val catalog = BundledCourses.catalog
        val lessons = verifiedCourseLessons(catalog)
        assertEquals(catalog.lessonCount, lessons.size)
        val openingCourses = requireNotNull(catalog.map.openingLibrary).courses
        assertEquals(5, openingCourses.size)
        assertTrue(openingCourses.all { it.lessons.size >= 4 })
        assertEquals(openingCourses.sumOf { it.lessons.size }, lessons.count { it.id.startsWith("OL.") })
        val opening = lessons.first { it.id == "OL.italian.L01" }
        val done = setOf(CourseItem(CourseItemKind.LESSON, opening.id).key)
        val ar = opening.courseOption(catalog, CoachLanguage.AR, done, emptySet()).candidate
        val en = opening.courseOption(catalog, CoachLanguage.EN, emptySet(), emptySet()).candidate
        assertEquals(opening.title.ar, ar.title)
        assertEquals(opening.title.en, en.title)
        assertEquals("done", ar.facts["progress"])
        assertEquals("new", en.facts["progress"])
        assertTrue(ar.facts["san"].orEmpty().isNotBlank())
    }

    @Test fun candidateMomentsAreDiverseAndPuzzleFactsUseTheirRealRatingAndLegalSan() {
        val start = Position.fromFen(Position.START_FEN)
        val moments = (1..30).flatMap { game ->
            listOf(1, 3).map { ply ->
                TrainingMoment(MomentKey("game-$game", ply), "shah-engine", start.fen,
                    "e2e4", "g1f3", listOf("g1f3"), listOf("g1f3", "d7d5", "a1a8"),
                    "BLUNDER", "BLUNDER", 40.0, listOf("fork"), emptyList(), null, null, null, null, Side.WHITE)
            }
        }
        val selected = selectCourseMoments(moments, listOf("fork"), emptySet())
        assertEquals(24, selected.map { it.key.gameKey }.distinct().size)
        val facts = selected.first().courseOption("Own move", emptySet(), emptySet()).candidate.facts
        assertEquals("e4 Nf3", facts["san"])
        val weak = listOf("skewer", "pin").mapIndexed { i, id ->
            SkillEstimate(SkillKey(SkillKind.THEME, id), SkillStatus.NEEDS_PRACTICE, 10 + i, emptyMap())
        }
        assertEquals(listOf("skewer", "pin", "fork"), coursePuzzleThemes(weak, emptyList(), "fork").take(3))
        val row = PuzzleEntity("case", start.fen, "e2e4 d7d5 e4d5", 933, 80, 90, 5, "pin", "")
        val candidate = row.courseOption("pin", "لغز · التثبيت", emptySet(), emptySet())!!.candidate
        assertEquals("933", candidate.facts["rating"])
        assertEquals("e4 d5 exd5", candidate.facts["san"])
        assertNull(row.copy(moves = "e2e4 a8a1").courseOption("pin", "Pin", emptySet(), emptySet()))
    }

    @Test fun aFailedRedesignKeepsTheSavedDesignAndAValidOneReplacesIt() = runTest {
        val original = design(lesson)
        val next = design(puzzle)
        val pack = CourseFactPack(emptyMap(), listOf(CourseFact("f1", "profile", emptyMap())),
            listOf(CourseCandidate(puzzle.candidateId, "puzzle", "Pin", emptyMap())))
        val request = CourseDesignRequest(pack, CoachSettings(provider = Provider.OPENAI, language = CoachLanguage.EN))
        var saved = original
        assertEquals(CourseDesignProblem.REJECTED, designAndSave(client(original), request) { saved = it })
        assertEquals(original, saved)
        assertNull(designAndSave(client(next), request) { saved = it })
        assertEquals(next.chapters, saved.chapters)
    }

    @Test fun aiSuccessorMustSelectARatedChallenge() = runTest {
        val pack = CourseFactPack(emptyMap(), listOf(CourseFact("f1", "profile", emptyMap())), listOf(
            CourseCandidate(lesson.candidateId, "curriculum_lesson", "Learn", emptyMap()),
            CourseCandidate(puzzle.candidateId, "puzzle", "Train", mapOf("rating" to "1000")),
        ), requireRatedPuzzle = true)
        val request = CourseDesignRequest(pack, CoachSettings(provider = Provider.OPENAI, language = CoachLanguage.EN))
        var saved: DesignedCourse? = null
        assertEquals(CourseDesignProblem.REJECTED, designAndSave(client(design(lesson)), request) { saved = it })
        assertNull(saved)
        assertNull(designAndSave(client(design(lesson, puzzle)), request) { saved = it })
        assertEquals(2, saved?.chapters?.size)
    }

    private fun design(vararg items: CourseItem): DesignedCourse = DesignedCourse("Fix the scan", listOf("f1"),
        items.map { item ->
            DesignedChapter("Start", listOf("f1"), listOf(
                DesignedItem(item.candidateId, "It matches", "Scan", "Solve", listOf("f1")),
            ))
        })

    private fun client(course: DesignedCourse) = object : LlmClient {
        override val provider = Provider.OPENAI
        override suspend fun listModels(): List<ModelInfo> = emptyList()
        override fun stream(request: LlmRequest) = flowOf(
            LlmEvent.Completed(CourseDesignJson.encode(course), emptyList(), StopReason.END_TURN, Usage(), null),
        )
    }
}

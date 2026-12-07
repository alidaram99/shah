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
import org.junit.Assert.assertNull
import org.junit.Test

class PersonalCourseTest {
    private val lesson = CourseItem(CourseItemKind.LESSON, "S1.C1.L01")
    private val moment = CourseItem(CourseItemKind.MOMENT, "game", ply = 8)
    private val puzzle = CourseItem(CourseItemKind.PUZZLE, "puzzle")
    private val replacement = CourseItem(CourseItemKind.PUZZLE, "replacement")

    @Test fun refreshKeepsFinishedAndStartedItemsWithoutRestoringOldRecommendations() {
        val original = PersonalPlan(false, listOf(lesson, moment, puzzle), 800, "fork")
        val revised = PersonalPlan(false, listOf(replacement), 900, "pin")
        val result = refreshCourse(original, revised, setOf(moment.key), setOf(lesson.key), original.items.map { it.key }.toSet())
        assertEquals(listOf(replacement, lesson, moment), result.items)
        assertEquals(lesson, PersonalCourse(result, setOf(moment.key), setOf(lesson.key)).next)
    }

    @Test fun continuePrefersTheLastOpenedUnfinishedItem() {
        val plan = PersonalPlan(true, listOf(lesson, puzzle), 800, "fork")
        assertEquals(puzzle, PersonalCourse(plan, emptySet(), setOf(lesson.key), lastOpened = puzzle.key).next)
        assertEquals(lesson, PersonalCourse(plan, setOf(puzzle.key), setOf(lesson.key), lastOpened = puzzle.key).next)
    }

    @Test fun freshRationaleWinsForStableItemAndRemovedSourceIsNotRestored() {
        val original = PersonalPlan(false, listOf(lesson, moment), 800, "fork")
        val updatedLesson = lesson.copy(rating = 950)
        val revised = PersonalPlan(false, listOf(updatedLesson), 900, "pin")
        val result = refreshCourse(original, revised, setOf(lesson.key, moment.key), emptySet(), setOf(lesson.key))
        assertEquals(listOf(updatedLesson), result.items)
        assertNull(PersonalCourse(result, setOf(lesson.key, moment.key), emptySet()).next)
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
        assertEquals(moment, course.nextAfter(opening.key))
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
        assertEquals(7, lessons.count { it.id.startsWith("OL.") })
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

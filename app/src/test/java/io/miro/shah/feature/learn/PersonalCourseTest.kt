package io.miro.shah.feature.learn

import io.miro.shah.core.data.profile.SkillEstimate
import io.miro.shah.core.data.profile.SkillKey
import io.miro.shah.core.data.profile.SkillKind
import io.miro.shah.core.data.profile.SkillSample
import io.miro.shah.core.data.profile.SkillSource
import io.miro.shah.core.data.profile.SkillStatus
import io.miro.shah.core.coach.course.DesignedChapter
import io.miro.shah.core.coach.course.DesignedCourse
import io.miro.shah.core.coach.course.DesignedItem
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

    @Test fun validatedDesignReordersExistingItemsAndKeepsUnchosenItems() {
        val design = DesignedCourse("Fix the scan", listOf("f1"), listOf(
            DesignedChapter("Start", listOf("f1"), listOf(
                DesignedItem("puzzle:puzzle", "It matches", "Scan", "Solve", listOf("f1")),
                DesignedItem("lesson:S1.C1.L01", "Build it", "Scan", "Solve", listOf("f1")),
            )),
        ))
        val plan = PersonalPlan(false, listOf(lesson, moment, puzzle), 800, "fork")
        assertEquals(listOf(puzzle, lesson, moment), applyDesignedOrder(plan, design).items)
    }
}

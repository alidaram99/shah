package io.miro.shah.feature.learn

import io.miro.shah.core.data.db.RecurrenceEventEntity
import io.miro.shah.core.data.db.RecurrenceOutcome
import io.miro.shah.core.data.learning.LessonProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LearnModelTest {
    private val catalog = BundledCourses.catalog

    /** A stage that is only partly written, whatever the bundled content has grown to. */
    private val partial = Catalog(catalog.map, mapOf(
        "S1.T1" to catalog.courses.getValue("S1.T1"),
        "S1.E1" to catalog.courses.getValue("S1.E1"),
        "S1.C1" to only("S1.C1", "S1.C1.L07"),
        "S1.M1" to only("S1.M1", "S1.M1.L01"),
    ))

    private fun only(course: String, lesson: String) =
        catalog.courses.getValue(course).let { c -> c.copy(lessons = c.lessons.filter { it.id == lesson }) }

    private fun done(vararg ids: String, at: Long = 1_000) = ids.associateWith { LessonProgress(it, completedAt = at, updatedAt = at) }
    private fun t1(n: Int) = (1..n).map { "S1.T1.L%02d".format(it) }.toTypedArray()

    private fun event(outcome: RecurrenceOutcome, end: Long, pattern: String = "HANGING_PIECE") =
        RecurrenceEventEntity(patternKey = pattern, gameKey = "g$end", ply = 11, outcome = outcome.name, gameEndMs = end, detectedAt = end)

    @Test fun aNewLearnerStartsAtStageOneWithOneCurrentLessonPerCourse() {
        val ladder = LearnModel.build(partial, emptyMap(), chosenCourse = "S1.T1")
        assertEquals("S1", ladder.stageId)
        val course = ladder.course!!
        assertEquals(NodeState.CURRENT, course.nodes[0].state)
        assertTrue(course.nodes.drop(1).all { it.state == NodeState.UPCOMING })
        assertTrue("R8/R19: every written lesson opens in any order", course.nodes.all { it.canOpen })
        assertEquals(ProofState.LOCKED, course.proof!!.state)
        assertEquals(71, ladder.stages.first().total)
        assertEquals(21, ladder.stages.first().written)
    }

    @Test fun theFirstCourseShownCanBeStartedFromItsFirstLesson() {
        assertEquals("S1.T1", LearnModel.build(partial, emptyMap()).courseId)
        assertEquals("S1.T1", LearnModel.build(partial, emptyMap(), weaknesses = listOf("HANGING_PIECE" to 3)).courseId)
    }

    @Test fun lessonsOpenInOrderAndUnwrittenOnesNeverBlock() {
        val ladder = LearnModel.build(partial, done(*t1(2)), chosenCourse = "S1.T1")
        assertEquals(listOf(NodeState.DONE, NodeState.DONE, NodeState.CURRENT, NodeState.UPCOMING), ladder.course!!.nodes.take(4).map { it.state })
        assertTrue(ladder.course!!.nodes.all { it.canOpen })
        // S1.C1 has only its seventh lesson written: that one is current, the rest say "not written yet".
        val vision = ladder.courses.first { it.id == "S1.C1" }
        assertEquals(1, vision.written)
        assertEquals(NodeState.CURRENT, vision.nodes[6].state)
        assertTrue(vision.nodes[6].canOpen)
        assertEquals(NodeState.UNWRITTEN, vision.nodes[0].state)
        assertEquals(false, vision.nodes[0].canOpen)
    }

    @Test fun aPrerequisiteHoldsTheOrderOnlyWhenItHasLessons() {
        // S1.O1 has nothing written, so model games (which require it) are not held back.
        val models = LearnModel.build(partial, emptyMap()).courses.first { it.id == "S1.M1" }
        assertNull(models.after)
        assertEquals(NodeState.CURRENT, models.nodes.first().state)
        // S1.T2 follows S1.T1 as advice, never locked: written lessons still open.
        val tactics = LearnModel.build(catalog, emptyMap()).courses.first { it.id == "S1.T2" }
        assertEquals("S1.T1", catalog.map.stages[0].courses.first { it.title == tactics.after }.id)
        assertTrue(tactics.nodes.all { it.state == NodeState.UPCOMING && it.canOpen })
    }

    @Test fun withStageOneWrittenANewLearnerStartsAtBoardVisionAndHisWeaknessStillLeads() {
        assertEquals("S1.C1", LearnModel.build(catalog, emptyMap()).courseId)
        assertEquals("S1.T1", LearnModel.build(catalog, emptyMap(), weaknesses = listOf("HANGING_PIECE" to 3)).courseId)
        assertEquals("S1.O1", LearnModel.build(catalog, emptyMap(), weaknesses = listOf("OPENING_PHASE" to 3)).courseId)
    }

    @Test fun theProofNeedsTheWholeCourseAndThenARealGame() {
        val almost = done(*t1(9))
        assertEquals(ProofState.LOCKED, proofOf(almost))
        val all = done(*t1(10))
        assertEquals(ProofState.WATCHING, proofOf(all))
        assertEquals("a game before the course proves nothing", ProofState.WATCHING, proofOf(all, event(RecurrenceOutcome.AVOIDED, 500)))
        assertEquals(ProofState.WATCHING, proofOf(all, event(RecurrenceOutcome.NOT_SEEN, 2_000)))
        assertEquals(ProofState.PROVEN, proofOf(all, event(RecurrenceOutcome.AVOIDED, 2_000)))
        assertEquals(ProofState.REPEATED, proofOf(all, event(RecurrenceOutcome.AVOIDED, 2_000), event(RecurrenceOutcome.REPEATED, 3_000)))
        assertEquals("another pattern says nothing", ProofState.WATCHING, proofOf(all, event(RecurrenceOutcome.AVOIDED, 2_000, "FORK")))
    }

    private fun proofOf(progress: Map<String, LessonProgress>, vararg events: RecurrenceEventEntity): ProofState =
        LearnModel.build(catalog, progress, events.toList(), chosenCourse = "S1.T1").course!!.proof!!.state

    @Test fun coursesWithoutAGameDetectorHaveNoProofNode() {
        assertNull(LearnModel.build(catalog, emptyMap(), chosenCourse = "S1.E1").course!!.proof)
    }

    @Test fun theLadderFollowsHisLastLesson() {
        val ladder = LearnModel.build(catalog, done("S1.E1.L01"))
        assertEquals("S1.E1", ladder.courseId)
        val prerequisites = catalog.mapCourse("S3.S2")!!.prerequisites.flatMap { id ->
            catalog.courses.getValue(id).lessons.map { it.id }
        }
        val progress = done(*prerequisites.toTypedArray(), at = 1) +
            ("S3.S2.L01" to LessonProgress("S3.S2.L01", step = 1, updatedAt = 5))
        val s3 = LearnModel.build(catalog, progress)
        assertEquals("S3", s3.stageId)
        assertEquals("S3.S2", s3.courseId)
        assertTrue(s3.course!!.nodes.first().inProgress)
    }

    @Test fun hisWeaknessSuggestsTheCourseThatTrainsIt() {
        // Nothing in the partial stage trains the clock, so the next weakness leads.
        val s = LearnModel.build(partial, emptyMap(), weaknesses = listOf("TIME_PRESSURE" to 9, "HANGING_PIECE" to 4)).suggestion!!
        assertEquals("HANGING_PIECE", s.pattern)
        assertEquals("S1.T1", s.courseId)
        assertNull(LearnModel.build(catalog, emptyMap()).suggestion)
    }

    @Test fun theHomeContinuesTheLessonHeLeftHalfDoneElseTheCurrentOne() {
        val fresh = LearnModel.continueLesson(catalog, emptyMap())!!
        assertEquals("S1.C1.L01", fresh.lessonId)
        assertEquals(false, fresh.started)
        // His games lead when he has not started anything.
        assertEquals("S1.T1.L01", LearnModel.continueLesson(catalog, emptyMap(), listOf("HANGING_PIECE" to 3))!!.lessonId)
        // After a finished lesson: the next one of that course.
        val next = LearnModel.continueLesson(catalog, done("S1.O1.L01"))!!
        assertEquals("S1.O1.L02", next.lessonId)
        assertEquals(2, next.number)
        assertEquals(10, next.total)
        // A half-done lesson wins, even one opened out of order.
        val open = done("S1.O1.L01") + ("S1.T2.L05" to LessonProgress("S1.T2.L05", step = 2, updatedAt = 500))
        val resume = LearnModel.continueLesson(catalog, open)!!
        assertEquals("S1.T2.L05", resume.lessonId)
        assertTrue(resume.started)
        // Everything written is done: nothing to offer.
        val all = catalog.courses.values.flatMap { it.lessons }.map { it.id }.toTypedArray()
        assertNull(LearnModel.continueLesson(catalog, done(*all)))
    }

    @Test fun tracksCountTheStageLessons() {
        val ladder = LearnModel.build(catalog, done(*t1(10)))
        assertEquals(71, ladder.tracks.sumOf { it.total })
        assertEquals(10, ladder.tracks.sumOf { it.done })
    }
}

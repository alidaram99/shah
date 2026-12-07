package io.miro.shah.core.data.learning

import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.analysis.FakeEvaluator
import io.miro.shah.core.data.db.CardKind
import io.miro.shah.core.data.db.Rating
import io.miro.shah.core.data.db.ShahDatabase
import io.miro.shah.core.data.testing.TestDb
import io.miro.shah.core.sources.chesscom.ChessComClient
import io.miro.shah.core.sources.http.SourceHttpClient
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lesson progress: stored without a schema change, travels in the learning backup, reaches the coach's facts. */
class LessonProgressTest {
    private var now = 1_800_000_000_000L
    private val dbA: ShahDatabase = TestDb.create()
    private val dbB: ShahDatabase = TestDb.create()
    private fun data(db: ShahDatabase) =
        ShahData(db, SourceHttpClient(), ChessComClient(SourceHttpClient()), { null }, { FakeEvaluator() }, { now }, zone = { ZoneOffset.UTC })
    private val a = data(dbA)
    private val b = data(dbB)

    @After fun close() { dbA.close(); dbB.close() }

    @Test fun noSchemaChangeAndAPhoneWithoutLessonsHasNone() = runBlocking {
        // 0.3.0 shipped schema 3; lesson progress lives in its kv table, so an upgrade has nothing to migrate.
        assertEquals(3, ShahDatabase.VERSION)
        assertTrue(a.lessons.all().isEmpty())
        assertNull(a.lessons.get("S1.T1.L01"))
        assertTrue(a.lessons.observe().first().isEmpty())
    }

    @Test fun updateStoresResumesAndKeepsOtherLessons() = runBlocking {
        a.lessons.update("S1.T1.L01") { it.copy(step = 2, credits = mapOf("q1" to 1.0)) }
        a.lessons.update("S1.E1.L01") { it.copy(completedAt = now, runs = 1) }
        val saved = a.lessons.get("S1.T1.L01")!!
        assertEquals(2, saved.step)
        assertTrue(saved.started)
        assertEquals(now, saved.updatedAt)
        assertTrue(a.lessons.get("S1.E1.L01")!!.done)
        assertEquals(2, a.lessons.observe().first().size)
    }

    @Test fun anUnreadableValueIsNoProgressNotACrash() {
        assertTrue(LessonProgressRepository.decode("{broken").isEmpty())
        assertTrue(LessonProgressRepository.decode("").isEmpty())
    }

    @Test fun theCoachSeesTheCourseFactAndARebuildKeepsIt() = runBlocking {
        a.lessons.update("S1.T1.L01") { it.copy(completedAt = now) }
        a.lessons.update("S1.T1.L09") { it.copy(completedAt = now, bestScore = 0.9, passed = true) }
        a.lessons.update("S1.T1.L02") { it.copy(step = 1) }
        fun fact() = runBlocking { a.playerModel.snapshot().facts.single { it.key == "learn.course.S1.T1" } }
        assertEquals("lessons finished: L01 L09; in progress: L02; test L09: best first-try 90% (passed)", fact().value)
        assertEquals("MEASURED", fact().provenance)
        a.playerModel.rebuild()
        assertEquals("lessons finished: L01 L09; in progress: L02; test L09: best first-try 90% (passed)", fact().value)
    }

    @Test fun backupCarriesLessonsAndTheirCards() = runBlocking {
        a.lessons.update("S1.T1.L01") { it.copy(completedAt = now, runs = 1, credits = mapOf("m1" to 0.5)) }
        a.reviews.review(a.reviews.ensureCard(CardKind.LESSON, "S1.T1.L01/m1", "HANGING_PIECE").id, Rating.HARD)
        val json = a.learningBackup.exportJson("0.4.0")
        val preview = b.learningBackup.preview(json)
        assertEquals(false, preview.emptyFile)
        assertEquals(false, preview.nothingToMerge)
        assertTrue("preview writes nothing", b.lessons.all().isEmpty())
        assertEquals(RestoreReport.Status.OK, b.learningBackup.restore(json).status)
        assertTrue(b.lessons.get("S1.T1.L01")!!.done)
        assertTrue(b.reviews.card(CardKind.LESSON, "S1.T1.L01/m1") != null)
        assertTrue(b.playerModel.snapshot().facts.any { it.key == "learn.course.S1.T1" })
    }

    @Test fun mergeKeepsTheNewerCopyAndNeverLosesACompletionOrAPass() = runBlocking {
        a.lessons.update("S1.T1.L09") { it.copy(completedAt = now, bestScore = 0.9, passed = true, runs = 1) }
        val old = a.learningBackup.exportJson()
        now += 5_000
        b.lessons.update("S1.T1.L09") { it.copy(step = 3, bestScore = 0.4, runs = 2) }
        b.learningBackup.restore(old)
        val merged = b.lessons.get("S1.T1.L09")!!
        assertEquals("newer local position kept", 3, merged.step)
        assertTrue(merged.done)
        assertTrue(merged.passed)
        assertEquals(0.9, merged.bestScore!!, 0.0)
        assertEquals(2, merged.runs)
    }

    @Test fun aBackupFromBeforeLessonsLeavesThemAlone() = runBlocking {
        b.lessons.update("S1.T1.L01") { it.copy(completedAt = now) }
        val old = """{"schema":"shah.learning/v1","exportedAt":1}"""
        assertEquals(RestoreReport.Status.OK, b.learningBackup.restore(old).status)
        assertTrue(b.lessons.get("S1.T1.L01")!!.done)
        // Replace means replace: the file has no lessons, so none remain.
        b.learningBackup.restore(old, RestoreMode.REPLACE)
        assertTrue(b.lessons.all().isEmpty())
    }
}

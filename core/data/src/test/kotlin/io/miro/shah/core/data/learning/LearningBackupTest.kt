package io.miro.shah.core.data.learning

import io.miro.shah.core.chess.Side
import io.miro.shah.core.data.Keys
import kotlinx.coroutines.flow.first
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.Times
import io.miro.shah.core.data.analysis.FakeEvaluator
import io.miro.shah.core.data.db.CardKind
import io.miro.shah.core.data.db.KvEntity
import io.miro.shah.core.data.db.Rating
import io.miro.shah.core.data.db.RecurrenceEventEntity
import io.miro.shah.core.data.db.DailySessionEntity
import io.miro.shah.core.data.db.SessionStepEntity
import io.miro.shah.core.data.db.SessionStepKind
import io.miro.shah.core.data.db.StepStatus
import io.miro.shah.core.data.testing.TestDb
import io.miro.shah.core.sources.chesscom.ChessComClient
import io.miro.shah.core.sources.http.SourceHttpClient
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LearningBackupTest {
    private var now = 1_800_000_000_000L
    private val dbA = TestDb.create()
    private val dbB = TestDb.create()
    private fun data(db: io.miro.shah.core.data.db.ShahDatabase) =
        ShahData(db, SourceHttpClient(), ChessComClient(SourceHttpClient()), { null }, { FakeEvaluator() }, { now }, zone = { ZoneOffset.UTC })
    private val a = data(dbA)
    private val b = data(dbB)

    @After fun close() { dbA.close(); dbB.close() }

    /** Some history on phone A: cards with reviews, a trained pattern, a fact, a verdict, a finished session step. */
    private suspend fun history() {
        val m = a.reviews.ensureMomentCard("chesscom:g1", 14, "HANGING_PIECE")
        a.reviews.review(m.id, Rating.GOOD)
        now += 3 * Times.DAY_MS
        a.reviews.review(m.id, Rating.AGAIN)
        a.reviews.reviewPuzzle("00sHx", Rating.HARD, "FORK")
        a.playerModel.putFact("goal", "1000 rapid")
        dbA.learning().putRecurrence(listOf(RecurrenceEventEntity(patternKey = "HANGING_PIECE", gameKey = "chesscom:g2", ply = 9,
            outcome = "AVOIDED", avoidedCount = 1, gameEndMs = now, detectedAt = now)))
        a.reviews.setRetention(0.85)
        // A legacy v0.2 daily-session row (with its old goal column) still travels in the backup as history.
        dbA.learning().insertSession(DailySessionEntity("2027-01-09", 20, 1, now, updatedAt = now))
        dbA.learning().putSteps(listOf(SessionStepEntity("2027-01-09", SessionStepKind.LEARN.name, 1, StepStatus.DONE.name,
            StepPayload.encode(StepPayload.Learn("FORK", "fork", "top-weakness")), now)))
        // A stale goal value from v0.2 is never exported.
        dbA.sync().put(io.miro.shah.core.data.db.KvEntity(Keys.KV_GOAL_MINUTES, "20"))
    }

    @Test fun exportRestoreRoundTrip() = runBlocking {
        history()
        val json = a.learningBackup.exportJson("0.2.0-test")
        val root = Json.parseToJsonElement(json).jsonObject
        assertEquals("shah.learning/v1", root["schema"]!!.jsonPrimitive.content)
        assertFalse("no PGN or usernames in the file", json.contains("[Event") || json.contains("fixtureowner"))

        val r = b.learningBackup.restore(json)
        assertEquals(RestoreReport.Status.OK, r.status)
        assertEquals(MergeCount(added = 4), r.cards) // moment, its pattern card, puzzle, its pattern card
        assertEquals(MergeCount(added = 3), r.logs)
        assertEquals(1, r.sessions.added); assertEquals(1, r.recurrences.added)
        // Same content (ids aside) on B.
        val exportedB = b.learningBackup.export()
        val exportedA = a.learningBackup.export()
        assertEquals(exportedA.copy(exportedAt = 0, app = null), exportedB.copy(exportedAt = 0))
        assertEquals("0.85", dbB.sync().get(Keys.KV_RETENTION)); assertNull("no daily goal is exported or restored", dbB.sync().get(Keys.KV_GOAL_MINUTES))
        assertNull(a.learningBackup.export().settings.goalMinutes)
        // The restored card keeps its FSRS state and is scheduled from it.
        val card = b.reviews.card(CardKind.MOMENT, "chesscom:g1@14")!!
        assertEquals(1, card.lapses); assertEquals(2, card.reps)
        // Restoring the same file again adds nothing.
        val twice = b.learningBackup.restore(json)
        assertEquals(MergeCount(kept = 4), twice.cards); assertEquals(MergeCount(kept = 3), twice.logs)
        assertEquals(MergeCount(kept = 1), twice.sessions)
    }

    @Test fun restoreNeverOverwritesNewerLocalData() = runBlocking {
        history()
        val file = a.learningBackup.export()
        // Phone B already has a NEWER review of the same moment, an OLDER fact, its own settings.
        now += 10 * Times.DAY_MS
        val local = b.reviews.ensureMomentCard("chesscom:g1", 14, "HANGING_PIECE")
        b.reviews.review(local.id, Rating.EASY)
        dbB.learning().putFacts(listOf(io.miro.shah.core.data.db.PlayerFactEntity("goal", "old goal", "SELF_REPORTED", 1.0, null, 1)))
        dbB.sync().put(KvEntity(Keys.KV_RETENTION, "0.8"))

        val r = b.learningBackup.merge(file)
        assertEquals(RestoreReport.Status.OK, r.status)
        val card = b.reviews.card(CardKind.MOMENT, "chesscom:g1@14")!!
        assertEquals("local newer card kept", 1, card.reps); assertEquals(0, card.lapses)
        assertEquals("the moment card and B's newer HANGING_PIECE pattern card", 2, r.cards.kept)
        assertEquals("logs are a union", 3, b.reviews.logs(card.id).size)
        assertEquals("older local fact replaced", "1000 rapid", dbB.learning().fact("goal")!!.value)
        assertEquals(1, r.facts.replaced)
        assertEquals("local setting kept", "0.8", dbB.sync().get(Keys.KV_RETENTION))
    }

    @Test fun badFilesWriteNothing() = runBlocking {
        assertEquals(RestoreReport.Status.NOT_A_BACKUP, b.learningBackup.restore("{ nope").status)
        assertEquals(RestoreReport.Status.NOT_A_BACKUP, b.learningBackup.restore("""{"format":"shah.chesskey-import"}""").status)
        assertEquals(RestoreReport.Status.UNSUPPORTED_VERSION, b.learningBackup.restore("""{"schema":"shah.learning/v2","exportedAt":1}""").status)
        assertEquals(RestoreReport.Status.INVALID, b.learningBackup.restore("""{"schema":"shah.learning/v1"}""").status)
        // Unknown enum values are refused row by row; the rest is restored.
        val odd = """{"schema":"shah.learning/v1","exportedAt":1,"cards":[
            {"kind":"MOVIE","refKey":"x","due":1,"stability":0,"difficulty":0,"reps":0,"lapses":0,"state":"NEW","createdAt":1,"updatedAt":1},
            {"kind":"PUZZLE","refKey":"p1","due":1,"stability":0,"difficulty":0,"reps":0,"lapses":0,"state":"NEW","createdAt":1,"updatedAt":1}],
            "logs":[{"cardKind":"PUZZLE","cardRef":"missing","rating":"GOOD","state":"NEW","elapsedDays":0,"scheduledDays":3,
            "stability":3,"difficulty":5,"reviewedAt":1,"source":"USER"}]}"""
        val r = b.learningBackup.restore(odd)
        assertEquals(RestoreReport.Status.OK, r.status)
        assertEquals(MergeCount(added = 1, rejected = 1), r.cards)
        assertEquals(MergeCount(rejected = 1), r.logs)
        assertTrue(dbB.learning().cards().single().refKey == "p1")
    }

    @Test fun backupExportsAndRestoresRepertoireAndOldBackupsStillImport() = runBlocking {
        val repA = RepertoireRepository(dbA) { 0.90 }
        val repB = RepertoireRepository(dbB) { 0.90 }
        val italian = RepertoireLine(
            id = "rep-1", moves = listOf("e2e4", "e7e5", "g1f3", "b8c6", "f1c4"),
            side = Side.WHITE, name = "Italian",
            ideas = mapOf(4 to RepertoireIdea("Target f7", "استهدف f7")),
        )
        repA.save(italian)
        val graded = repA.grade(italian, Rating.GOOD, now)

        // Export from A (repertoire-only backup) is neither empty nor nothing-to-merge on B.
        val json = a.learningBackup.exportJson("0.4.10")
        val preview = b.learningBackup.preview(json)
        assertEquals(RestoreReport.Status.OK, preview.status)
        assertEquals(1, preview.file?.repertoire)
        assertEquals(0, preview.phone?.repertoire)
        assertEquals(MergeCount(added = 1), preview.repertoire)
        assertEquals(MergeCount(), preview.lessons)
        assertFalse("repertoire-only backup is not empty", preview.emptyFile)
        assertFalse("repertoire-only backup has changes to merge", preview.nothingToMerge)
        assertTrue("preview writes nothing", repB.lines.first().isEmpty())

        // Restore into B restores line + FSRS state + ideas.
        val report = b.learningBackup.restore(json)
        assertEquals(RestoreReport.Status.OK, report.status)
        assertEquals(MergeCount(added = 1), report.repertoire)
        assertEquals(listOf(graded), repB.lines.first())
        assertTrue("restoring the same backup again has nothing to merge", b.learningBackup.preview(json).nothingToMerge)

        // Merge never overwrites a newer local review on B, while still adding another line from A.
        now += 5 * Times.DAY_MS
        val newerLocal = repB.grade(graded, Rating.GOOD, now)
        val caro = RepertoireLine(id = "rep-2", moves = listOf("e2e4", "c7c6"), side = Side.BLACK, name = "Caro-Kann")
        repA.save(caro)
        val report2 = b.learningBackup.restore(a.learningBackup.exportJson("0.4.10"))
        assertEquals(MergeCount(added = 1, kept = 1), report2.repertoire)
        assertEquals(newerLocal, repB.lines.first().single { it.id == "rep-1" })
        assertEquals(caro, repB.lines.first().single { it.id == "rep-2" })

        // Old backup without a "repertoire" field still imports cleanly and leaves local repertoire intact in MERGE mode.
        val oldBackup = """{"schema":"shah.learning/v1","exportedAt":1}"""
        val oldMerge = b.learningBackup.restore(oldBackup, RestoreMode.MERGE)
        assertEquals(RestoreReport.Status.OK, oldMerge.status)
        assertEquals(2, repB.lines.first().size)

        // REPLACE mode wipes local repertoire and loads the file's repertoire.
        val replaceWithOld = b.learningBackup.restore(oldBackup, RestoreMode.REPLACE)
        assertEquals(RestoreReport.Status.OK, replaceWithOld.status)
        assertTrue(repB.lines.first().isEmpty())
        val replaceWithA = b.learningBackup.restore(a.learningBackup.exportJson("0.4.10"), RestoreMode.REPLACE)
        assertEquals(RestoreReport.Status.OK, replaceWithA.status)
        assertEquals(2, repB.lines.first().size)

        // Invalid repertoire row in a backup is rejected without breaking valid rows.
        val mixed = """{"schema":"shah.learning/v1","exportedAt":1,"repertoire":[
            {"id":"bad","side":"WHITE","moves":["e2e5"]},
            {"id":"good-3","side":"WHITE","moves":["d2d4","d7d5"],"name":"Queen's Pawn"}
        ]}"""
        val mixedReport = b.learningBackup.restore(mixed)
        assertEquals(RestoreReport.Status.OK, mixedReport.status)
        assertEquals(MergeCount(added = 1, rejected = 1), mixedReport.repertoire)
        assertTrue(repB.lines.first().any { it.id == "good-3" })
    }
}

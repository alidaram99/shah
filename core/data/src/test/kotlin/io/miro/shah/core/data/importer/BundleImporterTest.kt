package io.miro.shah.core.data.importer

import io.miro.shah.core.data.Keys
import io.miro.shah.core.data.db.AnalysisEntity
import io.miro.shah.core.data.db.AnalysisSource
import io.miro.shah.core.data.db.AnalysisStatus
import io.miro.shah.core.data.db.SnapshotKind
import io.miro.shah.core.data.testing.Fixtures
import io.miro.shah.core.data.testing.Fixtures.with
import io.miro.shah.core.data.testing.TestDb
import java.io.ByteArrayInputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BundleImporterTest {
    private val db = TestDb.create()
    private val importer = BundleImporter(db, clock = { 1_800_000_000_000L })

    @After fun close() = db.close()

    private fun gz(text: String) = ByteArrayInputStream(Fixtures.gzip(text))
    private fun import(text: String) = runBlocking { importer.import(gz(text), "bundle-test.json.gz") }

    @Test fun classificationGamesWaitForPgn() = runBlocking {
        val r = import(Fixtures.bundle(listOf(Fixtures.classificationGame(1), Fixtures.classificationGame(2, ownerColor = "black"))))
        assertEquals(ImportReport.Status.OK, r.status)
        assertEquals(2, r.imported); assertEquals(0, r.updated); assertEquals(0, r.skipped); assertEquals(0, r.failed)
        assertEquals(2, r.pendingPgn); assertEquals(0, r.withAnalysis); assertEquals(2, r.totalInBundle)
        assertEquals(Fixtures.OWNER, r.owner)

        val g = db.games().get("chesscom:${Fixtures.uuid(1)}")!!
        assertEquals(Fixtures.uuid(1), g.chesscomUuid)
        assertNull(g.pgn)
        assertEquals("white", g.myColor)
        assertEquals(71.5, g.myAccuracy!!, 1e-9)
        assertEquals(AnalysisSource.CHESSKEY_IMPORT, g.accuracySource)
        val a = db.analyses().get(g.key, AnalysisSource.CHESSKEY_IMPORT)!!
        assertEquals(AnalysisStatus.PENDING_PGN, a.status)
        assertEquals("classifications", a.level)
        // Provenance (FORMAT §7.5).
        assertEquals("Stockfish", a.engineName); assertEquals("19", a.engineVersion); assertEquals("desktop", a.engineDevice)
        assertEquals(1_000_000L, a.nodesPerPosition); assertEquals("STANDARD", a.pass); assertEquals("ck-class-7", a.classifier)
        assertEquals("chesskey-archive-audit", a.sourceKinds)
        assertNotNull(a.publishedAtMs)
        val moves = db.analyses().moves(a.id)
        assertEquals(listOf(1, 3, 5, 7), moves.map { it.ply })
        assertEquals("MISTAKE", moves[2].classification)
        assertEquals("FORCED", moves[3].state)
        assertTrue(moves.all { it.owner && it.source == AnalysisSource.CHESSKEY_IMPORT })
        // Owner and chesskey statistics stored.
        assertEquals(Fixtures.OWNER, db.sync().get(Keys.KV_USERNAME))
        assertNotNull(db.profile().latest(SnapshotKind.CHESSKEY_STATISTICS))
        // The batch is recorded.
        assertTrue(db.imports().issues(r.batchId!!).isEmpty())
    }

    @Test fun reimportIsANoOp() = runBlocking {
        val text = Fixtures.bundle(listOf(Fixtures.classificationGame(1), Fixtures.fullGame(2)))
        val first = import(text)
        assertEquals(2, first.imported)
        val moves = db.analyses().moveCount(); val moments = db.analyses().momentCount()
        val second = import(text)
        assertEquals(ImportReport.Status.OK, second.status)
        assertEquals(0, second.imported); assertEquals(0, second.updated); assertEquals(2, second.skipped)
        assertEquals(2, db.games().count())
        assertEquals(moves, db.analyses().moveCount())
        assertEquals(moments, db.analyses().momentCount())
        assertEquals(1, db.profile().observe(SnapshotKind.CHESSKEY_STATISTICS).first().size)
    }

    @Test fun fullGameIsVerifiedAgainstItsPgn() = runBlocking {
        val r = import(Fixtures.bundle(listOf(Fixtures.fullGame(3))))
        assertEquals(1, r.withAnalysis); assertEquals(0, r.pendingPgn)
        val key = "chesscom:${Fixtures.uuid(3)}"
        val g = db.games().get(key)!!
        assertEquals("123453", g.chesscomId)
        assertEquals("rapid", g.timeClass)
        assertEquals("WIN", g.myOutcome)
        assertEquals("King's Pawn Game", g.openingName)
        val a = db.analyses().get(key, AnalysisSource.CHESSKEY_IMPORT)!!
        assertEquals(AnalysisStatus.READY, a.status)
        assertNotNull(a.phaseAccuracyJson); assertNotNull(a.winGraphJson); assertEquals("{\"fork\":2}", a.ownerFindingsJson)
        val moves = db.analyses().moves(a.id)
        assertEquals(7, moves.size)
        val m6 = moves[5]
        assertEquals("BLUNDER", m6.classification)
        assertEquals(30, m6.evalBeforeCp); assertEquals(1, m6.evalAfterMate); assertNull(m6.evalAfterCp)
        assertEquals("g8f6", m6.pv); assertEquals("OPENING", m6.phase); assertEquals("ALLOWED_MATE", m6.themes)
        assertNotNull(m6.linesJson)
        val moments = db.analyses().moments(a.id)
        assertEquals(2, moments.size)
        val exercise = moments.single { it.kind == "exercise" }
        assertEquals("MISSED_MATE", exercise.themes); assertEquals("d1h5", exercise.bestUci); assertEquals("white", exercise.side)
        val critical = moments.single { it.kind == "critical" }
        assertEquals("black", critical.side); assertEquals("BLUNDER", critical.moveClass)
    }

    @Test fun fullGameWhoseMovesDifferFromThePgnIsRejectedButKept() = runBlocking {
        val wrong = Fixtures.SCHOLAR_UCI.toMutableList().also { it[2] = "g1f3" }
        val r = import(Fixtures.bundle(listOf(Fixtures.fullGame(4, uci = wrong))))
        assertEquals(ImportReport.Status.OK, r.status)
        assertEquals(1, r.imported); assertEquals(1, r.rejectedAnalyses)
        assertTrue(r.issues.any { it.kind == "rejected-analysis" && it.reason.contains("ply 3") })
        val a = db.analyses().get("chesscom:${Fixtures.uuid(4)}", AnalysisSource.CHESSKEY_IMPORT)!!
        assertEquals(AnalysisStatus.REJECTED, a.status)
        assertNotNull(db.games().get("chesscom:${Fixtures.uuid(4)}"))
    }

    @Test fun newEvidenceReplacesOnlyTheImportedAnalysis() = runBlocking {
        import(Fixtures.bundle(listOf(Fixtures.classificationGame(5))))
        val key = "chesscom:${Fixtures.uuid(5)}"
        // Shah's own analysis beside it must survive.
        val shahId = db.analyses().insert(AnalysisEntity(gameKey = key, source = AnalysisSource.SHAH_ENGINE, level = "full", status = AnalysisStatus.READY, createdAt = 1))
        val oldId = db.analyses().get(key, AnalysisSource.CHESSKEY_IMPORT)!!.id
        val r = import(Fixtures.bundle(listOf(Fixtures.classificationGame(5, evidence = "ev-new", moves = listOf(Triple(1, "BLUNDER", "VERIFIED"))))))
        assertEquals(1, r.updated); assertEquals(0, r.imported)
        val now = db.analyses().get(key, AnalysisSource.CHESSKEY_IMPORT)!!
        assertTrue(now.id != oldId)
        assertEquals("ev-new", now.evidenceKey)
        assertEquals(listOf("BLUNDER"), db.analyses().moves(now.id).map { it.classification })
        assertTrue(db.analyses().moves(oldId).isEmpty())
        assertEquals(shahId, db.analyses().get(key, AnalysisSource.SHAH_ENGINE)!!.id)
        assertEquals(2, db.analyses().forGame(key).size)
    }

    @Test fun badEntriesAreReportedAndTheRestImported() = runBlocking {
        val games = listOf(
            Fixtures.classificationGame(6),
            Fixtures.classificationGame(7, classification = "SUPERB"),
            Fixtures.classificationGame(8).with("key", JsonPrimitive("lichess:xyz")),
            Fixtures.classificationGame(9, ownerColor = "black", moves = listOf(Triple(3, "BEST", "VERIFIED"))),
        )
        val r = import(Fixtures.bundle(games))
        assertEquals(ImportReport.Status.OK, r.status)
        assertEquals(1, r.imported); assertEquals(3, r.failed)
        assertTrue(r.issues.any { it.reason.contains("SUPERB") })
        assertTrue(r.issues.any { it.reason.contains("game key") })
        assertTrue(r.issues.any { it.reason.contains("owner move by white") })
        assertEquals(1, db.games().count())
        assertEquals(3, db.imports().issues(r.batchId!!).size)
    }

    @Test fun wrongFormatVersionAndCountsWriteNothing() = runBlocking {
        val notBundle = import(Fixtures.bundle(listOf(Fixtures.classificationGame(1)), format = "something-else"))
        assertEquals(ImportReport.Status.NOT_A_BUNDLE, notBundle.status)
        val v2 = import(Fixtures.bundle(listOf(Fixtures.classificationGame(1)), version = 2))
        assertEquals(ImportReport.Status.UNSUPPORTED_VERSION, v2.status)
        assertEquals(2, v2.formatVersion)
        // stats.games disagrees: the games already written in the transaction are rolled back.
        val bad = import(Fixtures.bundle(listOf(Fixtures.classificationGame(1), Fixtures.classificationGame(2)), statsGames = 3))
        assertEquals(ImportReport.Status.INCONSISTENT, bad.status)
        assertEquals(0, db.games().count())
        assertEquals(0, db.analyses().moveCount())
        val garbage = runBlocking { importer.import(ByteArrayInputStream("not json at all".toByteArray()), "x.txt") }
        assertEquals(ImportReport.Status.NOT_A_BUNDLE, garbage.status)
        val brokenGzip = runBlocking { importer.import(ByteArrayInputStream(Fixtures.gzip("{\"format\":").copyOf(12)), "x.gz") }
        assertEquals(ImportReport.Status.NOT_A_BUNDLE, brokenGzip.status)
        assertEquals(0, db.games().count())
    }

    @Test fun plainJsonAndKeysAfterGamesAreAccepted() = runBlocking {
        val text = Fixtures.bundle(listOf(Fixtures.classificationGame(10)), trailingKey = true)
        val r = importer.import(ByteArrayInputStream(text.toByteArray()), "bundle.json")
        assertEquals(ImportReport.Status.OK, r.status)
        assertEquals(1, r.imported)
    }

    @Test fun progressIsReported() = runBlocking {
        val seen = ArrayList<ImportProgress>()
        importer.import(gz(Fixtures.bundle((1..25).map { Fixtures.classificationGame(it) })), "b") { seen += it }
        assertEquals(ImportProgress(0, 25), seen.first())
        assertEquals(ImportProgress(25, 25), seen.last())
        assertTrue(seen.any { it.done == 10 })
    }
}

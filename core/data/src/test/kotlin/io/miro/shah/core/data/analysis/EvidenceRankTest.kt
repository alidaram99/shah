package io.miro.shah.core.data.analysis

import io.miro.shah.core.data.GameDetail
import io.miro.shah.core.data.db.AnalysisEntity
import io.miro.shah.core.data.db.AnalysisSource
import io.miro.shah.core.data.db.AnalysisStatus
import io.miro.shah.core.data.importer.BundleImporter
import io.miro.shah.core.data.profile.ProfileAggregates
import io.miro.shah.core.data.testing.Fixtures
import io.miro.shah.core.data.testing.TestDb
import java.io.ByteArrayInputStream
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EvidenceRankTest {
    private val db = TestDb.create()
    private val now = 1_800_000_000_000L

    @After fun close() = db.close()

    private fun a(id: Long, source: String, device: String? = null, depth: Int? = null, pass: String? = null, level: String = "full",
                  status: String = AnalysisStatus.READY, createdAt: Long = 0) =
        AnalysisEntity(id = id, gameKey = "g", source = source, level = level, status = status, engineDevice = device, depth = depth,
            pass = pass, createdAt = createdAt)

    @Test fun ordering() {
        val deepDesktop = EvidenceRank.of(a(1, AnalysisSource.CHESSKEY_IMPORT, "desktop", pass = "DEEP", level = "classifications"))
        val quickDesktop = EvidenceRank.of(a(2, AnalysisSource.CHESSKEY_IMPORT, "desktop", pass = "QUICK"))
        val phone16 = EvidenceRank.of(a(3, AnalysisSource.SHAH_ENGINE, "phone", depth = 16))
        val phone20 = EvidenceRank.of(a(4, AnalysisSource.SHAH_ENGINE, "phone", depth = 20))
        val pending = EvidenceRank.of(a(5, AnalysisSource.CHESSKEY_IMPORT, "desktop", pass = "DEEP", status = AnalysisStatus.PENDING_PGN))
        assertTrue(deepDesktop > quickDesktop)
        assertTrue(quickDesktop > phone20) // a PC search beats any phone search
        assertTrue(phone20 > phone16)
        assertTrue(phone16 > pending) // unusable evidence never wins
        // Shorter coverage is weaker at the same strength.
        val x = a(6, AnalysisSource.SHAH_ENGINE, "phone", depth = 16)
        assertTrue(EvidenceRank.of(x, 40, 40) > EvidenceRank.of(x, 12, 40))
        // Weaker never replaces; equal may (a re-published review), stronger does.
        assertFalse(EvidenceRank.mayReplace(phone20, phone16))
        assertTrue(EvidenceRank.mayReplace(phone16, phone16))
        assertTrue(EvidenceRank.mayReplace(phone16, phone20))
    }

    @Test fun strongestIsShownAndTiesKeepTheEarlierRow() {
        val ck = a(1, AnalysisSource.CHESSKEY_IMPORT, "desktop", pass = "STANDARD", level = "classifications", createdAt = 1)
        val shah = a(2, AnalysisSource.SHAH_ENGINE, "phone", depth = 16, createdAt = 2)
        assertEquals(1L, EvidenceRank.strongest(listOf(shah, ck))!!.id)
        assertEquals(1L, ProfileAggregates.statsAnalyses(listOf(shah, ck))["g"]!!.id)
        val detail = GameDetail(Fixtures.run { io.miro.shah.core.data.db.GameEntity(key = "g", origin = "chesscom-sync", createdAt = 0, updatedAt = 0) },
            listOf(ck, shah), emptyMap(), emptyMap(), null)
        assertEquals(AnalysisSource.CHESSKEY_IMPORT, detail.shown!!.source) // labels: the deeper PC review
        assertEquals(AnalysisSource.SHAH_ENGINE, detail.evalSource!!.source) // evals: the only full analysis
        val later = a(3, AnalysisSource.SHAH_ENGINE, null, createdAt = 5)
        val earlier = a(4, AnalysisSource.CHESSKEY_IMPORT, null, createdAt = 4)
        assertEquals(4L, EvidenceRank.strongest(listOf(later, earlier))!!.id)
    }

    @Test fun aWeakerReExportNeverReplacesTheStoredReview() = runBlocking {
        val importer = BundleImporter(db) { now }
        val deep = Fixtures.fullGame(1)
        importer.import(ByteArrayInputStream(Fixtures.gzip(Fixtures.bundle(listOf(deep)))), "deep")
        val key = "chesscom:${Fixtures.uuid(1)}"
        val stored = db.analyses().get(key, AnalysisSource.CHESSKEY_IMPORT)!!
        assertEquals("DEEP", stored.pass); assertEquals(AnalysisStatus.READY, stored.status)

        // Same game, newer export, QUICK pass: kept out, reported.
        val quick = JsonObject(deep + ("analysis" to JsonObject(deep["analysis"] as JsonObject + mapOf(
            "pass" to JsonPrimitive("QUICK"), "evidenceKey" to JsonPrimitive("ev-quick"),
        ))))
        val r = importer.import(ByteArrayInputStream(Fixtures.gzip(Fixtures.bundle(listOf(quick)))), "quick")
        assertTrue(r.issues.any { it.kind == "kept-stronger" })
        val after = db.analyses().get(key, AnalysisSource.CHESSKEY_IMPORT)!!
        assertEquals(stored.id, after.id); assertEquals("DEEP", after.pass)
        assertEquals(db.analyses().moves(stored.id).size, db.analyses().moves(after.id).size)

        // A stronger one still replaces it (never-downgrade, not never-change).
        val deeper = JsonObject(deep + ("analysis" to JsonObject(deep["analysis"] as JsonObject + mapOf("evidenceKey" to JsonPrimitive("ev-deep-2")))))
        importer.import(ByteArrayInputStream(Fixtures.gzip(Fixtures.bundle(listOf(deeper)))), "deep2")
        assertEquals("ev-deep-2", db.analyses().get(key, AnalysisSource.CHESSKEY_IMPORT)!!.evidenceKey)
    }

    @Test fun phoneAnalysisKeepsTheDeeperImportedAccuracyAndLabels() = runBlocking {
        val bundle = Fixtures.bundle(listOf(Fixtures.classificationGame(1, ownerColor = "white", pgn = Fixtures.scholarPgn())))
        BundleImporter(db) { now }.import(ByteArrayInputStream(Fixtures.gzip(bundle)), "b")
        val key = "chesscom:${Fixtures.uuid(1)}"
        db.games().update(db.games().get(key)!!.copy(result = "1-0"))
        val before = db.games().get(key)!!
        val imported = db.analyses().get(key, AnalysisSource.CHESSKEY_IMPORT)!!
        val importedMoves = db.analyses().moves(imported.id)

        AnalysisPipeline(db, FakeEvaluator(), { now }).runPending()

        val after = db.games().get(key)!!
        assertEquals(AnalysisSource.CHESSKEY_IMPORT, after.accuracySource)
        assertEquals(before.myAccuracy, after.myAccuracy)
        assertEquals(importedMoves, db.analyses().moves(imported.id)) // labels untouched
        val shah = db.analyses().get(key, AnalysisSource.SHAH_ENGINE)!!
        val detail = GameDetail(after, db.analyses().forGame(key), emptyMap(), emptyMap(), null)
        assertEquals(imported.id, detail.shown!!.id)
        assertEquals(shah.id, detail.evalSource!!.id)
    }
}

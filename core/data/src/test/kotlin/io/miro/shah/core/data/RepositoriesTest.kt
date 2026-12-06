package io.miro.shah.core.data

import io.miro.shah.core.data.analysis.AnalysisPipeline
import io.miro.shah.core.data.analysis.FakeEvaluator
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.GameOrigin
import io.miro.shah.core.data.importer.BundleImporter
import io.miro.shah.core.data.profile.ErrorType
import io.miro.shah.core.data.testing.Fixtures
import io.miro.shah.core.data.testing.TestDb
import java.io.ByteArrayInputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RepositoriesTest {
    private val db = TestDb.create()
    private val now = 1_800_000_000_000L
    private val games = GameRepository(db)
    private val profile = ProfileRepository(db) { now }

    @After fun close() = db.close()

    @Test fun gameListDetailProfileAndTodayFlows() = runBlocking {
        BundleImporter(db) { now }.import(ByteArrayInputStream(Fixtures.gzip(Fixtures.bundle(listOf(Fixtures.classificationGame(1))))), "b")
        db.games().insert(GameEntity(key = "chesscom:s1", origin = GameOrigin.CHESSCOM_SYNC, pgn = Fixtures.scholarPgn("Rival", Fixtures.OWNER),
            myColor = "black", result = "1-0", myOutcome = "LOSS", endTimeMs = now - 3_600_000, createdAt = now, updatedAt = now))
        AnalysisPipeline(db, FakeEvaluator(), { now }).runPending()

        val list = games.observeGameList().first()
        assertEquals(2, list.size)
        val imported = list.single { it.game.key == "chesscom:${Fixtures.uuid(1)}" }
        assertTrue(imported.pendingImport)
        assertEquals(null, imported.shownAnalysis) // pending: never shown
        val analysed = list.single { it.game.key == "chesscom:s1" }
        assertEquals(1, analysed.errors[ErrorType.BLUNDER])
        assertEquals("done", analysed.job?.status)

        val detail = games.observeDetail("chesscom:s1").first()!!
        assertEquals("shah-engine", detail.shown?.source)
        assertEquals(7, detail.movesBySource["shah-engine"]!!.size)

        val summary = profile.observeSummary().first()
        assertEquals(2, summary.games); assertEquals(1, summary.analysedGames)

        val today = profile.observeTodayMoments().first()
        assertEquals(listOf(6), today.map { it.ply })
        profile.recordMomentAttempt("chesscom:s1", 6, found = false, revealed = true)
        assertTrue(profile.observeTodayMoments().first().isEmpty())

        val rec = profile.observePuzzleRecommendation().first()
        assertNotNull(rec.theme)
    }
}

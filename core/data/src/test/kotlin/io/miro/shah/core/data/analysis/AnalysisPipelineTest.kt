package io.miro.shah.core.data.analysis

import io.miro.shah.core.analysis.EngineEval
import io.miro.shah.core.analysis.Fact
import io.miro.shah.core.analysis.PvLine
import io.miro.shah.core.analysis.Score
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.data.Keys
import io.miro.shah.core.data.db.AnalysisSource
import io.miro.shah.core.data.db.AnalysisStatus
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.GameOrigin
import io.miro.shah.core.data.db.JobStatus
import io.miro.shah.core.data.db.KvEntity
import io.miro.shah.core.data.importer.BundleImporter
import io.miro.shah.core.data.testing.Fixtures
import io.miro.shah.core.data.testing.TestDb
import io.miro.shah.core.engine.Bound as EBound
import io.miro.shah.core.engine.EngineEval as EEval
import io.miro.shah.core.engine.PvLine as EPvLine
import io.miro.shah.core.engine.Score as EScore
import io.miro.shah.core.engine.Side as ESide
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.builtins.ListSerializer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A stand-in engine: finds mate in one by the rules, otherwise returns the first legal move at +0.20 for White.
 * Enough to make Scholar's mate a clear blunder (3...Nf6?? allows Qxf7#). No real engine is run.
 */
class FakeEvaluator(private val failAt: Int? = null, private val hangAt: Int? = null) : PositionEvaluator {
    val calls = AtomicInteger()
    val hanging = CompletableDeferred<Unit>()
    override suspend fun identity() = "Fake 1;test;d4;mpv1"
    override suspend fun evaluate(fen: String): EngineEval {
        val n = calls.incrementAndGet()
        if (n == failAt) throw IllegalStateException("engine died")
        if (n == hangAt) { hanging.complete(Unit); awaitCancellation() }
        val pos = Position.fromFen(fen)
        val mate = pos.legalMoves().firstOrNull { pos.play(it).isCheckmate }
        val sign = if (pos.sideToMove == Side.WHITE) 1 else -1
        return if (mate != null) EngineEval(fen, listOf(PvLine(1, Score.Mate(sign), listOf(mate.uci), 4)))
        else EngineEval(fen, listOf(PvLine(1, Score.Cp(20), listOf(pos.legalMoves().minByOrNull { it.uci }!!.uci), 4)))
    }
}

class AnalysisPipelineTest {
    private val db = TestDb.create()
    private var now = 1_800_000_000_000L

    @After fun close() = db.close()

    private suspend fun insertScholar(key: String = "chesscom:s1", ownerBlack: Boolean = true, result: String = "1-0", pgn: String? = null) {
        db.games().insert(
            GameEntity(
                key = key, origin = GameOrigin.CHESSCOM_SYNC, pgn = pgn ?: Fixtures.scholarPgn("Rival", Fixtures.OWNER, result),
                myColor = if (ownerBlack) "black" else "white", result = result, endTimeMs = now, createdAt = now, updatedAt = now,
            ),
        )
    }

    @Test fun analysesAFinishedGameAndStoresEvalsAndMoments() = runBlocking {
        insertScholar()
        val fake = FakeEvaluator()
        val pipeline = AnalysisPipeline(db, fake, { now })
        assertEquals(listOf("chesscom:s1"), pipeline.pending().map { it.key })
        val report = pipeline.runPending()
        assertEquals(1, report.analysed); assertEquals(0, report.remaining)
        assertEquals(7, fake.calls.get()) // 8 positions, the final checkmate needs no search

        val a = db.analyses().get("chesscom:s1", AnalysisSource.SHAH_ENGINE)!!
        assertEquals(AnalysisStatus.READY, a.status)
        assertEquals("Fake 1;test;d4;mpv1", a.engineId)
        assertEquals(AnalysisPipeline.CLASSIFIER, a.classifier)
        assertNotNull(a.winGraphJson); assertNotNull(a.phaseAccuracyJson)
        val moves = db.analyses().moves(a.id)
        assertEquals(7, moves.size)
        assertEquals(listOf(2, 4, 6), moves.filter { it.owner }.map { it.ply })
        val blunder = moves.single { it.ply == 6 }
        assertEquals("BLUNDER", blunder.classification)
        assertEquals(1, blunder.evalAfterMate) // White mates in 1, White's point of view
        assertEquals("g8f6", blunder.uci); assertEquals("Nf6", blunder.san)
        assertTrue(blunder.loss!! > 20)
        assertNotNull(blunder.factsJson)
        assertTrue(AnalysisPipeline.json.decodeFromString(ListSerializer(Fact.serializer()), blunder.factsJson!!).isNotEmpty())

        val moments = db.analyses().moments(a.id)
        val m = moments.single()
        assertEquals(6, m.ply); assertEquals("black", m.side); assertEquals("BLUNDER", m.kind)
        assertNotNull(m.fen); assertNotNull(m.bestUci); assertNotNull(m.factsJson)

        val g = db.games().get("chesscom:s1")!!
        assertEquals(AnalysisSource.SHAH_ENGINE, g.accuracySource); assertNotNull(g.myAccuracy)
        assertEquals(0, db.jobs().evalCount("chesscom:s1"))
        val job = pipeline.observeJob("chesscom:s1").first()!!
        assertEquals(JobStatus.DONE, job.status); assertEquals(8, job.positionsTotal); assertEquals(1f, job.fraction)
        // Nothing left: a second run does nothing.
        assertEquals(0, pipeline.runPending().analysed)
    }

    @Test fun resumesAfterAnEngineFailureWithoutRepeatingSearches() = runBlocking {
        insertScholar()
        val broken = FakeEvaluator(failAt = 4)
        val r1 = AnalysisPipeline(db, broken, { now }).runPending()
        assertEquals(1, r1.failed); assertEquals(1, r1.remaining)
        assertTrue(r1.error!!.contains("engine died"))
        assertEquals(3, db.jobs().evalCount("chesscom:s1"))
        assertEquals(JobStatus.FAILED, db.jobs().get("chesscom:s1")!!.status)

        val healthy = FakeEvaluator()
        val r2 = AnalysisPipeline(db, healthy, { now }).runPending()
        assertEquals(1, r2.analysed)
        assertEquals(4, healthy.calls.get()) // only the 4 positions not cached
    }

    @Test fun cancellationKeepsProgressAndIsNotAFailedAttempt() = runBlocking {
        insertScholar()
        val fake = FakeEvaluator(hangAt = 3)
        val pipeline = AnalysisPipeline(db, fake, { now })
        val run = async(Dispatchers.Default) { pipeline.analyzeGame("chesscom:s1") }
        withTimeout(10_000) { fake.hanging.await() }
        run.cancel()
        runCatching { run.await() }
        val job = db.jobs().get("chesscom:s1")!!
        assertEquals(JobStatus.QUEUED, job.status)
        assertEquals(0, job.attempts)
        assertEquals(2, db.jobs().evalCount("chesscom:s1"))
        assertNull(db.analyses().get("chesscom:s1", AnalysisSource.SHAH_ENGINE))
    }

    @Test fun neverAnalysesAnUnfinishedGame() = runBlocking {
        insertScholar(key = "chesscom:live", result = "*", pgn = Fixtures.scholarPgn("Rival", Fixtures.OWNER, "*", "*"))
        db.games().insert(GameEntity(key = "chesscom:nopgn", origin = GameOrigin.CHESSCOM_SYNC, result = "1-0", createdAt = 0, updatedAt = 0))
        val fake = FakeEvaluator()
        val pipeline = AnalysisPipeline(db, fake, { now })
        assertTrue(pipeline.pending().isEmpty())
        assertEquals(GameAnalysisOutcome.SKIPPED, pipeline.analyzeGame("chesscom:live"))
        assertEquals(GameAnalysisOutcome.SKIPPED, pipeline.analyzeGame("chesscom:nopgn"))
        assertEquals(0, fake.calls.get())
        assertEquals(JobStatus.SKIPPED, db.jobs().get("chesscom:live")!!.status)
    }

    @Test fun importedLabelsStayAndShahRowsAreAddedBeside() = runBlocking {
        val bundle = Fixtures.bundle(listOf(
            Fixtures.classificationGame(1, ownerColor = "white", pgn = Fixtures.scholarPgn()),
            Fixtures.fullGame(2),
        ))
        BundleImporter(db) { now }.import(ByteArrayInputStream(Fixtures.gzip(bundle)), "b")
        val key1 = "chesscom:${Fixtures.uuid(1)}"
        // The import has no result for game 1; Chess.com sync would add it. Simulate that.
        db.games().update(db.games().get(key1)!!.copy(result = "1-0"))
        val imported = db.analyses().get(key1, AnalysisSource.CHESSKEY_IMPORT)!!
        val importedMoves = db.analyses().moves(imported.id)

        val pipeline = AnalysisPipeline(db, FakeEvaluator(), { now })
        // The full chesskey analysis already has evals: never re-analysed. The classification-only one is upgraded.
        assertEquals(listOf(key1), pipeline.pending().map { it.key })
        pipeline.runPending()
        assertEquals(imported, db.analyses().get(key1, AnalysisSource.CHESSKEY_IMPORT))
        assertEquals(importedMoves, db.analyses().moves(imported.id))
        val shah = db.analyses().get(key1, AnalysisSource.SHAH_ENGINE)!!
        assertEquals(7, db.analyses().moves(shah.id).size)
        assertEquals(2, db.analyses().forGame(key1).size)
        // E8: the imported review ran on a desktop engine, so its accuracy stays the game's headline number.
        assertEquals(AnalysisSource.CHESSKEY_IMPORT, db.games().get(key1)!!.accuracySource)
    }

    @Test fun upgradeOfImportsCanBeSwitchedOff() = runBlocking {
        val bundle = Fixtures.bundle(listOf(Fixtures.classificationGame(1, ownerColor = "white", pgn = Fixtures.scholarPgn())))
        BundleImporter(db) { now }.import(ByteArrayInputStream(Fixtures.gzip(bundle)), "b")
        val key = "chesscom:${Fixtures.uuid(1)}"
        db.games().update(db.games().get(key)!!.copy(result = "1-0"))
        db.sync().put(KvEntity(Keys.KV_UPGRADE_IMPORTED, "false"))
        val pipeline = AnalysisPipeline(db, FakeEvaluator(), { now })
        assertTrue(pipeline.pending().isEmpty())
        db.sync().put(KvEntity(Keys.KV_UPGRADE_IMPORTED, "true"))
        assertFalse(pipeline.pending().isEmpty())
    }

    @Test fun engineResultsMapToWhitePointOfView() {
        val e = EEval(
            fen = "x", sideToMove = ESide.BLACK, complete = true, bestMove = "a7a6",
            lines = listOf(
                EPvLine(1, EScore.Mate(2, ESide.BLACK), EBound.EXACT, 12, 14, 100, 5, listOf("a7a6", "b1c3")),
                EPvLine(2, EScore.Cp(-35), EBound.LOWER, 12, 14, 100, 5, listOf("b7b6")),
                EPvLine(3, EScore.Mate(0, ESide.WHITE), EBound.EXACT, 0, 0, 0, 0, emptyList()),
            ),
        )
        val a = EngineEvalMapper.toAnalysis(e)
        assertEquals(2, a.lines.size)
        assertEquals(Score.Mate(-2), a.lines[0].score)
        assertEquals(Score.Cp(-35), a.lines[1].score)
        assertEquals(io.miro.shah.core.analysis.Bound.LOWER, a.lines[1].bound)
    }
}

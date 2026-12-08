package io.miro.shah.core.data.learning

import io.miro.shah.core.analysis.Motif
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.Times
import io.miro.shah.core.data.analysis.FakeEvaluator
import io.miro.shah.core.data.db.AnalysisEntity
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.GameOrigin
import io.miro.shah.core.data.db.KvEntity
import io.miro.shah.core.data.db.MoveEntity
import io.miro.shah.core.data.db.PatternTrend
import io.miro.shah.core.data.db.PlayerPatternEntity
import io.miro.shah.core.data.db.RecurrenceOutcome
import io.miro.shah.core.data.db.ShahDatabase
import io.miro.shah.core.data.testing.TestDb
import io.miro.shah.core.sources.chesscom.ChessComClient
import io.miro.shah.core.sources.http.SourceHttpClient
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NemesisTest {
    private var now = 1_800_000_000_000L
    private val dbA: ShahDatabase = TestDb.create()
    private val dbB: ShahDatabase = TestDb.create()

    private fun data(db: ShahDatabase) = ShahData(
        db = db,
        http = SourceHttpClient(),
        chessCom = ChessComClient(SourceHttpClient()),
        puzzleAsset = { null },
        evaluatorFactory = { FakeEvaluator() },
        clock = { now },
        zone = { ZoneOffset.UTC },
    )

    private val a = data(dbA)
    private val b = data(dbB)

    @After
    fun close() {
        dbA.close()
        dbB.close()
    }

    private suspend fun putPattern(
        db: ShahDatabase,
        key: String,
        occurrences: Int = 3,
        games: Int = 2,
        trend: PatternTrend = PatternTrend.STEADY,
        recentRate: Double = 0.4,
        trainedSince: Long? = null,
        masteredAt: Long? = null,
    ) {
        db.learning().putPatterns(
            listOf(
                PlayerPatternEntity(
                    patternKey = key,
                    occurrences = occurrences,
                    games = games,
                    trend = trend.name,
                    recentRate = recentRate,
                    previousRate = 0.2,
                    trainedSince = trainedSince,
                    masteredAt = masteredAt,
                    updatedAt = now,
                ),
            ),
        )
    }

    private suspend fun insertAnalysedGame(
        db: ShahDatabase,
        key: String,
        endTimeMs: Long,
        classification: String,
        themes: String?,
        fenBefore: String = "fen:$key",
    ) {
        db.games().insert(
            GameEntity(
                key = key,
                origin = GameOrigin.CHESSCOM_SYNC,
                myColor = "white",
                result = "1-0",
                timeClass = "rapid",
                endTimeMs = endTimeMs,
                createdAt = endTimeMs,
                updatedAt = endTimeMs,
                human = true,
            ),
        )
        val analysisId = db.analyses().insert(
            AnalysisEntity(
                gameKey = key,
                source = "shah-engine",
                level = "full",
                status = "ready",
                createdAt = endTimeMs,
            ),
        )
        db.analyses().insertMoves(
            listOf(
                MoveEntity(
                    analysisId = analysisId,
                    ply = 9,
                    gameKey = key,
                    source = "shah-engine",
                    side = "white",
                    owner = true,
                    classification = classification,
                    state = "VERIFIED",
                    phase = "MIDDLEGAME",
                    themes = themes,
                    fenBefore = fenBefore,
                ),
            ),
        )
    }

    @Test
    fun powerProgressionAndIdempotency() = runBlocking {
        putPattern(dbA, "HANGING_PIECE", occurrences = 5, games = 3, trend = PatternTrend.RISING)

        val initial = a.nemeses.list().single()
        assertEquals("HANGING_PIECE", initial.patternKey)
        assertEquals(3, initial.power)
        assertEquals(emptySet<NemesisSeal>(), initial.earnedSeals)
        assertFalse(initial.broken)
        assertNull(initial.brokenAt)
        assertEquals(1, initial.cycle)
        assertEquals(5, initial.occurrences)
        assertEquals(3, initial.gamesCount)
        assertEquals(PatternTrend.RISING, initial.trend)

        // 3 -> 2 (PUZZLE)
        now += 1_000
        val afterPuzzle = a.nemeses.recordSeal("HANGING_PIECE", NemesisSeal.PUZZLE, "puz-1")!!
        assertEquals(2, afterPuzzle.power)
        assertEquals(setOf(NemesisSeal.PUZZLE), afterPuzzle.earnedSeals)
        assertFalse(afterPuzzle.broken)
        assertNull(afterPuzzle.brokenAt)

        // Duplicate PUZZLE seal is idempotent
        now += 1_000
        val dupPuzzle = a.nemeses.recordSeal("HANGING_PIECE", NemesisSeal.PUZZLE, "puz-2")!!
        assertEquals(2, dupPuzzle.power)
        assertEquals(setOf(NemesisSeal.PUZZLE), dupPuzzle.earnedSeals)

        // 2 -> 1 (BOT_GAME)
        now += 1_000
        val afterBot = a.nemeses.recordBotGameClean("HANGING_PIECE", "play:101")!!
        assertEquals(1, afterBot.power)
        assertEquals(setOf(NemesisSeal.PUZZLE, NemesisSeal.BOT_GAME), afterBot.earnedSeals)
        assertFalse(afterBot.broken)
        assertNull(afterBot.brokenAt)

        // Duplicate BOT_GAME seal is idempotent
        now += 1_000
        assertEquals(1, a.nemeses.recordBotGameClean("HANGING_PIECE", "play:102")!!.power)

        // 1 -> 0 (REAL_GAME) -> broken!
        now += 5_000
        val brokenTime = now
        val broken = a.nemeses.recordSeal("HANGING_PIECE", NemesisSeal.REAL_GAME, "chesscom:g9")!!
        assertEquals(0, broken.power)
        assertEquals(setOf(NemesisSeal.PUZZLE, NemesisSeal.BOT_GAME, NemesisSeal.REAL_GAME), broken.earnedSeals)
        assertTrue(broken.broken)
        assertEquals(brokenTime, broken.brokenAt)
        assertEquals(1, broken.cycle)

        // Re-recording any seal after break is idempotent and keeps original brokenAt
        now += 10_000
        val afterDup = a.nemeses.recordSeal("HANGING_PIECE", NemesisSeal.PUZZLE, "puz-3")!!
        assertEquals(0, afterDup.power)
        assertTrue(afterDup.broken)
        assertEquals(brokenTime, afterDup.brokenAt)
        assertEquals(1, afterDup.cycle)

        // Persisted in kv under exact key "nemesis.seals.v1"
        val raw = dbA.sync().get(NemesisRepository.KEY)
        assertNotNull(raw)
        assertEquals("nemesis.seals.v1", NemesisRepository.KEY)
        assertEquals(1, NemesisRepository.decode(raw).getValue("HANGING_PIECE").timesBroken)
    }

    @Test
    fun puzzleThemeMatchingAwardsPuzzleSealToActiveNemesesOnly() = runBlocking {
        putPattern(dbA, "FORK", occurrences = 4, games = 3)
        putPattern(dbA, "HANGING_PIECE", occurrences = 3, games = 2)
        putPattern(dbA, "BACK_RANK", occurrences = 2, games = 2)
        putPattern(dbA, "OPENING_PHASE", occurrences = 2, games = 2)

        // Solve a fork puzzle (mixed case + whitespace) -> only FORK gets PUZZLE seal
        val forkMatched = a.nemeses.recordPuzzleSolved(listOf(" Fork ", "middlegame"), puzzleId = "p-fork")
        assertEquals(listOf("FORK"), forkMatched.map { it.patternKey })
        assertEquals(2, forkMatched.single().power)
        assertEquals(setOf(NemesisSeal.PUZZLE), forkMatched.single().earnedSeals)
        assertEquals(3, a.nemeses.get("HANGING_PIECE")!!.power)
        assertEquals(3, a.nemeses.get("BACK_RANK")!!.power)
        assertEquals(3, a.nemeses.get("OPENING_PHASE")!!.power)

        // Solve a hangingPiece puzzle -> HANGING_PIECE gets PUZZLE seal
        val hangingMatched = a.nemeses.recordPuzzleSolved(listOf("hangingPiece", "endgame"), puzzleId = "p-hang")
        assertEquals(listOf("HANGING_PIECE"), hangingMatched.map { it.patternKey })
        assertEquals(2, hangingMatched.single().power)

        // Solve a backRankMate puzzle -> BACK_RANK gets PUZZLE seal
        val backRankMatched = a.nemeses.recordPuzzleSolved(listOf("backRankMate", "mateIn2"), puzzleId = "p-br")
        assertEquals(listOf("BACK_RANK"), backRankMatched.map { it.patternKey })
        assertEquals(2, backRankMatched.single().power)

        // Solve an opening puzzle -> OPENING_PHASE gets PUZZLE seal
        val openingMatched = a.nemeses.recordPuzzleSolved(listOf("opening"), puzzleId = "p-op")
        assertEquals(listOf("OPENING_PHASE"), openingMatched.map { it.patternKey })
        assertEquals(2, openingMatched.single().power)

        // Break FORK completely; subsequent fork puzzles must not match broken nemeses
        a.nemeses.recordBotGameClean("FORK", "play:1")
        a.nemeses.recordSeal("FORK", NemesisSeal.REAL_GAME, "chesscom:g1")
        assertTrue(a.nemeses.get("FORK")!!.broken)
        assertTrue(a.nemeses.recordPuzzleSolved(listOf("fork"), puzzleId = "p-fork-2").isEmpty())
    }

    @Test
    fun mappingHelpersCoverPuzzleThemesAndSteeringMotifs() {
        assertEquals(listOf("hangingPiece"), NemesisMappings.puzzleThemesFor("HANGING_PIECE"))
        assertEquals(listOf("hangingPiece"), NemesisMappings.puzzleThemesFor("LEFT_PIECE_EN_PRISE"))
        assertEquals(listOf("fork"), NemesisMappings.puzzleThemesFor("FORK"))
        assertEquals(listOf("backRankMate"), NemesisMappings.puzzleThemesFor("BACK_RANK"))
        assertEquals(listOf("opening"), NemesisMappings.puzzleThemesFor("OPENING_PHASE"))
        assertTrue("mate" in NemesisMappings.puzzleThemesFor("MISSED_MATE"))
        assertTrue("mateIn2" in NemesisMappings.puzzleThemesFor("MISSED_MATE"))

        assertEquals(setOf(Motif.FORK.name), NemesisMappings.steeringMotifsFor("FORK"))
        assertEquals(setOf(Motif.HANGING_PIECE.name), NemesisMappings.steeringMotifsFor("HANGING_PIECE"))
        assertEquals(setOf(Motif.BACK_RANK_MATE.name), NemesisMappings.steeringMotifsFor("BACK_RANK"))
        assertTrue(Motif.PIN.name in NemesisMappings.steeringMotifsFor("ALLOWED_TACTIC"))
        assertTrue("FORK" in NemesisMappings.patternsForPuzzleThemes(listOf("fork")))
        assertTrue("BACK_RANK" in NemesisMappings.patternsForPuzzleThemes(listOf("backRankMate")))
        assertTrue("MISSED_MATE" in NemesisMappings.patternsForPuzzleThemes(listOf("mateIn1")))
    }

    @Test
    fun learningLoopAvoidedBreaksNemesisAndRepeatedReawakensNextCycle() = runBlocking {
        // Two analysed games with FORK blunders build a recurring FORK Nemesis
        insertAnalysedGame(dbA, "chesscom:g1", now - 10 * Times.DAY_MS, "BLUNDER", "FORK")
        insertAnalysedGame(dbA, "chesscom:g2", now - 9 * Times.DAY_MS, "MISTAKE", "FORK")
        a.playerModel.rebuild()

        val initial = a.nemeses.get("FORK")!!
        assertEquals(3, initial.power)
        assertEquals(1, initial.cycle)

        // Earn PUZZLE + BOT_GAME seals (also marks FORK trained at `now - 8d`)
        now -= 8 * Times.DAY_MS
        a.nemeses.recordPuzzleSolved(listOf("fork"), "p1")
        a.nemeses.recordBotGameClean("FORK", "play:1")
        assertEquals(1, a.nemeses.get("FORK")!!.power)
        assertNotNull("earning a seal marks the pattern trained for real-game checks", dbA.learning().pattern("FORK")?.trainedSince)

        // Wire a LearningLoop with a deterministic probe that marks g3 as having a FORK opportunity handled cleanly
        val loop = LearningLoop(
            db = dbA,
            clock = { now },
            reviews = a.reviews,
            model = a.playerModel,
            probe = { fen, _ -> if (fen == "fen:chesscom:g3") setOf("FORK") else emptySet() },
            nemeses = a.nemeses,
        )

        // Game 3: clean move in a FORK position -> AVOIDED -> awards REAL_GAME -> Nemesis broken!
        now += 2 * Times.DAY_MS
        insertAnalysedGame(dbA, "chesscom:g3", now, "BEST", null, fenBefore = "fen:chesscom:g3")
        val breakTime = now
        val update3 = loop.onGameAnalysed("chesscom:g3")
        assertEquals(LearningUpdate.Status.UPDATED, update3.status)
        assertEquals(RecurrenceOutcome.AVOIDED, update3.findings.single { it.patternKey == "FORK" }.outcome)

        val broken = a.nemeses.get("FORK")!!
        assertTrue(broken.broken)
        assertEquals(0, broken.power)
        assertEquals(setOf(NemesisSeal.PUZZLE, NemesisSeal.BOT_GAME, NemesisSeal.REAL_GAME), broken.earnedSeals)
        assertEquals(breakTime, broken.brokenAt)
        assertEquals(1, broken.cycle)

        // Game 4: NOT_SEEN -> remains broken in cycle 1
        now += Times.DAY_MS
        insertAnalysedGame(dbA, "chesscom:g4", now, "BEST", null, fenBefore = "fen:chesscom:g4")
        val update4 = loop.onGameAnalysed("chesscom:g4")
        assertEquals(RecurrenceOutcome.NOT_SEEN, update4.findings.single { it.patternKey == "FORK" }.outcome)
        assertTrue(a.nemeses.get("FORK")!!.broken)
        assertEquals(1, a.nemeses.get("FORK")!!.cycle)

        // Game 5: REPEATED after break -> re-awakens at power 3, cycle 2, seals cleared, timesBroken preserved
        now += Times.DAY_MS
        insertAnalysedGame(dbA, "chesscom:g5", now, "BLUNDER", "FORK", fenBefore = "fen:chesscom:g5")
        val update5 = loop.onGameAnalysed("chesscom:g5")
        assertEquals(RecurrenceOutcome.REPEATED, update5.findings.single { it.patternKey == "FORK" }.outcome)

        val reawakened = a.nemeses.get("FORK")!!
        assertFalse(reawakened.broken)
        assertEquals(3, reawakened.power)
        assertEquals(emptySet<NemesisSeal>(), reawakened.earnedSeals)
        assertNull(reawakened.brokenAt)
        assertEquals(2, reawakened.cycle)
        assertEquals(1, NemesisRepository.decode(dbA.sync().get(NemesisRepository.KEY)).getValue("FORK").timesBroken)

        // Breaking again in cycle 2 increments timesBroken to 2
        now += 1_000
        a.nemeses.recordSeal("FORK", NemesisSeal.PUZZLE, "p2")
        a.nemeses.recordSeal("FORK", NemesisSeal.BOT_GAME, "play:2")
        a.nemeses.recordSeal("FORK", NemesisSeal.REAL_GAME, "chesscom:g6")
        val brokenAgain = a.nemeses.get("FORK")!!
        assertTrue(brokenAgain.broken)
        assertEquals(0, brokenAgain.power)
        assertEquals(2, brokenAgain.cycle)
        assertEquals(2, NemesisRepository.decode(dbA.sync().get(NemesisRepository.KEY)).getValue("FORK").timesBroken)
    }

    @Test
    fun repeatedOnUnbrokenNemesisPreservesEarnedSeals() = runBlocking {
        putPattern(dbA, "PIN", occurrences = 3, games = 2)
        a.nemeses.recordSeal("PIN", NemesisSeal.PUZZLE, "p1")
        val afterRepeat = a.nemeses.onRecurrence("PIN", RecurrenceOutcome.REPEATED, "chesscom:g2")!!
        assertEquals(2, afterRepeat.power)
        assertEquals(setOf(NemesisSeal.PUZZLE), afterRepeat.earnedSeals)
        assertEquals(1, afterRepeat.cycle)
        assertFalse(afterRepeat.broken)
    }

    @Test
    fun hiddenPatternsAreExcludedFromObserveAndRecord() = runBlocking {
        putPattern(dbA, "HANGING_PIECE", occurrences = 4, games = 3)
        putPattern(dbA, "FORK", occurrences = 3, games = 2)
        a.nemeses.recordSeal("HANGING_PIECE", NemesisSeal.PUZZLE, "p1")

        assertEquals(setOf("HANGING_PIECE", "FORK"), a.nemeses.observeNemeses().first().map { it.patternKey }.toSet())

        // Hide HANGING_PIECE -> vanishes from observeNemeses() and list(), ignores new seals
        a.memory.hide("HANGING_PIECE")
        assertEquals(listOf("FORK"), a.nemeses.observeNemeses().first().map { it.patternKey })
        assertEquals(listOf("FORK"), a.nemeses.list().map { it.patternKey })
        assertNull(a.nemeses.recordSeal("HANGING_PIECE", NemesisSeal.BOT_GAME, "play:1"))
        assertTrue(a.nemeses.recordPuzzleSolved(listOf("hangingPiece"), "p2").isEmpty())

        // Show HANGING_PIECE again -> reappears with its previously earned PUZZLE seal preserved
        a.memory.show("HANGING_PIECE")
        val restored = a.nemeses.observeNemeses().first().first { it.patternKey == "HANGING_PIECE" }
        assertEquals(2, restored.power)
        assertEquals(setOf(NemesisSeal.PUZZLE), restored.earnedSeals)
    }

    @Test
    fun qualificationThresholdsAndOrdering() = runBlocking {
        putPattern(dbA, "SINGLE_HIT", occurrences = 1, games = 1, recentRate = 0.9)
        putPattern(dbA, "ONE_GAME_ONLY", occurrences = 4, games = 1, recentRate = 0.9)
        putPattern(dbA, "GONE_PATTERN", occurrences = 3, games = 2, trend = PatternTrend.GONE, recentRate = 0.0)
        putPattern(dbA, "ALREADY_MASTERED", occurrences = 3, games = 2, masteredAt = now - 1_000, recentRate = 0.5)

        putPattern(dbA, "PIN", occurrences = 3, games = 2, trend = PatternTrend.STEADY, recentRate = 0.3)
        putPattern(dbA, "FORK", occurrences = 4, games = 3, trend = PatternTrend.RISING, recentRate = 0.6)
        putPattern(dbA, "HANGING_PIECE", occurrences = 5, games = 4, trend = PatternTrend.RISING, recentRate = 0.8)

        // Break HANGING_PIECE so it drops below active nemeses despite highest rate
        a.nemeses.recordSeal("HANGING_PIECE", NemesisSeal.PUZZLE)
        a.nemeses.recordSeal("HANGING_PIECE", NemesisSeal.BOT_GAME)
        a.nemeses.recordSeal("HANGING_PIECE", NemesisSeal.REAL_GAME)

        val ordered = a.nemeses.list()
        assertEquals(listOf("FORK", "PIN", "HANGING_PIECE"), ordered.map { it.patternKey })
        assertFalse(ordered[0].broken)
        assertFalse(ordered[1].broken)
        assertTrue(ordered[2].broken)
        assertNull(a.nemeses.recordSeal("SINGLE_HIT", NemesisSeal.PUZZLE))
        assertNull(a.nemeses.recordSeal("ONE_GAME_ONLY", NemesisSeal.PUZZLE))
    }

    @Test
    fun learningBackupRoundTripMergeAndBackwardCompatibility() = runBlocking {
        putPattern(dbA, "FORK", occurrences = 4, games = 3)
        putPattern(dbA, "HANGING_PIECE", occurrences = 3, games = 2)
        // Break FORK on device A; partial progress (PUZZLE) on HANGING_PIECE
        a.nemeses.recordSeal("FORK", NemesisSeal.PUZZLE, "p-fork")
        a.nemeses.recordSeal("FORK", NemesisSeal.BOT_GAME, "play:1")
        now += 2_000
        val forkBrokenAt = now
        a.nemeses.recordSeal("FORK", NemesisSeal.REAL_GAME, "chesscom:g1")
        a.nemeses.recordSeal("HANGING_PIECE", NemesisSeal.PUZZLE, "p-hang")

        val json = a.learningBackup.exportJson("0.6.1")
        assertTrue(json.contains("\"nemeses\""))

        // Preview on fresh device B writes nothing and counts nemeses accurately
        val preview = b.learningBackup.preview(json)
        assertEquals(RestoreReport.Status.OK, preview.status)
        assertEquals(2, preview.file?.nemeses)
        assertEquals(0, preview.phone?.nemeses)
        assertEquals(MergeCount(added = 2), preview.nemeses)
        assertFalse(preview.emptyFile)
        assertFalse(preview.nothingToMerge)
        assertTrue("preview must not write", b.nemeses.list().isEmpty())

        // Restore on device B preserves seals, broken state, brokenAt, and cycle
        val report = b.learningBackup.restore(json)
        assertEquals(RestoreReport.Status.OK, report.status)
        assertEquals(MergeCount(added = 2), report.nemeses)
        val bFork = b.nemeses.get("FORK")!!
        assertTrue(bFork.broken)
        assertEquals(0, bFork.power)
        assertEquals(forkBrokenAt, bFork.brokenAt)
        assertEquals(1, bFork.cycle)
        val bHang = b.nemeses.get("HANGING_PIECE")!!
        assertFalse(bHang.broken)
        assertEquals(2, bHang.power)
        assertEquals(setOf(NemesisSeal.PUZZLE), bHang.earnedSeals)

        // Restoring the exact same backup again is a no-op
        assertTrue(b.learningBackup.preview(json).nothingToMerge)
        val twice = b.learningBackup.restore(json)
        assertEquals(MergeCount(kept = 2), twice.nemeses)

        // Merge across devices in same cycle unions seals without losing either device's progress
        now += 3_000
        b.nemeses.recordBotGameClean("HANGING_PIECE", "play:b1")
        now += 1_000
        a.nemeses.recordSeal("HANGING_PIECE", NemesisSeal.REAL_GAME, "chesscom:a2")
        val mergedReport = b.learningBackup.restore(a.learningBackup.exportJson("0.6.1"))
        assertEquals(RestoreReport.Status.OK, mergedReport.status)
        val bHangMerged = b.nemeses.get("HANGING_PIECE")!!
        assertTrue("union of PUZZLE + BOT_GAME (B) + REAL_GAME (A) breaks the nemesis", bHangMerged.broken)
        assertEquals(0, bHangMerged.power)
        assertEquals(setOf(NemesisSeal.PUZZLE, NemesisSeal.BOT_GAME, NemesisSeal.REAL_GAME), bHangMerged.earnedSeals)

        // Higher cycle on A advances B during merge
        now += 5_000
        a.nemeses.onRecurrence("FORK", RecurrenceOutcome.REPEATED, "chesscom:a9")
        assertEquals(2, a.nemeses.get("FORK")!!.cycle)
        val cycleReport = b.learningBackup.restore(a.learningBackup.exportJson("0.6.1"))
        assertEquals(RestoreReport.Status.OK, cycleReport.status)
        val bForkCycle2 = b.nemeses.get("FORK")!!
        assertEquals(2, bForkCycle2.cycle)
        assertEquals(3, bForkCycle2.power)
        assertFalse(bForkCycle2.broken)

        // Cycle-2 cross-device union break increments timesBroken from 1 to 2
        now += 1_000
        a.nemeses.recordSeal("FORK", NemesisSeal.PUZZLE, "p-fork-c2")
        a.nemeses.recordBotGameClean("FORK", "play:a-c2")
        now += 1_000
        b.nemeses.recordSeal("FORK", NemesisSeal.REAL_GAME, "chesscom:b-c2")
        assertEquals(RestoreReport.Status.OK, b.learningBackup.restore(a.learningBackup.exportJson("0.6.1")).status)
        val bForkCycle2Broken = b.nemeses.get("FORK")!!
        assertTrue(bForkCycle2Broken.broken)
        assertEquals(2, bForkCycle2Broken.cycle)
        assertEquals(2, NemesisRepository.decode(dbB.sync().get(NemesisRepository.KEY)).getValue("FORK").timesBroken)

        // Old backup JSON without "nemeses" field restores cleanly: MERGE keeps local, REPLACE wipes local
        val oldBackup = """{"schema":"shah.learning/v1","exportedAt":1}"""
        val oldMerge = b.learningBackup.restore(oldBackup, RestoreMode.MERGE)
        assertEquals(RestoreReport.Status.OK, oldMerge.status)
        assertEquals(2, b.nemeses.list().size)

        val oldReplace = b.learningBackup.restore(oldBackup, RestoreMode.REPLACE)
        assertEquals(RestoreReport.Status.OK, oldReplace.status)
        assertTrue(b.nemeses.list().isEmpty())
    }

    @Test
    fun corruptStorageIsDecodedLenientlyWithoutCrashing() = runBlocking {
        // Corrupt root JSON returns empty list and refuses overwrite
        dbA.sync().put(KvEntity(NemesisRepository.KEY, "{not-an-array"))
        assertTrue(NemesisRepository.decodePreserving(dbA.sync().get(NemesisRepository.KEY)).corruptRoot)
        putPattern(dbA, "FORK", occurrences = 3, games = 2)
        assertEquals(3, a.nemeses.list().single().power)
        assertNull("must not overwrite corrupt root storage", a.nemeses.recordSeal("FORK", NemesisSeal.PUZZLE))

        // Mixed array with one malformed element keeps valid records and preserves the unknown row
        val mixed = """[{"patternKey":"FORK","cycle":1,"seals":["PUZZLE"]},{"patternKey":"","cycle":0}]"""
        dbA.sync().put(KvEntity(NemesisRepository.KEY, mixed))
        val decoded = NemesisRepository.decodePreserving(dbA.sync().get(NemesisRepository.KEY))
        assertFalse(decoded.corruptRoot)
        assertEquals(1, decoded.records.size)
        assertEquals(1, decoded.preserved.size)
        assertEquals(2, a.nemeses.get("FORK")!!.power)
    }
}
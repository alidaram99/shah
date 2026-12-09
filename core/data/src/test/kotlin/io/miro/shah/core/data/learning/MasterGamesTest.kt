package io.miro.shah.core.data.learning

import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.analysis.FakeEvaluator
import io.miro.shah.core.data.db.KvEntity
import io.miro.shah.core.data.db.PatternTrend
import io.miro.shah.core.data.db.PlayerPatternEntity
import io.miro.shah.core.data.db.ProfileSnapshotEntity
import io.miro.shah.core.data.db.ShahDatabase
import io.miro.shah.core.data.db.SnapshotKind
import io.miro.shah.core.data.testing.TestDb
import io.miro.shah.core.sources.chesscom.ChessComClient
import io.miro.shah.core.sources.http.SourceHttpClient
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MasterGamesTest {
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

    private fun hasArabic(text: String): Boolean = text.any { it in '\u0600'..'\u06FF' }

    // =============================================================================================
    // 1. Catalog integrity (12 curated iconic games)
    // =============================================================================================

    @Test
    fun catalogHas12UniqueVerifiedGamesWithLegalMovesAndAlternatives() {
        val games = MasterGameCatalog.ALL
        assertEquals("Catalog must have 12 curated games", 12, games.size)
        assertEquals("All game IDs must be unique", 12, games.map { it.id }.toSet().size)
        assertTrue("Catalog must span Foundations (600..900)", games.count { it.difficultyMin == 600 && it.difficultyMax == 900 } >= 3)
        assertTrue("Catalog must span Club (900..1200)", games.count { it.difficultyMin == 900 && it.difficultyMax == 1200 } >= 3)
        assertTrue("Catalog must span Intermediate (1200..1600)", games.count { it.difficultyMin == 1200 && it.difficultyMax == 1600 } >= 3)
        assertTrue("Catalog must include both WHITE and BLACK study perspectives", games.map { it.focusSide }.toSet() == setOf(Side.WHITE, Side.BLACK))

        for (game in games) {
            assertTrue("${game.id}: titleEn blank", game.titleEn.isNotBlank())
            assertTrue("${game.id}: titleAr blank/non-Arabic", game.titleAr.isNotBlank() && hasArabic(game.titleAr))
            assertTrue("${game.id}: summaryEn blank", game.summaryEn.isNotBlank())
            assertTrue("${game.id}: summaryAr blank/non-Arabic", game.summaryAr.isNotBlank() && hasArabic(game.summaryAr))
            assertTrue("${game.id}: white/black/event/eco required", game.white.isNotBlank() && game.black.isNotBlank() && game.event.isNotBlank() && game.eco.isNotBlank())
            assertTrue("${game.id}: difficultyMin < difficultyMax", game.difficultyMin < game.difficultyMax)
            assertTrue("${game.id}: targetPatterns non-empty", game.targetPatterns.isNotEmpty())
            assertTrue("${game.id}: themes non-empty", game.themes.isNotEmpty())
            assertTrue("${game.id}: lessonsEn non-empty", game.lessonsEn.isNotEmpty() && game.lessonsEn.all { it.isNotBlank() })
            assertTrue("${game.id}: lessonsAr non-empty Arabic", game.lessonsAr.isNotEmpty() && game.lessonsAr.all { it.isNotBlank() && hasArabic(it) })
            assertTrue("${game.id}: movesUci non-empty", game.movesUci.size >= 10)
            assertTrue("${game.id}: keyMoments non-empty", game.keyMoments.size >= 3)

            // Replay every move from START_FEN via :core:chess Position
            val positions = ArrayList<Position>(game.movesUci.size + 1)
            var pos = Position.fromFen(Position.START_FEN)
            positions += pos
            for ((idx, uci) in game.movesUci.withIndex()) {
                assertTrue("${game.id}: move ply ${idx + 1} ($uci) must be legal at ${pos.fen}", pos.isLegal(uci))
                pos = pos.play(uci)
                positions += pos
            }

            // Verify every key moment and every candidate alternative move
            var lastPly = 0
            for (moment in game.keyMoments) {
                assertTrue("${game.id}: moment ply ${moment.ply} must be in 1..${game.movesUci.size}", moment.ply in 1..game.movesUci.size)
                assertTrue("${game.id}: moment plies must be strictly ascending", moment.ply > lastPly)
                lastPly = moment.ply

                val before = positions[moment.ply - 1]
                val playedUci = game.movesUci[moment.ply - 1]
                assertEquals("${game.id}: moment ply ${moment.ply} turn should match focusSide", game.focusSide, before.sideToMove)
                assertTrue("${game.id}: moment ply ${moment.ply} needs candidate alternatives", moment.alternativesUci.isNotEmpty())
                assertEquals("${game.id}: moment ply ${moment.ply} alternatives must be distinct", moment.alternativesUci.size, moment.alternativesUci.toSet().size)
                for (alt in moment.alternativesUci) {
                    assertNotEquals("${game.id}: alternative $alt at ply ${moment.ply} must differ from played $playedUci", playedUci, alt)
                    assertTrue("${game.id}: alternative $alt at ply ${moment.ply} must be legal at ${before.fen}", before.isLegal(alt))
                }

                assertTrue("${game.id}@${moment.ply}: promptEn blank", moment.promptEn.isNotBlank())
                assertTrue("${game.id}@${moment.ply}: promptAr blank/non-Arabic", moment.promptAr.isNotBlank() && hasArabic(moment.promptAr))
                assertTrue("${game.id}@${moment.ply}: lessonEn blank", moment.lessonEn.isNotBlank())
                assertTrue("${game.id}@${moment.ply}: lessonAr blank/non-Arabic", moment.lessonAr.isNotBlank() && hasArabic(moment.lessonAr))
                assertTrue("${game.id}@${moment.ply}: principleEn blank", moment.principleEn.isNotBlank())
                assertTrue("${game.id}@${moment.ply}: principleAr blank/non-Arabic", moment.principleAr.isNotBlank() && hasArabic(moment.principleAr))
            }
        }
    }

    // =============================================================================================
    // 2. Coach selector logic (MasterGameSelector)
    // =============================================================================================

    @Test
    fun selectorTargetsPlayerRatingBandAndFallsBackGracefullyWhenUnrated() {
        val unrated = MasterGameSelector.selectDaily(
            catalog = MasterGameCatalog.ALL,
            dayKey = "2026-12-09",
            rating = null,
        )
        assertEquals(MasterGameSelector.DEFAULT_RATING, unrated.effectiveRating)
        assertEquals(2, unrated.recommended.size)
        assertTrue("Unrated player gets Foundations 600..900", unrated.recommended.all { it.game.difficultyMin == 600 && it.reason.levelMatch })

        val beginner = MasterGameSelector.selectDaily(
            catalog = MasterGameCatalog.ALL,
            dayKey = "2026-12-09",
            rating = 650,
            preferences = MasterGamePreferences(dailyCount = 3),
        )
        assertEquals(3, beginner.recommended.size)
        assertTrue("650 player gets 600..900 band", beginner.recommended.all { it.game.difficultyMin == 600 && it.reason.levelMatch })

        val intermediate = MasterGameSelector.selectDaily(
            catalog = MasterGameCatalog.ALL,
            dayKey = "2026-12-09",
            rating = 1400,
            preferences = MasterGamePreferences(dailyCount = 3),
        )
        assertEquals(3, intermediate.recommended.size)
        assertTrue("1400 player gets 1200..1600 band", intermediate.recommended.all { it.game.difficultyMin == 1200 && it.reason.levelMatch })
    }

    @Test
    fun selectorPrioritizesActiveNemesisAndRecurringPatternsWithTransparentReasons() {
        val trappedPattern = PlayerPatternEntity(
            patternKey = "TRAPPED_PIECE",
            occurrences = 5,
            games = 4,
            trend = PatternTrend.RISING.name,
            recentRate = 0.8,
            previousRate = 0.2,
            updatedAt = now,
        )
        val trappedNemesis = NemesisState(
            patternKey = "TRAPPED_PIECE",
            power = 2,
            earnedSeals = setOf(NemesisSeal.PUZZLE),
            broken = false,
            brokenAt = null,
            cycle = 1,
            occurrences = 5,
            gamesCount = 4,
            trend = PatternTrend.RISING,
            puzzleThemes = listOf("trappedPiece"),
            steeringMotifs = setOf("TRAPPED_PIECE"),
        )

        val plan = MasterGameSelector.selectDaily(
            catalog = MasterGameCatalog.ALL,
            dayKey = "2026-12-09",
            rating = 1050,
            activePatterns = listOf(trappedPattern),
            activeNemeses = listOf(trappedNemesis),
            preferences = MasterGamePreferences(dailyCount = 2),
        )

        val top = plan.recommended.first()
        assertEquals("winter-capablanca-1919", top.game.id)
        assertTrue("Reason lists TRAPPED_PIECE", "TRAPPED_PIECE" in top.reason.matchedPatterns)
        assertTrue("Reason flags matchedNemesis", top.reason.matchedNemesis)
        assertTrue("Reason flags levelMatch", top.reason.levelMatch)
        assertTrue("Reason flags unstudied", top.reason.unstudied)
    }

    @Test
    fun selectorHonorsExplicitUserFocusGoalsOverDefaultSelection() {
        val plan = MasterGameSelector.selectDaily(
            catalog = MasterGameCatalog.ALL,
            dayKey = "2026-12-09",
            rating = 1050,
            preferences = MasterGamePreferences(
                dailyCount = 2,
                preferredDifficulty = DifficultyPreference.ALL,
                focusThemes = setOf("endgame"),
                focusPatterns = setOf("ENDGAME"),
            ),
        )
        assertEquals(2, plan.recommended.size)
        assertTrue("Every top pick should match ENDGAME/endgame goal", plan.recommended.all {
            "ENDGAME" in it.reason.matchedGoals && "endgame" in it.reason.matchedGoals
        })
    }

    @Test
    fun selectorDeprioritizesCompletedGamesAndHonorsPinSkipSwapAndManualMode() {
        val day = "2026-12-09"
        val baseline = MasterGameSelector.selectDaily(MasterGameCatalog.ALL, day, rating = 700)
        val firstPickId = baseline.recommended.first().game.id

        // Completing the first pick pushes unstudied games ahead.
        val afterComplete = MasterGameSelector.selectDaily(
            catalog = MasterGameCatalog.ALL,
            dayKey = day,
            rating = 700,
            progress = mapOf(firstPickId to MasterGameProgress(firstPickId, startedAt = now, completedAt = now, runs = 1, updatedAt = now)),
        )
        assertFalse("Completed game should be deprioritized below unstudied games", afterComplete.recommended.any { it.game.id == firstPickId })

        // Pinning an intermediate game forces it to slot #1 with pinnedByUser = true.
        val pinned = MasterGameSelector.selectDaily(
            catalog = MasterGameCatalog.ALL,
            dayKey = day,
            rating = 700,
            pinnedGameIds = listOf("byrne-fischer-1956"),
        )
        assertEquals("byrne-fischer-1956", pinned.recommended.first().game.id)
        assertTrue(pinned.recommended.first().reason.pinnedByUser)
        assertTrue(pinned.allGames.first { it.game.id == "byrne-fischer-1956" }.isPinnedToday)

        // Skipping excludes from recommended today, but keeps it visible in allGames (R8).
        val skipped = MasterGameSelector.selectDaily(
            catalog = MasterGameCatalog.ALL,
            dayKey = day,
            rating = 700,
            progress = mapOf(firstPickId to MasterGameProgress(firstPickId, skippedDay = day, updatedAt = now)),
        )
        assertFalse(skipped.recommended.any { it.game.id == firstPickId })
        assertTrue(skipped.allGames.first { it.game.id == firstPickId }.isSkippedToday)

        // Manual browsing mode (coachGuided = false): only pinned games in recommended, all 12 in allGames.
        val manual = MasterGameSelector.selectDaily(
            catalog = MasterGameCatalog.ALL,
            dayKey = day,
            rating = 700,
            preferences = MasterGamePreferences(coachGuided = false),
        )
        assertTrue("Manual mode without pins has no unsolicited recommendations", manual.recommended.isEmpty())
        assertEquals(12, manual.allGames.size)
    }

    @Test
    fun dailyCountIsClamped1To5AndNeverBlocksExtraStudyR8() = runBlocking {
        val clampedHigh = a.masterGames.updatePreferences { it.copy(dailyCount = 99) }
        assertEquals(MasterGamePreferences.MAX_DAILY_COUNT, clampedHigh.dailyCount)

        val clampedLow = a.masterGames.updatePreferences { it.copy(dailyCount = 0) }
        assertEquals(MasterGamePreferences.MIN_DAILY_COUNT, clampedLow.dailyCount)

        val day = "2026-12-09"
        val plan = a.masterGames.dailyPlan(day)
        assertEquals(1, plan.recommended.size)
        assertEquals(12, plan.allGames.size)

        // R8: even with dailyCount = 1 and a game skipped today, user can open, study, and complete 4 games freely.
        val pickedIds = listOf("morphy-opera-1858", "legal-saint-brie-1750", "byrne-fischer-1956", "lasker-capablanca-1914")
        a.masterGames.skipForToday(day, "byrne-fischer-1956")
        for (id in pickedIds) {
            val mid = a.masterGames.recordProgress(id, lastPly = 10, studiedMomentPly = MasterGameCatalog.byId(id)!!.keyMoments.first().ply)
            assertEquals(10, mid.lastPly)
            val done = a.masterGames.markCompleted(id)
            assertTrue(done.completed)
            assertEquals(1, done.runs)
        }
        assertEquals(4, a.masterGames.state().progress.count { it.completed })
    }

    // =============================================================================================
    // 3. Persistence, live plan flows, lenient decoding & backup/restore
    // =============================================================================================

    @Test
    fun repositoryPersistsStateInKvWithoutSchemaBumpAndReactsToRatingPatternsPinSkipSwap() = runBlocking {
        val day = "2026-12-09"
        // Seed rating via profile snapshot and a recurring pattern.
        dbA.profile().insert(
            ProfileSnapshotEntity(
                kind = SnapshotKind.CHESSCOM_RATING,
                timeClass = "rapid",
                rating = 1050,
                takenAt = now,
            ),
        )
        dbA.learning().putPatterns(
            listOf(
                PlayerPatternEntity(
                    patternKey = "BACK_RANK",
                    occurrences = 4,
                    games = 3,
                    trend = PatternTrend.RISING.name,
                    recentRate = 0.7,
                    previousRate = 0.2,
                    updatedAt = now,
                ),
            ),
        )

        val initialPlan = a.masterGames.observeDailyPlan(day).first()
        assertEquals(1050, initialPlan.effectiveRating)
        assertEquals(2, initialPlan.recommended.size)
        assertTrue(
            "Top recommendation should target BACK_RANK",
            "BACK_RANK" in initialPlan.recommended.first().reason.matchedPatterns,
        )

        // Swap out the top recommendation and verify a fresh replacement enters.
        val oldTopId = initialPlan.recommended.first().game.id
        val swappedPlan = a.masterGames.swapRecommendation(day, oldTopId)
        assertFalse("Swapped game should leave today's recommendations", swappedPlan.recommended.any { it.game.id == oldTopId })
        assertEquals(2, swappedPlan.recommended.size)

        // Pin the swapped game back: it overrides the swap and returns to slot #1.
        a.masterGames.pinForToday(day, oldTopId)
        val repinnedPlan = a.masterGames.dailyPlan(day)
        assertEquals(oldTopId, repinnedPlan.recommended.first().game.id)
        assertTrue(repinnedPlan.recommended.first().reason.pinnedByUser)

        // Unpin removes the explicit pin.
        a.masterGames.unpinForToday(day, oldTopId)
        assertFalse(a.masterGames.dailyPlan(day).allGames.first { it.game.id == oldTopId }.isPinnedToday)

        // Hiding BACK_RANK via MemoryControls removes it from selection reasons.
        a.memory.hide("BACK_RANK")
        val afterHide = a.masterGames.dailyPlan(day)
        assertTrue(afterHide.recommended.none { "BACK_RANK" in it.reason.matchedPatterns })

        // Recording progress writes kv under master_games.v1 and emits MEASURED coach fact kept across rebuild.
        a.masterGames.recordProgress("morphy-opera-1858", lastPly = 19, studiedMomentPly = 19)
        a.masterGames.markCompleted("legal-saint-brie-1750")
        assertNotNull(dbA.sync().get(MasterGameRepository.KEY))

        val factBefore = a.playerModel.snapshot().facts.single { it.key == MasterGameFacts.KEY }
        assertTrue(factBefore.value.contains("legal-saint-brie-1750"))
        assertTrue(factBefore.value.contains("morphy-opera-1858"))

        a.playerModel.rebuild()
        val factAfter = a.playerModel.snapshot().facts.single { it.key == MasterGameFacts.KEY }
        assertEquals(factBefore.value, factAfter.value)
    }

    @Test
    fun lenientDecodingPreservesCorruptProgressRowsAndHandlesCorruptRootSafely() = runBlocking {
        val mixedRaw = """
            {
              "preferences": {"dailyCount": 3, "coachGuided": true, "preferredDifficulty": "CLUB_900_1200"},
              "progress": [
                {"gameId": "morphy-opera-1858", "startedAt": 1000, "lastPly": 19, "studiedMomentPlies": [19], "runs": 0, "updatedAt": 1000},
                {"broken": "future-schema-row", "lastPly": "oops"},
                {"gameId": "", "lastPly": -5, "runs": -1}
              ]
            }
        """.trimIndent()
        dbA.sync().put(KvEntity(MasterGameRepository.KEY, mixedRaw))

        val state = a.masterGames.state()
        assertEquals(3, state.preferences.dailyCount)
        assertEquals(DifficultyPreference.CLUB_900_1200, state.preferences.preferredDifficulty)
        assertEquals(1, state.progress.size)
        assertEquals("morphy-opera-1858", state.progress.single().gameId)

        // Updating another game preserves the unreadable rows verbatim in kv.
        a.masterGames.markCompleted("legal-saint-brie-1750")
        val persistedRaw = dbA.sync().get(MasterGameRepository.KEY)!!
        val progressArray = Json.parseToJsonElement(persistedRaw).jsonObject["progress"]!!.jsonArray
        assertEquals("2 valid rows + 2 preserved unreadable rows", 4, progressArray.size)

        // Corrupt root JSON never crashes state()/dailyPlan() and is not clobbered by writes.
        dbB.sync().put(KvEntity(MasterGameRepository.KEY, "{not valid json"))
        assertTrue(b.masterGames.observeState().first().progress.isEmpty())
        assertEquals(12, b.masterGames.dailyPlan("2026-12-09").allGames.size)
        b.masterGames.markCompleted("morphy-opera-1858")
        assertEquals("{not valid json", dbB.sync().get(MasterGameRepository.KEY))
    }

    @Test
    fun backupRoundTripCrossDeviceMergeReplaceAndLegacyCompatibility() = runBlocking {
        // 1. Round-trip A -> B
        a.masterGames.updatePreferences {
            it.copy(
                dailyCount = 3,
                preferredDifficulty = DifficultyPreference.CLUB_900_1200,
                focusThemes = setOf("Endgame", "Pin"),
                focusPatterns = setOf("BACK_RANK"),
            )
        }
        a.masterGames.recordProgress("morphy-opera-1858", lastPly = 19, studiedMomentPly = 19)
        now += 10_000L
        a.masterGames.markCompleted("legal-saint-brie-1750")

        val json = a.learningBackup.exportJson("0.6.0-test")
        val preview = b.learningBackup.preview(json)
        assertEquals(RestoreReport.Status.OK, preview.status)
        assertFalse(preview.emptyFile)
        assertFalse(preview.nothingToMerge)
        assertEquals(2, preview.file!!.masterGames)
        assertEquals(0, preview.phone!!.masterGames)
        assertEquals(MergeCount(added = 2), preview.masterGames)
        assertTrue("preview writes nothing", b.masterGames.state().progress.isEmpty())

        val report = b.learningBackup.restore(json, RestoreMode.MERGE)
        assertEquals(RestoreReport.Status.OK, report.status)
        assertEquals(MergeCount(added = 2), report.masterGames)
        assertEquals(3, b.masterGames.state().preferences.dailyCount)
        assertEquals(setOf("endgame", "pin"), b.masterGames.state().preferences.focusThemes)
        assertEquals(setOf("BACK_RANK"), b.masterGames.state().preferences.focusPatterns)
        assertTrue(b.masterGames.state().progressMap()["legal-saint-brie-1750"]!!.completed)
        assertEquals(setOf(19), b.masterGames.state().progressMap()["morphy-opera-1858"]!!.studiedMomentPlies)

        // Second restore of same file is a no-op.
        val previewAgain = b.learningBackup.preview(json)
        assertTrue(previewAgain.nothingToMerge)

        // 2. Cross-device MERGE: B advances morphy further & studies moment 23; A completes morphy later & studies moment 31.
        now += 60_000L
        b.masterGames.recordProgress("morphy-opera-1858", lastPly = 25, studiedMomentPly = 23)
        b.masterGames.updatePreferences { it.copy(dailyCount = 4) } // newer prefs on B
        now += 10_000L
        val aCompletedAt = now
        a.masterGames.recordProgress("morphy-opera-1858", lastPly = 31, studiedMomentPly = 31)
        a.masterGames.markCompleted("morphy-opera-1858")

        val mergeReport = b.learningBackup.restore(a.learningBackup.exportJson("0.6.0-test"), RestoreMode.MERGE)
        assertEquals(RestoreReport.Status.OK, mergeReport.status)
        assertEquals(1, mergeReport.masterGames.replaced)
        val mergedMorphy = b.masterGames.state().progressMap()["morphy-opera-1858"]!!
        assertEquals(aCompletedAt, mergedMorphy.completedAt)
        assertEquals(33, mergedMorphy.lastPly)
        assertEquals(setOf(19, 23, 31), mergedMorphy.studiedMomentPlies)
        assertEquals(1, mergedMorphy.runs)
        assertEquals("Newer preferences on B win over older A preferences", 4, b.masterGames.state().preferences.dailyCount)

        // 3. REPLACE wipes local extra progress on B and replaces cleanly with A's state.
        b.masterGames.markCompleted("byrne-fischer-1956")
        assertNotNull(b.masterGames.state().progressMap()["byrne-fischer-1956"])
        val replaceReport = b.learningBackup.restore(a.learningBackup.exportJson("0.6.0-test"), RestoreMode.REPLACE)
        assertEquals(RestoreReport.Status.OK, replaceReport.status)
        assertNull("REPLACE clears progress not present in backup", b.masterGames.state().progressMap()["byrne-fischer-1956"])
        assertEquals(3, b.masterGames.state().preferences.dailyCount)

        // 4. Backward compatibility: legacy backup JSON lacking `masterGames` restores cleanly and leaves local masterGames intact.
        val legacyJson = """{"schema":"shah.learning/v1","exportedAt":1700000000000,"facts":[{"key":"goal","value":"1200 rapid","provenance":"SELF_REPORTED","confidence":1.0,"updatedAt":1700000000000}]}"""
        val legacyReport = b.learningBackup.restore(legacyJson, RestoreMode.MERGE)
        assertEquals(RestoreReport.Status.OK, legacyReport.status)
        assertEquals(MergeCount(), legacyReport.masterGames)
        assertEquals(2, b.masterGames.state().progress.size)
        assertEquals("1200 rapid", dbB.learning().fact("goal")?.value)

        // 5. Explicit newer reset to default settings on B must not be overwritten by older non-default backup from A.
        now += 60_000L
        b.masterGames.updatePreferences { MasterGamePreferences() }
        val resetMergeReport = b.learningBackup.restore(a.learningBackup.exportJson("0.6.0-test"), RestoreMode.MERGE)
        assertEquals(RestoreReport.Status.OK, resetMergeReport.status)
        assertTrue("Newer explicit reset to defaults on B wins over older non-default A prefs", b.masterGames.state().preferences.isDefaultSettings)
    }
}

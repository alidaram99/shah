package io.miro.shah.core.data.profile

import io.miro.shah.core.data.Times
import io.miro.shah.core.data.db.AnalysisEntity
import io.miro.shah.core.data.db.AnalysisSource
import io.miro.shah.core.data.db.AnalysisStatus
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.GameOrigin
import io.miro.shah.core.data.db.MomentAttemptEntity
import io.miro.shah.core.data.db.MomentEntity
import io.miro.shah.core.data.db.MoveEntity
import io.miro.shah.core.data.db.PuzzleAttemptEntity
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileAggregatesTest {
    private val now = Instant.parse("2026-12-06T12:00:00Z").toEpochMilli()
    private fun daysAgo(d: Int) = now - d * Times.DAY_MS

    private fun game(key: String, endMs: Long, color: String = "white", tc: String = "rapid", acc: Double? = null, outcome: String? = "WIN", opening: String? = null) =
        GameEntity(key = key, origin = GameOrigin.CHESSCOM_SYNC, myColor = color, timeClass = tc, endTimeMs = endMs, myAccuracy = acc,
            myOutcome = outcome, openingName = opening, createdAt = 0, updatedAt = 0)

    private fun analysis(id: Long, key: String, source: String, level: String = "full", status: String = AnalysisStatus.READY) =
        AnalysisEntity(id = id, gameKey = key, source = source, level = level, status = status, createdAt = 0)

    private fun move(aId: Long, key: String, ply: Int, cls: String?, phase: String? = null, themes: String? = null, state: String = "VERIFIED", source: String = AnalysisSource.SHAH_ENGINE) =
        MoveEntity(analysisId = aId, ply = ply, gameKey = key, source = source, side = if (ply % 2 == 1) "white" else "black", owner = true,
            classification = cls, state = state, phase = phase, themes = themes)

    @Test fun accuracyTrendByMonthAndTimeClass() {
        val games = listOf(
            game("a", Instant.parse("2026-10-03T10:00:00Z").toEpochMilli(), tc = "rapid", acc = 60.0),
            game("b", Instant.parse("2026-10-20T10:00:00Z").toEpochMilli(), tc = "rapid", acc = 80.0),
            game("c", Instant.parse("2026-10-21T10:00:00Z").toEpochMilli(), tc = "blitz", acc = 50.0),
            game("d", Instant.parse("2026-11-02T10:00:00Z").toEpochMilli(), tc = "rapid", acc = 75.0),
            game("e", Instant.parse("2026-11-02T10:00:00Z").toEpochMilli(), tc = "rapid", acc = null),
        )
        val t = ProfileAggregates.accuracyTrend(games)
        assertEquals(70.0, t.single { it.month == "2026-10" && it.timeClass == "rapid" }.meanAccuracy, 1e-9)
        assertEquals(2, t.single { it.month == "2026-10" && it.timeClass == "rapid" }.games)
        assertEquals(50.0, t.single { it.month == "2026-10" && it.timeClass == "blitz" }.meanAccuracy, 1e-9)
        assertEquals(3, t.single { it.month == "2026-10" && it.timeClass == null }.games)
        assertEquals(1, t.single { it.month == "2026-11" && it.timeClass == null }.games)
        assertEquals(listOf("2026-10", "2026-10", "2026-10", "2026-11", "2026-11"), t.map { it.month })
    }

    @Test fun oneAnalysisPerGameShahFirstAndOnlyReadyOnes() {
        val analyses = listOf(
            analysis(1, "g1", AnalysisSource.CHESSKEY_IMPORT, level = "classifications"),
            analysis(2, "g1", AnalysisSource.SHAH_ENGINE),
            analysis(3, "g2", AnalysisSource.CHESSKEY_IMPORT, level = "classifications"),
            analysis(4, "g3", AnalysisSource.CHESSKEY_IMPORT, status = AnalysisStatus.PENDING_PGN),
            analysis(5, "g4", AnalysisSource.CHESSKEY_IMPORT, status = AnalysisStatus.REJECTED),
        )
        val chosen = ProfileAggregates.statsAnalyses(analyses)
        assertEquals(setOf("g1", "g2"), chosen.keys)
        assertEquals(2L, chosen["g1"]!!.id)
        assertEquals(mapOf("g1" to AnalysisSource.SHAH_ENGINE, "g2" to AnalysisSource.CHESSKEY_IMPORT), ProfileAggregates.labelSources(analyses))
    }

    @Test fun errorsByPhaseThemesAndTypes() {
        val analyses = listOf(
            analysis(1, "g1", AnalysisSource.SHAH_ENGINE),
            analysis(2, "g2", AnalysisSource.CHESSKEY_IMPORT, level = "classifications"),
            analysis(3, "g2b", AnalysisSource.CHESSKEY_IMPORT, level = "full"),
            analysis(9, "g1", AnalysisSource.CHESSKEY_IMPORT, level = "classifications"), // hidden behind Shah's
        )
        val moves = listOf(
            move(1, "g1", 5, "BLUNDER", "OPENING", "HANGING_PIECE MISSED_THREAT"),
            move(1, "g1", 21, "MISTAKE", "MIDDLEGAME", "FORK ALLOWED_TACTIC"),
            move(1, "g1", 23, "MISS", "MIDDLEGAME", "MISSED_TACTIC FORK"),
            move(1, "g1", 25, "BEST", "MIDDLEGAME", "PLAYED_TACTIC"),
            move(2, "g2", 7, "MISSED_OPPORTUNITY", source = AnalysisSource.CHESSKEY_IMPORT),
            move(2, "g2", 9, "BLUNDER", state = "UNSETTLED", source = AnalysisSource.CHESSKEY_IMPORT),
            move(2, "g2", 11, "INACCURACY", state = "FORCED", source = AnalysisSource.CHESSKEY_IMPORT),
            move(3, "g2b", 13, "BLUNDER", "ENDGAME", "LEFT_PIECE_EN_PRISE WON_MATERIAL", source = AnalysisSource.CHESSKEY_IMPORT),
            move(9, "g1", 5, "INACCURACY", source = AnalysisSource.CHESSKEY_IMPORT),
        )
        val chosen = ProfileAggregates.statsAnalyses(analyses)
        val used = ProfileAggregates.statsMoves(chosen, moves)
        assertTrue(used.none { it.analysisId == 9L }) // the hidden chesskey labels are not double counted
        assertTrue(used.none { it.state == "UNSETTLED" })

        val phase = ProfileAggregates.errorsByPhase(used)
        assertEquals(1, phase["OPENING"]!![ErrorType.BLUNDER])
        assertEquals(2, phase["MIDDLEGAME"]!!.total)
        assertEquals(1, phase["ENDGAME"]!![ErrorType.BLUNDER])
        assertEquals(2, phase[ProfileAggregates.UNKNOWN_PHASE]!!.total) // classification-only: MISS + forced INACCURACY

        val summary = ProfileAggregates.summary(listOf(game("g1", now), game("g2", now), game("g2b", now)), analyses, moves)
        assertEquals(3, summary.analysedGames); assertEquals(2, summary.patternGames)
        val p = summary.patterns.associateBy { it.pattern }
        assertEquals(2, p["HANGING_PIECE"]!!.count) // Shah's + chesskey LEFT_PIECE_EN_PRISE
        assertEquals(2, p["HANGING_PIECE"]!!.games)
        assertEquals(1.0, p["HANGING_PIECE"]!!.perGame, 1e-9)
        assertEquals(2, p["FORK"]!!.count)
        assertNull(p["WON_MATERIAL"]); assertNull(p["PLAYED_TACTIC"])
        assertEquals("HANGING_PIECE", summary.patterns.first().pattern) // tie on count (2) broken by games (2 vs 1)

        val types = summary.mistakeTypes.associateBy { it.type }
        assertEquals(2, types[ErrorType.BLUNDER]!!.count)
        assertEquals(2, types[ErrorType.MISS]!!.count) // Shah MISS + chesskey MISSED_OPPORTUNITY
        assertEquals(1, types[ErrorType.MISTAKE]!!.count)
        assertEquals(1, types[ErrorType.INACCURACY]!!.count)
    }

    @Test fun openingsAndResultsByColour() {
        val games = listOf(
            game("1", 1, "white", outcome = "WIN", opening = "Italian Game Two Knights Defense"),
            game("2", 2, "white", outcome = "LOSS", opening = "Italian Game Two Knights Defense"),
            game("3", 3, "white", outcome = "DRAW", opening = "Italian Game Two Knights Defense"),
            game("4", 4, "black", outcome = "WIN", opening = "Sicilian Defense"),
            game("5", 5, "black", outcome = "LOSS", opening = null),
        )
        val o = ProfileAggregates.openings(games)
        val italian = o.first()
        assertEquals("white", italian.color); assertEquals(3, italian.games)
        assertEquals(Triple(1, 1, 1), Triple(italian.wins, italian.draws, italian.losses))
        assertEquals("Italian Game", italian.family); assertEquals(0.5, italian.score, 1e-9); assertEquals(3L, italian.lastPlayedMs)
        assertEquals(2, o.size)
        assertEquals(mapOf("WIN" to 1, "LOSS" to 1), ProfileAggregates.resultsByColor(games)["black"])
        assertEquals("Kings Pawn Opening Wayward Queen Attack", OpeningNames.fromChessComUrl("https://www.chess.com/openings/Kings-Pawn-Opening-Wayward-Queen-Attack-2...Nc6"))
        assertEquals("Italian Game", OpeningNames.fromChessComUrl("https://www.chess.com/openings/Italian-Game-3...Bc5-4.c3"))
        assertNull(OpeningNames.fromChessComUrl("https://www.chess.com/game/live/1"))
        assertEquals("Sicilian Defense", OpeningNames.family("Sicilian Defense Najdorf Variation"))
    }

    private fun moment(id: Long, aId: Long, key: String, ply: Int, kind: String = "BLUNDER", side: String = "white", themes: String? = "HANGING_PIECE",
                       source: String = AnalysisSource.SHAH_ENGINE, fen: String? = "fen", best: String? = "e2e4", loss: Double? = 30.0, explained: Boolean = true) =
        MomentEntity(id = id, analysisId = aId, gameKey = key, source = source, ply = ply, side = side, kind = kind, loss = loss,
            explained = explained, themes = themes, fen = fen, bestUci = best)

    @Test fun todayMomentsPickRecentRepeatedUntrainedOwnMoments() {
        val games = listOf(
            game("new", daysAgo(1)), game("mid", daysAgo(10)), game("old", daysAgo(200)), game("pend", daysAgo(1)), game("other", daysAgo(2)),
        )
        val analyses = listOf(
            analysis(1, "new", AnalysisSource.SHAH_ENGINE), analysis(2, "mid", AnalysisSource.SHAH_ENGINE),
            analysis(3, "old", AnalysisSource.SHAH_ENGINE), analysis(4, "pend", AnalysisSource.CHESSKEY_IMPORT, status = AnalysisStatus.PENDING_PGN),
            analysis(5, "other", AnalysisSource.SHAH_ENGINE), analysis(6, "new", AnalysisSource.CHESSKEY_IMPORT),
        )
        val moments = listOf(
            moment(1, 1, "new", 11),                                           // recent, repeated pattern
            moment(2, 1, "new", 31, themes = "FORK"),                          // same game: only if nothing else fits
            moment(3, 2, "mid", 15, themes = "HANGING_PIECE"),
            moment(4, 3, "old", 9, themes = "SKEWER"),
            moment(5, 4, "pend", 7),                                           // analysis pending: never
            moment(6, 5, "other", 8, side = "black"),                          // opponent's move: never
            moment(7, 2, "mid", 21, kind = "BRILLIANT"),                       // not a mistake: never
            moment(8, 2, "mid", 25, fen = null),                               // no position: never
            moment(9, 6, "new", 11, kind = "critical", source = AnalysisSource.CHESSKEY_IMPORT, explained = false), // same position as #1
        )
        val picked = ProfileAggregates.selectTodayMoments(moments, games, analyses, emptyList(), now).map { it.moment.id }
        assertEquals(listOf(1L, 3L, 4L), picked)

        // Training the first one removes it; the second moment of the same game can now be offered.
        val attempts = listOf(MomentAttemptEntity(gameKey = "new", ply = 11, found = true, attemptedAt = now))
        val next = ProfileAggregates.selectTodayMoments(moments, games, analyses, attempts, now).map { it.moment.id }
        assertTrue(1L !in next && 9L !in next)
        assertEquals(setOf(2L, 3L, 4L), next.toSet())
    }

    @Test fun puzzleRatingFollowsResults() {
        fun att(i: Int, rating: Int, solved: Boolean, theme: String = "fork") =
            PuzzleAttemptEntity(puzzleId = "p$i", theme = theme, puzzleRating = rating, solved = solved, attemptedAt = i.toLong())
        assertEquals(690, ProfileAggregates.puzzleRating(emptyList(), 690))
        assertEquals(800, ProfileAggregates.puzzleRating(emptyList(), null))
        assertTrue(ProfileAggregates.puzzleRating((1..5).map { att(it, 800, true) }, 690) > 690)
        assertTrue(ProfileAggregates.puzzleRating((1..5).map { att(it, 600, false) }, 690) < 690)
        assertEquals(400, ProfileAggregates.puzzleRating((1..60).map { att(it, 400, false) }, 450))
    }

    @Test fun puzzleRecommendationTrainsTheWeakestPattern() {
        val patterns = listOf(
            PatternStat("TIME_PRESSURE", 9, 5, 0.9), // no puzzle theme: skipped
            PatternStat("HANGING_PIECE", 7, 6, 0.7),
            PatternStat("FORK", 3, 3, 0.3),
        )
        val r = ProfileAggregates.recommendPuzzles(patterns, emptyList(), 690)
        assertEquals("hangingPiece", r.theme); assertEquals("HANGING_PIECE", r.pattern); assertEquals("weakest-pattern", r.reason)
        assertEquals(590, r.minRating); assertEquals(790, r.maxRating)

        val mastered = (1..12).map { PuzzleAttemptEntity(puzzleId = "h$it", theme = "hangingPiece", puzzleRating = 690, solved = it != 1, attemptedAt = it.toLong()) }
        val r2 = ProfileAggregates.recommendPuzzles(patterns, mastered, 690)
        assertEquals("fork", r2.theme); assertEquals("next-pattern", r2.reason)

        val none = ProfileAggregates.recommendPuzzles(emptyList(), emptyList(), null)
        assertEquals(ProfileAggregates.DEFAULT_PUZZLE_THEME, none.theme); assertEquals("default", none.reason)
        assertEquals(700, none.minRating); assertEquals(900, none.maxRating)
        val low = ProfileAggregates.recommendPuzzles(emptyList(), emptyList(), 300)
        assertEquals(400, low.minRating)
    }
}

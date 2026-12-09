package io.miro.shah.feature.puzzles

import io.miro.shah.core.data.db.CardKind
import io.miro.shah.core.data.db.PuzzleAttemptEntity
import io.miro.shah.core.data.db.PuzzleEntity
import io.miro.shah.core.data.db.ReviewCardEntity
import io.miro.shah.core.data.profile.ProfileAggregates
import io.miro.shah.core.data.puzzles.ThemeProgress
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PuzzleHubStatsTest {

    private fun attempt(
        id: Long,
        puzzleId: String = "p$id",
        rating: Int = 900,
        solved: Boolean = true,
        hintUsed: Boolean = false,
        at: Long = id * 60_000L,
        mode: String? = "RATED",
        theme: String? = "fork",
    ) = PuzzleAttemptEntity(
        id = id,
        puzzleId = puzzleId,
        theme = theme,
        puzzleRating = rating,
        solved = solved,
        hintUsed = hintUsed,
        attemptedAt = at,
        mode = mode,
    )

    @Test fun ratingTrendHandlesZeroAndOneAttemptsHonestlyAndMatchesProfileAggregates() {
        val empty = PuzzleHubStats.buildRatingTrend(emptyList(), baseRating = 850)
        assertEquals(ProfileAggregates.puzzleRating(emptyList(), 850), empty.currentRating)
        assertEquals(850, empty.currentRating)
        assertFalse(empty.hasTrend)
        assertTrue(empty.points.isEmpty())
        assertNull(empty.recentDelta)
        assertEquals(0, empty.ratedAttempts)

        val oneAttempt = listOf(attempt(1, rating = 950, solved = true))
        val single = PuzzleHubStats.buildRatingTrend(oneAttempt, baseRating = 800)
        assertEquals(ProfileAggregates.puzzleRating(oneAttempt, 800), single.currentRating)
        assertFalse(single.hasTrend)
        assertTrue(single.points.isEmpty())
        assertNull(single.recentDelta)
        assertEquals(1, single.ratedAttempts)
    }

    @Test fun ratingTrendIgnoresNonRatedAndHintedSolvedAttemptsAndMatchesProfileAggregates() {
        val attempts = listOf(
            attempt(1, rating = 900, solved = true, mode = "RATED", at = 300_000L),
            attempt(2, rating = 950, solved = true, mode = "SPRINT", at = 310_000L),
            attempt(3, rating = 950, solved = true, mode = "SURVIVAL", at = 320_000L),
            attempt(4, rating = 950, solved = true, mode = "DAILY", at = 330_000L),
            attempt(5, rating = 950, solved = true, hintUsed = true, mode = "RATED", at = 340_000L),
            attempt(6, rating = 920, solved = false, mode = null, at = 100_000L), // older than id 1
            attempt(7, rating = 940, solved = true, mode = "RATED", at = 500_000L),
        )
        val deviations = mapOf("p1" to 60, "p6" to 90, "p7" to 70)
        val trend = PuzzleHubStats.buildRatingTrend(attempts, baseRating = 820, deviationOf = { deviations[it] })
        val expected = ProfileAggregates.puzzleRating(attempts, 820) { deviations[it] }

        assertEquals(expected, trend.currentRating)
        assertEquals(3, trend.ratedAttempts)
        assertTrue(trend.hasTrend)
        assertEquals(3, trend.points.size)
        // Monotonic timestamps after sorting unsorted input
        assertEquals(listOf(100_000L, 300_000L, 500_000L), trend.points.map { it.attemptedAt })
        assertEquals(trend.currentRating, trend.points.last().rating)
        assertEquals(trend.currentRating - 820, trend.recentDelta)
    }

    @Test fun ratingTrendDownsamplesManyAttemptsWithExactDeltaAndMonotonicTimestamps() {
        val attempts = (1L..45L).map { i ->
            attempt(
                id = i,
                puzzleId = "pz$i",
                rating = 850 + (i.toInt() % 5) * 40,
                solved = i % 3L != 0L,
                at = i * 3_600_000L,
                mode = "RATED",
            )
        }
        val deviations = attempts.associate { it.puzzleId to (65 + (it.id.toInt() % 4) * 15) }
        val trend = PuzzleHubStats.buildRatingTrend(attempts, baseRating = 780, deviationOf = { deviations[it] }, maxPoints = 24, deltaWindow = 10)
        val expectedCurrent = ProfileAggregates.puzzleRating(attempts, 780) { deviations[it] }
        val expectedBeforeLast10 = ProfileAggregates.puzzleRating(attempts.dropLast(10), 780) { deviations[it] }

        assertEquals(expectedCurrent, trend.currentRating)
        assertEquals(45, trend.ratedAttempts)
        assertEquals(24, trend.points.size)
        assertEquals(expectedCurrent, trend.points.last().rating)
        assertEquals(expectedCurrent - expectedBeforeLast10, trend.recentDelta)
        assertEquals(trend.points.minOf { it.rating }, trend.minRating)
        assertEquals(trend.points.maxOf { it.rating }, trend.maxRating)

        trend.points.zipWithNext().forEach { (a, b) ->
            assertTrue("Indices must strictly increase: ${a.index} < ${b.index}", a.index < b.index)
            assertTrue("Timestamps must be monotonic: ${a.attemptedAt} <= ${b.attemptedAt}", a.attemptedAt <= b.attemptedAt)
        }
    }

    @Test fun ratingDeltaFormattingCoversPositiveNegativeAndZero() {
        assertTrue(PuzzleHubStats.formatRatingDelta(18).contains("+18"))
        assertTrue(PuzzleHubStats.formatRatingDelta(-12).contains("-12"))
        assertTrue(PuzzleHubStats.formatRatingDelta(0).contains("0"))
    }

    @Test fun personalBestEvaluationNeverRegressesAndHandlesZero() {
        val zero = PuzzleHubStats.evaluatePersonalBest(previousBest = 0, runSolved = 0)
        assertFalse(zero.isNewPersonalBest)
        assertEquals(0, zero.newBest)

        val firstRecord = PuzzleHubStats.evaluatePersonalBest(previousBest = 0, runSolved = 6)
        assertTrue(firstRecord.isNewPersonalBest)
        assertEquals(0, firstRecord.previousBest)
        assertEquals(6, firstRecord.newBest)

        val tied = PuzzleHubStats.evaluatePersonalBest(previousBest = 6, runSolved = 6)
        assertFalse(tied.isNewPersonalBest)
        assertEquals(6, tied.newBest)

        val lower = PuzzleHubStats.evaluatePersonalBest(previousBest = 12, runSolved = 7)
        assertFalse(lower.isNewPersonalBest)
        assertEquals(12, lower.newBest)

        val beaten = PuzzleHubStats.evaluatePersonalBest(previousBest = 12, runSolved = 15)
        assertTrue(beaten.isNewPersonalBest)
        assertEquals(12, beaten.previousBest)
        assertEquals(15, beaten.newBest)
    }

    @Test fun personalBestBackfillInfersCleanRunsAcrossMissesAndTimeWindows() {
        val sprintAttempts = listOf(
            // Run 1: 4 clean solves + 1 hinted (miss #1) + 2 misses -> ends run at 4
            attempt(1, mode = "SPRINT", solved = true, at = 1_000L),
            attempt(2, mode = "SPRINT", solved = true, at = 10_000L),
            attempt(3, mode = "SPRINT", solved = true, hintUsed = true, at = 20_000L), // miss 1
            attempt(4, mode = "SPRINT", solved = true, at = 30_000L),
            attempt(5, mode = "SPRINT", solved = true, at = 40_000L),
            attempt(6, mode = "SPRINT", solved = false, at = 50_000L), // miss 2
            attempt(7, mode = "SPRINT", solved = false, at = 60_000L), // miss 3 -> run reset
            // Run 2 (same minute after reset): 2 clean solves
            attempt(8, mode = "SPRINT", solved = true, at = 70_000L),
            attempt(9, mode = "SPRINT", solved = true, at = 80_000L),
            // Run 3 (after > 3 min gap): 5 clean solves
            attempt(10, mode = "SPRINT", solved = true, at = 400_000L),
            attempt(11, mode = "SPRINT", solved = true, at = 410_000L),
            attempt(12, mode = "SPRINT", solved = true, at = 420_000L),
            attempt(13, mode = "SPRINT", solved = true, at = 430_000L),
            attempt(14, mode = "SPRINT", solved = true, at = 440_000L),
        )
        assertEquals(5, PuzzleHubStats.inferBestRunFromAttempts(sprintAttempts, PuzzleMode.SPRINT))
        assertEquals(0, PuzzleHubStats.inferBestRunFromAttempts(sprintAttempts, PuzzleMode.SURVIVAL))
        assertEquals(0, PuzzleHubStats.inferBestRunFromAttempts(sprintAttempts, PuzzleMode.RATED))

        // Effective best never regresses below stored KV or inferred history
        assertEquals(5, PuzzleHubStats.effectivePersonalBest(storedKv = null, sprintAttempts, PuzzleMode.SPRINT))
        assertEquals(5, PuzzleHubStats.effectivePersonalBest(storedKv = 3, sprintAttempts, PuzzleMode.SPRINT))
        assertEquals(9, PuzzleHubStats.effectivePersonalBest(storedKv = 9, sprintAttempts, PuzzleMode.SPRINT))
    }

    @Test fun themeStatsComputeSolvePercentOrderWeakFirstAndNeverHideKnownThemes() {
        val available = listOf("pin", "fork", "skewer", "mateIn1", "endgame", "unknownCustomTheme")
        val progress = listOf(
            ThemeProgress("fork", attempts = 3, solved = 2),       // 67% -> attempted, not weak
            ThemeProgress("skewer", attempts = 5, solved = 2),     // 40% -> needsWork
            ThemeProgress("pin", attempts = 4, solved = 1),        // 25% -> needsWork (weakest)
            ThemeProgress("mateIn1", attempts = 2, solved = 0),    // 0% but < 3 attempts -> not needsWork
        )
        val stats = PuzzleHubStats.buildThemeStats(available, progress)

        // Unknown theme filtered out, all 5 known themes kept
        assertEquals(5, stats.size)
        // Ordering: weak themes first (pin 25%, skewer 40%), then other attempted (mateIn1 0%, fork 67%), then unattempted (endgame)
        assertEquals(listOf("pin", "skewer", "mateIn1", "fork", "endgame"), stats.map { it.theme })

        val byTheme = stats.associateBy { it.theme }
        assertEquals(25, byTheme.getValue("pin").solvePercent)
        assertTrue(byTheme.getValue("pin").needsWork)
        assertEquals(40, byTheme.getValue("skewer").solvePercent)
        assertTrue(byTheme.getValue("skewer").needsWork)
        assertEquals(67, byTheme.getValue("fork").solvePercent)
        assertFalse(byTheme.getValue("fork").needsWork)
        assertEquals(0, byTheme.getValue("mateIn1").solvePercent)
        assertFalse(byTheme.getValue("mateIn1").needsWork)
        assertNull(byTheme.getValue("endgame").solvePercent)
        assertFalse(byTheme.getValue("endgame").needsWork)

        assertEquals(stats, PuzzleHubStats.filterThemeStats(stats, ThemeFilterMode.ALL))
        assertEquals(listOf("pin", "skewer"), PuzzleHubStats.filterThemeStats(stats, ThemeFilterMode.NEEDS_WORK).map { it.theme })
    }

    @Test fun personalReadyCountIncludesOnlyActiveMomentAndPatternCards() {
        val now = 1_000_000L
        val cards = listOf(
            ReviewCardEntity(id = 1, kind = CardKind.MOMENT.name, refKey = "g1:10", due = now - 10_000L, suspended = false, createdAt = now - 20_000L, updatedAt = now - 20_000L),
            ReviewCardEntity(id = 2, kind = CardKind.PATTERN.name, refKey = "FORK", due = now, suspended = false, createdAt = now - 20_000L, updatedAt = now - 20_000L),
            ReviewCardEntity(id = 3, kind = CardKind.MOMENT.name, refKey = "g2:12", due = now + 50_000L, suspended = false, createdAt = now - 20_000L, updatedAt = now - 20_000L),
            ReviewCardEntity(id = 4, kind = CardKind.MOMENT.name, refKey = "g3:14", due = now - 5_000L, suspended = true, createdAt = now - 20_000L, updatedAt = now - 20_000L),
            ReviewCardEntity(id = 5, kind = CardKind.PUZZLE.name, refKey = "italian", due = now - 5_000L, suspended = false, createdAt = now - 20_000L, updatedAt = now - 20_000L),
        )
        val ready = PuzzleHubStats.countPersonalReady(cards, now)
        assertEquals(2, ready.dueNow)
        assertEquals(3, ready.totalAvailable)
    }

    @Test fun dailyPuzzleStatusDetectsSolvedTodayWithoutLocking() {
        val today = LocalDate.of(2026, 12, 9)
        val zone = ZoneOffset.UTC
        val startOfToday = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val dailyPuzzle = PuzzleEntity("daily123", "8/8/8/8/8/8/8/8 w - - 0 1", "e2e4 e7e5", 1120, 60, 90, 50, "unknownTag fork short")

        // Solved yesterday -> not solved today
        val yesterdayOnly = listOf(
            attempt(1, puzzleId = "daily123", solved = true, mode = "DAILY", at = startOfToday - 1_000L),
        )
        val statusYesterday = PuzzleHubStats.dailyPuzzleStatus(dailyPuzzle, yesterdayOnly, today, zone)
        assertEquals("daily123", statusYesterday.puzzleId)
        assertEquals("fork", statusYesterday.theme)
        assertEquals(1120, statusYesterday.rating)
        assertFalse(statusYesterday.solvedToday)

        // Failed attempt today -> not solved today
        val failedToday = listOf(
            attempt(2, puzzleId = "daily123", solved = false, mode = "DAILY", at = startOfToday + 1_000L),
        )
        assertFalse(PuzzleHubStats.dailyPuzzleStatus(dailyPuzzle, failedToday, today, zone).solvedToday)

        // Solved today -> informational solvedToday = true
        val solvedToday = failedToday + attempt(3, puzzleId = "daily123", solved = true, mode = "DAILY", at = startOfToday + 5_000L)
        assertTrue(PuzzleHubStats.dailyPuzzleStatus(dailyPuzzle, solvedToday, today, zone).solvedToday)

        // Null daily puzzle handled cleanly
        val missing = PuzzleHubStats.dailyPuzzleStatus(null, solvedToday, today, zone)
        assertNull(missing.puzzleId)
        assertFalse(missing.solvedToday)
    }
}

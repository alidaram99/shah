package io.miro.shah.core.data.learning

import io.miro.shah.core.data.Times
import io.miro.shah.core.data.db.AnalysisEntity
import io.miro.shah.core.data.db.CardKind
import io.miro.shah.core.data.db.FactProvenance
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.GameOrigin
import io.miro.shah.core.data.db.MoveEntity
import io.miro.shah.core.data.db.PatternTrend
import io.miro.shah.core.data.db.PlayerPatternEntity
import io.miro.shah.core.data.db.RecurrenceEventEntity
import io.miro.shah.core.data.db.RecurrenceOutcome
import io.miro.shah.core.data.db.ReviewCardEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerModelTest {
    private val now = 1_800_000_000_000L

    private fun game(i: Int, end: Long = now - i * Times.DAY_MS, color: String = "white", outcome: String = "WIN", acc: Double? = 70.0 + i) =
        GameEntity(key = "g$i", origin = GameOrigin.CHESSCOM_SYNC, myColor = color, myOutcome = outcome, result = "1-0", timeClass = "rapid",
            endTimeMs = end, myAccuracy = acc, openingName = if (color == "white") "Italian Game" else "Sicilian Defense", createdAt = 0, updatedAt = 0)

    private fun analysis(i: Int, source: String = "shah-engine", level: String = "full") =
        AnalysisEntity(id = i.toLong(), gameKey = "g$i", source = source, level = level, status = "ready", createdAt = 0)

    private fun err(i: Int, ply: Int, cls: String, themes: String?, phase: String = "MIDDLEGAME") =
        MoveEntity(analysisId = i.toLong(), ply = ply, gameKey = "g$i", source = "shah-engine", side = "white", owner = true,
            classification = cls, state = "VERIFIED", phase = phase, themes = themes)

    @Test fun patternsCountOnlyOwnerErrorsOfPatternCapableAnalyses() {
        val games = (1..4).map { game(it) }
        val analyses = listOf(analysis(1), analysis(2), analysis(3), analysis(4, source = "chesskey-import", level = "classifications"))
        val moves = listOf(
            err(1, 10, "BLUNDER", "HANGING_PIECE MISSED_THREAT"),
            err(1, 20, "MISTAKE", "HANGING_PIECE"),
            err(2, 8, "MISTAKE", "LEFT_PIECE_EN_PRISE", phase = "OPENING"), // chesskey name → HANGING_PIECE, + OPENING_PHASE
            err(2, 6, "INACCURACY", null, phase = "OPENING"),                // opening inaccuracy: no OPENING_PHASE
            err(3, 30, "BEST", "PLAYED_TACTIC FORK"),                         // not an error
            err(3, 31, "BLUNDER", "WON_MATERIAL"),                           // positive theme dropped
            err(4, 12, "BLUNDER", "FORK"),                                    // classification-only import: no patterns
        )
        val previous = mapOf(
            "HANGING_PIECE" to PlayerPatternEntity("HANGING_PIECE", 1, 1, trend = "NEW", recentRate = 0.0, previousRate = 0.0,
                trainedSince = now - 99, cleanGames = 2, masteredAt = null, updatedAt = 0),
            "PIN" to PlayerPatternEntity("PIN", 4, 2, trend = "STEADY", recentRate = 0.1, previousRate = 0.1, trainedSince = now - 50, updatedAt = 0),
            "SKEWER" to PlayerPatternEntity("SKEWER", 4, 2, trend = "STEADY", recentRate = 0.1, previousRate = 0.1, updatedAt = 0),
        )
        val rows = PlayerModelBuilder.patterns(games, analyses, moves, previous, now).associateBy { it.patternKey }
        assertEquals(setOf("HANGING_PIECE", "MISSED_THREAT", "OPENING_PHASE", "PIN"), rows.keys)
        val h = rows.getValue("HANGING_PIECE")
        assertEquals(3, h.occurrences); assertEquals(2, h.games); assertEquals("g1", h.lastGame)
        assertEquals(now - 2 * Times.DAY_MS, h.firstSeen); assertEquals(now - Times.DAY_MS, h.lastSeen)
        assertEquals("learning state kept", now - 99, h.trainedSince); assertEquals(2, h.cleanGames)
        assertEquals(1.0, h.recentRate, 1e-9) // 3 hits / 3 pattern games
        assertEquals(PatternTrend.NEW.name, h.trend) // no older window
        assertEquals(1, rows.getValue("OPENING_PHASE").occurrences)
        // A trained pattern that no longer occurs is kept as GONE; an untrained one (SKEWER) is dropped.
        assertEquals(PatternTrend.GONE.name, rows.getValue("PIN").trend); assertEquals(0, rows.getValue("PIN").occurrences)
    }

    @Test fun trendRules() {
        assertEquals(PatternTrend.NEW, PlayerModelBuilder.trend(2, 10, 0, 2))
        assertEquals(PatternTrend.RISING, PlayerModelBuilder.trend(5, 10, 1, 10))
        assertEquals(PatternTrend.RISING, PlayerModelBuilder.trend(3, 10, 0, 10))
        assertEquals(PatternTrend.FALLING, PlayerModelBuilder.trend(1, 10, 5, 10))
        assertEquals(PatternTrend.STEADY, PlayerModelBuilder.trend(4, 10, 4, 10))
        assertEquals(PatternTrend.STEADY, PlayerModelBuilder.trend(5, 10, 6, 10))
        assertEquals(PatternTrend.GONE, PlayerModelBuilder.trend(0, 10, 3, 10))
        assertEquals(PatternTrend.FALLING, PlayerModelBuilder.trend(0, 3, 2, 10))
    }

    @Test fun trendBoundaryIsInclusive() {
        // 0.4 vs 0.3: ×1.33 and +0.1 → RISING (both thresholds are inclusive).
        assertEquals(PatternTrend.RISING, PlayerModelBuilder.trend(4, 10, 3, 10))
    }

    @Test fun snapshotRanksWeaknessesAndSeparatesMastered() {
        fun row(k: String, occ: Int, rate: Double, trend: PatternTrend, trained: Long? = null, mastered: Long? = null) =
            PlayerPatternEntity(k, occ, occ, trend = trend.name, recentRate = rate, previousRate = 0.1, trainedSince = trained, masteredAt = mastered, updatedAt = 0)
        val rows = listOf(
            row("FORK", 9, 0.3, PatternTrend.STEADY),
            row("HANGING_PIECE", 5, 0.3, PatternTrend.RISING, trained = 1),
            row("MISSED_MATE", 4, 0.1, PatternTrend.FALLING, trained = 1, mastered = 5),
            row("PIN", 2, 0.0, PatternTrend.GONE),
            row("SKEWER", 3, 0.5, PatternTrend.NEW),
        )
        val cards = listOf(
            ReviewCardEntity(id = 1, kind = CardKind.MOMENT.name, refKey = "g1@10", patternKey = "HANGING_PIECE", due = now - 1, createdAt = 0, updatedAt = 0),
            ReviewCardEntity(id = 2, kind = CardKind.PATTERN.name, refKey = "HANGING_PIECE", patternKey = "HANGING_PIECE", due = now + 1, createdAt = 0, updatedAt = 0),
        )
        val rec = listOf(
            RecurrenceEventEntity(1, "HANGING_PIECE", "g1", 10, RecurrenceOutcome.AVOIDED.name, gameEndMs = 10, detectedAt = 100),
            RecurrenceEventEntity(2, "HANGING_PIECE", "g2", 12, RecurrenceOutcome.REPEATED.name, gameEndMs = 20, detectedAt = 90),
        )
        val facts = PlayerModelBuilder.facts(emptyList(), emptyList(), emptyList(), emptyList(), null, now)
        val m = PlayerModelBuilder.snapshot(rows, facts, cards, cards.filter { it.due <= now }, 1, rec, now)
        assertEquals(listOf("SKEWER", "HANGING_PIECE", "FORK"), m.weaknesses.map { it.key })
        assertEquals(listOf("MISSED_MATE"), m.mastered.map { it.key })
        val h = m.weaknesses.first { it.key == "HANGING_PIECE" }
        assertEquals(1, h.dueCards)
        assertEquals("latest game wins", RecurrenceOutcome.REPEATED, h.lastOutcome)
        assertEquals("hangingPiece", h.puzzleTheme)
        assertEquals("SKEWER", m.topWeakness?.key)
        assertEquals(1, m.dueCount)
        assertNull(m.weaknesses.first { it.key == "SKEWER" }.lastOutcome)
    }

    @Test fun measuredFacts() {
        val games = listOf(game(1), game(2, color = "black", outcome = "LOSS"), game(3, acc = null))
        val analyses = listOf(analysis(1), analysis(2))
        val moves = listOf(err(1, 10, "BLUNDER", "FORK"), err(2, 10, "MISTAKE", "FORK"), err(2, 4, "MISTAKE", null, phase = "OPENING"))
        val patterns = PlayerModelBuilder.patterns(games, analyses, moves, emptyMap(), now)
        val f = PlayerModelBuilder.facts(games, analyses, moves, patterns, 812, now).associateBy { it.key }
        assertEquals("3", f.getValue(FactKeys.STUDIED_GAMES).value)
        assertEquals("2", f.getValue(FactKeys.PATTERN_GAMES).value)
        assertEquals("71.5", f.getValue(FactKeys.ACCURACY_RECENT).value)
        assertEquals("g1 g2", f.getValue(FactKeys.ACCURACY_RECENT).sourceGames)
        assertEquals(0.1, f.getValue(FactKeys.ACCURACY_RECENT).confidence, 1e-9)
        assertEquals("2-0-0", f.getValue(FactKeys.RESULTS_WHITE).value)
        assertEquals("0-0-1", f.getValue(FactKeys.RESULTS_BLACK).value)
        assertEquals("FORK", f.getValue(FactKeys.TOP_WEAKNESS).value)
        assertEquals("Italian Game", f.getValue(FactKeys.OPENING_WHITE).value)
        assertEquals("MIDDLEGAME", f.getValue(FactKeys.ERROR_PHASE).value)
        assertEquals("812", f.getValue(FactKeys.RAPID_RATING).value)
        assertTrue(f.values.all { it.provenance == FactProvenance.MEASURED.name })
    }
}

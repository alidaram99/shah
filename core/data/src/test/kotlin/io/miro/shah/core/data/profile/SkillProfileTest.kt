package io.miro.shah.core.data.profile

import io.miro.shah.core.data.ProfileRepository
import io.miro.shah.core.data.db.AnalysisEntity
import io.miro.shah.core.data.db.AnalysisSource
import io.miro.shah.core.data.db.AnalysisStatus
import io.miro.shah.core.data.db.CardKind
import io.miro.shah.core.data.db.CardState
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.GameOrigin
import io.miro.shah.core.data.db.MoveEntity
import io.miro.shah.core.data.db.PuzzleAttemptEntity
import io.miro.shah.core.data.db.Rating
import io.miro.shah.core.data.db.ReviewCardEntity
import io.miro.shah.core.data.db.ReviewLogEntity
import io.miro.shah.core.data.db.ReviewSource
import io.miro.shah.core.data.learning.LessonProgressRepository
import io.miro.shah.core.data.testing.TestDb
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SkillProfileTest {
    private val now = 1_800_000_000_000L
    private val catalog = mapOf("S1.C1.L01" to SkillLesson("tactics", listOf("FORK")))
    private val fork = SkillKey(SkillKind.THEME, "fork")

    @Test fun recordedSourcesJoinOneThemeAndArrivalUpdatesTheProfile() = runBlocking {
        val db = TestDb.create()
        try {
            val profile = ProfileRepository(db) { now }
            val flow = profile.observeSkills(catalog)
            for ((index, origin) in listOf(GameOrigin.CHESSCOM_SYNC, GameOrigin.SHAH_PLAY).withIndex()) {
                val key = "game-$index"
                db.games().insert(GameEntity(key = key, origin = origin, human = index == 0,
                    myColor = if (index == 0) "white" else "black", createdAt = now, updatedAt = now))
                val analysis = db.analyses().insert(AnalysisEntity(gameKey = key, source = AnalysisSource.SHAH_ENGINE,
                    level = "full", status = AnalysisStatus.READY, createdAt = now))
                db.analyses().insertMoves(listOf(
                    MoveEntity(analysis, 1, key, AnalysisSource.SHAH_ENGINE, if (index == 0) "white" else "black", true,
                        classification = "BEST", state = "VERIFIED", themes = "PLAYED_TACTIC FORK"),
                    MoveEntity(analysis, 3, key, AnalysisSource.SHAH_ENGINE, "white", true,
                        classification = "BLUNDER", state = "FORCED", themes = "FORK"),
                    MoveEntity(analysis, 5, key, AnalysisSource.SHAH_ENGINE, "white", false,
                        classification = "BLUNDER", state = "VERIFIED", themes = "FORK"),
                    MoveEntity(analysis, 7, key, AnalysisSource.SHAH_ENGINE, "white", true,
                        classification = "BOOK", state = "VERIFIED", themes = "FORK"),
                ))
            }
            db.puzzles().insertAttempt(PuzzleAttemptEntity(puzzleId = "p1", theme = "fork", puzzleRating = 800,
                solved = false, attemptedAt = now - 1))
            db.puzzles().insertAttempt(PuzzleAttemptEntity(puzzleId = "p1", theme = "fork", puzzleRating = 800,
                solved = true, attemptedAt = now))
            val card = db.learning().insertCard(ReviewCardEntity(kind = CardKind.PATTERN.name, refKey = "FORK",
                patternKey = "FORK", due = now + 1, createdAt = now, updatedAt = now))
            fun log(source: ReviewSource, rating: Rating, ts: Long) = ReviewLogEntity(cardId = card, rating = rating.name,
                state = CardState.REVIEW.name, elapsedDays = 1, scheduledDays = 1, stability = 1.0,
                difficulty = 1.0, reviewedAt = ts, source = source.name)
            db.learning().insertLog(log(ReviewSource.USER, Rating.GOOD, now - 1))
            db.learning().insertLog(log(ReviewSource.GAME, Rating.AGAIN, now))
            val before = flow.first().skills.single { it.key == fork }
            assertNull(before.score)
            assertEquals(4, before.evidence.size)
            assertEquals(SkillSample(1, 1, 0), before.evidence[SkillSource.PUZZLE])
            val updated = async {
                withTimeout(5_000) { flow.first { it.skills.any { row -> row.key == fork && row.score != null } } }
            }
            LessonProgressRepository(db) { now }.update("S1.C1.L01") { it.copy(credits = mapOf("quiz" to 1.0)) }
            val result = updated.await().skills.single { it.key == fork }
            assertEquals(SkillStatus.STRENGTH, result.status)
            assertEquals(SkillSource.entries.toSet() - SkillSource.IMPORT, result.evidence.keys)
            assertEquals(setOf(SkillSample(1, 1, 0)), result.evidence.values.toSet())
            assertEquals(1, profile.observeSummary().first().games)
        } finally {
            db.close()
        }
    }

    @Test fun independentPuzzleFailuresProduceThemedPracticeWhileHintsEarnPartialCredit() = runBlocking {
        val db = TestDb.create()
        try {
            val profile = ProfileRepository(db) { now }
            repeat(6) { index ->
                db.puzzles().insertAttempt(PuzzleAttemptEntity(puzzleId = "p$index", theme = "fork", puzzleRating = 800,
                    solved = index == 0, hintLevel = if (index == 0) 1 else null, attemptedAt = now))
            }
            val snapshot = profile.observeSkills(emptyMap()).first()
            assertEquals(SkillStatus.NEEDS_PRACTICE, snapshot.focus?.status)
            assertEquals(SkillSample(6, 0, 5), snapshot.focus?.evidence?.get(SkillSource.PUZZLE))
            assertEquals(SkillPractice.Puzzles("fork"), snapshot.next)
        } finally {
            db.close()
        }
    }
}

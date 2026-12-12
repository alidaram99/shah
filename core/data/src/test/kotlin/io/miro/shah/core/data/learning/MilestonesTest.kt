package io.miro.shah.core.data.learning

import io.miro.shah.core.analysis.Accuracy
import io.miro.shah.core.data.db.AnalysisEntity
import io.miro.shah.core.data.db.AnalysisSource
import io.miro.shah.core.data.db.AnalysisStatus
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.GameOrigin
import io.miro.shah.core.data.db.MoveEntity
import io.miro.shah.core.data.db.ProfileSnapshotEntity
import io.miro.shah.core.data.db.PuzzleAttemptEntity
import io.miro.shah.core.data.db.SnapshotKind
import io.miro.shah.core.data.testing.TestDb
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MilestonesTest {
    private val clean = MilestoneKey(MilestoneKind.CLEAN_GAMES, target = 10)
    private val course = MilestoneKey(MilestoneKind.COURSE, "S1.T1")
    private val stage = MilestoneKey(MilestoneKind.STAGE, "S1")
    private val groups = listOf(
        MilestoneCurriculum(course, setOf("a", "b")),
        MilestoneCurriculum(stage, setOf("a", "b", "c")),
    )

    @Test fun cleanGamesUseChronologyAndBreakOnUnverifiableOrHungMoves() {
        val games = (1L..11L).map(::game)
        val analyses = (1L..11L).map { analysis(it) }
        val moves = (1L..11L).map(::move)
        assertEquals(110L, evidence(games.reversed(), analyses, moves).earned[clean])
        assertFalse(evidence(games, analyses, moves.filterNot { it.analysisId == 5L }).earned.containsKey(clean))
        val hung = moves.map { if (it.analysisId == 5L) it.copy(themes = "LEFT_PIECE_EN_PRISE") else it }
        val broken = evidence(games, analyses, hung)
        assertFalse(clean in broken.earned)
        assertEquals(6.0, broken.next.single { it.key == clean }.current)
        val unsettled = moves.map { if (it.analysisId == 5L) it.copy(state = "UNSETTLED") else it }
        assertFalse(clean in evidence(games, analyses, unsettled).earned)
        val pending = analyses.map { if (it.id == 5L) it.copy(status = AnalysisStatus.PENDING_PGN) else it }
        assertEquals(111L, evidence(games, pending, moves).earned[clean])
    }

    @Test fun accuracyIsStrictlyAboveThresholdAndCanReplayLegacyShahLoss() {
        val targets = evidence(
            listOf(game(1), game(2), game(3), game(4)),
            listOf(
                analysis(1, 85.0), analysis(2, 90.0),
                analysis(3).copy(accuracyVersion = null, accuracyOwner = 100.0),
                analysis(4, 99.0).copy(source = AnalysisSource.CHESSKEY_IMPORT),
            ),
            listOf(move(1), move(2), move(3).copy(loss = 0.0, accuracy = 95.0), move(4)),
        ).earned.filterKeys { it.kind == MilestoneKind.ACCURACY }.mapKeys { it.key.target }
        assertEquals(mapOf(80 to 101L, 85 to 102L, 90 to 103L), targets)
    }

    @Test fun ratingsRequireCrossingAndPuzzleReplayExcludesOtherModesAndHintedSolves() {
        val ratings = listOf(rating(1, 790), rating(10, 850), rating(20, 760), rating(30, 910))
        val attempts = listOf(
            attempt(2).copy(mode = "SPRINT"),
            attempt(3).copy(hintUsed = true),
            attempt(4),
        )
        val earned = evidence(ratings = ratings, attempts = attempts).earned
        assertEquals(10L, earned[MilestoneKey(MilestoneKind.CHESSCOM_RATING, "rapid", 800)])
        assertEquals(30L, earned[MilestoneKey(MilestoneKind.CHESSCOM_RATING, "rapid", 900)])
        assertFalse(MilestoneKey(MilestoneKind.CHESSCOM_RATING, "rapid", 700) in earned)
        assertEquals(4L, earned[MilestoneKey(MilestoneKind.PUZZLE_RATING, target = 800)])
        assertEquals(4L, earned[MilestoneKey(MilestoneKind.PUZZLE_RATING, target = 900)])
        assertTrue(evidence(ratings = ratings, attempts = attempts.take(2)).earned.keys.none {
            it.kind == MilestoneKind.PUZZLE_RATING
        })
    }

    @Test fun awardsUseFirstBreakAndLastRequiredLesson() {
        val record = NemesisSealRecord("FORK", cycle = 2, timesBroken = 1, firstBrokenAt = 7)
        val lessons = listOf(LessonProgress("a", completedAt = 2), LessonProgress("b", completedAt = 4),
            LessonProgress("c", step = 1)).associateBy { it.lessonId }
        val partial = evidence(records = listOf(record), lessons = lessons)
        assertEquals(7L, partial.earned[MilestoneKey(MilestoneKind.NEMESIS, "FORK")])
        assertEquals(4L, partial.earned[course])
        assertEquals(MilestoneTarget(stage, 2.0, 3), partial.next.single { it.key == stage })
        assertEquals(8L, evidence(lessons = lessons + ("c" to LessonProgress("c", completedAt = 8))).earned[stage])
    }

    @Test fun ledgerSurvivesRepositoryRecreationAndCelebrationCanOnlyBeClaimedOnce() = runBlocking {
        val db = TestDb.create()
        try {
            val clock = { 100L }
            val lessons = LessonProgressRepository(db, clock)
            lessons.update("a") { it.copy(completedAt = 22) }
            lessons.update("b") { it.copy(completedAt = 44) }
            val first = MilestoneRepository(db, clock)
            val second = MilestoneRepository(db, clock)
            assertEquals(listOf(EarnedMilestone(course, 44)), first.observe(groups).first().earned)
            val claimed = listOf(first, second).map { repo -> async { repo.claimCelebration(setOf(course)) } }
                .awaitAll().flatten()
            assertEquals(listOf(EarnedMilestone(course, 44)), claimed)
            lessons.update("b") { it.copy(completedAt = 55) }
            assertEquals(listOf(EarnedMilestone(course, 44, celebrated = true)), second.observe(groups).first().earned)
            assertTrue(first.claimCelebration(setOf(course)).isEmpty())
        } finally {
            db.close()
        }
    }

    private fun game(id: Long) = GameEntity(
        "g$id", origin = GameOrigin.CHESSCOM_SYNC, myColor = "white", plies = 2,
        endTimeMs = id, createdAt = id, updatedAt = id,
    )

    private fun analysis(id: Long, accuracy: Double? = null) = AnalysisEntity(
        id, "g$id", AnalysisSource.SHAH_ENGINE, "full", AnalysisStatus.READY,
        accuracyVersion = Accuracy.MODEL_VERSION, accuracyOwner = accuracy, createdAt = 100 + id,
    )

    private fun move(id: Long) = MoveEntity(
        id, 1, "g$id", AnalysisSource.SHAH_ENGINE, "white", true, classification = "BEST", state = "VERIFIED",
    )

    private fun rating(at: Long, value: Int) =
        ProfileSnapshotEntity(kind = SnapshotKind.CHESSCOM_RATING, takenAt = at, timeClass = "rapid", rating = value)

    private fun attempt(at: Long) =
        PuzzleAttemptEntity(id = at, puzzleId = "one", theme = null, puzzleRating = 1300, solved = true, attemptedAt = at)

    private fun evidence(
        games: List<GameEntity> = emptyList(),
        analyses: List<AnalysisEntity> = emptyList(),
        moves: List<MoveEntity> = emptyList(),
        ratings: List<ProfileSnapshotEntity> = emptyList(),
        attempts: List<PuzzleAttemptEntity> = emptyList(),
        records: List<NemesisSealRecord> = emptyList(),
        lessons: Map<String, LessonProgress> = emptyMap(),
    ) = MilestoneRules.evaluate(games, analyses, moves, ratings, attempts, emptyMap(), records, emptyList(), lessons, groups, 1000)
}

package io.miro.shah.core.data.puzzles

import io.miro.shah.core.data.testing.Fixtures
import io.miro.shah.core.data.testing.TestDb
import java.io.ByteArrayInputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PuzzleRepositoryTest {
    private val db = TestDb.create()
    private var opened = 0

    /** Puzzle rows written for the test (Lichess CSV shape, invented ids). */
    private val csv = """
        PuzzleId,FEN,Moves,Rating,RatingDeviation,Popularity,NbPlays,Themes,GameUrl,OpeningTags
        t0001,r1bqkbnr/pppp1ppp/2n5/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R w KQkq - 2 3,f1c4 g8f6 f3g5,650,80,95,500,fork short opening,,
        t0002,6k1/5ppp/8/8/8/8/5PPP/3R2K1 b - - 0 1,g7g6 d1d8,700,75,90,900,backRankMate mateIn1 short,,
        t0003,r1bqkbnr/pppp1ppp/2n5/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R w KQkq - 2 3,f1c4 g8f6 f3g5,720,80,99,300,fork middlegame,,
        t0004,r1bqkbnr/pppp1ppp/2n5/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R w KQkq - 2 3,f1c4 g8f6 f3g5,1500,80,99,300,fork,,
        broken,not a fen,e2e4,x,1,1,1,fork,,
    """.trimIndent()

    private val repo = PuzzleRepository(db, { opened++; ByteArrayInputStream(Fixtures.gzip(csv)) }, clock = { 1000L })

    @After fun close() = db.close()

    @Test fun loadsOnceAndQueriesByThemeAndRating() = runBlocking {
        assertEquals(4, repo.ensureLoaded())
        assertEquals(4, repo.ensureLoaded())
        assertEquals(1, opened)
        assertTrue("fork" in repo.themes())

        val forks = repo.byTheme("fork", 600, 800)
        assertEquals(listOf("t0003", "t0001"), forks.map { it.id }) // popularity first, 1500 is out of band
        val p = forks.first().toLichessPuzzle()
        assertEquals("f1c4", p.setupMove); assertEquals(listOf("g8f6"), p.playerMoves.take(1))
        assertEquals(listOf("t0002"), repo.byTheme("backRankMate", 600, 800).map { it.id })
        assertEquals(3, repo.byRating(600, 800).size)
    }

    @Test fun attemptsShapeTheNextQuery() = runBlocking {
        val forks = repo.byTheme("fork", 600, 800)
        repo.recordAttempt(forks[0], "fork", solved = true)          // solved: never served again
        repo.recordAttempt(forks[1], "fork", solved = false, msSpent = 9000) // failed: after unseen ones
        assertEquals(listOf("t0001"), repo.byTheme("fork", 600, 800).map { it.id })
        val progress = repo.observeThemeProgress().first().single()
        assertEquals("fork", progress.theme); assertEquals(2, progress.attempts); assertEquals(1, progress.solved)
        assertEquals(650, repo.observeAttempts().first().last().puzzleRating)
    }
}

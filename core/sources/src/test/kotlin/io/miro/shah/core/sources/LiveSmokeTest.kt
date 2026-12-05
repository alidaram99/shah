package io.miro.shah.core.sources

import io.miro.shah.core.sources.chesscom.ChessComClient
import io.miro.shah.core.sources.http.SourceHttpClient
import io.miro.shah.core.sources.http.SourceResult
import io.miro.shah.core.sources.lichess.ExplorerPosition
import io.miro.shah.core.sources.lichess.LichessDbFilter
import io.miro.shah.core.sources.lichess.LichessRatingBand
import io.miro.shah.core.sources.lichess.LichessSpeed
import io.miro.shah.core.sources.lichess.OpeningExplorerClient
import io.miro.shah.core.sources.lichess.TablebaseCategory
import io.miro.shah.core.sources.lichess.TablebaseClient
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * Opt-in checks against the real services (never in CI): `SHAH_LIVE_TESTS=1 ./gradlew :core:sources:testDebugUnitTest
 * --tests '*LiveSmokeTest*'`. Uses a well-known public Chess.com account; a Lichess token is read from
 * `SHAH_LICHESS_TOKEN` if (and only if) the developer exported one — none is stored anywhere in the repo.
 */
class LiveSmokeTest {
    private val http = SourceHttpClient()

    @Before fun gate() = assumeTrue("live tests disabled", System.getenv("SHAH_LIVE_TESTS") == "1")

    @Test fun chessCom() = runBlocking<Unit> {
        val c = ChessComClient(http)
        val profile = c.profile("hikaru") as SourceResult.Success
        assertEquals("hikaru", profile.value.username)
        assertTrue(c.stats("hikaru") is SourceResult.Success)
        val months = (c.archives("hikaru") as SourceResult.Success).value
        val last = months.last()
        val games = c.monthGames("hikaru", last) as SourceResult.Success
        assertTrue(games.value.isNotEmpty())
        assertTrue(games.value.all { it.forPlayer("hikaru") != null })
        println("LIVE chess.com: ${months.size} months, ${last.key}: ${games.value.size} games, etag=${games.validators.etag}")
        val again = c.monthGames("hikaru", last, games.validators)
        println("LIVE chess.com conditional re-fetch → ${again::class.simpleName}")
    }

    @Test fun lichessExplorerAndTablebase() = runBlocking<Unit> {
        val token = System.getenv("SHAH_LICHESS_TOKEN")
        val explorer = OpeningExplorerClient(http, tokenProvider = { token })
        val masters = explorer.masters(ExplorerPosition(playUci = listOf("e2e4"))) as SourceResult.Success
        println("LIVE masters 1.e4: " + masters.value.moveStats().take(3).joinToString { "%s %.1f%%".format(it.san, it.playedPercent) })
        val db = explorer.lichess(
            ExplorerPosition(playUci = listOf("e2e4")),
            LichessDbFilter(speeds = setOf(LichessSpeed.BLITZ, LichessSpeed.RAPID), ratings = setOf(LichessRatingBand.R1000)),
        )
        println("LIVE lichess db (token ${if (token == null) "absent" else "present"}): $db".take(400))
        if (token == null) assertTrue(db is SourceResult.Unauthorized)

        val tb = TablebaseClient(http).standard("4k3/6KP/8/8/8/8/7p/8 w - - 0 1") as SourceResult.Success
        assertEquals(TablebaseCategory.WIN, tb.value.category)
        println("LIVE tablebase: ${tb.value.category} dtz=${tb.value.dtz} dtm=${tb.value.dtm} best=${tb.value.bestMoves.map { it.san }}")
    }
}

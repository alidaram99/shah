package io.miro.shah.core.sources

import io.miro.shah.core.sources.chesscom.ArchiveMonth
import io.miro.shah.core.sources.chesscom.ChessComClient
import io.miro.shah.core.sources.chesscom.Color
import io.miro.shah.core.sources.chesscom.GameOutcome
import io.miro.shah.core.sources.chesscom.TimeClass
import io.miro.shah.core.sources.http.SHAH_USER_AGENT
import io.miro.shah.core.sources.http.SourceResult
import io.miro.shah.core.sources.http.Validators
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ChessComClientTest {
    private lateinit var server: MockWebServer
    private lateinit var time: FakeTime
    private lateinit var client: ChessComClient

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
        time = FakeTime()
        client = ChessComClient(time.client(), server.url("/pub/"))
    }

    @After fun tearDown() = server.shutdown()

    private fun <T> ok(r: SourceResult<T>): T {
        assertTrue("expected success, got $r", r is SourceResult.Success)
        return (r as SourceResult.Success).value
    }

    @Test fun profile_parsesAndSendsPoliteHeaders() = runBlocking<Unit> {
        server.enqueue(json(Fixtures.text("chesscom/profile.json")).setHeader("ETag", "W/\"abc\""))
        val r = client.profile("  ShahTester ")
        val p = ok(r)
        assertEquals(123456789L, p.playerId)
        assertEquals("shahtester", p.username)
        assertEquals("IQ", p.countryCode)
        assertEquals("W/\"abc\"", (r as SourceResult.Success).validators.etag)
        val req = server.takeRequest()
        assertEquals("/pub/player/shahtester", req.path)
        assertEquals(SHAH_USER_AGENT, req.getHeader("User-Agent"))
        assertEquals("Shah/0.1 (io.miro.shah)", req.getHeader("User-Agent"))
        assertNull(req.getHeader("If-None-Match"))
        assertNull(req.getHeader("Authorization"))
    }

    @Test fun stats_ratingsPerTimeClass() = runBlocking<Unit> {
        server.enqueue(json(Fixtures.text("chesscom/stats.json")))
        val s = ok(client.stats("shahtester"))
        assertEquals(652, s.current(TimeClass.RAPID))
        assertEquals(588, s.current(TimeClass.BLITZ))
        assertEquals(540, s.current(TimeClass.BULLET))
        assertEquals(2239, s.current(TimeClass.DAILY))
        assertTrue("chess960_daily" in s.otherRatings)
        assertEquals(205 + 69 + 220, s.ratings.getValue(TimeClass.RAPID).record!!.games)
        assertEquals(2730, s.tactics!!.highest!!.rating)
        assertNull("fide 0 means unset", s.fide)
        assertEquals("/pub/player/shahtester/stats", server.takeRequest().path)
    }

    @Test fun archives_sortedAndCaseInsensitive() = runBlocking<Unit> {
        server.enqueue(json(Fixtures.text("chesscom/archives.json")))
        val months = ok(client.archives("ShahTester"))
        assertEquals(listOf("2025/12", "2026/01", "2026/11"), months.map { it.key })
        assertEquals("/pub/player/shahtester/games/archives", server.takeRequest().path)
    }

    @Test fun monthGames_metadataAndPerspective() = runBlocking<Unit> {
        server.enqueue(json(Fixtures.text("chesscom/month_2026_11.json")))
        val games = ok(client.monthGames("shahtester", ArchiveMonth(2026, 11, "")))
        assertEquals("/pub/player/shahtester/games/2026/11", server.takeRequest().path)
        assertEquals(4, games.size)
        games.forEach {
            assertEquals(TimeClass.BLITZ, it.timeClass)
            assertTrue(it.isStandard)
            assertTrue(it.pgn!!.contains("[Result "))
            assertTrue(it.url!!.startsWith("https://www.chess.com/game/"))
            assertTrue(it.endTime!! > 1_790_000_000L)
            assertEquals(true, it.rated)
        }

        val win = games[0].forPlayer("SHAHTESTER")!!
        assertEquals(Color.WHITE, win.color)
        assertEquals(GameOutcome.WIN, win.outcome)
        assertEquals("checkmated", win.reason)
        assertEquals("opponent_1", win.opponent)
        assertTrue(win.myAccuracy!! in 0.0..100.0)

        val loss = games[1].forPlayer("shahtester")!!
        assertEquals(Color.BLACK, loss.color)
        assertEquals(GameOutcome.LOSS, loss.outcome)
        assertEquals("timeout", loss.reason)
        assertEquals(games[1].accuracies!!.black, loss.myAccuracy)

        val draw = games[2].forPlayer("shahtester")!!
        assertEquals(GameOutcome.DRAW, draw.outcome)
        assertEquals("repetition", draw.reason)

        assertNull("no Game Review → no accuracies", games[3].accuracies)
        assertNull(games[3].forPlayer("shahtester")!!.myAccuracy)
        assertNull("not a participant", games[0].forPlayer("someone_else"))
    }

    @Test fun conditionalRequest_returnsNotModified() = runBlocking<Unit> {
        server.enqueue(MockResponse().setResponseCode(304))
        val r = client.monthGames("shahtester", 2026, 11, Validators(etag = "W/\"b6a2\"", lastModified = "Sat, 05 Dec 2026 22:05:57 GMT"))
        assertEquals(SourceResult.NotModified, r)
        val req = server.takeRequest()
        assertEquals("W/\"b6a2\"", req.getHeader("If-None-Match"))
        assertEquals("Sat, 05 Dec 2026 22:05:57 GMT", req.getHeader("If-Modified-Since"))
    }

    @Test fun notFound() = runBlocking<Unit> {
        server.enqueue(json("{\"code\":0,\"message\":\"User \\\"nobody\\\" not found.\"}", 404))
        assertEquals(SourceResult.NotFound, client.profile("nobody_here"))
    }

    @Test fun invalidInputs_failWithoutRequest() = runBlocking<Unit> {
        assertTrue(client.profile("bad name!") is SourceResult.Failure)
        assertTrue(client.monthGames("shahtester", 2026, 13) is SourceResult.Failure)
        assertEquals(0, server.requestCount)
    }

    @Test fun rateLimited_setsCooldownAndStopsCalling() = runBlocking<Unit> {
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "120"))
        val start = time.now
        val r = client.profile("shahtester")
        assertTrue(r is SourceResult.RateLimited)
        assertEquals(start + 120_000, (r as SourceResult.RateLimited).retryAtMillis)
        // Second call during cooldown must not reach the server.
        assertTrue(client.stats("shahtester") is SourceResult.RateLimited)
        assertEquals(1, server.requestCount)
        // After the cooldown, requests flow again.
        time.now = start + 121_000
        server.enqueue(json(Fixtures.text("chesscom/stats.json")))
        assertTrue(client.stats("shahtester") is SourceResult.Success)
        assertEquals(2, server.requestCount)
    }

    @Test fun serverError_retriedWithBackoff() = runBlocking<Unit> {
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(MockResponse().setResponseCode(502))
        server.enqueue(json(Fixtures.text("chesscom/profile.json")))
        assertTrue(client.profile("shahtester") is SourceResult.Success)
        assertEquals(3, server.requestCount)
        assertTrue("exponential backoff 1s then 2s: ${time.sleeps}", time.sleeps.containsAll(listOf(1_000L, 2_000L)))
    }

    @Test fun serverError_givesUpAfterRetries() = runBlocking<Unit> {
        repeat(3) { server.enqueue(MockResponse().setResponseCode(500)) }
        val r = client.profile("shahtester")
        assertEquals(500, (r as SourceResult.Failure).status)
        assertEquals(3, server.requestCount)
    }

    @Test fun malformedBody_isFailureNotCrash() = runBlocking<Unit> {
        server.enqueue(json("<html>oops</html>"))
        val r = client.archives("shahtester")
        assertTrue(r is SourceResult.Failure)
        assertEquals(200, (r as SourceResult.Failure).status)
    }

    @Test fun requestsToSameHostAreSpaced() = runBlocking<Unit> {
        server.enqueue(json(Fixtures.text("chesscom/profile.json")))
        server.enqueue(json(Fixtures.text("chesscom/profile.json")))
        client.profile("shahtester")
        client.profile("shahtester")
        assertEquals(listOf(300L), time.sleeps)
    }
}

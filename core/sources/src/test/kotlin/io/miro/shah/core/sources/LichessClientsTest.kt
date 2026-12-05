package io.miro.shah.core.sources

import io.miro.shah.core.sources.http.SourceResult
import io.miro.shah.core.sources.lichess.ExplorerPosition
import io.miro.shah.core.sources.lichess.LichessDbFilter
import io.miro.shah.core.sources.lichess.LichessRatingBand
import io.miro.shah.core.sources.lichess.LichessSpeed
import io.miro.shah.core.sources.lichess.OpeningExplorerClient
import io.miro.shah.core.sources.lichess.TablebaseCategory
import io.miro.shah.core.sources.lichess.TablebaseClient
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LichessClientsTest {
    private lateinit var server: MockWebServer
    private lateinit var time: FakeTime
    private var token: String? = null

    private val explorer by lazy { OpeningExplorerClient(time.client(), server.url("/"), tokenProvider = { token }) }
    private val tablebase by lazy { TablebaseClient(time.client(), server.url("/")) }

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
        time = FakeTime()
    }

    @After fun tearDown() = server.shutdown()

    @Test fun masters_parsesMovesAndPercentages() = runBlocking<Unit> {
        server.enqueue(json(Fixtures.text("lichess/masters_e4.json")))
        val r = (explorer.masters(ExplorerPosition(playUci = listOf("e2e4"))) as SourceResult.Success).value
        val req = server.takeRequest()
        assertEquals("/masters", req.requestUrl!!.encodedPath)
        assertEquals("e2e4", req.requestUrl!!.queryParameter("play"))
        assertEquals("0", req.requestUrl!!.queryParameter("topGames"))
        assertNull("no token configured", req.getHeader("Authorization"))

        assertEquals("c7c5", r.moves.first().uci)
        assertEquals("Sicilian Defense", r.moves.first().opening!!.name)
        val stats = r.moveStats()
        val c5 = stats.first()
        assertEquals(c5.games * 100.0 / r.total, c5.playedPercent, 1e-9)
        assertEquals(100.0, c5.whitePercent + c5.drawPercent + c5.blackPercent, 1e-9)
        assertTrue(c5.averageRating!! > 2000)
        assertTrue(stats.sumOf { it.playedPercent } <= 100.0 + 1e-9)
    }

    @Test fun lichessDb_sendsFiltersAndToken() = runBlocking<Unit> {
        token = "test-token-placeholder"
        server.enqueue(json(Fixtures.text("lichess/lichess_e4_1000_blitz.json")))
        val filter = LichessDbFilter(
            speeds = setOf(LichessSpeed.RAPID, LichessSpeed.BLITZ),
            ratings = setOf(LichessRatingBand.R1200, LichessRatingBand.R1000),
            history = true,
        )
        val fen = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1"
        val r = (explorer.lichess(ExplorerPosition(fen = fen), filter) as SourceResult.Success).value
        val url = server.takeRequest().also { assertEquals("Bearer test-token-placeholder", it.getHeader("Authorization")) }.requestUrl!!
        assertEquals("/lichess", url.encodedPath)
        assertEquals("standard", url.queryParameter("variant"))
        assertEquals(fen, url.queryParameter("fen"))
        assertEquals("blitz,rapid", url.queryParameter("speeds"))
        assertEquals("1000,1200", url.queryParameter("ratings"))
        assertEquals("true", url.queryParameter("history"))

        val e5 = r.moveStats().first { it.san == "e5" }
        assertEquals(48.0, e5.playedPercent, 1e-9) // 1 200 000 / 2 500 000
        assertEquals(1098, e5.averageRating)
        assertEquals(50.0, e5.whitePercent, 1e-9)
        assertEquals(2, r.history.size)
        assertEquals("Zx9yQ8wP", r.recentGames.single().id)
        assertNull(r.recentGames.single().winner)
        assertEquals("white", r.moves.first { it.san == "Nc6" }.game!!.winner)
    }

    @Test fun lichessDb_withoutToken_isUnauthorized() = runBlocking<Unit> {
        server.enqueue(MockResponse().setResponseCode(401).setHeader("Content-Type", "text/html")
            .setBody("<html><head><title>401 Authorization Required</title></head></html>"))
        val r = explorer.lichess(ExplorerPosition.START, LichessDbFilter(ratings = setOf(LichessRatingBand.R1000)))
        assertEquals(SourceResult.Unauthorized(401), r)
        assertNull(server.takeRequest().getHeader("Authorization"))
        assertEquals("unauthorized is not retried", 1, server.requestCount)
    }

    @Test fun lichess429_defaultsToOneMinuteCooldown() = runBlocking<Unit> {
        server.enqueue(MockResponse().setResponseCode(429))
        val start = time.now
        val r = explorer.masters(ExplorerPosition.START)
        assertEquals(start + 60_000, (r as SourceResult.RateLimited).retryAtMillis)
        assertTrue(explorer.masters(ExplorerPosition.START) is SourceResult.RateLimited)
        assertEquals(1, server.requestCount)
    }

    @Test fun ratingBands() {
        assertEquals(LichessRatingBand.R0, LichessRatingBand.containing(650))
        assertEquals(LichessRatingBand.R1000, LichessRatingBand.containing(1199))
        assertEquals(LichessRatingBand.R2500, LichessRatingBand.containing(2900))
        assertEquals(listOf(LichessRatingBand.R0, LichessRatingBand.R1000, LichessRatingBand.R1200), LichessRatingBand.around(1100))
        assertEquals(listOf(LichessRatingBand.R0, LichessRatingBand.R1000), LichessRatingBand.around(500))
        assertEquals(1200, LichessRatingBand.R1000.upperBound)
        assertNull(LichessRatingBand.R2500.upperBound)
    }

    @Test fun tablebase_parsesCategoriesAndDistances() = runBlocking<Unit> {
        server.enqueue(json(Fixtures.text("lichess/tablebase_kpkp.json")))
        val fen = "4k3/6KP/8/8/8/8/7p/8 w - - 0 1"
        val r = (tablebase.standard(fen) as SourceResult.Success).value
        val url = server.takeRequest().requestUrl!!
        assertEquals("/standard", url.encodedPath)
        assertEquals(fen, url.queryParameter("fen"))

        assertEquals(TablebaseCategory.WIN, r.category)
        assertEquals(1, r.dtz)
        assertEquals(17, r.dtm)
        assertEquals(9, r.moves.size)
        val promote = r.moves.first()
        assertEquals("h7h8q", promote.uci)
        assertEquals(TablebaseCategory.LOSS, promote.category)
        assertEquals(TablebaseCategory.WIN, promote.moverCategory)
        assertEquals(-16, promote.dtm)
        assertTrue(promote.zeroing)
        val kg8 = r.moves.first { it.san == "Kg8" }
        assertEquals(TablebaseCategory.DRAW, kg8.moverCategory)
        assertTrue(r.bestMoves.all { it.moverCategory == TablebaseCategory.WIN })
        assertFalse(r.bestMoves.any { it.san == "Kg8" })
    }

    @Test fun tablebase_eligibilityAndUnknownCategory() = runBlocking<Unit> {
        assertFalse(TablebaseClient.isEligible("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"))
        assertFalse(TablebaseClient.isEligible("4k3/8/8/8/8/8/8/R3K3 w Q - 0 1"))
        assertTrue(TablebaseClient.isEligible("8/8/8/8/8/8/4k3/K6Q w - - 0 1"))
        assertTrue(tablebase.standard("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1") is SourceResult.Failure)
        assertEquals(0, server.requestCount)

        server.enqueue(json("""{"category":"something-new","moves":[{"uci":"a1a2","san":"Ka2","category":"draw"}]}"""))
        val r = (tablebase.standard("8/8/8/8/8/8/4k3/K6Q w - - 0 1") as SourceResult.Success).value
        assertEquals(TablebaseCategory.UNKNOWN, r.category)
        assertEquals(TablebaseCategory.DRAW, r.moves.single().category)
        assertNull(r.dtm)
    }

    @Test fun categoryHelpers() {
        assertEquals(TablebaseCategory.BLESSED_LOSS, TablebaseCategory.CURSED_WIN.flipped())
        assertEquals(0, TablebaseCategory.CURSED_WIN.practical)
        assertNull(TablebaseCategory.MAYBE_WIN.practical)
        assertTrue(TablebaseCategory.BLESSED_LOSS.isExact)
        assertFalse(TablebaseCategory.SYZYGY_WIN.isExact)
    }
}

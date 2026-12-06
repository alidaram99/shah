package io.miro.shah.core.coach

import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.config.Dialect
import io.miro.shah.core.coach.ports.ExplorerOpeningStats
import io.miro.shah.core.coach.ports.OpeningResult
import io.miro.shah.core.coach.ports.OpeningSource
import io.miro.shah.core.coach.prompt.CoachPrompts
import io.miro.shah.core.sources.http.SourceHttpClient
import io.miro.shah.core.sources.lichess.OpeningExplorerClient
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ExplorerAndPromptTest {
    private val server = MockWebServer()
    private var token: String? = null
    private lateinit var stats: ExplorerOpeningStats

    private val body = """{"white":500,"draws":100,"black":400,"moves":[
        {"uci":"b8c6","san":"Nc6","white":300,"draws":60,"black":240,"averageRating":1210},
        {"uci":"d7d6","san":"d6","white":200,"draws":40,"black":160,"averageRating":1190}],
        "opening":{"eco":"C40","name":"King's Knight Opening"},"topGames":[],"recentGames":[]}"""

    @Before fun setUp() {
        server.start()
        val http = SourceHttpClient(sleeper = { })
        stats = ExplorerOpeningStats(OpeningExplorerClient(http, server.url("/"), tokenProvider = { token }), hasLichessToken = { token != null })
    }
    @After fun tearDown() = server.shutdown()

    @Test fun withoutToken_usesMasters() = runBlocking {
        server.enqueue(jsonResponse(200, body))
        val r = stats.stats(Fixtures.AFTER_NF3.fen, 1050) as OpeningResult.Ok
        assertEquals(OpeningSource.MASTERS, r.stats.source)
        assertNull(r.stats.ratingRange)
        assertEquals(listOf("Nc6", "d6"), r.stats.moves.map { it.san })
        assertEquals(60.0, r.stats.moves[0].playedPercent, 0.01)
        assertTrue(server.takeRequest().path!!.startsWith("/masters?"))
    }

    @Test fun withToken_usesPlayersAtLevel_andFallsBackOn401() = runBlocking {
        token = "lichess-token-not-real"
        server.enqueue(jsonResponse(200, body))
        val r = stats.stats(Fixtures.AFTER_NF3.fen, 1050) as OpeningResult.Ok
        assertEquals(OpeningSource.LICHESS_PLAYERS, r.stats.source)
        val req = server.takeRequest()
        assertTrue(req.path!!.startsWith("/lichess?"))
        assertTrue(req.path!!, Regex("ratings=[0-9,%C]*1000").containsMatchIn(req.path!!))
        assertTrue(req.path!!.contains("speeds=blitz%2Crapid") || req.path!!.contains("speeds=blitz,rapid"))
        assertEquals("Bearer lichess-token-not-real", req.getHeader("Authorization"))
        assertTrue(r.stats.ratingRange!!.contains("-") || r.stats.ratingRange!!.endsWith("+"))

        server.enqueue(jsonResponse(401, "<html>Authorization Required</html>"))
        server.enqueue(jsonResponse(200, body))
        val fallback = stats.stats(Fixtures.AFTER_NF3.fen, 1050) as OpeningResult.Ok
        assertEquals(OpeningSource.MASTERS, fallback.stats.source)
    }

    @Test fun systemPrompt_personaGroundingLiveRuleDialectProfile() {
        val iraqi = CoachPrompts.system(CoachSettings(language = CoachLanguage.AR, dialect = Dialect.IRAQI), Fixtures.profile)
        assertTrue(iraqi.contains("Iraqi Arabic"))
        assertTrue(iraqi.contains("شلون"))
        assertTrue(iraqi.contains("Never help during a live game"))
        assertTrue(iraqi.contains("must come from a tool result"))
        assertTrue(iraqi.contains("must be legal"))
        assertTrue(iraqi.contains("Name: Ali"))
        assertTrue(iraqi.contains("leaving pieces unprotected (6 games)"))
        assertTrue(iraqi.contains("Average accuracy: 71%"))
        assertTrue(CoachPrompts.system(CoachSettings(language = CoachLanguage.AR), null).contains("not shared by the student"))
        val std = CoachPrompts.system(CoachSettings(language = CoachLanguage.AR,
            sharing = io.miro.shah.core.coach.trust.DataSharing(profile = true)), null)
        assertTrue(std.contains("Modern Standard Arabic"))
        assertFalse(std.contains("Iraqi"))
        assertTrue(std.contains("not available yet"))
        assertTrue(CoachPrompts.system(CoachSettings(language = CoachLanguage.EN), null).contains("simple English"))
        // The cacheable core is identical across sessions.
        assertTrue(iraqi.substringBefore("\n\nAnswer in") == std.substringBefore("\n\nAnswer in"))
    }
}

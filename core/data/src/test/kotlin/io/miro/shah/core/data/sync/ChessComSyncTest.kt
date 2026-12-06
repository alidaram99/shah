package io.miro.shah.core.data.sync

import io.miro.shah.core.data.Keys
import io.miro.shah.core.data.db.AnalysisSource
import io.miro.shah.core.data.db.AnalysisStatus
import io.miro.shah.core.data.db.KvEntity
import io.miro.shah.core.data.db.SnapshotKind
import io.miro.shah.core.data.importer.BundleImporter
import io.miro.shah.core.data.testing.Fixtures
import io.miro.shah.core.data.testing.TestDb
import io.miro.shah.core.sources.chesscom.ChessComClient
import io.miro.shah.core.sources.http.SourceHttpClient
import java.io.ByteArrayInputStream
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ChessComSyncTest {
    private val db = TestDb.create()
    private val server = MockWebServer()
    private var now = Instant.parse("2026-11-15T12:00:00Z").toEpochMilli()
    private val requests = CopyOnWriteArrayList<String>()
    /** path → (etag, body); a request with a matching If-None-Match gets 304. */
    private val routes = HashMap<String, Pair<String, String>>()
    private var rateLimitPath: String? = null
    private lateinit var sync: ChessComSync

    @Before fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path!!.substringBefore('?')
                requests += "${request.getHeader("If-None-Match") ?: "-"} $path"
                if (path == rateLimitPath) return MockResponse().setResponseCode(429).setHeader("Retry-After", "60")
                val (etag, body) = routes[path] ?: return MockResponse().setResponseCode(404)
                if (request.getHeader("If-None-Match") == etag) return MockResponse().setResponseCode(304).setHeader("ETag", etag)
                return MockResponse().setResponseCode(200).setHeader("ETag", etag).setBody(body)
            }
        }
        server.start()
        val http = SourceHttpClient(clock = { now }, sleeper = {})
        sync = ChessComSync(db, ChessComClient(http, server.url("/pub/")), clock = { now })
        archives("2026/10", "2026/11")
    }

    @After fun tearDown() {
        server.shutdown(); db.close()
    }

    private fun archives(vararg months: String, etag: String = "arch-1") {
        val urls = months.joinToString(",") { "\"https://api.chess.com/pub/player/${Fixtures.OWNER}/games/$it\"" }
        routes["/pub/player/${Fixtures.OWNER}/games/archives"] = etag to """{"archives":[$urls]}"""
    }

    private fun month(path: String, etag: String, vararg games: JsonObject) {
        routes["/pub/player/${Fixtures.OWNER}/games/$path"] = etag to buildJsonObject { put("games", JsonArray(games.toList())) }.toString()
    }

    private fun game(
        n: Int, endSec: Long, ownerWhite: Boolean = true, whiteResult: String = "win", blackResult: String = "checkmated",
        pgn: String? = Fixtures.scholarPgn(if (ownerWhite) Fixtures.OWNER else "Rival", if (ownerWhite) "Rival" else Fixtures.OWNER),
        rules: String = "chess", accuracies: Pair<Double, Double>? = null, white: String? = null, black: String? = null,
    ) = buildJsonObject {
        put("url", "https://www.chess.com/game/live/9000$n")
        put("uuid", Fixtures.uuid(n))
        if (pgn != null) put("pgn", pgn)
        put("time_control", "600"); put("time_class", "rapid"); put("rated", true); put("rules", rules); put("end_time", endSec)
        put("eco", "https://www.chess.com/openings/Kings-Pawn-Opening-Wayward-Queen-Attack-2...Nc6")
        putJsonObject("white") { put("username", white ?: if (ownerWhite) Fixtures.OWNER else "Rival"); put("rating", 700); put("result", whiteResult) }
        putJsonObject("black") { put("username", black ?: if (ownerWhite) "Rival" else Fixtures.OWNER); put("rating", 690); put("result", blackResult) }
        if (accuracies != null) putJsonObject("accuracies") { put("white", accuracies.first); put("black", accuracies.second) }
    }

    private val oct = Instant.parse("2026-10-20T10:00:00Z").epochSecond
    private val nov = Instant.parse("2026-11-10T10:00:00Z").epochSecond

    /** S1: the pause is checked inside the sync itself, so every entry point (worker, open, onboarding, refresh) honours it. */
    @Test fun pausedSyncMakesNoRequestAndRecordsNoAttempt() = runBlocking {
        month("2026/10", "m10-a", game(1, oct))
        month("2026/11", "m11-a", game(2, nov))
        db.sync().put(KvEntity(Keys.KV_USERNAME, Fixtures.OWNER))
        db.sync().put(KvEntity(Keys.KV_SYNC_PAUSED, "true"))
        val paused = sync.sync()
        assertEquals(SyncReport.Status.PAUSED, paused.status)
        assertEquals(0, paused.newGames)
        assertTrue("no request while paused: $requests", requests.isEmpty())
        assertNull(db.sync().get(Keys.KV_LAST_SYNC_ATTEMPT))
        assertEquals(0, db.games().observeAll().first().size)

        db.sync().put(KvEntity(Keys.KV_SYNC_PAUSED, "false"))
        val resumed = sync.sync()
        assertEquals(SyncReport.Status.OK, resumed.status)
        assertEquals(2, resumed.newGames)
        assertEquals(SyncPolicy.Next.STOP, SyncPolicy.next(SyncReport.Status.PAUSED))
    }

    @Test fun firstSyncThenIncremental() = runBlocking {
        month("2026/10", "m10-a", game(1, oct))
        month("2026/11", "m11-a", game(2, nov, accuracies = 81.0 to 40.0), game(3, nov + 60, ownerWhite = false, whiteResult = "win", blackResult = "resigned"))
        val first = sync.sync(Fixtures.OWNER)
        assertEquals(SyncReport.Status.OK, first.status)
        assertEquals(3, first.newGames); assertEquals(2, first.monthsFetched)

        val g2 = db.games().get("chesscom:${Fixtures.uuid(2)}")!!
        assertEquals("90002", g2.chesscomId)
        assertEquals("white", g2.myColor); assertEquals("WIN", g2.myOutcome); assertEquals("1-0", g2.result)
        assertEquals(7, g2.plies); assertEquals("C20", g2.eco)
        assertEquals("Kings Pawn Opening Wayward Queen Attack", g2.openingName)
        assertEquals(81.0, g2.myAccuracy!!, 1e-9); assertEquals("chesscom", g2.accuracySource)
        assertEquals(nov * 1000, g2.endTimeMs)
        assertEquals("LOSS", db.games().get("chesscom:${Fixtures.uuid(3)}")!!.myOutcome)
        assertTrue(db.profile().observeOpenings().first().isNotEmpty())
        assertNotNull(db.sync().get(Keys.KV_LAST_SYNC_AT))

        // October is closed (fetched after it ended): never requested again. November is open: conditional request.
        requests.clear()
        val second = sync.sync(Fixtures.OWNER)
        assertEquals(0, second.newGames); assertEquals(1, second.monthsNotModified); assertEquals(1, second.monthsSkipped)
        assertEquals(listOf("arch-1 /pub/player/${Fixtures.OWNER}/games/archives", "m11-a /pub/player/${Fixtures.OWNER}/games/2026/11"), requests.toList())

        // A new game in November: only November is downloaded again.
        month("2026/11", "m11-b", game(2, nov), game(3, nov + 60, ownerWhite = false, whiteResult = "win", blackResult = "resigned"), game(4, nov + 120))
        requests.clear()
        val third = sync.sync(Fixtures.OWNER)
        assertEquals(1, third.newGames); assertEquals(1, third.monthsFetched)
        assertEquals(2, requests.size)
        assertEquals(4, db.games().count())
    }

    @Test fun joinsImportedGamesByUuidAndVerifiesTheirAnalysis() = runBlocking {
        val bundle = Fixtures.bundle(listOf(
            Fixtures.classificationGame(11, ownerColor = "white"),
            // Owner moves at plies the real game does not have: rejected after the join.
            Fixtures.classificationGame(12, ownerColor = "white", moves = listOf(Triple(1, "BEST", "VERIFIED"), Triple(41, "BLUNDER", "VERIFIED"))),
        ))
        val imp = BundleImporter(db) { now }.import(ByteArrayInputStream(Fixtures.gzip(bundle)), "b")
        assertEquals(2, imp.pendingPgn)
        month("2026/11", "m11", game(11, nov), game(12, nov + 60))
        month("2026/10", "m10")
        val r = sync.sync(Fixtures.OWNER)
        assertEquals(2, r.joinedImports); assertEquals(0, r.newGames)
        val g = db.games().get("chesscom:${Fixtures.uuid(11)}")!!
        assertNotNull(g.pgn)
        assertEquals("chesskey-import", g.origin)
        assertEquals(71.5, g.myAccuracy!!, 1e-9) // chesskey accuracy kept over Chess.com's
        assertEquals(AnalysisStatus.READY, db.analyses().get(g.key, AnalysisSource.CHESSKEY_IMPORT)!!.status)
        val bad = db.analyses().get("chesscom:${Fixtures.uuid(12)}", AnalysisSource.CHESSKEY_IMPORT)!!
        assertEquals(AnalysisStatus.REJECTED, bad.status)
        assertTrue(bad.statusReason!!.contains("ply 41"))
    }

    @Test fun skipsVariantsUnfinishedAndOtherPlayersGames() = runBlocking {
        month("2026/11", "m11",
            game(21, nov, rules = "chess960"),
            game(22, nov, whiteResult = "playing", blackResult = "playing", pgn = Fixtures.scholarPgn(result = "*", movesResult = "*")),
            game(23, nov, white = "someone", black = "else"),
            game(24, nov),
        )
        month("2026/10", "m10")
        val r = sync.sync(Fixtures.OWNER)
        assertEquals(1, r.newGames); assertEquals(3, r.skippedGames)
        assertNull(db.games().get("chesscom:${Fixtures.uuid(22)}"))
    }

    @Test fun rateLimitKeepsWhatWasFetchedAndResumes() = runBlocking {
        month("2026/11", "m11", game(31, nov))
        month("2026/10", "m10", game(32, oct))
        rateLimitPath = "/pub/player/${Fixtures.OWNER}/games/2026/10"
        val r = sync.sync(Fixtures.OWNER)
        assertEquals(SyncReport.Status.RATE_LIMITED, r.status)
        assertEquals(1, r.newGames)
        assertNotNull(r.retryAtMillis)
        rateLimitPath = null
        now += 120_000 // past the cooldown
        val again = sync.sync(Fixtures.OWNER)
        assertEquals(SyncReport.Status.OK, again.status)
        assertEquals(1, again.newGames)
        assertEquals(2, db.games().count())
    }

    @Test fun usernameComesFromSettingsAndUnknownUserIsReported() = runBlocking {
        assertEquals(SyncReport.Status.NO_USERNAME, sync.sync().status)
        db.sync().put(KvEntity(Keys.KV_USERNAME, "nobody_here"))
        assertEquals(SyncReport.Status.NOT_FOUND, sync.sync().status)
    }

    @Test fun ratingSnapshots() = runBlocking {
        routes["/pub/player/${Fixtures.OWNER}/stats"] = "s1" to """{"chess_rapid":{"last":{"rating":690,"date":1},"record":{"win":1,"loss":1,"draw":0}},"chess_blitz":{"last":{"rating":500}}}"""
        assertTrue(sync.refreshRatings(Fixtures.OWNER))
        assertTrue(sync.refreshRatings(Fixtures.OWNER)) // unchanged within a day: no duplicate
        val snaps = db.profile().observe(SnapshotKind.CHESSCOM_RATING).first()
        assertEquals(2, snaps.size)
        assertEquals(690, snaps.single { it.timeClass == "rapid" }.rating)
    }
}

package io.miro.shah.coach

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * The user's ongoing Chess.com **Daily** games (`GET /pub/player/{u}/games`), for the coach's live-game check.
 * Public data, no auth, same User-Agent as `:core:sources`. Cached for [ttlMs]. Any failure returns null
 * ("can't tell"); the word guard and the prompt still apply.
 */
class ChessComDailyGames(
    private val http: OkHttpClient = OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).build(),
    private val baseUrl: HttpUrl = "https://api.chess.com/pub/".toHttpUrl(),
    private val ttlMs: Long = 60_000,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private var cache: Triple<String, Long, List<ChessComLiveGameCheck.OngoingGame>>? = null

    suspend fun ongoing(username: String): List<ChessComLiveGameCheck.OngoingGame>? {
        val handle = username.trim().lowercase().takeIf { it.matches(Regex("[a-z0-9_-]{2,50}")) } ?: return null
        cache?.let { (u, at, games) -> if (u == handle && clock() - at < ttlMs) return games }
        val url = baseUrl.newBuilder().addPathSegment("player").addPathSegment(handle).addPathSegment("games").build()
        val games = withContext(Dispatchers.IO) {
            runCatching {
                http.newCall(Request.Builder().url(url).header("User-Agent", USER_AGENT).build()).execute().use { r ->
                    if (!r.isSuccessful) return@runCatching null
                    val root = json.parseToJsonElement(r.body?.string().orEmpty()).jsonObject
                    root["games"]?.jsonArray?.map { g ->
                        val o = g.jsonObject
                        ChessComLiveGameCheck.OngoingGame(o["url"]?.jsonPrimitive?.contentOrNull, o["fen"]?.jsonPrimitive?.contentOrNull)
                    }.orEmpty()
                }
            }.getOrNull()
        } ?: return null
        cache = Triple(handle, clock(), games)
        return games
    }

    companion object {
        const val USER_AGENT = "Shah/0.1 (io.miro.shah)"
    }
}

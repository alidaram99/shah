package io.miro.shah.core.sources.chesscom

import io.miro.shah.core.sources.http.HostPolicy
import io.miro.shah.core.sources.http.SourceHttpClient
import io.miro.shah.core.sources.http.SourceJson
import io.miro.shah.core.sources.http.SourceResult
import io.miro.shah.core.sources.http.Validators
import io.miro.shah.core.sources.http.decode
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * Chess.com Published-Data API (https://www.chess.com/news/view/published-data-api) — read-only, no auth.
 * Requests per host are serialized (Chess.com allows unlimited serial access; parallel calls may get 429).
 * Each call accepts the [Validators] stored from a previous response; an unchanged resource returns
 * [SourceResult.NotModified]. Chess.com honours `If-None-Match` (ETag) — verified live; its `Last-Modified`
 * is not RFC-formatted and `If-Modified-Since` returns 200, so the ETag is what matters.
 */
class ChessComClient(
    private val http: SourceHttpClient,
    private val baseUrl: HttpUrl = DEFAULT_BASE_URL.toHttpUrl(),
    private val policy: HostPolicy = HostPolicy.CHESS_COM,
) {
    companion object {
        const val DEFAULT_BASE_URL = "https://api.chess.com/pub/"
        private val USERNAME = Regex("[A-Za-z0-9_-]{2,50}")
        private val ARCHIVE_TAIL = Regex(".*/games/(\\d{4})/(\\d{2})/?$")

        /** Lower-cased handle if syntactically valid (Chess.com usernames: letters, digits, `_`, `-`). */
        fun normalizeUsername(name: String): String? = name.trim().lowercase().takeIf { USERNAME.matches(it) }
    }

    private fun playerUrl(username: String, vararg segments: String): HttpUrl? {
        val handle = normalizeUsername(username) ?: return null
        return baseUrl.newBuilder().addPathSegment("player").addPathSegment(handle)
            .apply { segments.forEach { addPathSegment(it) } }.build()
    }

    private fun invalid(username: String) = SourceResult.Failure("invalid username: '${username.take(60)}'")

    suspend fun profile(username: String, validators: Validators = Validators.NONE): SourceResult<ChessComProfile> {
        val url = playerUrl(username) ?: return invalid(username)
        return http.get(url, policy, validators).decode { SourceJson.decodeFromString(ChessComProfile.serializer(), it) }
    }

    suspend fun stats(username: String, validators: Validators = Validators.NONE): SourceResult<ChessComStats> {
        val url = playerUrl(username, "stats") ?: return invalid(username)
        return http.get(url, policy, validators).decode(::parseStats)
    }

    /** Months that have games, oldest first (API order). */
    suspend fun archives(username: String, validators: Validators = Validators.NONE): SourceResult<List<ArchiveMonth>> {
        val url = playerUrl(username, "games", "archives") ?: return invalid(username)
        return http.get(url, policy, validators).decode { body ->
            SourceJson.decodeFromString(ArchivesDto.serializer(), body).archives.mapNotNull { entry ->
                ARCHIVE_TAIL.matchEntire(entry)?.let { m ->
                    val (y, mo) = m.destructured
                    ArchiveMonth(y.toInt(), mo.toInt(), entry).takeIf { mo.toInt() in 1..12 }
                }
            }.sorted()
        }
    }

    /** All games the player finished in [year]/[month] (API order: by end time). */
    suspend fun monthGames(
        username: String,
        year: Int,
        month: Int,
        validators: Validators = Validators.NONE,
    ): SourceResult<List<ChessComGame>> {
        if (month !in 1..12 || year !in 2000..9999) return SourceResult.Failure("invalid month $year/$month")
        val url = playerUrl(username, "games", year.toString(), month.toString().padStart(2, '0')) ?: return invalid(username)
        return http.get(url, policy, validators).decode { SourceJson.decodeFromString(GamesDto.serializer(), it).games }
    }

    suspend fun monthGames(username: String, month: ArchiveMonth, validators: Validators = Validators.NONE) =
        monthGames(username, month.year, month.month, validators)

    internal fun parseStats(body: String): ChessComStats {
        val root = SourceJson.parseToJsonElement(body).jsonObject
        val ratings = LinkedHashMap<TimeClass, RatingStats>()
        val other = LinkedHashMap<String, RatingStats>()
        for ((key, value) in root) {
            if (!key.startsWith("chess")) continue
            val block = value as? JsonObject ?: continue
            val stats = SourceJson.decodeFromJsonElement(RatingStats.serializer(), block)
            val tc = key.takeIf { it.startsWith("chess_") }?.removePrefix("chess_")?.let(TimeClass::fromApi)
            if (tc != null) ratings[tc] = stats else other[key] = stats
        }
        val tactics = (root["tactics"] as? JsonObject)?.let { SourceJson.decodeFromJsonElement(HighLow.serializer(), it) }
        val fide = runCatching { root["fide"]?.jsonPrimitive?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() } }.getOrNull()
        return ChessComStats(ratings, other, tactics, fide?.takeIf { it > 0 })
    }
}

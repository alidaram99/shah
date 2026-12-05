package io.miro.shah.core.sources.lichess

import io.miro.shah.core.sources.http.HostPolicy
import io.miro.shah.core.sources.http.SourceHttpClient
import io.miro.shah.core.sources.http.SourceJson
import io.miro.shah.core.sources.http.SourceResult
import io.miro.shah.core.sources.http.Validators
import io.miro.shah.core.sources.http.decode
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * Lichess opening explorer (https://lichess.org/api#tag/Opening-Explorer).
 *
 * Authentication (verified live 2026-12-06, see NOTES-sources.md): `/masters` answers anonymously, but
 * `/lichess` (and `/player`) return **401 without a token**; the OpenAPI spec marks all three explorer
 * endpoints as OAuth2. [tokenProvider] supplies an optional Lichess personal access token (no scope needed)
 * that the user creates at https://lichess.org/account/oauth/token and that the app stores *outside* git
 * (encrypted prefs). It is sent as `Authorization: Bearer …` to every explorer call when present. Without a
 * token, `/lichess` calls return [SourceResult.Unauthorized] and the UI should fall back to `/masters` or hide
 * the "players at your level" panel. Shah never ships or invents a token.
 *
 * Politeness: one request at a time and ≥1 s apart; after a 429 the host is left alone for a minute.
 */
class OpeningExplorerClient(
    private val http: SourceHttpClient,
    private val baseUrl: HttpUrl = DEFAULT_BASE_URL.toHttpUrl(),
    private val tokenProvider: () -> String? = { null },
    private val policy: HostPolicy = HostPolicy.LICHESS,
) {
    companion object {
        /** explorer.lichess.ovh still serves the same API; the spec now names explorer.lichess.org. */
        const val DEFAULT_BASE_URL = "https://explorer.lichess.org/"
    }

    /** Master games (OTB, 2200+ FIDE). */
    suspend fun masters(
        position: ExplorerPosition,
        filter: MastersFilter = MastersFilter(),
        validators: Validators = Validators.NONE,
    ): SourceResult<ExplorerResult> {
        val url = baseUrl.newBuilder().addPathSegment("masters").position(position).apply {
            filter.since?.let { addQueryParameter("since", it) }
            filter.until?.let { addQueryParameter("until", it) }
            filter.moves?.let { addQueryParameter("moves", it.toString()) }
            filter.topGames?.let { addQueryParameter("topGames", it.coerceIn(0, 15).toString()) }
        }.build()
        return fetch(url, validators)
    }

    /** Lichess games filtered by speed and rating band — "how players at your level respond". */
    suspend fun lichess(
        position: ExplorerPosition,
        filter: LichessDbFilter = LichessDbFilter(),
        validators: Validators = Validators.NONE,
    ): SourceResult<ExplorerResult> {
        val url = baseUrl.newBuilder().addPathSegment("lichess").addQueryParameter("variant", "standard")
            .position(position).apply {
                if (filter.speeds.isNotEmpty()) {
                    addQueryParameter("speeds", filter.speeds.sortedBy { it.ordinal }.joinToString(",") { it.apiName })
                }
                if (filter.ratings.isNotEmpty()) {
                    addQueryParameter("ratings", filter.ratings.sortedBy { it.ordinal }.joinToString(",") { it.lowerBound.toString() })
                }
                filter.since?.let { addQueryParameter("since", it) }
                filter.until?.let { addQueryParameter("until", it) }
                filter.moves?.let { addQueryParameter("moves", it.toString()) }
                filter.topGames?.let { addQueryParameter("topGames", it.coerceIn(0, 4).toString()) }
                filter.recentGames?.let { addQueryParameter("recentGames", it.coerceIn(0, 4).toString()) }
                if (filter.history) addQueryParameter("history", "true")
            }.build()
        return fetch(url, validators)
    }

    private fun HttpUrl.Builder.position(p: ExplorerPosition): HttpUrl.Builder = apply {
        p.fen?.let { addQueryParameter("fen", it) }
        if (p.playUci.isNotEmpty()) addQueryParameter("play", p.playUci.joinToString(","))
    }

    private suspend fun fetch(url: HttpUrl, validators: Validators): SourceResult<ExplorerResult> =
        http.get(url, policy, validators, bearerToken = tokenProvider())
            .decode { SourceJson.decodeFromString(ExplorerResult.serializer(), it) }
}

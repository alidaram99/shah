package io.miro.shah.core.coach.trust

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Custom endpoint field (R6): an OpenAI- or Anthropic-compatible base URL (own proxy or a local server).
 * Rules: https only, except plain http to this phone itself (localhost / 127.0.0.1 / ::1); no user:password in the
 * URL (the key goes in a header, never in the URL); no query or fragment. Normalised to end with "/".
 */
object EndpointValidator {
    enum class Problem { EMPTY, NOT_A_URL, NOT_HTTPS, HAS_CREDENTIALS, HAS_QUERY }

    sealed interface Result {
        data class Valid(val url: String, val host: String, val local: Boolean) : Result
        data class Invalid(val problem: Problem) : Result
    }

    private val LOCAL_HOSTS = setOf("localhost", "127.0.0.1", "::1", "[::1]")

    fun validate(input: String?): Result {
        val raw = input?.trim().orEmpty()
        if (raw.isEmpty()) return Result.Invalid(Problem.EMPTY)
        if (!raw.startsWith("https://", ignoreCase = true) && !raw.startsWith("http://", ignoreCase = true)) {
            return Result.Invalid(if (raw.contains("://")) Problem.NOT_HTTPS else Problem.NOT_A_URL)
        }
        val url = raw.toHttpUrlOrNull() ?: return Result.Invalid(Problem.NOT_A_URL)
        if (url.username.isNotEmpty() || url.password.isNotEmpty() || raw.substringAfter("://").substringBefore('/').contains('@')) {
            return Result.Invalid(Problem.HAS_CREDENTIALS)
        }
        if (url.querySize > 0 || url.fragment != null || raw.contains('?') || raw.contains('#')) return Result.Invalid(Problem.HAS_QUERY)
        val local = url.host in LOCAL_HOSTS
        if (url.scheme != "https" && !local) return Result.Invalid(Problem.NOT_HTTPS)
        val text = url.toString().let { if (it.endsWith("/")) it else "$it/" }
        return Result.Valid(text, url.host, local)
    }

    /** The valid normalised URL, or null (blank or invalid). */
    fun normalisedOrNull(input: String?): String? = (validate(input) as? Result.Valid)?.url

    /** "official" or the host of a custom endpoint, for diagnostics. */
    fun label(baseUrl: String?): String = (validate(baseUrl) as? Result.Valid)?.host ?: "official"
}

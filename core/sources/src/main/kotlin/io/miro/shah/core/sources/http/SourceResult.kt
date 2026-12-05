package io.miro.shah.core.sources.http

/**
 * HTTP cache validators for conditional requests. Persist them next to the cached data (the data layer owns
 * storage) and pass them back on the next request; an unchanged resource then costs a `304 Not Modified`.
 *
 * Values are echoed back verbatim: Chess.com, for example, sends a non-RFC `Last-Modified`
 * ("Saturday, 05-Dec-2026 22:05:57 GMT+0000") that its own servers do not honour in `If-Modified-Since`, while
 * its weak `ETag` + `If-None-Match` does produce 304 (verified live, see NOTES-sources.md).
 */
data class Validators(val etag: String? = null, val lastModified: String? = null) {
    val isEmpty: Boolean get() = etag == null && lastModified == null

    companion object {
        val NONE = Validators()
    }
}

/** Typed outcome of every source call. Nothing throws for ordinary network/HTTP problems. */
sealed interface SourceResult<out T> {
    /** Fresh data plus the validators to store for the next conditional request. */
    data class Success<T>(val value: T, val validators: Validators = Validators.NONE) : SourceResult<T>

    /** `304`: the caller's cached copy (matching the validators it sent) is still current. */
    data object NotModified : SourceResult<Nothing>

    /** `404` (unknown player, empty month, …). */
    data object NotFound : SourceResult<Nothing>

    /** `401`/`403`: the endpoint needs credentials (e.g. Lichess explorer `/lichess` without a token). */
    data class Unauthorized(val status: Int) : SourceResult<Nothing>

    /** `429` or local cooldown after one. Do not call this host again before [retryAtMillis]. */
    data class RateLimited(val retryAtMillis: Long) : SourceResult<Nothing>

    /** Anything else: other HTTP status (code > 0), network failure (code = 0, [cause] set) or unparsable body. */
    data class Failure(val message: String, val status: Int = 0, val cause: Throwable? = null) : SourceResult<Nothing>
}

inline fun <T, R> SourceResult<T>.map(transform: (T) -> R): SourceResult<R> = when (this) {
    is SourceResult.Success -> SourceResult.Success(transform(value), validators)
    is SourceResult.NotModified -> this
    is SourceResult.NotFound -> this
    is SourceResult.Unauthorized -> this
    is SourceResult.RateLimited -> this
    is SourceResult.Failure -> this
}

fun <T> SourceResult<T>.getOrNull(): T? = (this as? SourceResult.Success)?.value

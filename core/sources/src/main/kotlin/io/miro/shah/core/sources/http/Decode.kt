package io.miro.shah.core.sources.http

import kotlinx.serialization.json.Json

/** Lenient JSON shared by all clients: sources add fields over time; unknown keys must not break parsing. */
internal val SourceJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
    isLenient = true
}

/** Turns a raw outcome into a typed result; parsing problems become [SourceResult.Failure], never exceptions. */
internal inline fun <T> RawOutcome.decode(parse: (String) -> T): SourceResult<T> = when (this) {
    is RawOutcome.Mapped -> result
    is RawOutcome.Body -> try {
        SourceResult.Success(parse(text), validators)
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        SourceResult.Failure("unexpected response: ${e.message?.take(200)}", 200, e)
    }
}

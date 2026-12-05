package io.miro.shah.core.sources

import io.miro.shah.core.sources.http.SourceHttpClient
import okhttp3.mockwebserver.MockResponse

object Fixtures {
    fun text(path: String): String =
        requireNotNull(javaClass.classLoader!!.getResourceAsStream("fixtures/$path")) { "missing fixture $path" }
            .use { it.readBytes().toString(Charsets.UTF_8) }

    fun bytes(path: String): ByteArray =
        requireNotNull(javaClass.classLoader!!.getResourceAsStream("fixtures/$path")) { "missing fixture $path" }
            .use { it.readBytes() }
}

/** Deterministic clock + recorded sleeps so politeness/backoff logic is tested without real waiting. */
class FakeTime(var now: Long = 1_800_000_000_000L) {
    val sleeps = mutableListOf<Long>()
    fun client() = SourceHttpClient(clock = { now }, sleeper = { sleeps += it; now += it })
}

fun json(body: String, code: Int = 200): MockResponse =
    MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

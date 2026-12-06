package io.miro.shah.core.update

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NetworkTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: MockWebServer
    private val now = 1_800_000_000_000L

    @Before fun setUp() { server = MockWebServer().apply { start() } }
    @After fun tearDown() { runCatching { server.shutdown() } }

    private fun client() = ManifestClient(
        testHttp(), server.urlOf("/latest/download/update.json"), APP_ID, "Shah/test", { now }, requireHttps = false,
    )

    // ------------------------------------------------------------------ manifest

    @Test fun manifestFollowsGithubRedirect() = runTest {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", server.urlOf("/cdn/update.json")))
        server.enqueue(MockResponse().setBody(manifestJson()))
        val r = client().fetch()
        assertTrue(r is ManifestResult.Found)
        assertEquals(2L, (r as ManifestResult.Found).manifest.versionCode)
        assertEquals("/latest/download/update.json", server.takeRequest().path)
        val second = server.takeRequest()
        assertEquals("/cdn/update.json", second.path)
        assertEquals("Shah/test", second.getHeader("User-Agent"))
    }

    @Test fun notFoundMeansNoReleaseYet() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))
        assertEquals(ManifestResult.NoRelease, client().fetch())
    }

    @Test fun rateLimitUsesRetryAfter() = runTest {
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "120"))
        assertEquals(ManifestResult.Error(UpdateFailure.RateLimited(now + 120_000)), client().fetch())
    }

    @Test fun githubApiStyleRateLimitUsesResetHeader() = runTest {
        val reset = now / 1000 + 600
        server.enqueue(
            MockResponse().setResponseCode(403)
                .setHeader("X-RateLimit-Remaining", "0").setHeader("X-RateLimit-Reset", reset.toString()),
        )
        assertEquals(ManifestResult.Error(UpdateFailure.RateLimited(reset * 1000)), client().fetch())
    }

    @Test fun rateLimitWithoutHintsWaitsAnHour() = runTest {
        server.enqueue(MockResponse().setResponseCode(429))
        assertEquals(
            ManifestResult.Error(UpdateFailure.RateLimited(now + ManifestClient.DEFAULT_COOLDOWN_MS)),
            client().fetch(),
        )
    }

    @Test fun serverErrorAndPlain403() = runTest {
        server.enqueue(MockResponse().setResponseCode(503))
        assertEquals(ManifestResult.Error(UpdateFailure.Http(503)), client().fetch())
        server.enqueue(MockResponse().setResponseCode(403))
        assertEquals(ManifestResult.Error(UpdateFailure.Http(403)), client().fetch())
    }

    @Test fun offlineIsReportedNotThrown() = runTest {
        val c = client()
        server.shutdown()
        assertEquals(ManifestResult.Error(UpdateFailure.Offline), c.fetch())
    }

    @Test fun droppedConnectionIsOffline() = runTest {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        assertEquals(ManifestResult.Error(UpdateFailure.Offline), client().fetch())
    }

    @Test fun invalidManifestIsReported() = runTest {
        server.enqueue(MockResponse().setBody(manifestJson(applicationId = "com.other")))
        val r = client().fetch()
        assertTrue(r is ManifestResult.Error && r.failure is UpdateFailure.InvalidManifest)
        server.enqueue(MockResponse().setBody("x".repeat(ManifestClient.MAX_MANIFEST_BYTES + 1)))
        val big = client().fetch()
        assertTrue(big is ManifestResult.Error && big.failure is UpdateFailure.InvalidManifest)
    }

    // ------------------------------------------------------------------ download

    private fun downloader(free: Long = Long.MAX_VALUE) =
        ApkDownloader(testHttp(), tmp.root.resolve("updates"), "Shah/test", freeSpace = { free })

    @Test fun downloadsAndVerifiesSha256() = runTest {
        val apk = fakeApk()
        server.enqueue(MockResponse().setBody(Buffer().write(apk)))
        val progress = mutableListOf<Long>()
        val r = downloader().download(infoFor(apk, server.urlOf("/shah.apk"))) { done, _ -> progress += done }
        assertTrue(r is DownloadResult.Success)
        val file = (r as DownloadResult.Success).file
        assertEquals("shah-2.apk", file.name)
        assertTrue(file.readBytes().contentEquals(apk))
        assertEquals(apk.size.toLong(), progress.last())
        assertTrue(progress.zipWithNext().all { (a, b) -> b > a })
    }

    @Test fun shaMismatchIsRejectedAndNothingIsKept() = runTest {
        val apk = fakeApk()
        val tampered = apk.copyOf().also { it[1234] = (it[1234] + 1).toByte() }
        server.enqueue(MockResponse().setBody(Buffer().write(tampered)))
        val r = downloader().download(infoFor(apk, server.urlOf("/shah.apk"))) { _, _ -> }
        assertTrue(r is DownloadResult.Failed)
        val f = (r as DownloadResult.Failed).failure
        assertTrue(f is UpdateFailure.ChecksumMismatch)
        assertEquals(sha256(apk), (f as UpdateFailure.ChecksumMismatch).expected)
        assertEquals(sha256(tampered), f.actual)
        assertEquals(UpdateFailure.Kind.SAFETY, f.kind)
        assertTrue(tmp.root.resolve("updates").listFiles().orEmpty().isEmpty())
    }

    @Test fun oversizedBodyIsRejected() = runTest {
        val apk = fakeApk()
        server.enqueue(MockResponse().setBody(Buffer().write(apk + ByteArray(10))))
        val r = downloader().download(infoFor(apk, server.urlOf("/shah.apk"))) { _, _ -> }
        assertTrue((r as DownloadResult.Failed).failure is UpdateFailure.SizeMismatch)
    }

    @Test fun truncatedBodyKeepsPartAndResumesWithRange() = runTest {
        val apk = fakeApk()
        // First attempt: the connection drops after half the body.
        server.enqueue(
            MockResponse().setBody(Buffer().write(apk)).setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY),
        )
        val dl = downloader()
        val info = infoFor(apk, server.urlOf("/shah.apk"))
        val first = dl.download(info) { _, _ -> }
        assertEquals(DownloadResult.Failed(UpdateFailure.Offline), first)
        val part = tmp.root.resolve("updates/shah-2.apk.part")
        assertTrue(part.isFile)
        val have = part.length().toInt()
        assertTrue(have in 1 until apk.size)
        server.takeRequest()

        // Second attempt: server honours Range.
        server.enqueue(
            MockResponse().setResponseCode(206)
                .setHeader("Content-Range", "bytes $have-${apk.size - 1}/${apk.size}")
                .setBody(Buffer().write(apk.copyOfRange(have, apk.size))),
        )
        val second = dl.download(info) { _, _ -> }
        assertTrue(second is DownloadResult.Success)
        assertEquals("bytes=$have-", server.takeRequest().getHeader("Range"))
        assertTrue((second as DownloadResult.Success).file.readBytes().contentEquals(apk))
        assertFalse(part.exists())
    }

    @Test fun serverIgnoringRangeRestartsFromZero() = runTest {
        val apk = fakeApk()
        val dir = tmp.root.resolve("updates").apply { mkdirs() }
        dir.resolve("shah-2.apk.part").writeBytes(apk.copyOf(1000))
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(apk)))
        val r = downloader().download(infoFor(apk, server.urlOf("/shah.apk"))) { _, _ -> }
        assertTrue(r is DownloadResult.Success)
        assertTrue((r as DownloadResult.Success).file.readBytes().contentEquals(apk))
    }

    @Test fun stalePartWithWrongBytesFailsChecksumNotSilently() = runTest {
        val apk = fakeApk()
        val dir = tmp.root.resolve("updates").apply { mkdirs() }
        dir.resolve("shah-2.apk.part").writeBytes(ByteArray(1000)) // zeros, not the real prefix
        server.enqueue(
            MockResponse().setResponseCode(206)
                .setHeader("Content-Range", "bytes 1000-${apk.size - 1}/${apk.size}")
                .setBody(Buffer().write(apk.copyOfRange(1000, apk.size))),
        )
        val r = downloader().download(infoFor(apk, server.urlOf("/shah.apk"))) { _, _ -> }
        assertTrue((r as DownloadResult.Failed).failure is UpdateFailure.ChecksumMismatch)
        assertFalse(dir.resolve("shah-2.apk.part").exists())
    }

    @Test fun notEnoughStorageBeforeAnyRequest() = runTest {
        val apk = fakeApk()
        val r = downloader(free = 1024).download(infoFor(apk, server.urlOf("/shah.apk"))) { _, _ -> }
        assertTrue((r as DownloadResult.Failed).failure is UpdateFailure.NotEnoughStorage)
        assertEquals(UpdateFailure.Kind.STORAGE, r.failure.kind)
        assertEquals(0, server.requestCount)
    }

    @Test fun alreadyVerifiedFileIsReused() = runTest {
        val apk = fakeApk()
        val dir = tmp.root.resolve("updates").apply { mkdirs() }
        dir.resolve("shah-2.apk").writeBytes(apk)
        val r = downloader().download(infoFor(apk, server.urlOf("/shah.apk"))) { _, _ -> }
        assertTrue(r is DownloadResult.Success)
        assertEquals(0, server.requestCount)
    }

    @Test fun cleanupKeepsOnlyNewerVersions() {
        val dir = tmp.root.resolve("updates").apply { mkdirs() }
        listOf("shah-1.apk", "shah-2.apk", "shah-3.apk.part", "shah-4.apk", "junk.bin").forEach { dir.resolve(it).writeText("x") }
        downloader().cleanup(keepAboveVersionCode = 2)
        assertEquals(setOf("shah-3.apk.part", "shah-4.apk"), dir.list()!!.toSet())
    }
}

package io.miro.shah.core.update

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** State machine end-to-end against MockWebServer (manifest + APK), with a fake platform installer. */
class UpdateControllerTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: MockWebServer
    private var now = 1_800_000_000_000L
    private val store = InMemoryUpdateStore()
    private val installer = FakeInstaller()
    private val apk = fakeApk()
    private val scopeJob = Job()

    @Before fun setUp() { server = MockWebServer().apply { start() } }
    @After fun tearDown() { scopeJob.cancel(); runCatching { server.shutdown() } }

    private fun controller(installed: Long = 1, enabled: Boolean = true, sdk: Int = 35) = UpdateController(
        config = UpdateConfig(enabled, APP_ID, installed, "0.1.0", sdk),
        manifestClient = ManifestClient(testHttp(), server.urlOf("/update.json"), APP_ID, "t", { now }, requireHttps = false),
        downloader = ApkDownloader(testHttp(), tmp.root.resolve("updates"), "t"),
        installer = installer,
        store = store,
        scope = CoroutineScope(Dispatchers.Default + scopeJob),
        clock = { now },
    )

    private fun serveManifest(versionCode: Long = 2, minSupported: Long = 0, sha: String = sha256(apk), minSdk: Int = 26) {
        server.enqueue(
            MockResponse().setBody(
                manifestJson(
                    versionCode = versionCode, url = server.urlOf("/shah.apk"), size = apk.size.toLong(),
                    sha = sha, minSupported = minSupported, minSdk = minSdk,
                ),
            ),
        )
    }

    /** Real-time wait (virtual time in runTest would fire the timeout at once). */
    private suspend fun UpdateController.await(predicate: (UpdateState) -> Boolean): UpdateState =
        withContext(Dispatchers.Default) { withTimeout(5_000) { state.first(predicate) } }

    private fun serveApk(bytes: ByteArray = apk) = server.enqueue(MockResponse().setBody(Buffer().write(bytes)))

    @Test fun happyPathToInstall() = runTest {
        val c = controller()
        assertEquals(UpdateState.Idle, c.state.value)
        serveManifest(); serveApk()

        val available = c.check(userInitiated = true)
        assertTrue(available is UpdateState.Available)
        available as UpdateState.Available
        assertTrue(available.shouldPrompt)
        assertEquals("0.2.0", available.update.versionName)
        assertEquals(apk.size.toLong(), available.update.sizeBytes)
        assertEquals(listOf("The coach remembers your mistakes"), available.update.notesEn)

        val ready = c.downloadAndVerify()
        assertEquals(UpdateState.ReadyToInstall(available.update, needsInstallPermission = false), ready)

        val installing = c.installNow()
        assertEquals(UpdateState.Installing(available.update), installing)
        assertEquals(1, installer.installed.size)
        assertTrue(installer.installed.single().readBytes().contentEquals(apk))
        assertEquals(2L, store.pendingWhatsNew?.versionCode)
    }

    @Test fun downloadingStateReportsProgress() = runTest {
        val c = controller()
        serveManifest(); serveApk()
        c.check(true)
        val seen = mutableListOf<UpdateState>()
        val collector = backgroundScope.launch(Dispatchers.Unconfined) { c.state.collect { seen += it } }
        c.downloadAndVerify()
        collector.cancel()
        assertTrue(seen.any { it is UpdateState.Downloading })
        assertTrue(seen.filterIsInstance<UpdateState.Downloading>().all { it.progress in 0f..1f })
    }

    @Test fun upToDateWhenSameOrOlder() = runTest {
        serveManifest(versionCode = 1)
        assertTrue(controller(installed = 1).check(true) is UpdateState.UpToDate)
        serveManifest(versionCode = 1)
        assertTrue(controller(installed = 3).check(true) is UpdateState.UpToDate)
    }

    @Test fun noReleaseYetIsUpToDate() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))
        assertEquals(UpdateState.UpToDate(now), controller().check(false))
        assertEquals(now, store.lastAutoCheckAtMillis)
    }

    @Test fun offlineLaunchCheckFailsQuietlyAndRetriesNextLaunch() = runTest {
        val c = controller()
        server.shutdown()
        val s = c.check(userInitiated = false)
        assertEquals(UpdateState.Failed(UpdateFailure.Offline, null, userInitiated = false), s)
        assertEquals(0L, store.lastAutoCheckAtMillis) // not marked as checked
        assertTrue(c.isAutoCheckDue())
    }

    @Test fun rateLimitPausesAutoChecks() = runTest {
        val c = controller()
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "3600"))
        val s = c.check(true)
        assertEquals(UpdateFailure.RateLimited(now + 3_600_000), (s as UpdateState.Failed).reason)
        assertFalse(c.isAutoCheckDue())
        now += 3_600_000
        assertTrue(c.isAutoCheckDue())
    }

    @Test fun autoCheckAtMostEvery24hAndRespectsSwitch() = runTest {
        val c = controller()
        serveManifest(versionCode = 1)
        c.check(userInitiated = false)
        assertFalse(c.isAutoCheckDue())
        now += 23 * UpdateConfig.HOUR
        assertFalse(c.isAutoCheckDue())
        now += UpdateConfig.HOUR
        assertTrue(c.isAutoCheckDue())
        c.autoCheckEnabled = false
        assertFalse(c.isAutoCheckDue())
    }

    @Test fun laterHidesSheetForThreeDaysButNotTheUpdate() = runTest {
        val c = controller()
        serveManifest()
        c.check(true)
        c.later()
        assertEquals(false, (c.state.value as UpdateState.Available).shouldPrompt)
        now += 2 * 24 * UpdateConfig.HOUR
        serveManifest()
        assertEquals(false, (c.check(false) as UpdateState.Available).shouldPrompt)
        now += 24 * UpdateConfig.HOUR
        serveManifest()
        assertEquals(true, (c.check(false) as UpdateState.Available).shouldPrompt)
    }

    @Test fun laterForOneVersionDoesNotHideTheNext() = runTest {
        val c = controller()
        serveManifest(versionCode = 2)
        c.check(true); c.later()
        serveManifest(versionCode = 3)
        assertEquals(true, (c.check(false) as UpdateState.Available).shouldPrompt)
    }

    @Test fun requiredUpdateCannotBeDismissed() = runTest {
        val c = controller(installed = 1)
        serveManifest(versionCode = 3, minSupported = 2)
        val s = c.check(true) as UpdateState.Available
        assertTrue(s.update.required)
        c.later()
        assertEquals(true, (c.state.value as UpdateState.Available).shouldPrompt)
    }

    @Test fun shaMismatchFailsWithSafetyErrorAndNeverInstalls() = runTest {
        val c = controller()
        serveManifest(sha = "0".repeat(64)); serveApk()
        c.check(true)
        val s = c.downloadAndVerify() as UpdateState.Failed
        assertTrue(s.reason is UpdateFailure.ChecksumMismatch)
        assertEquals(UpdateFailure.Kind.SAFETY, s.reason.kind)
        assertEquals("0.2.0", s.update?.versionName) // sheet can show "Try later" for the same version
        assertEquals(s, c.installNow()) // install is not possible from Failed
        assertTrue(installer.installed.isEmpty())
    }

    @Test fun foreignSignerIsRejectedBeforeInstall() = runTest {
        val c = controller()
        installer.archiveCheck = ArchiveCheck.Rejected("signing certificate differs from the installed app")
        serveManifest(); serveApk()
        c.check(true)
        val s = c.downloadAndVerify() as UpdateState.Failed
        assertTrue(s.reason is UpdateFailure.SignatureMismatch)
        assertFalse(tmp.root.resolve("updates/shah-2.apk").exists())
        assertTrue(installer.installed.isEmpty())
    }

    @Test fun systemSignatureConflictMapsToSafetyError() = runTest {
        val c = controller()
        installer.outcome = InstallOutcome.Incompatible("INSTALL_FAILED_UPDATE_INCOMPATIBLE")
        serveManifest(); serveApk()
        c.check(true); c.downloadAndVerify()
        val s = c.installNow() as UpdateState.Failed
        assertEquals(UpdateFailure.Kind.SAFETY, s.reason.kind)
        assertNull(store.pendingWhatsNew)
    }

    @Test fun permissionFlowContinuesAutomaticallyOnResume() = runTest {
        val c = controller()
        installer.canInstall = false
        serveManifest(); serveApk()
        c.check(true)
        val ready = c.downloadAndVerify() as UpdateState.ReadyToInstall
        assertTrue(ready.needsInstallPermission)
        assertEquals(ready, c.installNow()) // user tapped Install → still needs permission
        assertTrue(installer.installed.isEmpty())

        c.onResume() // came back without granting
        assertTrue((c.state.value as UpdateState.ReadyToInstall).needsInstallPermission)

        installer.canInstall = true
        c.onResume() // granted → continues by itself
        c.await { it is UpdateState.Installing }
        assertEquals(1, installer.installed.size)
    }

    @Test fun cancelledInstallReturnsToReady() = runTest {
        val c = controller()
        installer.outcome = InstallOutcome.Cancelled
        serveManifest(); serveApk()
        c.check(true); c.downloadAndVerify()
        assertEquals(false, (c.installNow() as UpdateState.ReadyToInstall).needsInstallPermission)
        assertNull(store.pendingWhatsNew)
    }

    @Test fun downloadFailureCanBeRetriedFromFailed() = runTest {
        val c = controller()
        serveManifest()
        server.enqueue(MockResponse().setResponseCode(500))
        c.check(true)
        assertEquals(UpdateFailure.Http(500), (c.downloadAndVerify() as UpdateState.Failed).reason)
        serveApk()
        assertTrue(c.downloadAndVerify() is UpdateState.ReadyToInstall)
    }

    @Test fun tooOldAndroidIsReported() = runTest {
        serveManifest(minSdk = 36)
        val s = controller(sdk = 34).check(true) as UpdateState.Failed
        assertEquals(UpdateFailure.IncompatibleDevice(36), s.reason)
    }

    @Test fun whatsNewShownOnceAfterUpdate() = runTest {
        store.pendingWhatsNew = PendingWhatsNew(2, "0.2.0", listOf("أ"), listOf("a"))
        val before = controller(installed = 1).also { it.prepareOnStart() }
        assertNull(before.whatsNew.value) // not installed yet
        val after = controller(installed = 2).also { it.prepareOnStart() }
        assertEquals("0.2.0", after.whatsNew.value?.versionName)
        after.acknowledgeWhatsNew()
        assertNull(store.pendingWhatsNew)
        assertNull(controller(installed = 2).also { it.prepareOnStart() }.whatsNew.value)
    }

    @Test fun disabledBuildNeverTouchesNetwork() = runTest {
        val c = controller(enabled = false)
        assertEquals(UpdateState.Disabled, c.state.value)
        assertEquals(UpdateState.Disabled, c.check(true))
        c.onAppStart()
        assertEquals(0, server.requestCount)
    }

    @Test fun nonSuspendingApiDrivesTheSameMachine() = runTest {
        val c = controller()
        serveManifest(); serveApk()
        c.checkNow()
        c.await { it is UpdateState.Available }
        c.startDownload()
        c.await { it is UpdateState.ReadyToInstall }
        c.install()
        c.await { it is UpdateState.Installing }
    }
}

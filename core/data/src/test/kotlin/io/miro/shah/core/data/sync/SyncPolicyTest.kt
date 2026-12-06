package io.miro.shah.core.data.sync

import androidx.work.NetworkType
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncPolicyTest {
    private val now = 1_800_000_000_000L

    @Test fun automaticSyncNeedsALinkAndConsent() {
        assertTrue(SyncPolicy.allowed("fixtureowner", autoSync = true))
        assertFalse(SyncPolicy.allowed("fixtureowner", autoSync = false))
        assertFalse(SyncPolicy.allowed(null, autoSync = true))
        assertFalse(SyncPolicy.allowed(" ", autoSync = true))
    }

    @Test fun pauseStopsEveryAutomaticEntryPoint() {
        assertFalse(SyncPolicy.allowed("fixtureowner", autoSync = true, paused = true))
        assertTrue(SyncPolicy.allowed("fixtureowner", autoSync = true, paused = false))
        assertFalse(SyncPolicy.shouldSyncOnOpen("u", true, null, now, paused = true))
        assertTrue(SyncPolicy.shouldSyncOnOpen("u", true, null, now, paused = false))
    }

    @Test fun syncOnOpenIsSpacedTenMinutes() {
        assertTrue(SyncPolicy.shouldSyncOnOpen("u", true, null, now))
        assertFalse(SyncPolicy.shouldSyncOnOpen("u", true, now - 9 * 60_000, now))
        assertTrue(SyncPolicy.shouldSyncOnOpen("u", true, now - 10 * 60_000, now))
        assertTrue(SyncPolicy.shouldSyncOnOpen("u", true, now + 60_000, now)) // clock moved back: do not wait forever
        assertFalse(SyncPolicy.shouldSyncOnOpen("u", false, null, now))
        assertFalse(SyncPolicy.shouldSyncOnOpen(null, true, null, now))
    }

    @Test fun workerOutcomes() {
        assertEquals(SyncPolicy.Next.SUCCESS, SyncPolicy.next(SyncReport.Status.OK))
        assertEquals(SyncPolicy.Next.RETRY, SyncPolicy.next(SyncReport.Status.RATE_LIMITED))
        assertEquals(SyncPolicy.Next.RETRY, SyncPolicy.next(SyncReport.Status.FAILED))
        assertEquals(SyncPolicy.Next.STOP, SyncPolicy.next(SyncReport.Status.NO_USERNAME))
        assertEquals(SyncPolicy.Next.STOP, SyncPolicy.next(SyncReport.Status.NOT_FOUND))
    }

    @Test fun backgroundAnalysisFollowsNewGamesAndConsent() {
        val ok = SyncReport(SyncReport.Status.OK, newGames = 2)
        assertTrue(SyncPolicy.analyseAfter(ok, backgroundAnalysisAllowed = true))
        assertFalse(SyncPolicy.analyseAfter(ok, backgroundAnalysisAllowed = false))
        assertTrue(SyncPolicy.analyseAfter(SyncReport(SyncReport.Status.OK, joinedImports = 1), true))
        assertFalse(SyncPolicy.analyseAfter(SyncReport(SyncReport.Status.OK), true))
        assertFalse(SyncPolicy.analyseAfter(SyncReport(SyncReport.Status.RATE_LIMITED, newGames = 3), true))
    }

    @Test fun requestsAreHourlyWithNetworkAndBatteryConstraints() {
        val periodic = SyncScheduler.periodicRequest().workSpec
        assertEquals(TimeUnit.HOURS.toMillis(1), periodic.intervalDuration)
        assertEquals(NetworkType.CONNECTED, periodic.constraints.requiredNetworkType)
        assertTrue(periodic.constraints.requiresBatteryNotLow())
        assertEquals(TimeUnit.MINUTES.toMillis(15), periodic.backoffDelayDuration)
        assertEquals(SyncWorker::class.java.name, periodic.workerClassName)
        assertEquals(TimeUnit.HOURS.toMillis(1), periodic.initialDelay) // open + link already sync immediately
        val now = SyncScheduler.nowRequest().workSpec
        assertFalse(now.isPeriodic)
        assertEquals(NetworkType.CONNECTED, now.constraints.requiredNetworkType)
    }
}

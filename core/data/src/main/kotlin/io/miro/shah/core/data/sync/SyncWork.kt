package io.miro.shah.core.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.miro.shah.core.data.Keys
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.analysis.AnalysisScheduler
import io.miro.shah.core.data.db.ShahDatabase
import java.util.concurrent.TimeUnit

/** Pure rules for automatic Chess.com sync (D2/D3), unit-tested. */
object SyncPolicy {
    /** Background sync period: hourly (chesskey `chesskey-sync-periodic`). */
    const val PERIOD_MINUTES = 60L
    /** "Sync on open" is skipped when the last attempt is more recent than this (chesskey: 10 min). */
    const val OPEN_MIN_INTERVAL_MS = 10 * 60_000L
    /** First retry delay after a failure (exponential backoff from here). */
    const val BACKOFF_SECONDS = 15 * 60L

    /** Automatic sync runs only while an account is linked and the user has not turned it off. */
    fun allowed(username: String?, autoSync: Boolean, paused: Boolean = false): Boolean =
        !username.isNullOrBlank() && autoSync && !paused

    /** Sync when the app opens unless one ran (or was tried) in the last [OPEN_MIN_INTERVAL_MS]. */
    fun shouldSyncOnOpen(username: String?, autoSync: Boolean, lastAttemptMs: Long?, now: Long, paused: Boolean = false): Boolean =
        allowed(username, autoSync, paused) && (lastAttemptMs == null || now - lastAttemptMs >= OPEN_MIN_INTERVAL_MS || now < lastAttemptMs)

    /** Network for Chess.com and battery not low (only "low" while unplugged = charging or battery OK). */
    val constraints: Constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .setRequiresBatteryNotLow(true)
        .build()

    /** What the worker reports to WorkManager after one sync. */
    enum class Next { SUCCESS, RETRY, STOP }

    fun next(status: SyncReport.Status): Next = when (status) {
        SyncReport.Status.OK -> Next.SUCCESS
        // Chess.com asked us to wait or the network failed: try again later with backoff.
        SyncReport.Status.RATE_LIMITED, SyncReport.Status.FAILED -> Next.RETRY
        // Nothing to do until the user links a (valid) account again.
        SyncReport.Status.NO_USERNAME, SyncReport.Status.NOT_FOUND, SyncReport.Status.PAUSED -> Next.STOP
    }

    /** E7: queue background analysis when the sync brought games and the user allows background analysis. */
    fun analyseAfter(report: SyncReport, backgroundAnalysisAllowed: Boolean): Boolean =
        backgroundAnalysisAllowed && report.status == SyncReport.Status.OK && report.newGames + report.joinedImports > 0
}

/**
 * One sync plus what follows it, shared by the worker, pull-to-refresh and "Sync now": Chess.com games (D2),
 * ratings, then background analysis of the new games when allowed (E7).
 */
object LibrarySync {
    suspend fun run(context: Context, data: ShahData, onProgress: (SyncProgress) -> Unit = {}): SyncReport {
        val report = data.sync.sync(onProgress = onProgress)
        if (report.status == SyncReport.Status.OK) {
            runCatching { data.sync.refreshRatings() }
            if (SyncPolicy.analyseAfter(report, data.account.backgroundAnalysisAllowed())) AnalysisScheduler.runSoon(context)
        }
        return report
    }
}

/** Background Chess.com sync (D3). Unique work: [SyncScheduler.PERIODIC] hourly, [SyncScheduler.NOW] on open. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val data = ShahData.get(applicationContext)
        val db = data.db
        if (!SyncPolicy.allowed(db.sync().get(Keys.KV_USERNAME), data.account.autoSync(), data.account.syncPaused())) return Result.success()
        val report = LibrarySync.run(applicationContext, data)
        return when (SyncPolicy.next(report.status)) {
            SyncPolicy.Next.SUCCESS -> Result.success()
            SyncPolicy.Next.RETRY -> if (runAttemptCount < 5) Result.retry() else Result.success()
            SyncPolicy.Next.STOP -> Result.success()
        }
    }
}

/** Scheduling of [SyncWorker]. Request builders are separate so their configuration is unit-tested. */
object SyncScheduler {
    const val PERIODIC = "shah-sync-periodic"
    const val NOW = "shah-sync-now"

    fun periodicRequest(): PeriodicWorkRequest =
        PeriodicWorkRequestBuilder<SyncWorker>(SyncPolicy.PERIOD_MINUTES, TimeUnit.MINUTES)
            // The first run waits one period: opening the app and linking already sync right away.
            .setInitialDelay(SyncPolicy.PERIOD_MINUTES, TimeUnit.MINUTES)
            .setConstraints(SyncPolicy.constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, SyncPolicy.BACKOFF_SECONDS, TimeUnit.SECONDS)
            .addTag(PERIODIC)
            .build()

    fun nowRequest(): OneTimeWorkRequest =
        OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(SyncPolicy.constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, SyncPolicy.BACKOFF_SECONDS, TimeUnit.SECONDS)
            .addTag(NOW)
            .build()

    /** Applies the stored choice: hourly sync while linked and allowed, nothing otherwise. */
    suspend fun apply(context: Context, db: ShahDatabase, autoSync: Boolean) {
        val wm = WorkManager.getInstance(context)
        if (SyncPolicy.allowed(db.sync().get(Keys.KV_USERNAME), autoSync, db.sync().get(Keys.KV_SYNC_PAUSED)?.toBooleanStrictOrNull() == true)) {
            wm.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, periodicRequest())
        } else {
            wm.cancelUniqueWork(PERIODIC)
            wm.cancelUniqueWork(NOW)
        }
    }

    /** App opened: one sync soon when allowed and none ran in the last 10 minutes. */
    suspend fun onAppOpen(context: Context, db: ShahDatabase, autoSync: Boolean, now: Long = System.currentTimeMillis()) {
        val last = db.sync().get(Keys.KV_LAST_SYNC_ATTEMPT)?.toLongOrNull()
        val paused = db.sync().get(Keys.KV_SYNC_PAUSED)?.toBooleanStrictOrNull() == true
        if (SyncPolicy.shouldSyncOnOpen(db.sync().get(Keys.KV_USERNAME), autoSync, last, now, paused)) {
            WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.KEEP, nowRequest())
        }
    }

    fun cancel(context: Context) {
        val wm = WorkManager.getInstance(context)
        wm.cancelUniqueWork(PERIODIC)
        wm.cancelUniqueWork(NOW)
    }
}

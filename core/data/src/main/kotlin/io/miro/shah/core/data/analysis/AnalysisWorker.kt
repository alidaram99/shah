package io.miro.shah.core.data.analysis

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.miro.shah.core.data.ShahData
import java.util.concurrent.TimeUnit

/**
 * Background analysis of pending games (WorkManager). Runs at most [RUN_BUDGET_MS] per execution, then queues a
 * continuation if games remain (WorkManager stops a worker after 10 minutes). With [KEY_GAME] it analyses only
 * that game. Stopping is safe: finished positions are cached and the game is re-queued.
 */
class AnalysisWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val data = ShahData.get(applicationContext)
        val pipeline = data.analysisPipeline()
        val single = inputData.getString(KEY_GAME)
        if (single != null) {
            return when (pipeline.analyzeGame(single)) {
                GameAnalysisOutcome.FAILED -> if (runAttemptCount < 2) Result.retry() else Result.failure()
                else -> Result.success()
            }
        }
        val report = pipeline.runPending(budgetMs = RUN_BUDGET_MS)
        if (report.remaining > 0 && report.failed == 0) AnalysisScheduler.continueLater(applicationContext)
        return if (report.failed > 0 && report.analysed == 0) Result.retry() else Result.success()
    }

    companion object {
        const val KEY_GAME = "gameKey"
        const val RUN_BUDGET_MS = 8 * 60_000L
    }
}

/**
 * Scheduling of [AnalysisWorker]. Constraint: battery not low — on Android that state is only "low" while
 * unplugged, so the job runs when charging *or* when the battery is not low (exactly the wanted rule; WorkManager
 * cannot express an OR of two constraints). No network constraint: analysis is offline.
 */
object AnalysisScheduler {
    const val PERIODIC = "shah-analysis-periodic"
    const val QUEUE = "shah-analysis-queue"
    fun gameWorkName(gameKey: String) = "shah-analysis-game-$gameKey"

    val constraints: Constraints = Constraints.Builder().setRequiresBatteryNotLow(true).build()

    /** Hourly safety net (also catches games synced while the app was closed). */
    fun schedulePeriodic(context: Context) {
        val req = PeriodicWorkRequestBuilder<AnalysisWorker>(1, TimeUnit.HOURS).setConstraints(constraints).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    /** Analyse the queue soon (after a sync or an import). */
    fun runSoon(context: Context) {
        val req = OneTimeWorkRequestBuilder<AnalysisWorker>().setConstraints(constraints).build()
        WorkManager.getInstance(context).enqueueUniqueWork(QUEUE, ExistingWorkPolicy.KEEP, req)
    }

    internal fun continueLater(context: Context) {
        val req = OneTimeWorkRequestBuilder<AnalysisWorker>().setConstraints(constraints).build()
        WorkManager.getInstance(context).enqueueUniqueWork(QUEUE, ExistingWorkPolicy.APPEND_OR_REPLACE, req)
    }

    /** The user opened a game that is not analysed yet: analyse it now, without battery constraint. */
    fun analyseGameNow(context: Context, gameKey: String) {
        val req = OneTimeWorkRequestBuilder<AnalysisWorker>().setInputData(workDataOf(AnalysisWorker.KEY_GAME to gameKey)).build()
        WorkManager.getInstance(context).enqueueUniqueWork(gameWorkName(gameKey), ExistingWorkPolicy.KEEP, req)
    }

    fun cancelAll(context: Context) {
        val wm = WorkManager.getInstance(context)
        wm.cancelUniqueWork(PERIODIC); wm.cancelUniqueWork(QUEUE)
    }
}

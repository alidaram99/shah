package io.miro.shah.onboarding

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.miro.shah.AppContainer
import io.miro.shah.core.data.Keys
import io.miro.shah.core.data.LinkResult
import io.miro.shah.core.data.analysis.AnalysisScheduler
import io.miro.shah.core.data.db.ImportIssueEntity
import io.miro.shah.core.data.db.KvEntity
import io.miro.shah.core.data.importer.ImportReport
import io.miro.shah.core.data.sync.SyncReport
import io.miro.shah.core.sources.chesscom.ChessComStats
import io.miro.shah.core.sources.chesscom.TimeClass
import io.miro.shah.settings.AppLanguage
import io.miro.shah.settings.AppLocale
import kotlinx.coroutines.launch

/** Where onboarding was opened from: first run, or Settings (O2 / O3 as pushed screens). */
enum class OnboardingMode { FIRST_RUN, LINK_ACCOUNT, IMPORT }

class OnboardingViewModel(private val c: AppContainer, val mode: OnboardingMode) : ViewModel() {

    private val deps = object : OnboardingDeps {
        override suspend fun link(username: String): LinkOutcome = when (val r = c.data.account.link(username)) {
            is LinkResult.Linked -> {
                c.applySync() // D3: hourly sync starts with the link
                val (rating, kind) = bestRating(r.stats)
                val games = r.stats?.ratings?.values?.mapNotNull { it.record }?.sumOf { it.win + it.loss + it.draw }?.takeIf { it > 0 }
                val country = r.profile.country?.substringAfterLast('/')?.takeIf { it.length == 2 }?.uppercase()
                LinkOutcome.Found(r.profile.username.lowercase(), rating, kind, country, games)
            }
            LinkResult.NotFound -> LinkOutcome.NotFound
            LinkResult.InvalidName -> LinkOutcome.Invalid
            is LinkResult.Failed -> LinkOutcome.Unreachable
        }

        override suspend fun unlink() {
            runCatching { c.data.account.unlink() }
        }

        override suspend fun saveUnverified(username: String) {
            c.data.db.sync().put(KvEntity(Keys.KV_USERNAME, username))
            c.applySync()
        }

        override suspend fun importFile(uri: String, onProgress: (Int, Int?) -> Unit): FileOutcome =
            c.data.importer.importUri(c.app, Uri.parse(uri)) { p -> onProgress(p.done, p.total) }.toOutcome()

        override suspend fun sync(onProgress: (Int, Int, Int) -> Unit): SyncOutcome {
            val report = c.data.sync.sync { p -> onProgress(p.monthsDone, p.monthsTotal, p.newGames) }
            if (report.status == SyncReport.Status.OK) c.appScope.launch { runCatching { c.data.sync.refreshRatings() } }
            return report.toOutcome()
        }

        override fun setLanguage(language: AppLanguage) {
            c.settings.update { it.copy(language = language) }
            AppLocale.apply(c.app, language)
        }

        override fun complete(backgroundAnalysis: Boolean, gamesAdded: Boolean) {
            c.settings.update { it.copy(onboardingDone = true, backgroundAnalysis = backgroundAnalysis) }
            runCatching {
                c.applyBackgroundAnalysis(backgroundAnalysis)
                if (backgroundAnalysis && gamesAdded) AnalysisScheduler.runSoon(c.app)
            }
        }
    }

    val machine = OnboardingMachine(
        deps = deps,
        scope = c.appScope,
        start = when (mode) {
            OnboardingMode.FIRST_RUN -> OnboardingStep.WELCOME
            OnboardingMode.LINK_ACCOUNT -> OnboardingStep.USERNAME
            OnboardingMode.IMPORT -> OnboardingStep.IMPORT
        },
        initial = OnboardingState(language = c.settings.current.language, backgroundAnalysis = c.settings.current.backgroundAnalysis),
        firstRun = mode == OnboardingMode.FIRST_RUN,
    )

    init {
        viewModelScope.launch { c.data.account.username()?.let(machine::knownUsername) }
    }

    /** "Details ›" sheet: per-game reasons of the last import batch. */
    suspend fun issues(batchId: Long): List<ImportIssueEntity> = c.data.imports.issues(batchId)

    private fun bestRating(stats: ChessComStats?): Pair<Int?, RatingKind?> {
        if (stats == null) return null to null
        val order = listOf(TimeClass.RAPID to RatingKind.RAPID, TimeClass.BLITZ to RatingKind.BLITZ,
            TimeClass.BULLET to RatingKind.BULLET, TimeClass.DAILY to RatingKind.DAILY)
        for ((tc, kind) in order) stats.current(tc)?.let { return it to kind }
        return null to null
    }

    private fun ImportReport.toOutcome() = FileOutcome(
        status = when (status) {
            ImportReport.Status.OK -> FileOutcome.Status.OK
            ImportReport.Status.NOT_A_BUNDLE -> FileOutcome.Status.NOT_A_BUNDLE
            ImportReport.Status.UNSUPPORTED_VERSION -> FileOutcome.Status.UNSUPPORTED_VERSION
            ImportReport.Status.INCONSISTENT -> FileOutcome.Status.INCONSISTENT
            ImportReport.Status.ERROR -> FileOutcome.Status.ERROR
        },
        imported = imported, updated = updated, skipped = skipped, failed = failed, withAnalysis = withAnalysis,
        pendingPgn = pendingPgn, rejectedAnalyses = rejectedAnalyses, formatVersion = formatVersion, batchId = batchId,
        detail = message,
    )

    private fun SyncReport.toOutcome() = SyncOutcome(
        status = when (status) {
            SyncReport.Status.OK -> SyncOutcome.Status.OK
            SyncReport.Status.NO_USERNAME -> SyncOutcome.Status.NO_USERNAME
            SyncReport.Status.NOT_FOUND -> SyncOutcome.Status.NOT_FOUND
            SyncReport.Status.RATE_LIMITED -> SyncOutcome.Status.RATE_LIMITED
            SyncReport.Status.PAUSED -> SyncOutcome.Status.PAUSED
            SyncReport.Status.FAILED -> SyncOutcome.Status.FAILED
        },
        newGames = newGames, updatedGames = updatedGames, joinedImports = joinedImports, failedMonths = failedMonths.size,
    )
}

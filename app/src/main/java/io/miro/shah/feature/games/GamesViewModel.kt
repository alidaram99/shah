package io.miro.shah.feature.games

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.miro.shah.core.chess.Side
import io.miro.shah.core.data.GameListItem
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.sync.SyncReport
import io.miro.shah.feature.review.GameOutcome
import io.miro.shah.feature.review.ReviewBuilder
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class GamesRow(val item: GameListItem, val keyMoments: Int) {
    val header = ReviewBuilder.header(item.game)
}

enum class GamesTime { RAPID, BLITZ, BULLET, DAILY, CLASSICAL, UNTIMED }

data class GamesFilters(
    val times: Set<GamesTime> = emptySet(),
    val results: Set<GameOutcome> = emptySet(),
    val colors: Set<Side> = emptySet(),
    val query: String = "",
)

data class GamesState(
    val rows: List<GamesRow> = emptyList(),
    val filters: GamesFilters = GamesFilters(),
    val loading: Boolean = true,
    val loadFailed: Boolean = false,
    val refreshing: Boolean = false,
    val sync: SyncReport? = null,
) {
    fun months(zone: ZoneId = ZoneId.systemDefault()): Map<YearMonth?, List<GamesRow>> =
        rows.filter { row ->
            val h = row.header
            val time = GamesTime.entries.firstOrNull { it.name.equals(h.timeClass, ignoreCase = true) }
                ?: GamesTime.UNTIMED.takeIf { h.timeControl.isNullOrBlank() || h.timeControl == "-" }
            (filters.times.isEmpty() || time in filters.times) &&
                (filters.results.isEmpty() || h.outcome in filters.results) &&
                (filters.colors.isEmpty() || h.mySide in filters.colors) &&
                (filters.query.isBlank() || listOf(h.opponent, h.opening).any {
                    it?.contains(filters.query.trim(), ignoreCase = true) == true
                })
        }.sortedByDescending { it.header.endTimeMs }.groupBy {
            it.header.endTimeMs?.let { ms -> YearMonth.from(Instant.ofEpochMilli(ms).atZone(zone)) }
        }
}

class GamesViewModel(
    private val games: Flow<List<GamesRow>>,
    private val syncGames: suspend () -> SyncReport,
    scope: CoroutineScope = CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate),
) : ViewModel(scope) {
    private val mutableState = MutableStateFlow(GamesState())
    val state = mutableState.asStateFlow()
    private var observation: Job? = null
    private var syncJob: Job? = null

    init { reload() }

    fun reload() {
        observation?.cancel()
        observation = viewModelScope.launch {
            mutableState.update { it.copy(loading = true, loadFailed = false) }
            try {
                games.collect { rows -> mutableState.update { it.copy(rows = rows, loading = false) } }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableState.update { it.copy(loading = false, loadFailed = true) }
            }
        }
    }

    fun filter(filters: GamesFilters) = mutableState.update { it.copy(filters = filters) }
    fun dismissSync() = mutableState.update { it.copy(sync = null) }

    fun refresh() {
        if (syncJob?.isActive == true) return
        syncJob = viewModelScope.launch {
            mutableState.update { it.copy(refreshing = true, sync = null) }
            val report = try {
                syncGames()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                SyncReport(SyncReport.Status.FAILED)
            }
            mutableState.update { it.copy(refreshing = false, sync = report) }
        }
    }

    companion object {
        fun factory(data: ShahData): ViewModelProvider.Factory = GamesViewModelFactory(data)
    }
}

// :core:data owns the database and supplies Room at runtime.
@Suppress("MISSING_DEPENDENCY_SUPERCLASS", "MISSING_DEPENDENCY_CLASS")
class GamesViewModelFactory(data: ShahData) : ViewModelProvider.Factory by viewModelFactory({
    initializer {
        val rows = data.games.observeGameList().combine(data.db.analyses().observeAllMoments()) { games, moments ->
            val counts = moments.filter { it.kind != "exercise" && it.origin != "exercise" }
                .groupBy { it.analysisId }.mapValues { (_, rows) -> rows.distinctBy { it.ply }.size }
            games.map { GamesRow(it, counts[it.shownAnalysis?.id] ?: 0) }
        }
        GamesViewModel(rows, { data.sync.sync() })
    }
})

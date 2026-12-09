package io.miro.shah.feature.mastergames

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.miro.shah.core.data.learning.DailyMasterPlan
import io.miro.shah.core.data.learning.DifficultyPreference
import io.miro.shah.core.data.learning.MasterGame
import io.miro.shah.core.data.learning.MasterGamePreferences
import io.miro.shah.core.data.learning.MasterGameProgress
import io.miro.shah.core.data.learning.MasterGameRepository
import io.miro.shah.core.data.learning.MasterGameSummary
import io.miro.shah.core.data.learning.MasterGamesState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Narrow port over [MasterGameRepository] so hub and study ViewModels are pure JVM testable. */
interface MasterGamesPort {
    fun todayKey(): String
    fun observeDailyPlan(): Flow<DailyMasterPlan>
    fun gameById(gameId: String): MasterGame?
    suspend fun state(): MasterGamesState
    suspend fun updatePreferences(change: (MasterGamePreferences) -> MasterGamePreferences): MasterGamePreferences
    suspend fun recordProgress(gameId: String, lastPly: Int, studiedMomentPly: Int? = null): MasterGameProgress
    suspend fun markCompleted(gameId: String): MasterGameProgress
    suspend fun pinForToday(dayKey: String, gameId: String): MasterGamesState
    suspend fun unpinForToday(dayKey: String, gameId: String): MasterGamesState
    suspend fun skipForToday(dayKey: String, gameId: String): MasterGamesState
    suspend fun swapRecommendation(dayKey: String, oldGameId: String): DailyMasterPlan
}

class RepoMasterGamesPort(private val repo: MasterGameRepository) : MasterGamesPort {
    override fun todayKey(): String = repo.todayKey()
    override fun observeDailyPlan(): Flow<DailyMasterPlan> = repo.observeDailyPlan()
    override fun gameById(gameId: String): MasterGame? = repo.gameById(gameId)
    override suspend fun state(): MasterGamesState = repo.state()
    override suspend fun updatePreferences(change: (MasterGamePreferences) -> MasterGamePreferences): MasterGamePreferences =
        repo.updatePreferences(change)
    override suspend fun recordProgress(gameId: String, lastPly: Int, studiedMomentPly: Int?): MasterGameProgress =
        repo.recordProgress(gameId, lastPly, studiedMomentPly)
    override suspend fun markCompleted(gameId: String): MasterGameProgress = repo.markCompleted(gameId)
    override suspend fun pinForToday(dayKey: String, gameId: String): MasterGamesState = repo.pinForToday(dayKey, gameId)
    override suspend fun unpinForToday(dayKey: String, gameId: String): MasterGamesState = repo.unpinForToday(dayKey, gameId)
    override suspend fun skipForToday(dayKey: String, gameId: String): MasterGamesState = repo.skipForToday(dayKey, gameId)
    override suspend fun swapRecommendation(dayKey: String, oldGameId: String): DailyMasterPlan =
        repo.swapRecommendation(dayKey, oldGameId)
}

enum class MasterDifficultyFilter {
    ALL,
    FOUNDATIONS,
    CLUB,
    INTERMEDIATE;

    fun matches(game: MasterGame): Boolean = when (this) {
        ALL -> true
        FOUNDATIONS -> game.difficultyMidpoint < 900
        CLUB -> game.difficultyMidpoint in 900..1199
        INTERMEDIATE -> game.difficultyMidpoint >= 1200
    }
}

enum class MasterStatusFilter {
    ALL,
    NEW,
    IN_PROGRESS,
    STUDIED;

    fun matches(progress: MasterGameProgress?): Boolean = when (this) {
        ALL -> true
        NEW -> progress == null || (!progress.completed && !progress.inProgress)
        IN_PROGRESS -> progress?.inProgress == true
        STUDIED -> progress?.completed == true
    }
}

sealed interface MasterGamesUi {
    data object Loading : MasterGamesUi
    data object Failed : MasterGamesUi
    data class Ready(
        val plan: DailyMasterPlan,
        val difficultyFilter: MasterDifficultyFilter = MasterDifficultyFilter.ALL,
        val statusFilter: MasterStatusFilter = MasterStatusFilter.ALL,
        val controlsExpanded: Boolean = false,
        val busyGameIds: Set<String> = emptySet(),
        val saveError: Boolean = false,
    ) : MasterGamesUi {
        val studiedCount: Int get() = plan.allGames.count { it.progress?.completed == true }
        val totalCount: Int get() = plan.allGames.size
        val filteredCatalog: List<MasterGameSummary>
            get() = plan.allGames.filter { summary ->
                difficultyFilter.matches(summary.game) && statusFilter.matches(summary.progress)
            }
    }
}

private data class HubControlsState(
    val difficultyFilter: MasterDifficultyFilter = MasterDifficultyFilter.ALL,
    val statusFilter: MasterStatusFilter = MasterStatusFilter.ALL,
    val controlsExpanded: Boolean = false,
    val busyGameIds: Set<String> = emptySet(),
    val saveError: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
class MasterGamesViewModel(
    private val port: MasterGamesPort,
) : ViewModel() {

    private val retry = MutableStateFlow(0)
    private val controls = MutableStateFlow(HubControlsState())

    val state: StateFlow<MasterGamesUi> = retry.flatMapLatest {
        combine(port.observeDailyPlan(), controls) { plan, ui ->
            MasterGamesUi.Ready(
                plan = plan,
                difficultyFilter = ui.difficultyFilter,
                statusFilter = ui.statusFilter,
                controlsExpanded = ui.controlsExpanded,
                busyGameIds = ui.busyGameIds,
                saveError = ui.saveError,
            ) as MasterGamesUi
        }.catch { e ->
            if (e is CancellationException) throw e
            emit(MasterGamesUi.Failed)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MasterGamesUi.Loading)

    fun retry() {
        controls.update { it.copy(saveError = false) }
        retry.value++
    }

    fun setDifficultyFilter(filter: MasterDifficultyFilter) {
        controls.update { it.copy(difficultyFilter = filter) }
    }

    fun setStatusFilter(filter: MasterStatusFilter) {
        controls.update { it.copy(statusFilter = filter) }
    }

    fun resetFilters() {
        controls.update { it.copy(difficultyFilter = MasterDifficultyFilter.ALL, statusFilter = MasterStatusFilter.ALL) }
    }

    fun toggleControls() {
        controls.update { it.copy(controlsExpanded = !it.controlsExpanded) }
    }

    fun setCoachGuided(enabled: Boolean) = updatePrefs { it.copy(coachGuided = enabled) }

    fun setDailyCount(count: Int) = updatePrefs {
        it.copy(dailyCount = count.coerceIn(MasterGamePreferences.MIN_DAILY_COUNT, MasterGamePreferences.MAX_DAILY_COUNT))
    }

    fun setPreferredDifficulty(pref: DifficultyPreference) = updatePrefs {
        it.copy(preferredDifficulty = pref)
    }

    fun toggleFocusPattern(pattern: String) = updatePrefs { prefs ->
        val next = if (pattern in prefs.focusPatterns) prefs.focusPatterns - pattern else prefs.focusPatterns + pattern
        prefs.copy(focusPatterns = next)
    }

    fun toggleFocusTheme(theme: String) = updatePrefs { prefs ->
        val normalized = theme.trim().lowercase()
        val next = if (normalized in prefs.focusThemes) prefs.focusThemes - normalized else prefs.focusThemes + normalized
        prefs.copy(focusThemes = next)
    }

    fun clearFocusGoals() = updatePrefs { prefs ->
        prefs.copy(focusPatterns = emptySet(), focusThemes = emptySet())
    }

    fun pinForToday(gameId: String) = runGameMutation(gameId) { dayKey ->
        port.pinForToday(dayKey, gameId)
    }

    fun unpinForToday(gameId: String) = runGameMutation(gameId) { dayKey ->
        port.unpinForToday(dayKey, gameId)
    }

    fun skipForToday(gameId: String) = runGameMutation(gameId) { dayKey ->
        port.skipForToday(dayKey, gameId)
    }

    fun swapRecommendation(gameId: String) = runGameMutation(gameId) { dayKey ->
        port.swapRecommendation(dayKey, gameId)
    }

    private fun currentDayKey(): String = (state.value as? MasterGamesUi.Ready)?.plan?.dayKey ?: port.todayKey()

    private fun updatePrefs(change: (MasterGamePreferences) -> MasterGamePreferences) {
        viewModelScope.launch {
            controls.update { it.copy(saveError = false) }
            try {
                port.updatePreferences(change)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                controls.update { it.copy(saveError = true) }
            }
        }
    }

    private fun runGameMutation(gameId: String, block: suspend (String) -> Any?) {
        val dayKey = currentDayKey()
        viewModelScope.launch {
            controls.update { it.copy(busyGameIds = it.busyGameIds + gameId, saveError = false) }
            try {
                block(dayKey)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                controls.update { it.copy(saveError = true) }
            } finally {
                controls.update { it.copy(busyGameIds = it.busyGameIds - gameId) }
            }
        }
    }

    companion object {
        /** Curated focus patterns available in Coach Controls, ordered for clarity. */
        val FOCUS_PATTERNS: List<String> = listOf(
            "PIN",
            "FORK",
            "BACK_RANK",
            "DISCOVERED_ATTACK",
            "TRAPPED_PIECE",
            "HANGING_PIECE",
            "OPENING_PHASE",
            "ENDGAME",
            "MISSED_TACTIC",
            "MISSED_MATE",
        )

        /** Curated focus themes available in Coach Controls. */
        val FOCUS_THEMES: List<String> = listOf(
            "development",
            "king_attack",
            "king_safety",
            "queen_sacrifice",
            "open_file",
            "center_control",
            "pawn_structure",
            "endgame",
            "strategy",
        )

        fun factory(repo: MasterGameRepository): ViewModelProvider.Factory = viewModelFactory {
            initializer { MasterGamesViewModel(RepoMasterGamesPort(repo)) }
        }
    }
}
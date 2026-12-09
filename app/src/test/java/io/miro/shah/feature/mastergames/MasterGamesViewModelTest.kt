package io.miro.shah.feature.mastergames

import io.miro.shah.core.data.learning.DailyMasterPlan
import io.miro.shah.core.data.learning.DifficultyPreference
import io.miro.shah.core.data.learning.MasterGame
import io.miro.shah.core.data.learning.MasterGameCatalog
import io.miro.shah.core.data.learning.MasterGamePreferences
import io.miro.shah.core.data.learning.MasterGameProgress
import io.miro.shah.core.data.learning.MasterGameSelector
import io.miro.shah.core.data.learning.MasterGamesState
import io.miro.shah.feature.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

internal class FakeMasterGamesPort(
    private val catalog: List<MasterGame> = MasterGameCatalog.ALL,
    private val day: String = "2026-12-09",
    initialState: MasterGamesState = MasterGamesState(),
) : MasterGamesPort {
    val stateFlow = MutableStateFlow(initialState)
    var failRead = false
    var failWrite = false
    val calls = mutableListOf<String>()

    override fun todayKey(): String = day

    override fun observeDailyPlan(): Flow<DailyMasterPlan> = flow {
        if (failRead) error("synthetic read failure")
        stateFlow.map { buildPlan(it) }.collect { emit(it) }
    }

    override fun gameById(gameId: String): MasterGame? = catalog.firstOrNull { it.id == gameId }

    override suspend fun state(): MasterGamesState = stateFlow.value

    override suspend fun updatePreferences(change: (MasterGamePreferences) -> MasterGamePreferences): MasterGamePreferences {
        if (failWrite) error("synthetic write failure")
        val next = change(stateFlow.value.preferences).normalized()
        stateFlow.value = stateFlow.value.copy(preferences = next)
        calls += "prefs:guided=${next.coachGuided},count=${next.dailyCount},diff=${next.preferredDifficulty}"
        return next
    }

    override suspend fun recordProgress(gameId: String, lastPly: Int, studiedMomentPly: Int?): MasterGameProgress {
        if (failWrite) error("synthetic write failure")
        calls += "progress:$gameId:$lastPly:${studiedMomentPly ?: "-"}"
        val map = stateFlow.value.progressMap().toMutableMap()
        val prev = map[gameId] ?: MasterGameProgress(gameId = gameId, startedAt = 1L)
        val next = prev.copy(
            startedAt = prev.startedAt ?: 1L,
            lastPly = lastPly,
            studiedMomentPlies = prev.studiedMomentPlies + listOfNotNull(studiedMomentPly),
        )
        map[gameId] = next
        stateFlow.value = stateFlow.value.copy(progress = map.values.sortedBy { it.gameId })
        return next
    }

    override suspend fun markCompleted(gameId: String): MasterGameProgress {
        if (failWrite) error("synthetic write failure")
        calls += "complete:$gameId"
        val map = stateFlow.value.progressMap().toMutableMap()
        val prev = map[gameId] ?: MasterGameProgress(gameId = gameId, startedAt = 1L)
        val next = prev.copy(
            startedAt = prev.startedAt ?: 1L,
            completedAt = prev.completedAt ?: 2L,
            runs = prev.runs + 1,
        )
        map[gameId] = next
        stateFlow.value = stateFlow.value.copy(progress = map.values.sortedBy { it.gameId })
        return next
    }

    override suspend fun pinForToday(dayKey: String, gameId: String): MasterGamesState {
        if (failWrite) error("synthetic write failure")
        calls += "pin:$dayKey:$gameId"
        val cur = stateFlow.value
        val pins = cur.pinnedByDay.toMutableMap()
        val list = pins[dayKey].orEmpty()
        if (gameId !in list) pins[dayKey] = list + gameId
        val swapped = cur.swappedOutByDay.toMutableMap()
        swapped[dayKey] = swapped[dayKey].orEmpty().filterNot { it == gameId }
        val next = cur.copy(pinnedByDay = pins, swappedOutByDay = swapped)
        stateFlow.value = next
        return next
    }

    override suspend fun unpinForToday(dayKey: String, gameId: String): MasterGamesState {
        if (failWrite) error("synthetic write failure")
        calls += "unpin:$dayKey:$gameId"
        val cur = stateFlow.value
        val pins = cur.pinnedByDay.toMutableMap()
        pins[dayKey] = pins[dayKey].orEmpty().filterNot { it == gameId }
        val next = cur.copy(pinnedByDay = pins)
        stateFlow.value = next
        return next
    }

    override suspend fun skipForToday(dayKey: String, gameId: String): MasterGamesState {
        if (failWrite) error("synthetic write failure")
        calls += "skip:$dayKey:$gameId"
        val cur = stateFlow.value
        val map = cur.progressMap().toMutableMap()
        val prev = map[gameId] ?: MasterGameProgress(gameId = gameId)
        map[gameId] = prev.copy(skippedDay = dayKey)
        val pins = cur.pinnedByDay.toMutableMap()
        pins[dayKey] = pins[dayKey].orEmpty().filterNot { it == gameId }
        val next = cur.copy(progress = map.values.sortedBy { it.gameId }, pinnedByDay = pins)
        stateFlow.value = next
        return next
    }

    override suspend fun swapRecommendation(dayKey: String, oldGameId: String): DailyMasterPlan {
        if (failWrite) error("synthetic write failure")
        calls += "swap:$dayKey:$oldGameId"
        val cur = stateFlow.value
        val swapped = cur.swappedOutByDay.toMutableMap()
        swapped[dayKey] = swapped[dayKey].orEmpty() + oldGameId
        val next = cur.copy(swappedOutByDay = swapped)
        stateFlow.value = next
        return buildPlan(next)
    }

    private fun buildPlan(st: MasterGamesState): DailyMasterPlan = MasterGameSelector.selectDaily(
        catalog = catalog,
        dayKey = day,
        progress = st.progressMap(),
        preferences = st.preferences,
        pinnedGameIds = st.pinnedFor(day),
        excludedGameIds = st.swappedOutFor(day),
    )
}

@OptIn(ExperimentalCoroutinesApi::class)
class MasterGamesViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    @Test fun loadsDailyPlanAndFiltersCatalogByDifficultyAndStatus() = runTest {
        val initial = MasterGamesState(
            progress = listOf(
                MasterGameProgress(gameId = "morphy-opera-1858", startedAt = 10L, lastPly = 8),
                MasterGameProgress(gameId = "byrne-fischer-1956", startedAt = 10L, lastPly = 40, completedAt = 20L, runs = 1),
            ),
        )
        val port = FakeMasterGamesPort(initialState = initial)
        val vm = MasterGamesViewModel(port)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
        runCurrent()

        val ready = vm.state.value as MasterGamesUi.Ready
        assertEquals(MasterGameCatalog.ALL.size, ready.totalCount)
        assertEquals(1, ready.studiedCount)
        assertEquals(2, ready.plan.recommended.size)

        vm.setDifficultyFilter(MasterDifficultyFilter.FOUNDATIONS)
        runCurrent()
        val foundations = (vm.state.value as MasterGamesUi.Ready).filteredCatalog
        assertTrue(foundations.isNotEmpty())
        assertTrue(foundations.all { it.game.difficultyMidpoint < 900 })

        vm.setStatusFilter(MasterStatusFilter.IN_PROGRESS)
        runCurrent()
        assertEquals(listOf("morphy-opera-1858"), (vm.state.value as MasterGamesUi.Ready).filteredCatalog.map { it.game.id })

        vm.resetFilters()
        runCurrent()
        assertEquals(MasterGameCatalog.ALL.size, (vm.state.value as MasterGamesUi.Ready).filteredCatalog.size)
    }

    @Test fun coachControlsPersistPreferencesAndFocusGoals() = runTest {
        val port = FakeMasterGamesPort()
        val vm = MasterGamesViewModel(port)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
        runCurrent()

        vm.toggleControls()
        vm.setDailyCount(4)
        vm.setPreferredDifficulty(DifficultyPreference.CLUB_900_1200)
        vm.toggleFocusPattern("PIN")
        vm.toggleFocusTheme("king_attack")
        runCurrent()

        var ready = vm.state.value as MasterGamesUi.Ready
        assertTrue(ready.controlsExpanded)
        assertEquals(4, ready.plan.preferences.dailyCount)
        assertEquals(4, ready.plan.recommended.size)
        assertEquals(DifficultyPreference.CLUB_900_1200, ready.plan.preferences.preferredDifficulty)
        assertTrue("PIN" in ready.plan.preferences.focusPatterns)
        assertTrue("king_attack" in ready.plan.preferences.focusThemes)

        vm.setCoachGuided(false)
        runCurrent()
        ready = vm.state.value as MasterGamesUi.Ready
        assertFalse(ready.plan.coachGuided)
        assertTrue("Manual mode with no pins shows empty recommended list", ready.plan.recommended.isEmpty())
        assertEquals("Catalog always stays fully accessible (R8)", MasterGameCatalog.ALL.size, ready.plan.allGames.size)

        vm.clearFocusGoals()
        runCurrent()
        ready = vm.state.value as MasterGamesUi.Ready
        assertTrue(ready.plan.preferences.focusPatterns.isEmpty())
        assertTrue(ready.plan.preferences.focusThemes.isEmpty())
    }

    @Test fun pinUnpinSkipAndSwapUpdateDailyPlan() = runTest {
        val port = FakeMasterGamesPort()
        val vm = MasterGamesViewModel(port)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
        runCurrent()

        val initialFirst = (vm.state.value as MasterGamesUi.Ready).plan.recommended.first().game.id

        // Swap replaces the first recommended game.
        vm.swapRecommendation(initialFirst)
        runCurrent()
        var ready = vm.state.value as MasterGamesUi.Ready
        assertFalse(initialFirst in ready.plan.recommended.map { it.game.id })

        // Pin an intermediate classic forces it into today's picks.
        vm.pinForToday("byrne-fischer-1956")
        runCurrent()
        ready = vm.state.value as MasterGamesUi.Ready
        assertTrue("byrne-fischer-1956" in ready.plan.recommended.map { it.game.id })
        assertTrue(ready.plan.allGames.first { it.game.id == "byrne-fischer-1956" }.isPinnedToday)

        // Unpin removes explicit pin.
        vm.unpinForToday("byrne-fischer-1956")
        runCurrent()
        ready = vm.state.value as MasterGamesUi.Ready
        assertFalse(ready.plan.allGames.first { it.game.id == "byrne-fischer-1956" }.isPinnedToday)

        // Skip removes a recommended game from today's picks while keeping it in catalog.
        val toSkip = ready.plan.recommended.first().game.id
        vm.skipForToday(toSkip)
        runCurrent()
        ready = vm.state.value as MasterGamesUi.Ready
        assertFalse(toSkip in ready.plan.recommended.map { it.game.id })
        assertTrue(ready.plan.allGames.first { it.game.id == toSkip }.isSkippedToday)
    }

    @Test fun readFailureEmitsFailedAndRetryRecoversAndWriteFailureSetsSaveError() = runTest {
        val port = FakeMasterGamesPort().apply { failRead = true }
        val vm = MasterGamesViewModel(port)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
        runCurrent()
        assertEquals(MasterGamesUi.Failed, vm.state.value)

        port.failRead = false
        vm.retry()
        runCurrent()
        assertTrue(vm.state.value is MasterGamesUi.Ready)

        port.failWrite = true
        vm.setDailyCount(3)
        runCurrent()
        assertTrue((vm.state.value as MasterGamesUi.Ready).saveError)
    }
}

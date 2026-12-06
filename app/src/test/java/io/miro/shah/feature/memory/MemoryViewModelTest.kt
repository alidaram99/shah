package io.miro.shah.feature.memory

import io.miro.shah.feature.MainDispatcherRule
import io.miro.shah.feature.memory.MemoryTestData.NOW
import io.miro.shah.feature.memory.MemoryTestData.ZONE
import io.miro.shah.feature.memory.MemoryTestData.model
import io.miro.shah.feature.memory.MemoryTestData.pattern
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

private class FakeSource(initial: MemoryRows) : MemorySource {
    val rows = MutableStateFlow(initial)
    var fail = false
    var failWrites = false
    val calls = mutableListOf<String>()
    override fun observe(): Flow<MemoryRows> = flow { if (fail) error("synthetic read failure"); emitAll(rows) }
    override suspend fun extras(pattern: String) = PatternExtras(null, listOf(0, 1, 2))
    override suspend fun hide(pattern: String) {
        if (failWrites) error("db")
        calls += "hide:$pattern"; rows.value = rows.value.copy(hidden = rows.value.hidden + pattern)
    }
    override suspend fun show(pattern: String) {
        calls += "show:$pattern"; rows.value = rows.value.copy(hidden = rows.value.hidden - pattern)
    }
    private suspend fun <T> kotlinx.coroutines.flow.FlowCollector<T>.emitAll(f: Flow<T>) = f.collect { emit(it) }
}

@OptIn(ExperimentalCoroutinesApi::class)
class MemoryViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private fun rows() = MemoryRows(model(listOf(pattern("HANGING_PIECE"), pattern("FORK"))), games = MemoryTestData.games("g" to "Sara"))

    @Test fun hideMovesThePatternToHiddenAndUndoBringsItBack() = runTest {
        val source = FakeSource(rows())
        val vm = MemoryViewModel(source, { NOW }, { ZONE })
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
        val seen = mutableListOf<MemoryEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { seen += it } }
        runCurrent()
        assertEquals(listOf("HANGING_PIECE", "FORK"), (vm.state.value as MemoryUi.Ready).memory.working.map { it.key })

        vm.hide("HANGING_PIECE"); runCurrent()
        assertEquals(listOf(MemoryEvent.Hidden("HANGING_PIECE")), seen)
        var m = (vm.state.value as MemoryUi.Ready).memory
        assertEquals(listOf("FORK"), m.working.map { it.key }); assertEquals(listOf("HANGING_PIECE"), m.hiddenRows.map { it.key })

        vm.show("HANGING_PIECE"); runCurrent()   // the snackbar's Undo
        m = (vm.state.value as MemoryUi.Ready).memory
        assertEquals(listOf("HANGING_PIECE", "FORK"), m.working.map { it.key }); assertTrue(m.hiddenRows.isEmpty())
        assertEquals(listOf("hide:HANGING_PIECE", "show:HANGING_PIECE"), source.calls)
    }

    @Test fun aFailedHideChangesNothingAndSaysSo() = runTest {
        val source = FakeSource(rows()).also { it.failWrites = true }
        val vm = MemoryViewModel(source, { NOW }, { ZONE })
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
        val seen = mutableListOf<MemoryEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { seen += it } }
        runCurrent()
        vm.hide("FORK"); runCurrent()
        assertEquals(listOf(MemoryEvent.Failed), seen)
        assertEquals(2, (vm.state.value as MemoryUi.Ready).memory.working.size)
    }

    @Test fun errorThenRetryReachesTheNormalState() = runTest {
        val source = FakeSource(rows()).also { it.fail = true }
        val vm = MemoryViewModel(source, { NOW }, { ZONE })
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
        runCurrent()
        assertEquals(MemoryUi.Error, vm.state.value)
        source.fail = false; vm.retry(); runCurrent()
        assertTrue(vm.state.value is MemoryUi.Ready)
    }

    @Test fun detailLoadsExtrasAndReportsAHiddenPattern() = runTest {
        val source = FakeSource(rows())
        val vm = PatternDetailViewModel("FORK", source, { NOW }, { ZONE })
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
        runCurrent()
        val ready = vm.state.value as PatternDetailUi.Ready
        assertFalse(ready.extrasLoading); assertEquals(listOf(0, 1, 2), ready.extras.series)
        vm.hide(); runCurrent()
        assertTrue((vm.state.value as PatternDetailUi.Ready).detail.row.hidden)
        assertEquals(PatternDetailUi.NotFound, PatternDetailViewModel("NOPE", source, { NOW }, { ZONE }).also {
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { it.state.collect() }; runCurrent()
        }.state.value)
    }
}

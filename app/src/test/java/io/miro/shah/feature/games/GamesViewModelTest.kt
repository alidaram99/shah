package io.miro.shah.feature.games

import io.miro.shah.core.chess.Side
import io.miro.shah.core.data.GameListItem
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.sync.SyncReport
import io.miro.shah.feature.review.GameOutcome
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneOffset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class GamesViewModelTest {
    @Test
    fun combinesFiltersAndGroupsNewestFirst() {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        try {
            val rows = listOf(
                row("a", "rapid", "WIN", "white", "2026-11-01"),
                row("b", "blitz", "LOSS", "black", "2026-12-02"),
                row("c", "rapid", "LOSS", "black", "2026-12-01"),
                row("d", "rapid", "LOSS", "white", "2026-12-03"),
            )
            val vm = GamesViewModel(MutableStateFlow(rows), { error("Unexpected sync") }, scope)
            assertEquals(listOf(YearMonth.of(2026, 12), YearMonth.of(2026, 11)), vm.state.value.months(ZoneOffset.UTC).keys.toList())
            vm.filter(GamesFilters(setOf(GamesTime.RAPID), setOf(GameOutcome.LOSS), setOf(Side.BLACK)))
            assertEquals(listOf("c"), vm.state.value.months(ZoneOffset.UTC).values.flatten().map { it.item.game.key })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun syncIsSingleFlightAndKeepsCachedRowsOnFailure() = runBlocking {
        val response = CompletableDeferred<SyncReport>()
        var calls = 0
        val scope = CoroutineScope(Dispatchers.Unconfined)
        try {
            val rows = listOf(row("a", "rapid", "WIN", "white", "2026-11-01"))
            val vm = GamesViewModel(MutableStateFlow(rows), { calls++; response.await() }, scope)
            vm.refresh()
            vm.refresh()
            assertTrue(vm.state.value.refreshing)
            assertEquals(1, calls)
            response.complete(SyncReport(SyncReport.Status.FAILED))
            yield()
            assertFalse(vm.state.value.refreshing)
            assertEquals(SyncReport.Status.FAILED, vm.state.value.sync?.status)
            assertEquals(rows, vm.state.value.rows)
        } finally {
            scope.cancel()
        }
    }

    private fun row(id: String, time: String, outcome: String, side: String, day: String): GamesRow {
        val game = GameEntity(key = id, origin = "chesscom-sync", myColor = side, myOutcome = outcome,
            timeClass = time, endTimeMs = Instant.parse("${day}T12:00:00Z").toEpochMilli(), createdAt = 0, updatedAt = 0)
        return GamesRow(GameListItem(game, null, emptyMap(), null, false), 0)
    }
}

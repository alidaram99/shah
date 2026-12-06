package io.miro.shah.feature.memory

import io.miro.shah.core.data.ShahData
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first

/** What the memory screens read and change. `:core:data` in the app, a fake in tests. */
interface MemorySource {
    fun observe(): Flow<MemoryRows>
    suspend fun extras(pattern: String): PatternExtras
    suspend fun hide(pattern: String)
    suspend fun show(pattern: String)
}

class ShahMemorySource(private val data: ShahData) : MemorySource {
    override fun observe(): Flow<MemoryRows> = combine(
        data.playerModel.observeModel(dueLimit = 0),
        data.memory.observeHidden(),
        data.playerModel.observeRecurrences(),
        data.reviews.observeCards(),
        data.reviews.observeLogs(),
        data.games.observeStudiedGames(),
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val games = values[5] as List<io.miro.shah.core.data.db.GameEntity>
        MemoryRows(
            model = values[0] as io.miro.shah.core.data.learning.PlayerModel,
            hidden = values[1] as Set<String>,
            events = values[2] as List<io.miro.shah.core.data.db.RecurrenceEventEntity>,
            cards = values[3] as List<io.miro.shah.core.data.db.ReviewCardEntity>,
            logs = values[4] as List<io.miro.shah.core.data.db.ReviewLogEntity>,
            games = games.associate { it.key to GameBrief(it.key, it.endTimeMs, PatternExtrasBuilder.opponentOf(it)) },
        )
    }.conflate()

    override suspend fun extras(pattern: String): PatternExtras {
        val games = data.games.observeStudiedGames().let { f -> f.first() }
        val keys = games.mapTo(HashSet()) { it.key }
        val analyses = data.db.analyses().all().filter { it.gameKey in keys }
        val moves = data.db.analyses().ownerMoves().filter { it.gameKey in keys }
        return PatternExtrasBuilder.build(pattern, games, analyses, moves)
    }

    override suspend fun hide(pattern: String) = data.memory.hide(pattern)
    override suspend fun show(pattern: String) = data.memory.show(pattern)
}

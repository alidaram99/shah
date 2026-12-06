package io.miro.shah.feature.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.db.RecurrenceEventEntity
import io.miro.shah.core.data.db.RecurrenceOutcome
import io.miro.shah.core.data.learning.MemoryRules
import io.miro.shah.core.designsystem.components.session.RepeatOutcome
import io.miro.shah.feature.memory.MemoryMapper
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/*
 * D1 "Did it repeat?" on the Review Summary (05-DID-IT-REPEAT). The data is what `LearningLoop` stored for this
 * game ("recurrence events"); this file only decides what the card says. Pure, tested.
 */

/** What the card needs for one game. */
data class RepeatRows(
    /** Verdicts for this game, one per pattern the coach was tracking when it ended. */
    val events: List<RecurrenceEventEntity>,
    /** Every verdict (for the "in a row" line and for "has the engine ever said avoided"). */
    val allEvents: List<RecurrenceEventEntity>,
    val hidden: Set<String>,
    /** Studied games whose analysis can show patterns ([MemoryRules.MIN_PATTERN_GAMES] needed). */
    val patternGames: Int,
    /** The coach is tracking at least one pattern (trained and not hidden). */
    val tracking: Boolean,
    /** The game is one the coach studies (his own, a studied time class). Others never get the card. */
    val studied: Boolean,
    /** Number of plies, if known (short-game note). */
    val plyCount: Int?,
)

sealed interface RepeatLoad {
    data object Loading : RepeatLoad
    data object Error : RepeatLoad
    data class Ready(val rows: RepeatRows) : RepeatLoad
}

/** One pattern's row on the card. */
data class RepeatRowUi(
    val pattern: String,
    val outcome: RepeatOutcome,
    /** Where to open the Moves tab (1-based ply); null = nothing to open. */
    val ply: Int?,
    val repeatedCount: Int,
    val avoidedCount: Int,
) {
    val tappable: Boolean get() = ply != null && outcome != RepeatOutcome.Untested
}

data class RepeatStreak(val pattern: String, val games: Int)

sealed interface RepeatCardUi {
    /** Nothing to show (no tracked patterns, hidden, not his game). */
    data object Absent : RepeatCardUi
    data object Loading : RepeatCardUi
    /** Waiting for this game's analysis. */
    data object Checking : RepeatCardUi
    data object Error : RepeatCardUi
    data class NeedMoreGames(val have: Int, val need: Int) : RepeatCardUi
    data class Ready(
        /** Repeated first, then avoided, then didn't come up (05 "Ordering"). */
        val rows: List<RepeatRowUi>,
        /** Rows beyond [VISIBLE_ROWS]: "Show all (n)". */
        val twoStateFallback: Boolean,
        val streak: RepeatStreak?,
        val anyRepeated: Boolean,
        /** Avoided something and repeated nothing: "A clean game for what we're working on." */
        val clean: Boolean,
        val tooShort: Boolean,
    ) : RepeatCardUi {
        val visible: List<RepeatRowUi> get() = rows.take(VISIBLE_ROWS)
        val more: Int get() = (rows.size - VISIBLE_ROWS).coerceAtLeast(0)
    }

    companion object {
        const val VISIBLE_ROWS = 3
        /** A game this short (10 moves each) is too short to judge. */
        const val SHORT_PLIES = 20
    }
}

object RepeatCardMapper {
    /** [analysing]: this game's analysis is queued or running (so its verdict may still come). */
    fun map(load: RepeatLoad, analysing: Boolean): RepeatCardUi = when (load) {
        RepeatLoad.Loading -> RepeatCardUi.Loading
        RepeatLoad.Error -> RepeatCardUi.Error
        is RepeatLoad.Ready -> map(load.rows, analysing)
    }

    fun map(r: RepeatRows, analysing: Boolean): RepeatCardUi {
        if (!r.studied) return RepeatCardUi.Absent
        val events = r.events.filter { it.patternKey !in r.hidden }
        if (events.isEmpty()) return when {
            r.events.isNotEmpty() -> RepeatCardUi.Absent // every verdict was for a hidden pattern
            analysing && r.tracking -> RepeatCardUi.Checking
            analysing -> RepeatCardUi.Absent
            r.patternGames in 1 until MemoryRules.MIN_PATTERN_GAMES -> RepeatCardUi.NeedMoreGames(r.patternGames, MemoryRules.MIN_PATTERN_GAMES)
            else -> RepeatCardUi.Absent
        }
        val rows = events.map { e ->
            RepeatRowUi(e.patternKey, MemoryMapper.markOf(e), e.ply, e.repeatedCount, e.avoidedCount)
        }.sortedWith(compareBy<RepeatRowUi> { rank(it.outcome) }.thenBy { it.pattern })
        val anyRepeated = rows.any { it.outcome == RepeatOutcome.Repeated || it.outcome == RepeatOutcome.Mixed }
        val avoidedAvailable = r.allEvents.any { it.outcome == RecurrenceOutcome.AVOIDED.name }
        val tooShort = r.plyCount != null && r.plyCount < RepeatCardUi.SHORT_PLIES && !anyRepeated
        return RepeatCardUi.Ready(
            rows = rows, twoStateFallback = !avoidedAvailable, streak = streak(events, r.allEvents.filter { it.patternKey !in r.hidden }),
            anyRepeated = anyRepeated, clean = !anyRepeated && rows.any { it.outcome == RepeatOutcome.Avoided } && avoidedAvailable,
            tooShort = tooShort,
        )
    }

    private fun rank(o: RepeatOutcome) = when (o) {
        RepeatOutcome.Repeated, RepeatOutcome.Mixed -> 0
        RepeatOutcome.Avoided -> 1
        RepeatOutcome.Untested -> 2
    }

    /** "3 games in a row without …": the longest run (≥ 2) of non-repeats ending at this game, over its non-repeated patterns. */
    internal fun streak(thisGame: List<RecurrenceEventEntity>, all: List<RecurrenceEventEntity>): RepeatStreak? {
        val end = thisGame.mapNotNull { it.gameEndMs }.maxOrNull() ?: return null
        return thisGame.filter { it.outcome != RecurrenceOutcome.REPEATED.name }.mapNotNull { e ->
            val run = all.filter { it.patternKey == e.patternKey && (it.gameEndMs ?: Long.MIN_VALUE) <= end }
                .sortedByDescending { it.gameEndMs ?: Long.MIN_VALUE }
            val n = run.takeWhile { it.outcome != RecurrenceOutcome.REPEATED.name }.size
            if (n >= 2) RepeatStreak(e.patternKey, n) else null
        }.maxByOrNull { it.games }
    }
}

/** Reads the verdicts for a game. `:core:data` in the app, a fake in tests. */
interface RepeatSource {
    fun observe(gameKey: String): Flow<RepeatRows>
}

class ShahRepeatSource(private val data: ShahData) : RepeatSource {
    override fun observe(gameKey: String): Flow<RepeatRows> = combine(
        data.playerModel.observeRecurrences(), data.memory.observeHidden(), data.playerModel.observeModel(dueLimit = 0),
        data.games.observeStudiedGames(),
    ) { all, hidden, model, studied ->
        val game = studied.firstOrNull { it.key == gameKey }
        RepeatRows(
            events = all.filter { it.gameKey == gameKey }, allEvents = all, hidden = hidden, patternGames = model.patternGames,
            tracking = model.all.any { it.trained && it.key !in hidden }, studied = game != null && game.myColor != null,
            plyCount = game?.plies,
        )
    }
}

/** The state of the D1 card for one game; [retry] reloads after an error. */
@OptIn(ExperimentalCoroutinesApi::class)
class RepeatCardViewModel(gameKey: String, source: RepeatSource) : ViewModel() {
    private val refresh = MutableStateFlow(0)
    val load: StateFlow<RepeatLoad> = refresh.flatMapLatest {
        flow<RepeatLoad> {
            emit(RepeatLoad.Loading)
            emitAll(source.observe(gameKey).map { RepeatLoad.Ready(it) })
        }.catch { emit(RepeatLoad.Error) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RepeatLoad.Loading)

    fun retry() { refresh.update { it + 1 } }

    companion object {
        fun factory(gameKey: String, data: ShahData): ViewModelProvider.Factory = viewModelFactory {
            initializer { RepeatCardViewModel(gameKey, ShahRepeatSource(data)) }
        }
    }
}

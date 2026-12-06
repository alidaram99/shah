package io.miro.shah.feature.puzzles

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Notation
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.db.PuzzleAttemptEntity
import io.miro.shah.core.data.db.PuzzleEntity
import io.miro.shah.core.data.profile.ProfileAggregates
import io.miro.shah.feature.today.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PuzzleFilter(val theme: String? = null, val minRating: Int = 400, val maxRating: Int = 1600,
    val puzzleIds: List<String> = emptyList(),
) {
    init { require(minRating in 0..maxRating) }
}

interface PuzzleTrainingRepository {
    suspend fun themes(): List<String>
    suspend fun load(filter: PuzzleFilter, limit: Int): List<PuzzleEntity>
    suspend fun attempts(): List<PuzzleAttemptEntity>
    suspend fun baseRating(): Int? = null
    suspend fun record(puzzle: PuzzleEntity, theme: String?, solved: Boolean, hintUsed: Boolean, elapsedMs: Long)
}

enum class PuzzlePhase { LOADING, EMPTY, ERROR, PLAY, REPLY, WRONG, SAVING, SAVE_ERROR, RESULT, SUMMARY }

data class PuzzleUi(
    val filter: PuzzleFilter,
    val themes: List<String> = emptyList(),
    val phase: PuzzlePhase = PuzzlePhase.LOADING,
    val puzzle: PuzzleEntity? = null,
    val side: Side = Side.WHITE,
    val board: BoardUi = BoardUi(Position.START.fen),
    val index: Int = 0,
    val total: Int = 0,
    val hintLevel: Int = 0,
    val usedHint: Boolean = false,
    val wrong: Boolean = false,
    val continued: Boolean = false,
    val revealed: Boolean = false,
    val solutionSan: List<String> = emptyList(),
    val completed: Int = 0,
    val solved: Int = 0,
    val previousRating: Int = 800,
    val rating: Int = 800,
)

class PuzzleViewModel(
    private val repository: PuzzleTrainingRepository,
    initial: PuzzleFilter? = null,
    private val clock: TodayClock = TodayClock.System,
    private val replyDelayMs: Long = 240,
) : ViewModel() {
    val isThemedSet = initial != null
    private val mutable = MutableStateFlow(PuzzleUi(initial ?: PuzzleFilter()))
    val state = mutable.asStateFlow()
    private data class Line(val puzzle: PuzzleEntity, val positions: List<Position>, val moves: List<String>, val san: List<String>)
    private var puzzles = emptyList<Line>()
    private var attempts = emptyList<PuzzleAttemptEntity>()
    private var baseRating: Int? = null
    private var step = 0
    private var startedAt = 0L

    init { load(state.value.filter) }

    fun browse(filter: PuzzleFilter) {
        if (!isThemedSet && state.value.phase in browsePhases) load(filter)
    }

    fun retry() {
        when (state.value.phase) {
            PuzzlePhase.ERROR, PuzzlePhase.EMPTY -> load(state.value.filter)
            PuzzlePhase.SAVE_ERROR -> saveResult()
            else -> Unit
        }
    }

    private fun load(filter: PuzzleFilter) {
        mutable.value = PuzzleUi(filter, state.value.themes)
        viewModelScope.launch {
            try {
                val themes = repository.themes()
                attempts = repository.attempts()
                baseRating = repository.baseRating()
                val rating = estimate()
                puzzles = repository.load(filter, 5).mapNotNull(::validate)
                mutable.update { it.copy(themes = themes, total = puzzles.size, rating = rating, previousRating = rating) }
                if (puzzles.isEmpty()) mutable.update { it.copy(phase = PuzzlePhase.EMPTY) } else show(0)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { mutable.update { it.copy(phase = PuzzlePhase.ERROR) } }
        }
    }

    private fun validate(puzzle: PuzzleEntity): Line? = runCatching {
        val moves = puzzle.moves.split(' ').filter(String::isNotBlank)
        // The first ply belongs to the source game. The solver starts after it.
        require(moves.size >= 2)
        val positions = Notation.walk(Position.fromFen(puzzle.fen), moves)
        require(positions.size == moves.size)
        val start = positions.first()
        Line(puzzle, positions, moves.drop(1), requireNotNull(Notation.sanLine(start, moves.drop(1))))
    }.getOrNull()

    private fun show(index: Int) {
        val line = puzzles[index]
        step = 0
        startedAt = clock.now()
        mutable.update {
            it.copy(phase = PuzzlePhase.PLAY, puzzle = line.puzzle, side = line.positions[0].sideToMove,
                index = index, board = BoardUi(line.positions[0].fen, line.puzzle.moves.trimStart().substringBefore(' '), interactive = true),
                hintLevel = 0, usedHint = false, wrong = false, continued = false, revealed = false, solutionSan = emptyList())
        }
    }

    fun move(uci: String) {
        val s = state.value
        if (!s.board.interactive) return
        val line = puzzles[s.index]
        val before = line.positions[step]
        val move = Move.parse(uci) ?: return
        if (!before.isLegal(move.uci)) return
        if (move.uci != line.moves[step]) {
            mutable.value = s.copy(phase = PuzzlePhase.WRONG, wrong = true,
                board = BoardUi(before.play(move).fen, move.uci, BoardMotion.USER, s.board.version + 1,
                    badge = move.to to BadgeType.MISTAKE))
            viewModelScope.launch {
                delay(600)
                mutable.update { it.copy(board = s.board.copy(motion = BoardMotion.UNDO, version = it.board.version + 1)) }
            }
            return
        }
        step++
        mutable.value = s.copy(phase = PuzzlePhase.REPLY, hintLevel = 0,
            board = BoardUi(line.positions[step].fen, move.uci, BoardMotion.USER, s.board.version + 1))
        if (step == line.moves.size) {
            saveResult()
        } else viewModelScope.launch {
            delay(replyDelayMs)
            val reply = line.moves[step++]
            mutable.update { it.copy(phase = PuzzlePhase.PLAY, continued = true,
                board = BoardUi(line.positions[step].fen, reply, BoardMotion.OPPONENT, it.board.version + 1,
                    interactive = step < line.moves.size)) }
            if (step == line.moves.size) saveResult()
        }
    }

    fun hint() {
        val s = state.value
        if (!s.board.interactive || s.hintLevel >= 2) return
        val move = requireNotNull(Move.parse(puzzles[s.index].moves[step]))
        mutable.value = s.copy(phase = PuzzlePhase.PLAY, hintLevel = s.hintLevel + 1, usedHint = true,
            board = s.board.copy(hintSquare = move.from,
                arrows = if (s.hintLevel == 1) listOf(ArrowUi(move.from, move.to, ArrowType.BEST)) else emptyList()))
    }

    fun reveal() {
        val s = state.value
        if (!s.board.interactive) return
        val line = puzzles[s.index]
        val move = requireNotNull(Move.parse(line.moves[step]))
        mutable.value = s.copy(revealed = true, solutionSan = line.san,
            board = s.board.copy(interactive = false, arrows = listOf(ArrowUi(move.from, move.to, ArrowType.BEST))))
        saveResult()
    }

    private fun saveResult() {
        val s = state.value
        val line = puzzles[s.index]
        val solved = !s.wrong && !s.revealed
        val theme = s.filter.theme ?: line.puzzle.themes.split(' ').firstOrNull { it.isNotBlank() }
        mutable.value = s.copy(phase = PuzzlePhase.SAVING)
        viewModelScope.launch {
            try {
                repository.record(line.puzzle, theme, solved, s.usedHint, (clock.now() - startedAt).coerceAtLeast(0))
                attempts = attempts + PuzzleAttemptEntity(puzzleId = line.puzzle.id, theme = theme,
                    puzzleRating = line.puzzle.rating, solved = solved, hintUsed = s.usedHint, attemptedAt = clock.now())
                mutable.update { it.copy(phase = PuzzlePhase.RESULT, completed = it.completed + 1,
                    solved = it.solved + if (solved) 1 else 0, previousRating = s.rating,
                    rating = estimate()) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { mutable.update { it.copy(phase = PuzzlePhase.SAVE_ERROR) } }
        }
    }

    fun next() {
        val s = state.value
        if (s.phase != PuzzlePhase.RESULT) return
        if (s.index + 1 < s.total) show(s.index + 1) else finish()
    }

    fun finish() {
        if (state.value.phase == PuzzlePhase.RESULT) mutable.update { it.copy(phase = PuzzlePhase.SUMMARY) }
    }

    private fun estimate() = ProfileAggregates.puzzleRating(attempts.filterNot { it.solved && it.hintUsed }, baseRating)

    companion object {
        internal val browsePhases = setOf(PuzzlePhase.EMPTY, PuzzlePhase.ERROR, PuzzlePhase.PLAY, PuzzlePhase.RESULT, PuzzlePhase.SUMMARY)
        fun factory(data: ShahData, initial: PuzzleFilter? = null): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val repo = data.puzzles
                PuzzleViewModel(object : PuzzleTrainingRepository {
                    override suspend fun themes() = repo.themes()
                    override suspend fun load(filter: PuzzleFilter, limit: Int): List<PuzzleEntity> {
                        if (filter.puzzleIds.isNotEmpty()) {
                            return filter.puzzleIds.distinct().take(limit).mapNotNull { repo.get(it) }
                        }
                        return filter.theme?.let { repo.byTheme(it, filter.minRating, filter.maxRating, limit) }
                            ?: repo.byRating(filter.minRating, filter.maxRating, limit)
                    }
                    override suspend fun attempts() = repo.observeAttempts().first()
                    override suspend fun baseRating() =
                        data.profile.observeRatings("rapid").first().lastOrNull { it.rating != null }?.rating
                    override suspend fun record(puzzle: PuzzleEntity, theme: String?, solved: Boolean, hintUsed: Boolean, elapsedMs: Long) {
                        repo.recordAttempt(puzzle, theme, solved, hintUsed, elapsedMs)
                    }
                }, initial)
            }
        }
    }
}

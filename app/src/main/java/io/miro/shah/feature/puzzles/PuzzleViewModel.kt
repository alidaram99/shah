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
import io.miro.shah.core.engine.Engine
import io.miro.shah.feature.learn.EngineLessonLab
import io.miro.shah.feature.learn.ExploreUi
import io.miro.shah.feature.learn.LessonExplorer
import io.miro.shah.feature.learn.LessonLab
import io.miro.shah.core.data.db.KvEntity
import io.miro.shah.core.data.db.PuzzleAttemptEntity
import io.miro.shah.core.data.db.PuzzleEntity
import io.miro.shah.core.data.learning.NemesisState
import io.miro.shah.core.data.profile.ProfileAggregates
import io.miro.shah.feature.today.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class PuzzleMode { RATED, THEME, PERSONAL, SPRINT, SURVIVAL, DAILY }

data class PuzzleFilter(val theme: String? = null, val minRating: Int = 400, val maxRating: Int = 1600,
    val puzzleIds: List<String> = emptyList(),
) {
    init { require(minRating in 0..maxRating) }
}

data class PuzzlePosition(val puzzle: PuzzleEntity, val personal: PersonalPuzzle? = null)
data class PersonalPuzzle(val cardId: Long, val moment: TrainingMoment? = null)

interface PuzzleTrainingRepository {
    suspend fun themes(): List<String>
    suspend fun load(filter: PuzzleFilter, limit: Int): List<PuzzleEntity>
    suspend fun positions(filter: PuzzleFilter, limit: Int): List<PuzzlePosition> =
        load(filter, limit).map { PuzzlePosition(it) }
    suspend fun recordPersonal(position: PuzzlePosition, solved: Boolean, hintLevel: Int, elapsedMs: Long) =
        recordEvidence(position.puzzle, null, solved, hintLevel, elapsedMs, PuzzleMode.PERSONAL)
    suspend fun attempts(): List<PuzzleAttemptEntity>
    suspend fun deviations(): Map<String, Int> = emptyMap()
    suspend fun baseRating(): Int? = null
    suspend fun recordEvidence(puzzle: PuzzleEntity, theme: String?, solved: Boolean, hintLevel: Int, elapsedMs: Long, mode: PuzzleMode) =
        record(puzzle, theme, solved, hintLevel > 0, elapsedMs)
    suspend fun record(puzzle: PuzzleEntity, theme: String?, solved: Boolean, hintUsed: Boolean, elapsedMs: Long)
    /** Records a clean puzzle solve against active Nemeses (default no-op for backward-compatible test fakes). */
    suspend fun recordNemesisPuzzleSolved(themes: Collection<String>, puzzleId: String): List<NemesisState> = emptyList()
    /** Loads persisted personal best for SPRINT/SURVIVAL (default 0 for backward-compatible test fakes). */
    suspend fun personalBest(mode: PuzzleMode): Int = 0
    /** Persists a new personal best for SPRINT/SURVIVAL (default no-op for backward-compatible test fakes). */
    suspend fun savePersonalBest(mode: PuzzleMode, score: Int) {}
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
    val completed: Int = 0,
    val solved: Int = 0,
    val previousRating: Int = 800,
    val rating: Int = 800,
    val exploration: ExploreUi? = null,
    val personal: PersonalPuzzle? = null,
    val secondsLeft: Int? = null,
    val misses: Int = 0,
    val ended: Boolean = false,
    /** Solved by a checkmate other than the stored move. */
    val alternativeMate: Boolean = false,
    /** Active Nemeses matched when the current puzzle was solved cleanly. */
    val nemesisUpdated: List<NemesisState> = emptyList(),
    /** Personal best for SPRINT / SURVIVAL (ghost target during run; updated score once beaten). */
    val personalBest: Int = 0,
    /** Personal best score prior to beating it in the current run. */
    val previousPersonalBest: Int = 0,
    /** True when the current SPRINT / SURVIVAL run finished with a score beating the previous personal best. */
    val isNewPersonalBest: Boolean = false,
)

class PuzzleViewModel(
    private val repository: PuzzleTrainingRepository,
    initial: PuzzleFilter? = null,
    private val clock: TodayClock = TodayClock.System,
    private val replyDelayMs: Long = 240,
    lab: LessonLab? = null,
    val mode: PuzzleMode = PuzzleMode.RATED,
) : ViewModel() {
    val isThemedSet = initial != null
    private val mutable = MutableStateFlow(PuzzleUi(initial ?: PuzzleFilter()))
    val state = mutable.asStateFlow()
    private data class Line(val source: PuzzlePosition, val positions: List<Position>, val moves: List<String>) {
        val puzzle get() = source.puzzle
    }
    private var puzzles = emptyList<Line>()
    private var attempts = emptyList<PuzzleAttemptEntity>()
    private var baseRating: Int? = null
    private var step = 0
    private var startedAt = 0L
    private var deviations = emptyMap<String, Int>()
    private var solveNode = 0
    private var deepestHint = 0
    private var batchIsExplicit = false
    private var deadline: Long? = null
    private var ticker: kotlinx.coroutines.Job? = null
    private var runBaselineBest: Int = 0
    private var lastPersistedBest: Int = 0
    private val explorer = LessonExplorer(
        viewModelScope, lab, { state.value.exploration },
        { x -> mutable.update { it.copy(exploration = x) } },
        { state.value.side },
        { p -> state.value.let { it.phase == PuzzlePhase.PLAY && it.board.fen == p.fen } },
        replyDelayMs,
    )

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

    private fun load(filter: PuzzleFilter, more: Boolean = false) {
        explorer.close()
        val prior = state.value
        mutable.value = PuzzleUi(filter, prior.themes,
            completed = if (more) prior.completed else 0, solved = if (more) prior.solved else 0,
            misses = prior.misses, secondsLeft = prior.secondsLeft, ended = prior.ended,
            personalBest = if (more) prior.personalBest else 0,
            previousPersonalBest = if (more) prior.previousPersonalBest else 0,
            isNewPersonalBest = if (more) prior.isNewPersonalBest else false)
        viewModelScope.launch {
            try {
                val themes = repository.themes()
                attempts = repository.attempts()
                baseRating = repository.baseRating()
                deviations = repository.deviations()
                if (!more && mode in setOf(PuzzleMode.SPRINT, PuzzleMode.SURVIVAL)) {
                    val storedBest = repository.personalBest(mode)
                    runBaselineBest = PuzzleHubStats.effectivePersonalBest(storedBest, attempts, mode)
                    lastPersistedBest = runBaselineBest
                }
                val rating = estimate()
                // Themes are matched to the player's level too; a theme with nothing there opens up to the full range.
                val selected = if (mode != PuzzleMode.DAILY && filter.puzzleIds.isEmpty() &&
                    filter.minRating == 400 && filter.maxRating == 1600) {
                    filter.copy(minRating = (rating - 200).coerceIn(400, 1400),
                        maxRating = (rating + 200).coerceIn(600, 1600))
                } else filter
                batchIsExplicit = filter.puzzleIds.isNotEmpty()
                puzzles = repository.positions(selected, 12).mapNotNull(::validate)
                    .ifEmpty { if (selected == filter) emptyList() else repository.positions(filter, 12).mapNotNull(::validate) }
                mutable.update {
                    it.copy(
                        themes = themes,
                        total = puzzles.size,
                        rating = rating,
                        previousRating = rating,
                        personalBest = if (more) it.personalBest else runBaselineBest,
                        previousPersonalBest = if (more) it.previousPersonalBest else runBaselineBest,
                    )
                }
                if (puzzles.isEmpty()) mutable.update { it.copy(phase = PuzzlePhase.EMPTY) } else show(0)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { mutable.update { it.copy(phase = PuzzlePhase.ERROR) } }
        }
    }

    private fun validate(source: PuzzlePosition): Line? = runCatching {
        val puzzle = source.puzzle
        val moves = puzzle.moves.split(' ').filter(String::isNotBlank)
        val original = source.personal?.moment != null
        val start = Position.fromFen(puzzle.fen)
        val positions = Notation.walk(start, moves)
        require(positions.size == moves.size && moves.size >= if (original) 1 else 2)
        if (original) Line(source, listOf(start) + positions, moves)
        else Line(source, positions, moves.drop(1))
    }.getOrNull()

    private fun startSprint() {
        if (mode != PuzzleMode.SPRINT || deadline != null) return
        deadline = clock.now() + 180_000
        mutable.update { it.copy(secondsLeft = 180) }
        ticker = viewModelScope.launch {
            while (true) {
                delay(250)
                val remaining = ((requireNotNull(deadline) - clock.now() + 999) / 1000).coerceAtLeast(0).toInt()
                mutable.update { it.copy(secondsLeft = remaining, ended = it.ended || remaining == 0) }
                if (remaining == 0) {
                    persistPersonalBestIfBeaten(state.value.solved)
                    break
                }
            }
        }
    }

    fun restart() {
        if (state.value.phase in setOf(PuzzlePhase.LOADING, PuzzlePhase.REPLY, PuzzlePhase.SAVING, PuzzlePhase.SAVE_ERROR)) return
        ticker?.cancel()
        deadline = null
        lastPersistedBest = runBaselineBest
        mutable.update { it.copy(ended = false, misses = 0, secondsLeft = null, isNewPersonalBest = false) }
        load(state.value.filter)
    }

    private fun show(index: Int) {
        startSprint()
        val line = puzzles[index]
        step = 0
        explorer.close()
        solveNode = 0
        deepestHint = 0
        startedAt = clock.now()
        mutable.update {
            it.copy(phase = PuzzlePhase.PLAY, puzzle = line.puzzle, side = line.positions[0].sideToMove,
                index = index, personal = line.source.personal, board = BoardUi(line.positions[0].fen,
                    line.puzzle.moves.substringBefore(' ').takeIf { line.source.personal?.moment == null }, interactive = true),
                hintLevel = 0, usedHint = false, wrong = false, continued = false, revealed = false, alternativeMate = false, nemesisUpdated = emptyList())
        }
        explorer.open(line.positions.first().fen)
    }

    fun move(uci: String) {
        val s = state.value
        if (s.phase in setOf(PuzzlePhase.LOADING, PuzzlePhase.EMPTY, PuzzlePhase.ERROR, PuzzlePhase.SUMMARY, PuzzlePhase.REPLY)) return
        val x = s.exploration ?: return
        val pos = Position.fromFen(x.fen)
        val move = io.miro.shah.core.chess.Move.parse(uci)?.takeIf { pos.isLegal(it) } ?: return
        if (s.ended || s.phase != PuzzlePhase.PLAY || x.model.currentId != solveNode) {
            if (s.phase == PuzzlePhase.PLAY && x.model.currentId == solveNode) {
                mutable.update { it.copy(phase = PuzzlePhase.WRONG) }
            }
            explorer.play(uci)
            return
        }
        val line = puzzles[s.index]
        val after = pos.play(move)
        // The Lichess rule: any move that mates solves the puzzle, whatever the stored line says.
        val mate = uci != line.moves[step] && after.isCheckmate
        val alternative = step == 0 && uci != line.moves.first() && line.source.personal?.moment?.solutions?.contains(uci) == true
        // Either way the stored line was left, so the puzzle ends on the move played.
        val offLine = mate || alternative
        if (uci != line.moves[step] && !offLine) {
            mutable.update { it.copy(phase = PuzzlePhase.WRONG, wrong = true) }
            explorer.play(uci, engineReply = true)
            return
        }
        step++
        mutable.value = s.copy(phase = PuzzlePhase.REPLY, hintLevel = 0, alternativeMate = mate,
            board = BoardUi(if (offLine) after.fen else line.positions[step].fen, uci, BoardMotion.USER, s.board.version + 1))
        val solution = if (offLine) listOf(uci) else line.moves.drop(step - 1)
        val context = line.source.personal?.moment?.takeIf { it.fen == pos.fen }?.practiceMove(
            uci, io.miro.shah.core.coach.coachmode.Verdict.BEST,
        ) ?: io.miro.shah.core.coach.coachmode.MoveContext(pos.fen, uci,
            io.miro.shah.core.coach.coachmode.Verdict.BEST.takeIf { after.isCheckmate },
            you = s.side, continuation = solution)
        explorer.play(uci, engineReply = false, context = context)
        solveNode = requireNotNull(state.value.exploration).model.currentId
        if (offLine || step == line.moves.size) {
            saveResult()
        } else viewModelScope.launch {
            delay(replyDelayMs)
            val reply = line.moves[step++]
            explorer.play(reply, engineReply = false, byEngine = true)
            solveNode = requireNotNull(state.value.exploration).model.currentId
            mutable.update { it.copy(phase = PuzzlePhase.PLAY, continued = true,
                board = BoardUi(line.positions[step].fen, reply, BoardMotion.OPPONENT, it.board.version + 1,
                    interactive = step < line.moves.size)) }
            explorer.redraw()
            if (step == line.moves.size) saveResult()
        }
    }

    fun selectBranch(id: Int) {
        val s = state.value
        if (s.phase == PuzzlePhase.REPLY) return
        if (s.phase == PuzzlePhase.PLAY && id != solveNode) mutable.update { it.copy(phase = PuzzlePhase.WRONG) }
        explorer.selectNode(id)
    }

    fun backToPuzzle() {
        if (state.value.phase == PuzzlePhase.REPLY) return
        mutable.update { if (it.phase == PuzzlePhase.WRONG) it.copy(phase = PuzzlePhase.PLAY) else it }
        explorer.selectNode(solveNode)
    }

    fun toggleEngineReply() = explorer.toggleAutoReply()

    fun skipChallengePosition() {
        if (mode !in setOf(PuzzleMode.SPRINT, PuzzleMode.SURVIVAL)) return
        backToPuzzle()
        reveal()
    }

    fun hint() {
        val s = state.value
        if (s.ended || s.phase != PuzzlePhase.PLAY || !s.board.interactive || s.hintLevel >= 2) return
        val move = requireNotNull(Move.parse(puzzles[s.index].moves[step]))
        deepestHint = maxOf(deepestHint, s.hintLevel + 1)
        mutable.value = s.copy(phase = PuzzlePhase.PLAY, hintLevel = s.hintLevel + 1, usedHint = true,
            board = s.board.copy(hintSquare = move.from,
                arrows = if (s.hintLevel == 1) listOf(ArrowUi(move.from, move.to, ArrowType.BEST)) else emptyList()))
    }

    fun reveal() {
        val s = state.value
        if (s.ended || s.phase != PuzzlePhase.PLAY || !s.board.interactive) return
        val line = puzzles[s.index]
        deepestHint = 3
        mutable.value = s.copy(revealed = true, usedHint = true,
            board = s.board.copy(interactive = false))
        for (i in step until line.moves.size) explorer.play(line.moves[i], engineReply = false, byEngine = i % 2 == 1)
        explorer.selectNode(solveNode)
        saveResult()
    }

    private fun saveResult() {
        val s = state.value
        val line = puzzles[s.index]
        val solved = !s.wrong && !s.revealed && !s.ended
        val theme = s.filter.theme ?: line.puzzle.themes.split(' ').firstOrNull { it.isNotBlank() }
        mutable.value = s.copy(phase = PuzzlePhase.SAVING)
        viewModelScope.launch {
            try {
                val elapsed = (clock.now() - startedAt).coerceAtLeast(0)
                if (line.source.personal != null) repository.recordPersonal(line.source, solved, deepestHint, elapsed)
                else repository.recordEvidence(line.puzzle, theme, solved, deepestHint, elapsed, mode)
                val nemesisUpdated = if (solved) {
                    val allThemes = (line.puzzle.themes.split(Regex("[\\s,]+")) + listOfNotNull(s.filter.theme))
                        .map(String::trim)
                        .filter(String::isNotEmpty)
                        .distinct()
                    if (allThemes.isNotEmpty()) {
                        try {
                            repository.recordNemesisPuzzleSolved(allThemes, line.puzzle.id)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            emptyList()
                        }
                    } else emptyList()
                } else emptyList()
                deviations = deviations + (line.puzzle.id to line.puzzle.ratingDeviation)
                attempts = attempts + PuzzleAttemptEntity(puzzleId = line.puzzle.id, theme = theme,
                    puzzleRating = line.puzzle.rating, solved = solved, hintUsed = s.usedHint, attemptedAt = clock.now(), mode = mode.name, hintLevel = deepestHint)
                val misses = s.misses + if (solved && !s.usedHint) 0 else 1
                val newSolved = s.solved + if (solved && !s.usedHint) 1 else 0
                val endedNow = state.value.ended || (mode in setOf(PuzzleMode.SPRINT, PuzzleMode.SURVIVAL) && misses >= 3)
                mutable.update { it.copy(phase = PuzzlePhase.RESULT, completed = it.completed + 1, misses = misses,
                    ended = endedNow,
                    solved = newSolved, previousRating = s.rating,
                    rating = estimate(), nemesisUpdated = nemesisUpdated) }
                if (endedNow) persistPersonalBestIfBeaten(newSolved)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { mutable.update { it.copy(phase = PuzzlePhase.SAVE_ERROR) } }
        }
    }

    fun next() {
        val s = state.value
        if (s.phase != PuzzlePhase.RESULT || s.ended) return
        if (mode == PuzzleMode.DAILY) { finish(); return }
        if (s.index + 1 < s.total) show(s.index + 1)
        else load(if (batchIsExplicit) s.filter.copy(puzzleIds = emptyList()) else s.filter, more = true)
    }

    fun finish() {
        val s = state.value
        if (s.phase == PuzzlePhase.RESULT || (s.ended && s.phase in setOf(PuzzlePhase.PLAY, PuzzlePhase.WRONG))) {
            mutable.update { it.copy(phase = PuzzlePhase.SUMMARY) }
            viewModelScope.launch { persistPersonalBestIfBeaten(s.solved) }
        }
    }

    private suspend fun persistPersonalBestIfBeaten(runSolved: Int) {
        if (mode !in setOf(PuzzleMode.SPRINT, PuzzleMode.SURVIVAL)) return
        val update = PuzzleHubStats.evaluatePersonalBest(lastPersistedBest, runSolved)
        if (!update.isNewPersonalBest) return
        lastPersistedBest = update.newBest
        mutable.update {
            it.copy(
                personalBest = update.newBest,
                previousPersonalBest = runBaselineBest,
                isNewPersonalBest = true,
            )
        }
        try {
            repository.savePersonalBest(mode, update.newBest)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Keep in-memory personal best state; never fail run completion on KV write error.
        }
    }

    private fun estimate() = ProfileAggregates.puzzleRating(attempts, baseRating) { deviations[it] }

    companion object {
        internal val browsePhases = setOf(PuzzlePhase.EMPTY, PuzzlePhase.ERROR, PuzzlePhase.PLAY, PuzzlePhase.RESULT, PuzzlePhase.SUMMARY)
        fun factory(data: ShahData, initial: PuzzleFilter? = null, engine: Engine? = null, mode: PuzzleMode = PuzzleMode.RATED): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val repo = data.puzzles
                val personal = if (mode == PuzzleMode.PERSONAL) PersonalPuzzleQueue(data) else null
                PuzzleViewModel(object : PuzzleTrainingRepository {
                    override suspend fun positions(filter: PuzzleFilter, limit: Int): List<PuzzlePosition> =
                        personal?.load(limit) ?: super.positions(filter, limit)
                    override suspend fun recordPersonal(position: PuzzlePosition, solved: Boolean, hintLevel: Int, elapsedMs: Long) {
                        requireNotNull(personal).record(position, solved, hintLevel, elapsedMs)
                    }
                    override suspend fun themes() = repo.themes()
                    override suspend fun load(filter: PuzzleFilter, limit: Int): List<PuzzleEntity> {
                        if (mode == PuzzleMode.DAILY) {
                            return listOfNotNull(repo.daily(java.time.LocalDate.now().toEpochDay()))
                        }
                        if (filter.puzzleIds.isNotEmpty()) {
                            return filter.puzzleIds.distinct().mapNotNull { repo.get(it) }
                        }
                        return repo.training(filter.theme, filter.minRating, filter.maxRating,
                            filter.minRating + (filter.maxRating - filter.minRating) / 2, limit)
                    }
                    override suspend fun deviations() = repo.attemptedDeviations()
                    override suspend fun attempts() = repo.observeAttempts().first()
                    override suspend fun baseRating() =
                        data.profile.observeRatings("rapid").first().lastOrNull { it.rating != null }?.rating
                    override suspend fun recordEvidence(puzzle: PuzzleEntity, theme: String?, solved: Boolean, hintLevel: Int, elapsedMs: Long, mode: PuzzleMode) {
                        repo.recordAttempt(puzzle, theme, solved, hintLevel > 0, elapsedMs, mode.name, hintLevel)
                    }
                    override suspend fun record(puzzle: PuzzleEntity, theme: String?, solved: Boolean, hintUsed: Boolean, elapsedMs: Long) {
                        repo.recordAttempt(puzzle, theme, solved, hintUsed, elapsedMs)
                    }
                    override suspend fun recordNemesisPuzzleSolved(themes: Collection<String>, puzzleId: String): List<NemesisState> =
                        data.nemeses.recordPuzzleSolved(themes, puzzleId)
                    override suspend fun personalBest(mode: PuzzleMode): Int {
                        val key = PuzzleHubStats.kvKeyForMode(mode) ?: return 0
                        return data.db.sync().get(key)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
                    }
                    override suspend fun savePersonalBest(mode: PuzzleMode, score: Int) {
                        val key = PuzzleHubStats.kvKeyForMode(mode) ?: return
                        data.db.sync().put(KvEntity(key, score.coerceAtLeast(0).toString()))
                    }
                }, initial, lab = engine?.let { EngineLessonLab(it) }, mode = mode)
            }
        }
    }
}

package io.miro.shah.feature.practice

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
import io.miro.shah.core.data.db.CardKind
import io.miro.shah.core.data.db.PuzzleEntity
import io.miro.shah.core.data.db.Rating
import io.miro.shah.core.data.db.ReviewCardEntity
import io.miro.shah.core.data.db.ReviewLogEntity
import io.miro.shah.core.data.learning.LearningDay
import io.miro.shah.core.data.learning.ScheduleResult
import io.miro.shah.core.engine.Engine
import io.miro.shah.feature.learn.CourseRepository
import io.miro.shah.feature.learn.CourseRules
import io.miro.shah.feature.learn.StepType
import io.miro.shah.feature.today.ArrowType
import io.miro.shah.feature.today.ArrowUi
import io.miro.shah.feature.today.BadgeType
import io.miro.shah.feature.today.BoardMotion
import io.miro.shah.feature.today.BoardUi
import io.miro.shah.feature.today.EngineMoveJudge
import io.miro.shah.feature.today.MomentKey
import io.miro.shah.feature.today.MomentTrainerViewModel
import io.miro.shah.feature.today.MoveJudge
import io.miro.shah.feature.today.ShahTrainingRepository
import io.miro.shah.feature.today.TrainingMoment
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/*
 * «راجع مواضعك»: spaced review of his positions (FSRS), outside any daily plan. The due positions come one after
 * another for as long as he wants; when none is due he can always "review ahead" (the soonest ones first). FSRS
 * decides *when* a position comes back (spacing); nothing decides how many he may do.
 */

/** What was there "last time" for a review position. */
enum class LastTime { FOUND, FOUND_HINT, MISSED }

/**
 * One review position, from any card kind: a MOMENT (his game, judged like the moment trainer: the stored answers, or
 * any move the engine finds as good), a PUZZLE (the Lichess line) or a PATTERN (a fresh themed puzzle for that pattern).
 */
data class ReviewTask(
    val card: ReviewCardEntity,
    val fen: String,
    val mySide: Side,
    /** Moments: accepted first moves. Puzzles: the solver's moves and the replies, from [fen]. */
    val solutions: List<String>,
    val line: List<String>,
    val isPuzzle: Boolean,
    val opponent: String? = null,
    val theme: String? = null,
    val lastTime: LastTime? = null,
    /** The puzzle shown for a PATTERN card. */
    val puzzleId: String? = null,
) {
    val best: String? get() = if (isPuzzle) line.firstOrNull() else solutions.firstOrNull()
}

enum class CardReviewPhase {
    LOADING, SOLVING, CHECKING, FOUND, MISSED, SAVING, SAVE_ERROR,
    /** Nothing is due right now: "review ahead" is offered. */
    CAUGHT_UP,
    /** He has no review positions at all yet. */
    EMPTY,
    ERROR,
}

/** The undo snackbar of the last rating. */
data class RatedSnack(val rating: Rating, val days: Int)

data class CardReviewUi(
    val phase: CardReviewPhase = CardReviewPhase.LOADING,
    /** Positions answered in this visit (shown as "Position n", never against a total). */
    val count: Int = 0,
    /** Reviewing positions that are not due yet ("review ahead"). */
    val ahead: Boolean = false,
    val task: ReviewTask? = null,
    val board: BoardUi = BoardUi(Position.START.fen),
    val hintLevel: Int = 0,
    val usedHint: Boolean = false,
    val continued: Boolean = false,
    /** Live intervals (days) per grade from the scheduler, for the rating bar. */
    val intervals: Map<Rating, Int> = emptyMap(),
    val wrongSan: String? = null,
    val answerSan: String? = null,
    val foundSan: String? = null,
    val revealed: Boolean = false,
    val misTapAvailable: Boolean = false,
    val checkError: Boolean = false,
    val snack: RatedSnack? = null,
    /** CAUGHT_UP: when the next position is due (ms), if any. */
    val nextDue: Long? = null,
    /** CAUGHT_UP: positions that could be reviewed ahead right now. */
    val canReviewAhead: Boolean = false,
) {
    val hintUsed: Boolean get() = usedHint || hintLevel > 0
}

/** A lesson step as a review position: [line] is the solution from [fen]; [accepted] the other right first moves. */
data class LessonPosition(val fen: String, val side: Side, val line: List<String>, val accepted: List<String>)

/** What the review needs from `:core:data` (fakes in JVM tests). */
interface CardReviewPort {
    val zone: ZoneId
    fun now(): Long
    suspend fun card(id: Long): ReviewCardEntity?
    suspend fun preview(cardId: Long): Map<Rating, Int>
    suspend fun review(cardId: Long, rating: Rating): ScheduleResult
    suspend fun undo(previous: ReviewCardEntity, result: ScheduleResult)
    suspend fun lastTime(card: ReviewCardEntity): LastTime?
    suspend fun moment(key: MomentKey): TrainingMoment?
    suspend fun puzzle(id: String): PuzzleEntity?
    /** The find-the-move step of a LESSON card (`<lesson>/<step>`), or null when the content no longer has it. */
    suspend fun lesson(ref: String): LessonPosition? = null
    /** A themed puzzle for a PATTERN card (its pattern's puzzle theme), never solved, at his level. */
    suspend fun puzzleForPattern(pattern: String, exclude: Set<String>): PuzzleEntity?
    /** Due positions (by the end of the learning day) not in [exclude], most overdue first; [batch] per fetch. */
    suspend fun due(exclude: Set<Long>, batch: Int): List<ReviewCardEntity>
    /** Positions not due yet, not in [exclude], soonest first ("review ahead"). */
    suspend fun ahead(exclude: Set<Long>, batch: Int): List<ReviewCardEntity>
    /** The earliest due date among positions not due yet. */
    suspend fun nextDue(): Long?
    suspend fun hasCards(): Boolean
}

class CardReviewViewModel(
    private val port: CardReviewPort,
    private val judge: MoveJudge?,
    private val undoDelayMs: Long = 600,
    private val replyDelayMs: Long = 240,
    private val snackMs: Long = 8_000,
) : ViewModel() {
    private val _state = MutableStateFlow(CardReviewUi())
    val state: StateFlow<CardReviewUi> = _state.asStateFlow()

    /** Cards answered (or left out) in this visit: never served twice in one visit. */
    private val done = LinkedHashSet<Long>()
    private var queue = ArrayDeque<Long>()
    private var step = 0
    private var misTapUsed = false
    private var autoAgain: Pair<ReviewCardEntity, ScheduleResult>? = null
    private data class Rated(val before: ReviewCardEntity, val result: ScheduleResult, val task: ReviewTask, val hintUsed: Boolean,
        val otherMate: Pair<String, String>?, val foundSan: String?)
    private var lastRated: Rated? = null
    private var pendingRating: Rating? = null
    /** The position and move of a checkmate that was not the stored answer, so undoing a grade shows the move played. */
    private var otherMate: Pair<String, String>? = null
    private var snackJob: Job? = null
    private var judging: Job? = null

    init { start(ahead = false) }

    /** «راجع المزيد الآن»: positions that are not due yet, soonest first. Always possible when he has any. */
    fun reviewAhead() = start(ahead = true)

    fun retry() = start(_state.value.ahead)

    private fun start(ahead: Boolean) {
        viewModelScope.launch {
            _state.update { it.copy(phase = CardReviewPhase.LOADING, ahead = ahead, task = null) }
            queue = ArrayDeque()
            try { serveNext() } catch (e: CancellationException) { throw e } catch (_: Exception) {
                _state.update { it.copy(phase = CardReviewPhase.ERROR) }
            }
        }
    }

    private suspend fun refill(): Boolean {
        val ahead = _state.value.ahead
        val more = if (ahead) port.ahead(done, BATCH) else port.due(done, BATCH)
        queue.addAll(more.map { it.id }.filter { it !in done })
        return queue.isNotEmpty()
    }

    private suspend fun serveNext() {
        while (true) {
            if (queue.isEmpty() && !refill()) { caughtUp(); return }
            val id = queue.removeFirst()
            if (id in done) continue
            val task = runCatching { task(id) }.getOrNull()
            if (task == null) { done += id; continue } // its game was removed: left out without a grade
            show(task)
            return
        }
    }

    private suspend fun caughtUp() {
        val any = runCatching { port.hasCards() }.getOrDefault(false)
        if (!any) { _state.update { it.copy(phase = CardReviewPhase.EMPTY, task = null) }; return }
        val canAhead = runCatching { port.ahead(done, 1).isNotEmpty() }.getOrDefault(false)
        val next = runCatching { port.nextDue() }.getOrNull()
        _state.update { it.copy(phase = CardReviewPhase.CAUGHT_UP, task = null, nextDue = next, canReviewAhead = canAhead) }
    }

    private fun show(task: ReviewTask) {
        step = 0; misTapUsed = false; autoAgain = null; otherMate = null
        _state.update {
            it.copy(phase = CardReviewPhase.SOLVING, task = task, hintLevel = 0, usedHint = false, continued = false,
                intervals = emptyMap(), wrongSan = null, answerSan = null, foundSan = null, revealed = false,
                misTapAvailable = false, checkError = false,
                board = BoardUi(task.fen, lastMoveUci = null, version = it.board.version + 1, interactive = true))
        }
    }

    private suspend fun task(id: Long): ReviewTask? {
        val card = port.card(id) ?: return null
        if (card.suspended) return null
        val last = runCatching { port.lastTime(card) }.getOrNull()
        return when (card.kind) {
            CardKind.MOMENT.name -> {
                val m = port.moment(MomentKey(card.gameKey ?: return null, card.ply ?: return null)) ?: return null
                ReviewTask(card, m.fen, m.mySide, m.solutions, m.line, false, m.opponent, lastTime = last)
            }
            CardKind.PUZZLE.name -> port.puzzle(card.refKey)?.let { puzzleTask(card, it, last) }
            CardKind.PATTERN.name -> port.puzzleForPattern(card.refKey, emptySet())?.let { puzzleTask(card, it, last)?.copy(puzzleId = it.id) }
            CardKind.LESSON.name -> port.lesson(card.refKey)?.let { lessonTask(card, it, last) }
            else -> null
        }
    }

    /** A one-move lesson position is judged like a moment (listed moves, else the engine); a longer one like a puzzle. */
    private fun lessonTask(card: ReviewCardEntity, p: LessonPosition, last: LastTime?): ReviewTask? {
        val first = p.line.firstOrNull() ?: return null
        return if (p.line.size == 1) ReviewTask(card, p.fen, p.side, (listOf(first) + p.accepted).distinct(), p.line, false, lastTime = last)
        else ReviewTask(card, p.fen, p.side, listOf(first), p.line, true, lastTime = last)
    }

    private fun puzzleTask(card: ReviewCardEntity, p: PuzzleEntity, last: LastTime?): ReviewTask? {
        val moves = p.moves.split(' ').filter { it.isNotBlank() }
        if (moves.size < 2) return null
        val positions = Notation.walk(Position.fromFen(p.fen), moves)
        if (positions.size != moves.size) return null
        // The first ply is the opponent's move from the source game; the solver starts after it.
        val start = positions.first()
        return ReviewTask(card, start.fen, start.sideToMove, listOf(moves[1]), moves.drop(1), true,
            theme = p.themes.split(' ').firstOrNull { it.isNotBlank() }, lastTime = last)
    }

    private fun position(): Position? {
        val t = _state.value.task ?: return null
        var p = Position.fromFen(t.fen)
        if (t.isPuzzle) for (i in 0 until step) p = p.play(t.line[i])
        return p
    }

    /** The board's move callback. */
    fun onMove(uci: String) {
        val s = _state.value
        val t = s.task ?: return
        if (s.phase != CardReviewPhase.SOLVING || !s.board.interactive) return
        val pos = position() ?: return
        if (!pos.isLegal(uci)) return
        val san = pos.uciToSan(uci)
        val after = pos.play(uci)
        val first = !t.isPuzzle || step == 0
        _state.update { it.copy(board = BoardUi(after.fen, uci, BoardMotion.USER, it.board.version + 1), checkError = false,
            foundSan = if (first) san else it.foundSan) }
        // A move that mates is never wrong, whatever the stored answer is.
        val mate = after.isCheckmate && uci != (if (t.isPuzzle) t.line[step] else t.best)
        if (mate) otherMate = after.fen to uci
        if (t.isPuzzle) {
            if (mate) { found(); return }
            if (uci != t.line[step]) { missed(san, wrongMove = uci, before = pos); return }
            step++
            if (step >= t.line.size) { found(); return }
            viewModelScope.launch {
                delay(replyDelayMs)
                val reply = t.line[step++]
                val next = after.play(reply)
                _state.update { it.copy(board = BoardUi(next.fen, reply, BoardMotion.OPPONENT, it.board.version + 1, interactive = step < t.line.size),
                    usedHint = it.hintUsed, hintLevel = 0, continued = true) }
                if (step >= t.line.size) found()
            }
            return
        }
        if (uci in t.solutions || mate) { found(); return }
        val j = judge
        if (j == null) { missed(san, uci, pos); return }
        _state.update { it.copy(phase = CardReviewPhase.CHECKING) }
        judging = viewModelScope.launch {
            val verdict = try { j.judge(t.fen, uci) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            when {
                verdict == null -> _state.update { it.copy(phase = CardReviewPhase.SOLVING, checkError = true,
                    board = BoardUi(t.fen, motion = BoardMotion.UNDO, version = it.board.version + 1, interactive = true)) }
                verdict.loss <= MomentTrainerViewModel.SUCCESS_LOSS -> found()
                else -> missed(san, uci, pos)
            }
        }
    }

    fun hint() {
        val s = _state.value
        val t = s.task ?: return
        if (s.phase != CardReviewPhase.SOLVING || s.hintLevel >= 2) return
        val move = Move.parse((if (t.isPuzzle) t.line.getOrNull(step) else t.best) ?: return) ?: return
        val level = s.hintLevel + 1
        _state.update {
            it.copy(hintLevel = level, board = it.board.copy(hintSquare = move.from,
                arrows = if (level >= 2) listOf(ArrowUi(move.from, move.to, ArrowType.BEST)) else emptyList()))
        }
    }

    /** «أرني الحل»: Again is recorded. */
    fun reveal() {
        val s = _state.value
        val t = s.task ?: return
        if (s.phase != CardReviewPhase.SOLVING) return
        val pos = position() ?: return
        val best = (if (t.isPuzzle) t.line.getOrNull(step) else t.best) ?: return
        _state.update {
            it.copy(revealed = true, answerSan = pos.uciToSan(best),
                board = BoardUi(pos.play(best).fen, best, BoardMotion.OPPONENT, it.board.version + 1,
                    arrows = listOfNotNull(Move.parse(best)?.let { m -> ArrowUi(m.from, m.to, ArrowType.BEST) })))
        }
        recordAgain(misTap = false)
    }

    private fun found() {
        val t = _state.value.task ?: return
        viewModelScope.launch {
            val intervals = runCatching { port.preview(t.card.id) }.getOrDefault(emptyMap())
            _state.update {
                it.copy(phase = CardReviewPhase.FOUND, intervals = intervals, board = it.board.copy(interactive = false, hintSquare = null, arrows = emptyList(),
                    badge = it.board.lastMoveUci?.let(Move::parse)?.let { m -> m.to to BadgeType.BEST }))
            }
        }
    }

    private fun missed(san: String, wrongMove: String, before: Position) {
        val t = _state.value.task ?: return
        val best = (if (t.isPuzzle) t.line.getOrNull(step) else t.best)
        _state.update {
            it.copy(wrongSan = san, answerSan = best?.let(before::uciToSan),
                board = it.board.copy(badge = Move.parse(wrongMove)?.let { m -> m.to to BadgeType.MISTAKE }))
        }
        recordAgain(misTap = !misTapUsed && step == 0)
        viewModelScope.launch {
            delay(undoDelayMs)
            _state.update { s ->
                if (s.task?.card?.id != t.card.id || s.phase != CardReviewPhase.MISSED) s
                else s.copy(board = BoardUi(before.fen, motion = BoardMotion.UNDO, version = s.board.version + 1,
                    arrows = listOfNotNull(best?.let(Move::parse)?.let { m -> ArrowUi(m.from, m.to, ArrowType.BEST) })))
            }
        }
    }

    /** A miss answers Again by itself. */
    private fun recordAgain(misTap: Boolean) {
        val t = _state.value.task ?: return
        _state.update { it.copy(phase = CardReviewPhase.MISSED, misTapAvailable = misTap) }
        viewModelScope.launch {
            try {
                val before = port.card(t.card.id) ?: t.card
                val r = port.review(t.card.id, Rating.AGAIN)
                autoAgain = before to r
                pendingRating = null
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                pendingRating = Rating.AGAIN
                _state.update { it.copy(phase = CardReviewPhase.SAVE_ERROR) }
            }
        }
    }

    /** «كانت ضغطة خاطئة»: once per position, only after a wrong first move. Undoes the Again; he plays again. */
    fun misTap() {
        val s = _state.value
        val t = s.task ?: return
        if (s.phase != CardReviewPhase.MISSED || !s.misTapAvailable || misTapUsed) return
        misTapUsed = true
        viewModelScope.launch {
            autoAgain?.let { (before, r) -> runCatching { port.undo(before, r) } }
            autoAgain = null
            step = 0
            _state.update {
                it.copy(phase = CardReviewPhase.SOLVING, misTapAvailable = false, wrongSan = null, answerSan = null,
                    board = BoardUi(t.fen, motion = BoardMotion.UNDO, version = it.board.version + 1, interactive = true,
                        hintSquare = null, arrows = emptyList()))
            }
        }
    }

    /** One tap = record the grade + the next position. */
    fun rate(rating: Rating) {
        val s = _state.value
        val t = s.task ?: return
        if (s.phase != CardReviewPhase.FOUND) return
        if (s.hintUsed && rating == Rating.EASY) return
        pendingRating = rating
        _state.update { it.copy(phase = CardReviewPhase.SAVING) }
        viewModelScope.launch { save(t, rating) }
    }

    private suspend fun save(t: ReviewTask, rating: Rating) {
        try {
            val before = port.card(t.card.id) ?: t.card
            val r = port.review(t.card.id, rating)
            pendingRating = null
            lastRated = Rated(before, r, t, _state.value.hintUsed, otherMate, _state.value.foundSan)
            showSnack(RatedSnack(rating, r.log.scheduledDays.coerceAtLeast(1)))
            advance(t)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            _state.update { it.copy(phase = CardReviewPhase.SAVE_ERROR) }
        }
    }

    fun retrySave() {
        val s = _state.value
        val t = s.task ?: return
        val rating = pendingRating ?: return
        if (s.phase != CardReviewPhase.SAVE_ERROR) return
        if (rating == Rating.AGAIN) { recordAgain(misTap = false); return }
        _state.update { it.copy(phase = CardReviewPhase.SAVING) }
        viewModelScope.launch { save(t, rating) }
    }

    private fun showSnack(snack: RatedSnack) {
        snackJob?.cancel()
        _state.update { it.copy(snack = snack) }
        snackJob = viewModelScope.launch {
            delay(snackMs)
            _state.update { if (it.snack == snack) it.copy(snack = null) else it }
        }
    }

    fun dismissSnack() { snackJob?.cancel(); _state.update { it.copy(snack = null) } }

    /** Undo the last grade: card + log restored, the graded position comes back with the rating bar. */
    fun undo() {
        val rated = lastRated ?: return
        lastRated = null
        snackJob?.cancel()
        viewModelScope.launch {
            try {
                port.undo(rated.before, rated.result)
                done -= rated.before.id
                val task = rated.task.copy(card = rated.before)
                val intervals = runCatching { port.preview(rated.before.id) }.getOrDefault(emptyMap())
                otherMate = rated.otherMate
                val solved = rated.otherMate ?: finalPosition(task)
                _state.update {
                    it.copy(phase = CardReviewPhase.FOUND, task = task, intervals = intervals, snack = null, count = (it.count - 1).coerceAtLeast(0),
                        foundSan = if (rated.otherMate != null) rated.foundSan
                            else task.best?.let { b -> runCatching { Position.fromFen(task.fen).uciToSan(b) }.getOrNull() },
                        hintLevel = 0, usedHint = rated.hintUsed, continued = false, revealed = false, wrongSan = null, misTapAvailable = false,
                        board = BoardUi(solved.first, solved.second, BoardMotion.NONE, it.board.version + 1))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(snack = null) }
            }
        }
    }

    private fun finalPosition(t: ReviewTask): Pair<String, String?> {
        var p = Position.fromFen(t.fen)
        val moves = if (t.isPuzzle) t.line else listOfNotNull(t.best)
        for (m in moves) p = p.play(m)
        return p.fen to moves.lastOrNull()
    }

    /** «الموقف التالي» after a miss. */
    fun nextAfterMiss() {
        val t = _state.value.task ?: return
        if (_state.value.phase != CardReviewPhase.MISSED) return
        autoAgain = null
        viewModelScope.launch { advance(t) }
    }

    private suspend fun advance(t: ReviewTask) {
        done += t.card.id
        _state.update { it.copy(count = it.count + 1, phase = CardReviewPhase.LOADING) }
        try { serveNext() } catch (e: CancellationException) { throw e } catch (_: Exception) {
            _state.update { it.copy(phase = CardReviewPhase.ERROR) }
        }
    }

    companion object {
        /** Positions fetched at a time (a page size: more are fetched when it runs out). */
        const val BATCH = 20

        fun factory(data: ShahData, engine: Engine, courses: CourseRepository? = null): ViewModelProvider.Factory = viewModelFactory {
            initializer { CardReviewViewModel(ShahCardReviewRepository(data, courses = courses), EngineMoveJudge(engine)) }
        }
    }
}

/** [CardReviewPort] over `ShahData`. */
class ShahCardReviewRepository(
    private val data: ShahData,
    private val clock: () -> Long = System::currentTimeMillis,
    override val zone: ZoneId = ZoneId.systemDefault(),
    private val courses: CourseRepository? = null,
) : CardReviewPort {
    private val training by lazy { ShahTrainingRepository(data) }

    override fun now(): Long = clock()
    override suspend fun card(id: Long): ReviewCardEntity? = data.reviews.card(id)
    override suspend fun preview(cardId: Long): Map<Rating, Int> = data.reviews.preview(cardId, now())
    override suspend fun review(cardId: Long, rating: Rating): ScheduleResult = data.reviews.review(cardId, rating, now())
    override suspend fun undo(previous: ReviewCardEntity, result: ScheduleResult) = data.reviews.undoReview(previous, result)

    override suspend fun lastTime(card: ReviewCardEntity): LastTime? {
        val log: ReviewLogEntity? = data.reviews.logs(card.id).lastOrNull { it.source == "USER" }
        if (log != null) return when (log.rating) {
            Rating.AGAIN.name -> LastTime.MISSED
            Rating.HARD.name -> LastTime.FOUND_HINT
            else -> LastTime.FOUND
        }
        return when (card.kind) {
            CardKind.MOMENT.name -> data.profile.observeMomentAttempts().first()
                .lastOrNull { it.gameKey == card.gameKey && it.ply == card.ply }
                ?.let { if (it.found && !it.revealed) LastTime.FOUND else LastTime.MISSED }
            CardKind.PUZZLE.name -> data.puzzles.observeAttempts().first().lastOrNull { it.puzzleId == card.refKey }
                ?.let { if (!it.solved) LastTime.MISSED else if (it.hintUsed) LastTime.FOUND_HINT else LastTime.FOUND }
            else -> null
        }
    }

    override suspend fun moment(key: MomentKey): TrainingMoment? = training.observeMoments(listOf(key)).first().firstOrNull()
    override suspend fun puzzle(id: String): PuzzleEntity? = data.puzzles.get(id)

    override suspend fun lesson(ref: String): LessonPosition? {
        val step = courses?.catalog()?.step(ref)?.second?.takeIf { it.type == StepType.FIND_MOVE } ?: return null
        val start = runCatching { CourseRules.start(step) }.getOrNull() ?: return null
        return LessonPosition(start.fen, start.sideToMove, step.solution, step.accept?.moves.orEmpty())
    }

    override suspend fun puzzleForPattern(pattern: String, exclude: Set<String>): PuzzleEntity? {
        val theme = io.miro.shah.core.data.learning.PatternKeys.puzzleTheme(pattern) ?: return null
        val (min, max) = runCatching { data.profile.observePuzzleRecommendation().first().let { it.minRating to it.maxRating } }
            .getOrDefault(400 to 1600)
        val got = data.puzzles.byTheme(theme, min, max, 6).ifEmpty { data.puzzles.byTheme(theme, 400, 2200, 6) }
        return got.firstOrNull { it.id !in exclude }
    }

    private fun endOfDay(): Long = LearningDay.dayStart(LearningDay.date(now(), zone).plusDays(1), zone) - 1

    private suspend fun open(): List<ReviewCardEntity> = data.reviews.observeCards().first().filter { !it.suspended }

    override suspend fun due(exclude: Set<Long>, batch: Int): List<ReviewCardEntity> {
        val by = maxOf(now(), endOfDay())
        return open().filter { it.due <= by && it.id !in exclude }.sortedWith(compareBy({ it.due }, { it.id })).take(batch)
    }

    override suspend fun ahead(exclude: Set<Long>, batch: Int): List<ReviewCardEntity> =
        open().filter { it.id !in exclude }.sortedWith(compareBy({ it.due }, { it.id })).take(batch)

    override suspend fun nextDue(): Long? {
        val by = maxOf(now(), endOfDay())
        return open().filter { it.due > by }.minOfOrNull { it.due }
    }

    override suspend fun hasCards(): Boolean = open().isNotEmpty()
}

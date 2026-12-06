package io.miro.shah.feature.session

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Notation
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.data.db.CardKind
import io.miro.shah.core.data.db.Rating
import io.miro.shah.core.data.db.ReviewCardEntity
import io.miro.shah.core.data.db.SessionStepKind
import io.miro.shah.core.data.db.StepStatus
import io.miro.shah.core.data.learning.DailySession
import io.miro.shah.core.data.learning.ScheduleResult
import io.miro.shah.core.data.learning.StepPayload
import io.miro.shah.feature.today.ArrowType
import io.miro.shah.feature.today.ArrowUi
import io.miro.shah.feature.today.BadgeType
import io.miro.shah.feature.today.BoardMotion
import io.miro.shah.feature.today.BoardUi
import io.miro.shah.feature.today.MomentKey
import io.miro.shah.feature.today.MomentTrainerViewModel
import io.miro.shah.feature.today.MoveJudge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * One review position, from any card kind: a MOMENT (his game, judged like the Fix step: the stored answers, or any
 * move the engine finds as good), a PUZZLE (the Lichess line) or a PATTERN (a fresh themed puzzle for that pattern).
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

enum class ReviewPhase { LOADING, SOLVING, CHECKING, FOUND, MISSED, SAVING, SAVE_ERROR, COMPLETE, NOTHING_DUE, FIRST_DAY, ERROR }

/** The undo snackbar of the last rating (8 s). */
data class RatedSnack(val rating: Rating, val days: Int, val index: Int, val extra: Boolean)

data class ReviewUi(
    val phase: ReviewPhase = ReviewPhase.LOADING,
    val session: DailySession? = null,
    val index: Int = 0,
    val total: Int = 0,
    val task: ReviewTask? = null,
    val board: BoardUi = BoardUi(Position.START.fen),
    val hintLevel: Int = 0,
    /** A hint was used on this position (kept across the moves of a puzzle; decides the hint rule). */
    val usedHint: Boolean = false,
    /** A puzzle continues after the opponent's reply («أكمل!»). */
    val continued: Boolean = false,
    /** Live intervals (days) per grade from the scheduler, for the rating bar. */
    val intervals: Map<Rating, Int> = emptyMap(),
    /** SAN of the wrong first move / of the answer. */
    val wrongSan: String? = null,
    val answerSan: String? = null,
    /** SAN of his first move when he found it. */
    val foundSan: String? = null,
    val revealed: Boolean = false,
    val misTapAvailable: Boolean = false,
    val checkError: Boolean = false,
    val snack: RatedSnack? = null,
    /** Complete: reviewed count, next due (ms, how many that day), more due cards (optional "Review more"). */
    val reviewed: Int = 0,
    val nextDue: Pair<Long, Int>? = null,
    val moreDue: Int = 0,
    /** Answering the optional "Review more" set (doesn't change the session). */
    val extra: Boolean = false,
    val nextDueAfterToday: Long? = null,
    val next: NextTarget? = null,
) {
    val hintUsed: Boolean get() = usedHint || hintLevel > 0
}

/**
 * S3 Review: the due positions of today's plan (max [ReviewRules.CAP]). Shah grades the move, he grades how it felt:
 * - found on the first try → the RecallRatingBar with live intervals from the FSRS scheduler; one tap records the
 *   grade and advances (Undo for 8 s); after a hint, Easy is hidden and Hard is suggested;
 * - a wrong first move or «أرني الحل» → Again is recorded at once; «كانت ضغطة خاطئة» undoes a wrong first move
 *   once per position (no record) and he plays again.
 */
class ReviewStepViewModel(
    private val port: ReviewPort,
    private val store: SessionProgressStore,
    private val judge: MoveJudge?,
    private val undoDelayMs: Long = 600,
    private val replyDelayMs: Long = 240,
) : ViewModel() {
    private val _state = MutableStateFlow(ReviewUi())
    val state: StateFlow<ReviewUi> = _state.asStateFlow()

    private var cards: List<Long> = emptyList()
    private var extraCards: List<Long> = emptyList()
    private var step = 0
    private var misTapUsed = false
    /** The Again recorded for a missed position (undone by "That was a mis-tap"). */
    private var autoAgain: Pair<ReviewCardEntity, ScheduleResult>? = null
    /** The last rating, for Undo: the card before it, the answer, the position index and the exact task shown. */
    private data class Rated(val before: ReviewCardEntity, val result: ScheduleResult, val index: Int, val task: ReviewTask, val hintUsed: Boolean)
    private var lastRated: Rated? = null
    private var pendingRating: Rating? = null
    private var snackJob: Job? = null
    private var judging: Job? = null

    init { load() }

    private fun load() {
        viewModelScope.launch {
            try {
                val session = port.todaySession()
                val progress = store.update(session.date.toString()) { it.start(StepKind.REVIEW) }
                val step = session.step(SessionStepKind.REVIEW)
                cards = (step.payload as? StepPayload.Review)?.cardIds.orEmpty().take(ReviewRules.CAP)
                if (step.status == StepStatus.EMPTY || cards.isEmpty()) {
                    val first = !port.hadReviewsBefore()
                    _state.value = ReviewUi(if (first) ReviewPhase.FIRST_DAY else ReviewPhase.NOTHING_DUE, session,
                        nextDueAfterToday = runCatching { port.nextDueAfterToday() }.getOrNull(), next = StepFlow.next(session, StepKind.REVIEW))
                    return@launch
                }
                _state.value = ReviewUi(ReviewPhase.LOADING, session, total = cards.size)
                val firstOpen = cards.indexOfFirst { it !in progress.review.results }
                if (firstOpen < 0) complete(session) else show(firstOpen)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.value = ReviewUi(ReviewPhase.ERROR)
            }
        }
    }

    private val list: List<Long> get() = if (_state.value.extra) extraCards else cards

    private suspend fun show(index: Int) {
        val ids = list
        val id = ids.getOrNull(index) ?: return
        _state.update { it.copy(phase = ReviewPhase.LOADING, index = index, total = ids.size) }
        val task = runCatching { task(id) }.getOrNull()
        if (task == null) {
            // A position that can't be shown (its game was removed) is left out without a grade.
            if (index + 1 < ids.size) show(index + 1) else _state.value.session?.let { complete(it) }
            return
        }
        step = 0; misTapUsed = false; autoAgain = null
        _state.update {
            it.copy(phase = ReviewPhase.SOLVING, index = index, total = ids.size, task = task, hintLevel = 0, usedHint = false, continued = false, intervals = emptyMap(),
                wrongSan = null, answerSan = null, revealed = false, misTapAvailable = false, checkError = false,
                board = BoardUi(task.fen, lastMoveUci = null, version = it.board.version + 1, interactive = true))
        }
    }

    private suspend fun task(id: Long): ReviewTask? {
        val card = port.card(id) ?: return null
        val last = runCatching { port.lastTime(card) }.getOrNull()
        return when (card.kind) {
            CardKind.MOMENT.name -> {
                val m = port.moment(MomentKey(card.gameKey ?: return null, card.ply ?: return null)) ?: return null
                ReviewTask(card, m.fen, m.mySide, m.solutions, m.line, false, m.opponent, lastTime = last)
            }
            CardKind.PUZZLE.name -> port.puzzle(card.refKey)?.let { puzzleTask(card, it, last) }
            CardKind.PATTERN.name -> port.puzzleForPattern(card.refKey, emptySet())?.let { puzzleTask(card, it, last)?.copy(puzzleId = it.id) }
            else -> null
        }
    }

    private fun puzzleTask(card: ReviewCardEntity, p: io.miro.shah.core.data.db.PuzzleEntity, last: LastTime?): ReviewTask? {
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
        if (s.phase != ReviewPhase.SOLVING || !s.board.interactive) return
        val pos = position() ?: return
        if (!pos.isLegal(uci)) return
        val san = pos.uciToSan(uci)
        val after = pos.play(uci)
        val first = t.isPuzzle.not() || step == 0
        _state.update { it.copy(board = BoardUi(after.fen, uci, BoardMotion.USER, it.board.version + 1), checkError = false,
            foundSan = if (first) san else it.foundSan) }
        if (t.isPuzzle) {
            if (uci != t.line[step]) { missed(san, wrongMove = uci, before = pos); return }
            step++
            if (step >= t.line.size) { found(); return }
            viewModelScope.launch {
                delay(replyDelayMs)
                val reply = t.line[step++]
                val next = after.play(reply)
                // The hint ladder starts again for the next move; "a hint was used" is kept for the grade.
                _state.update { it.copy(board = BoardUi(next.fen, reply, BoardMotion.OPPONENT, it.board.version + 1, interactive = step < t.line.size),
                    usedHint = it.hintUsed, hintLevel = 0, continued = true) }
                if (step >= t.line.size) found()
            }
            return
        }
        if (uci in t.solutions) { found(); return }
        val j = judge
        if (j == null) { missed(san, uci, pos); return }
        _state.update { it.copy(phase = ReviewPhase.CHECKING) }
        judging = viewModelScope.launch {
            val verdict = try { j.judge(t.fen, uci) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            when {
                verdict == null -> {
                    // "Couldn't check your move": the move is undone, nothing is recorded, he tries again.
                    _state.update { it.copy(phase = ReviewPhase.SOLVING, checkError = true,
                        board = BoardUi(t.fen, motion = BoardMotion.UNDO, version = it.board.version + 1, interactive = true)) }
                }
                verdict.loss <= MomentTrainerViewModel.SUCCESS_LOSS -> found()
                else -> missed(san, uci, pos)
            }
        }
    }

    fun hint() {
        val s = _state.value
        val t = s.task ?: return
        if (s.phase != ReviewPhase.SOLVING || s.hintLevel >= 2) return
        val move = Move.parse((if (t.isPuzzle) t.line.getOrNull(step) else t.best) ?: return) ?: return
        val level = s.hintLevel + 1
        _state.update {
            it.copy(hintLevel = level, board = it.board.copy(hintSquare = move.from,
                arrows = if (level >= 2) listOf(ArrowUi(move.from, move.to, ArrowType.BEST)) else emptyList()))
        }
    }

    /** «أرني الحل»: Again is recorded (no mis-tap after this). */
    fun reveal() {
        val s = _state.value
        if (s.phase != ReviewPhase.SOLVING) return
        val pos = position() ?: return
        val best = (if (s.task!!.isPuzzle) s.task.line.getOrNull(step) else s.task.best) ?: return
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
                it.copy(phase = ReviewPhase.FOUND, intervals = intervals, board = it.board.copy(interactive = false, hintSquare = null, arrows = emptyList(),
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
            // The wrong move slides back, then the answer is shown with its arrow.
            _state.update { s ->
                if (s.task?.card?.id != t.card.id || s.phase != ReviewPhase.MISSED) s
                else s.copy(board = BoardUi(before.fen, motion = BoardMotion.UNDO, version = s.board.version + 1,
                    arrows = listOfNotNull(best?.let(Move::parse)?.let { m -> ArrowUi(m.from, m.to, ArrowType.BEST) })))
            }
        }
    }

    /** A miss answers Again by itself: the move already answered the question. */
    private fun recordAgain(misTap: Boolean) {
        val t = _state.value.task ?: return
        _state.update { it.copy(phase = ReviewPhase.MISSED, misTapAvailable = misTap) }
        viewModelScope.launch {
            try {
                val before = port.card(t.card.id) ?: t.card
                val r = port.review(t.card.id, Rating.AGAIN)
                autoAgain = before to r
                record(t.card.id, Rating.AGAIN)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                pendingRating = Rating.AGAIN
                _state.update { it.copy(phase = ReviewPhase.SAVE_ERROR) }
            }
        }
    }

    /** «كانت ضغطة خاطئة»: once per position, only after a wrong first move. Undoes the Again; he plays again. */
    fun misTap() {
        val s = _state.value
        val t = s.task ?: return
        if (s.phase != ReviewPhase.MISSED || !s.misTapAvailable || misTapUsed) return
        misTapUsed = true
        viewModelScope.launch {
            val again = autoAgain
            if (again != null) runCatching { port.undo(again.first, again.second) }
            autoAgain = null
            forget(t.card.id)
            step = 0
            _state.update {
                it.copy(phase = ReviewPhase.SOLVING, misTapAvailable = false, wrongSan = null, answerSan = null,
                    board = BoardUi(t.fen, motion = BoardMotion.UNDO, version = it.board.version + 1, interactive = true,
                        hintSquare = null, arrows = emptyList()))
            }
        }
    }

    /** One tap = record the grade + advance (02 S3b). */
    fun rate(rating: Rating) {
        val s = _state.value
        val t = s.task ?: return
        if (s.phase != ReviewPhase.FOUND) return
        if (s.hintUsed && rating == Rating.EASY) return
        pendingRating = rating
        _state.update { it.copy(phase = ReviewPhase.SAVING) }
        viewModelScope.launch { save(t, rating) }
    }

    private suspend fun save(t: ReviewTask, rating: Rating) {
        try {
            val before = port.card(t.card.id) ?: t.card
            val r = port.review(t.card.id, rating)
            pendingRating = null
            val idx = _state.value.index
            lastRated = Rated(before, r, idx, t, _state.value.hintUsed)
            record(t.card.id, rating)
            val days = r.log.scheduledDays.coerceAtLeast(1)
            showSnack(RatedSnack(rating, days, idx, _state.value.extra))
            advance()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            _state.update { it.copy(phase = ReviewPhase.SAVE_ERROR) }
        }
    }

    /** "Try again" after "Couldn't save your progress": the grade was kept in memory. */
    fun retrySave() {
        val s = _state.value
        val t = s.task ?: return
        val rating = pendingRating ?: return
        if (s.phase != ReviewPhase.SAVE_ERROR) return
        if (rating == Rating.AGAIN) { recordAgain(misTap = false); return }
        _state.update { it.copy(phase = ReviewPhase.SAVING) }
        viewModelScope.launch { save(t, rating) }
    }

    private fun showSnack(snack: RatedSnack) {
        snackJob?.cancel()
        _state.update { it.copy(snack = snack) }
        snackJob = viewModelScope.launch {
            delay(ReviewRules.UNDO_MS)
            _state.update { if (it.snack == snack) it.copy(snack = null) else it }
        }
    }

    fun dismissSnack() { snackJob?.cancel(); _state.update { it.copy(snack = null) } }

    /** Undo: the grade is removed (card + log restored) and the graded position comes back with the bar shown. */
    fun undo() {
        val rated = lastRated ?: return
        val before = rated.before
        val result = rated.result
        val index = rated.index
        lastRated = null
        snackJob?.cancel()
        viewModelScope.launch {
            try {
                port.undo(before, result)
                forget(before.id)
                val session = _state.value.session
                if (_state.value.phase == ReviewPhase.COMPLETE && session != null && !_state.value.extra &&
                    session.step(SessionStepKind.REVIEW).status == StepStatus.DONE) {
                    // Undoing the last grade re-opens the step.
                    _state.update { it.copy(session = runCatching { port.setStatus(session.date, StepKind.REVIEW, StepStatus.PENDING) }.getOrDefault(session)) }
                }
                // The very position that was graded (a PATTERN card's puzzle is not picked again).
                val task: ReviewTask? = rated.task.copy(card = before)
                val intervals = runCatching { port.preview(before.id) }.getOrDefault(emptyMap())
                if (task != null) {
                    val solved = finalPosition(task)
                    _state.update {
                        it.copy(phase = ReviewPhase.FOUND, index = index, task = task, intervals = intervals, snack = null,
                            foundSan = task.best?.let { b -> runCatching { Position.fromFen(task.fen).uciToSan(b) }.getOrNull() },
                            hintLevel = 0, usedHint = rated.hintUsed, continued = false, revealed = false, wrongSan = null, misTapAvailable = false,
                            board = BoardUi(solved.first, solved.second, BoardMotion.NONE, it.board.version + 1))
                    }
                } else _state.update { it.copy(snack = null) }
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
        if (_state.value.phase != ReviewPhase.MISSED) return
        autoAgain = null
        viewModelScope.launch { advance() }
    }

    private suspend fun advance() {
        val s = _state.value
        val next = s.index + 1
        if (next < list.size) show(next) else s.session?.let { complete(it) }
    }

    private suspend fun complete(session: DailySession) {
        val extra = _state.value.extra
        val updated = if (extra || session.step(SessionStepKind.REVIEW).status == StepStatus.DONE) session
            else runCatching { port.setStatus(session.date, StepKind.REVIEW, StepStatus.DONE) }.getOrDefault(session)
        val progress = store.load(updated.date.toString())
        val reviewedIds = progress.review.results.keys + progress.review.extra.keys
        val more = runCatching { port.moreDue(cards.toSet() + extraCards.toSet() + reviewedIds, ReviewRules.CAP) }.getOrDefault(emptyList())
        _state.update {
            it.copy(phase = ReviewPhase.COMPLETE, session = updated, reviewed = progress.review.results.size + progress.review.extra.size,
                nextDue = runCatching { port.nextDueOf(reviewedIds) }.getOrNull(), moreDue = more.size, task = null,
                next = StepFlow.next(updated, StepKind.REVIEW))
        }
    }

    /** «راجع المزيد»: up to 4 more due positions; optional, the session is already complete. */
    fun reviewMore() {
        if (_state.value.phase != ReviewPhase.COMPLETE || _state.value.moreDue == 0) return
        viewModelScope.launch {
            val progress = _state.value.session?.let { store.load(it.date.toString()) }
            val done = progress?.let { it.review.results.keys + it.review.extra.keys }.orEmpty()
            extraCards = port.moreDue(cards.toSet() + done, ReviewRules.CAP).map { it.id }
            if (extraCards.isEmpty()) return@launch
            _state.update { it.copy(extra = true) }
            show(0)
        }
    }

    private suspend fun record(cardId: Long, rating: Rating) {
        val session = _state.value.session ?: return
        val extra = _state.value.extra
        store.update(session.date.toString()) {
            if (extra) it.copy(review = it.review.copy(extra = it.review.extra + (cardId to rating.name)))
            else it.copy(review = it.review.copy(results = it.review.results + (cardId to rating.name)))
        }
    }

    private suspend fun forget(cardId: Long) {
        val session = _state.value.session ?: return
        store.update(session.date.toString()) {
            it.copy(review = it.review.copy(results = it.review.results - cardId, extra = it.review.extra - cardId))
        }
    }

    fun skip(done: (NextTarget) -> Unit) {
        val session = _state.value.session ?: return
        viewModelScope.launch {
            val updated = runCatching { port.setStatus(session.date, StepKind.REVIEW, StepStatus.SKIPPED) }.getOrDefault(session)
            done(StepFlow.next(updated, StepKind.REVIEW))
        }
    }
}

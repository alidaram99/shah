package io.miro.shah.feature.learn

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.miro.shah.core.analysis.VerifiedLine
import io.miro.shah.core.analysis.WinChance
import io.miro.shah.core.coach.agent.CoachAttachment
import io.miro.shah.core.coach.coachmode.MoveAlternative
import io.miro.shah.core.coach.coachmode.MoveContext
import io.miro.shah.core.coach.coachmode.Verdict
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Pgn
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.Squares
import io.miro.shah.core.data.db.Rating
import io.miro.shah.core.data.learning.LessonProgress
import io.miro.shah.core.data.learning.Ratings
import io.miro.shah.core.designsystem.MoveQuality
import io.miro.shah.feature.today.ArrowType
import io.miro.shah.feature.today.ArrowUi
import io.miro.shah.feature.today.BadgeType
import io.miro.shah.feature.today.BoardMotion
import io.miro.shah.feature.today.BoardUi
import io.miro.shah.feature.today.MoveJudge
import io.miro.shah.feature.today.MoveVerdict
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the player needs from the app (fakes in JVM tests). */
interface LessonPorts {
    suspend fun catalog(): Catalog
    suspend fun progress(lessonId: String): LessonProgress?
    suspend fun save(lessonId: String, change: (LessonProgress) -> LessonProgress)
    /** The spaced-review card `<lesson>/<step>` gets this answer (created when missing). */
    suspend fun grade(ref: String, pattern: String?, rating: Rating)
    suspend fun allProgress(): Map<String, LessonProgress>
    suspend fun markTrained(pattern: String)
    /** His own mistakes from analysed games (none without games). */
    suspend fun ownPositions(): List<OwnPosition> = emptyList()
}

/** Records each step, resumes where he stopped, and never limits how often or when a lesson is played. */
class LessonViewModel(
    private val lessonId: String,
    private val ports: LessonPorts,
    private val judge: MoveJudge?,
    private val engine: PlayoutEngine?,
    private val compute: CoroutineDispatcher = Dispatchers.Default,
    private val replyDelayMs: Long = 450,
    private val formatSan: (String) -> String = { it },
    private val lab: LessonLab? = null,
    private val replayFromStart: Boolean = false,
) : ViewModel() {
    private val _state = MutableStateFlow(LessonUi(lessonId = lessonId))
    val state: StateFlow<LessonUi> = _state.asStateFlow()

    private lateinit var catalog: Catalog
    private lateinit var lesson: Lesson
    private var steps: List<PlayStep> = emptyList()
    private var index = 0
    private val credits = LinkedHashMap<String, Double>()
    private val skipped = LinkedHashSet<String>()

    // ---- the current step ----
    private var position: Position = Position.START
    private var ply = 0
    private var wrongTries = 0
    private var partial = false
    private var revealed = false
    private var replays = 0
    private var hintsUsed = 0
    private val found = LinkedHashSet<String>()
    private var safeRight = 0
    private var guessPly = 0
    private var guessPositions: List<Position> = emptyList()
    private var guessMoves: List<String> = emptyList()
    private val guessScores = ArrayList<Double>()
    private var playout: Playout? = null
    private var planChosen = false
    private var job: Job? = null
    /** He asked Nadeem about this position, or asked to see the best move, before solving it: that is help, like a hint. */
    private var askedCoach = false

    // ---- what the board shows beyond the answer ----
    /** The moves on the lesson board since the last jump, so the free board can step back through them. */
    private var trailStart: Position = Position.START
    private var trailEnd: Position = Position.START
    private val trail = ArrayList<String>()
    private var attempt = 0
    private var tryJob: Job? = null
    private var opponentJob: Job? = null
    private var bestShown = false
    private val explorer = LessonExplorer(
        viewModelScope, lab,
        get = { _state.value.explore },
        set = { x ->
            _state.update { s ->
                s.copy(explore = x, branches = if (x == null) s.branches else s.branches + (x.startFen to x))
            }
        },
        saved = { _state.value.branches[it] },
        you = { _state.value.orientation }, hideMine = ::givesAway, replyDelayMs = replyDelayMs,
    )

    init { load() }

    fun load() {
        job?.cancel()
        _state.value = LessonUi(lessonId = lessonId)
        job = viewModelScope.launch {
            try {
                catalog = ports.catalog()
                val course = catalog.courses[lessonId.substringBeforeLast('.')]
                val found = catalog.lesson(lessonId)
                if (found == null || course == null) {
                    val broken = catalog.broken.any { it.removeSuffix(".json") == lessonId.substringBeforeLast('.') }
                    _state.update { it.copy(phase = if (broken) LessonPhase.BROKEN else LessonPhase.MISSING, title = titleFromMap()) }
                    return@launch
                }
                val problems = withContext(compute) { CourseRules.problems(course, found) }
                if (problems.isNotEmpty()) {
                    _state.update { it.copy(phase = LessonPhase.BROKEN, title = found.title) }
                    return@launch
                }
                lesson = found
                val number = catalog.mapCourse(course.id)?.lessons?.indexOfFirst { it.id == lessonId }?.plus(1) ?: 1
                steps = catalog.playSteps(found) + ownStep(found, number)
                val saved = ports.progress(lessonId)
                credits.clear(); skipped.clear()
                val resume = if (replayFromStart || (lessonId.startsWith("OL.") && saved?.done == true)) 0 else lessonResumeStep(saved, steps.size)
                if (resume > 0) saved?.credits?.forEach { (k, v) -> if (steps.take(resume).any { it.key == k }) credits[k] = v }
                val mapCourse = catalog.mapCourse(course.id)
                val ids = mapCourse?.lessons?.map { it.id }.orEmpty()
                _state.update {
                    it.copy(title = found.title, goal = found.goal, courseTitle = mapCourse?.title ?: course.title,
                        lessonNumber = ids.indexOf(lessonId) + 1, lessonTotal = ids.size, isTest = found.isTest, stepCount = steps.size)
                }
                start(resume)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(phase = LessonPhase.BROKEN) }
            }
        }
    }

    private fun titleFromMap(): LText =
        catalog.mapCourse(lessonId.substringBeforeLast('.'))?.lessons?.firstOrNull { it.id == lessonId }?.title ?: LText(en = lessonId)

    /** One position from his own games, after the lesson's own steps. The lesson works the same without it. */
    private suspend fun ownStep(l: Lesson, number: Int): List<PlayStep> {
        if (!OwnSteps.applies(l)) return emptyList()
        val positions = try {
            ports.ownPositions()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
        val own = OwnSteps.pick(l, positions, number) ?: return emptyList()
        val step = OwnSteps.step(own, formatSan)
        return listOf(PlayStep(step.id, "${l.id}/${step.id}", step, own))
    }

    private val current: Step get() = steps[index].step
    private val isTest: Boolean get() = lesson.isTest

    // ------------------------------------------------------------------------------------------------ steps

    private fun start(i: Int) {
        index = i
        ply = 0; wrongTries = 0; partial = false; revealed = false; replays = 0; hintsUsed = 0; askedCoach = false
        found.clear(); safeRight = 0; guessScores.clear(); playout = null; planChosen = false
        explorer.close(); _state.update { it.copy(branches = emptyMap()) }; tryJob?.cancel(); opponentJob?.cancel(); attempt++; bestShown = false; trail.clear()
        val s = current
        val side = if (s.orientation == "black") Side.BLACK else Side.WHITE
        val keep = _state.value
        _state.value = LessonUi(
            phase = LessonPhase.STEP, lessonId = lessonId, title = keep.title, goal = keep.goal, courseTitle = keep.courseTitle,
            lessonNumber = keep.lessonNumber, lessonTotal = keep.lessonTotal, isTest = keep.isTest, stepCount = steps.size,
            stepIndex = i, stepType = s.type, stepKey = steps[i].key, prompt = s.prompt ?: s.text, orientation = side,
            options = s.options, saveError = keep.saveError,
            guidedLine = s.solution.takeIf { s.type == StepType.CONCEPT }.orEmpty(),
            guidedNotes = s.perPlyExplain,
            threatOn = lessonId.startsWith("OL.") && s.fen != null &&
                (s.type != StepType.CONCEPT || s.solution.isEmpty()),
            hintsTotal = hintsFor(s).size, canReveal = !isTest && s.type in REVEALABLE,
            board = BoardUi(Position.START_FEN, version = keep.board.version),
        )
        _state.update { it.copy(hasBoard = s.fen != null || s.type == StepType.GUESS_MOVE) }
        if (s.type != StepType.GUESS_MOVE && s.fen != null) {
            position = CourseRules.start(s)
            val last = s.setupMove
            show(position, last, BoardMotion.NONE, input = BoardInput.NONE)
        }
        when (s.type) {
            StepType.CONCEPT -> {
                _state.update {
                    it.copy(status = StepStatus.DONE, marked = s.highlights.flatMap { h -> h.squares() }.map(Squares::sq).toSet(),
                        board = it.board.copy(arrows = s.arrows.map { a ->
                            ArrowUi(Squares.sq(a.from), Squares.sq(a.to), if (a.kind == "opponent") ArrowType.OPPONENT else ArrowType.BEST)
                        }))
                }
                if (s.solution.isNotEmpty()) {
                    explorer.open(position.fen, manual = true)
                }
            }
            StepType.FIND_MOVE, StepType.SELECT_MOVES -> {
                setInput(BoardInput.MOVE)
                if (s.type == StepType.SELECT_MOVES) say(note(NoteKind.FOUND_SOME, Tone.PLAIN, count = 0, total = s.answer!!.moves.size))
            }
            StepType.TAP_SQUARES -> setInput(BoardInput.TAP)
            StepType.CHOOSE, StepType.FIND_PLAN -> Unit
            StepType.SAFE_OR_NOT -> safeItem(0)
            StepType.VISUALISE -> look(first = true)
            StepType.GUESS_MOVE -> startGame(s)
            StepType.PLAYOUT -> startPlayout(s)
        }
    }

    private fun show(p: Position, last: String?, motion: BoardMotion, input: BoardInput = _state.value.input, arrows: List<ArrowUi> = emptyList(), badge: Pair<Int, BadgeType>? = null) {
        if (last != null && trailEnd.isLegal(last) && trailEnd.play(last).fen == p.fen) trail += last
        else { trailStart = p; trail.clear() }
        trailEnd = p
        opponentJob?.cancel()
        _state.update {
            it.copy(input = input, board = BoardUi(p.fen, last, motion, it.board.version + 1, interactive = input == BoardInput.MOVE, arrows = arrows, badge = badge),
                opponent = emptyList(), noThreat = false, badge = badgeFor(it.tried))
        }
        if (_state.value.threatOn) refreshOpponent()
    }

    private fun setInput(input: BoardInput) =
        _state.update { it.copy(input = input, board = it.board.copy(interactive = input == BoardInput.MOVE)) }

    private fun note(kind: NoteKind, tone: Tone, san: String = "", count: Int = 0, total: Int = 0) = LessonMessage.Note(kind, tone, san, count, total)

    private fun say(vararg m: LessonMessage?) = _state.update { it.copy(messages = m.filterNotNull()) }

    private fun san(p: Position, uci: String): String = formatSan(p.uciToSan(uci))

    private fun sans(start: Position, line: List<String>): List<String> {
        var p = start
        return line.map { uci -> san(p, uci).also { p = p.play(uci) } }
    }

    private fun solutionSans(s: Step): List<String> =
        if (s.solution.isEmpty()) emptyList() else sans(CourseRules.start(s), s.solution)

    private fun explanation(s: Step): LessonMessage? = s.explain?.let { LessonMessage.Authored(it, solutionSans(s)) }

    // ------------------------------------------------------------------------------------------------ moves

    /** A move on the board (R21: strictly for the side to move): the answer when the step asks for it, otherwise explores. */
    fun onMove(uci: String) {
        val s = _state.value
        if (s.phase != LessonPhase.STEP || !s.hasBoard || s.hidden) return
        if (s.explore != null) {
            explorer.play(uci, engineReply = false.takeIf { s.guidedLine.isNotEmpty() })
            return
        }
        if (s.status == StepStatus.BUSY) return
        val boardPos = Position.fromFen(s.board.fen)
        if (!boardPos.isLegal(uci)) return
        if (s.input != BoardInput.MOVE || s.status == StepStatus.DONE || !position.isLegal(uci)) {
            if (s.input == BoardInput.TAP) return
            explore()
            explorer.play(uci)
            return
        }
        _state.update { it.copy(tried = null, badge = null) }
        attempt++
        when (current.type) {
            StepType.FIND_MOVE -> findMove(uci)
            StepType.SELECT_MOVES -> selectMove(uci)
            StepType.FIND_PLAN -> planMove(uci)
            StepType.GUESS_MOVE -> guess(uci)
            StepType.PLAYOUT -> playoutMove(uci)
        }
    }

    private fun findMove(uci: String) {
        val s = current
        val before = position
        val san = san(before, uci)
        val accept = s.accept
        val expected = s.solution.getOrNull(ply) ?: return
        val child = before.play(uci)
        show(child, uci, BoardMotion.USER, input = BoardInput.NONE, badge = null)
        _state.update { it.copy(status = StepStatus.BUSY, engineError = false) }
        when {
            uci == expected -> {
                assess(before, uci, wrong = false, continuation = s.solution.drop(ply))
                continueLine(child, uci)
            }
            child.isCheckmate -> {
                assess(before, uci, wrong = false)
                solved(note(NoteKind.ALSO_GOOD, Tone.GOOD, san))
            }
            ply == 0 && uci in accept?.moves.orEmpty() -> { solved(note(NoteKind.ALSO_GOOD, Tone.GOOD, san)); assess(before, uci, wrong = false) }
            ply == 0 && uci in accept?.okNotIdea.orEmpty() -> {
                partial = true
                assess(before, uci, wrong = false)
                missed(before, note(NoteKind.NOT_IDEA, Tone.PLAIN, san))
            }
            ply == 0 && s.refutations.any { it.move == uci } -> refute(before, s.refutations.first { it.move == uci })
            else -> job = viewModelScope.launch { judgeOther(before, uci, san, child) }
        }
    }

    private fun continueLine(child: Position, uci: String) {
        position = child
        ply++
        if (ply >= current.solution.size) {
            solved(note(NoteKind.CORRECT, Tone.GOOD, ""), badge = Move.parse(uci)?.let { it.to to BadgeType.BEST })
            return
        }
        job = viewModelScope.launch {
            delay(replyDelayMs)
            val reply = current.solution[ply]
            position = position.play(reply)
            ply++
            show(position, reply, BoardMotion.OPPONENT, input = BoardInput.MOVE)
            if (ply >= current.solution.size) solved(note(NoteKind.CORRECT, Tone.GOOD))
            else {
                _state.update { it.copy(status = StepStatus.ASKING) }
                say(note(NoteKind.KEEP_GOING, Tone.PLAIN))
            }
        }
    }

    /** A move the file does not name: the tablebase or the engine decides, with the step's own rule. */
    private suspend fun judgeOther(before: Position, uci: String, san: String, child: Position) {
        val rule = current.accept?.rule
        // "Play the move that is written": no other move is accepted, however good.
        if (rule?.judge == "exact") {
            assess(before, uci)
            missed(before, note(NoteKind.WRONG, Tone.BAD, san))
            return
        }
        if (rule?.judge == "tablebase") {
            val keeps = withContext(compute) { Tablebase.keeps(before, Move.parse(uci)!!) }
            if (keeps != null) {
                if (keeps) { solved(note(NoteKind.ALSO_GOOD, Tone.GOOD, san)); assess(before, uci, wrong = false) } else {
                    val reply = withContext(compute) { Tablebase.bestMove(child) }
                    assess(before, uci, listOfNotNull(reply?.uci))
                    missed(before, wrongNote(san, child, reply?.uci), reply?.uci?.let { child to it })
                }
                return
            }
        }
        val verdict = verdict(before, uci)
        if (verdict == null) {
            // No engine: say so and let him try again; it does not count against him.
            _state.update { it.copy(engineError = true, status = StepStatus.ASKING) }
            show(before, null, BoardMotion.UNDO, input = BoardInput.MOVE)
            say(note(NoteKind.NO_ENGINE, Tone.BAD))
            return
        }
        if (verdict.loss <= (rule?.maxDrop ?: DEFAULT_MAX_DROP)) { solved(note(NoteKind.ALSO_GOOD, Tone.GOOD, san)); assess(before, uci, wrong = false) }
        else {
            val reply = verdict.reply.firstOrNull()?.takeIf { child.isLegal(it) }
            assess(before, uci, if (reply == null) emptyList() else verdict.reply)
            missed(before, wrongNote(san, child, reply), reply?.let { child to it })
        }
    }

    private suspend fun verdict(p: Position, uci: String): MoveVerdict? = try {
        judge?.judge(p.fen, uci)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun wrongNote(san: String, child: Position, reply: String?): LessonMessage =
        if (reply == null) note(NoteKind.WRONG, Tone.BAD, san)
        else note(NoteKind.WRONG_REPLY, Tone.BAD, "$san|${san(child, reply)}")

    /** A wrong try: his move and the reply on the board, said once; then hint, try again or the free board. */
    private fun missed(before: Position, message: LessonMessage, reply: Pair<Position, String>? = null) {
        wrongTries++
        position = before
        job = viewModelScope.launch {
            if (reply != null) {
                delay(replyDelayMs)
                val (p, uci) = reply
                show(p.play(uci), uci, BoardMotion.OPPONENT, input = BoardInput.NONE,
                    arrows = listOfNotNull(Move.parse(uci)?.let { ArrowUi(it.from, it.to, ArrowType.OPPONENT) }))
            }
            say(message)
            if (isTest) answer(message) else {
                _state.update { it.copy(status = StepStatus.RETRY) }
                refreshOpponent()
            }
        }
    }

    private fun refute(before: Position, r: Refutation) {
        wrongTries++
        val refSans = sans(before, r.line)
        assess(before, r.move, r.line.drop(1))
        job = viewModelScope.launch {
            var p = before.play(r.move)
            for (uci in r.line.drop(1)) {
                delay(replyDelayMs)
                val theirs = p.sideToMove != _state.value.orientation
                p = p.play(uci)
                show(p, uci, BoardMotion.OPPONENT, input = BoardInput.NONE,
                    arrows = listOfNotNull(Move.parse(uci)?.takeIf { theirs }?.let { ArrowUi(it.from, it.to, ArrowType.OPPONENT) }))
            }
            position = before
            val message = LessonMessage.Authored(r.text, solutionSans(current), refSans, Tone.BAD)
            say(message)
            if (isTest) answer(message) else {
                _state.update { it.copy(status = StepStatus.RETRY) }
                refreshOpponent()
            }
        }
    }

    private fun solved(message: LessonMessage, badge: Pair<Int, BadgeType>? = null) {
        val s = current
        _state.update { it.copy(board = it.board.copy(badge = badge ?: it.board.badge, interactive = false, hintSquare = null), input = BoardInput.NONE) }
        say(message, explanation(s))
        finishStep(credit())
        refreshOpponent()
    }

    /** «أرني الحل», and the answer after a wrong try in a test. */
    private fun answer(vararg before: LessonMessage) {
        val s = current
        revealed = true
        val extra: LessonMessage? = when (s.type) {
            StepType.FIND_MOVE -> {
                val start = position
                val uci = s.solution.getOrNull(ply)
                if (uci != null) {
                    val m = Move.parse(uci)!!
                    show(start.play(uci), uci, BoardMotion.OPPONENT, input = BoardInput.NONE, arrows = listOf(ArrowUi(m.from, m.to, ArrowType.BEST)))
                }
                uci?.let { note(NoteKind.ANSWER_WAS, Tone.PLAIN, san(start, it)) }
            }
            StepType.TAP_SQUARES, StepType.VISUALISE -> {
                val squares = (if (s.type == StepType.VISUALISE) s.question!!.answer else s.answer!!).squares.map(Squares::sq).toSet()
                _state.update { it.copy(selected = emptySet(), marked = squares, input = BoardInput.NONE, hidden = false) }
                note(NoteKind.ANSWER_SQUARES, Tone.PLAIN, squares.sorted().joinToString(" ") { formatSan(Squares.name(it)) })
            }
            StepType.SELECT_MOVES -> {
                val start = CourseRules.start(s)
                show(start, null, BoardMotion.NONE, input = BoardInput.NONE,
                    arrows = s.answer!!.moves.mapNotNull(Move::parse).map { ArrowUi(it.from, it.to, ArrowType.BEST) })
                note(NoteKind.ANSWER_WAS, Tone.PLAIN, s.answer.moves.joinToString(" ") { san(start, it) })
            }
            StepType.CHOOSE, StepType.FIND_PLAN -> {
                val right = s.options.firstOrNull { it.correct }
                _state.update { it.copy(chosen = right?.id, input = BoardInput.NONE, board = it.board.copy(interactive = false)) }
                right?.firstMoves?.firstOrNull()?.takeIf { position.isLegal(it) }?.let { uci ->
                    val m = Move.parse(uci)!!
                    _state.update { it.copy(board = it.board.copy(arrows = listOf(ArrowUi(m.from, m.to, ArrowType.BEST)))) }
                    note(NoteKind.ANSWER_WAS, Tone.PLAIN, san(position, uci))
                }
            }
            else -> null
        }
        say(*before, extra, explanation(s))
        finishStep(0.0)
    }

    fun reveal() {
        val s = _state.value
        if (!s.canReveal || s.status == StepStatus.DONE || s.status == StepStatus.BUSY) return
        if (current.type == StepType.FIND_MOVE) show(position, null, BoardMotion.NONE, input = BoardInput.NONE)
        answer()
    }

    /** «حاول مرة أخرى»: back to the position of the wrong try. */
    fun retry() {
        if (_state.value.status != StepStatus.RETRY) return
        attempt++
        _state.update { it.copy(status = StepStatus.ASKING, messages = emptyList(), chosen = null, selected = emptySet(), marked = emptySet(), tried = null, badge = null) }
        when (current.type) {
            StepType.TAP_SQUARES -> setInput(BoardInput.TAP)
            StepType.VISUALISE -> setInput(BoardInput.TAP)
            StepType.CHOOSE -> Unit
            StepType.FIND_PLAN -> show(position, null, BoardMotion.UNDO, input = if (planChosen) BoardInput.MOVE else BoardInput.NONE)
            StepType.GUESS_MOVE -> Unit
            else -> show(position, null, BoardMotion.UNDO, input = BoardInput.MOVE)
        }
    }

    // ------------------------------------------------------------------------------------------------ select_moves

    private fun selectMove(uci: String) {
        val s = current
        val all = s.answer!!.moves
        val before = position
        val san = san(before, uci)
        show(before.play(uci), uci, BoardMotion.USER, input = BoardInput.NONE)
        _state.update { it.copy(status = StepStatus.BUSY) }
        val right = uci in all
        val again = uci in found
        if (right) found += uci else { wrongTries++; assess(before, uci) }
        job = viewModelScope.launch {
            delay(replyDelayMs)
            val arrows = found.mapNotNull(Move::parse).map { ArrowUi(it.from, it.to, ArrowType.BEST) }
            if (found.size == all.size) {
                show(before, null, BoardMotion.UNDO, input = BoardInput.NONE, arrows = arrows)
                say(note(NoteKind.CORRECT, Tone.GOOD), explanation(s))
                finishStep(credit())
                return@launch
            }
            show(before, null, BoardMotion.UNDO, input = BoardInput.MOVE, arrows = arrows)
            val head = when {
                again -> note(NoteKind.ALREADY, Tone.PLAIN, san)
                right -> note(NoteKind.CORRECT, Tone.GOOD, san)
                else -> note(NoteKind.NOT_IN_SET, Tone.BAD, san)
            }
            say(head, note(NoteKind.FOUND_SOME, Tone.PLAIN, count = found.size, total = all.size))
            if (!right && isTest) answer(head) else _state.update { it.copy(status = StepStatus.ASKING) }
        }
    }

    // ------------------------------------------------------------------------------------------------ squares

    fun onTap(square: Int) {
        val s = _state.value
        if (s.phase != LessonPhase.STEP || s.input != BoardInput.TAP || s.status == StepStatus.DONE) return
        _state.update {
            it.copy(selected = if (square in it.selected) it.selected - square else it.selected + square,
                status = StepStatus.ASKING, messages = emptyList(), marked = emptySet())
        }
    }

    fun checkSquares() {
        val s = _state.value
        if (s.input != BoardInput.TAP || s.status == StepStatus.DONE || s.selected.isEmpty()) return
        val step = current
        val answer = if (step.type == StepType.VISUALISE) step.question!!.answer else step.answer ?: return
        val right = answer.squares.map(Squares::sq).toSet()
        if (s.selected == right) {
            _state.update { it.copy(marked = right, selected = emptySet(), input = BoardInput.NONE, hidden = false) }
            say(note(NoteKind.CORRECT, Tone.GOOD), explanation(step))
            finishStep(credit())
            return
        }
        wrongTries++
        val extra = s.selected - right
        val part = answer.partial.mapKeys { Squares.sq(it.key) }
        val message: LessonMessage = when {
            extra.isNotEmpty() && extra.all { it in part } -> LessonMessage.Authored(part.getValue(extra.first()))
            extra.isNotEmpty() -> note(NoteKind.TAP_EXTRA, Tone.BAD, count = extra.size)
            else -> note(NoteKind.TAP_MISSED, Tone.BAD, count = (right - s.selected).size)
        }
        say(message)
        if (isTest) answer(message) else _state.update { it.copy(status = StepStatus.RETRY) }
    }

    // ------------------------------------------------------------------------------------------------ choose / plan

    fun choose(optionId: String) {
        val s = _state.value
        if (s.status == StepStatus.DONE || (current.type != StepType.CHOOSE && current.type != StepType.FIND_PLAN) || s.input == BoardInput.MOVE) return
        val option = current.options.firstOrNull { it.id == optionId } ?: return
        _state.update { it.copy(chosen = optionId) }
        if (!option.correct) {
            wrongTries++
            val message = note(if (current.type == StepType.FIND_PLAN) NoteKind.PLAN_WRONG else NoteKind.CHOICE_WRONG, Tone.BAD)
            say(message)
            if (isTest) answer(message) else _state.update { it.copy(status = StepStatus.RETRY) }
            return
        }
        if (current.type == StepType.FIND_PLAN && option.firstMoves.isNotEmpty()) {
            planChosen = true
            _state.update { it.copy(status = StepStatus.ASKING) }
            setInput(BoardInput.MOVE)
            say(note(NoteKind.PLAN_PLAY, Tone.GOOD))
        } else {
            say(note(NoteKind.CORRECT, Tone.GOOD), explanation(current))
            finishStep(credit())
        }
    }

    private fun planMove(uci: String) {
        val option = current.options.firstOrNull { it.correct } ?: return
        val before = position
        val san = san(before, uci)
        val child = before.play(uci)
        show(child, uci, BoardMotion.USER, input = BoardInput.NONE)
        _state.update { it.copy(status = StepStatus.BUSY) }
        if (uci in option.firstMoves || child.isCheckmate) {
            val kind = if (uci in option.firstMoves) NoteKind.CORRECT else NoteKind.ALSO_GOOD
            assess(before, uci, wrong = false)
            solved(note(kind, Tone.GOOD, san), badge = Move.parse(uci)?.let { it.to to BadgeType.BEST })
            return
        }
        position = before
        job = viewModelScope.launch {
            val verdict = verdict(before, uci)
            val bad = verdict != null && verdict.loss > DEFAULT_MAX_DROP
            val reply = verdict?.reply?.firstOrNull()?.takeIf { bad && child.isLegal(it) }
            assess(before, uci, if (reply == null) emptyList() else verdict!!.reply, wrong = verdict == null || bad)
            val message = when {
                bad -> wrongNote(san, child, reply)
                verdict != null -> note(NoteKind.PLAN_OTHER_MOVE, Tone.PLAIN, san)
                else -> note(NoteKind.WRONG, Tone.BAD, san)
            }
            missed(before, message, reply?.let { child to it })
        }
    }

    // ------------------------------------------------------------------------------------------------ safe_or_not

    private fun safeItem(i: Int) {
        val item = current.items[i]
        val start = CourseRules.start(current)
        position = start
        val m = Move.parse(item.candidate)!!
        show(start, null, BoardMotion.NONE, input = BoardInput.NONE, arrows = listOf(ArrowUi(m.from, m.to, ArrowType.PLAYED)))
        _state.update { it.copy(status = StepStatus.ASKING, safe = SafeUi(i, current.items.size, san(start, item.candidate)), messages = emptyList()) }
    }

    fun answerSafe(safe: Boolean) {
        val s = _state.value
        val ui = s.safe ?: return
        if (current.type != StepType.SAFE_OR_NOT || ui.answered || s.status != StepStatus.ASKING) return
        val item = current.items[ui.index]
        val right = (item.answer == "safe") == safe
        if (right) safeRight++
        _state.update { it.copy(safe = ui.copy(answered = true), status = StepStatus.BUSY) }
        val head = note(if (right) NoteKind.SAFE_RIGHT else NoteKind.SAFE_WRONG, if (right) Tone.GOOD else Tone.BAD, ui.san)
        say(head, item.text?.let { LessonMessage.Authored(it) })
        job = viewModelScope.launch {
            var p = CourseRules.start(current)
            for (uci in item.refutation) {
                delay(replyDelayMs)
                p = p.play(uci)
                show(p, uci, BoardMotion.OPPONENT, input = BoardInput.NONE)
            }
            if (ui.index == current.items.lastIndex) {
                finishStep(safeRight.toDouble() / current.items.size)
            } else _state.update { it.copy(status = StepStatus.ASKING) }
        }
    }

    /** The next candidate of a safe_or_not step, or the next stretch of a model game. */
    fun continueItem() {
        val s = _state.value
        if (s.status != StepStatus.ASKING) return
        if (current.type == StepType.SAFE_OR_NOT && s.safe?.answered == true) safeItem(s.safe.index + 1)
        if (current.type == StepType.GUESS_MOVE && s.guess?.waiting == true) playToQuestion()
    }

    // ------------------------------------------------------------------------------------------------ visualise

    private fun look(first: Boolean) {
        job?.cancel()
        position = CourseRules.start(current)
        _state.update {
            it.copy(hidden = false, looking = true, input = BoardInput.NONE, status = StepStatus.ASKING, spoken = emptyList(),
                selected = emptySet(), marked = emptySet(), messages = emptyList(),
                prompt = current.question!!.prompt, board = BoardUi(position.fen, version = it.board.version + 1))
        }
        if (!first) replays++
        job = viewModelScope.launch {
            delay(current.showMs ?: 4_000)
            hide()
        }
    }

    /** «أخفِ القطع الآن». */
    fun hide() {
        if (current.type != StepType.VISUALISE || !_state.value.looking) return
        job?.cancel()
        val start = CourseRules.start(current)
        var p = start
        val spoken = current.movesSpoken.map { uci ->
            val number = "${p.fullmoveNumber}${if (p.sideToMove == Side.WHITE) "." else "…"}"
            (number + " " + san(p, uci)).also { p = p.play(uci) }
        }
        position = p
        _state.update { it.copy(looking = false, hidden = true, spoken = spoken, input = BoardInput.TAP, board = BoardUi(p.fen, version = it.board.version + 1)) }
    }

    /** Looking again is always allowed; the step then counts as helped. */
    fun lookAgain() {
        if (current.type != StepType.VISUALISE || _state.value.status == StepStatus.DONE) return
        look(first = false)
    }

    // ------------------------------------------------------------------------------------------------ guess_move

    private fun startGame(s: Step) {
        val game = Pgn.readGame(s.game!!.pgn, allowUnfinished = true)
        guessMoves = game.uciMoves
        guessPositions = game.positions()
        guessPly = 0
        position = guessPositions[0]
        show(position, null, BoardMotion.NONE, input = BoardInput.NONE)
        _state.update { it.copy(guess = GuessUi(0, s.askPlies.size, s.game.white, s.game.black, s.game.year)) }
        playToQuestion()
    }

    /** Plays the game move by move up to the next asked move. */
    private fun playToQuestion() {
        val s = current
        val asked = guessScores.size
        val target = s.askPlies[asked]
        _state.update { it.copy(status = StepStatus.BUSY, messages = emptyList(), guess = it.guess?.copy(waiting = false), input = BoardInput.NONE) }
        job = viewModelScope.launch {
            while (guessPly < target) {
                delay(replyDelayMs)
                val uci = guessMoves[guessPly]
                guessPly++
                position = guessPositions[guessPly]
                show(position, uci, BoardMotion.STEP, input = BoardInput.NONE)
                _state.update { it.copy(guess = it.guess?.copy(moveLabel = moveLabel(guessPly - 1))) }
            }
            _state.update { it.copy(status = StepStatus.ASKING, hintsUsed = 0, hintsTotal = hintsFor(s).size, guess = it.guess?.copy(asked = asked + 1)) }
            hintsUsed = 0
            setInput(BoardInput.MOVE)
        }
    }

    private fun moveLabel(i: Int): String {
        val before = guessPositions[i]
        return "${before.fullmoveNumber}${if (before.sideToMove == Side.WHITE) "." else "…"} ${san(before, guessMoves[i])}"
    }

    private fun guess(uci: String) {
        val s = current
        val before = position
        val gameMove = guessMoves[guessPly]
        val mine = san(before, uci)
        val child = before.play(uci)
        show(child, uci, BoardMotion.USER, input = BoardInput.NONE)
        _state.update { it.copy(status = StepStatus.BUSY) }
        job = viewModelScope.launch {
            val verdict = if (uci == gameMove || child.isCheckmate) null else verdict(before, uci)
            val gameVerdict = if (uci == gameMove || verdict == null) null else verdict(before, gameMove)
            val (kind, score) = when {
                uci == gameMove -> NoteKind.GUESS_GAME_MOVE to 1.0
                child.isCheckmate -> NoteKind.GUESS_AS_GOOD to 1.0
                verdict == null -> NoteKind.GUESS_OTHER to 0.0
                // Compared with the better of the engine's best and the master's move.
                else -> {
                    val loss = maxOf(verdict.winBest, gameVerdict?.winPlayed ?: 0.0) - verdict.winPlayed
                    when {
                        loss <= 3.0 -> NoteKind.GUESS_AS_GOOD to 1.0
                        loss <= 8.0 -> NoteKind.GUESS_CLOSE to 0.5
                        else -> NoteKind.GUESS_OTHER to 0.0
                    }
                }
            }
            guessScores += score * if (hintsUsed > 0) 0.5 else 1.0
            if (score > 0 || verdict != null) {
                val continuation = if (uci == gameMove) guessMoves.drop(guessPly).take(8) else emptyList()
                assess(before, uci, verdict?.reply.orEmpty(), wrong = score < 1.0, continuation = continuation)
            }
            delay(replyDelayMs)
            val explain = s.perPlyExplain[guessPly.toString()]
            val m = Move.parse(gameMove)!!
            val gameSan = moveLabel(guessPly)
            guessPly++
            position = guessPositions[guessPly]
            show(position, gameMove, BoardMotion.OPPONENT, input = BoardInput.NONE, badge = m.to to BadgeType.BEST)
            _state.update { it.copy(guess = it.guess?.copy(moveLabel = gameSan), board = it.board.copy(hintSquare = null)) }
            say(note(kind, if (score > 0) Tone.GOOD else Tone.PLAIN, "$mine|$gameSan"), explain?.let { LessonMessage.Authored(it) })
            if (guessScores.size >= s.askPlies.size) finishStep(guessScores.average())
            else _state.update { it.copy(status = StepStatus.ASKING, guess = it.guess?.copy(waiting = true)) }
        }
    }

    // ------------------------------------------------------------------------------------------------ playout

    private fun startPlayout(s: Step) {
        val run = Playout(s, CourseRules.start(s), engine, isTest)
        playout = run
        position = run.position
        _state.update { it.copy(playout = run.ui(), status = StepStatus.BUSY) }
        job = viewModelScope.launch {
            // Building the tablebase takes a moment the first time.
            withContext(compute) { run.prepare() }
            _state.update { it.copy(status = StepStatus.ASKING) }
            setInput(BoardInput.MOVE)
        }
    }

    private fun playoutMove(uci: String) {
        val run = playout ?: return
        val move = Move.parse(uci) ?: return
        val before = position
        show(before.play(uci), uci, BoardMotion.USER, input = BoardInput.NONE)
        position = before.play(uci)
        _state.update { it.copy(status = StepStatus.BUSY, messages = emptyList(), engineError = false) }
        job = viewModelScope.launch {
            val result = try {
                withContext(compute) { run.play(move) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                run.undoPending()
                position = run.position
                show(position, null, BoardMotion.UNDO, input = BoardInput.MOVE)
                _state.update { it.copy(engineError = true, status = StepStatus.ASKING) }
                say(note(NoteKind.NO_ENGINE, Tone.BAD))
                return@launch
            }
            result.reply?.let { (p, replyUci) ->
                delay(replyDelayMs)
                position = p
                show(p, replyUci, BoardMotion.OPPONENT, input = BoardInput.NONE)
            }
            _state.update { it.copy(playout = run.ui()) }
            when (val end = result.end) {
                null -> {
                    _state.update { it.copy(status = StepStatus.ASKING) }
                    setInput(BoardInput.MOVE)
                }
                else -> if (end.success) {
                    assess(before, uci, wrong = false)
                    say(note(end.note, Tone.GOOD, count = run.movesPlayed), explanation(current))
                    skipped -= steps[index].key
                    // A failed run, a takeback or a restart before it counts as help.
                    finishStep(if (wrongTries > 0 || run.takebacksUsed > 0) 0.5 else 1.0)
                } else {
                    // The coach stops at the first move that breaks the goal and shows why.
                    wrongTries++
                    val arrow = end.refutation?.let(Move::parse)?.let { ArrowUi(it.from, it.to, ArrowType.THREAT) }
                    _state.update { it.copy(status = StepStatus.RETRY, playout = run.ui(failed = true), board = it.board.copy(arrows = listOfNotNull(arrow))) }
                    say(note(end.note, Tone.BAD, end.refutation?.takeIf { position.isLegal(it) }?.let { san(position, it) } ?: ""))
                    // A test counts the first try only: the miss is recorded now, not after a replay.
                    if (isTest) finishStep(0.0)
                    assess(before, uci, listOfNotNull(end.refutation))
                    // The refutation is played out, so he sees what the move allows.
                    end.refutation?.takeIf { position.isLegal(it) }?.let { reply ->
                        delay(replyDelayMs)
                        val m = Move.parse(reply)!!
                        show(position.play(reply), reply, BoardMotion.OPPONENT, input = BoardInput.NONE,
                            arrows = listOf(ArrowUi(m.from, m.to, ArrowType.OPPONENT)))
                        refreshOpponent()
                    }
                }
            }
        }
    }

    fun takeback() {
        val run = playout ?: return
        if (_state.value.status == StepStatus.BUSY || _state.value.status == StepStatus.DONE || !run.takeback()) return
        position = run.position
        job?.cancel()
        attempt++
        _state.update { it.copy(tried = null) }
        show(position, null, BoardMotion.UNDO, input = BoardInput.MOVE)
        _state.update { it.copy(status = StepStatus.ASKING, playout = run.ui(), messages = emptyList()) }
    }

    /** From the start position again, as often as he likes (in a test: only before the first move). */
    fun restartPlayout() {
        if (current.type != StepType.PLAYOUT || _state.value.status == StepStatus.DONE) return
        if ((playout?.movesPlayed ?: 0) > 0) {
            if (isTest) return
            wrongTries++
        }
        job?.cancel()
        attempt++
        _state.update { it.copy(messages = emptyList(), board = it.board.copy(arrows = emptyList()), tried = null) }
        position = CourseRules.start(current)
        show(position, null, BoardMotion.UNDO, input = BoardInput.NONE)
        startPlayout(current)
    }

    /** Leave a play-out unfinished: the lesson goes on but is not marked finished (a test counts it as missed). */
    fun skip() {
        val s = _state.value
        if (s.phase != LessonPhase.STEP || s.status == StepStatus.DONE || current.type != StepType.PLAYOUT) return
        job?.cancel()
        if (isTest) credits[steps[index].key] = 0.0 else skipped += steps[index].key
        persist()
        advance()
    }

    // ------------------------------------------------------------------------------------------------ hints

    private fun hintsFor(s: Step): List<Hint> {
        if (isTest) return emptyList()
        val given = s.hints.filter { it.kind != "reveal" }.sortedBy { it.level }
        if (given.isNotEmpty()) return given
        return when (s.type) {
            StepType.FIND_MOVE -> listOf(Hint(1, "piece"), Hint(2, "square"))
            StepType.GUESS_MOVE -> listOf(Hint(1, "piece"))
            else -> emptyList()
        }
    }

    fun hint() {
        val s = _state.value
        if (s.phase != LessonPhase.STEP || s.status == StepStatus.DONE || s.status == StepStatus.BUSY) return
        val list = hintsFor(current)
        val h = list.getOrNull(hintsUsed) ?: return
        hintsUsed++
        val move = when (current.type) {
            StepType.FIND_MOVE -> current.solution.getOrNull(ply)
            StepType.GUESS_MOVE -> guessMoves.getOrNull(guessPly)
            StepType.FIND_PLAN -> current.options.firstOrNull { it.correct }?.firstMoves?.firstOrNull()
            else -> null
        }?.let(Move::parse)
        var hintSquare = s.board.hintSquare
        var marked = s.marked
        var text: LessonMessage? = h.text?.let { LessonMessage.Authored(it) }
        when (h.kind) {
            "piece" -> hintSquare = h.square?.let(Squares::sq) ?: move?.from
            "square" -> marked = marked + listOfNotNull(h.square?.let(Squares::sq) ?: move?.to)
            "file" -> h.file?.firstOrNull()?.let { f -> marked = marked + (0..7).map { Squares.of(f - 'a', it) } }
        }
        if (text == null && s.messages.isNotEmpty()) text = s.messages.firstOrNull()
        _state.update { it.copy(hintsUsed = hintsUsed, marked = marked, board = it.board.copy(hintSquare = hintSquare), messages = listOfNotNull(text)) }
    }

    // ------------------------------------------------------------------------------------------------ progress

    private fun credit(): Double {
        val ladder = current.hintCredit.ifEmpty { DEFAULT_CREDIT }
        var c = if (revealed) 0.0 else ladder.getOrNull(hintsUsed) ?: ladder.lastOrNull() ?: 0.0
        if (wrongTries > 0 || replays > 0) c = minOf(c, if (partial) 0.75 else 0.5)
        if (isTest && (wrongTries > 0 || hintsUsed > 0)) c = 0.0
        return c
    }

    /**
     * The position to attach when he opens Nadeem from this step (null: the step has no board). Nothing is blocked,
     * not even in a test; it only counts as help for a step that is still open.
     */
    fun askAboutPosition(): String? {
        val s = _state.value
        if (s.phase != LessonPhase.STEP || !s.hasBoard) return null
        if (s.status != StepStatus.DONE) askedCoach = true
        return s.explore?.fen ?: s.board.fen
    }

    internal fun coachAttachment(label: String): CoachAttachment? {
        val s = state.value
        if (s.phase != LessonPhase.STEP || !s.hasBoard) return null
        val own = steps[index].own
        val explored = s.explore?.tried
        val tried = s.tried.takeIf { s.explore == null }
        val move = explored?.uci ?: tried?.uci
        val context = explored?.context ?: tried?.context
        val fen = explored?.fenBefore ?: tried?.fenBefore ?: s.explore?.fen ?: s.board.fen
        val line = explored?.let { t ->
            val path = s.explore?.model?.pathNodes().orEmpty().mapNotNull { it.move }
            path.dropWhile { it != t }.map { it.uci }
        } ?: tried?.line.orEmpty()
        val verified = context?.facts?.filterIsInstance<io.miro.shah.core.analysis.EngineFact>()
            ?.firstOrNull()?.reply?.uci
        return lessonAttachment(fen, label, s.orientation)?.copy(
            gameId = own?.gameKey, ply = own?.ply, moveUci = move, moveContext = context,
            line = if (line.size > 1 || move == null) line else listOf(move) + verified.orEmpty(),
        )
    }

    // ------------------------------------------------------------------------------------------------ free board

    /** «خلّيني أجرب»: any legal move of either colour from what is on the board, before or after answering. */
    fun explore() {
        val s = _state.value
        if (s.phase != LessonPhase.STEP || !s.hasBoard || s.explore != null) return
        // Seeing hidden pieces again is help, like «look again».
        if (current.type == StepType.VISUALISE && s.status != StepStatus.DONE) replays++
        if (trailEnd.fen == s.board.fen) explorer.open(trailStart.fen, trail.toList()) else explorer.open(s.board.fen)
    }

    /** «رجوع للدرس»: the lesson is exactly where he left it. */
    fun backToLesson() = explorer.close()

    fun followGuidedLine() {
        val state = _state.value
        val board = state.explore ?: return
        val depth = board.guidedPrefix(state.guidedLine)
        if (depth != board.cursor) explorer.toDepth(depth)
        else state.guidedLine.getOrNull(depth)?.let { explorer.play(it, engineReply = false) }
    }

    fun exploreBack() = explorer.back()
    fun exploreForward() = explorer.forward()
    fun exploreStart() = explorer.toStart()
    fun exploreGoToNode(nodeId: Int) = _state.value.explore?.let { explorer.selectNode(nodeId) }
    fun reopenBranch(branch: ExploreUi, nodeId: Int) = explorer.reopen(branch, nodeId)

    fun explorePlayBest() = explorer.playBest()
    fun toggleAutoReply() = explorer.toggleAutoReply()

    /** Draws his best move at the step's own position. Before the step is solved this is help, like a hint. */
    fun showMyBest() {
        if (_state.value.explore == null) return
        bestShown = true
        if (_state.value.status != StepStatus.DONE) askedCoach = true
        explorer.redraw()
    }

    /** The opponent's reply or threat on the lesson board, kept up to date until switched off. */
    fun toggleThreat() {
        val on = !_state.value.threatOn
        opponentJob?.cancel()
        _state.update { it.copy(threatOn = on, noThreat = false, opponent = emptyList()) }
        if (on) refreshOpponent()
    }

    /** True when his best move at [p] is what the open step asks for. */
    private fun givesAway(p: Position): Boolean {
        if (bestShown || _state.value.status == StepStatus.DONE) return false
        val s = current
        val asked = HashSet<String>()
        asked += position.key
        if (s.fen != null) {
            var line = CourseRules.start(s)
            asked += line.key
            for (uci in s.solution) {
                line = line.play(uci)
                asked += line.key
            }
        }
        return p.key in asked
    }

    private fun refreshOpponent() {
        if (lab == null) return
        val fen = _state.value.board.fen
        val you = _state.value.orientation
        opponentJob?.cancel()
        opponentJob = viewModelScope.launch {
            val read = read(fen) ?: return@launch
            if (_state.value.board.fen != fen) return@launch
            val arrows = labArrows(fen, read, you, hideMine = true)
            _state.update { it.copy(opponent = arrows, noThreat = it.threatOn && arrows.isEmpty()) }
        }
    }

    /** Classes the move he just tried; the words and badge arrive when the engine has looked. */
    private fun assess(
        before: Position, uci: String, reply: List<String> = emptyList(),
        wrong: Boolean = true, continuation: List<String> = emptyList(),
    ) {
        val token = ++attempt
        tryJob?.cancel()
        val own = steps[index].own
        val you = state.value.orientation
        val child = before.play(uci)
        val line = own?.bestLine?.takeIf { it.firstOrNull() == uci }
            ?: continuation.ifEmpty { listOf(uci) + reply }
        val stored = own?.engineFact
        val bestCause = own?.bestCause?.takeIf { it.line.uci.first() == uci }
            ?.copy(role = io.miro.shah.core.analysis.Role.PLAYED)
        val gameMove = own?.playedUci?.takeUnless { it == uci }?.takeIf { before.isLegal(it) }
        val storedAlternative = gameMove?.let { gameUci ->
            stored?.reply?.takeIf { it.startFen == before.play(gameUci).fen }?.let {
                VerifiedLine.of(before, listOf(gameUci) + it.uci)
            }?.let { MoveAlternative(it, stored.winPlayed, fromGame = true) }
        }
        val context = if (!wrong || reply.isNotEmpty()) MoveContext(
            before.fen, uci, when {
                wrong -> Verdict.MISTAKE
                uci == own?.moves?.firstOrNull() || child.isCheckmate -> Verdict.BEST
                else -> null
            },
            facts = listOfNotNull(bestCause), continuation = line, you = you, alternatives = listOfNotNull(storedAlternative),
            winPlayed = stored?.winBest?.takeIf { uci == own?.moves?.firstOrNull() },
        ) else null
        val tried = TriedUi(uci, san(before, uci), wrong = wrong, fenBefore = before.fen, line = line, context = context)
        _state.update { it.copy(tried = tried, badge = null) }
        if (lab == null) return
        tryJob = viewModelScope.launch {
            val first = read(before.fen, threat = false) ?: return@launch
            val second = read(child.fen, threat = false) ?: return@launch
            val liveAlternative = gameMove?.let { gameUci ->
                val gameChild = before.play(gameUci)
                val candidate = first.record?.lines?.firstOrNull { it.firstMove == gameUci }?.takeIf { it.pv.size > 1 }
                val next = if (candidate == null) read(gameChild.fen, threat = false)?.record?.best else null
                val pv = candidate?.pv ?: listOf(gameUci) + next?.pv.orEmpty()
                val score = (candidate ?: next)?.score
                VerifiedLine.of(before, pv.take(8))?.takeIf { it.size > 1 }
                    ?.let { MoveAlternative(it, score?.let { WinChance.forSide(it, you) }, fromGame = true) }
            }
            val r = LessonJudge.judge(before.fen, uci, first, second, you, reply, liveAlternative ?: storedAlternative)
            if (token != attempt) return@launch
            val verified = r.context?.let { it.copy(facts = it.facts + listOfNotNull(bestCause)) }
            val judged = tried.copy(quality = r.quality, evaluation = r.evaluation, context = verified ?: context)
            _state.update { it.copy(tried = judged, badge = badgeFor(judged)) }
        }
    }

    private suspend fun read(fen: String, threat: Boolean = true): LabEval? = try {
        lab?.read(fen, _state.value.orientation, threat)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** The badge stays on his piece while the board shows it. */
    private fun badgeFor(t: TriedUi?): Pair<Int, MoveQuality>? {
        val quality = t?.quality ?: return null
        val i = trail.indexOf(t.uci)
        if (i < 0) return null
        val to = Move.parse(t.uci)!!.to
        if (trail.drop(i + 1).any { Move.parse(it)!!.to == to }) return null
        return to to quality
    }

    private fun finishStep(earned: Double) {
        val s = current
        val credit = if (askedCoach) minOf(earned, if (isTest) 0.0 else 0.5) else earned
        val key = steps[index].key
        _state.update { it.copy(status = StepStatus.DONE, canReveal = false) }
        if (s.type != StepType.CONCEPT) credits[key] = credit
        persist()
        if (s.type == StepType.FIND_MOVE && s.drill?.fsrsCard == true) {
            val rating = Ratings.fromAttempt(found = credit > 0.0 || askedCoach, hintUsed = hintsUsed > 0 || askedCoach, revealed = revealed, retried = wrongTries > 0)
            val ref = steps[index].ref
            viewModelScope.launch { safely { ports.grade(ref, lesson.patterns.firstOrNull(), rating) } }
        }
    }

    /** Where to resume: after the current step. */
    private fun persist() {
        val next = index + 1
        val snapshot = LinkedHashMap(credits)
        if (next >= steps.size) return // the summary stores the finished run
        saveProgress { ports.save(lessonId) { it.copy(step = next, credits = snapshot) } }
    }

    private suspend fun safely(block: suspend () -> Unit) {
        try {
            block()
            _state.update { it.copy(saveError = false) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            _state.update { it.copy(saveError = true) }
        }
    }

    fun next() {
        if (_state.value.phase != LessonPhase.STEP || _state.value.status != StepStatus.DONE) return
        val state = _state.value
        if (state.guidedLine.isNotEmpty() &&
            state.explore?.guidedPrefix(state.guidedLine) != state.guidedLine.size) return
        // Concept cards are already marked done on display, so they never enter finishStep.
        if (current.type == StepType.CONCEPT) persist()
        advance()
    }

    private fun advance() {
        if (index + 1 < steps.size) start(index + 1) else finishLesson()
    }

    private var progressSave: Job? = null

    private fun saveProgress(write: suspend () -> Unit) {
        val previous = progressSave
        progressSave = viewModelScope.launch {
            previous?.join()
            safely(write)
        }
    }

    internal fun afterCompletionSaved(next: () -> Unit) {
        viewModelScope.launch {
            progressSave?.join()
            next()
        }
    }

    private fun finishLesson() {
        job?.cancel()
        explorer.close()
        val graded = steps.filter { it.step.type != StepType.CONCEPT }
        val score = if (graded.isEmpty()) 1.0 else graded.sumOf { credits[it.key] ?: 0.0 } / graded.size
        val mark = lesson.test?.passFirstTry ?: 0.8
        val clean = graded.count { (credits[it.key] ?: 0.0) >= 1.0 }
        // A test counts first tries only (credit is 1 or 0 there).
        val firstTry = if (graded.isEmpty()) 1.0 else clean.toDouble() / graded.size
        val passed = if (isTest) (firstTry * 100).roundToInt() >= (mark * 100).roundToInt() else skipped.isEmpty()
        // Counted from the run's credits, so steps answered before a resume are included.
        val cards = steps.count { it.step.type == StepType.FIND_MOVE && it.step.drill?.fsrsCard == true && it.key in credits }
        val summary = LessonSummary(graded.size, clean, if (isTest) firstTry else score, isTest, passed, mark, skipped.size,
            catalog.nextLesson(lessonId)?.id, cards)
        _state.update { it.copy(phase = LessonPhase.SUMMARY, summary = summary) }
        val snapshot = LinkedHashMap(credits)
        saveProgress {
            val now = System.currentTimeMillis()
            ports.save(lessonId) {
                it.copy(
                    step = 0, credits = snapshot, runs = it.runs + 1,
                    completedAt = it.completedAt ?: now.takeIf { passed },
                    bestScore = if (isTest) maxOf(it.bestScore ?: 0.0, firstTry) else it.bestScore,
                    passed = it.passed || (isTest && passed),
                )
            }
            if (passed) trained()
        }
    }

    /** R7: the lesson's habit is now "trained" for "did it repeat?"; a finished course also starts its proof. */
    private suspend fun trained() {
        lesson.patterns.firstOrNull()?.let { ports.markTrained(it) }
        val course = catalog.mapCourse(lesson.courseId) ?: return
        val pattern = course.proofPattern ?: return
        val done = ports.allProgress()
        if (course.lessons.all { done[it.id]?.done == true }) ports.markTrained(pattern)
    }

    /** The whole lesson again, now. */
    fun restartLesson() {
        if (steps.isEmpty()) return
        credits.clear(); skipped.clear()
        start(0)
    }

    companion object {
        private const val DEFAULT_MAX_DROP = 5.0
        private val DEFAULT_CREDIT = listOf(1.0, 0.75, 0.5, 0.25, 0.0)
        private val REVEALABLE = setOf(StepType.FIND_MOVE, StepType.TAP_SQUARES, StepType.SELECT_MOVES, StepType.CHOOSE, StepType.FIND_PLAN, StepType.VISUALISE)
    }
}

internal fun lessonResumeStep(saved: LessonProgress?, stepCount: Int): Int =
    (saved?.step ?: 0).coerceIn(0, (stepCount - 1).coerceAtLeast(0))

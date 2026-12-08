package io.miro.shah.feature.learn

import android.content.res.AssetManager
import io.miro.shah.core.analysis.Board
import io.miro.shah.core.chess.Pgn
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.Squares
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** Where the course files come from (assets in the app, the source folder in tests). */
interface CourseSource {
    fun list(): List<String>
    fun read(name: String): String
}

class AssetCourseSource(private val assets: AssetManager, private val dir: String = "courses") : CourseSource {
    override fun list(): List<String> = assets.list(dir).orEmpty().toList()
    override fun read(name: String): String = assets.open("$dir/$name").bufferedReader(Charsets.UTF_8).use { it.readText() }
}

/** The ladder and the playable lessons. [broken] lists course files that could not be read (shown as an error, not hidden). */
data class Catalog(val map: CourseMap, val courses: Map<String, Course>, val broken: List<String> = emptyList()) {
    private val lessonsById: Map<String, Lesson> = courses.values.flatMap { it.lessons }.associateBy { it.id }

    fun lesson(id: String): Lesson? = lessonsById[id]
    fun mapCourse(id: String): MapCourse? = stageOf(id)?.courses?.firstOrNull { it.id == id }

    /** The foundation-to-advanced ladder is separate from the always-available opening courses. */
    fun stageOf(courseId: String): MapStage? = map.stages.firstOrNull { s -> s.courses.any { it.id == courseId } }
        ?: map.openingLibrary?.takeIf { stage -> stage.courses.any { it.id == courseId } }
    val lessonCount: Int get() = lessonsById.size

    /** `<lesson id>/<step id>` → the lesson and step. */
    fun step(ref: String): Pair<Lesson, Step>? {
        val lesson = lesson(ref.substringBefore('/')) ?: return null
        val step = lesson.steps.firstOrNull { it.id == ref.substringAfter('/') } ?: return null
        return lesson to step
    }

    /** The next written lesson after [id] in the same course, if any. */
    fun nextLesson(id: String): Lesson? {
        val ids = mapCourse(id.substringBeforeLast('.'))?.lessons?.map { it.id } ?: return null
        return ids.drop(ids.indexOf(id) + 1).firstNotNullOfOrNull(::lesson)
    }
}

/** The authored sequence as played, with each drill reference expanded into its own step. */
internal data class PlayStep(val key: String, val ref: String, val step: Step, val own: OwnPosition? = null)

internal fun Catalog.playSteps(lesson: Lesson): List<PlayStep> = lesson.steps.flatMap { step ->
    if (step.type != StepType.DRILL) listOf(PlayStep(step.id, "${lesson.id}/${step.id}", step))
    else step.fromSteps.mapNotNull { ref -> this.step(ref)?.let { (_, target) ->
        PlayStep("${step.id}:$ref", ref, target)
    } }
}

object CourseParser {
    private val JSON = Json { ignoreUnknownKeys = true }
    const val MAP_FILE = "course-map.json"

    fun map(text: String): CourseMap = JSON.decodeFromString(CourseMap.serializer(), text)
        .also { require(it.schema == "shah.coursemap/1") { "unknown course map schema ${it.schema}" } }

    fun course(text: String): Course = JSON.decodeFromString(Course.serializer(), text)
        .also { require(it.schema == "shah.course/1") { "unknown course schema ${it.schema}" } }

    fun load(source: CourseSource): Catalog {
        val map = map(source.read(MAP_FILE))
        val courses = LinkedHashMap<String, Course>()
        val broken = ArrayList<String>()
        source.list().filter { it.endsWith(".json") && it != MAP_FILE }.sorted().forEach { name ->
            runCatching { course(source.read(name)) }.onSuccess { courses[it.id] = it }.onFailure { broken += name }
        }
        return Catalog(map, courses, broken)
    }
}

/** Loads the catalog once per process (off the main thread). A failed load is not cached, so "try again" works. */
class CourseRepository(private val source: CourseSource, private val io: CoroutineDispatcher = Dispatchers.IO) {
    private val mutex = Mutex()
    @Volatile private var cached: Catalog? = null

    suspend fun catalog(): Catalog = cached ?: mutex.withLock {
        cached ?: withContext(io) { CourseParser.load(source) }.also { cached = it }
    }
}

/**
 * The rules-only checks of a lesson (no engine): positions valid, every move legal, quiz answers recomputed from the
 * board, texts in both languages, references resolvable. CourseContentTest runs them on every bundled lesson; the
 * player runs them when a lesson opens, so a broken file shows an error instead of teaching something false.
 * Engine and tablebase checks are in tools/content/validate_courses.py.
 */
object CourseRules {

    fun problems(course: Course, lesson: Lesson): List<String> {
        val out = ArrayList<String>()
        if (lesson.courseId != course.id) out += "${lesson.id}: not part of ${course.id}"
        texts(out, lesson.id, lesson.title, lesson.goal)
        if (lesson.steps.isEmpty()) out += "${lesson.id}: no steps"
        if (lesson.steps.map { it.id }.distinct().size != lesson.steps.size) out += "${lesson.id}: step ids repeat"
        lesson.steps.forEach { step ->
            val where = "${lesson.id}/${step.id}"
            runCatching { check(out, where, course, step) }.onFailure { out += "$where: ${it.message}" }
        }
        return out
    }

    private fun texts(out: MutableList<String>, where: String, vararg t: LText?) {
        t.filterNotNull().forEach { if (it.ar.isNullOrBlank() || it.en.isBlank()) out += "$where: missing ar/en text" }
    }

    /** The position the learner starts the step from (after the opponent's [Step.setupMove]). */
    fun start(step: Step): Position {
        val p = Position.fromFen(requireNotNull(step.fen) { "no fen" })
        return step.setupMove?.let(p::play) ?: p
    }

    private fun line(start: Position, uci: List<String>) = uci.fold(start) { p, m -> p.play(m) }

    private fun check(out: MutableList<String>, where: String, course: Course, step: Step) {
        fun fail(m: String) { out += "$where: $m" }
        if (step.type !in StepType.ALL) { fail("unknown step type ${step.type}"); return }
        texts(out, where, step.prompt, step.text, step.explain)
        step.hints.forEach { texts(out, where, it.text) }
        step.options.forEach { texts(out, where, it.text) }
        step.items.forEach { texts(out, where, it.text) }
        step.refutations.forEach { texts(out, where, it.text) }
        step.perPlyExplain.values.forEach { texts(out, where, it) }
        step.question?.let { texts(out, where, it.prompt) }
        // A rule card or a general question may have no position.
        val boardless = step.fen == null && (step.type == StepType.CONCEPT || step.type == StepType.CHOOSE)
        if (step.type == StepType.CONCEPT && step.solution.isNotEmpty()) {
            if (boardless) fail("guided concept needs a board")
            if (step.perPlyExplain.keys != step.solution.indices.map { (it + 1).toString() }.toSet()) {
                fail("guided concept needs one explanation per move")
            }
        }
        if (boardless && step.type == StepType.CHOOSE && step.options.count { it.correct } != 1) fail("needs exactly one correct option")
        if (!boardless && step.type != StepType.GUESS_MOVE && step.type != StepType.DRILL) {
            val p = start(step)
            step.arrows.forEach { Squares.sq(it.from); Squares.sq(it.to) }
            step.highlights.forEach { h -> h.squares().forEach(Squares::sq) }
            step.hints.forEach { h -> h.square?.let(Squares::sq) }
            when (step.type) {
                StepType.CONCEPT -> line(p, step.solution)
                StepType.FIND_MOVE -> {
                    if (step.solution.isEmpty()) fail("no solution")
                    line(p, step.solution)
                    val acc = step.accept
                    (acc?.moves.orEmpty() + acc?.okNotIdea.orEmpty()).forEach { if (!p.isLegal(it)) fail("accepted move $it is illegal") }
                    step.refutations.forEach { r ->
                        if (r.line.firstOrNull() != r.move) fail("refutation line does not start with ${r.move}")
                        line(p, r.line)
                        if (r.move in acc?.moves.orEmpty() || r.move == step.solution.first()) fail("refuted move ${r.move} is accepted")
                        placeholders(out, where, r.text, step.solution.size, r.line.size)
                    }
                    step.explain?.let { placeholders(out, where, it, step.solution.size, 0) }
                }
                StepType.TAP_SQUARES -> tap(out, where, p, requireNotNull(step.answer) { "no answer" })
                StepType.SELECT_MOVES -> {
                    val a = requireNotNull(step.answer) { "no answer" }
                    val computed = when (a.rule) {
                        "all_checks" -> p.legalMoves().filter { p.play(it).inCheck }.map { it.uci }.toSet()
                        "all_captures" -> p.legalMoves().filter { Board.isCapture(p, it) }.map { it.uci }.toSet()
                        else -> { fail("unknown select rule ${a.rule}"); return }
                    }
                    if (computed != a.moves.toSet()) fail("moves ${a.moves.sorted()} but the board gives ${computed.sorted()}")
                }
                StepType.CHOOSE -> if (step.options.count { it.correct } != 1) fail("needs exactly one correct option")
                StepType.SAFE_OR_NOT -> {
                    if (step.items.isEmpty()) fail("no candidates")
                    step.items.forEach {
                        if (!p.isLegal(it.candidate)) fail("candidate ${it.candidate} is illegal")
                        if (it.answer != "safe" && it.answer != "unsafe") fail("answer ${it.answer}")
                        line(p, it.refutation)
                    }
                }
                StepType.FIND_PLAN -> {
                    if (step.options.count { it.correct } != 1) fail("needs exactly one correct plan")
                    step.options.forEach { o -> o.firstMoves.forEach { if (!p.isLegal(it)) fail("plan move $it is illegal") } }
                    if (step.options.any { it.correct && it.firstMoves.isEmpty() }) fail("the right plan has no first move")
                }
                StepType.PLAYOUT -> {
                    val goal = requireNotNull(step.goal) { "no goal" }
                    val opponent = requireNotNull(step.opponent) { "no opponent" }
                    if (goal.type !in PLAYOUT_GOALS) fail("unknown goal ${goal.type}")
                    if (opponent.tablebase != null && !Tablebase.covers(p)) fail("no tablebase for this material")
                    if (opponent.tablebase == null && opponent.engine == null) fail("no opponent")
                    if (p.legalMoves().isEmpty()) fail("the game is already over")
                }
                StepType.VISUALISE -> {
                    if (step.movesSpoken.isEmpty()) fail("no moves")
                    val end = line(p, step.movesSpoken)
                    tap(out, where, end, requireNotNull(step.question) { "no question" }.answer)
                }
            }
        }
        if (step.type == StepType.GUESS_MOVE) {
            val game = Pgn.readGame(requireNotNull(step.game) { "no game" }.pgn, allowUnfinished = true)
            if (step.askPlies.isEmpty() || step.askPlies.any { it !in game.moves.indices }) fail("asked plies outside the game")
            if (step.askPlies != step.askPlies.sorted().distinct()) fail("asked plies must ascend")
            val side = step.orientation
            if (step.askPlies.any { (it % 2 == 0) != (side != "black") }) fail("asked plies must be the learner's moves")
            step.perPlyExplain.keys.forEach { if (it.toIntOrNull() !in step.askPlies) fail("explanation for ply $it which is not asked") }
        }
        if (step.type == StepType.DRILL) {
            if (step.fromSteps.isEmpty()) fail("nothing to drill")
            step.fromSteps.forEach { ref ->
                val target = course.lessons.firstOrNull { it.id == ref.substringBefore('/') }?.steps?.firstOrNull { it.id == ref.substringAfter('/') }
                if (target?.type != StepType.FIND_MOVE) fail("drill reference $ref is not a find_move step of this course")
            }
        }
    }

    private fun placeholders(out: MutableList<String>, where: String, t: LText, sol: Int, ref: Int) {
        listOfNotNull(t.ar, t.en).forEach { text ->
            Placeholders.indexes(text).forEach { (kind, n) ->
                if (n >= if (kind == "sol") sol else ref) out += "$where: placeholder {$kind$n} out of range"
            }
        }
    }

    private fun tap(out: MutableList<String>, where: String, p: Position, a: Answer) {
        a.squares.forEach(Squares::sq)
        a.partial.forEach { (square, text) -> Squares.sq(square); texts(out, where, text) }
        if (a.squares.isEmpty()) { out += "$where: no squares"; return }
        val computed = answerSquares(p, a) ?: return
        if (computed != a.squares.toSet()) out += "$where: squares ${a.squares.sorted()} but the board gives ${computed.sorted()}"
    }

    /** The squares a rule gives on [p]; null for rules that cannot be recomputed here (`listed`, `key_squares`, …). */
    fun answerSquares(p: Position, a: Answer): Set<String>? {
        val color = when (a.color) { "white" -> Side.WHITE; "black" -> Side.BLACK; else -> null }
        fun pieces(side: Side) = (0 until 64).filter { p[it]?.side == side && p[it]!!.kind != io.miro.shah.core.chess.PieceKind.KING }
        return when (a.rule) {
            "attacked_and_undefended" -> pieces(requireNotNull(color))
                .filter { Board.attackers(p, it, color.opposite).isNotEmpty() && Board.attackers(p, it, color).isEmpty() }
            "attacked" -> pieces(requireNotNull(color)).filter { Board.attackers(p, it, color.opposite).isNotEmpty() }
            "undefended" -> pieces(requireNotNull(color)).filter { Board.attackers(p, it, color).isEmpty() }
            "attacks_from" -> Board.attacks(p, Squares.sq(requireNotNull(a.from)))
            "attacked_twice" -> pieces(requireNotNull(color)).filter { Board.attackers(p, it, color.opposite).size >= 2 }
            "attacked_by_square" -> {
                val from = Squares.sq(requireNotNull(a.from))
                Board.attacks(p, from).filter { p[it]?.side == color }
            }
            "piece_moves_not_attacked" -> {
                val from = Squares.sq(requireNotNull(a.pieceSquare))
                val me = requireNotNull(p[from]).side
                p.legalMoves().filter { it.from == from }.filter { Board.attackers(p.play(it), it.to, me.opposite).isEmpty() }.map { it.to }
            }
            else -> null
        }?.map(Squares::name)?.toSet()
    }

    private val PLAYOUT_GOALS = setOf("mate", "draw", "hold_eval", "promote_keep_win", "no_error")
}

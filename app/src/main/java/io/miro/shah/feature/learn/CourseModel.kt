package io.miro.shah.feature.learn

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/*
 * The content format of the courses (assets/courses):
 *  - course-map.json (`shah.coursemap/1`): the ladder: stages → courses → chapters → lesson ids and titles. A lesson
 *    that is in the map but in no course file is shown on the path as "not written yet".
 *  - <course id>.json (`shah.course/1`, the curriculum's lesson.schema.json): the playable lessons.
 * Adding content = adding or extending a course file; no code changes. CourseContentTest checks every file.
 */

@Serializable
data class LText(val ar: String? = null, val en: String) {
    fun get(arabic: Boolean): String = if (arabic) ar ?: en else en
}

@Serializable
data class CourseMap(
    val schema: String,
    val tracks: List<MapTrack> = emptyList(),
    val stages: List<MapStage>,
    @SerialName("opening_library") val openingLibrary: MapStage? = null,
)

@Serializable
data class MapTrack(val id: String, val title: LText)

@Serializable
data class MapStage(val id: String, val band: String, val title: LText, val courses: List<MapCourse>)

@Serializable
data class MapCourse(
    val id: String,
    val track: String,
    val title: LText,
    val prerequisites: List<String> = emptyList(),
    val chapters: List<MapChapter>,
    /** The game pattern whose absence in his real games proves the course (null: no detector can prove it yet). */
    @SerialName("proof_pattern") val proofPattern: String? = null,
) {
    val lessons: List<MapLesson> get() = chapters.flatMap { it.lessons }
}

@Serializable
data class MapChapter(val title: LText, val lessons: List<MapLesson>)

@Serializable
data class MapLesson(val id: String, val title: LText)

@Serializable
data class Course(
    val schema: String,
    val id: String,
    val stage: String,
    val track: String,
    val title: LText,
    val summary: LText? = null,
    val prerequisites: List<String> = emptyList(),
    val patterns: List<String> = emptyList(),
    val lessons: List<Lesson>,
)

@Serializable
data class LessonTest(
    @SerialName("no_hints") val noHints: Boolean = true,
    @SerialName("pass_first_try") val passFirstTry: Double = 0.8,
)

@Serializable
data class Lesson(
    val id: String,
    val title: LText,
    val goal: LText,
    /** `test`, `playout`, `plan` or null. */
    val kind: String? = null,
    val patterns: List<String> = emptyList(),
    val test: LessonTest? = null,
    val steps: List<Step>,
) {
    val isTest: Boolean get() = kind == "test"
    val courseId: String get() = id.substringBeforeLast('.')
}

object StepType {
    const val CONCEPT = "concept"
    const val FIND_MOVE = "find_move"
    const val TAP_SQUARES = "tap_squares"
    const val SELECT_MOVES = "select_moves"
    const val CHOOSE = "choose"
    const val SAFE_OR_NOT = "safe_or_not"
    const val FIND_PLAN = "find_plan"
    const val PLAYOUT = "playout"
    const val GUESS_MOVE = "guess_move"
    const val VISUALISE = "visualise"
    const val DRILL = "drill"
    val ALL = setOf(CONCEPT, FIND_MOVE, TAP_SQUARES, SELECT_MOVES, CHOOSE, SAFE_OR_NOT, FIND_PLAN, PLAYOUT, GUESS_MOVE, VISUALISE, DRILL)
}

/** Marked squares: one [square], a whole [rank] or [file], or a [box] given by two opposite corners. */
@Serializable
data class Highlight(
    val square: String? = null,
    val rank: Int? = null,
    val file: String? = null,
    val box: List<String> = emptyList(),
    val kind: String = "",
) {
    /** Square names; throws on a malformed highlight. */
    fun squares(): List<String> {
        val files = 'a'..'h'
        return when {
            square != null -> listOf(square)
            rank != null -> files.map { "$it$rank" }.also { require(rank in 1..8) }
            file != null -> (1..8).map { "$file$it" }.also { require(file.length == 1 && file[0] in files) }
            else -> {
                require(box.size == 2) { "empty highlight" }
                val (x, y) = box
                (minOf(x[0], y[0])..maxOf(x[0], y[0])).flatMap { f -> (minOf(x[1], y[1])..maxOf(x[1], y[1])).map { r -> "$f$r" } }
            }
        }
    }
}

@Serializable
data class StepArrow(val from: String, val to: String, val kind: String = "")

@Serializable
data class AcceptRule(
    @SerialName("max_winpct_drop") val maxDrop: Double? = null,
    /** `tablebase`: accept every move that keeps the result. `exact`: only the listed moves (reading notation). */
    val judge: String? = null,
)

@Serializable
data class Accept(
    val moves: List<String> = emptyList(),
    val rule: AcceptRule? = null,
    /** Good moves that are not the lesson's idea: partial credit and a message. */
    @SerialName("ok_not_idea") val okNotIdea: List<String> = emptyList(),
)

@Serializable
data class Refutation(val move: String, val line: List<String>, val text: LText)

@Serializable
data class Hint(
    val level: Int,
    /** `text`, `piece`, `square`, `file` or `reveal`. */
    val kind: String,
    val text: LText? = null,
    val square: String? = null,
    val file: String? = null,
)

@Serializable
data class Answer(
    val rule: String,
    val squares: List<String> = emptyList(),
    val moves: List<String> = emptyList(),
    val color: String? = null,
    @SerialName("piece_square") val pieceSquare: String? = null,
    val from: String? = null,
    val pawn: String? = null,
    /** tap_squares: squares that are nearly right (attacked but defended), each with its own explanation. */
    val partial: Map<String, LText> = emptyMap(),
)

@Serializable
data class ChoiceOption(val id: String, val text: LText, val correct: Boolean, @SerialName("first_moves") val firstMoves: List<String> = emptyList())

@Serializable
data class SafeItem(val candidate: String, val answer: String, val refutation: List<String> = emptyList(), val text: LText? = null)

@Serializable
data class Opponent(
    val engine: String? = null,
    @SerialName("skill_level") val skillLevel: Int? = null,
    /** `longest_resistance` or `best`. */
    val tablebase: String? = null,
)

@Serializable
data class PlayGoal(
    /** `mate`, `draw`, `hold_eval`, `promote_keep_win` or `no_error`. */
    val type: String,
    @SerialName("max_moves") val maxMoves: Int? = null,
    val moves: Int? = null,
    @SerialName("min_cp") val minCp: Int? = null,
    @SerialName("max_takebacks") val maxTakebacks: Int? = null,
)

@Serializable
data class ModelGame(val white: String, val black: String, val event: String? = null, val year: Int? = null, val pgn: String, val license: String? = null)

@Serializable
data class VisualQuestion(val type: String, val prompt: LText, val answer: Answer)

@Serializable
data class DrillFlag(@SerialName("fsrs_card") val fsrsCard: Boolean = false)

/** One step. [type] decides which of the optional fields are used (see the curriculum's §2.2 table). */
@Serializable
data class Step(
    val type: String,
    val id: String,
    val fen: String? = null,
    @SerialName("setup_move") val setupMove: String? = null,
    val orientation: String? = null,
    val prompt: LText? = null,
    val text: LText? = null,
    val arrows: List<StepArrow> = emptyList(),
    val highlights: List<Highlight> = emptyList(),
    val solution: List<String> = emptyList(),
    val accept: Accept? = null,
    val refutations: List<Refutation> = emptyList(),
    val hints: List<Hint> = emptyList(),
    @SerialName("hint_credit") val hintCredit: List<Double> = emptyList(),
    val explain: LText? = null,
    val answer: Answer? = null,
    val options: List<ChoiceOption> = emptyList(),
    val items: List<SafeItem> = emptyList(),
    /** An object for safe_or_not thresholds and play-outs, a word ("exact_set") for quizzes. */
    val judge: JsonElement? = null,
    val claim: JsonObject? = null,
    val opponent: Opponent? = null,
    val goal: PlayGoal? = null,
    val coach: JsonObject? = null,
    val drill: DrillFlag? = null,
    val game: ModelGame? = null,
    @SerialName("ask_plies") val askPlies: List<Int> = emptyList(),
    @SerialName("per_ply_explain") val perPlyExplain: Map<String, LText> = emptyMap(),
    @SerialName("show_ms") val showMs: Long? = null,
    @SerialName("moves_spoken") val movesSpoken: List<String> = emptyList(),
    val question: VisualQuestion? = null,
    /** drill: `<lesson id>/<step id>` of find_move steps of the same course. */
    @SerialName("from_steps") val fromSteps: List<String> = emptyList(),
)

/** What a refutation or explanation text says where it names a move. */
object Placeholders {
    // Android's regex engine needs the closing brace escaped too (desktop Java does not, so unit tests cannot tell).
    private val pattern = Regex("\\{(sol|ref\\.)(\\d+)\\}")

    /** Replaces `{solN}` / `{ref.N}` with [sol] / [ref] (SAN, already isolated for bidi). Unknown indexes are dropped. */
    fun fill(text: String, sol: List<String>, ref: List<String> = emptyList()): String =
        pattern.replace(text) { m ->
            val list = if (m.groupValues[1] == "sol") sol else ref
            list.getOrNull(m.groupValues[2].toInt()) ?: ""
        }

    fun indexes(text: String): List<Pair<String, Int>> = pattern.findAll(text).map { it.groupValues[1] to it.groupValues[2].toInt() }.toList()
}

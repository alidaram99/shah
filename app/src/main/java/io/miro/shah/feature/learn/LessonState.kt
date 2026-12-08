package io.miro.shah.feature.learn

import io.miro.shah.core.coach.agent.CoachAttachment
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.coachmode.MoveContext
import io.miro.shah.core.designsystem.MoveQuality
import io.miro.shah.core.designsystem.components.Evaluation
import io.miro.shah.feature.today.ArrowUi
import io.miro.shah.feature.today.BoardUi

/** Where the lesson screen is. */
enum class LessonPhase {
    LOADING,
    /** The lesson is on the path but no course file has it yet. */
    MISSING,
    /** The course file could not be read or fails the rules checks. */
    BROKEN,
    STEP,
    SUMMARY,
}

enum class StepStatus {
    /** The learner acts. */
    ASKING,
    /** The engine is checking, or the opponent is moving. */
    BUSY,
    /** Wrong, and he can try again. */
    RETRY,
    /** Finished: "Continue". */
    DONE,
}

/** What the board takes from the learner in this step. */
enum class BoardInput { NONE, MOVE, TAP }

enum class Tone { PLAIN, GOOD, BAD }

enum class NoteKind {
    CORRECT, ALSO_GOOD, NOT_IDEA, WRONG, WRONG_REPLY, ANSWER_WAS, ANSWER_SQUARES,
    TAP_MISSED, TAP_EXTRA, FOUND_SOME, NOT_IN_SET, ALREADY,
    NO_ENGINE, KEEP_GOING,
    PLAN_PLAY, PLAN_WRONG, PLAN_OTHER_MOVE, CHOICE_WRONG,
    SAFE_RIGHT, SAFE_WRONG,
    GUESS_GAME_MOVE, GUESS_AS_GOOD, GUESS_CLOSE, GUESS_OTHER,
    PLAY_MATE, PLAY_DRAW, PLAY_PROMOTED, PLAY_HELD, PLAY_CLEAN,
    PLAY_STALEMATE, PLAY_LOST_RESULT, PLAY_TOO_LONG, PLAY_EVAL, PLAY_HANGS, PLAY_ALLOWS, PLAY_MATED, PLAY_DRAWN,
}

/** One line of feedback under the board. Moves are SAN of lines checked by the rules, never free text. */
sealed interface LessonMessage {
    val tone: Tone

    /** Text from the course file, with its `{solN}` / `{ref.N}` places filled by [sol] / [ref]. */
    data class Authored(val text: LText, val sol: List<String> = emptyList(), val ref: List<String> = emptyList(), override val tone: Tone = Tone.PLAIN) : LessonMessage

    data class Note(val kind: NoteKind, override val tone: Tone, val san: String = "", val count: Int = 0, val total: Int = 0) : LessonMessage
}

/** The engine's view of the last move he tried on the lesson board. One at a time: a new try replaces it. */
data class TriedUi(
    val uci: String,
    val san: String,
    val quality: MoveQuality? = null,
    /** After the move, White's point of view. */
    val evaluation: Evaluation? = null,
    val context: MoveContext? = null,
    /** Not what the step asked for. */
    val wrong: Boolean = true,
    val fenBefore: String? = null,
    val line: List<String> = emptyList(),
)

data class PlayoutUi(
    /** Learner moves made. */
    val moves: Int = 0,
    /** The goal's move budget or target (0 = none). */
    val target: Int = 0,
    val goalType: String = "mate",
    val takebacksLeft: Int = 0,
    val failed: Boolean = false,
)

data class GuessUi(val asked: Int = 0, val total: Int = 0, val white: String = "", val black: String = "", val year: Int? = null, val moveLabel: String = "", val waiting: Boolean = false)

data class SafeUi(val index: Int = 0, val total: Int = 0, val san: String = "", val answered: Boolean = false)

data class LessonSummary(
    val graded: Int,
    /** Graded steps solved first try without help. */
    val clean: Int,
    val score: Double,
    val isTest: Boolean,
    val passed: Boolean,
    val passMark: Double,
    /** Play-outs skipped without success: the lesson stays unfinished. */
    val skipped: Int,
    val nextLessonId: String?,
    /** Positions of this lesson that joined his spaced reviews. */
    val cards: Int,
)

data class LessonUi(
    val phase: LessonPhase = LessonPhase.LOADING,
    val lessonId: String = "",
    val title: LText = LText(en = ""),
    val courseTitle: LText = LText(en = ""),
    val goal: LText = LText(en = ""),
    val lessonNumber: Int = 0,
    val lessonTotal: Int = 0,
    val isTest: Boolean = false,
    val stepIndex: Int = 0,
    val stepCount: Int = 0,
    val stepType: String = "",
    val stepKey: String = "",
    val prompt: LText? = null,
    val status: StepStatus = StepStatus.ASKING,
    val input: BoardInput = BoardInput.NONE,
    /** False for rule cards and general questions that have no position. */
    val hasBoard: Boolean = true,
    val board: BoardUi = BoardUi(io.miro.shah.core.chess.Position.START_FEN),
    val orientation: Side = Side.WHITE,
    /** tap_squares / highlights: squares chosen, squares shown as right, squares shown as marked. */
    val selected: Set<Int> = emptySet(),
    val marked: Set<Int> = emptySet(),
    /** visualise: the pieces are hidden and the moves are listed. */
    val hidden: Boolean = false,
    val spoken: List<String> = emptyList(),
    val looking: Boolean = false,
    val options: List<ChoiceOption> = emptyList(),
    val chosen: String? = null,
    val safe: SafeUi? = null,
    val guess: GuessUi? = null,
    val playout: PlayoutUi? = null,
    val messages: List<LessonMessage> = emptyList(),
    val hintsUsed: Int = 0,
    val hintsTotal: Int = 0,
    val canReveal: Boolean = false,
    val engineError: Boolean = false,
    val saveError: Boolean = false,
    val summary: LessonSummary? = null,
    val tried: TriedUi? = null,
    /** The class badge of [tried] on the lesson board. */
    val badge: Pair<Int, MoveQuality>? = null,
    /** The opponent's expected reply or threat on the lesson board. Never his own best move. */
    val opponent: List<ArrowUi> = emptyList(),
    /** He asked to keep the opponent's arrows on for this step. */
    val threatOn: Boolean = false,
    val noThreat: Boolean = false,
    /** The free board, when it is open. The lesson underneath stays as it was. */
    val branches: Map<String, ExploreUi> = emptyMap(),
    val explore: ExploreUi? = null,
    val guidedLine: List<String> = emptyList(),
    val guidedNotes: Map<String, LText> = emptyMap(),
)

/** What Nadeem gets from a lesson: the position, the step, and which colour is the student's (R16). */
fun lessonAttachment(fen: String?, label: String, studentSide: Side): CoachAttachment? =
    fen?.let { CoachAttachment(fen = it, label = label, studentSide = studentSide) }

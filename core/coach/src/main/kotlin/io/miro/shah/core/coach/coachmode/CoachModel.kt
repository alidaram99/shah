package io.miro.shah.core.coach.coachmode

import io.miro.shah.core.analysis.Board
import io.miro.shah.core.analysis.Fact
import io.miro.shah.core.analysis.MoveClass
import io.miro.shah.core.analysis.PieceOn
import io.miro.shah.core.analysis.VerifiedLine
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side

/**
 * Coach mode (design-majlis COACH-MODE.md): every move gets a grounded explanation at three depths, and key moments
 * run the moment dialog. Pure JVM, deterministic, no engine calls: everything comes from the stored analysis.
 */

/** The ten move classes the coach speaks about, plus FORCED (the only legal move). */
enum class Verdict {
    BRILLIANT, GREAT, BEST, EXCELLENT, GOOD, BOOK, INACCURACY, MISTAKE, MISS, BLUNDER, FORCED;

    val isError: Boolean get() = this == INACCURACY || this == MISTAKE || this == MISS || this == BLUNDER
    val isGood: Boolean get() = this == BRILLIANT || this == GREAT || this == BEST || this == EXCELLENT || this == GOOD

    companion object {
        fun of(c: MoveClass): Verdict = when (c) {
            MoveClass.BRILLIANT -> BRILLIANT
            MoveClass.GREAT -> GREAT
            MoveClass.BEST -> BEST
            MoveClass.EXCELLENT -> EXCELLENT
            MoveClass.GOOD -> GOOD
            MoveClass.INACCURACY -> INACCURACY
            MoveClass.MISTAKE -> MISTAKE
            MoveClass.MISS -> MISS
            MoveClass.BLUNDER -> BLUNDER
        }
    }
}

/**
 * Everything the coach may use about one played move. Nothing here is computed by an engine at explain time:
 * [facts] are the stored rules-verified facts (plus the stored engine fact), [bestLine] the stored engine best line.
 */
data class MoveContext(
    val fenBefore: String,
    val uci: String,
    val verdict: Verdict?,
    val facts: List<Fact> = emptyList(),
    /** The engine's best line from [fenBefore] (UCI). */
    val bestLine: List<String> = emptyList(),
    /** Win chances (mover's view, 0–100): with best play / after the played move. */
    val winBest: Double? = null,
    val winPlayed: Double? = null,
    /** The user's colour (texts say "you"/"your opponent"); null = neutral White/Black. */
    val you: Side? = null,
    /** Opening name for BOOK moves, when the source gave one. */
    val opening: String? = null,
    /** Time spent on the move, when the clock was recorded. */
    val spentMs: Long? = null,
    /** Lower-scoring engine lines, starting at the same position as the played move. */
    val alternatives: List<MoveAlternative> = emptyList(),
    /** Verified course continuation from the played position, including the first move. */
    val continuation: List<String> = emptyList(),
) {
    val parent: Position get() = Position.fromFen(fenBefore)
    val move: Move get() = requireNotNull(Move.parse(uci))
    val mover: Side get() = parent.sideToMove

    companion object {
        /** A stored analysed move as the coach reads it (the same reading as Review's coach mode). */
        fun of(m: io.miro.shah.core.analysis.MoveAnalysis, you: Side?, opening: String? = null) = MoveContext(
            fenBefore = m.fenBefore, uci = m.uci,
            verdict = m.moveClass?.let { Verdict.of(it) }?.let { if (m.forced) Verdict.FORCED else it },
            facts = m.facts + listOfNotNull(m.engine), bestLine = m.engine?.best?.uci.orEmpty(),
            winBest = m.winBest, winPlayed = m.winPlayed, you = you, opening = opening, spentMs = m.spentMs,
        )
    }
}

data class MoveAlternative(
    val line: VerifiedLine,
    val winChance: Double? = null,
    val fromGame: Boolean = false,
)

/** Words a sentence can claim about the board; each must be backed by a cited fact ([ClaimVerifier]). */
enum class MotifWord { FORK, PIN, SKEWER, DISCOVERED, BACK_RANK, MATE, TRAPPED, FREE_PIECE, SACRIFICE, THREAT,
    DOUBLE_CHECK, REMOVE_DEFENDER, ATTRACTION, DEFLECTION, INTERFERENCE, CLEARANCE, X_RAY,
    INTERMEZZO, PROMOTION, EN_PASSANT, SMOTHERED_MATE, ATTACK_AND_CAPTURE,
}

/**
 * One fact the coach may cite, flattened to what a sentence can claim: squares, moves (bare SAN), pieces on squares,
 * motif words and numbers. Built only from verified lines, positions and stored facts.
 */
data class Ground(
    val id: String,
    val squares: Set<String> = emptySet(),
    val sans: Set<String> = emptySet(),
    val pieces: Set<PieceOn> = emptySet(),
    val motifs: Set<MotifWord> = emptySet(),
    val numbers: Set<Int> = emptySet(),
)

internal class GroundBuilder(private val id: String) {
    private val squares = LinkedHashSet<String>()
    private val sans = LinkedHashSet<String>()
    private val pieces = LinkedHashSet<PieceOn>()
    private val motifs = LinkedHashSet<MotifWord>()
    private val numbers = LinkedHashSet<Int>()

    /** Every move of [line]: its squares, its SAN, the moving piece on both squares and the captured piece. */
    fun line(line: VerifiedLine?) = apply {
        if (line == null) return@apply
        var pos = Position.fromFen(line.startFen)
        for ((i, uci) in line.uci.withIndex()) {
            val m = Move.parse(uci) ?: break
            val mover = pos[m.from] ?: break
            squares += io.miro.shah.core.chess.Squares.name(m.from); squares += io.miro.shah.core.chess.Squares.name(m.to)
            sans += bare(line.san[i])
            pieces += PieceOn.of(mover, m.from)
            pieces += PieceOn(mover.side, m.promotion ?: mover.kind, io.miro.shah.core.chess.Squares.name(m.to))
            Board.captureSquare(pos, m)?.let { piece(PieceOn.at(pos, it)) }
            pos = pos.play(m)
        }
    }

    fun piece(p: PieceOn?) = apply { if (p != null) { pieces += p; squares += p.square } }
    fun pieces(ps: Collection<PieceOn>) = apply { ps.forEach { piece(it) } }
    fun square(sq: String?) = apply { if (sq != null) squares += sq }
    fun squares(sqs: Collection<String>) = apply { squares += sqs }
    fun san(s: String?) = apply { if (s != null) sans += bare(s) }
    fun motif(vararg m: MotifWord) = apply { motifs += m }
    fun number(vararg n: Int) = apply { n.forEach { numbers += it } }

    /** Pieces standing on [sqs] in [pos] (for sentences such as "your knight on f3"). */
    fun piecesAt(pos: Position, sqs: Collection<String>) = apply {
        for (s in sqs) io.miro.shah.core.chess.Squares.parse(s)?.let { i -> PieceOn.at(pos, i)?.let(::piece) }
    }

    fun build() = Ground(id, squares.toSet(), sans.toSet(), pieces.toSet(), motifs.toSet(), numbers.toSet())

    companion object {
        fun bare(san: String) = san.trim().trimEnd('+', '#', '!', '?')
    }
}

/** One sentence and the ids of the facts it rests on. */
data class Sentence(val text: String, val refs: List<String>)

/** The rows of the full explanation (the "ليش / الأفضل / التفكير" card). */
enum class RowKind {
    /** What the move does (good moves) or what went wrong (errors): cause → mechanism → result. */
    WHY,
    /** What the opponent threatened before the move, or what his best answer does. */
    OPPONENT,
    /** The better move and its own idea; for a great move: why the others fail. */
    BETTER,
    /** R18: the plan after the move for both sides: the next step in the engine's line, then one typical plan each. */
    PLAN,
    /** The question that would have found it (thinking habit). */
    THINK,
}

data class CoachRow(val kind: RowKind, val sentences: List<Sentence>)

/** A line to play out on the board, each step captioned from the rules (capture, check, mate, only move). */
enum class LineKind { PUNISHMENT, BEST, PLAYED, NEXT_BEST }

data class LineStep(
    val uci: String,
    val san: String,
    /** "14... Bxf2" style text of this step. */
    val numbered: String,
    val fenAfter: String,
    val caption: String?,
    /** Class badge for the board: the played move keeps its verdict; engine moves are the engine's first choice. */
    val badge: Verdict?,
)

data class ShownLine(val kind: LineKind, val startFen: String, val title: String, val steps: List<LineStep>, val result: Sentence?)

/** A word the student can tap for a plain definition (no jargon without one). */
data class Term(val word: String, val definition: String)

/** The three depths: [short] (one line), [rows] (full reasoning) and [lines] (show the line). */
data class MoveExplanation(
    val verdict: Verdict?,
    /** "14. Kh1" (numbered, isolated for RTL by the UI). */
    val moveText: String,
    val short: Sentence,
    val rows: List<CoachRow>,
    val lines: List<ShownLine>,
    val terms: List<Term>,
    val grounds: Map<String, Ground>,
    /** Squares to ring on the board while the explanation is shown (targets, the piece in danger). */
    val keySquares: List<String>,
    /** Arrows: the better move, the opponent's threat/answer (UCI). */
    val bestUci: String?,
    val threatUci: String?,
    /** R16: true when the explained move belongs to the student's opponent (so RowKind.OPPONENT is the student's reply). */
    val moverIsOpponent: Boolean = false,
) {
    val allSentences: List<Sentence> get() = listOf(short) + rows.flatMap { it.sentences } + lines.mapNotNull { it.result }
}

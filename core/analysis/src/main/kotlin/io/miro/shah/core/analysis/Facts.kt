package io.miro.shah.core.analysis

import io.miro.shah.core.chess.Notation
import io.miro.shah.core.chess.Piece
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.Squares
import kotlinx.serialization.Serializable

/**
 * How a fact is known. RULES: verified from the board. A forced search proves an outcome over all defences.
 * A walked variation verifies only what happens along that line. ENGINE: evaluation or choice of variation.
 */
@Serializable
enum class Certainty { RULES, ENGINE }

/** A piece on a square, e.g. Black's knight on f6. */
@Serializable
data class PieceOn(val side: Side, val kind: PieceKind, val square: String) {
    override fun toString() = "${side.name.lowercase()} ${kind.name.lowercase()} on $square"

    companion object {
        fun at(pos: Position, sq: Int): PieceOn? = pos[sq]?.let { PieceOn(it.side, it.kind, Squares.name(sq)) }
        fun of(piece: Piece, sq: Int) = PieceOn(piece.side, piece.kind, Squares.name(sq))
    }
}

/**
 * A line that was replayed move by move with the rules and is legal from [startFen]: [uci] and [san] always
 * correspond. Construct only through [of], which refuses an illegal line.
 */
@Serializable
data class VerifiedLine(val startFen: String, val uci: List<String>, val san: List<String>) {
    /** Numbered movetext, e.g. "12... Nxe4 13. Qe2". */
    val text: String get() = Notation.numbered(Position.fromFen(startFen), san)
    val size: Int get() = uci.size

    companion object {
        fun of(start: Position, uci: List<String>): VerifiedLine? {
            if (uci.isEmpty()) return null
            val san = Notation.sanLine(start, uci) ?: return null
            return VerifiedLine(start.fen, uci, san)
        }
    }
}

/** Named tactical ideas. */
@Serializable
enum class Motif {
    HANGING_PIECE, FORK, PIN, SKEWER, DISCOVERED_ATTACK, BACK_RANK_MATE, MATE_IN_1, MATE_IN_2, TRAPPED_PIECE,
    /** Material is won by force but none of the named patterns describes how. */
    WINS_MATERIAL,
}

/** Whose idea and whether it happened: PLAYED (the mover did it), MISSED (the mover could have), ALLOWED (the move lets the opponent do it). */
@Serializable
enum class Role { PLAYED, MISSED, ALLOWED }

/** A structured, checkable statement about one move. Each type carries what a coach needs and nothing vague. */
@Serializable
sealed interface Fact {
    val certainty: Certainty
    /** A short, literal English rendering of the fields (for logs, tests and as a template seed). */
    fun describe(): String
}

/**
 * A tactic proven on the board: after [line]'s first move, every defence was tried and [side] still nets
 * [materialGain] pawns (or mates in [mateIn]). [attacker] is the piece making the key move; [targets] what it hits.
 * [line] starts from the position where [side] is to move and shows the main defence and follow-up.
 */
@Serializable
data class TacticFact(
    val motif: Motif,
    val role: Role,
    val side: Side,
    val attacker: PieceOn?,
    val targets: List<PieceOn>,
    val line: VerifiedLine,
    val materialGain: Int?,
    val mateIn: Int?,
    /** The first move is the engine's choice (or within its tolerance); false when no engine data was given. */
    val engineEndorsed: Boolean,
) : Fact {
    override val certainty get() = Certainty.RULES

    override fun describe(): String {
        val who = side.name.lowercase().replaceFirstChar { it.uppercase() }
        val what = when (motif) {
            Motif.MATE_IN_1, Motif.MATE_IN_2, Motif.BACK_RANK_MATE -> "mate in ${mateIn ?: "?"}"
            else -> "nets ${materialGain ?: 0} pawn(s) of material against every defence"
        }
        val verb = when (role) { Role.PLAYED -> "played"; Role.MISSED -> "missed"; Role.ALLOWED -> "can now play" }
        val name = when (motif) {
            Motif.HANGING_PIECE -> "a winning capture of an under-protected piece"
            Motif.FORK -> "a fork"
            Motif.PIN -> "a pin"
            Motif.SKEWER -> "a skewer"
            Motif.DISCOVERED_ATTACK -> "a discovered attack"
            Motif.BACK_RANK_MATE -> "a back-rank mate"
            Motif.MATE_IN_1 -> "a mate in 1"
            Motif.MATE_IN_2 -> "a mate in 2"
            Motif.TRAPPED_PIECE -> "the win of a trapped piece"
            Motif.WINS_MATERIAL -> "a sequence that wins material"
        }
        val by = attacker?.let { " with the $it" }.orEmpty()
        val hits = when {
            targets.isEmpty() -> ""
            motif == Motif.WINS_MATERIAL -> ", taking the " + targets.joinToString(" and the ")
            else -> " against the " + targets.joinToString(" and the ")
        }
        return "$who $verb $name$by$hits: ${line.text} ($what)"
    }
}

/**
 * A piece left where it can be won: attacked by [attackers], defended by [defenders] (possibly none), and
 * [capture] shows the winning capture and the best recapture sequence ([materialLost] pawns net).
 */
@Serializable
data class HangingPieceFact(
    val role: Role,
    val piece: PieceOn,
    val attackers: List<PieceOn>,
    val defenders: List<PieceOn>,
    val capture: VerifiedLine,
    val materialLost: Int,
    val engineEndorsed: Boolean,
) : Fact {
    override val certainty get() = Certainty.RULES
    override fun describe(): String {
        val def = if (defenders.isEmpty()) "not defended" else "defended only by " + defenders.joinToString(", ")
        val verb = if (role == Role.MISSED) "could have been taken" else "can be taken"
        return "The $piece is attacked by ${attackers.joinToString(", ")} and $def; it $verb: ${capture.text} (-$materialLost)"
    }
}

/**
 * The opponent already threatened [threat] before the move (shown from the position with the turn passed,
 * [before]); the played move did not deal with it, and [threat] still works now (its line starts after the move).
 */
@Serializable
data class MissedThreatFact(
    val before: VerifiedLine,
    val threat: TacticFact,
) : Fact {
    override val certainty get() = Certainty.RULES
    override fun describe() = "The threat ${before.text} was already there and was not stopped; now: ${threat.describe()}"
}

/** Engine numbers for a decision: win chances (mover's view), the best line and the strongest reply to the played move. */
@Serializable
data class EngineFact(
    val winBest: Double,
    val winPlayed: Double,
    val loss: Double,
    val best: VerifiedLine?,
    val reply: VerifiedLine?,
    val bestScore: Score?,
    val playedScore: Score?,
) : Fact {
    override val certainty get() = Certainty.ENGINE
    override fun describe() = "Engine: best ${best?.text ?: "?"} (%.1f%%), played %.1f%%, loss %.1f; reply ${reply?.text ?: "-"}"
        .format(java.util.Locale.ROOT, winBest, winPlayed, loss)
}

/**
 * The played move was the only good one (GREAT): the engine's best line keeps [winBest] for the mover, while its
 * second choice [second] (MultiPV 2, replayed and legal) only keeps [winSecond]. Win chances are the mover's view.
 */
@Serializable
data class OnlyMoveFact(val winBest: Double, val winSecond: Double, val second: VerifiedLine?) : Fact {
    override val certainty get() = Certainty.ENGINE
    val gap: Double get() = winBest - winSecond
    override fun describe() = "Only good move: best keeps %.1f%%, the next best ${second?.text ?: "?"} only %.1f%%"
        .format(java.util.Locale.ROOT, winBest, winSecond)
}

/** A board-verified sacrifice: material [invested] pawns given and not recovered within the played line. */
@Serializable
data class SacrificeFact(val piece: PieceOn, val invested: Int, val line: VerifiedLine) : Fact {
    override val certainty get() = Certainty.RULES
    override fun describe() = "Sacrifice of the $piece (${invested} pawns invested): ${line.text}"
}

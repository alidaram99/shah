package io.miro.shah.core.chess

/** The result recorded for a game (PGN termination marker). */
enum class GameResult(val pgn: String) {
    WHITE_WINS("1-0"), BLACK_WINS("0-1"), DRAW("1/2-1/2"), UNFINISHED("*");

    val winner: Side? get() = when (this) { WHITE_WINS -> Side.WHITE; BLACK_WINS -> Side.BLACK; else -> null }

    companion object {
        fun fromPgn(text: String?): GameResult? = entries.firstOrNull { it.pgn == text?.trim() }
    }
}

/** A PGN comment command such as `[%clk 0:09:58.5]` or `[%eval 0.31]` (name without the '%'). */
data class PgnCommand(val name: String, val value: String)

/**
 * One validated move of a game. [uci] and [san] always agree with the position the move is played from.
 * [comments] hold free text with `[%...]` commands removed; the clock is in [clockMs] and other commands in
 * [commands]. [variations] are alternatives to this move, played from the same parent position.
 */
data class GameMove(
    val uci: String,
    val san: String,
    val nags: List<Int> = emptyList(),
    val comments: List<String> = emptyList(),
    val startingComments: List<String> = emptyList(),
    val clockMs: Long? = null,
    val commands: List<PgnCommand> = emptyList(),
    val variations: List<List<GameMove>> = emptyList(),
) {
    val move: Move get() = Move.parse(uci)!!
}

/** "600" → 600 s base, 0 increment; "180+2" → 180 s + 2 s. Daily ("1/86400") and "-" are not clock games. */
data class TimeControl(val baseSeconds: Int, val incrementSeconds: Int) {
    val baseMs: Long get() = baseSeconds * 1000L
    val incrementMs: Long get() = incrementSeconds * 1000L
    val pgn: String get() = if (incrementSeconds == 0) "$baseSeconds" else "$baseSeconds+$incrementSeconds"

    companion object {
        fun parse(text: String?): TimeControl? {
            val m = Regex("^(\\d+)(?:\\+(\\d+))?$").matchEntire(text?.trim() ?: return null) ?: return null
            return TimeControl(m.groupValues[1].toInt(), m.groupValues[2].ifEmpty { "0" }.toInt())
        }
    }
}

/**
 * An immutable, fully validated game: every main-line and variation move is legal. Build one from PGN
 * ([Pgn.read]) or from moves ([Game.fromUci] / [Game.fromSan]).
 */
data class Game(
    val tags: List<PgnTag>,
    val startFen: String,
    val moves: List<GameMove>,
    val result: GameResult,
    val gameComments: List<String> = emptyList(),
) {
    fun tag(name: String): String? = tags.firstOrNull { it.name.equals(name, ignoreCase = true) }?.value

    val white: String? get() = tag("White")
    val black: String? get() = tag("Black")
    val whiteElo: Int? get() = tag("WhiteElo")?.trim()?.toIntOrNull()
    val blackElo: Int? get() = tag("BlackElo")?.trim()?.toIntOrNull()
    val timeControl: TimeControl? get() = TimeControl.parse(tag("TimeControl"))
    val link: String? get() = tag("Link")
    val date: String? get() = tag("UTCDate") ?: tag("Date")
    val termination: String? get() = tag("Termination")

    val start: Position get() = Position.fromFen(startFen)
    val uciMoves: List<String> get() = moves.map { it.uci }
    val sanMoves: List<String> get() = moves.map { it.san }
    val plyCount: Int get() = moves.size

    /** Remaining clock after each ply (null where the PGN has no `%clk`). */
    val clocksMs: List<Long?> get() = moves.map { it.clockMs }

    /** Start position followed by the position after every ply: size = plyCount + 1. */
    fun positions(): List<Position> {
        val out = ArrayList<Position>(moves.size + 1)
        out += start
        for (m in moves) out += Rules.play(out.last(), m.move)
        return out
    }

    val finalPosition: Position get() = positions().last()

    /** How the final board ended the game, counting repetitions along the main line. */
    fun boardOutcome(): Outcome {
        val seen = HashMap<String, Int>()
        var last = Outcome.ONGOING
        for (p in positions()) {
            val n = (seen[p.key] ?: 0) + 1
            seen[p.key] = n
            last = Rules.status(p, n).outcome
        }
        return last
    }

    /** The side that moved at ply [ply] (1-based). */
    fun sideAt(ply: Int): Side {
        val first = start.sideToMove
        return if (ply % 2 == 1) first else first.opposite
    }

    companion object {
        /** Builds a game from UCI moves; throws [IllegalArgumentException] at the first illegal move. */
        fun fromUci(
            uci: List<String>, startFen: String = Position.START_FEN, result: GameResult = GameResult.UNFINISHED,
            tags: List<PgnTag> = emptyList(),
        ): Game {
            val start = Position.fromFen(startFen)
            var pos = start
            val moves = uci.mapIndexed { i, u ->
                val m = Move.parse(u)?.takeIf { pos.isLegal(it) }
                    ?: throw IllegalArgumentException("Ply ${i + 1}: '$u' is not legal in ${pos.fen}")
                GameMove(m.uci, Rules.san(pos, m)).also { pos = Rules.play(pos, m) }
            }
            return Game(tags, start.fen, moves, result)
        }

        /** Builds a game from SAN moves; throws [IllegalArgumentException] at the first illegal move. */
        fun fromSan(
            san: List<String>, startFen: String = Position.START_FEN, result: GameResult = GameResult.UNFINISHED,
            tags: List<PgnTag> = emptyList(),
        ): Game {
            val uci = Notation.uciLine(Position.fromFen(startFen), san)
                ?: throw IllegalArgumentException("Illegal SAN line: ${san.joinToString(" ")}")
            return fromUci(uci, startFen, result, tags)
        }
    }
}

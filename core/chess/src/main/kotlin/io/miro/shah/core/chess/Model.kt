package io.miro.shah.core.chess

import kotlinx.serialization.Serializable

/** Ported from chesskey Build 58 `chess/Model.kt`; Position gained a direct, immutable API (fen, play, san...). */
@Serializable
enum class Side {
    WHITE, BLACK;

    val opposite: Side get() = if (this == WHITE) BLACK else WHITE
}

@Serializable
enum class PieceKind(val letter: Char, val value: Int) {
    PAWN('P', 1), KNIGHT('N', 3), BISHOP('B', 3), ROOK('R', 5), QUEEN('Q', 9), KING('K', 100);

    companion object {
        fun fromLetter(c: Char): PieceKind? = entries.firstOrNull { it.letter == c.uppercaseChar() }
        val promotions = listOf(QUEEN, ROOK, BISHOP, KNIGHT)
    }
}

@Serializable
data class Piece(val side: Side, val kind: PieceKind) {
    val fenChar: Char get() = if (side == Side.WHITE) kind.letter else kind.letter.lowercaseChar()

    companion object {
        fun fromFen(c: Char): Piece? {
            val kind = PieceKind.fromLetter(c) ?: return null
            return Piece(if (c.isUpperCase()) Side.WHITE else Side.BLACK, kind)
        }
    }
}

/** Squares are 0..63 with a1 = 0, h1 = 7, a8 = 56. */
object Squares {
    fun file(sq: Int) = sq and 7
    fun rank(sq: Int) = sq shr 3
    fun of(file: Int, rank: Int) = rank * 8 + file
    fun name(sq: Int): String = "${'a' + file(sq)}${'1' + rank(sq)}"
    fun parse(name: String): Int? {
        if (name.length != 2) return null
        val f = name[0] - 'a'
        val r = name[1] - '1'
        return if (f in 0..7 && r in 0..7) of(f, r) else null
    }
    /** Square by name, throwing on a malformed name (for literals in code and tests). */
    fun sq(name: String): Int = requireNotNull(parse(name)) { "Bad square '$name'" }
}

/** A move in UCI coordinates. Castling is the king's two-square move, as in UCI. */
@Serializable
data class Move(val from: Int, val to: Int, val promotion: PieceKind? = null) {
    val uci: String
        get() = Squares.name(from) + Squares.name(to) + (promotion?.letter?.lowercaseChar()?.toString() ?: "")

    override fun toString() = uci

    companion object {
        fun parse(uci: String): Move? {
            if (uci.length !in 4..5) return null
            val from = Squares.parse(uci.substring(0, 2)) ?: return null
            val to = Squares.parse(uci.substring(2, 4)) ?: return null
            val promo = if (uci.length == 5) {
                PieceKind.fromLetter(uci[4])?.takeIf { it in PieceKind.promotions } ?: return null
            } else null
            return Move(from, to, promo)
        }
    }
}

data class CastlingRights(val whiteKing: Boolean, val whiteQueen: Boolean, val blackKing: Boolean, val blackQueen: Boolean) {
    val fen: String
        get() = buildString {
            if (whiteKing) append('K'); if (whiteQueen) append('Q'); if (blackKing) append('k'); if (blackQueen) append('q')
        }.ifEmpty { "-" }

    companion object {
        val NONE = CastlingRights(false, false, false, false)
        val ALL = CastlingRights(true, true, true, true)
    }
}

/**
 * Immutable chess position. [epSquare] holds an en passant target only when a legal en passant
 * capture exists (the same convention python-chess uses for its default FEN output), so equal
 * positions always compare equal.
 */
class Position(
    cells: Array<Piece?>,
    val sideToMove: Side,
    val castling: CastlingRights,
    val epSquare: Int?,
    val halfmoveClock: Int,
    val fullmoveNumber: Int,
) {
    private val cells = cells.copyOf()
    internal val legal: List<Move> by lazy(LazyThreadSafetyMode.PUBLICATION) { Rules.generateLegal(this) }

    init {
        require(cells.size == 64)
    }

    operator fun get(sq: Int): Piece? = cells[sq]
    operator fun get(name: String): Piece? = cells[Squares.sq(name)]

    fun copyCells(): Array<Piece?> = cells.copyOf()

    fun kingSquare(side: Side): Int = cells.indexOfFirst { it?.side == side && it.kind == PieceKind.KING }

    /** Squares holding a piece of [side] (optionally of one [kind]). */
    fun squaresOf(side: Side, kind: PieceKind? = null): List<Int> =
        (0 until 64).filter { cells[it]?.side == side && (kind == null || cells[it]!!.kind == kind) }

    val placement: String
        get() = buildString {
            for (rank in 7 downTo 0) {
                var empty = 0
                for (file in 0..7) {
                    val p = cells[Squares.of(file, rank)]
                    if (p == null) empty++ else {
                        if (empty > 0) { append(empty); empty = 0 }
                        append(p.fenChar)
                    }
                }
                if (empty > 0) append(empty)
                if (rank > 0) append('/')
            }
        }

    /** Six-field FEN. */
    val fen: String by lazy(LazyThreadSafetyMode.PUBLICATION) { "$key $halfmoveClock $fullmoveNumber" }

    /** Repetition and frequency identity: placement, turn, castling rights and legal en passant. */
    val key: String by lazy(LazyThreadSafetyMode.PUBLICATION) {
        "$placement ${if (sideToMove == Side.WHITE) 'w' else 'b'} ${castling.fen} ${epSquare?.let(Squares::name) ?: "-"}"
    }

    // ------------------------------------------------------------ convenience API (all validated)

    fun legalMoves(): List<Move> = legal
    fun isLegal(move: Move): Boolean = move in legal
    fun isLegal(uci: String): Boolean = Move.parse(uci)?.let { it in legal } == true
    val inCheck: Boolean get() = Rules.inCheck(this)
    val isCheckmate: Boolean get() = legal.isEmpty() && inCheck
    val isStalemate: Boolean get() = legal.isEmpty() && !inCheck

    /** The child position; throws [IllegalArgumentException] when [move] is not legal here. */
    fun play(move: Move): Position {
        require(move in legal) { "${move.uci} is not legal in $fen" }
        return Rules.play(this, move)
    }

    fun play(uci: String): Position = play(requireNotNull(Move.parse(uci)) { "Malformed UCI '$uci'" })

    /** Plays a SAN move; throws [IllegalArgumentException] when it is unreadable, illegal or ambiguous. */
    fun playSan(san: String): Position = play(moveFromSan(san))

    fun san(move: Move): String {
        require(move in legal) { "${move.uci} is not legal in $fen" }
        return Rules.san(this, move)
    }

    fun uciToSan(uci: String): String = san(requireNotNull(Move.parse(uci)) { "Malformed UCI '$uci'" })

    fun moveFromSan(san: String): Move = when (val r = Rules.parseSan(this, san)) {
        is SanResult.Ok -> r.move
        is SanResult.Illegal -> throw IllegalArgumentException(r.reason)
    }

    fun sanToUci(san: String): String = moveFromSan(san).uci

    fun status(repetitions: Int = 1): PositionStatus = Rules.status(this, repetitions)

    override fun equals(other: Any?) = other is Position && other.fen == fen
    override fun hashCode() = fen.hashCode()
    override fun toString() = fen

    companion object {
        const val START_FEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"

        /** Parses a FEN; throws [IllegalArgumentException] with the reason when it is not a legal position. */
        fun fromFen(fen: String): Position = Rules.position(fen)
        fun parseFen(fen: String): FenResult = Rules.parseFen(fen)
        val START: Position get() = Rules.start
    }
}

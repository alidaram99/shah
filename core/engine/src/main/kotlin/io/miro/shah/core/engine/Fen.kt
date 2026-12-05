package io.miro.shah.core.engine

/**
 * Self-contained FEN guard. Stockfish does not validate positions: a malformed FEN, a castling right without
 * its rook, or a position where the side *not* to move is in check can make it read out of bounds or crash.
 * Every FEN is normalised here before it is sent; anything that is not a legal standard-chess position is
 * rejected with [InvalidPositionException]. (Kept independent of `:core:chess` so the engine stands alone.)
 */
object Fen {
    const val START = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"

    private val UCI_MOVE = Regex("[a-h][1-8][a-h][1-8][qrbn]?")
    private const val MAX_MOVES = 1024

    /** A parsed, validated position. [board] is indexed `rank * 8 + file` (a1 = 0, h8 = 63); '.' = empty. */
    class Parsed internal constructor(
        val board: CharArray,
        val sideToMove: Side,
        val castling: String,
        val enPassant: String,
        val halfmove: Int,
        val fullmove: Int,
    ) {
        val fen: String get() = "${placement()} ${if (sideToMove == Side.WHITE) "w" else "b"} $castling $enPassant $halfmove $fullmove"

        fun inCheck(side: Side): Boolean {
            val king = if (side == Side.WHITE) 'K' else 'k'
            val sq = board.indexOf(king)
            return sq >= 0 && attacked(board, sq, side.opposite)
        }

        private fun placement(): String = buildString {
            for (rank in 7 downTo 0) {
                var empty = 0
                for (file in 0..7) {
                    val c = board[rank * 8 + file]
                    if (c == '.') empty++ else { if (empty > 0) { append(empty); empty = 0 }; append(c) }
                }
                if (empty > 0) append(empty)
                if (rank > 0) append('/')
            }
        }
    }

    /** Parses and validates [fen]; throws [InvalidPositionException] with a reason. */
    fun parse(fen: String): Parsed {
        val f = fen.trim().split(Regex("\\s+"))
        if (f.size !in 4..6) invalid("expected 4 to 6 fields")
        val board = parseBoard(f[0])
        val side = when (f[1]) { "w" -> Side.WHITE; "b" -> Side.BLACK; else -> invalid("side to move must be w or b") }
        val castling = sanitiseCastling(f[2], board)
        val ep = sanitiseEnPassant(f[3], board, side)
        val half = f.getOrNull(4)?.let { it.toIntOrNull()?.takeIf { n -> n in 0..10_000 } ?: invalid("bad halfmove clock") } ?: 0
        val full = f.getOrNull(5)?.let { it.toIntOrNull()?.takeIf { n -> n in 0..100_000 } ?: invalid("bad fullmove number") } ?: 1
        val parsed = Parsed(board, side, castling, ep, half, maxOf(1, full))
        if (parsed.inCheck(side.opposite)) invalid("the side not to move is in check")
        return parsed
    }

    /** The normalised FEN (castling rights without their king/rook and impossible e.p. squares are dropped). */
    fun normalise(fen: String): String = parse(fen).fen

    fun sideToMove(fen: String): Side = parse(fen).sideToMove

    /**
     * The position after a null move (side to move flipped, en passant cleared), or null when the side to move
     * is in check — then passing is illegal and there is no threat pass.
     */
    fun nullMove(fen: String): String? {
        val p = parse(fen)
        if (p.inCheck(p.sideToMove)) return null
        val flipped = Parsed(p.board, p.sideToMove.opposite, p.castling, "-", p.halfmove,
            if (p.sideToMove == Side.BLACK) p.fullmove + 1 else p.fullmove)
        return flipped.fen
    }

    /** Validates UCI move strings (syntax only; Stockfish stops at the first illegal move). */
    fun checkMoves(moves: List<String>) {
        if (moves.size > MAX_MOVES) invalid("too many moves")
        moves.forEach { if (!UCI_MOVE.matches(it)) invalid("not a UCI move: '$it'") }
    }

    private fun parseBoard(placement: String): CharArray {
        val ranks = placement.split('/')
        if (ranks.size != 8) invalid("board must have 8 ranks")
        val board = CharArray(64) { '.' }
        ranks.forEachIndexed { i, row ->
            val rank = 7 - i
            var file = 0
            for (c in row) {
                when {
                    c in '1'..'8' -> file += c - '0'
                    c in "pnbrqkPNBRQK" -> { if (file > 7) invalid("rank ${rank + 1} is too long"); board[rank * 8 + file] = c; file++ }
                    else -> invalid("bad piece character '$c'")
                }
                if (file > 8) invalid("rank ${rank + 1} is too long")
            }
            if (file != 8) invalid("rank ${rank + 1} does not have 8 squares")
        }
        if (board.count { it == 'K' } != 1 || board.count { it == 'k' } != 1) invalid("each side needs exactly one king")
        if (board.count { it.isUpperCase() } > 16 || board.count { it.isLowerCase() } > 16) invalid("too many pieces")
        if (board.count { it == 'P' } > 8 || board.count { it == 'p' } > 8) invalid("too many pawns")
        for (file in 0..7) {
            if (board[file].lowercaseChar() == 'p' || board[56 + file].lowercaseChar() == 'p') invalid("pawn on the first or last rank")
        }
        return board
    }

    private fun sanitiseCastling(field: String, board: CharArray): String {
        if (field != "-" && (field.isEmpty() || field.any { it !in "KQkq" } || field.toSet().size != field.length)) {
            invalid("bad castling field")
        }
        val keep = buildString {
            if ('K' in field && board[4] == 'K' && board[7] == 'R') append('K')
            if ('Q' in field && board[4] == 'K' && board[0] == 'R') append('Q')
            if ('k' in field && board[60] == 'k' && board[63] == 'r') append('k')
            if ('q' in field && board[60] == 'k' && board[56] == 'r') append('q')
        }
        return keep.ifEmpty { "-" }
    }

    private fun sanitiseEnPassant(field: String, board: CharArray, side: Side): String {
        if (field == "-") return "-"
        if (!Regex("[a-h][36]").matches(field)) invalid("bad en passant square")
        val file = field[0] - 'a'
        val rank = field[1] - '1'
        // White to move: Black just played a pawn two squares, so it stands on rank 5 and e.p. is on rank 6.
        val ok = if (side == Side.WHITE) {
            rank == 5 && board[4 * 8 + file] == 'p' && board[5 * 8 + file] == '.' && board[6 * 8 + file] == '.'
        } else {
            rank == 2 && board[3 * 8 + file] == 'P' && board[2 * 8 + file] == '.' && board[1 * 8 + file] == '.'
        }
        return if (ok) field else "-"
    }

    /** Is [sq] attacked by any piece of [by]? */
    internal fun attacked(board: CharArray, sq: Int, by: Side): Boolean {
        val r = sq / 8
        val f = sq % 8
        fun at(rr: Int, ff: Int): Char = if (rr in 0..7 && ff in 0..7) board[rr * 8 + ff] else ' '
        fun own(c: Char, piece: Char) = if (by == Side.WHITE) c == piece.uppercaseChar() else c == piece.lowercaseChar()

        // Pawns: a white pawn attacks diagonally upwards, so it sits one rank below the target.
        val pr = if (by == Side.WHITE) r - 1 else r + 1
        if (own(at(pr, f - 1), 'p') || own(at(pr, f + 1), 'p')) return true
        val knight = listOf(1 to 2, 2 to 1, -1 to 2, -2 to 1, 1 to -2, 2 to -1, -1 to -2, -2 to -1)
        if (knight.any { (dr, df) -> own(at(r + dr, f + df), 'n') }) return true
        for (dr in -1..1) for (df in -1..1) if ((dr != 0 || df != 0) && own(at(r + dr, f + df), 'k')) return true
        fun ray(dr: Int, df: Int, a: Char, b: Char): Boolean {
            var rr = r + dr
            var ff = f + df
            while (rr in 0..7 && ff in 0..7) {
                val c = board[rr * 8 + ff]
                if (c != '.') return own(c, a) || own(c, b)
                rr += dr; ff += df
            }
            return false
        }
        if (ray(1, 0, 'r', 'q') || ray(-1, 0, 'r', 'q') || ray(0, 1, 'r', 'q') || ray(0, -1, 'r', 'q')) return true
        if (ray(1, 1, 'b', 'q') || ray(1, -1, 'b', 'q') || ray(-1, 1, 'b', 'q') || ray(-1, -1, 'b', 'q')) return true
        return false
    }

    private fun invalid(reason: String): Nothing = throw InvalidPositionException("Invalid FEN: $reason")
}

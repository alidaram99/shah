package io.miro.shah.core.chess

import com.github.bhlangonijr.chesslib.Board
import com.github.bhlangonijr.chesslib.Square

sealed interface ApplyResult {
    data class Ok(val child: Position, val move: Move, val san: String) : ApplyResult
    data class Illegal(val reason: String) : ApplyResult
}

sealed interface FenResult {
    data class Ok(val position: Position) : FenResult
    data class Invalid(val reason: String) : FenResult
}

sealed interface SanResult {
    data class Ok(val move: Move) : SanResult
    data class Illegal(val reason: String) : SanResult
}

/**
 * Game-ending states. CHECKMATE, STALEMATE, INSUFFICIENT_MATERIAL (dead position), SEVENTY_FIVE_MOVES and
 * FIVEFOLD_REPETITION end the game automatically (FIDE Laws 5.2, 9.6). Threefold repetition and the
 * fifty-move rule only allow a claim, so they are reported as claimable flags, never as outcomes.
 */
enum class Outcome { ONGOING, CHECKMATE, STALEMATE, INSUFFICIENT_MATERIAL, SEVENTY_FIVE_MOVES, FIVEFOLD_REPETITION }

data class PositionStatus(
    val outcome: Outcome,
    val inCheck: Boolean,
    /** The fifty-move rule can be claimed (halfmove clock ≥ 100) but the game is not over by itself. */
    val fiftyMoveClaimable: Boolean,
    /** The position has occurred at least three times: a draw can be claimed, the game is not over by itself. */
    val threefoldClaimable: Boolean = false,
)

/**
 * The single rules boundary used by the app: `Rules.apply(parent, uci) → child | Illegal`.
 *
 * Legal move generation is delegated to chesslib (Apache-2.0). FEN validation and normalization,
 * state transitions, SAN and outcome detection are implemented here, and every move chesslib
 * returns is re-checked for king safety so a generator defect cannot commit an illegal move.
 * Ported from chesskey Build 58 `chess/Rules.kt` (there it was checked differentially against python-chess).
 */
object Rules {

    fun parseFen(fen: String): FenResult {
        val fields = fen.trim().split(Regex("\\s+"))
        if (fields.size !in 4..6) return FenResult.Invalid("FEN must have 4 to 6 fields")
        val cells = arrayOfNulls<Piece>(64)
        val ranks = fields[0].split('/')
        if (ranks.size != 8) return FenResult.Invalid("Board must have 8 ranks")
        for ((i, rankText) in ranks.withIndex()) {
            val rank = 7 - i
            var file = 0
            for (c in rankText) {
                when {
                    c in '1'..'8' -> file += c - '0'
                    else -> {
                        val piece = Piece.fromFen(c) ?: return FenResult.Invalid("Unknown piece '$c'")
                        if (file > 7) return FenResult.Invalid("Rank ${rank + 1} is too long")
                        cells[Squares.of(file, rank)] = piece
                        file++
                    }
                }
                if (file > 8) return FenResult.Invalid("Rank ${rank + 1} is too long")
            }
            if (file != 8) return FenResult.Invalid("Rank ${rank + 1} does not have 8 squares")
        }
        val side = when (fields[1]) {
            "w" -> Side.WHITE
            "b" -> Side.BLACK
            else -> return FenResult.Invalid("Side to move must be w or b")
        }
        for (s in Side.entries) {
            val kings = cells.count { it?.side == s && it.kind == PieceKind.KING }
            if (kings != 1) return FenResult.Invalid("${s.name.lowercase()} must have exactly one king")
        }
        for (f in 0..7) {
            if (cells[Squares.of(f, 0)]?.kind == PieceKind.PAWN || cells[Squares.of(f, 7)]?.kind == PieceKind.PAWN) {
                return FenResult.Invalid("Pawns cannot stand on the first or last rank")
            }
        }
        // Material that standard chess cannot reach: more than 16 men or 8 pawns a side, or more promoted
        // pieces than missing pawns (a second queen, a third rook, bishop or knight needs a promotion).
        for (s in Side.entries) {
            fun count(k: PieceKind) = cells.count { it?.side == s && it.kind == k }
            val name = s.name.lowercase()
            val pawns = count(PieceKind.PAWN)
            if (cells.count { it?.side == s } > 16) return FenResult.Invalid("$name has more than 16 pieces")
            if (pawns > 8) return FenResult.Invalid("$name has more than 8 pawns")
            val promoted = maxOf(0, count(PieceKind.QUEEN) - 1) + maxOf(0, count(PieceKind.ROOK) - 2) +
                maxOf(0, count(PieceKind.BISHOP) - 2) + maxOf(0, count(PieceKind.KNIGHT) - 2)
            if (promoted > 8 - pawns) return FenResult.Invalid("$name has more promoted pieces than missing pawns")
        }
        val castleText = fields[2]
        if (castleText != "-" && (!castleText.all { it in "KQkq" } || castleText.toSet().size != castleText.length)) {
            return FenResult.Invalid("Unsupported castling field '$castleText'")
        }
        fun has(c: Char) = castleText.contains(c)
        fun at(sq: String, fen: Char) = cells[Squares.parse(sq)!!]?.fenChar == fen
        // A right whose king or rook has left its original square cannot exist; such a FEN is invalid.
        val rights = CastlingRights(
            whiteKing = has('K'), whiteQueen = has('Q'), blackKing = has('k'), blackQueen = has('q'),
        )
        if ((rights.whiteKing && !(at("e1", 'K') && at("h1", 'R'))) || (rights.whiteQueen && !(at("e1", 'K') && at("a1", 'R'))) ||
            (rights.blackKing && !(at("e8", 'k') && at("h8", 'r'))) || (rights.blackQueen && !(at("e8", 'k') && at("a8", 'r')))
        ) return FenResult.Invalid("Castling rights '$castleText' do not match the king and rook squares")
        val epText = fields[3]
        val epCandidate = if (epText == "-") null else {
            val sq = Squares.parse(epText) ?: return FenResult.Invalid("Invalid en passant square '$epText'")
            val expectedRank = if (side == Side.WHITE) 5 else 2
            if (Squares.rank(sq) != expectedRank) return FenResult.Invalid("Impossible en passant square '$epText'")
            val pawnSq = if (side == Side.WHITE) sq - 8 else sq + 8
            val originSq = if (side == Side.WHITE) sq + 8 else sq - 8
            val pawn = cells[pawnSq]
            // The square is only possible right after a double push: that pawn stands in front of it and
            // both the passed square and the pawn's origin are empty.
            if (pawn == null || pawn.kind != PieceKind.PAWN || pawn.side == side || cells[sq] != null || cells[originSq] != null) {
                return FenResult.Invalid("En passant square '$epText' does not follow a double pawn push")
            }
            sq
        }
        val halfmove = fields.getOrNull(4)?.toIntOrNull() ?: if (fields.size > 4) return FenResult.Invalid("Invalid halfmove clock") else 0
        val fullmove = fields.getOrNull(5)?.toIntOrNull() ?: if (fields.size > 5) return FenResult.Invalid("Invalid move number") else 1
        if (halfmove < 0 || fullmove < 1) return FenResult.Invalid("Invalid move counters")
        val provisional = Position(cells, side, rights, epCandidate, halfmove, fullmove)
        if (isAttacked(provisional, provisional.kingSquare(side.opposite), side)) {
            return FenResult.Invalid("The side not to move is in check")
        }
        val checkers = checkers(cells, provisional.kingSquare(side), side.opposite)
        if (checkers.size > 2) return FenResult.Invalid("More than two pieces give check")
        if (checkers.size == 2 && checkers.all { cells[it]!!.kind in setOf(PieceKind.PAWN, PieceKind.KNIGHT) }) {
            return FenResult.Invalid("No single move can give this double check")
        }
        return FenResult.Ok(normalizeEp(provisional))
    }

    fun position(fen: String): Position = when (val r = parseFen(fen)) {
        is FenResult.Ok -> r.position
        is FenResult.Invalid -> throw IllegalArgumentException("${r.reason}: $fen")
    }

    val start: Position by lazy { position(Position.START_FEN) }

    fun legalMoves(pos: Position): List<Move> = pos.legal

    internal fun generateLegal(pos: Position): List<Move> {
        val board = Board()
        board.loadFromFen(pos.fen)
        val result = ArrayList<Move>(48)
        for (m in board.legalMoves()) {
            val from = squareIndex(m.from)
            val to = squareIndex(m.to)
            val promo = m.promotion?.pieceType?.let { pt ->
                when (pt.name) {
                    "QUEEN" -> PieceKind.QUEEN
                    "ROOK" -> PieceKind.ROOK
                    "BISHOP" -> PieceKind.BISHOP
                    "KNIGHT" -> PieceKind.KNIGHT
                    else -> null
                }
            }
            val move = Move(from, to, promo)
            if (isPseudoLegalShape(pos, move) && !leavesKingAttacked(pos, move)) result.add(move)
        }
        return java.util.Collections.unmodifiableList(result)
    }

    fun apply(parent: Position, uci: String): ApplyResult {
        val move = Move.parse(uci) ?: return ApplyResult.Illegal("Malformed move '$uci'")
        val legal = legalMoves(parent)
        if (move !in legal) return ApplyResult.Illegal("${move.uci} is not legal in this position")
        val child = play(parent, move)
        return ApplyResult.Ok(child, move, san(parent, move, legal, child))
    }

    fun isLegal(parent: Position, move: Move): Boolean = move in legalMoves(parent)

    /** Applies a move already known to be legal (no check). Prefer [Position.play], which validates. */
    fun play(pos: Position, move: Move): Position = applyKnown(pos, move)

    /**
     * The same placement with the other side to move ("null move"), used to ask "what does the opponent
     * threaten?". Null when the side to move is in check (passing would be illegal) or the result is not a
     * legal position. En passant is cleared and castling rights are kept.
     */
    fun nullMove(pos: Position): Position? {
        if (inCheck(pos)) return null
        val next = Position(pos.copyCells(), pos.sideToMove.opposite, pos.castling, null, pos.halfmoveClock,
            if (pos.sideToMove == Side.BLACK) pos.fullmoveNumber + 1 else pos.fullmoveNumber)
        return (parseFen(next.fen) as? FenResult.Ok)?.position
    }

    private fun applyKnown(pos: Position, move: Move): Position {
        val cells = pos.copyCells()
        val piece = cells[move.from] ?: error("No piece on ${Squares.name(move.from)}")
        val captured = cells[move.to]
        var isEpCapture = false
        cells[move.from] = null
        if (piece.kind == PieceKind.PAWN && move.to == pos.epSquare && captured == null &&
            Squares.file(move.from) != Squares.file(move.to)
        ) {
            isEpCapture = true
            cells[if (piece.side == Side.WHITE) move.to - 8 else move.to + 8] = null
        }
        cells[move.to] = if (move.promotion != null) Piece(piece.side, move.promotion) else piece
        if (piece.kind == PieceKind.KING && kotlin.math.abs(Squares.file(move.to) - Squares.file(move.from)) == 2) {
            val rank = Squares.rank(move.from)
            if (Squares.file(move.to) == 6) {
                cells[Squares.of(5, rank)] = cells[Squares.of(7, rank)]; cells[Squares.of(7, rank)] = null
            } else {
                cells[Squares.of(3, rank)] = cells[Squares.of(0, rank)]; cells[Squares.of(0, rank)] = null
            }
        }
        var c = pos.castling
        fun touched(sq: Int) {
            when (Squares.name(sq)) {
                "e1" -> c = c.copy(whiteKing = false, whiteQueen = false)
                "h1" -> c = c.copy(whiteKing = false)
                "a1" -> c = c.copy(whiteQueen = false)
                "e8" -> c = c.copy(blackKing = false, blackQueen = false)
                "h8" -> c = c.copy(blackKing = false)
                "a8" -> c = c.copy(blackQueen = false)
            }
        }
        touched(move.from); touched(move.to)
        val doublePush = piece.kind == PieceKind.PAWN && kotlin.math.abs(move.to - move.from) == 16
        val ep = if (doublePush) (move.from + move.to) / 2 else null
        val resetClock = piece.kind == PieceKind.PAWN || captured != null || isEpCapture
        val next = Position(
            cells, pos.sideToMove.opposite, c, ep,
            if (resetClock) 0 else pos.halfmoveClock + 1,
            if (pos.sideToMove == Side.BLACK) pos.fullmoveNumber + 1 else pos.fullmoveNumber,
        )
        return normalizeEp(next)
    }

    fun inCheck(pos: Position): Boolean = isAttacked(pos, pos.kingSquare(pos.sideToMove), pos.sideToMove.opposite)

    /**
     * [repetitions] is how often this exact position (placement, turn, castling, legal en passant) has
     * occurred along the game history including now; the caller knows the history, a position does not.
     */
    fun status(pos: Position, repetitions: Int = 1): PositionStatus {
        val check = inCheck(pos)
        val noMoves = legalMoves(pos).isEmpty()
        val outcome = when {
            noMoves && check -> Outcome.CHECKMATE
            noMoves -> Outcome.STALEMATE
            insufficientMaterial(pos) -> Outcome.INSUFFICIENT_MATERIAL
            repetitions >= 5 -> Outcome.FIVEFOLD_REPETITION
            pos.halfmoveClock >= 150 -> Outcome.SEVENTY_FIVE_MOVES
            else -> Outcome.ONGOING
        }
        return PositionStatus(outcome, check, pos.halfmoveClock >= 100, repetitions >= 3)
    }

    // ---------------------------------------------------------------- SAN

    fun san(parent: Position, move: Move): String = san(parent, move, legalMoves(parent), play(parent, move))

    private fun san(parent: Position, move: Move, legal: List<Move>, child: Position): String {
        val piece = parent[move.from] ?: error("No piece to move")
        val body = when {
            piece.kind == PieceKind.KING && kotlin.math.abs(Squares.file(move.to) - Squares.file(move.from)) == 2 ->
                if (Squares.file(move.to) == 6) "O-O" else "O-O-O"
            piece.kind == PieceKind.PAWN -> buildString {
                if (Squares.file(move.from) != Squares.file(move.to)) {
                    append('a' + Squares.file(move.from)); append('x')
                }
                append(Squares.name(move.to))
                move.promotion?.let { append('='); append(it.letter) }
            }
            else -> buildString {
                append(piece.kind.letter)
                val rivals = legal.filter { it.to == move.to && it.from != move.from && parent[it.from] == piece }
                if (rivals.isNotEmpty()) {
                    val sameFile = rivals.any { Squares.file(it.from) == Squares.file(move.from) }
                    val sameRank = rivals.any { Squares.rank(it.from) == Squares.rank(move.from) }
                    when {
                        !sameFile -> append('a' + Squares.file(move.from))
                        !sameRank -> append('1' + Squares.rank(move.from))
                        else -> append(Squares.name(move.from))
                    }
                }
                if (parent[move.to] != null) append('x')
                append(Squares.name(move.to))
            }
        }
        val suffix = if (inCheck(child)) (if (legalMoves(child).isEmpty()) "#" else "+") else ""
        return body + suffix
    }

    private val sanPattern = Regex("^([NBRQK])?([a-h])?([1-8])?(x|:)?([a-h][1-8])(?:=?([NBRQnbrq]))?$")

    /** Parses SAN in its parent context. Accepts redundant disambiguation, 0-0 and a missing '='. */
    fun parseSan(parent: Position, sanText: String): SanResult {
        var s = sanText.trim()
        s = s.replace(Regex("(e\\.p\\.)$"), "")
        s = s.trimEnd('+', '#', '!', '?')
        if (s.isEmpty()) return SanResult.Illegal("Empty move")
        val legal = legalMoves(parent)
        val castle = when (s) {
            "O-O", "0-0" -> 6
            "O-O-O", "0-0-0" -> 2
            else -> null
        }
        if (castle != null) {
            // Only a real castle: the king leaves its home e-file square by two files. An ordinary king
            // step that happens to land on g1/c1 is not castling and must be written as a king move.
            val k = parent.kingSquare(parent.sideToMove)
            val homeRank = if (parent.sideToMove == Side.WHITE) 0 else 7
            val target = Squares.of(castle, homeRank)
            val m = legal.firstOrNull {
                it.from == k && it.to == target && Squares.file(k) == 4 && Squares.rank(k) == homeRank &&
                    kotlin.math.abs(Squares.file(it.to) - Squares.file(it.from)) == 2
            } ?: return SanResult.Illegal("Castling '$sanText' is not legal here")
            return SanResult.Ok(m)
        }
        val match = sanPattern.matchEntire(s) ?: return SanResult.Illegal("Unrecognized move '$sanText'")
        val kind = match.groupValues[1].firstOrNull()?.let { PieceKind.fromLetter(it) } ?: PieceKind.PAWN
        val fromFile = match.groupValues[2].firstOrNull()?.let { it - 'a' }
        val fromRank = match.groupValues[3].firstOrNull()?.let { it - '1' }
        val to = Squares.parse(match.groupValues[5])!!
        val promo = match.groupValues[6].firstOrNull()?.let { PieceKind.fromLetter(it) }
        if (kind != PieceKind.PAWN && promo != null) return SanResult.Illegal("Only pawns promote: '$sanText'")
        val candidates = legal.filter { m ->
            val p = parent[m.from]
            p != null && p.kind == kind && m.to == to &&
                (fromFile == null || Squares.file(m.from) == fromFile) &&
                (fromRank == null || Squares.rank(m.from) == fromRank) &&
                m.promotion == promo
        }
        return when (candidates.size) {
            1 -> SanResult.Ok(candidates.single())
            0 -> SanResult.Illegal(
                if (kind == PieceKind.PAWN && promo == null && (Squares.rank(to) == 0 || Squares.rank(to) == 7))
                    "Promotion piece missing in '$sanText'" else "'$sanText' is not legal in this position"
            )
            else -> SanResult.Illegal("'$sanText' is ambiguous")
        }
    }

    // ---------------------------------------------------------------- perft

    fun perft(pos: Position, depth: Int): Long {
        if (depth == 0) return 1
        val moves = legalMoves(pos)
        if (depth == 1) return moves.size.toLong()
        var n = 0L
        for (m in moves) n += perft(play(pos, m), depth - 1)
        return n
    }

    // ---------------------------------------------------------------- internals

    private fun squareIndex(sq: Square): Int = Squares.parse(sq.name.lowercase())!!

    /** Keeps an en passant square only when a legal en passant capture exists. */
    private fun normalizeEp(pos: Position): Position {
        val ep = pos.epSquare ?: return pos
        val side = pos.sideToMove
        val capturerRank = if (side == Side.WHITE) 4 else 3
        val epFile = Squares.file(ep)
        val capturers = listOf(epFile - 1, epFile + 1).filter { it in 0..7 }.map { Squares.of(it, capturerRank) }
            .filter { pos[it] == Piece(side, PieceKind.PAWN) }
        val legal = capturers.any { from -> !leavesKingAttacked(pos, Move(from, ep)) }
        return if (legal) pos else Position(pos.copyCells(), side, pos.castling, null, pos.halfmoveClock, pos.fullmoveNumber)
    }

    private fun isPseudoLegalShape(pos: Position, move: Move): Boolean {
        val piece = pos[move.from] ?: return false
        if (piece.side != pos.sideToMove) return false
        val target = pos[move.to]
        if (target != null && (target.side == piece.side || target.kind == PieceKind.KING)) return false
        val lastRank = if (piece.side == Side.WHITE) 7 else 0
        if (piece.kind == PieceKind.PAWN && Squares.rank(move.to) == lastRank) return move.promotion != null
        return move.promotion == null
    }

    private fun leavesKingAttacked(pos: Position, move: Move): Boolean {
        val after = playRaw(pos, move)
        val king = after.indexOfFirst { it?.side == pos.sideToMove && it.kind == PieceKind.KING }
        if (isAttacked(after, king, pos.sideToMove.opposite)) return true
        val piece = pos[move.from]!!
        if (piece.kind == PieceKind.KING && kotlin.math.abs(Squares.file(move.to) - Squares.file(move.from)) == 2) {
            // Castling: the king may not start in, pass through or land on an attacked square.
            val through = (move.from + move.to) / 2
            val cells = pos.copyCells()
            if (isAttacked(cells, move.from, pos.sideToMove.opposite)) return true
            cells[through] = cells[move.from]; cells[move.from] = null
            if (isAttacked(cells, through, pos.sideToMove.opposite)) return true
        }
        return false
    }

    private fun playRaw(pos: Position, move: Move): Array<Piece?> {
        val cells = pos.copyCells()
        val piece = cells[move.from]!!
        cells[move.from] = null
        if (piece.kind == PieceKind.PAWN && move.to == pos.epSquare && pos[move.to] == null &&
            Squares.file(move.from) != Squares.file(move.to)
        ) {
            cells[if (piece.side == Side.WHITE) move.to - 8 else move.to + 8] = null
        }
        cells[move.to] = if (move.promotion != null) Piece(piece.side, move.promotion) else piece
        if (piece.kind == PieceKind.KING && kotlin.math.abs(Squares.file(move.to) - Squares.file(move.from)) == 2) {
            val rank = Squares.rank(move.from)
            if (Squares.file(move.to) == 6) {
                cells[Squares.of(5, rank)] = cells[Squares.of(7, rank)]; cells[Squares.of(7, rank)] = null
            } else {
                cells[Squares.of(3, rank)] = cells[Squares.of(0, rank)]; cells[Squares.of(0, rank)] = null
            }
        }
        return cells
    }

    fun isAttacked(pos: Position, sq: Int, by: Side): Boolean = isAttacked(pos.copyCells(), sq, by)

    /** King safety for an already established attack or recapture relation, including a defender of a friendly square. */
    fun canReachUnderPin(pos: Position, from: Int, to: Int): Boolean {
        val piece = pos[from] ?: return false
        val cells = pos.copyCells()
        cells[from] = null
        cells[to] = piece
        val king = if (piece.kind == PieceKind.KING) to else pos.kingSquare(piece.side)
        return !isAttacked(cells, king, piece.side.opposite)
    }

    /**
     * Whether the piece on [from] still defends [to]: moving there must not uncover a new attack on its own king.
     * A check that is already on the board does not count, so a side in check does not lose all its defenders.
     */
    fun defendsUnderPin(pos: Position, from: Int, to: Int): Boolean {
        val piece = pos[from] ?: return false
        if (piece.kind == PieceKind.KING) return canReachUnderPin(pos, from, to)
        val cells = pos.copyCells()
        val king = pos.kingSquare(piece.side)
        val alreadyChecking = checkers(cells, king, piece.side.opposite)
        cells[from] = null
        cells[to] = piece
        return checkers(cells, king, piece.side.opposite).all { it in alreadyChecking }
    }

    /** Squares of [by]'s pieces that directly attack [sq] on this board. */
    private fun checkers(cells: Array<Piece?>, sq: Int, by: Side): List<Int> = (0 until 64).filter { from ->
        val p = cells[from]
        p != null && p.side == by && isAttackedOnly(cells, from, sq)
    }

    /** Whether the single piece on [from] attacks [to], with every other piece blocking normally. */
    private fun isAttackedOnly(cells: Array<Piece?>, from: Int, to: Int): Boolean {
        val p = cells[from] ?: return false
        val df = Squares.file(to) - Squares.file(from)
        val dr = Squares.rank(to) - Squares.rank(from)
        fun clear(sf: Int, sr: Int): Boolean {
            var f = Squares.file(from) + sf; var r = Squares.rank(from) + sr
            while (Squares.of(f, r) != to) {
                if (cells[Squares.of(f, r)] != null) return false
                f += sf; r += sr
            }
            return true
        }
        val adf = kotlin.math.abs(df); val adr = kotlin.math.abs(dr)
        return when (p.kind) {
            PieceKind.PAWN -> adf == 1 && dr == (if (p.side == Side.WHITE) 1 else -1)
            PieceKind.KNIGHT -> (adf == 1 && adr == 2) || (adf == 2 && adr == 1)
            PieceKind.KING -> maxOf(adf, adr) == 1
            PieceKind.ROOK -> (df == 0 || dr == 0) && (adf + adr > 0) && clear(df.sign, dr.sign)
            PieceKind.BISHOP -> adf == adr && adf > 0 && clear(df.sign, dr.sign)
            PieceKind.QUEEN -> ((df == 0 || dr == 0) || adf == adr) && (adf + adr > 0) && clear(df.sign, dr.sign)
        }
    }

    private val Int.sign: Int get() = if (this > 0) 1 else if (this < 0) -1 else 0

    private val knightSteps = listOf(1 to 2, 2 to 1, 2 to -1, 1 to -2, -1 to -2, -2 to -1, -2 to 1, -1 to 2)
    private val kingSteps = listOf(1 to 0, 1 to 1, 0 to 1, -1 to 1, -1 to 0, -1 to -1, 0 to -1, 1 to -1)
    private val rookDirs = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
    private val bishopDirs = listOf(1 to 1, 1 to -1, -1 to 1, -1 to -1)

    private fun isAttacked(cells: Array<Piece?>, sq: Int, by: Side): Boolean {
        if (sq < 0) return false
        val f = Squares.file(sq)
        val r = Squares.rank(sq)
        fun pieceAt(df: Int, dr: Int): Piece? {
            val nf = f + df; val nr = r + dr
            return if (nf in 0..7 && nr in 0..7) cells[Squares.of(nf, nr)] else null
        }
        val pawnDir = if (by == Side.WHITE) -1 else 1
        if (pieceAt(-1, pawnDir) == Piece(by, PieceKind.PAWN) || pieceAt(1, pawnDir) == Piece(by, PieceKind.PAWN)) return true
        if (knightSteps.any { (df, dr) -> pieceAt(df, dr) == Piece(by, PieceKind.KNIGHT) }) return true
        if (kingSteps.any { (df, dr) -> pieceAt(df, dr) == Piece(by, PieceKind.KING) }) return true
        fun slides(dirs: List<Pair<Int, Int>>, kinds: Set<PieceKind>): Boolean {
            for ((df, dr) in dirs) {
                var nf = f + df; var nr = r + dr
                while (nf in 0..7 && nr in 0..7) {
                    val p = cells[Squares.of(nf, nr)]
                    if (p != null) {
                        if (p.side == by && p.kind in kinds) return true
                        break
                    }
                    nf += df; nr += dr
                }
            }
            return false
        }
        return slides(rookDirs, setOf(PieceKind.ROOK, PieceKind.QUEEN)) ||
            slides(bishopDirs, setOf(PieceKind.BISHOP, PieceKind.QUEEN))
    }

    private fun insufficientMaterial(pos: Position): Boolean {
        val pieces = (0 until 64).mapNotNull { sq -> pos[sq]?.let { sq to it } }.filter { it.second.kind != PieceKind.KING }
        if (pieces.isEmpty()) return true
        if (pieces.any { it.second.kind in setOf(PieceKind.PAWN, PieceKind.ROOK, PieceKind.QUEEN) }) return false
        if (pieces.size == 1) return true // a single minor piece cannot force mate
        // Only bishops, all on one square colour, cannot mate.
        if (pieces.all { it.second.kind == PieceKind.BISHOP }) {
            val colours = pieces.map { (Squares.file(it.first) + Squares.rank(it.first)) % 2 }.toSet()
            return colours.size == 1
        }
        return false
    }
}

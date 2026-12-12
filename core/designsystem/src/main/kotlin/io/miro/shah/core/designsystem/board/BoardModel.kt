package io.miro.shah.core.designsystem.board

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Piece
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.Squares
import io.miro.shah.core.designsystem.ArrowKind
import io.miro.shah.core.designsystem.MoveQuality

/**
 * What the board draws: 64 cells (a1 = 0 … h8 = 63, as in `:core:chess`), plus the side to move and
 * the square of a king in check. The board does not need chess rules; legality comes from the
 * `legalMoves` lambda passed to [ChessBoard].
 */
@Immutable
class BoardPosition private constructor(
    cells: List<Piece?>,
    val sideToMove: Side,
    val checkSquare: Int?,
    internal val chessPosition: Position?,
) {
    constructor(cells: List<Piece?>, sideToMove: Side = Side.WHITE, checkSquare: Int? = null) :
        this(cells, sideToMove, checkSquare, null)

    private val cells: List<Piece?> = cells.toList()

    init {
        require(this.cells.size == 64) { "A board has 64 squares, got ${cells.size}" }
    }

    operator fun get(square: Int): Piece? = cells[square]

    fun occupied(): List<Int> = cells.indices.filter { cells[it] != null }

    override fun equals(other: Any?): Boolean =
        other is BoardPosition && other.cells == cells && other.sideToMove == sideToMove && other.checkSquare == checkSquare

    override fun hashCode(): Int = (cells.hashCode() * 31 + sideToMove.hashCode()) * 31 + (checkSquare ?: -1)

    override fun toString(): String = "BoardPosition(${placement()} ${if (sideToMove == Side.WHITE) 'w' else 'b'})"

    fun placement(): String = buildString {
        for (rank in 7 downTo 0) {
            var empty = 0
            for (file in 0..7) {
                val p = cells[Squares.of(file, rank)]
                if (p == null) empty++ else {
                    if (empty > 0) append(empty).also { empty = 0 }
                    append(p.fenChar)
                }
            }
            if (empty > 0) append(empty)
            if (rank > 0) append('/')
        }
    }

    companion object {
        val Empty = BoardPosition(List(64) { null })

        val Start: BoardPosition get() = fromPosition(Position.START)

        /** Full chess position → board (computes the check square). */
        fun fromPosition(position: Position): BoardPosition = BoardPosition(
            cells = List(64) { position[it] },
            sideToMove = position.sideToMove,
            checkSquare = if (position.inCheck) position.kingSquare(position.sideToMove).takeIf { it >= 0 } else null,
            chessPosition = position,
        )

        /**
         * "FEN-ish" input: accepts a full FEN or just the placement field. Does not validate chess rules
         * (useful for diagrams and previews). Returns null if the placement is malformed.
         */
        fun fromFen(fen: String, checkSquare: Int? = null): BoardPosition? {
            val fields = fen.trim().split(Regex("\\s+"))
            val ranks = fields.firstOrNull()?.split('/') ?: return null
            if (ranks.size != 8) return null
            val cells = arrayOfNulls<Piece>(64)
            for ((i, row) in ranks.withIndex()) {
                val rank = 7 - i
                var file = 0
                for (c in row) {
                    when {
                        c.isDigit() -> file += c - '0'
                        else -> {
                            val p = Piece.fromFen(c) ?: return null
                            if (file > 7) return null
                            cells[Squares.of(file, rank)] = p
                            file++
                        }
                    }
                }
                if (file != 8) return null
            }
            val side = if (fields.getOrNull(1) == "b") Side.BLACK else Side.WHITE
            return BoardPosition(cells.toList(), side, checkSquare)
        }
    }
}

@Immutable
data class BoardArrow(val from: Int, val to: Int, val kind: ArrowKind, val label: String? = null)

/** A key-square ring (3dp inner stroke in the arrow colour it relates to). */
@Immutable
data class BoardCircle(val square: Int, val kind: ArrowKind)

/** The current move's quality badge, drawn on [square] (the destination square). */
@Immutable
data class BoardBadge(val square: Int, val quality: MoveQuality)

/** Everything drawn on top of the squares that is not interaction state. */
@Immutable
data class BoardDecorations(
    val arrows: List<BoardArrow> = emptyList(),
    val circles: List<BoardCircle> = emptyList(),
    val badge: BoardBadge? = null,
    /** Queued premove (from/to tinted premove purple). */
    val premove: Move? = null,
    /** Coach hint step 1: pulsing saffron ring on this square. */
    val hint: Int? = null,
    /** v1.1 "this square is the problem" mark: red ring (r 0.41 sq, 0.07 sq stroke) with a 1.2 s opacity pulse; static under reduce motion. */
    val pulse: Int? = null,
) {
    companion object {
        val None = BoardDecorations()
    }
}

/** Board coordinates setting (BOARD.md §6): inside the squares (default) or off. */
enum class CoordinatesMode { Inside, Off }

/** How a position change is animated (DESIGN-SYSTEM §7.2). */
enum class BoardAnimation(val durationMs: Int) {
    /** The player's own tap-to-move. */
    UserTap(160),
    /** Drag-and-drop: the piece settles from the drop point. */
    UserDrag(90),
    /** Opponent / engine move: slower so the eye can follow it. */
    Opponent(220),
    /** Review next/prev. Becomes instant when steps arrive < 180 ms apart (scrubbing). */
    ReviewStep(140),
    /** Wrong answer undone in a moment/puzzle (piece slides back). */
    Undo(220),
    None(0),
}

/** Who may move pieces on the board. Legality still comes from the legal-move provider. */
@Immutable
data class BoardInteraction(
    val movableSides: Set<Side> = setOf(Side.WHITE, Side.BLACK),
    val showLegalMoves: Boolean = true,
    /** Long-press arrows/rings (Review and free board only — never in Play, BOARD.md §4). */
    val allowArrowDrawing: Boolean = false,
    val coordinates: CoordinatesMode = CoordinatesMode.Inside,
    /** R21: strict side-to-move enforcement by default; only true in an explicit, opt-in pass-turn mode. */
    val allowOutOfTurn: Boolean = false,
) {
    val enabled: Boolean get() = movableSides.isNotEmpty()

    /** True iff a piece of [side] may be picked up or moved when [sideToMove] has the turn. */
    fun canMove(side: Side, sideToMove: Side): Boolean =
        side in movableSides && (allowOutOfTurn || side == sideToMove)

    companion object {
        val ReadOnly = BoardInteraction(movableSides = emptySet())
        fun play(mySide: Side, myTurn: Boolean) =
            BoardInteraction(movableSides = if (myTurn) setOf(mySide) else emptySet())
        val Review = BoardInteraction(allowArrowDrawing = true)
    }
}

// ---------------------------------------------------------------------------------------------
// Position transitions (pure; unit-tested)
// ---------------------------------------------------------------------------------------------

/** A piece sliding from [from] (board units: file, rank; may be fractional for a drop point) to [to]. */
@Immutable
data class PieceMotion(val piece: Piece, val from: Offset, val to: Int, val promotedTo: Piece? = null)

/** What changes between two positions: sliding pieces, pieces fading out (captures) and fading in. */
@Immutable
data class PositionTransition(
    val motions: List<PieceMotion>,
    val vanished: List<Pair<Int, Piece>>,
    val appeared: List<Pair<Int, Piece>>,
) {
    /** Squares whose piece is drawn by the transition instead of statically. */
    val animatedTargets: Set<Int> = (motions.map { it.to } + appeared.map { it.first }).toSet()

    val isEmpty: Boolean get() = motions.isEmpty() && vanished.isEmpty() && appeared.isEmpty()

    companion object {
        val None = PositionTransition(emptyList(), emptyList(), emptyList())

        /**
         * Diffs [old] → [new]. [move] (if known) pins the main mover, so captures and promotions are
         * attributed correctly; other changes (castling rook, multi-ply jumps in review) are paired
         * greedily by identical piece and shortest distance. Unpaired old pieces fade out (captured),
         * unpaired new pieces fade in.
         *
         * @param dropPoint if the mover was dropped by drag, its start point in board units.
         */
        fun between(old: BoardPosition, new: BoardPosition, move: Move? = null, dropPoint: Offset? = null): PositionTransition {
            val removed = (0 until 64).filter { old[it] != null && old[it] != new[it] }.toMutableList()
            val added = (0 until 64).filter { new[it] != null && old[it] != new[it] }.toMutableList()
            val motions = ArrayList<PieceMotion>()

            if (move != null) {
                val mover = old[move.from]
                val landed = new[move.to]
                if (mover != null && landed != null && mover.side == landed.side && move.from in removed && move.to in added) {
                    val promoted = if (mover.kind == PieceKind.PAWN && landed.kind != PieceKind.PAWN) landed else null
                    val start = dropPoint ?: Offset(Squares.file(move.from).toFloat(), Squares.rank(move.from).toFloat())
                    motions += PieceMotion(mover, start, move.to, promoted)
                    removed.remove(move.from)
                    added.remove(move.to)
                }
            }
            // Greedy pairing of the remaining changes by identical piece, nearest first.
            val pairs = ArrayList<Triple<Int, Int, Int>>() // dist, from, to
            for (a in added) for (r in removed) if (old[r] == new[a]) pairs += Triple(dist(r, a), r, a)
            pairs.sortWith(compareBy({ it.first }, { it.second }, { it.third }))
            val usedFrom = HashSet<Int>()
            val usedTo = HashSet<Int>()
            for ((_, r, a) in pairs) {
                if (r in usedFrom || a in usedTo) continue
                usedFrom += r; usedTo += a
                motions += PieceMotion(old[r]!!, Offset(Squares.file(r).toFloat(), Squares.rank(r).toFloat()), a)
            }
            removed.removeAll(usedFrom)
            added.removeAll(usedTo)
            return PositionTransition(
                motions = motions,
                vanished = removed.map { it to old[it]!! },
                appeared = added.map { it to new[it]!! },
            )
        }

        private fun dist(a: Int, b: Int): Int {
            val df = Squares.file(a) - Squares.file(b)
            val dr = Squares.rank(a) - Squares.rank(b)
            return df * df + dr * dr
        }
    }
}

package io.miro.shah.feature.play

import io.miro.shah.core.analysis.Board
import io.miro.shah.core.analysis.Detectors
import io.miro.shah.core.analysis.MateSearch
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Rules
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.Squares
import io.miro.shah.core.engine.EngineEval
import io.miro.shah.core.engine.Score
import io.miro.shah.core.engine.Side as EngineSide

enum class BlunderGateKind {
    HANGS_PIECE,
    ALLOWS_MATE,
}

data class BlunderGateWarning(
    val uci: String,
    val san: String,
    val kind: BlunderGateKind,
)

data class ThreatArrow(
    val from: Int,
    val to: Int,
    val isUrgent: Boolean,
)

data class ThreatOverlay(
    val arrows: List<ThreatArrow> = emptyList(),
    val pulseSquare: Int? = null,
) {
    val isEmpty: Boolean get() = arrows.isEmpty() && pulseSquare == null

    companion object {
        val Empty = ThreatOverlay()
    }
}

/**
 * Grounded inline coaching note for [CoachTalkLevel.EXPLAINS].
 * Strictly built from deterministic board facts — never invents engine evaluations.
 */
sealed interface CoachNote {
    data class PlayerCheck(val san: String) : CoachNote
    data class PlayerCastled(val san: String, val kingSide: Boolean) : CoachNote
    data class PlayerCaptured(val san: String, val capturedKind: PieceKind) : CoachNote
    data class PlayerLeftHanging(val san: String, val pieceKind: PieceKind, val square: String) : CoachNote
    data class PlayerDeveloped(val san: String, val pieceKind: PieceKind) : CoachNote
    data class PlayerQuiet(val san: String) : CoachNote

    data class OpponentCheck(val san: String) : CoachNote
    data class OpponentThreatensHanging(val san: String, val pieceKind: PieceKind, val square: String) : CoachNote
    data class OpponentCaptured(val san: String, val capturedKind: PieceKind) : CoachNote
    data class OpponentCastled(val san: String) : CoachNote
    data class OpponentMoved(val san: String) : CoachNote
}

/**
 * Cheap, deterministic board detectors supporting:
 * - D4 Blunder-Check Gate (COACH-BRAIN §4.2): pauses moves that hang >= 3 pawns or allow mate in 1–2.
 * - Threat Eye: highlights immediate check, mate-in-1 threat, or hanging minor/major pieces.
 * - Inline EXPLAINS coaching notes grounded solely in board facts.
 * - Draw offer evaluation after move 15.
 */
object PlayCoach {
    const val MIN_DRAW_OFFER_MOVE = 15
    private const val DRAW_ACCEPT_ENGINE_CP = 50
    private const val BLUNDER_HANG_THRESHOLD = 3
    private const val MATE_IN_TWO_BUDGET = 8_000

    /**
     * D4 Blunder-Check Gate: returns a warning (without spoiling the opponent's reply) when [uci]
     * leaves a piece worth >= 3 pawns en prise or allows a forced mate in 1–2.
     */
    fun checkBlunderGate(position: Position, uci: String): BlunderGateWarning? {
        val move = Move.parse(uci) ?: return null
        if (!position.isLegal(move)) return null
        // Do not pause on a forced single legal move.
        if (position.legalMoves().size <= 1) return null

        val child = position.play(move)
        if (child.isCheckmate) return null

        val san = position.uciToSan(uci)

        // 1. Allows mate in 1 or 2.
        if (MateSearch.mateInOne(child) != null) {
            return BlunderGateWarning(uci, san, BlunderGateKind.ALLOWS_MATE)
        }
        if (MateSearch(budget = MATE_IN_TWO_BUDGET).win(child, 2) != null) {
            return BlunderGateWarning(uci, san, BlunderGateKind.ALLOWS_MATE)
        }

        // 2. Newly hanging piece worth >= 3 pawns (via existing Detectors.hangingAllowed).
        val newlyHanging = Detectors.hangingAllowed(position, move)
        if (newlyHanging != null && newlyHanging.materialLost >= BLUNDER_HANG_THRESHOLD) {
            return BlunderGateWarning(uci, san, BlunderGateKind.HANGS_PIECE)
        }

        // 3. Any piece worth >= 3 pawns left en prise after the move (including ignoring an existing attack).
        val side = position.sideToMove
        val base = Board.material(position, side)
        for (sq in Board.hangingPieces(child, side)) {
            val piece = child[sq] ?: continue
            if (piece.kind.value < BLUNDER_HANG_THRESHOLD) continue
            for (capture in child.legalMoves().filter { it.to == sq }) {
                val after = Rules.play(child, capture)
                val settled = Board.settle(after)
                if (settled.score <= -Board.MATE) continue
                if (MateSearch.mateInOne(after) != null) continue
                val lost = base - settled.score
                if (lost >= BLUNDER_HANG_THRESHOLD) {
                    return BlunderGateWarning(uci, san, BlunderGateKind.HANGS_PIECE)
                }
            }
        }

        return null
    }

    /**
     * Computes immediate opponent threats for [side] on [position] (when it is [side]'s turn).
     */
    fun threatOverlay(position: Position, side: Side): ThreatOverlay {
        if (position.sideToMove != side) return ThreatOverlay.Empty
        val opponent = side.opposite

        if (position.inCheck) {
            val kingSq = position.kingSquare(side)
            if (kingSq >= 0) {
                val checkers = Board.attackers(position, kingSq, opponent)
                return ThreatOverlay(
                    arrows = checkers.map { ThreatArrow(it, kingSq, isUrgent = true) },
                    pulseSquare = kingSq,
                )
            }
        }

        // Null-move mate-in-1 threat if player were to pass.
        val passed = Rules.nullMove(position)
        val mateThreat = passed?.let { MateSearch.mateInOne(it)?.firstOrNull() }
        if (mateThreat != null) {
            return ThreatOverlay(
                arrows = listOf(ThreatArrow(mateThreat.from, mateThreat.to, isUrgent = true)),
                pulseSquare = mateThreat.to,
            )
        }

        // Hanging minor/major pieces (value >= 3).
        val hanging = Board.hangingPieces(position, side)
            .filter { (position[it]?.kind?.value ?: 0) >= 3 }
            .sortedByDescending { position[it]?.kind?.value ?: 0 }
        if (hanging.isEmpty()) return ThreatOverlay.Empty

        val arrows = hanging.take(2).mapNotNull { sq ->
            val attacker = Board.availableAttackers(position, sq, opponent)
                .minByOrNull { position[it]?.kind?.value ?: Int.MAX_VALUE }
            attacker?.let { ThreatArrow(it, sq, isUrgent = false) }
        }
        return ThreatOverlay(arrows = arrows, pulseSquare = hanging.first())
    }

    /**
     * Builds a grounded, second-person board-fact coaching note after [move] is played.
     */
    fun explainMove(before: Position, after: Position, move: Move, san: String, playerSide: Side): CoachNote {
        val byPlayer = before.sideToMove == playerSide
        val captured = Board.captured(before, move)
        val isCastle = san.startsWith("O-O")

        if (byPlayer) {
            if (after.inCheck) return CoachNote.PlayerCheck(san)
            val hangingSq = highestHangingSquare(after, playerSide)
            if (hangingSq != null) {
                val piece = after[hangingSq]!!
                return CoachNote.PlayerLeftHanging(san, piece.kind, Squares.name(hangingSq))
            }
            if (isCastle) return CoachNote.PlayerCastled(san, kingSide = !san.startsWith("O-O-O"))
            if (captured != null) return CoachNote.PlayerCaptured(san, captured.kind)
            val mover = before[move.from]
            val homeRank = if (playerSide == Side.WHITE) 0 else 7
            if (mover != null &&
                (mover.kind == PieceKind.KNIGHT || mover.kind == PieceKind.BISHOP) &&
                Squares.rank(move.from) == homeRank &&
                Squares.rank(move.to) != homeRank
            ) {
                return CoachNote.PlayerDeveloped(san, mover.kind)
            }
            return CoachNote.PlayerQuiet(san)
        } else {
            if (after.inCheck) return CoachNote.OpponentCheck(san)
            val hangingSq = highestHangingSquare(after, playerSide)
            if (hangingSq != null) {
                val piece = after[hangingSq]!!
                return CoachNote.OpponentThreatensHanging(san, piece.kind, Squares.name(hangingSq))
            }
            if (captured != null) return CoachNote.OpponentCaptured(san, captured.kind)
            if (isCastle) return CoachNote.OpponentCastled(san)
            return CoachNote.OpponentMoved(san)
        }
    }

    private fun highestHangingSquare(position: Position, side: Side): Int? =
        Board.hangingPieces(position, side)
            .filter { (position[it]?.kind?.value ?: 0) >= 3 }
            .maxByOrNull { position[it]?.kind?.value ?: 0 }

    /**
     * Decides whether the bot accepts a draw offer on [position].
     * Requires move >= [MIN_DRAW_OFFER_MOVE] and an equal/drawish (or player-favourable) evaluation.
     */
    fun shouldAcceptDraw(position: Position, engineSide: Side, eval: EngineEval?): Boolean {
        if (position.fullmoveNumber < MIN_DRAW_OFFER_MOVE) return false
        val score = eval?.score
        if (score != null) {
            return when (score) {
                is Score.Cp -> {
                    val engineCp = if (engineSide == Side.WHITE) score.value else -score.value
                    engineCp <= DRAW_ACCEPT_ENGINE_CP
                }
                is Score.Mate -> {
                    val engineWins = (score.winner == EngineSide.WHITE && engineSide == Side.WHITE) ||
                        (score.winner == EngineSide.BLACK && engineSide == Side.BLACK)
                    !engineWins
                }
            }
        }
        // Fallback when engine provides no score: accept if material is roughly equal or player is ahead.
        val engineMaterial = Board.material(position, engineSide)
        return engineMaterial <= 1
    }
}
package io.miro.shah.core.analysis

import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Rules
import io.miro.shah.core.chess.Side

/**
 * Mistake and tactic detectors. Each works on the exact board and returns a structured [Fact] with a legal,
 * replayed line, or null. When engine output is supplied, a finding the engine disagrees with is dropped (the
 * board search has a short horizon; the engine has the last word on *whether* a line is good, the board on
 * *what* it does).
 *
 * Engine arguments: [parentEval] = MultiPV of the position before the move; [childEval] = evaluation after it.
 */
object Detectors {
    /** Win-chance tolerance for treating a non-top engine line as endorsed. */
    const val ENDORSE_TOLERANCE = 3.0

    /** Whether [uci] is the engine's choice in [eval] (or within [ENDORSE_TOLERANCE]); null without engine data. */
    fun endorsed(eval: EngineEval?, uci: String, side: Side): Boolean? {
        val best = eval?.best ?: return null
        if (best.firstMove == uci) return true
        val line = eval.lineFor(uci) ?: return false
        return WinChance.forSide(best.score, side) - WinChance.forSide(line.score, side) <= ENDORSE_TOLERANCE
    }

    private fun lineOf(pos: Position, moves: List<Move>): VerifiedLine? = VerifiedLine.of(pos, moves.map { it.uci })

    // ------------------------------------------------------------------ hanging pieces

    /**
     * ALLOWED: after [played], a piece of the mover (knight or more) that was not loose before can be won by the
     * opponent: net loss ≥ 2 pawns counted from the position *before* the move, so an even trade is not reported.
     */
    fun hangingAllowed(parent: Position, played: Move, childEval: EngineEval? = null): HangingPieceFact? {
        val side = parent.sideToMove
        val child = parent.play(played)
        if (child.isCheckmate) return null
        val base = Board.material(parent, side)
        val wasLoose = Board.hangingPieces(parent, side).map { if (it == played.from) played.to else it }.toSet()
        var best: HangingPieceFact? = null
        for (sq in Board.hangingPieces(child, side)) {
            if (sq in wasLoose) continue
            val piece = child[sq]!!
            if (piece.kind.value < 3) continue
            for (capture in child.legalMoves().filter { it.to == sq }) {
                val after = Rules.play(child, capture)
                val settled = Board.settle(after)
                if (settled.score <= -Board.MATE) continue // the capture is answered by mate: not a loss
                if (MateSearch.mateInOne(after) != null) continue // a sacrifice for mate, not a hanging piece
                val lost = base - settled.score
                if (lost < 2 || (best != null && lost <= best.materialLost)) continue
                val line = lineOf(child, listOf(capture) + settled.moves) ?: continue
                val endorse = childEval?.best?.firstMove?.let { it == capture.uci }
                if (endorse == false && childEval.lineFor(capture.uci) == null) continue
                best = HangingPieceFact(
                    Role.ALLOWED, PieceOn.of(piece, sq),
                    Board.availableAttackers(child, sq, side.opposite).mapNotNull { PieceOn.at(child, it) },
                    Board.availableAttackers(child, sq, side).mapNotNull { PieceOn.at(child, it) },
                    line, lost, endorse == true,
                )
            }
        }
        return best
    }

    /**
     * MISSED: before [played], an opponent piece could be captured for a proven gain of ≥ 2 (every reply tried),
     * the played move does not gain as much, and (with engine data) the engine endorses the capture.
     */
    fun hangingMissed(parent: Position, played: Move, parentEval: EngineEval? = null): HangingPieceFact? {
        val side = parent.sideToMove
        val targets = Board.hangingPieces(parent, side.opposite).filter { parent[it]!!.kind.value >= 3 }
        if (targets.isEmpty()) return null
        val captures = parent.legalMoves().filter { it.to in targets }
        val best = TacticSearch.best(parent, 2, captures) ?: return null
        if (best.first == played) return null
        val playedGain = TacticSearch.evaluate(parent, played, Int.MIN_VALUE)?.gain ?: Int.MIN_VALUE
        if (playedGain >= best.gain) return null
        val endorse = endorsed(parentEval, best.first.uci, side)
        if (endorse == false) return null
        val sq = best.first.to
        return HangingPieceFact(
            Role.MISSED, PieceOn.at(parent, sq)!!,
            Board.availableAttackers(parent, sq, side).mapNotNull { PieceOn.at(parent, it) },
            Board.availableAttackers(parent, sq, side.opposite).mapNotNull { PieceOn.at(parent, it) },
            lineOf(parent, best.line) ?: return null, best.gain, endorse == true,
        )
    }

    // ------------------------------------------------------------------ tactics

    /** The best tactic (mate in 1/2 first, then a proven material gain ≥ 2) for the side to move, as a fact. */
    fun tacticFor(pos: Position, role: Role, eval: EngineEval? = null, minGain: Int = 2): TacticFact? {
        val side = pos.sideToMove
        MateSearch.shortest(pos)?.let { (n, line) ->
            val endorse = endorsed(eval, line.first().uci, side)
            if (endorse != false) return fact(pos, role, line, null, n, endorse == true)
        }
        val gain = TacticSearch.best(pos, minGain) ?: return null
        val endorse = endorsed(eval, gain.first.uci, side)
        if (endorse == false) return null
        return fact(pos, role, gain.line, gain.gain.takeIf { gain.mateIn == null }, gain.mateIn, endorse == true)
    }

    private fun fact(pos: Position, role: Role, line: List<Move>, gain: Int?, mateIn: Int?, endorsed: Boolean): TacticFact? {
        val named = Motifs.name(pos, line, mateIn)
        val verified = lineOf(pos, line) ?: return null
        return TacticFact(named.motif, role, pos.sideToMove, named.attacker, named.targets, verified, gain, mateIn, endorsed)
    }

    /**
     * MISSED: the mover had a proven tactic (fork, pin, skewer, discovered attack, back-rank or short mate, trapped
     * piece...) and [played] is not it and gains less. With engine data the tactic must be endorsed.
     */
    fun missedTactic(parent: Position, played: Move, parentEval: EngineEval? = null): TacticFact? {
        val t = tacticFor(parent, Role.MISSED, parentEval) ?: return null
        if (t.line.uci.first() == played.uci) return null
        // Mating anyway (another mate in the same number of moves) is not a miss.
        if (t.mateIn != null) return if (keepsMate(parent, played, t.mateIn)) null else t
        val playedGain = TacticSearch.evaluate(parent, played, Int.MIN_VALUE)?.gain ?: Int.MIN_VALUE
        return if (playedGain >= (t.materialGain ?: 0)) null else t
    }

    /** The played move also forces mate within the same number of moves (so nothing was missed). */
    private fun keepsMate(parent: Position, played: Move, mateIn: Int): Boolean {
        val child = parent.play(played)
        if (child.isCheckmate) return true
        if (mateIn < 2) return false
        // Every reply must allow mate in one.
        val replies = child.legalMoves()
        return replies.isNotEmpty() && replies.all { r -> MateSearch.mateInOne(Rules.play(child, r)) != null }
    }

    /**
     * ALLOWED: after [played], the opponent has a proven tactic that was not already available before the move
     * (that case is [missedThreat]). Gains are counted from before the move, so recapturing is not a tactic.
     */
    fun allowedTactic(parent: Position, played: Move, childEval: EngineEval? = null): TacticFact? {
        val child = parent.play(played)
        if (child.legalMoves().isEmpty()) return null
        val t = tacticFor(child, Role.ALLOWED, childEval) ?: return null
        if (t.mateIn == null) {
            val captured = Board.material(child, child.sideToMove) - Board.material(parent, child.sideToMove)
            val net = (t.materialGain ?: 0) + captured
            if (net < 2) return null
            if (threatBefore(parent)?.let { it.first.uci == t.line.uci.first() } == true) return null
            return t.copy(materialGain = net)
        }
        if (threatBefore(parent)?.let { it.mateIn != null && it.first.uci == t.line.uci.first() } == true) return null
        return t
    }

    /** What the opponent threatened before the move (turn passed): mate or a proven gain. Null in check. */
    private fun threatBefore(parent: Position): ForcedGain? {
        val passed = Rules.nullMove(parent) ?: return null
        MateSearch.shortest(passed, 1)?.let { (n, line) -> return ForcedGain(line.first(), line, Board.MATE, n) }
        return TacticSearch.best(passed, 2)
    }

    /**
     * MISSED THREAT: the opponent already threatened something (shown with the turn passed), [played] did not stop
     * it, and the same move still works after [played]. Gains are counted from before the move.
     */
    fun missedThreat(parent: Position, played: Move, childEval: EngineEval? = null): MissedThreatFact? {
        val passed = Rules.nullMove(parent) ?: return null
        val threat = MateSearch.shortest(passed, 1)?.let { (n, line) -> ForcedGain(line.first(), line, Board.MATE, n) }
            ?: TacticSearch.best(passed, 2) ?: return null
        val child = parent.play(played)
        if (child.legalMoves().isEmpty() || !child.isLegal(threat.first)) return null
        val endorse = endorsed(childEval, threat.first.uci, child.sideToMove)
        if (endorse == false) return null
        val now: TacticFact = if (threat.mateIn != null) {
            val line = MateSearch().win(child, 1, threat.first)?.takeIf { it.first() == threat.first } ?: return null
            fact(child, Role.ALLOWED, line, null, 1, endorse == true) ?: return null
        } else {
            val g = TacticSearch.evaluate(child, threat.first, Int.MIN_VALUE) ?: return null
            val captured = Board.material(child, child.sideToMove) - Board.material(parent, child.sideToMove)
            val net = g.gain + captured
            if (net < 2) return null
            fact(child, Role.ALLOWED, g.line, net, null, endorse == true) ?: return null
        }
        val before = lineOf(passed, threat.line) ?: return null
        return MissedThreatFact(before, now)
    }

    /**
     * PLAYED: the move itself is a proven tactic (mate or a gain ≥ 2 against every defence). A recapture on the square
     * of the opponent's [previous] capture is an exchange, not a tactic, and is not reported.
     */
    fun playedTactic(parent: Position, played: Move, previous: Move? = null, beforePrevious: Position? = null): TacticFact? {
        if (previous != null && previous.to == played.to && Board.isCapture(parent, played) &&
            (beforePrevious == null || Board.isCapture(beforePrevious, previous))) return null
        val child = parent.play(played)
        if (child.isCheckmate) return fact(parent, Role.PLAYED, listOf(played), null, 1, false)
        val mate2 = MateSearch().win(parent, 2, played)?.takeIf { it.first() == played }
        if (mate2 != null) return fact(parent, Role.PLAYED, mate2, null, (mate2.size + 1) / 2, false)
        val g = TacticSearch.evaluate(parent, played, 2) ?: return null
        return fact(parent, Role.PLAYED, g.line, g.gain, null, false)
    }
}

/**
 * Board-verified sacrifice along the played line, ported from chesskey `EngineJudgment.sacrifice(sustained = true)`:
 * the reply takes a piece (not a pawn) the move offered, and the mover stays ≥ 2 pawns down through the replayed
 * line without an immediate recapture that restores material.
 */
object Sacrifice {
    fun detect(parent: Position, move: Move, playedLine: List<String>): SacrificeFact? {
        if (playedLine.size < 3 || playedLine.first() != move.uci) return null
        val witness = playedLine.take(7)
        val boards = io.miro.shah.core.chess.Notation.walk(parent, witness)
        if (boards.size < 3) return null
        if (boards.size != witness.size || boards.size < 5 && (boards.size != 3 || !Rules.inCheck(boards.last()))) return null
        val reply = Move.parse(playedLine[1]) ?: return null
        val side = parent.sideToMove
        val offered = boards[0][reply.to] ?: return null
        if (offered.side != side || offered.kind == PieceKind.PAWN || offered.kind == PieceKind.KING) return null
        if (reply.to != move.to && Board.hanging(parent, reply.to)) return null
        // A capture of something at least as valuable is a trade, not a sacrifice.
        val takenByMove = Board.captured(parent, move)?.kind?.value ?: 0
        if (takenByMove >= offered.kind.value) return null
        val before = Board.material(parent, side)
        if (boards.filterIndexed { i, _ -> i >= 2 && i % 2 == 0 }.any { Board.material(it, side) > before - 2 }) return null
        val accepted = boards[1]
        if (accepted.legalMoves().any { r ->
                r.to == reply.to && Board.isCapture(accepted, r) && Board.material(Rules.play(accepted, r), side) >= before
            }) return null
        if (Board.material(boards[2], side) > before - 2 || Board.material(boards.last(), side) > before - 2) return null
        val line = VerifiedLine.of(parent, witness) ?: return null
        return SacrificeFact(PieceOn.of(offered, reply.to), before - Board.material(boards.last(), side), line)
    }
}

package io.miro.shah.feature.play

import io.miro.shah.core.analysis.Board
import io.miro.shah.core.analysis.Detectors
import io.miro.shah.core.analysis.FindingCode
import io.miro.shah.core.analysis.MateSearch
import io.miro.shah.core.analysis.Motif
import io.miro.shah.core.analysis.Understanding
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Rules
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.Squares
import io.miro.shah.core.data.learning.NemesisMappings
import io.miro.shah.core.data.learning.PatternKeys
import io.miro.shah.core.data.profile.ProfileAggregates
import io.miro.shah.core.engine.EngineEval
import io.miro.shah.core.engine.Score
import io.miro.shah.core.engine.Side as EngineSide
import kotlin.math.abs

/** Result of deterministic Nemesis steering on one bot turn. */
data class NemesisSteerDecision(
    val uci: String,
    val steered: Boolean,
    val motifScore: Int,
)

/**
 * Deterministic, fast Nemesis bot steering and human pattern-repetition tracker (P1 #12).
 *
 * Uses [NemesisMappings.steeringMotifsFor] and `:core:analysis` (`Board`, `Detectors`, `MateSearch`,
 * `Understanding`) without ever requesting live engine analysis. Candidate bot moves are filtered
 * through a strict tactical safety gate so the bot plays realistic chess and never blunders a piece
 * or mate just to steer, falling back cleanly to the engine's [engineBestUci] whenever no safe
 * steering move improves upon it.
 */
object NemesisSteering {
    /** Minimum human moves in a loss/resignation to qualify for the BOT_GAME Nemesis seal. */
    const val MIN_CLEAN_HUMAN_MOVES = 6

    /** Maximum material drop (in pawn units) allowed relative to the engine's baseline move. */
    internal const val MAX_MATERIAL_DROP_PAWNS = 1

    /** Maximum centipawn drop allowed when engine MultiPV eval scores both moves. */
    internal const val MAX_CENTIPAWN_TOLERANCE = 120

    /** Minimum motif score required to override the engine's baseline move. */
    internal const val MIN_STEER_SCORE = 20

    private const val STEER_MATE_BUDGET = 3_000
    private const val REPEAT_MATE_BUDGET = 6_000
    private val CENTRE_SQUARES = listOf("d4", "e4", "d5", "e5").map(Squares::sq)

    /**
     * Picks a deterministic bot move for [position] targeting [patternKey], using [engineBestUci] as
     * the realistic baseline and fallback. Never returns an illegal move.
     */
    fun chooseMove(
        position: Position,
        patternKey: String,
        engineBestUci: String?,
        engineEval: EngineEval? = null,
    ): NemesisSteerDecision? {
        val fallbackUci = engineBestUci?.takeIf { position.isLegal(it) } ?: return null
        val engineMove = Move.parse(fallbackUci) ?: return NemesisSteerDecision(fallbackUci, steered = false, motifScore = 0)
        val motifs = NemesisMappings.steeringMotifsFor(patternKey)
        if (motifs.isEmpty()) return NemesisSteerDecision(fallbackUci, steered = false, motifScore = 0)

        val legal = position.legalMoves().sortedBy { it.uci }
        if (legal.size <= 1) return NemesisSteerDecision(fallbackUci, steered = false, motifScore = 0)

        val botSide = position.sideToMove
        val baselineChild = Rules.play(position, engineMove)
        if (baselineChild.isCheckmate) {
            return NemesisSteerDecision(fallbackUci, steered = false, motifScore = 0)
        }

        val baselineBotMat = settledBotMaterial(position, engineMove)
        val baselineScore = scoreMoveForMotifs(position, engineMove, motifs)

        var bestMove: Move = engineMove
        var bestMotifScore = baselineScore
        var bestMat = baselineBotMat

        for (candidate in legal) {
            if (candidate == engineMove) continue
            if (!isWithinEngineTolerance(candidate.uci, engineEval, botSide)) continue

            val child = Rules.play(position, candidate)
            if (!isCandidateSafe(position, candidate, child, baselineBotMat)) continue

            val candScore = scoreMoveForMotifs(position, candidate, motifs)
            if (candScore < MIN_STEER_SCORE) continue

            val candMat = settledBotMaterial(position, candidate)
            val improves = when {
                candScore > bestMotifScore -> true
                candScore == bestMotifScore && bestMove != engineMove && candMat > bestMat -> true
                else -> false
            }
            if (improves) {
                bestMove = candidate
                bestMotifScore = candScore
                bestMat = candMat
            }
        }

        val steered = bestMove != engineMove
        return NemesisSteerDecision(
            uci = bestMove.uci,
            steered = steered,
            motifScore = if (steered) bestMotifScore else baselineScore,
        )
    }

    /**
     * Deterministically checks whether a human's committed move [played] from [before] repeated the
     * target Nemesis [patternKey].
     */
    fun didHumanRepeatPattern(before: Position, played: Move, patternKey: String): Boolean {
        if (!before.isLegal(played)) return false
        val key = ProfileAggregates.pattern(patternKey)
        if (key.isBlank()) return false

        val humanSide = before.sideToMove
        val child = Rules.play(before, played)
        if (child.isCheckmate) return false

        return when (key) {
            "HANGING_PIECE" -> repeatsHangingPiece(before, played, child, humanSide)
            "MISSED_FREE_PIECE" -> Detectors.hangingMissed(before, played) != null
            "ALLOWED_MATE" -> allowsShortMate(child)
            "MISSED_MATE" -> Detectors.missedTactic(before, played)?.mateIn != null
            "BACK_RANK" -> repeatsBackRank(before, played, child, humanSide)
            "FORK" -> repeatsSpecificMotif(before, played, Motif.FORK)
            "PIN" -> repeatsSpecificMotif(before, played, Motif.PIN)
            "SKEWER" -> repeatsSpecificMotif(before, played, Motif.SKEWER)
            "DISCOVERED_ATTACK" -> repeatsSpecificMotif(before, played, Motif.DISCOVERED_ATTACK)
            "TRAPPED_PIECE" -> repeatsSpecificMotif(before, played, Motif.TRAPPED_PIECE)
            "ALLOWED_TACTIC" -> Detectors.allowedTactic(before, played) != null
            "MISSED_TACTIC" -> Detectors.missedTactic(before, played) != null
            "MISSED_THREAT" -> Detectors.missedThreat(before, played) != null
            PatternKeys.OPENING_PHASE ->
                before.fullmoveNumber <= 12 &&
                    (repeatsHangingPiece(before, played, child, humanSide) ||
                        Detectors.allowedTactic(before, played) != null ||
                        MateSearch.mateInOne(child) != null)
            PatternKeys.TIME_PRESSURE ->
                repeatsHangingPiece(before, played, child, humanSide) ||
                    Detectors.allowedTactic(before, played) != null ||
                    MateSearch.mateInOne(child) != null
            else ->
                repeatsHangingPiece(before, played, child, humanSide) ||
                    Detectors.allowedTactic(before, played) != null
        }
    }

    /** Bot's settled material after playing [move] from [pos] (bot's perspective, pawn units). */
    internal fun settledBotMaterial(pos: Position, move: Move): Int {
        val child = Rules.play(pos, move)
        if (child.isCheckmate) return Board.MATE
        if (MateSearch.mateInOne(child) != null) return -Board.MATE
        return -Board.settle(child).score
    }

    /** Tactical safety gate: prevents the bot from hanging material or walking into short mates just to steer. */
    internal fun isCandidateSafe(
        pos: Position,
        candidate: Move,
        child: Position,
        baselineBotMat: Int,
    ): Boolean {
        if (child.isCheckmate) return true
        if (MateSearch.mateInOne(child) != null) return false
        if (MateSearch(budget = STEER_MATE_BUDGET).win(child, 2) != null) return false
        if (Detectors.hangingAllowed(pos, candidate) != null) return false
        val candMat = -Board.settle(child).score
        if (candMat < baselineBotMat - MAX_MATERIAL_DROP_PAWNS) return false
        return true
    }

    /** Optional engine MultiPV centipawn safety gate when [engineEval] scores multiple moves. */
    internal fun isWithinEngineTolerance(
        candidateUci: String,
        engineEval: EngineEval?,
        botSide: Side,
    ): Boolean {
        val best = engineEval?.best ?: return true
        val candLine = engineEval.lines.firstOrNull { it.firstMove == candidateUci } ?: return true
        val bestCp = scoreForSideCp(best.score, botSide) ?: return true
        val candCp = scoreForSideCp(candLine.score, botSide) ?: return true
        return bestCp - candCp <= MAX_CENTIPAWN_TOLERANCE
    }

    private fun scoreForSideCp(score: Score, side: Side): Int? = when (score) {
        is Score.Cp -> if (side == Side.WHITE) score.value else -score.value
        is Score.Mate -> {
            val botWins = (score.winner == EngineSide.WHITE && side == Side.WHITE) ||
                (score.winner == EngineSide.BLACK && side == Side.BLACK)
            if (botWins) 10_000 else -10_000
        }
    }

    /**
     * Scores how well [move] (played by `pos.sideToMove`) creates or intensifies positions featuring
     * [motifs]. Purely deterministic and fast.
     */
    internal fun scoreMoveForMotifs(pos: Position, move: Move, motifs: Set<String>): Int {
        val botSide = pos.sideToMove
        val humanSide = botSide.opposite
        val child = Rules.play(pos, move)
        var score = 0

        if (Motif.FORK.name in motifs) {
            score = maxOf(score, scoreFork(child, move, botSide, humanSide))
        }
        if (Motif.PIN.name in motifs) {
            score = maxOf(score, scorePinOrSkewer(pos, child, move, botSide, humanSide, FindingCode.PIN))
        }
        if (Motif.SKEWER.name in motifs) {
            score = maxOf(score, scorePinOrSkewer(pos, child, move, botSide, humanSide, FindingCode.SKEWER))
        }
        if (Motif.DISCOVERED_ATTACK.name in motifs) {
            score = maxOf(score, scoreDiscoveredAttack(pos, child, move, botSide, humanSide))
        }
        if (Motif.BACK_RANK_MATE.name in motifs) {
            score = maxOf(score, scoreBackRank(child, move, botSide, humanSide))
        }
        if (Motif.MATE_IN_1.name in motifs || Motif.MATE_IN_2.name in motifs) {
            score = maxOf(score, scoreMatePressure(pos, child, move, botSide, humanSide))
        }
        if (Motif.HANGING_PIECE.name in motifs) {
            score = maxOf(score, scoreHangingPressure(pos, child, move, botSide, humanSide))
        }
        if (Motif.TRAPPED_PIECE.name in motifs) {
            score = maxOf(score, scoreTrappedPiece(pos, child, move, botSide, humanSide))
        }
        if (Motif.WINS_MATERIAL.name in motifs) {
            score = maxOf(score, scoreMaterialTension(pos, child, move, botSide, humanSide))
        }
        if (PatternKeys.OPENING_PHASE in motifs) {
            score = maxOf(score, scoreOpeningChallenge(pos, child, move, botSide))
        }
        if (PatternKeys.TIME_PRESSURE in motifs) {
            score = maxOf(score, scoreForcingQuestion(pos, child, move, botSide, humanSide))
        }
        return score
    }

    private fun scoreFork(child: Position, move: Move, botSide: Side, humanSide: Side): Int {
        val directFork = Board.forkTargets(child, move.to)
        if (directFork.size >= 2) return 90

        // Null-move: does the moved piece threaten a fork next turn?
        val passed = Rules.nullMove(child)
        if (passed != null) {
            val mover = passed[move.to]
            if (mover != null && mover.side == botSide) {
                for (next in passed.legalMoves()) {
                    if (next.from != move.to) continue
                    val afterNext = Rules.play(passed, next)
                    if (Board.forkTargets(afterNext, next.to).size >= 2) return 55
                }
            }
        }

        // Active knight or queen jumping near multiple valuable human pieces.
        val moved = child[move.to]
        if (moved != null && (moved.kind == PieceKind.KNIGHT || moved.kind == PieceKind.QUEEN)) {
            val targets = Board.attacks(child, move.to).count { sq ->
                val p = child[sq]
                p != null && p.side == humanSide && (p.kind == PieceKind.KING || p.kind.value >= 3)
            }
            if (targets >= 1) return 25
        }
        return 0
    }

    private fun scorePinOrSkewer(
        before: Position,
        child: Position,
        move: Move,
        botSide: Side,
        humanSide: Side,
        code: FindingCode,
    ): Int {
        val beforeCount = Understanding.pins(before, botSide).count { it.code == code }
        val afterCount = Understanding.pins(child, botSide).count { it.code == code }
        if (afterCount > beforeCount) return 85
        if (afterCount > 0 && isSlider(child[move.to]?.kind)) return 35

        // Reward aligning a slider with the human King or Queen to set up pin/skewer geometry.
        val moved = child[move.to] ?: return 0
        if (!isSlider(moved.kind)) return 0
        val targets = child.squaresOf(humanSide).filter {
            val k = child[it]?.kind
            k == PieceKind.KING || k == PieceKind.QUEEN || k == PieceKind.ROOK
        }
        if (targets.any { alignedFor(moved.kind, move.to, it) }) return 25
        return 0
    }

    private fun scoreDiscoveredAttack(
        before: Position,
        child: Position,
        move: Move,
        botSide: Side,
        humanSide: Side,
    ): Int {
        val sliders = before.squaresOf(botSide).filter { it != move.from && isSlider(before[it]?.kind) }
        for (sliderSq in sliders) {
            if (move.from !in Board.attacks(before, sliderSq)) continue
            val oldAttacks = Board.attacks(before, sliderSq).toSet()
            val newAttacks = Board.attacks(child, sliderSq)
            val hitsValuable = newAttacks.any { t ->
                t !in oldAttacks && child[t]?.let { it.side == humanSide && (it.kind == PieceKind.KING || it.kind.value >= 3) } == true
            }
            if (hitsValuable) return 85
        }

        // Setting up a battery (piece placed on line between a bot slider and a valuable human piece).
        val humanTargets = child.squaresOf(humanSide).filter {
            val k = child[it]?.kind
            k == PieceKind.KING || k == PieceKind.QUEEN || k == PieceKind.ROOK
        }
        for (sliderSq in child.squaresOf(botSide)) {
            if (sliderSq == move.to) continue
            val kind = child[sliderSq]?.kind ?: continue
            if (!isSlider(kind)) continue
            if (move.to in Board.attacks(child, sliderSq) && humanTargets.any { alignedFor(kind, sliderSq, it) && alignedFor(kind, move.to, it) }) {
                return 35
            }
        }
        return 0
    }

    private fun scoreBackRank(child: Position, move: Move, botSide: Side, humanSide: Side): Int {
        val humanBackRank = if (humanSide == Side.WHITE) 0 else 7
        val humanKing = child.kingSquare(humanSide)
        val kingOnBackRank = humanKing >= 0 && Squares.rank(humanKing) == humanBackRank

        val passed = Rules.nullMove(child)
        if (passed != null && kingOnBackRank) {
            val mate = MateSearch.mateInOne(passed)?.firstOrNull()
            if (mate != null) {
                val mateChild = Rules.play(passed, mate)
                val movedKind = mateChild[mate.to]?.kind
                if (Squares.rank(mate.to) == humanBackRank && (movedKind == PieceKind.ROOK || movedKind == PieceKind.QUEEN)) {
                    return 90
                }
            }
        }

        val moved = child[move.to] ?: return 0
        if (moved.kind == PieceKind.ROOK || moved.kind == PieceKind.QUEEN) {
            if (kingOnBackRank && Squares.rank(move.to) == humanBackRank) return 65
            val file = Squares.file(move.to)
            val hasBotPawnOnFile = child.squaresOf(botSide, PieceKind.PAWN).any { Squares.file(it) == file }
            val hasHumanPawnOnFile = child.squaresOf(humanSide, PieceKind.PAWN).any { Squares.file(it) == file }
            if (kingOnBackRank && !hasBotPawnOnFile && !hasHumanPawnOnFile) return 50
            if (!hasBotPawnOnFile) return 30
        }
        return 0
    }

    private fun scoreMatePressure(
        before: Position,
        child: Position,
        move: Move,
        botSide: Side,
        humanSide: Side,
    ): Int {
        val passed = Rules.nullMove(child)
        if (passed != null && MateSearch.mateInOne(passed) != null) return 90

        var pts = 0
        if (Rules.inCheck(child)) pts += 30
        val humanKing = child.kingSquare(humanSide)
        if (humanKing >= 0) {
            val kf = Squares.file(humanKing)
            val kr = Squares.rank(humanKing)
            val beforeNear = abs(Squares.file(move.from) - kf) <= 2 && abs(Squares.rank(move.from) - kr) <= 2
            val afterNear = abs(Squares.file(move.to) - kf) <= 2 && abs(Squares.rank(move.to) - kr) <= 2
            val movedKind = child[move.to]?.kind
            if (movedKind != null && movedKind != PieceKind.PAWN && movedKind != PieceKind.KING && afterNear && !beforeNear) {
                pts += 40
            } else if (movedKind != null && movedKind != PieceKind.PAWN && movedKind != PieceKind.KING) {
                val attacksZone = Board.attacks(child, move.to).any {
                    abs(Squares.file(it) - kf) <= 1 && abs(Squares.rank(it) - kr) <= 1
                }
                if (attacksZone) pts += 25
            }
        }
        return pts
    }

    private fun scoreHangingPressure(
        before: Position,
        child: Position,
        move: Move,
        botSide: Side,
        humanSide: Side,
    ): Int {
        val beforeHanging = Board.hangingPieces(before, humanSide).toSet()
        val afterHanging = Board.hangingPieces(child, humanSide)
        val newlyThreatened = afterHanging.filter { it !in beforeHanging && (child[it]?.kind?.value ?: 0) >= 3 }
        if (newlyThreatened.isNotEmpty()) return 80

        // Attacking an undefended or valuable human piece creates realistic vigilance tests.
        val attackedTargets = Board.attacks(child, move.to).filter { sq ->
            val p = child[sq]
            p != null && p.side == humanSide && p.kind.value >= 3 && Rules.canReachUnderPin(child, move.to, sq)
        }
        if (attackedTargets.any { Board.attackers(child, it, humanSide).isEmpty() }) return 65
        if (attackedTargets.isNotEmpty()) return 35
        return 0
    }

    private fun scoreTrappedPiece(
        before: Position,
        child: Position,
        move: Move,
        botSide: Side,
        humanSide: Side,
    ): Int {
        val attackedMinors = Board.attacks(child, move.to).filter { sq ->
            val p = child[sq]
            p != null && p.side == humanSide && p.kind.value >= 3 && p.kind != PieceKind.KING
        }
        for (sq in attackedMinors) {
            val safeEscapes = child.legalMoves().count { escape ->
                escape.from == sq && !Board.hanging(Rules.play(child, escape), escape.to)
            }
            if (safeEscapes <= 1) return 75
        }
        // Restricting enemy piece squares with pawn/piece advances.
        val beforeMobility = totalPieceMobility(before, humanSide)
        val afterMobility = totalPieceMobility(child, humanSide)
        if (beforeMobility - afterMobility >= 3) return 35
        return 0
    }

    private fun scoreMaterialTension(
        before: Position,
        child: Position,
        move: Move,
        botSide: Side,
        humanSide: Side,
    ): Int {
        if (Board.isCapture(before, move)) {
            val victim = Board.captured(before, move)?.kind?.value ?: 0
            if (victim >= 3) return 55
        }
        val newlyAttacked = Board.attacks(child, move.to).count { sq ->
            val p = child[sq]
            p != null && p.side == humanSide && p.kind.value >= 3
        }
        if (newlyAttacked >= 2) return 60
        if (newlyAttacked == 1) return 35
        return 0
    }

    private fun scoreOpeningChallenge(before: Position, child: Position, move: Move, botSide: Side): Int {
        if (before.fullmoveNumber > 12) return 0
        val mover = before[move.from] ?: return 0
        val homeRank = if (botSide == Side.WHITE) 0 else 7
        var pts = 0
        if (mover.kind == PieceKind.KING && abs(Squares.file(move.to) - Squares.file(move.from)) == 2) pts += 55
        if ((mover.kind == PieceKind.KNIGHT || mover.kind == PieceKind.BISHOP) &&
            Squares.rank(move.from) == homeRank && Squares.rank(move.to) != homeRank
        ) {
            pts += 45
        }
        if (move.to in CENTRE_SQUARES || Board.attacks(child, move.to).any { it in CENTRE_SQUARES }) {
            pts += 25
        }
        return pts
    }

    private fun scoreForcingQuestion(
        before: Position,
        child: Position,
        move: Move,
        botSide: Side,
        humanSide: Side,
    ): Int {
        var pts = 0
        if (Rules.inCheck(child)) pts += 45
        if (Board.isCapture(before, move)) pts += 30
        val hitsValuable = Board.attacks(child, move.to).any { sq ->
            val p = child[sq]
            p != null && p.side == humanSide && p.kind.value >= 3
        }
        if (hitsValuable) pts += 30
        return pts
    }

    private fun repeatsHangingPiece(before: Position, played: Move, child: Position, humanSide: Side): Boolean {
        if (Detectors.hangingAllowed(before, played) != null) return true
        // Also catch ignoring an already-hanging minor/major piece that can now be won for >= 2 pawns.
        val base = Board.material(before, humanSide)
        for (sq in Board.hangingPieces(child, humanSide)) {
            val piece = child[sq] ?: continue
            if (piece.kind.value < 3) continue
            for (capture in child.legalMoves().filter { it.to == sq }) {
                val after = Rules.play(child, capture)
                val settled = Board.settle(after)
                if (settled.score <= -Board.MATE) continue
                if (MateSearch.mateInOne(after) != null) continue
                if (base - settled.score >= 2) return true
            }
        }
        return false
    }

    private fun allowsShortMate(child: Position): Boolean {
        if (MateSearch.mateInOne(child) != null) return true
        return MateSearch(budget = REPEAT_MATE_BUDGET).win(child, 2) != null
    }

    private fun repeatsBackRank(before: Position, played: Move, child: Position, humanSide: Side): Boolean {
        if (Detectors.allowedTactic(before, played)?.motif == Motif.BACK_RANK_MATE) return true
        if (Detectors.missedTactic(before, played)?.motif == Motif.BACK_RANK_MATE) return true
        val backRank = if (humanSide == Side.WHITE) 0 else 7
        val humanKing = child.kingSquare(humanSide)
        if (humanKing >= 0 && Squares.rank(humanKing) == backRank) {
            val mate = MateSearch.mateInOne(child)?.firstOrNull()
            if (mate != null) {
                val mateChild = Rules.play(child, mate)
                val attackerKind = mateChild[mate.to]?.kind
                if (Squares.rank(mate.to) == backRank && (attackerKind == PieceKind.ROOK || attackerKind == PieceKind.QUEEN)) {
                    return true
                }
            }
        }
        return false
    }

    private fun repeatsSpecificMotif(before: Position, played: Move, target: Motif): Boolean {
        if (Detectors.allowedTactic(before, played)?.motif == target) return true
        if (Detectors.missedTactic(before, played)?.motif == target) return true
        if (Detectors.missedThreat(before, played)?.threat?.motif == target) return true
        return false
    }

    private fun isSlider(kind: PieceKind?): Boolean =
        kind == PieceKind.BISHOP || kind == PieceKind.ROOK || kind == PieceKind.QUEEN

    private fun alignedFor(kind: PieceKind, a: Int, b: Int): Boolean {
        val df = abs(Squares.file(a) - Squares.file(b))
        val dr = abs(Squares.rank(a) - Squares.rank(b))
        return when (kind) {
            PieceKind.ROOK -> df == 0 || dr == 0
            PieceKind.BISHOP -> df == dr && df > 0
            PieceKind.QUEEN -> df == 0 || dr == 0 || df == dr
            else -> false
        }
    }

    private fun totalPieceMobility(pos: Position, side: Side): Int =
        pos.squaresOf(side)
            .filter { pos[it]?.kind?.let { k -> k != PieceKind.PAWN && k != PieceKind.KING } == true }
            .sumOf { sq -> Board.attacks(pos, sq).count { pos[it]?.side != side } }
}

package io.miro.shah.core.analysis

import io.miro.shah.core.chess.Game
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Outcome
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Rules
import io.miro.shah.core.chess.Side
import kotlinx.serialization.Serializable

@Serializable
enum class Phase { OPENING, MIDDLEGAME, ENDGAME }

/** Tags for recurring patterns (the evidence for a player profile). Derived only from facts and engine numbers. */
@Serializable
enum class Theme {
    HANGING_PIECE, MISSED_FREE_PIECE, MISSED_THREAT, MISSED_TACTIC, ALLOWED_TACTIC, MISSED_MATE, ALLOWED_MATE,
    FORK, PIN, SKEWER, DISCOVERED_ATTACK, BACK_RANK, TRAPPED_PIECE, SACRIFICE, PLAYED_TACTIC, TIME_PRESSURE,
}

object Phases {
    /**
     * Ported from chesskey `Review.phaseOf`: the middlegame starts once ≤ 10 pieces remain, a side has fewer than
     * 4 pieces on its home rank, or after ply 30; the endgame at ≤ 6 pieces. A phase once entered is never left.
     */
    fun of(positions: List<Position>): List<Phase> {
        var entered = Phase.OPENING
        return positions.mapIndexed { ply, pos ->
            val pieces = Board.pieceCount(pos)
            val phase = when {
                entered == Phase.ENDGAME || pieces <= 6 -> Phase.ENDGAME
                entered == Phase.MIDDLEGAME || pieces <= 10 || Board.homeRank(pos, Side.WHITE) < 4 ||
                    Board.homeRank(pos, Side.BLACK) < 4 || ply > 30 -> Phase.MIDDLEGAME
                else -> Phase.OPENING
            }
            entered = phase
            phase
        }
    }
}

/** Everything known about one played move. Win chances are from the mover's point of view. */
@Serializable
data class MoveAnalysis(
    val ply: Int,
    val side: Side,
    val uci: String,
    val san: String,
    val fenBefore: String,
    val phase: Phase,
    /** Null when the engine record for this decision is missing. */
    val moveClass: MoveClass?,
    /** The only legal move. */
    val forced: Boolean,
    val winBest: Double?,
    val winPlayed: Double?,
    val loss: Double?,
    val accuracy: Double?,
    val engine: EngineFact?,
    /** Rules-verified facts, most important first. */
    val facts: List<Fact>,
    val themes: Set<Theme>,
    val clockMs: Long?,
    val spentMs: Long?,
)

@Serializable
data class GameAnalysis(
    val moves: List<MoveAnalysis>,
    val accuracy: Map<Side, Double?>,
    val phaseAccuracy: Map<Side, Map<Phase, Double?>>,
    val counts: Map<Side, Map<MoveClass, Int>>,
    /** White's win chance at positions 0..n (null where the engine record is missing). */
    val winGraph: List<Double?>,
    val keyMoments: List<KeyMoment>,
    /** Every position has an engine record (or is terminal). */
    val complete: Boolean,
)

data class AnalysisOptions(
    /** Run the (board) detectors on moves losing at least this much; cheap moves are not explained. */
    val explainFrom: Double = Thresholds.INACCURACY,
    /** Key moments to select per side (or overall when [momentsFor] is null). */
    val momentLimit: Int = 3,
    val momentsFor: Side? = null,
)

/**
 * Assesses a whole game from engine records. [evals] has one entry per position (size = plies + 1; entry i is the
 * MultiPV search of the position before ply i+1; null when missing). Pure JVM, deterministic, no I/O.
 * Ported in spirit from chesskey `Review.assess` (engine-first criteria), simplified: no opening book, no tablebase,
 * no deeper-check frames; extended with verified facts on every explained move.
 */
object GameAnalyzer {
    fun analyze(game: Game, evals: List<EngineEval?>, options: AnalysisOptions = AnalysisOptions()): GameAnalysis {
        val positions = game.positions()
        require(evals.size <= positions.size) { "More evaluations (${evals.size}) than positions (${positions.size})" }
        val clean = positions.indices.map { i -> evals.getOrNull(i)?.sanitized(positions[i])?.takeIf { it.lines.isNotEmpty() } }
        val seen = HashMap<String, Int>()
        val terminal = positions.map { p ->
            val n = (seen[p.key] ?: 0) + 1; seen[p.key] = n
            Rules.status(p, n).outcome.takeIf { it != Outcome.ONGOING }
        }
        fun scoreAt(i: Int): Score? {
            terminal[i]?.let { o ->
                return if (o == Outcome.CHECKMATE) Score.Mate(if (positions[i].sideToMove == Side.WHITE) -1 else 1) else Score.Cp(0)
            }
            return clean[i]?.best?.score
        }
        val phases = Phases.of(positions)
        val tc = game.timeControl
        val moves = ArrayList<MoveAnalysis>(game.plyCount)
        for (i in 1..game.plyCount) {
            val parent = positions[i - 1]
            val child = positions[i]
            val move = game.moves[i - 1].move
            val side = parent.sideToMove
            val san = game.moves[i - 1].san
            val parentEval = clean[i - 1]
            val childEval = clean[i]
            val clock = game.moves[i - 1].clockMs
            val prevOwn = if (i >= 3) game.moves[i - 3].clockMs else tc?.baseMs
            val spent = if (clock != null && prevOwn != null && tc != null) (prevOwn - clock + tc.incrementMs).coerceAtLeast(0) else null
            val forced = parent.legalMoves().size == 1
            val best = parentEval?.best
            val playedLine = parentEval?.lineFor(move.uci)
            val playedScore = terminal[i]?.let { scoreAt(i) } ?: playedLine?.score ?: childEval?.best?.score
            val bestScore = best?.score
            if (bestScore == null || playedScore == null) {
                moves += MoveAnalysis(i, side, move.uci, san, parent.fen, phases[i - 1], if (forced) MoveClass.BEST else null,
                    forced, null, null, null, null, null, emptyList(), emptySet(), clock, spent)
                continue
            }
            val top = best.firstMove == move.uci
            /** The engine's second line (for "the only good move"); only meaningful when the move is its first. */
            val second = if (top) parentEval?.lines?.getOrNull(1) else null
            val winBest = maxOf(WinChance.forSide(bestScore, side), if (top) WinChance.forSide(playedScore, side) else 0.0)
            val winPlayed = if (top) winBest else minOf(WinChance.forSide(playedScore, side), winBest)
            val loss = (winBest - winPlayed).coerceAtLeast(0.0)
            val replyUci = playedLine?.pv?.drop(1)?.takeIf { it.isNotEmpty() } ?: childEval?.best?.pv.orEmpty()
            val engine = EngineFact(winBest, winPlayed, loss, VerifiedLine.of(parent, best.pv.take(PvWalker.MAX_PLIES)),
                VerifiedLine.of(child, replyUci.take(PvWalker.MAX_PLIES - 1)), bestScore, playedScore)

            val facts = ArrayList<Fact>()
            if (!forced && loss >= options.explainFrom) facts += explainError(parent, move, parentEval, childEval)
            var sacrifice: SacrificeFact? = null
            if (!forced && loss <= Thresholds.BRILLIANT_MAX_LOSS) {
                sacrifice = Sacrifice.detect(parent, move, listOf(move.uci) + replyUci)
                sacrifice?.let(facts::add)
                if (Board.isCapture(parent, move) || Rules.inCheck(child)) {
                    Detectors.playedTactic(parent, move, game.moves.getOrNull(i - 2)?.move, positions.getOrNull(i - 2))?.let(facts::add)
                }
            }
            val winBeforeOpp = if (i >= 2) scoreAt(i - 2)?.let { WinChance.forSide(it, side) } else null
            val namedChance = facts.any { (it is TacticFact && it.role == Role.MISSED) || (it is HangingPieceFact && it.role == Role.MISSED) }
            val decision = Decision(
                loss = loss, playedIsTop = top, winBest = winBest, winPlayed = winPlayed,
                winBeforeOpponentMove = winBeforeOpp,
                bestIsMate = bestScore.mating == side,
                playedAllowsMate = playedScore.mating == side.opposite,
                namedChance = namedChance || bestScore.mating == side && Detectors.tacticFor(parent, Role.MISSED, parentEval)?.mateIn != null,
                sacrifice = sacrifice != null && Board.captured(parent, move)?.let { it.kind.value >= 3 } != true &&
                    !recaptures(positions, game, i),
                secondBestGap = second?.let { winBest - WinChance.forSide(it.score, side) },
                onlyMoveExcluded = parent.legalMoves().size <= 2 || recaptures(positions, game, i) || child.isCheckmate ||
                    Board.captured(parent, move)?.let { it.kind.value >= 3 && Board.hanging(parent, move.to) } == true,
            )
            val cls = if (forced) MoveClass.BEST else Classifier.classify(decision)
            if (cls != MoveClass.BRILLIANT) facts.removeAll { it is SacrificeFact }
            if (cls == MoveClass.GREAT && second != null) facts += OnlyMoveFact(winBest, WinChance.forSide(second.score, side),
                VerifiedLine.of(parent, second.pv.take(8)))
            val themes = themes(facts, cls, loss, clock, tc?.baseMs)
            moves += MoveAnalysis(i, side, move.uci, san, parent.fen, phases[i - 1], cls, forced, winBest, winPlayed, loss,
                if (forced) null else WinChance.moveAccuracy(loss), engine, facts, themes, clock, spent)
        }
        val graph = positions.indices.map { scoreAt(it)?.let { s -> WinChance.white(s) } }
        val scored = moves.filter { it.accuracy != null && !it.forced }
        val accuracy = Side.entries.associateWith { s -> Accuracy.game(scored.filter { it.side == s }.map { it.ply to it.accuracy!! }, graph) }
        val phaseAccuracy = Side.entries.associateWith { s ->
            Phase.entries.associateWith { p -> Accuracy.game(scored.filter { it.side == s && it.phase == p }.map { it.ply to it.accuracy!! }, graph, minMoves = 3) }
        }
        val counts = Side.entries.associateWith { s -> MoveClass.entries.associateWith { c -> moves.count { it.side == s && it.moveClass == c } } }
        val moments = KeyMoments.select(moves, graph, options.momentsFor, options.momentLimit)
        val complete = positions.indices.all { terminal[it] != null || clean[it] != null }
        return GameAnalysis(moves, accuracy, phaseAccuracy, counts, graph, moments, complete)
    }

    /** A capture on the square where the opponent just captured: a recapture is never brilliant. */
    private fun recaptures(positions: List<Position>, game: Game, ply: Int): Boolean {
        if (ply < 2) return false
        val prev = game.moves[ply - 2].move
        return prev.to == game.moves[ply - 1].move.to && Board.isCapture(positions[ply - 2], prev)
    }

    /** All detectors for a losing move, deduplicated so the same idea is not stated twice. */
    fun explainError(parent: Position, move: Move, parentEval: EngineEval?, childEval: EngineEval?): List<Fact> {
        val out = ArrayList<Fact>()
        val threat = Detectors.missedThreat(parent, move, childEval)
        val hangingNow = Detectors.hangingAllowed(parent, move, childEval)
        val allowed = Detectors.allowedTactic(parent, move, childEval)
        val missed = Detectors.missedTactic(parent, move, parentEval)
        val missedFree = Detectors.hangingMissed(parent, move, parentEval)
        threat?.let(out::add)
        if (hangingNow != null && hangingNow.capture.uci.first() != threat?.threat?.line?.uci?.first()) out += hangingNow
        val coveredFirst = setOfNotNull(threat?.threat?.line?.uci?.first(), hangingNow?.capture?.uci?.first())
        if (allowed != null && (allowed.line.uci.first() !in coveredFirst ||
                allowed.motif !in setOf(Motif.HANGING_PIECE, Motif.WINS_MATERIAL))) out += allowed
        missedFree?.let(out::add)
        if (missed != null && (missed.line.uci.first() != missedFree?.capture?.uci?.first() ||
                missed.motif !in setOf(Motif.HANGING_PIECE, Motif.WINS_MATERIAL))) out += missed
        val ranked = out.sortedByDescending { weight(it) }
        val missingAllowed = threat == null && hangingNow == null && allowed == null
        val missingMissed = missed == null && missedFree == null
        return ranked + pvCauses(parent, move, parentEval, childEval, missingAllowed, missingMissed)
    }

    private fun pvCauses(
        parent: Position,
        move: Move,
        parentEval: EngineEval?,
        childEval: EngineEval?,
        missingAllowed: Boolean,
        missingMissed: Boolean,
    ): List<PvCauseFact> {
        val best = parentEval?.best
        val played = parentEval?.lineFor(move.uci)
        val childBest = childEval?.best
        val reply = played?.pv?.drop(1)?.takeIf { it.isNotEmpty() } ?: childBest?.pv.orEmpty()
        val playedScore = played?.score ?: childBest?.score
        val allowed = if (missingAllowed) PvWalker.refutationCause(parent, move, reply) else null
        val missed = if (missingMissed && best != null && best.firstMove != move.uci &&
            playedScore != null && WinChance.forSide(best.score, parent.sideToMove) >
                WinChance.forSide(playedScore, parent.sideToMove) &&
            !(best.score.mating == parent.sideToMove && playedScore.mating == parent.sideToMove)) {
            val better = PvWalker.walk(parent, best.pv)?.toCause(Role.MISSED)
            better?.takeUnless { chance ->
                chance.materialGain?.let { gain ->
                    PvWalker.walk(parent, listOf(move.uci) + reply)?.let { it.observedNet >= gain } == true
                } == true
            }
        } else null
        return listOfNotNull(allowed, missed)
    }

    private fun weight(f: Fact): Int = when (f) {
        is TacticFact -> (if (f.mateIn != null) 100 else 0) + (f.materialGain ?: 0) * 5 + if (f.role == Role.ALLOWED) 2 else 1
        is HangingPieceFact -> f.materialLost * 5 + 3
        is MissedThreatFact -> weight(f.threat) + 4
        else -> 0
    }

    private fun themes(facts: List<Fact>, cls: MoveClass, loss: Double, clock: Long?, base: Long?): Set<Theme> = buildSet {
        for (f in facts) when (f) {
            is HangingPieceFact -> add(if (f.role == Role.MISSED) Theme.MISSED_FREE_PIECE else Theme.HANGING_PIECE)
            is MissedThreatFact -> { add(Theme.MISSED_THREAT); addMotif(f.threat.motif); if (f.threat.mateIn != null) add(Theme.ALLOWED_MATE) }
            is TacticFact -> {
                add(when (f.role) { Role.MISSED -> Theme.MISSED_TACTIC; Role.ALLOWED -> Theme.ALLOWED_TACTIC; Role.PLAYED -> Theme.PLAYED_TACTIC })
                if (f.mateIn != null) add(if (f.role == Role.MISSED) Theme.MISSED_MATE else if (f.role == Role.ALLOWED) Theme.ALLOWED_MATE else Theme.PLAYED_TACTIC)
                addMotif(f.motif)
            }
            is SacrificeFact -> add(Theme.SACRIFICE)
            is EngineFact, is OnlyMoveFact, is PvCauseFact -> Unit
        }
        if (clock != null && base != null && base > 0 && clock < base / 10 && loss >= Thresholds.MISTAKE && cls.isError) add(Theme.TIME_PRESSURE)
    }

    private fun MutableSet<Theme>.addMotif(m: Motif) {
        when (m) {
            Motif.FORK -> add(Theme.FORK)
            Motif.PIN -> add(Theme.PIN)
            Motif.SKEWER -> add(Theme.SKEWER)
            Motif.DISCOVERED_ATTACK -> add(Theme.DISCOVERED_ATTACK)
            Motif.BACK_RANK_MATE -> add(Theme.BACK_RANK)
            Motif.TRAPPED_PIECE -> add(Theme.TRAPPED_PIECE)
            Motif.HANGING_PIECE -> add(Theme.HANGING_PIECE)
            else -> Unit
        }
    }
}

@Serializable
enum class MomentKind { BLUNDER, MISSED_WIN, MISTAKE, TURNING_POINT, BRILLIANT }

/** A moment worth teaching. [explained] = at least one rules-verified fact names what happened. */
@Serializable
data class KeyMoment(
    val ply: Int,
    val side: Side,
    val kind: MomentKind,
    val moveClass: MoveClass?,
    val loss: Double?,
    val facts: List<Fact>,
    val explained: Boolean,
    val priority: Double,
)

/**
 * Key-moment selection. Ported from chesskey `Review.summarize` (critical = loss ≥ 10, turning points where White's
 * win chance crosses 60/40, missed chances, strong moves) and improved: a moment that a verified fact explains always
 * outranks one that only has engine numbers, then moments rank by cost, and nearby plies of the same side collapse.
 */
object KeyMoments {
    fun select(moves: List<MoveAnalysis>, graph: List<Double?>, forSide: Side? = null, limit: Int = 3): List<KeyMoment> {
        val candidates = moves.filter { forSide == null || it.side == forSide }.mapNotNull { m ->
            val before = graph.getOrNull(m.ply - 1); val after = graph.getOrNull(m.ply)
            val turning = before != null && after != null && (before >= 60 && after <= 40 || before <= 40 && after >= 60)
            val kind = when (m.moveClass) {
                MoveClass.BLUNDER -> MomentKind.BLUNDER
                MoveClass.MISS -> MomentKind.MISSED_WIN
                MoveClass.MISTAKE -> MomentKind.MISTAKE
                MoveClass.BRILLIANT -> MomentKind.BRILLIANT
                else -> if (turning && (m.loss ?: 0.0) >= Thresholds.INACCURACY) MomentKind.TURNING_POINT else null
            } ?: return@mapNotNull null
            val verified = m.facts.filter { it.certainty == Certainty.RULES }
            val explained = verified.isNotEmpty()
            val base = when (kind) {
                MomentKind.BLUNDER, MomentKind.MISSED_WIN -> 20.0
                MomentKind.BRILLIANT -> 15.0
                MomentKind.MISTAKE -> 10.0
                MomentKind.TURNING_POINT -> 5.0
            }
            val priority = base + (m.loss ?: 0.0) + (if (turning) 5.0 else 0.0)
            KeyMoment(m.ply, m.side, kind, m.moveClass, m.loss, verified + listOfNotNull(m.engine), explained, priority)
        }
        val chosen = ArrayList<KeyMoment>()
        // Explained moments first (a coach can say exactly what happened), then by cost.
        for (c in candidates.sortedWith(compareByDescending<KeyMoment> { it.explained }.thenByDescending { it.priority })) {
            if (chosen.size >= limit) break
            if (chosen.any { it.side == c.side && kotlin.math.abs(it.ply - c.ply) <= 2 }) continue
            chosen += c
        }
        return chosen.sortedBy { it.ply }
    }
}

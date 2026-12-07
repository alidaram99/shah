package io.miro.shah.core.analysis

import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Outcome
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Rules
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.Squares
import kotlinx.serialization.Serializable

/**
 * The chess understanding layer (CIE), ported from chesskey Build 58 `understanding/ChessUnderstanding.kt` (cie-1.3).
 * VERIFIED findings are true on the board, ENGINE findings come from engine lines, INTERPRETATION findings are a
 * strategic reading of verified counts that a strong player could dispute. Changes from chesskey: stable
 * [FindingCode] enum instead of strings, squares as names, every engine line replayed through the rules, and the
 * pawn-plan / decision-contrast / tempo extras left out (see NOTES-chess-analysis.md).
 */
@Serializable
enum class FindingCertainty { VERIFIED, ENGINE, INTERPRETATION }

@Serializable
enum class Aspect {
    ACCOMPLISHES, THREAT, DEFENCE, TACTIC, MISSED, MATERIAL, KING_SAFETY, DEVELOPMENT, CENTRE, PAWN_STRUCTURE,
    PIECE_ACTIVITY, PLAN, ALTERNATIVE, OPPONENT_REPLY,
}

@Serializable
enum class FindingCode {
    CHECKMATE, CHECK, CAPTURES, PROMOTES, CASTLES, TERMINAL_DRAW,
    ATTACKS_UNDEFENDED, ATTACKS_COSTLIER_PIECE, FORK, PIN, SKEWER, DISCOVERED_ATTACK,
    SECURES_PIECE, ANSWERS_CHECK, ADDS_DEFENDER, LEAVES_UNDEFENDED, ALLOWS_EXCHANGE, ALLOWS_MATE_IN_ONE,
    WEAKENS_KING_SHELTER, ADDS_ATTACKER_NEAR_KING, DEVELOPS, DELAYS_DEVELOPMENT, INCREASES_CENTRE_CONTROL, GAINS_SPACE,
    ADVANCES_PASSER, PASSED_PAWN_CREATED, ISOLATED_PAWN, DOUBLED_PAWNS, ROOK_ON_OPEN_FILE, ROOK_ON_HALF_OPEN_FILE,
    PUSH_PASSED_PAWN, TARGET_ISOLATED_PAWN, FINISH_DEVELOPMENT, SECURE_THE_KING, ATTACK_UNCASTLED_KING,
    PAWN_STORM_OPPOSITE_CASTLING,
    BETTER_MOVE, STRONGEST_REPLY,
}

/** One structured piece of understanding. [squares] are names ("e4"); [line] is a replayed, legal line or null. */
@Serializable
data class Finding(
    val aspect: Aspect,
    val code: FindingCode,
    val certainty: FindingCertainty,
    val side: Side?,
    val squares: List<String> = emptyList(),
    val line: VerifiedLine? = null,
    val detail: Map<String, String> = emptyMap(),
    val weight: Int = 1,
)

/** Static, verified counts for one side. */
@Serializable
data class SideFeatures(
    val material: Int, val castled: Boolean, val kingShield: Int, val openFilesNearKing: Int, val attackersNearKing: Int,
    val undevelopedMinors: Int, val centreControl: Int, val mobility: Int,
    val isolated: List<Int>, val doubled: List<Int>, val passed: List<Int>, val hanging: List<Int>,
)

@Serializable
data class PositionFeatures(val white: SideFeatures, val black: SideFeatures, val phase: Phase) {
    operator fun get(side: Side) = if (side == Side.WHITE) white else black
}

@Serializable
data class MoveUnderstanding(
    val uci: String, val san: String, val side: Side, val findings: List<Finding>,
    val before: PositionFeatures, val after: PositionFeatures,
) {
    fun of(certainty: FindingCertainty) = findings.filter { it.certainty == certainty }
}

object Understanding {
    private val centre = listOf("d4", "e4", "d5", "e5").map { Squares.sq(it) }
    private fun n(sq: Int) = Squares.name(sq)
    private fun name(k: PieceKind) = k.name.lowercase()

    // ------------------------------------------------------------------ position features

    fun features(pos: Position): PositionFeatures {
        val pieces = Board.pieceCount(pos)
        val phase = when { pieces >= 12 && pos.fullmoveNumber <= 12 -> Phase.OPENING; pieces <= 6 -> Phase.ENDGAME; else -> Phase.MIDDLEGAME }
        return PositionFeatures(side(pos, Side.WHITE), side(pos, Side.BLACK), phase)
    }

    private fun side(pos: Position, side: Side): SideFeatures {
        val king = pos.kingSquare(side)
        val kf = Squares.file(king); val kr = Squares.rank(king)
        val forward = if (side == Side.WHITE) 1 else -1
        val pawns = pos.squaresOf(side, PieceKind.PAWN)
        val enemyPawns = pos.squaresOf(side.opposite, PieceKind.PAWN)
        val shield = pawns.count { Squares.file(it) in (kf - 1)..(kf + 1) && (Squares.rank(it) - kr) * forward in 1..2 }
        val openNear = ((kf - 1)..(kf + 1)).filter { it in 0..7 }.count { f -> pawns.none { Squares.file(it) == f } }
        val zone = (0 until 64).filter { kotlin.math.abs(Squares.file(it) - kf) <= 1 && kotlin.math.abs(Squares.rank(it) - kr) <= 1 }
        val attackersNear = (0 until 64).count { sq ->
            pos[sq]?.side == side.opposite && pos[sq]!!.kind != PieceKind.PAWN && Board.attacks(pos, sq).any { it in zone }
        }
        val home = if (side == Side.WHITE) listOf("b1", "c1", "f1", "g1") else listOf("b8", "c8", "f8", "g8")
        val undeveloped = home.count { s -> pos[s]?.let { it.side == side && it.kind in setOf(PieceKind.KNIGHT, PieceKind.BISHOP) } == true }
        val castled = king in (if (side == Side.WHITE) listOf("g1", "c1", "b1") else listOf("g8", "c8", "b8")).map { Squares.sq(it) }
        val control = centre.sumOf { c -> Board.attackers(pos, c, side).size }
        val mobility = pos.squaresOf(side).filter { pos[it]!!.kind != PieceKind.PAWN && pos[it]!!.kind != PieceKind.KING }
            .sumOf { sq -> Board.attacks(pos, sq).count { pos[it]?.side != side } }
        val files = pawns.groupBy { Squares.file(it) }
        val isolated = pawns.filter { p -> files[Squares.file(p) - 1] == null && files[Squares.file(p) + 1] == null }
        val doubled = files.values.filter { it.size > 1 }.flatten()
        val passed = pawns.filter { p ->
            enemyPawns.none { e -> kotlin.math.abs(Squares.file(e) - Squares.file(p)) <= 1 && (Squares.rank(e) - Squares.rank(p)) * forward > 0 }
        }
        return SideFeatures(Board.material(pos, side), castled, shield, openNear, attackersNear, undeveloped, control, mobility,
            isolated, doubled, passed, Board.hangingPieces(pos, side))
    }

    /** Pins and skewers made by [side]'s line pieces. */
    fun pins(pos: Position, side: Side): List<Finding> {
        val out = ArrayList<Finding>()
        val dirs = mapOf(PieceKind.BISHOP to Board.bishopDirs, PieceKind.ROOK to Board.rookDirs, PieceKind.QUEEN to Board.bishopDirs + Board.rookDirs)
        for (sq in pos.squaresOf(side)) {
            for ((df, dr) in dirs[pos[sq]!!.kind] ?: continue) {
                val seen = ArrayList<Int>()
                var f = Squares.file(sq) + df; var r = Squares.rank(sq) + dr
                while (f in 0..7 && r in 0..7 && seen.size < 2) {
                    val t = Squares.of(f, r)
                    if (pos[t] != null) { if (pos[t]!!.side == side) break; seen += t }
                    f += df; r += dr
                }
                if (seen.size < 2) continue
                val front = pos[seen[0]]!!; val back = pos[seen[1]]!!
                when {
                    back.kind == PieceKind.KING || back.kind.value > front.kind.value -> out += Finding(Aspect.TACTIC, FindingCode.PIN,
                        FindingCertainty.VERIFIED, side, listOf(sq, seen[0], seen[1]).map(::n),
                        detail = mapOf("pinned" to name(front.kind), "behind" to name(back.kind), "absolute" to (back.kind == PieceKind.KING).toString()),
                        weight = if (back.kind == PieceKind.KING) 6 else 4)
                    front.kind == PieceKind.KING || front.kind.value > back.kind.value && front.kind.value >= 5 -> out += Finding(Aspect.TACTIC,
                        FindingCode.SKEWER, FindingCertainty.VERIFIED, side, listOf(sq, seen[0], seen[1]).map(::n),
                        detail = mapOf("front" to name(front.kind), "behind" to name(back.kind)), weight = 5)
                }
            }
        }
        return out
    }

    // ------------------------------------------------------------------ one move

    /**
     * Understands [move] from [parent]. With engine records ([parentEval] before the move, [childEval] after it) the
     * best line becomes BETTER_MOVE and the reply STRONGEST_REPLY, both replayed through the rules.
     */
    fun move(parent: Position, move: Move, parentEval: EngineEval? = null, childEval: EngineEval? = null, depth: Int = 1): MoveUnderstanding {
        val child = parent.play(move)
        val replies = child.legalMoves()
        val side = parent.sideToMove
        val mover = parent[move.from]!!
        val san = parent.san(move)
        val before = features(parent); val after = features(child)
        val f = ArrayList<Finding>()
        val captured = Board.captured(parent, move)

        val outcome = Rules.status(child).outcome
        when {
            outcome == Outcome.CHECKMATE -> f += Finding(Aspect.ACCOMPLISHES, FindingCode.CHECKMATE, FindingCertainty.VERIFIED, side, listOf(n(move.to)), weight = 10)
            Rules.inCheck(child) -> f += Finding(Aspect.ACCOMPLISHES, FindingCode.CHECK, FindingCertainty.VERIFIED, side,
                listOf(n(move.to), n(child.kingSquare(side.opposite))), weight = 3)
        }
        if (captured != null) f += Finding(Aspect.MATERIAL, FindingCode.CAPTURES, FindingCertainty.VERIFIED, side, listOf(n(move.to)),
            detail = mapOf("piece" to name(captured.kind), "recapturable" to replies.any { it.to == move.to }.toString()),
            weight = 2 + captured.kind.value.coerceAtMost(9) / 2)
        move.promotion?.let { f += Finding(Aspect.ACCOMPLISHES, FindingCode.PROMOTES, FindingCertainty.VERIFIED, side, listOf(n(move.to)), detail = mapOf("piece" to name(it)), weight = 7) }
        if (mover.kind == PieceKind.KING && kotlin.math.abs(Squares.file(move.from) - Squares.file(move.to)) == 2)
            f += Finding(Aspect.KING_SAFETY, FindingCode.CASTLES, FindingCertainty.VERIFIED, side, listOf(n(move.to)), weight = 3)
        if (outcome != Outcome.ONGOING) {
            if (outcome != Outcome.CHECKMATE) f += Finding(Aspect.ACCOMPLISHES, FindingCode.TERMINAL_DRAW, FindingCertainty.VERIFIED, side,
                detail = mapOf("outcome" to outcome.name), weight = 14)
            return MoveUnderstanding(move.uci, san, side, f.sortedByDescending { it.weight }, before, after)
        }

        // Threats the move creates.
        for (t in after[side.opposite].hanging - before[side.opposite].hanging.toSet()) {
            val target = child[t] ?: continue
            val attacker = Board.availableAttackers(child, t, side).minByOrNull { child[it]!!.kind.value } ?: continue
            val code = if (Board.availableAttackers(child, t, target.side).isEmpty()) FindingCode.ATTACKS_UNDEFENDED else FindingCode.ATTACKS_COSTLIER_PIECE
            f += Finding(Aspect.THREAT, code, FindingCertainty.VERIFIED, side, listOf(n(attacker), n(t)), detail = mapOf("target" to name(target.kind)), weight = 4)
        }
        val fork = Board.forkTargets(child, move.to)
        if (fork.size >= 2) f += Finding(Aspect.TACTIC, FindingCode.FORK, FindingCertainty.VERIFIED, side, (listOf(move.to) + fork).map(::n),
            detail = mapOf("targets" to fork.joinToString(",") { name(child[it]!!.kind) }), weight = 7)
        val oldPins = pins(parent, side).map { it.squares }.toSet()
        pins(child, side).filter { it.squares !in oldPins }.forEach { f += it }
        for (sq in child.squaresOf(side)) {
            val p = child[sq]!!
            if (sq == move.to || p.kind !in setOf(PieceKind.BISHOP, PieceKind.ROOK, PieceKind.QUEEN)) continue
            val oldRay = Board.attacks(parent, sq)
            if (move.from !in oldRay) continue
            val gained = Board.attacks(child, sq) - oldRay.toSet()
            val target = gained.firstOrNull { t -> child[t]?.let { it.side != side && (it.kind == PieceKind.KING || it.kind.value >= 3) } == true }
            if (target != null && (child[target]!!.kind == PieceKind.KING || Rules.canReachUnderPin(child, sq, target)))
                f += Finding(Aspect.TACTIC, FindingCode.DISCOVERED_ATTACK, FindingCertainty.VERIFIED, side, listOf(n(sq), n(target)),
                    detail = mapOf("by" to name(p.kind), "target" to name(child[target]!!.kind)), weight = 6)
        }

        // Defence.
        for (s in before[side].hanging) {
            val at = if (s == move.from) move.to else s
            if (at !in after[side].hanging) child[at]?.let {
                f += Finding(Aspect.DEFENCE, FindingCode.SECURES_PIECE, FindingCertainty.VERIFIED, side, listOf(n(at)), detail = mapOf("piece" to name(it.kind)), weight = 3)
            }
        }
        if (Rules.inCheck(parent)) f += Finding(Aspect.DEFENCE, FindingCode.ANSWERS_CHECK, FindingCertainty.VERIFIED, side, listOf(n(move.to)), weight = 2)
        for (s in after[side].hanging) {
            if ((if (s == move.to) move.from else s) in before[side].hanging) continue
            val capture = replies.filter { it.to == s }.minByOrNull { child[it.from]!!.kind.value } ?: continue
            val taken = Rules.play(child, capture)
            val recapture = taken.legalMoves().firstOrNull { it.to == s }
            f += Finding(Aspect.THREAT, if (recapture == null) FindingCode.LEAVES_UNDEFENDED else FindingCode.ALLOWS_EXCHANGE,
                FindingCertainty.VERIFIED, side.opposite, listOf(n(s), n(capture.from)),
                VerifiedLine.of(child, listOfNotNull(capture.uci, recapture?.uci)), mapOf("piece" to name(child[s]!!.kind)), weight = 5)
        }
        for (sq in Board.attacks(child, move.to)) {
            val q = child[sq] ?: continue
            if (q.side != side || q.kind == PieceKind.KING || sq in Board.attacks(parent, move.from) ||
                !Rules.canReachUnderPin(child, move.to, sq) || Board.availableAttackers(child, sq, side.opposite).isEmpty()) continue
            f += Finding(Aspect.DEFENCE, FindingCode.ADDS_DEFENDER, FindingCertainty.VERIFIED, side, listOf(n(move.to), n(sq)), detail = mapOf("piece" to name(q.kind)), weight = 4)
        }
        MateSearch.mateInOne(child)?.let { mate ->
            f += Finding(Aspect.THREAT, FindingCode.ALLOWS_MATE_IN_ONE, FindingCertainty.VERIFIED, side.opposite,
                listOf(n(mate[0].from), n(mate[0].to)), VerifiedLine.of(child, mate.map { it.uci }), weight = 10)
        }

        // King safety, development, centre, structure.
        val kingUnderPressure = before[side].attackersNearKing > 0 || after[side].attackersNearKing > 0
        if (mover.kind == PieceKind.PAWN && after[side].kingShield < before[side].kingShield && (before[side].castled || kingUnderPressure))
            f += Finding(Aspect.KING_SAFETY, FindingCode.WEAKENS_KING_SHELTER, FindingCertainty.INTERPRETATION, side, listOf(n(move.from), n(move.to)),
                detail = mapOf("shield_pawns_before" to "${before[side].kingShield}", "shield_pawns_after" to "${after[side].kingShield}"), weight = 3)
        if (after[side.opposite].attackersNearKing > before[side.opposite].attackersNearKing)
            f += Finding(Aspect.KING_SAFETY, FindingCode.ADDS_ATTACKER_NEAR_KING, FindingCertainty.VERIFIED, side, listOf(n(move.to), n(child.kingSquare(side.opposite))), weight = 2)
        if (after[side].undevelopedMinors < before[side].undevelopedMinors)
            f += Finding(Aspect.DEVELOPMENT, FindingCode.DEVELOPS, FindingCertainty.VERIFIED, side, listOf(n(move.from), n(move.to)), detail = mapOf("piece" to name(mover.kind)), weight = 2)
        if (before.phase == Phase.OPENING && before[side].undevelopedMinors >= 2 && (mover.kind == PieceKind.QUEEN ||
                mover.kind == PieceKind.KING && captured == null && kotlin.math.abs(Squares.file(move.from) - Squares.file(move.to)) < 2))
            f += Finding(Aspect.DEVELOPMENT, FindingCode.DELAYS_DEVELOPMENT, FindingCertainty.INTERPRETATION, side, listOf(n(move.to)),
                detail = mapOf("undeveloped_minor_pieces" to before[side].undevelopedMinors.toString()), weight = 2)
        if (after[side].centreControl - before[side].centreControl >= 2)
            f += Finding(Aspect.CENTRE, FindingCode.INCREASES_CENTRE_CONTROL, FindingCertainty.VERIFIED, side,
                centre.filter { Board.attackers(child, it, side).size > Board.attackers(parent, it, side).size }.map(::n),
                detail = mapOf("before" to "${before[side].centreControl}", "after" to "${after[side].centreControl}"), weight = 1)
        if (mover.kind == PieceKind.PAWN) {
            val gained = Board.attacks(child, move.to).filter { t ->
                (if (side == Side.WHITE) Squares.rank(t) >= 4 else Squares.rank(t) <= 3) &&
                    Board.attackers(parent, t, side).none { parent[it]?.kind == PieceKind.PAWN }
            }
            if (gained.isNotEmpty()) f += Finding(Aspect.CENTRE, FindingCode.GAINS_SPACE, FindingCertainty.INTERPRETATION, side, (listOf(move.to) + gained).map(::n), weight = 2)
        }
        structure(f, before, after, side, move)
        if (mover.kind == PieceKind.ROOK) openFile(child, move.to, side)?.let { f += it }

        // Engine evidence, replayed through the rules.
        if (depth > 0) {
            val best = parentEval?.sanitized(parent)?.best
            val bestMove = best?.firstMove?.let(Move::parse)?.takeIf { it != move }
            if (bestMove != null) {
                val alt = move(parent, bestMove, null, null, 0)
                val reasons = alt.findings.filter { it.side == side && it.aspect in setOf(Aspect.TACTIC, Aspect.MATERIAL, Aspect.THREAT, Aspect.ACCOMPLISHES) }
                    .filter { r -> f.none { it.code == r.code && it.squares == r.squares } }.sortedByDescending { it.weight }.take(3)
                f += Finding(Aspect.ALTERNATIVE, FindingCode.BETTER_MOVE, FindingCertainty.ENGINE, side, listOf(n(bestMove.from), n(bestMove.to)),
                    VerifiedLine.of(parent, best.pv.take(8)), mapOf("move" to alt.san, "because" to reasons.joinToString(",") { it.code.name.lowercase() }.ifEmpty { "engine_evaluation" }), weight = 6)
                for (r in reasons) f += r.copy(aspect = Aspect.MISSED, weight = r.weight - 1, detail = r.detail + ("by_move" to alt.san))
            }
            val replyLine = parentEval?.sanitized(parent)?.lineFor(move.uci)?.pv?.drop(1)?.takeIf { it.isNotEmpty() }
                ?: childEval?.sanitized(child)?.best?.pv.orEmpty()
            val reply = replyLine.firstOrNull()?.let(Move::parse)?.takeIf { child.isLegal(it) }
            if (reply != null) {
                val counter = move(child, reply, null, null, 0)
                val key = counter.findings.filter { it.side == side.opposite && it.aspect in setOf(Aspect.TACTIC, Aspect.MATERIAL, Aspect.THREAT, Aspect.ACCOMPLISHES) }
                    .sortedByDescending { it.weight }.take(3)
                f += Finding(Aspect.OPPONENT_REPLY, FindingCode.STRONGEST_REPLY, FindingCertainty.ENGINE, side.opposite, listOf(n(reply.from), n(reply.to)),
                    VerifiedLine.of(child, replyLine.take(8)), mapOf("move" to counter.san, "does" to key.joinToString(",") { it.code.name.lowercase() }.ifEmpty { "improves_position" }), weight = 5)
            }
        }
        f += plans(child, after)
        return MoveUnderstanding(move.uci, san, side, f.distinctBy { Triple(it.code, it.squares, it.side) }.sortedByDescending { it.weight }, before, after)
    }

    private fun structure(f: MutableList<Finding>, before: PositionFeatures, after: PositionFeatures, side: Side, move: Move) {
        for (s in Side.entries) {
            val own = s == side
            fun previous(square: Int) = if (own && square == move.to) move.from else square
            if (own && move.from in before[s].passed && move.to in after[s].passed)
                f += Finding(Aspect.PAWN_STRUCTURE, FindingCode.ADVANCES_PASSER, FindingCertainty.VERIFIED, s, listOf(n(move.from), n(move.to)), weight = 4)
            after[s].passed.filter { previous(it) !in before[s].passed }.forEach {
                f += Finding(Aspect.PAWN_STRUCTURE, FindingCode.PASSED_PAWN_CREATED, FindingCertainty.VERIFIED, s, listOf(n(it)), weight = if (own) 4 else 3) }
            after[s].isolated.filter { previous(it) !in before[s].isolated }.forEach {
                f += Finding(Aspect.PAWN_STRUCTURE, FindingCode.ISOLATED_PAWN, FindingCertainty.VERIFIED, s, listOf(n(it)), weight = 2) }
            if (after[s].doubled.size > before[s].doubled.size) f += Finding(Aspect.PAWN_STRUCTURE, FindingCode.DOUBLED_PAWNS, FindingCertainty.VERIFIED, s,
                (after[s].doubled - before[s].doubled.toSet()).map(::n), weight = 2)
        }
    }

    private fun openFile(pos: Position, sq: Int, side: Side): Finding? {
        val file = Squares.file(sq)
        val pawns = (0..7).mapNotNull { pos[Squares.of(file, it)] }.filter { it.kind == PieceKind.PAWN }
        return when {
            pawns.isEmpty() -> Finding(Aspect.PIECE_ACTIVITY, FindingCode.ROOK_ON_OPEN_FILE, FindingCertainty.VERIFIED, side, listOf(n(sq)), weight = 2)
            pawns.none { it.side == side } -> Finding(Aspect.PIECE_ACTIVITY, FindingCode.ROOK_ON_HALF_OPEN_FILE, FindingCertainty.VERIFIED, side, listOf(n(sq)), weight = 1)
            else -> null
        }
    }

    /** Typical plans implied by the verified features (INTERPRETATION). */
    fun plans(pos: Position, feat: PositionFeatures = features(pos)): List<Finding> = buildList {
        for (s in Side.entries) {
            val me = feat[s]; val them = feat[s.opposite]
            me.passed.maxByOrNull { if (s == Side.WHITE) Squares.rank(it) else 7 - Squares.rank(it) }?.takeIf { feat.phase != Phase.OPENING }?.let {
                add(Finding(Aspect.PLAN, FindingCode.PUSH_PASSED_PAWN, FindingCertainty.INTERPRETATION, s, listOf(n(it)), weight = 2)) }
            them.isolated.firstOrNull()?.takeIf { feat.phase != Phase.OPENING }?.let {
                add(Finding(Aspect.PLAN, FindingCode.TARGET_ISOLATED_PAWN, FindingCertainty.INTERPRETATION, s, listOf(n(it)), weight = 1)) }
            if (feat.phase == Phase.OPENING && me.undevelopedMinors >= 1) add(Finding(Aspect.PLAN, FindingCode.FINISH_DEVELOPMENT, FindingCertainty.INTERPRETATION, s,
                detail = mapOf("undeveloped_minor_pieces" to me.undevelopedMinors.toString()), weight = 1))
            if (!me.castled && feat.phase != Phase.ENDGAME && me.kingShield <= 1 && Squares.file(pos.kingSquare(s)) in 3..4)
                add(Finding(Aspect.PLAN, FindingCode.SECURE_THE_KING, FindingCertainty.INTERPRETATION, s, listOf(n(pos.kingSquare(s))), weight = 2))
            if (!them.castled && feat.phase != Phase.ENDGAME && them.openFilesNearKing >= 2 && Squares.file(pos.kingSquare(s.opposite)) in 3..4)
                add(Finding(Aspect.PLAN, FindingCode.ATTACK_UNCASTLED_KING, FindingCertainty.INTERPRETATION, s, listOf(n(pos.kingSquare(s.opposite))), weight = 2))
            if (me.castled && them.castled && Squares.file(pos.kingSquare(s)) / 4 != Squares.file(pos.kingSquare(s.opposite)) / 4)
                add(Finding(Aspect.PLAN, FindingCode.PAWN_STORM_OPPOSITE_CASTLING, FindingCertainty.INTERPRETATION, s, listOf(n(pos.kingSquare(s.opposite))), weight = 1))
        }
    }
}

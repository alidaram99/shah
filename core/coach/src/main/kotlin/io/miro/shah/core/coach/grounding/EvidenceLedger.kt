package io.miro.shah.core.coach.grounding

import io.miro.shah.core.analysis.Score
import io.miro.shah.core.analysis.VerifiedLine
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Notation
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Rules
import kotlin.math.abs
import kotlinx.serialization.Serializable

/**
 * Everything the coach's tools have established in this session: positions seen, engine/fact lines, and the
 * numbers it is allowed to quote (evaluations in pawns, mate distances, percentages, material counts).
 * [GroundingGuard] checks the model's words against it. Only tool results (and positions the user attached) are
 * added — never the model's own text.
 */
class EvidenceLedger(state: LedgerState = LedgerState()) {
    private val fens = LinkedHashSet(state.fens)
    private val pawns = ArrayList(state.pawns)
    private val mates = HashSet(state.mates)
    private val percents = ArrayList(state.percents)
    private val material = HashSet(state.material)
    /** "positionKey|uci" edges of engine- or fact-backed lines. */
    private val edges = HashSet(state.edges)
    private var cache: List<Position>? = null

    fun snapshot() = synchronized(this) {
        LedgerState(fens.toList(), pawns.toList(), mates.toList(), percents.toList(), material.toList(), edges.toList())
    }

    @Synchronized
    fun addPosition(fen: String) {
        val pos = (Position.parseFen(fen) as? io.miro.shah.core.chess.FenResult.Ok)?.position ?: return
        if (fens.add(pos.fen)) {
            cache = null
            if (fens.size > MAX_POSITIONS) fens.remove(fens.first())
        }
    }

    /** A line from a tool (engine PV or verified fact): its positions become known and its moves "backed". */
    @Synchronized
    fun addLine(line: VerifiedLine) {
        val start = Position.fromFen(line.startFen)
        var pos = start
        addPosition(pos.fen)
        for (u in line.uci) {
            val m = Move.parse(u) ?: return
            if (!pos.isLegal(m)) return
            edges += "${pos.key}|$u"
            pos = Rules.play(pos, m)
            addPosition(pos.fen)
        }
    }

    /** All positions of a game or line (no backing: these are moves that were played, not recommendations). */
    @Synchronized
    fun addPositions(start: Position, uci: List<String>) {
        addPosition(start.fen)
        Notation.walk(start, uci).forEach { addPosition(it.fen) }
    }

    @Synchronized
    fun addScore(score: Score?) {
        when (score) {
            is Score.Cp -> pawns += abs(score.white) / 100.0
            is Score.Mate -> mates += abs(score.white)
            null -> Unit
        }
    }

    @Synchronized fun addMate(moves: Int) { mates += abs(moves) }
    @Synchronized fun addPercent(value: Double) { percents += value }
    @Synchronized fun addMaterial(points: Int) { material += abs(points) }

    @Synchronized
    fun positions(): List<Position> = cache ?: fens.mapNotNull { runCatching { Position.fromFen(it) }.getOrNull() }.also { cache = it }

    @Synchronized fun knowsPawns(v: Double) = pawns.any { abs(it - abs(v)) <= PAWN_TOLERANCE + 1e-9 }
    @Synchronized fun knowsMaterial(v: Int) = abs(v) in material
    @Synchronized fun knowsMate(n: Int) = abs(n) in mates
    @Synchronized fun knowsPercent(v: Double) = percents.any { abs(it - v) <= PERCENT_TOLERANCE + 1e-9 }

    /** True when every move of the line (from [start]) is part of a tool-provided engine/fact line. */
    @Synchronized
    fun backs(start: Position, uci: List<String>): Boolean {
        var pos = start
        for (u in uci) {
            if ("${pos.key}|$u" !in edges) return false
            pos = Rules.play(pos, Move.parse(u) ?: return false)
        }
        return uci.isNotEmpty()
    }

    companion object {
        const val MAX_POSITIONS = 3000
        /** "+1.3" may quote an engine +1.34; "+1.5" may not. */
        const val PAWN_TOLERANCE = 0.1
        /** "64%" may quote 63.7 %. */
        const val PERCENT_TOLERANCE = 1.0
    }
}

@Serializable
data class LedgerState(
    val fens: List<String> = emptyList(),
    val pawns: List<Double> = emptyList(),
    val mates: List<Int> = emptyList(),
    val percents: List<Double> = emptyList(),
    val material: List<Int> = emptyList(),
    val edges: List<String> = emptyList(),
)

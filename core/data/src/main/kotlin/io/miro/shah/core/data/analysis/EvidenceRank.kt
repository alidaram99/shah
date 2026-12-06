package io.miro.shah.core.data.analysis

import io.miro.shah.core.data.db.AnalysisEntity
import io.miro.shah.core.data.db.AnalysisStatus

/**
 * E8 "never downgrade evidence". Orders analyses of the same game by how much their move labels can be trusted:
 *
 * 1. usable (READY) before anything else (pending/rejected rows never win);
 * 2. the machine: a desktop engine (chesskey's PC worker) before a phone;
 * 3. search strength: Shah's depth, else chesskey's pass (QUICK ≈ 10, STANDARD ≈ 16, DEEP ≈ 22 plies), else its
 *    nodes per position (≥ 5 M ≈ 22, ≥ 1 M ≈ 18, else 12);
 * 4. coverage: the share of the game's moves that carry a label (when known);
 * 5. a full analysis (evals and lines) before labels only.
 *
 * A newer analysis from the same source replaces the stored one only when it is not weaker ([mayReplace]: equal
 * evidence = a re-published review with a newer rule set, which may replace). Between sources the labels shown
 * are the strongest; a tie keeps the earliest row ([strongest]), so a later equal phone run never takes over.
 */
object EvidenceRank {
    data class Strength(val ready: Int, val machine: Int, val search: Int, val coverage: Double, val full: Int) : Comparable<Strength> {
        override fun compareTo(other: Strength): Int = compareValuesBy(this, other, { it.ready }, { it.machine }, { it.search }, { it.coverage }, { it.full })
    }

    /** [labelledPlies] / [gamePlies]: coverage when known (null = treated as complete). */
    fun of(a: AnalysisEntity, labelledPlies: Int? = null, gamePlies: Int? = null): Strength = Strength(
        ready = if (a.status == AnalysisStatus.READY) 1 else 0,
        machine = when (a.engineDevice?.lowercase()) { "desktop" -> 2; "phone" -> 1; else -> 0 },
        search = searchStrength(a),
        coverage = if (labelledPlies != null && gamePlies != null && gamePlies > 0) (labelledPlies.toDouble() / gamePlies).coerceIn(0.0, 1.0) else 1.0,
        full = if (a.level == "full") 1 else 0,
    )

    fun searchStrength(a: AnalysisEntity): Int = a.depth?.takeIf { it > 0 }
        ?: when (a.pass?.uppercase()) {
            "QUICK" -> 10
            "STANDARD" -> 16
            "DEEP" -> 22
            else -> null
        }
        ?: a.nodesPerPosition?.let { n -> when { n >= 5_000_000 -> 22; n >= 1_000_000 -> 18; n > 0 -> 12; else -> null } }
        ?: 0

    /** True unless [candidate] is weaker than [incumbent]: a shallower, partial or unusable result never overwrites. */
    fun mayReplace(incumbent: Strength, candidate: Strength): Boolean = candidate >= incumbent

    /** The READY analysis whose labels are shown and counted; ties go to the earliest stored row. */
    fun strongest(analyses: List<AnalysisEntity>, coverage: (AnalysisEntity) -> Pair<Int?, Int?> = { null to null }): AnalysisEntity? =
        analyses.filter { it.status == AnalysisStatus.READY }
            .sortedWith(compareBy<AnalysisEntity> { it.createdAt }.thenBy { it.id })
            .fold(null as Pair<AnalysisEntity, Strength>?) { best, a ->
                val (labelled, plies) = coverage(a)
                val s = of(a, labelled, plies)
                if (best == null || s > best.second) a to s else best
            }?.first
}

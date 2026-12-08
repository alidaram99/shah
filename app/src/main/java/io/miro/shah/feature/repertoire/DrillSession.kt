package io.miro.shah.feature.repertoire

import io.miro.shah.feature.review.Variation

/**
 * R15 branch-preserving exploration state for a repertoire drill line.
 *
 * Every variation tried from any question or position stays in [branches] as an immutable tree keyed by
 * anchor ply: playing a different move at a position adds a sibling branch instead of wiping earlier lines,
 * advancing to later questions or finishing keeps earlier branches visible and reopenable, and delayed
 * engine judgements merge node-by-node without overwriting newer moves.
 */
internal data class DrillSession(
    val branches: Map<Int, Variation> = emptyMap(),
    val activeAnchor: Int? = null,
) {
    val exploring: Boolean get() = activeAnchor != null && branches[activeAnchor] != null
    val activeBranch: Variation? get() = activeAnchor?.let { branches[it] }

    fun orderedBranches(): List<Variation> =
        branches.values.filter { it.rows().isNotEmpty() }.sortedBy { it.anchor }

    fun playOnActiveBranch(uci: String): DrillSession? {
        val anchor = activeAnchor ?: return null
        val current = branches[anchor] ?: return null
        val next = current.play(uci) ?: return null
        return copy(branches = branches + (anchor to next))
    }

    fun startOrAddBranch(anchor: Int, anchorFen: String, uci: String): DrillSession? {
        val root = branches[anchor]?.selectCursor(0) ?: Variation(anchor, anchorFen, emptyList(), 0)
        val next = root.play(uci) ?: return null
        return copy(branches = branches + (anchor to next), activeAnchor = anchor)
    }

    fun selectNode(anchor: Int, nodeId: Int): DrillSession {
        val existing = branches[anchor] ?: return this
        return copy(branches = branches + (anchor to existing.selectNode(nodeId)), activeAnchor = anchor)
    }

    fun step(delta: Int): DrillSession {
        val anchor = activeAnchor ?: return this
        val existing = branches[anchor] ?: return this
        return copy(branches = branches + (anchor to existing.step(delta)))
    }

    fun returnToLine(): DrillSession = copy(activeAnchor = null)

    fun applyJudgements(anchor: Int, judged: Variation): DrillSession {
        val existing = branches[anchor] ?: return this
        return copy(branches = branches + (anchor to existing.withJudgements(judged)))
    }
}

package io.miro.shah.feature.variation

/**
 * An immutable chess-analysis tree. The root is the position before the first tried move; every child is a
 * sibling branch from the same position. Selecting a node changes the board cursor only: existing children are
 * never removed when another move is played.
 */
data class VariationTree<M>(
    val nodes: Map<Int, Node<M>> = mapOf(ROOT_ID to Node(ROOT_ID, null, null)),
    val currentId: Int = ROOT_ID,
    val nextId: Int = 1,
) {
    data class Node<M>(val id: Int, val parentId: Int?, val move: M?, val children: List<Int> = emptyList())

    val current: Node<M> get() = nodes.getValue(currentId)
    val currentDepth: Int get() = pathNodeIds().size

    /** Adds a child of the selected position, or selects the existing child with the same move. */
    fun play(move: M, sameMove: (M, M) -> Boolean = { a, b -> a == b }): VariationTree<M> {
        val selected = current
        val existing = selected.children.firstOrNull { id ->
            val other = nodes.getValue(id).move
            other != null && sameMove(other, move)
        }
        if (existing != null) return copy(currentId = existing)
        val id = nextId
        val child = Node(id, selected.id, move)
        return copy(
            nodes = nodes + (id to child) + (selected.id to selected.copy(children = selected.children + id)),
            currentId = id,
            nextId = id + 1,
        )
    }

    fun select(id: Int): VariationTree<M> = if (id in nodes) copy(currentId = id) else this

    fun selectDepth(depth: Int): VariationTree<M> {
        val ids = pathNodeIds()
        return select(ids.getOrNull(depth - 1) ?: ROOT_ID)
    }

    /** Moves through the selected branch; forward follows its first child when alternatives exist. */
    fun step(delta: Int): VariationTree<M> {
        var result = this
        repeat(kotlin.math.abs(delta)) {
            val target = if (delta < 0) {
                result.current.parentId ?: ROOT_ID
            } else {
                result.current.children.firstOrNull() ?: result.currentId
            }
            result = result.select(target)
        }
        return result
    }

    fun pathNodeIds(from: Int = currentId): List<Int> {
        val reversed = ArrayList<Int>()
        var id: Int? = from
        while (id != null && id != ROOT_ID) {
            reversed += id
            id = nodes[id]?.parentId
        }
        return reversed.asReversed()
    }

    fun pathNodes(from: Int = currentId): List<Node<M>> = pathNodeIds(from).map(nodes::getValue)
    fun pathMoves(from: Int = currentId): List<M> = pathNodes(from).mapNotNull { it.move }

    /** The selected path plus its first (main) continuation, used by legacy line transports. */
    fun continuationNodeIds(): List<Int> {
        val out = pathNodeIds().toMutableList()
        var id = currentId
        while (true) {
            val child = nodes.getValue(id).children.firstOrNull() ?: break
            out += child
            id = child
        }
        return out
    }

    /**
     * Rows for the move list. A line stays at one depth; only an alternative is indented, and it is listed (with
     * its own continuation) right under the move it replaces, before the line goes on.
     */
    fun rows(): List<Row<M>> {
        val out = ArrayList<Row<M>>()
        fun visit(id: Int, depth: Int) {
            val children = nodes.getValue(id).children
            val main = children.firstOrNull() ?: return
            out += Row(nodes.getValue(main), depth, branch = false)
            for (alternative in children.drop(1)) {
                out += Row(nodes.getValue(alternative), depth + 1, branch = true)
                visit(alternative, depth + 1)
            }
            visit(main, depth)
        }
        visit(ROOT_ID, 0)
        return out
    }

    /** Applies a status update to a node without changing the selected path. */
    fun mapMoves(transform: (M) -> M): VariationTree<M> = copy(nodes = nodes.mapValues { (_, n) -> n.copy(move = n.move?.let(transform)) })

    fun mapNodeMove(id: Int, transform: (M) -> M): VariationTree<M> {
        val node = nodes[id] ?: return this
        return node.move?.let { copy(nodes = nodes + (id to node.copy(move = transform(it)))) } ?: this
    }

    companion object {
        const val ROOT_ID = 0

        fun <M> fromLine(moves: List<M>, cursor: Int = moves.size): VariationTree<M> {
            var tree = VariationTree<M>()
            moves.forEach { tree = tree.play(it) }
            return tree.selectDepth(cursor.coerceIn(0, moves.size))
        }
    }
}

data class Row<M>(val node: VariationTree.Node<M>, val depth: Int, val branch: Boolean)

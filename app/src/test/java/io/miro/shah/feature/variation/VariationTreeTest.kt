package io.miro.shah.feature.variation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VariationTreeTest {
    @Test fun aDifferentMoveAddsASiblingAndKeepsTheOldBranch() {
        var tree = VariationTree<String>()
        tree = tree.play("e4").play("e5")
        val parent = tree.pathNodeIds()[0]
        tree = tree.select(parent).play("c5")

        val children = tree.nodes.getValue(parent).children.map { tree.nodes.getValue(it).move }
        assertEquals(listOf("e5", "c5"), children)
        assertEquals(listOf("e4", "c5"), tree.pathMoves())
        assertEquals(3, tree.rows().size)
    }

    @Test fun selectingAnyBranchNodeChangesThePathWithoutDeletingSiblings() {
        val first = VariationTree<String>().play("e4").play("e5")
        val parent = first.pathNodeIds()[0]
        val branched = first.select(parent).play("c5")
        val oldNode = branched.nodes.getValue(parent).children.first()

        val selected = branched.select(oldNode)
        assertEquals(listOf("e4", "e5"), selected.pathMoves())
        assertEquals(3, selected.rows().size)
        assertTrue(selected.nodes.getValue(parent).children.size == 2)
    }

    @Test fun aLineStaysFlatAndOnlyAnAlternativeIsIndented() {
        val line = VariationTree<String>().play("e4").play("e5").play("Nf3").play("Nc6")
        assertEquals(listOf(0, 0, 0, 0), line.rows().map { it.depth })

        val branched = line.select(line.pathNodeIds()[0]).play("c5").play("d4")
        assertEquals(listOf("e4", "e5", "c5", "d4", "Nf3", "Nc6"), branched.rows().map { it.node.move })
        assertEquals(listOf(0, 0, 1, 1, 0, 0), branched.rows().map { it.depth })
    }

    @Test fun statusBelongsToTheNodeItWasPlayedOn() {
        data class Mark(val san: String, val status: String? = null)
        val tree = VariationTree<Mark>().play(Mark("e4")).play(Mark("e5"))
        val marked = tree.mapMoves { it.copy(status = if (it.san == "e5") "blunder" else null) }
        assertEquals(null, marked.pathNodes()[0].move?.status)
        assertEquals("blunder", marked.pathNodes()[1].move?.status)
    }
}

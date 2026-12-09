package io.miro.shah.feature.learn

import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LessonVariationTreeTest {
    @Test fun returningToTheLessonKeepsItsTreeAndRestoresTheSelectedBoard() = runTest {
        var active: ExploreUi? = null
        val saved = mutableMapOf<String, ExploreUi>()
        val explorer = LessonExplorer(this, null, { active }, {
            active = it
            if (it != null) saved[it.startFen] = it
        }, { Side.WHITE }, { false }, 0, saved::get)
        explorer.open(Position.START_FEN)
        explorer.play("e2e4")
        explorer.close()
        assertEquals(null, active)
        explorer.open(Position.START_FEN)
        explorer.play("d2d4")
        explorer.close()
        val tree = saved.getValue(Position.START_FEN)
        assertEquals(setOf("e2e4", "d2d4"), tree.rows().mapNotNull { it.node.move?.uci }.toSet())
        val e4 = tree.rows().single { it.node.move?.uci == "e2e4" }.node
        explorer.reopen(tree, e4.id)
        assertEquals(e4.move!!.fenAfter, active?.fen)
    }

    @Test fun guidedLineReturnsToTheForkWithoutRemovingAnOpponentReply() {
        val line = listOf("e2e4", "e7e5", "g1f3")
        val branch = ExploreUi(Position.START_FEN).play("e2e4")!!.play("c7c5")!!
        val prefix = branch.guidedPrefix(line)
        assertEquals(1, prefix)
        val guided = line.drop(prefix).fold(branch.withModel(branch.model.selectDepth(prefix))) { board, move ->
            requireNotNull(board.play(move))
        }
        assertEquals(line.size, guided.guidedPrefix(line))
        assertEquals(line.toSet() + "c7c5", guided.rows().mapNotNull { it.node.move?.uci }.toSet())

        // R21: out-of-turn moves and consecutive same-colour moves are strictly rejected.
        assertNull(ExploreUi(Position.START_FEN).play("e7e5"))
        assertNull(ExploreUi(Position.START_FEN).play("e2e4")!!.play("d2d4"))
    }

    @Test fun lessonTriesRemainAsBranchesWhenTheSelectedPositionChanges() {
        val first = ExploreUi(Position.START_FEN).play("e2e4")!!.play("e7e5")!!
        val branched = first.withModel(first.model.selectDepth(1)).play("c7c5")!!

        assertEquals(listOf("e2e4", "c7c5"), branched.moves.map { it.uci })
        assertEquals(3, branched.rows().size)
        assertEquals(setOf("e7e5", "c7c5"), branched.rows().drop(1).mapNotNull { it.node.move?.uci }.toSet())
        assertTrue("the selected branch is the one on the board", branched.current?.uci == "c7c5")
    }
}

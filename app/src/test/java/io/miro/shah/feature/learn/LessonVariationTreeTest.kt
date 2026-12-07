package io.miro.shah.feature.learn

import io.miro.shah.core.chess.Position
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LessonVariationTreeTest {
    @Test fun lessonTriesRemainAsBranchesWhenTheSelectedPositionChanges() {
        val first = ExploreUi(Position.START_FEN).play("e2e4")!!.play("e7e5")!!
        val branched = first.withModel(first.model.selectDepth(1)).play("c7c5")!!

        assertEquals(listOf("e2e4", "c7c5"), branched.moves.map { it.uci })
        assertEquals(3, branched.rows().size)
        assertEquals(setOf("e7e5", "c7c5"), branched.rows().drop(1).mapNotNull { it.node.move?.uci }.toSet())
        assertTrue("the selected branch is the one on the board", branched.current?.uci == "c7c5")
    }
}

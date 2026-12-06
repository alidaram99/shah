package io.miro.shah.core.designsystem.board

import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Position
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoveInputTest {
    private val start = Position.START

    @Test fun acceptsSanAndUci() {
        assertEquals(Move.parse("g1f3"), parseTypedMove(start, "Nf3"))
        assertEquals(Move.parse("g1f3"), parseTypedMove(start, " g1f3 "))
        assertEquals(Move.parse("e2e4"), parseTypedMove(start, "e4"))
    }

    @Test fun rejectsIllegalOrGarbage() {
        assertNull(parseTypedMove(start, "Nf6"))
        assertNull(parseTypedMove(start, "e2e5"))
        assertNull(parseTypedMove(start, "hello"))
        assertNull(parseTypedMove(start, ""))
    }

    @Test fun promotionByUciAndSan() {
        val p = Position.fromFen("4k3/1P6/8/8/8/8/8/4K3 w - - 0 1")
        assertEquals(Move.parse("b7b8q"), parseTypedMove(p, "b7b8q"))
        assertEquals(Move.parse("b7b8n"), parseTypedMove(p, "b8=N"))
    }
}

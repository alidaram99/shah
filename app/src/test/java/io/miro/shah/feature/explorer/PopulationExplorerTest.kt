package io.miro.shah.feature.explorer

import io.miro.shah.core.chess.Move
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PopulationExplorerTest {
    @Test
    fun percentageUsesAllRepliesAndDistinguishesRareMovesFromMissingMoves() {
        val packed = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(1804).putInt(855874) // e2e4
            .putShort(1739).putInt(100) // d2d4
            .array()
        val data = decodePopulationPosition(1246570, packed)
        assertEquals(1246570, data.games)
        val (first, rare) = data.replies
        assertEquals("e2e4", first.move.uci)
        assertEquals("69", first.percentage(data.games))
        assertEquals("d2d4", rare.move.uci)
        assertEquals("<1", rare.percentage(data.games))
        assertEquals(first, data.reply(first.move.from, first.move.to))
        assertNull(data.reply(0, 8))
    }

    @Test
    fun preservesUnderpromotionsInMoveListWithoutGuessingWhichPromotionAnArrowMeans() {
        val packed = ByteBuffer.allocate(6).order(ByteOrder.LITTLE_ENDIAN)
            .putShort((48 or (56 shl 6) or (1 shl 12)).toShort()).putInt(100).array()
        val data = decodePopulationPosition(210, packed)
        assertEquals(Move.parse("a7a8n"), data.replies.single().move)
        assertNull(data.reply(48, 56))
    }

    @Test
    fun bandAndTimeClassResolveToExporterCells() {
        assertEquals(22, PopulationCell().id)
        assertEquals(13, PopulationCell(3, PopulationSpeed.BLITZ).id)
        assertEquals(9, PopulationCell(9, PopulationSpeed.BULLET).id)
    }
}

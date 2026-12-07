package io.miro.shah.feature.learn

import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** R16: Nadeem opened from a lesson is told the student's colour, as the lesson board shows it. */
class LessonNadeemTest {
    @Test fun theAttachmentCarriesTheLessonColour() {
        for (side in Side.entries) {
            val a = lessonAttachment(Position.START_FEN, "Loose pieces · 1", side)!!
            assertEquals(side, a.studentSide)
            assertEquals(Position.START_FEN, a.fen)
            assertEquals("Loose pieces · 1", a.label)
        }
        assertNull("a step without a board attaches nothing", lessonAttachment(null, "x", Side.BLACK))
    }
}

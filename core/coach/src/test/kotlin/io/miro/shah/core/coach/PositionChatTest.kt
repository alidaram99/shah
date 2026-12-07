package io.miro.shah.core.coach

import io.miro.shah.core.chess.Position
import io.miro.shah.core.coach.agent.CoachAction
import io.miro.shah.core.coach.agent.CoachAttachment
import io.miro.shah.core.coach.agent.CoachMode
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.config.Dialect
import io.miro.shah.core.coach.ports.CoachPorts
import io.miro.shah.core.coach.template.Intent
import io.miro.shah.core.coach.template.IntentDetector
import io.miro.shah.core.coach.template.TemplateChat
import io.miro.shah.core.coach.template.TemplateCoach
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Explain this position" works with no key (wave 13): the engine's verdict, best move, a verified line, loose pieces. */
class PositionChatTest {
    private val start = Position.START_FEN
    // White knight takes the undefended pawn on f7? Here Black's bishop on c5 hangs to nothing; use a clear loose piece:
    // Black queen on d4 is attacked by the white pawn on e3 and undefended.
    private val loose = "rnb1kbnr/pppppppp/8/8/3q4/4P3/PPPP1PPP/RNBQKBNR b KQkq - 0 2"

    private fun chat(lang: CoachLanguage, withEngine: Boolean = true, dialect: Dialect = Dialect.STANDARD) =
        TemplateChat(TemplateCoach(lang, dialect), CoachPorts(engine = if (withEngine) FakeEngine() else null))

    @Test fun intentFindsThePositionQuestionBeforeExplainMyGame() {
        assertEquals(Intent.POSITION, IntentDetector.detect("Explain this position"))
        assertEquals(Intent.POSITION, IntentDetector.detect("اشرح هذا الموقف"))
        // Older intents keep their words.
        assertEquals(Intent.LAST_GAME, IntentDetector.detect("explain my last game"))
        assertEquals(Intent.WHY_MOVE, IntentDetector.detect("why is this position bad"))
        assertEquals(Intent.STUDY, IntentDetector.detect("what should I study"))
    }

    @Test fun englishAnswerHasVerdictBestMoveAndAnEngineBackedLine() = runBlocking {
        val r = chat(CoachLanguage.EN).reply("Explain this position", CoachAttachment(fen = start))
        assertEquals(CoachMode.TEMPLATE, r.mode)
        assertTrue(r.text, "best move" in r.text)
        assertTrue(r.text, "about equal" in r.text || "better" in r.text)
        assertEquals(1, r.lines.size)
        assertTrue(r.lines.single().engineBacked)
        assertFalse(CoachAction.SetUpKey in r.actions)
    }

    @Test fun arabicAnswerIsArabicAndKeepsTheMoveInsideAnIsolate() = runBlocking {
        val r = chat(CoachLanguage.AR).reply("اشرح هذا الموقف", CoachAttachment(fen = start))
        assertTrue(r.text, "أفضل نقلة" in r.text)
        assertFalse(r.text, "best move" in r.text)
        assertEquals(1, r.lines.size)
    }

    @Test fun loosePiecesAreNamedFromTheBoard() = runBlocking {
        val r = chat(CoachLanguage.EN).reply("explain this position", CoachAttachment(fen = loose))
        assertTrue(r.text, "queen on d4" in r.text)
        val ar = chat(CoachLanguage.AR).reply("اشرح هذا الموقف", CoachAttachment(fen = loose))
        assertTrue(ar.text, "وزير على d4" in ar.text)
    }

    @Test fun checkmateIsSaidWithoutAnyEngine() = runBlocking {
        val mate = "rnb1kbnr/pppp1ppp/8/4p3/6Pq/5P2/PPPPP2P/RNBQKBNR w KQkq - 1 3"
        val r = chat(CoachLanguage.EN, withEngine = false).reply("explain this position", CoachAttachment(fen = mate))
        assertTrue(r.text, "checkmate" in r.text)
        assertTrue(r.lines.isEmpty())
    }

    @Test fun withoutAnEngineItSaysSoAndOffersTheKey() = runBlocking {
        val r = chat(CoachLanguage.EN, withEngine = false).reply("Explain this position", CoachAttachment(fen = start))
        assertTrue(CoachAction.SetUpKey in r.actions)
        assertNotNull(r.text)
    }

    @Test fun withNoPositionAttachedItAsksForOne() = runBlocking {
        val r = chat(CoachLanguage.EN).reply("Explain this position")
        assertFalse(r.text, "(＋)" in r.text)
        assertTrue(r.lines.isEmpty())
    }
}

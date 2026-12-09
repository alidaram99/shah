package io.miro.shah.core.coach.voice

import io.miro.shah.core.analysis.Detectors
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.coachmode.MoveContext
import io.miro.shah.core.coach.coachmode.MoveExplainer
import io.miro.shah.core.coach.coachmode.Verdict
import io.miro.shah.core.coach.coachmode.plainText
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.template.TemplateCoach
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChessSpeechFormatterTest {

    // ------------------------------------------------------------------ formatSan (EN)

    @Test
    fun formatSanCoversAllPiecesAndPawnMovesInEnglish() {
        assertEquals("king to e2", ChessSpeechFormatter.formatSan("Ke2", SpeechLanguage.EN))
        assertEquals("queen to d4", ChessSpeechFormatter.formatSan("Qd4", SpeechLanguage.EN))
        assertEquals("rook to e1", ChessSpeechFormatter.formatSan("Re1", SpeechLanguage.EN))
        assertEquals("bishop to b5", ChessSpeechFormatter.formatSan("Bb5", SpeechLanguage.EN))
        assertEquals("knight to f3", ChessSpeechFormatter.formatSan("Nf3", SpeechLanguage.EN))
        assertEquals("pawn to e4", ChessSpeechFormatter.formatSan("e4", SpeechLanguage.EN))
        assertEquals("pawn on e takes d5", ChessSpeechFormatter.formatSan("exd5", SpeechLanguage.EN))
    }

    @Test
    fun formatSanCoversCapturesDisambiguationCastlingPromotionCheckMateAndNagsInEnglish() {
        assertEquals("knight takes f7, check", ChessSpeechFormatter.formatSan("Nxf7+", SpeechLanguage.EN))
        assertEquals("knight from b to d2", ChessSpeechFormatter.formatSan("Nbd2", SpeechLanguage.EN))
        assertEquals("rook from rank 1 to e2", ChessSpeechFormatter.formatSan("R1e2", SpeechLanguage.EN))
        assertEquals("queen from h4 to e1", ChessSpeechFormatter.formatSan("Qh4e1", SpeechLanguage.EN))
        assertEquals("queen from h4 takes e1, checkmate", ChessSpeechFormatter.formatSan("Qh4xe1#", SpeechLanguage.EN))
        assertEquals("castles kingside", ChessSpeechFormatter.formatSan("O-O", SpeechLanguage.EN))
        assertEquals("castles queenside", ChessSpeechFormatter.formatSan("O-O-O", SpeechLanguage.EN))
        assertEquals("castles kingside, check", ChessSpeechFormatter.formatSan("0-0+", SpeechLanguage.EN))
        assertEquals("castles queenside, checkmate", ChessSpeechFormatter.formatSan("0-0-0#", SpeechLanguage.EN))
        assertEquals("pawn to e8, promotes to queen", ChessSpeechFormatter.formatSan("e8=Q", SpeechLanguage.EN))
        assertEquals("pawn on e takes d8, promotes to knight, check", ChessSpeechFormatter.formatSan("exd8=N+", SpeechLanguage.EN))
        assertEquals("pawn on e takes d6, en passant", ChessSpeechFormatter.formatSan("exd6 e.p.", SpeechLanguage.EN))

        assertEquals("queen takes f7, checkmate, brilliant move", ChessSpeechFormatter.formatSan("Qxf7#!!", SpeechLanguage.EN))
        assertEquals("queen to h4, blunder", ChessSpeechFormatter.formatSan("Qh4??", SpeechLanguage.EN))
        assertEquals("bishop to b5, interesting move", ChessSpeechFormatter.formatSan("Bb5!?", SpeechLanguage.EN))
        assertEquals("pawn to g4, dubious move", ChessSpeechFormatter.formatSan("g4?!", SpeechLanguage.EN))
        assertEquals("rook from a to d1, good move", ChessSpeechFormatter.formatSan("Rad1!", SpeechLanguage.EN))
        assertEquals("king to h1, mistake", ChessSpeechFormatter.formatSan("Kh1?", SpeechLanguage.EN))
    }

    // ------------------------------------------------------------------ formatSan (AR)

    @Test
    fun formatSanCoversAllConstructsInMsaArabic() {
        assertEquals("ملك إلى e2", ChessSpeechFormatter.formatSan("Ke2", SpeechLanguage.AR))
        assertEquals("وزير إلى d4", ChessSpeechFormatter.formatSan("Qd4", SpeechLanguage.AR))
        assertEquals("رخ إلى e1", ChessSpeechFormatter.formatSan("Re1", SpeechLanguage.AR))
        assertEquals("فيل إلى b5", ChessSpeechFormatter.formatSan("Bb5", SpeechLanguage.AR))
        assertEquals("حصان إلى f3", ChessSpeechFormatter.formatSan("Nf3", SpeechLanguage.AR))
        assertEquals("بيدق إلى e4", ChessSpeechFormatter.formatSan("e4", SpeechLanguage.AR))
        assertEquals("بيدق من العمود e يأخذ على d5", ChessSpeechFormatter.formatSan("exd5", SpeechLanguage.AR))

        assertEquals("حصان يأخذ على f7، كش", ChessSpeechFormatter.formatSan("Nxf7+", SpeechLanguage.AR))
        assertEquals("حصان من العمود b إلى d2", ChessSpeechFormatter.formatSan("Nbd2", SpeechLanguage.AR))
        assertEquals("رخ من الصف 1 إلى e2", ChessSpeechFormatter.formatSan("R1e2", SpeechLanguage.AR))
        assertEquals("وزير من h4 إلى e1", ChessSpeechFormatter.formatSan("Qh4e1", SpeechLanguage.AR))
        assertEquals("تبييت قصير", ChessSpeechFormatter.formatSan("O-O", SpeechLanguage.AR))
        assertEquals("تبييت طويل", ChessSpeechFormatter.formatSan("O-O-O", SpeechLanguage.AR))
        assertEquals("بيدق إلى e8 ويترقّى إلى وزير", ChessSpeechFormatter.formatSan("e8=Q", SpeechLanguage.AR))
        assertEquals("بيدق من العمود e يأخذ على d8 ويترقّى إلى حصان، كش", ChessSpeechFormatter.formatSan("exd8=N+", SpeechLanguage.AR))
        assertEquals("وزير يأخذ على f7، كش مات، نقلة رائعة", ChessSpeechFormatter.formatSan("Qxf7#!!", SpeechLanguage.AR))
        assertEquals("وزير إلى h4، خطأ فادح", ChessSpeechFormatter.formatSan("Qh4??", SpeechLanguage.AR))
        assertEquals("فيل إلى b5، نقلة مثيرة للاهتمام", ChessSpeechFormatter.formatSan("Bb5!?", SpeechLanguage.AR))
        assertEquals("بيدق إلى g4، نقلة مشكوك فيها", ChessSpeechFormatter.formatSan("g4?!", SpeechLanguage.AR))
        assertEquals("رخ من العمود a إلى d1، نقلة قوية", ChessSpeechFormatter.formatSan("Rad1!", SpeechLanguage.AR))
        assertEquals("ملك إلى h1، خطأ", ChessSpeechFormatter.formatSan("Kh1?", SpeechLanguage.AR))
    }

    @Test
    fun formatSanStripsBidiMarksAndLeavesInvalidTokensSafelyUnchanged() {
        assertEquals("حصان يأخذ على f7، كش", ChessSpeechFormatter.formatSan("\u2066Nxf7+\u2069", SpeechLanguage.AR))
        assertEquals("hello", ChessSpeechFormatter.formatSan("  hello  ", SpeechLanguage.EN))
        assertEquals("", ChessSpeechFormatter.formatSan("   ", SpeechLanguage.EN))
        assertFalse(ChessSpeechFormatter.isValidSan("e8")) // pawn push to rank 8 without promotion is invalid SAN
        assertFalse(ChessSpeechFormatter.isValidSan("Be"))
        assertFalse(ChessSpeechFormatter.isValidSan("Kg"))
    }

    // ------------------------------------------------------------------ formatEval

    @Test
    fun formatEvalCoversEqualSlightClearWinningAndMateInBothLanguages() {
        // Equal
        assertEquals("about equal", ChessSpeechFormatter.formatEval(0, null, SpeechLanguage.EN))
        assertEquals("about equal", ChessSpeechFormatter.formatEval(-35, null, SpeechLanguage.EN))
        assertEquals("الموقف متعادل تقريباً", ChessSpeechFormatter.formatEval(20, null, SpeechLanguage.AR))

        // Slight / Clear / Winning
        assertEquals("slight advantage for White", ChessSpeechFormatter.formatEval(80, null, SpeechLanguage.EN))
        assertEquals("slight advantage for Black", ChessSpeechFormatter.formatEval(-90, null, SpeechLanguage.EN))
        assertEquals("clear advantage for White", ChessSpeechFormatter.formatEval(200, null, SpeechLanguage.EN))
        assertEquals("clear advantage for Black", ChessSpeechFormatter.formatEval(-240, null, SpeechLanguage.EN))
        assertEquals("winning advantage for White", ChessSpeechFormatter.formatEval(450, null, SpeechLanguage.EN))
        assertEquals("winning advantage for Black", ChessSpeechFormatter.formatEval(-600, null, SpeechLanguage.EN))

        assertEquals("أفضلية طفيفة للأبيض", ChessSpeechFormatter.formatEval(80, null, SpeechLanguage.AR))
        assertEquals("أفضلية واضحة للأسود", ChessSpeechFormatter.formatEval(-200, null, SpeechLanguage.AR))
        assertEquals("أفضلية حاسمة للأبيض", ChessSpeechFormatter.formatEval(500, null, SpeechLanguage.AR))

        // Mate
        assertEquals("mate in 3 for White", ChessSpeechFormatter.formatEval(null, 3, SpeechLanguage.EN))
        assertEquals("mate in 2 for Black", ChessSpeechFormatter.formatEval(100, -2, SpeechLanguage.EN))
        assertEquals("checkmate", ChessSpeechFormatter.formatEval(null, 0, SpeechLanguage.EN))
        assertEquals("كش مات للأبيض في نقلة واحدة", ChessSpeechFormatter.formatEval(null, 1, SpeechLanguage.AR))
        assertEquals("كش مات للأسود في نقلتين", ChessSpeechFormatter.formatEval(null, -2, SpeechLanguage.AR))
        assertEquals("كش مات للأبيض في 3 نقلات", ChessSpeechFormatter.formatEval(null, 3, SpeechLanguage.AR))
        assertEquals("كش مات للأسود في 11 نقلة", ChessSpeechFormatter.formatEval(null, -11, SpeechLanguage.AR))

        // Unavailable
        assertEquals("evaluation unavailable", ChessSpeechFormatter.formatEval(null, null, SpeechLanguage.EN))
        assertEquals("التقييم غير متاح", ChessSpeechFormatter.formatEval(null, null, SpeechLanguage.AR))

        // Perspective-aware overload (R16)
        assertEquals("clear advantage for you", ChessSpeechFormatter.formatEval(-220, null, SpeechLanguage.EN, you = Side.BLACK))
        assertEquals("clear advantage for your opponent", ChessSpeechFormatter.formatEval(220, null, SpeechLanguage.EN, you = Side.BLACK))
        assertEquals("أفضلية واضحة لك", ChessSpeechFormatter.formatEval(-220, null, SpeechLanguage.AR, you = Side.BLACK))
        assertEquals("أفضلية واضحة لخصمك", ChessSpeechFormatter.formatEval(220, null, SpeechLanguage.AR, you = Side.BLACK))
    }

    // ------------------------------------------------------------------ formatForSpeech

    @Test
    fun formatForSpeechStripsMarkdownWithoutGluingWords() {
        val md = """
            ## Key Moment
            - **Blunder** in the center
            - *Second* point with __emphasis__ and `Rad1`
            > Quote line with [Opening Guide](https://example.com)
        """.trimIndent()

        val spoken = ChessSpeechFormatter.formatForSpeech(md, SpeechLanguage.EN)
        assertFalse(spoken.contains("#"))
        assertFalse(spoken.contains("**"))
        assertFalse(spoken.contains("*"))
        assertFalse(spoken.contains("__"))
        assertFalse(spoken.contains("`"))
        assertFalse(spoken.contains("https://"))
        assertTrue(spoken.contains("Key Moment."))
        assertTrue(spoken.contains("Blunder in the center."))
        assertTrue(spoken.contains("Second point with emphasis and rook from a to d1."))
        assertTrue(spoken.contains("Opening Guide"))
    }

    @Test
    fun formatForSpeechExpandsInlineSanAndEvalsAndNormalizesArrowsAndDashes() {
        val rawEn = "**Blunder** — `Nxf7+` (+2.4) -> `O-O-O` and `exd5` → `e8=Q#` (#3) or `Bb5+` (-1.8) and M3."
        val spokenEn = ChessSpeechFormatter.formatForSpeech(rawEn, SpeechLanguage.EN)

        assertFalse(spokenEn.contains("**"))
        assertFalse(spokenEn.contains("`"))
        assertFalse(spokenEn.contains("->"))
        assertFalse(spokenEn.contains("→"))
        assertFalse(spokenEn.contains("—"))
        assertFalse(spokenEn.contains("O-O-O"))
        assertFalse(spokenEn.contains("Nxf7+"))
        assertFalse(spokenEn.contains("+2.4"))
        assertFalse(spokenEn.contains("-1.8"))
        assertTrue(spokenEn.contains("knight takes f7, check"))
        assertTrue(spokenEn.contains("clear advantage for White"))
        assertTrue(spokenEn.contains("castles queenside"))
        assertTrue(spokenEn.contains("pawn on e takes d5"))
        assertTrue(spokenEn.contains("pawn to e8, promotes to queen, checkmate"))
        assertTrue(spokenEn.contains("bishop to b5, check"))
        assertTrue(spokenEn.contains("clear advantage for Black"))
        assertTrue(spokenEn.contains("mate in 3 for White"))
        assertTrue(spokenEn.contains(", then "))

        val rawAr = "**خطأ فادح** — 14. O-O-O تسمح بـ\u2066Nxf7+\u2069 (-1.8) → خسارة الرخ."
        val spokenAr = ChessSpeechFormatter.formatForSpeech(rawAr, SpeechLanguage.AR)
        assertFalse(spokenAr.contains("**"))
        assertFalse(spokenAr.contains("\u2066"))
        assertFalse(spokenAr.contains("\u2069"))
        assertFalse(spokenAr.contains("O-O-O"))
        assertFalse(spokenAr.contains("Nxf7+"))
        assertFalse(spokenAr.contains("-1.8"))
        assertTrue(spokenAr.contains("النقلة 14، تبييت طويل"))
        assertTrue(spokenAr.contains("بحصان يأخذ على f7، كش"))
        assertTrue(spokenAr.contains("أفضلية واضحة للأسود"))
        assertTrue(spokenAr.contains("، ثم "))
    }

    @Test
    fun formatForSpeechProtectsNormalProseAndSquareMentions() {
        val proseEn = "Be careful in a game. No Kg of b4 text, B2B notes, or R2D2 should change. Your knight on f3 is safe."
        assertEquals(proseEn, ChessSpeechFormatter.formatForSpeech(proseEn, SpeechLanguage.EN))

        val proseAr = "حصانك على f3 محمي، والوزير على d8 يراقب e7."
        assertEquals(proseAr, ChessSpeechFormatter.formatForSpeech(proseAr, SpeechLanguage.AR))

        val questionEn = "Why not Nf3?"
        val spokenQuestion = ChessSpeechFormatter.formatForSpeech(questionEn, SpeechLanguage.EN)
        assertEquals("Why not knight to f3?", spokenQuestion)
        assertFalse("Must not interpret question mark as mistake NAG", spokenQuestion.contains("mistake"))
    }

    @Test
    fun formatForSpeechExpandsNumberedMovePairs() {
        val lineEn = "Try 1. e4 e5 and 14... Nxf7+."
        val spokenEn = ChessSpeechFormatter.formatForSpeech(lineEn, SpeechLanguage.EN)
        assertTrue(spokenEn.contains("move 1, pawn to e4, then pawn to e5"))
        assertTrue(spokenEn.contains("move 14, knight takes f7, check"))
    }

    @Test
    fun formatForSpeechPreservesQuestionMarkOnNumberedMoveButKeepsMistakeNag() {
        val questionEn = ChessSpeechFormatter.formatForSpeech("Why play 14. Nf3?", SpeechLanguage.EN)
        assertTrue(questionEn.endsWith("?"))
        assertFalse(questionEn.contains("mistake"))

        val pairQuestionEn = ChessSpeechFormatter.formatForSpeech("Why play 1. e4 e5?", SpeechLanguage.EN)
        assertTrue(pairQuestionEn.endsWith("?"))
        assertFalse(pairQuestionEn.contains("mistake"))

        val nagEn = ChessSpeechFormatter.formatForSpeech("14. Kh1? loses a pawn.", SpeechLanguage.EN)
        assertTrue(nagEn.contains("mistake"))
    }

    @Test
    fun formatForSpeechCleansRealMoveExplainerPlainTextInEnAndAr() {
        val parent = Position.START.playSan("e4").playSan("Nf6")
        val move = Move.parse("d1g4")!!
        val fact = requireNotNull(Detectors.hangingAllowed(parent, move))
        val ctx = MoveContext(
            fenBefore = parent.fen,
            uci = "d1g4",
            verdict = Verdict.BLUNDER,
            facts = listOf(fact),
            bestLine = listOf("b1c3"),
            winBest = 54.0,
            winPlayed = 8.0,
            you = Side.WHITE,
        )
        for (lang in SpeechLanguage.entries) {
            val coach = TemplateCoach(lang.toCoachLanguage())
            val plain = MoveExplainer(coach).explain(ctx).plainText(coach)
            val speech = ChessSpeechFormatter.formatForSpeech(plain, lang)
            assertTrue(speech.isNotBlank())
            assertFalse("No LRI mark in speech", speech.contains("\u2066"))
            assertFalse("No PDI mark in speech", speech.contains("\u2069"))
            assertFalse("No raw Qg4 left unexpanded", speech.contains("Qg4"))
            if (lang == SpeechLanguage.EN) {
                assertTrue(speech.contains("queen to g4"))
            } else {
                assertTrue(speech.contains("وزير إلى g4"))
            }
        }
    }
}
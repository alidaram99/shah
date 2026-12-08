package io.miro.shah.core.coach

import io.miro.shah.core.analysis.Detectors
import io.miro.shah.core.analysis.EngineFact
import io.miro.shah.core.analysis.Fact
import io.miro.shah.core.analysis.Motif
import io.miro.shah.core.analysis.MoveClass
import io.miro.shah.core.analysis.Sacrifice
import io.miro.shah.core.analysis.Score
import io.miro.shah.core.analysis.TacticFact
import io.miro.shah.core.analysis.VerifiedLine
import io.miro.shah.core.chess.Notation
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.agent.CoachAction
import io.miro.shah.core.coach.agent.CoachAttachment
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.config.Dialect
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

class TemplateCoachTest {
    private val en = TemplateCoach(CoachLanguage.EN)
    private val ar = TemplateCoach(CoachLanguage.AR, Dialect.STANDARD)
    private val iq = TemplateCoach(CoachLanguage.AR, Dialect.IRAQI)
    private val all = listOf(en, ar, iq)

    private fun pos(fen: String) = Position.fromFen(fen)
    private fun Position.m(san: String) = moveFromSan(san)
    private fun ltr(s: String) = "⁦$s⁩"

    private fun String.sp() = replace(' ', ' ')

    private fun assertSane(text: String, tc: TemplateCoach) {
        assertTrue("empty", text.isNotBlank())
        assertFalse("no Arabic-Indic digits (DECISIONS Q3): $text", text.any { it in '٠'..'٩' })
        assertFalse("no jargon: $text", listOf("depth", "MultiPV", "centipawn", "token", "nodes").any { text.contains(it, ignoreCase = true) })
        if (tc.language == CoachLanguage.AR) assertTrue("Arabic text: $text", text.any { it in '؀'..'ۿ' })
        else assertFalse(text.any { it in '؀'..'ۿ' })
    }

    private fun check(f: Fact, you: Side?, mover: Side? = null, vararg mustContain: Pair<TemplateCoach, String>): List<String> {
        // Quoted lines keep a move number with its move by a no-break space (wave19); compare with plain spaces.
        val texts = all.map { tc -> tc.fact(f, you, mover).also { assertSane(it, tc) } }
        for ((tc, s) in mustContain) assertTrue("'$s' missing in: ${tc.fact(f, you, mover)}", tc.fact(f, you, mover).sp().contains(s))
        assertEquals("standard and Iraqi differ", 3, texts.toSet().size)
        return texts
    }

    @Test fun hangingPiece_allowed_exactTexts() {
        val f = Detectors.hangingAllowed(Fixtures.AFTER_NF3, Fixtures.AFTER_NF3.m("Qh4"))!!
        assertEquals("After this move your queen on h4 has no defender. Your opponent can take it: 3. Nxh4. That costs 9 points.", en.fact(f, Side.BLACK).sp())
        assertEquals("بعد هذه النقلة أصبح وزيرك على ${ltr("h4")} بلا حماية. يستطيع خصمك أخذه: ${ltr("3. Nxh4")}. هذا يكلّف 9 نقاط.", ar.fact(f, Side.BLACK).sp())
        assertEquals("بعد هالنقلة وزيرك على ${ltr("h4")} صار بلا حماية. خصمك يگدر ياخذه: ${ltr("3. Nxh4")}. هذا يكلّف 9 نقاط.", iq.fact(f, Side.BLACK).sp())
        // Neutral (no "you"): colours instead.
        assertEquals("After this move the black queen on h4 has no defender. White can take it: 3. Nxh4. That costs 9 points.", en.fact(f, null).sp())
        assertTrue(ar.fact(f, null).contains("الوزير الأسود على"))
    }

    @Test fun hangingPiece_missed() {
        val f = Detectors.hangingMissed(Fixtures.AFTER_QH4, Fixtures.AFTER_QH4.m("Nc3"))!!
        check(f, Side.WHITE, null,
            en to "Your opponent's queen on h4 was free to take: 3. Nxh4", en to "would have won 6 points.",
            ar to "كان وزير خصمك على ${ltr("h4")} متاحاً للأخذ",
            iq to "چان ببلاش")
    }

    @Test fun tactic_missedFork() {
        val p = pos("r3k3/8/8/1N6/8/8/8/4K3 w - - 0 1")
        val f = Detectors.missedTactic(p, p.m("Ke2"))!!
        assertEquals(Motif.FORK, f.motif)
        check(f, Side.WHITE, null,
            en to "You missed a fork: 1. Nc7+", en to "Your knight on c7 attacks", en to "at the same time.", en to "It wins 5 points of material.",
            ar to "أضعت فرصة شوكة: ⁦1. Nc7+", ar to "حصانك على ${ltr("c7")} يهاجم", ar to "النتيجة: كسب 5 نقاط.",
            iq to "راحت عليك فرصة شوكة", iq to "يهجم على", iq to "بنفس الوقت", iq to "والنتيجة: ربح 5 نقاط.")
    }

    @Test fun tactic_playedAndAllowedFork() {
        val p = pos("r3k3/8/8/1N6/8/8/8/4K3 w - - 0 1")
        val played = Detectors.playedTactic(p, p.m("Nc7+"))!!
        check(played, Side.WHITE, null, en to "Well done! You played a fork:", ar to "أحسنت! لعبت شوكة:", iq to "عفية! لعبت شوكة:")
        val q = pos("6k1/5ppp/8/4n3/8/8/PP5P/3Q2K1 w - - 0 1")
        val allowed = Detectors.allowedTactic(q, q.m("Qd2"))!!
        check(allowed, Side.WHITE, null,
            en to "This move allows your opponent a fork: 1... Nf3+", en to "It wins 9 points of material.",
            ar to "هذه النقلة تسمح لخصمك بشوكة", iq to "هالنقلة تخلي خصمك يلعب شوكة")
        check(allowed, null, null, en to "This move allows Black a fork", ar to "تسمح للأسود بشوكة", iq to "تخلي الأسود يلعب شوكة")
    }

    @Test fun tactic_pinSkewerDiscoveredBackRankMatesTrapped() {
        fun missed(fen: String, san: String): TacticFact = pos(fen).let { Detectors.missedTactic(it, it.m(san))!! }
        val pin = missed("4k3/8/8/4q3/8/8/5PPP/R2R2K1 w - - 0 1", "h3")
        assertEquals(Motif.PIN, pin.motif)
        check(pin, Side.WHITE, null, en to "You missed a pin:", en to "pins", ar to "فرصة تثبيت", ar to "يثبّت", iq to "يثبّت")
        val skewer = missed("4q3/8/8/4k3/8/8/8/R5K1 w - - 0 1", "Kg2")
        check(skewer, Side.WHITE, null, en to "You missed a skewer: 1. Re1+", en to "behind it is lost", ar to "فرصة سيخ", ar to "يسقط", iq to "اللي وراه")
        val disc = missed("8/2k5/5q2/8/3N4/8/8/B3K3 w - - 0 1", "Kd2")
        check(disc, Side.WHITE, null, en to "a discovered attack", en to "opens a second attack on your opponent's queen on f6",
            ar to "هجوم مكشوف", iq to "هجوم ثاني")
        val backRank = missed("6k1/5ppp/8/8/8/8/5PPP/3R2K1 w - - 0 1", "h3")
        check(backRank, Side.WHITE, null, en to "You missed a back-rank mate: 1. Rd8#", en to "It is checkmate in 1 move.",
            ar to "كش مات في الصف الأخير", ar to "النتيجة: كش مات في نقلة واحدة.", iq to "بالصف الأخير", iq to "ورا بيادقه")
        val scholar = Position.START.playSan("e4").playSan("e5").playSan("Bc4").playSan("Nc6").playSan("Qh5").playSan("Nf6")
        val mate1 = Detectors.missedTactic(scholar, scholar.m("d3"))!!
        check(mate1, Side.WHITE, null, en to "You missed checkmate in one: 4. Qxf7#", ar to "كش مات بنقلة واحدة", iq to "كش مات بنقلة وحدة")
        val mate2 = missed("5r1k/6pp/7N/3Q4/8/8/8/6K1 w - - 0 1", "Qd4")
        check(mate2, null, null, en to "White missed checkmate in two: 1. Qg8+ Rxg8 2. Nf7#", en to "It is checkmate in 2 moves.",
            ar to "أضاع الأبيض فرصة كش مات بنقلتين", ar to "كش مات في نقلتين", iq to "الأبيض ضيّع فرصة")
        val trapped = missed("3r2k1/B1p2ppp/1p6/8/8/7P/5PP1/6K1 b - - 0 1", "Kf8")
        check(trapped, Side.BLACK, null, en to "You missed a trapped piece:", en to "has no safe square.", ar to "ليس له مربع آمن", iq to "ماعنده مربع آمن")
    }

    @Test fun missedThreat() {
        val p = pos("6k1/5ppp/6q1/8/7n/8/P4PPP/R5K1 w - - 0 1")
        val f = Detectors.missedThreat(p, p.m("a3"))!!
        check(f, Side.WHITE, null,
            en to "Your opponent was already threatening", en to "This move did not stop it. Now: 1... Qxg2#.", en to "checkmate in 1 move",
            ar to "كان خصمك يهدد بـ", ar to "هذه النقلة لم توقف التهديد", iq to "خصمك چان يهدد", iq to "وهسه")
    }

    @Test fun engineFact_andSacrifice() {
        val parent = Fixtures.AFTER_NF3
        val f = EngineFact(winBest = 47.2, winPlayed = 3.6, loss = 43.6,
            best = VerifiedLine.of(parent, listOf("b8c6", "f1b5")), reply = VerifiedLine.of(Fixtures.AFTER_QH4, listOf("f3h4")),
            bestScore = Score.Cp(34), playedScore = Score.Cp(905))
        check(f, Side.BLACK, Side.BLACK,
            en to "The engine's best move was 2... Nc6.", en to "Your winning chances went from 47% to 4%.", en to "The strongest answer is 3. Nxh4.",
            ar to "أفضل نقلة حسب المحرّك كانت ${ltr("2... Nc6")}", ar to "انخفضت فرص فوزك من ${ltr("47٪")} إلى ${ltr("4٪")}.",
            iq to "چانت", iq to "فرصة فوزك نزلت من ${ltr("47٪")} إلى ${ltr("4٪")}.")
        assertTrue(en.fact(f, Side.WHITE, Side.BLACK).contains("Your opponent's winning chances"))

        val greek = listOf("e4", "e6", "d4", "d5", "Nc3", "Nf6", "e5", "Nfd7", "Nf3", "Be7", "Bd3", "O-O").fold(Position.START) { p, s -> p.playSan(s) }
        val pv = Notation.uciLine(greek, listOf("Bxh7+", "Kxh7", "Ng5+", "Kg8", "Qh5"))!!
        val s = Sacrifice.detect(greek, greek.m("Bxh7+"), pv)!!
        check(s, Side.WHITE, null, en to "A real sacrifice! You gave up your bishop on h7 (2 points) for the attack:",
            ar to "تضحية حقيقية! ضحّيت بـفيلك على", iq to "تضحية صدك!", iq to "علمود الهجوم")
    }

    @Test fun moveClasses_allLanguages() {
        for (tc in all) {
            val texts = MoveClass.entries.map { tc.moveClass(it).also { s -> assertSane(s, tc) } }
            assertEquals(MoveClass.entries.size, texts.toSet().size)
        }
        assertEquals("خطأ فادح: هذه النقلة تكلّف كثيراً.", ar.moveClass(MoveClass.BLUNDER))
        assertEquals("غلطة كبيرة: هالنقلة تكلّف هواية.", iq.moveClass(MoveClass.BLUNDER))
    }

    @Test fun moveAndGameSummary_fromAnalysis() {
        val qh4 = Fixtures.qh4Analysis.moves[3]
        assertEquals(MoveClass.BLUNDER, qh4.moveClass)
        val text = en.move(qh4, Side.BLACK)
        assertTrue(text, text.startsWith("2... Qh4: Blunder: this one costs a lot. After this move your queen on h4 has no defender."))
        assertTrue(text.contains("Better was 2... Nc6."))
        val sum = en.gameSummary(Fixtures.qh4Analysis, Side.BLACK)
        assertTrue(sum, sum.startsWith("Your accuracy: ") && sum.contains("The key moment: 2... Qh4"))
        assertTrue(ar.gameSummary(Fixtures.qh4Analysis, Side.BLACK).contains("اللحظة الحاسمة"))
        val white = iq.gameSummary(Fixtures.qh4Analysis, Side.WHITE)
        assertTrue(white, white.contains("ماكو غلطات كبيرة منك"))
    }

    @Test fun chatPhrases_neverDeadEnd() {
        assertEquals("Hi Ali! I looked at your last 20 games. The most common problem: leaving pieces unprotected (6 games). Want to work on it?",
            en.intro(Fixtures.profile))
        assertTrue(ar.intro(Fixtures.profile).startsWith("أهلاً يا Ali! راجعت آخر 20 مباراة."))
        assertTrue(iq.intro(Fixtures.profile).contains("نشتغل عليها؟"))
        assertEquals("أهلاً! أنا نديم، مدرّبك. أستطيع شرح مبارياتك وتمارينك.", ar.intro(null))
        assertEquals("I can answer this better with an AI key. Here's what I know now:", en.keyOffer())
        assertEquals("لا أساعد أثناء مباراة جارية. أرسلها لي بعد أن تنتهي وسنراجعها معاً.", ar.liveGameRefusal())
        assertTrue(iq.liveGameRefusal().contains("دزّها"))
    }

    // ------------------------------------------------------------------ basic (no key) chat

    @Test fun intents() {
        assertEquals(Intent.LIVE_GAME, IntentDetector.detect("I'm playing right now, what should I do?"))
        assertEquals(Intent.LIVE_GAME, IntentDetector.detect("دا ألعب هسه، شنو أسوي؟"))
        assertEquals(Intent.WHY_MOVE, IntentDetector.detect("Why was Bd3 bad?"))
        assertEquals(Intent.WHY_MOVE, IntentDetector.detect("ليش هاي النقلة غلط؟"))
        assertEquals(Intent.STUDY, IntentDetector.detect("What should I study?"))
        assertEquals(Intent.STUDY, IntentDetector.detect("شنو أدرس؟"))
        assertEquals(Intent.LAST_GAME, IntentDetector.detect("Explain my last game"))
        assertEquals(Intent.LAST_GAME, IntentDetector.detect("اشرح آخر مباراة"))
        assertEquals(Intent.GREETING, IntentDetector.detect("هلا"))
        assertEquals(Intent.OTHER, IntentDetector.detect("Tell me about the Najdorf"))
    }

    @Test fun templateChat_answersFromRealData() = runBlocking {
        val puzzles = Fixtures.Puzzles()
        val chat = TemplateChat(en, Fixtures.ports(puzzles = puzzles))
        val last = chat.reply("Explain my last game")
        assertTrue(last.text, last.text.contains("The key moment: 2... Qh4"))
        assertEquals(CoachAction.OpenGame("g1", 4), last.actions.single())

        val study = chat.reply("What should I study?")
        assertTrue(study.text.startsWith("Work on leaving pieces unprotected: it showed up in 6 games."))
        assertEquals(Triple("hangingPiece", 950, 5), puzzles.asked.single())
        assertEquals(5, (study.actions.single() as CoachAction.Puzzles).ids.size)

        val why = chat.reply("Why was this bad?", CoachAttachment(gameId = "g1", ply = 4))
        assertTrue(why.text.startsWith("2... Qh4: Blunder"))

        val whyFen = chat.reply("Why is Qh4 bad here?", CoachAttachment(fen = Fixtures.AFTER_NF3.fen))
        assertTrue(whyFen.text, whyFen.text.contains("your queen on h4").not() && whyFen.text.contains("queen on h4"))

        val other = chat.reply("Tell me about the Najdorf")
        assertTrue(other.text.startsWith("I can answer this better with an AI key."))
        assertEquals(CoachAction.SetUpKey, other.actions.single())

        val live = chat.reply("I'm playing right now")
        assertTrue(live.liveGameRefusal)
    }

    @Test fun templateChat_withoutEngineOrData_stillAnswers() = runBlocking {
        val chat = TemplateChat(ar, io.miro.shah.core.coach.ports.CoachPorts())
        val r = chat.reply("اشرح آخر مباراة")
        assertTrue(r.text.contains("مفتاح AI"))
        assertEquals(CoachAction.SetUpKey, r.actions.single())
        val why = chat.reply("ليش Qh4 غلط؟", CoachAttachment(fen = Fixtures.AFTER_NF3.fen))
        assertNotNull(why.text)
        assertTrue(why.text, why.text.contains("وزير"))
    }
}

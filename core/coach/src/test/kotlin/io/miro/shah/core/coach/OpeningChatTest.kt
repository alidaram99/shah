package io.miro.shah.core.coach

import io.miro.shah.core.coach.agent.CoachAction
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.config.Dialect
import io.miro.shah.core.coach.ports.CoachPorts
import io.miro.shah.core.coach.ports.OpeningStat
import io.miro.shah.core.coach.ports.PlayerProfileProvider
import io.miro.shah.core.coach.ports.StoredGame
import io.miro.shah.core.coach.template.Intent
import io.miro.shah.core.coach.template.IntentDetector
import io.miro.shah.core.coach.template.TemplateChat
import io.miro.shah.core.coach.template.TemplateCoach
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

/** The no-key coach answers about his own openings from his own record (wave 12). Names are invented. */
class OpeningChatTest {
    private val caro = OpeningStat("black", "Caro-Kann Defense", games = 3, wins = 1, draws = 0, losses = 2)
    private val sicilian = OpeningStat("black", "Sicilian Defense", games = 4, wins = 3, draws = 1, losses = 0)
    private val italian = OpeningStat("white", "Italian Game", games = 5, wins = 2, draws = 1, losses = 2)
    private val caroWhite = OpeningStat("white", "Caro-Kann Defense", games = 1, wins = 1, draws = 0, losses = 0)

    private fun ports(
        openings: List<OpeningStat>, analysed: Boolean = true, opening: String? = "Caro-Kann Defense",
        analysis: io.miro.shah.core.analysis.GameAnalysis? = Fixtures.qh4Analysis,
    ) = CoachPorts(
        games = Fixtures.Games(listOf(StoredGame(Fixtures.qh4Ref.copy(opening = opening, analysed = analysed), Fixtures.qh4Game,
            analysis.takeIf { analysed }))),
        profile = PlayerProfileProvider { Fixtures.profile.copy(openings = openings) },
    )

    private fun chat(lang: CoachLanguage, dialect: Dialect = Dialect.STANDARD, ports: CoachPorts) =
        TemplateChat(TemplateCoach(lang, dialect), ports)

    @Test fun intentRecognisesOpeningQuestions() {
        assertEquals(Intent.OPENING, IntentDetector.detect("Which of my openings is worst?"))
        assertEquals(Intent.OPENING, IntentDetector.detect("ما هي أسوأ افتتاحياتي؟"))
        assertEquals(Intent.OPENING, IntentDetector.detect("شنو افتتاحية أحسن؟"))
        // Not an opening question: unchanged.
        assertEquals(Intent.WHY_MOVE, IntentDetector.detect("Why was Bd3 bad?"))
        assertEquals(Intent.OTHER, IntentDetector.detect("Tell me about the Najdorf"))
    }

    @Test fun namedOpeningGetsItsRecordAndTheEarlyMistake() = runBlocking {
        val r = chat(CoachLanguage.EN, ports = ports(listOf(italian, caro, sicilian))).reply("How can I play Caro-Kann Defense better as Black?")
        assertTrue(r.text, r.text.startsWith("Caro-Kann Defense as Black: 3 games (1 win, 0 draws, 2 losses), a score of 33%."))
        assertTrue(r.text, r.text.contains("In 1 of 1 game I analysed, a key mistake came in the first 10 moves"))
        assertTrue(r.text, r.text.contains("hardest"))
        // Offline: no key offer, no "set up key" button; the action opens the game at the move.
        assertFalse(r.text.contains("AI key"))
        assertEquals(CoachAction.OpenGame("g1", 4), r.actions.single())
    }

    @Test fun colourWordsPickTheRightRecord() = runBlocking {
        val c = chat(CoachLanguage.EN, ports = ports(listOf(caro, caroWhite)))
        assertTrue(c.reply("Tell me about my Caro-Kann as White").text.startsWith("Caro-Kann Defense as White: 1 game (1 win, 0 draws, 0 losses)"))
        assertTrue(c.reply("Tell me about my Caro-Kann as Black").text.startsWith("Caro-Kann Defense as Black: 3 games"))
        // No colour named: the one he plays more.
        assertTrue(c.reply("Tell me about my Caro-Kann").text.startsWith("Caro-Kann Defense as Black"))
    }

    @Test fun familyNameMatchesAVariation() = runBlocking {
        val adv = caro.copy(name = "Caro-Kann Defense: Advance Variation")
        val r = chat(CoachLanguage.EN, ports = ports(listOf(adv), opening = adv.name)).reply("How do I play the Caro-Kann Defense?")
        assertTrue(r.text, r.text.startsWith("Caro-Kann Defense: Advance Variation as Black"))
    }

    @Test fun notAnalysedYetSaysSo() = runBlocking {
        val r = chat(CoachLanguage.EN, ports = ports(listOf(caro), analysed = false)).reply("How can I play Caro-Kann Defense better as Black?")
        assertTrue(r.text, r.text.contains("I haven't analysed these games yet"))
        assertTrue(r.actions.isEmpty())
    }

    @Test fun noEarlyMistakeSendsHimToTheMiddlegame() = runBlocking {
        val clean = Fixtures.qh4Analysis.copy(keyMoments = emptyList())
        val r = chat(CoachLanguage.EN, ports = ports(listOf(caro), analysis = clean)).reply("Caro-Kann Defense as Black")
        assertTrue(r.text, r.text.contains("no key mistake came in the first 10 moves, so look at the middlegame"))
        assertTrue(r.actions.isEmpty())
    }

    @Test fun aGameWithStoredAnalysisCountsEvenIfItsAccuracyFlagIsMissing() = runBlocking {
        // The games list marks a game "analysed" only when it has an accuracy; the stored moves are what count here.
        val p = CoachPorts(
            games = Fixtures.Games(listOf(StoredGame(Fixtures.qh4Ref.copy(opening = "Caro-Kann Defense", analysed = false), Fixtures.qh4Game, Fixtures.qh4Analysis))),
            profile = PlayerProfileProvider { Fixtures.profile.copy(openings = listOf(caro)) },
        )
        val r = chat(CoachLanguage.EN, ports = p).reply("Caro-Kann Defense as Black")
        assertTrue(r.text, r.text.contains("In 1 of 1 game I analysed"))
    }

    @Test fun otherOpeningsGamesDoNotCount() = runBlocking {
        val r = chat(CoachLanguage.EN, ports = ports(listOf(caro), opening = "Scandinavian Defense")).reply("Caro-Kann Defense as Black")
        assertTrue(r.text, r.text.contains("I haven't analysed these games yet"))
    }

    @Test fun overviewNamesMostPlayedWorstAndBest() = runBlocking {
        val r = chat(CoachLanguage.EN, ports = ports(listOf(italian, sicilian, caro))).reply("Which of my openings is the hardest?")
        assertTrue(r.text, r.text.contains("You play Italian Game as White most: 5 games."))
        assertTrue(r.text, r.text.contains("gone worst in Caro-Kann Defense as Black: 33% from 3 games."))
        assertTrue(r.text, r.text.contains("gone best in Sicilian Defense as Black: 88% from 4 games."))
        assertFalse(r.text.contains("AI key"))
    }

    @Test fun overviewWithNoDataSaysWhatToAdd() = runBlocking {
        val r = chat(CoachLanguage.EN, ports = ports(emptyList())).reply("What are my openings?")
        assertTrue(r.text, r.text.startsWith("I don't have opening results for you yet."))
    }

    @Test fun aMoveAttachedStaysAMoveQuestion() = runBlocking {
        val r = chat(CoachLanguage.EN, ports = ports(listOf(caro)))
            .reply("Why was this opening move bad?", io.miro.shah.core.coach.agent.CoachAttachment(gameId = "g1", ply = 4))
        assertTrue(r.text, r.text.startsWith("2... Qh4: Blunder"))
    }

    @Test fun arabicUsesProperPluralsAndIsolatesTheName() = runBlocking {
        val r = chat(CoachLanguage.AR, ports = ports(listOf(caro))).reply("كيف ألعب Caro-Kann Defense بالأسود بشكل أفضل؟")
        assertTrue(r.text, r.text.startsWith("⁦Caro-Kann Defense⁩ بالأسود: 3 مباريات (فوز واحد، لا تعادل، خسارتان)، والنتيجة ⁦33٪⁩."))
        assertTrue(r.text, r.text.contains("حلّلت مباراة واحدة، وفي إحداها وقع خطأ مهم في أول 10 نقلات"))
        assertFalse(r.text.contains("مفتاح AI"))
    }

    @Test fun arabicCountWordsCoverZeroOneTwoFewMany() {
        fun head(w: Int, d: Int, l: Int) = TemplateCoach(CoachLanguage.AR).openingAnswer(
            OpeningStat("white", "X", w + d + l, w, d, l), TemplateCoach.OpeningEvidence(0, 0)).substringAfter("(").substringBefore(")")
        assertEquals("لا فوز، لا تعادل، لا خسارة", head(0, 0, 0))
        assertEquals("فوز واحد، تعادلان، 3 خسائر", head(1, 2, 3))
        assertEquals("فوزان، 3 تعادلات، 11 خسارة", head(2, 3, 11))
        assertEquals("10 انتصارات، تعادل واحد، خسارة واحدة", head(10, 1, 1))
        assertEquals("11 فوزاً، 11 تعادلاً، لا خسارة", head(11, 11, 0))
    }

    @Test fun iraqiAndEnglishAreNeverEmptyForTheSameInputs() {
        val stat = caro
        for (e in listOf(TemplateCoach.OpeningEvidence(0, 0), TemplateCoach.OpeningEvidence(2, 0), TemplateCoach.OpeningEvidence(2, 1))) {
            val en = TemplateCoach(CoachLanguage.EN).openingAnswer(stat, e)
            val iq = TemplateCoach(CoachLanguage.AR, Dialect.IRAQI).openingAnswer(stat, e)
            assertTrue(en.isNotBlank() && iq.isNotBlank())
            assertNull(Regex("[A-Za-z]{4,}").find(iq.replace("Caro-Kann Defense", "")))
        }
    }
}

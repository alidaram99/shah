package io.miro.shah.feature.majlis

import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.template.TemplateCoach
import io.miro.shah.core.data.GameListItem
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.feature.MainDispatcherRule
import io.miro.shah.feature.review.ReviewBuilder
import io.miro.shah.feature.today.MomentKey
import io.miro.shah.feature.today.TrainingMoment
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MajlisLogicTest {
    @get:Rule val main = MainDispatcherRule()

    @Test fun decisiveMomentIsTheCostliestThenTheEarliest() {
        val a = moment("g", 10, loss = 12.0)
        val b = moment("g", 20, loss = 31.0)
        val c = moment("g", 8, loss = 31.0)
        assertEquals(c.key, MajlisLogic.decisive(listOf(a, b, c))?.key)
        assertNull(MajlisLogic.decisive(emptyList()))
    }

    @Test fun opponentMatchesReviewHeaderForWhiteBlackAndUnknownColor() {
        fun make(color: String?) = GameListItem(
            GameEntity(
                key = "g-$color", origin = "PGN_IMPORT",
                white = "WhitePlayer", black = "BlackPlayer",
                whiteRating = 1100, blackRating = 1200,
                myColor = color, endTimeMs = 100, createdAt = 100, updatedAt = 100,
            ),
            shownAnalysis = null, errors = emptyMap(), job = null, pendingImport = false,
        )
        for (color in listOf("white", "black", null)) {
            val row = make(color)
            val home = MajlisLogic.game(row)
            val review = ReviewBuilder.header(row.game)
            assertEquals("opponent for myColor=$color", review.opponent, home.opponent)
            assertEquals("opponentRating for myColor=$color", review.opponentRating, home.opponentRating)
        }
        val unknown = MajlisLogic.game(make(null))
        assertEquals("BlackPlayer", unknown.opponent)
        assertEquals(1200, unknown.opponentRating)
        val asBlack = MajlisLogic.game(make("black"))
        assertEquals("WhitePlayer", asBlack.opponent)
        assertEquals(1100, asBlack.opponentRating)
    }

    @Test fun latestStudiedGameIsNewestAndIgnoresUnstudiedOnes() {
        val items = listOf(item("old", end = 10), item("bot", end = 99), item("new", end = 50))
        val mine = MajlisLogic.studiedNewestFirst(items, setOf("old", "new"))
        assertEquals(listOf("new", "old"), mine.map { it.game.key })
    }

    @Test fun suggestionsNeverRepeatTheHomeMomentAndAlwaysOfferPuzzlesAndBoard() {
        val home = moment("g", 10, loss = 30.0)
        val other = moment("h", 4, loss = 10.0)
        val s = MajlisLogic.suggestions("FORK" to 3, listOf(home, other), home.key, dueNow = false, hasCards = true, theme = "fork")
        assertEquals(other.key, (s.filterIsInstance<Suggestion.NextMoment>().single()).moment.key)
        assertTrue(s.any { it is Suggestion.Review && !it.due })
        assertTrue(s.any { it is Suggestion.Puzzles } && s.any { it == Suggestion.Board })
        val bare = MajlisLogic.suggestions(null, emptyList(), null, dueNow = false, hasCards = false, theme = null)
        assertEquals(listOf(Suggestion.Puzzles(null), Suggestion.Board), bare)
    }

    @Test fun decisiveMomentDrawsThePositionAfterHisMoveWithItsLabel() {
        val m = moment("g", 3, loss = 35.0)
        val d = MajlisLogic.decisiveMoment(m, TemplateCoach(io.miro.shah.core.coach.config.CoachLanguage.EN))
        assertEquals(Position.START.play("d2d4").fen, d.fenAfter)
        assertEquals(io.miro.shah.feature.review.MoveLabel.BLUNDER, d.label)
    }

    @Test fun decisiveMomentWithoutRecordedMoveKeepsThePositionBeforeTheMove() {
        val m = moment("g", 3, loss = 35.0).copy(playedUci = null)
        val d = MajlisLogic.decisiveMoment(m, TemplateCoach(io.miro.shah.core.coach.config.CoachLanguage.AR))
        assertEquals(m.fen, d.fenAfter)
        assertNull(d.nadeemShort)
        assertNull(d.moment.playedSan)
    }

    @Test fun verdictPrefixIsDroppedButMovesAreKept() {
        assertEquals("This allows a free piece.", MajlisLogic.withoutVerdictPrefix("Blunder: This allows a free piece."))
        assertEquals("ترك القطعة بلا حماية.", MajlisLogic.withoutVerdictPrefix("خطأ فادح: ترك القطعة بلا حماية."))
        assertEquals("14. Kh1: the king walks away.", MajlisLogic.withoutVerdictPrefix("14. Kh1: the king walks away."))
        assertEquals("No prefix here.", MajlisLogic.withoutVerdictPrefix("No prefix here."))
        // wave22 (R18): the verdict line leads with the loss in lower case; the card starts it with a capital.
        assertEquals("You lose your queen on h4 for nothing (9 points).", MajlisLogic.withoutVerdictPrefix("Blunder: you lose your queen on h4 for nothing (9 points)."))
    }

    @Test fun homeStatesFollowTheData() = runTest {
        val port = FakePort()
        val vm = MajlisViewModel(port) { TemplateCoach(io.miro.shah.core.coach.config.CoachLanguage.EN) }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
        advanceUntilIdle()
        assertEquals(MajlisUi.Welcome(linked = false, syncing = false), vm.state.value)
        port.games.value = listOf(item("g1", end = 5, analysed = false))
        port.studied.value = setOf("g1")
        advanceUntilIdle()
        val preparing = vm.state.value as MajlisUi.Preparing
        assertEquals(1, preparing.progress.games)
        port.games.value = listOf(item("g1", end = 5, analysed = true))
        port.moments["g1"] = listOf(moment("g1", 7, loss = 40.0), moment("g1", 15, loss = 9.0))
        advanceUntilIdle()
        val ready = vm.state.value as MajlisUi.Ready
        assertEquals("g1", ready.latest.key)
        assertNotNull(ready.moment)
        assertEquals(7, ready.moment!!.key.ply)
    }

    private fun moment(game: String, ply: Int, loss: Double) = TrainingMoment(MomentKey(game, ply), "synthetic", Position.START.fen, "d2d4", "e2e4",
        listOf("e2e4"), listOf("e2e4"), "MISTAKE", "BLUNDER", loss, emptyList(), emptyList(), "Rival", 900, "rapid", 100, Side.WHITE)

    private fun item(key: String, end: Long, analysed: Boolean = true) = GameListItem(
        GameEntity(key = key, origin = "CHESSCOM_SYNC", white = "Me", black = "Rival", myColor = "white", myOutcome = "LOSS",
            endTimeMs = end, createdAt = end, updatedAt = end),
        shownAnalysis = if (analysed) io.miro.shah.core.data.db.AnalysisEntity(gameKey = key, source = "SHAH_ENGINE", level = "FULL", status = "READY", createdAt = 0) else null,
        errors = emptyMap(), job = null, pendingImport = false,
    )

    private class FakePort : MajlisPort {
        val games = MutableStateFlow(emptyList<GameListItem>())
        val studied = MutableStateFlow(emptySet<String>())
        val moments = mutableMapOf<String, List<TrainingMoment>>()
        override fun observeGames(): Flow<List<GameListItem>> = games
        override fun observeStudiedKeys(): Flow<Set<String>> = studied
        override suspend fun moments(gameKey: String) = moments[gameKey].orEmpty()
        override fun observeUsername(): Flow<String?> = flowOf(null)
        override fun observeRating(): Flow<Int?> = flowOf(null)
        override fun observeLastSync(): Flow<Long?> = flowOf(null)
        override fun observeSyncing(): Flow<Boolean> = flowOf(false)
        override fun observeTopPattern(): Flow<Pair<String, Int>?> = flowOf(null)
        override fun observeNextMoments(): Flow<List<TrainingMoment>> = flowOf(emptyList())
        override fun observeDueNow(): Flow<Boolean> = flowOf(false)
        override fun observeHasCards(): Flow<Boolean> = flowOf(false)
        override fun observePuzzleTheme(): Flow<String?> = flowOf(null)
        override fun observeUpdateAvailable(): Flow<Boolean> = flowOf(false)
    }
}

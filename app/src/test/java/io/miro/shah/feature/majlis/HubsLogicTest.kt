package io.miro.shah.feature.majlis

import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.data.GameListItem
import io.miro.shah.core.data.db.AnalysisEntity
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.GameOrigin
import io.miro.shah.core.data.profile.OpeningRecord
import io.miro.shah.feature.MainDispatcherRule
import io.miro.shah.feature.play.PlaySettings
import io.miro.shah.feature.today.AnalysisProgress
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HubsLogicTest {
    @get:Rule val main = MainDispatcherRule()

    @Test fun learnLineFollowsWhatNadeemKnows() {
        assertEquals(LearnLine.NoGames, HubsLogic.learnLine(facts(games = 0)))
        assertEquals(LearnLine.Pattern("FORK", 3), HubsLogic.learnLine(facts(analysed = 2, pattern = "FORK" to 3, next = listOf(moment("a", 4)))))
        assertEquals(LearnLine.Moments, HubsLogic.learnLine(facts(analysed = 2, next = listOf(moment("a", 4)))))
        assertEquals(LearnLine.Ready, HubsLogic.learnLine(facts(pattern = "FORK" to 3, next = listOf(moment("a", 4)))))
        assertEquals(LearnLine.Reading(1, 5), HubsLogic.learnLine(facts(games = 5, analysed = 1)))
    }

    @Test fun playLinePrefersTheRematchThenAFairLevel() {
        val d = moment("g", 27)
        assertEquals(PlayLine.Rematch("Rival", d.moveNumber), HubsLogic.playLine(facts(decisive = d)))
        val level = HubsLogic.playLine(facts(rating = 720)) as PlayLine.Level
        assertEquals(720, level.rating)
        assertEquals(800, level.engineRating) // level 3 (~800) is nearer to 720 than level 2 (~600)
        assertEquals(PlayLine.Start, HubsLogic.playLine(facts()))
    }

    @Test fun levelsStayInsideOneToTenAndCentreOnTheSuggestion() {
        assertEquals(PlaySettings().level, HubsLogic.levelFor(null))
        assertEquals(1, HubsLogic.levelFor(100))
        assertEquals(10, HubsLogic.levelFor(3000))
        assertEquals(2, HubsLogic.levelFor(700)) // tie between ~600 and ~800 goes to the lower level
        assertEquals(listOf(1, 2, 3, 4), HubsLogic.levelsAround(1))
        assertEquals(listOf(2, 3, 4, 5), HubsLogic.levelsAround(3))
        assertEquals(listOf(7, 8, 9, 10), HubsLogic.levelsAround(10))
    }

    @Test fun openingsLineNamesTheHardestWithEnoughGamesElseTheMostPlayed() {
        val italian = opening("white", "Italian Game", w = 4, d = 0, l = 2)
        val caro = opening("black", "Caro-Kann Defense", w = 0, d = 1, l = 3)
        val tiny = opening("black", "Dutch Defense", w = 0, d = 0, l = 2) // too few games to judge
        assertEquals(OpeningsLine.Hardest(caro), HubsLogic.openingsLine(listOf(italian), listOf(caro, tiny)))
        assertEquals(OpeningsLine.Most(italian), HubsLogic.openingsLine(listOf(italian), listOf(tiny)))
        assertEquals(OpeningsLine.Empty, HubsLogic.openingsLine(emptyList(), emptyList()))
    }

    @Test fun themeChipsPutHisIdeaFirstWithoutRepeats() {
        val t = HubsLogic.themes(facts(pattern = "HANGING_PIECE" to 2, theme = "fork"))
        assertEquals(listOf("hangingPiece", "fork"), t.take(2))
        assertEquals(t.distinct(), t)
        assertTrue(t.containsAll(HubsLogic.THEMES))
    }

    @Test fun rematchesNeverRepeatAMoment() {
        val d = moment("g", 10)
        val r = HubsLogic.rematches(facts(decisive = d, next = listOf(d, moment("h", 6), moment("i", 8))))
        assertEquals(listOf(d.key, MomentKey("h", 6)), r.map { it.key })
    }

    @Test fun practiceGamesAreOnlyShahEngineGamesNewestFirst() {
        val items = listOf(item("p1", 10, GameOrigin.SHAH_PLAY), item("c1", 50, GameOrigin.CHESSCOM_SYNC),
            item("p2", 30, GameOrigin.SHAH_PLAY), item("p3", 20, GameOrigin.SHAH_PLAY))
        assertEquals(listOf("p2", "p3"), HubsLogic.practiceGames(items).map { it.key })
    }

    @Test fun viewModelBuildsFactsFromThePort() = runTest {
        val port = FakePort()
        val vm = HubsViewModel(port)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
        advanceUntilIdle()
        val empty = (vm.state.value as HubsUi.Ready).facts
        assertFalse(empty.hasGames)
        port.games.value = listOf(item("g1", 5, GameOrigin.CHESSCOM_SYNC))
        port.studied.value = setOf("g1")
        port.moments["g1"] = listOf(moment("g1", 7, loss = 40.0), moment("g1", 15, loss = 9.0))
        port.next.value = listOf(moment("g1", 7, loss = 40.0), moment("g2", 3))
        advanceUntilIdle()
        val f = (vm.state.value as HubsUi.Ready).facts
        assertTrue(f.hasGames)
        assertEquals(MomentKey("g1", 7), f.decisive?.key)
        // The deciding moment is not offered twice.
        assertEquals(listOf(MomentKey("g2", 3)), f.nextMoments.map { it.key })
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private fun facts(
        games: Int = 3, analysed: Int = games, decisive: TrainingMoment? = null, pattern: Pair<String, Int>? = null,
        next: List<TrainingMoment> = emptyList(), theme: String? = null, rating: Int? = null,
    ) = HubFacts(
        progress = AnalysisProgress(games = games, analysed = analysed, running = 0, failed = 0),
        latest = null, decisive = decisive, pattern = pattern, nextMoments = next, dueNow = false, hasCards = false,
        puzzleTheme = theme, openingsWhite = emptyList(), openingsBlack = emptyList(), rating = rating, practiceGames = emptyList(),
    )

    private fun opening(color: String, name: String, w: Int, d: Int, l: Int) =
        OpeningRecord(color, name, name, w + d + l, w, d, l, null)

    private fun moment(game: String, ply: Int, loss: Double = 20.0) = TrainingMoment(MomentKey(game, ply), "synthetic", Position.START.fen,
        "d2d4", "e2e4", listOf("e2e4"), listOf("e2e4"), "MISTAKE", "BLUNDER", loss, emptyList(), emptyList(), "Rival", 900, "rapid", 100, Side.WHITE)

    private fun item(key: String, end: Long, origin: String) = GameListItem(
        GameEntity(key = key, origin = origin, white = "Me", black = "Rival", myColor = "white", myOutcome = "LOSS",
            endTimeMs = end, createdAt = end, updatedAt = end),
        shownAnalysis = AnalysisEntity(gameKey = key, source = "SHAH_ENGINE", level = "FULL", status = "READY", createdAt = 0),
        errors = emptyMap(), job = null, pendingImport = false,
    )

    private class FakePort : HubsPort {
        val games = MutableStateFlow(emptyList<GameListItem>())
        val studied = MutableStateFlow(emptySet<String>())
        val next = MutableStateFlow(emptyList<TrainingMoment>())
        val moments = mutableMapOf<String, List<TrainingMoment>>()
        override fun observeGames(): Flow<List<GameListItem>> = games
        override fun observeStudiedKeys(): Flow<Set<String>> = studied
        override suspend fun moments(gameKey: String) = moments[gameKey].orEmpty()
        override fun observeTopPattern(): Flow<Pair<String, Int>?> = flowOf(null)
        override fun observeNextMoments(): Flow<List<TrainingMoment>> = next
        override fun observeDueNow(): Flow<Boolean> = flowOf(false)
        override fun observeHasCards(): Flow<Boolean> = flowOf(false)
        override fun observePuzzleTheme(): Flow<String?> = flowOf(null)
        override fun observeOpenings(): Flow<Pair<List<OpeningRecord>, List<OpeningRecord>>> = flowOf(emptyList<OpeningRecord>() to emptyList())
        override fun observeRating(): Flow<Int?> = flowOf(null)
    }
}

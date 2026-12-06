package io.miro.shah.settings

import io.miro.shah.coach.AutoReport
import io.miro.shah.coach.AutoReportPlanner
import io.miro.shah.coach.AutoReportStore
import io.miro.shah.coach.CoachWiring
import io.miro.shah.coach.GameStore
import io.miro.shah.coach.ReportCandidate
import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.config.Provider
import io.miro.shah.core.coach.ports.OpeningResult
import io.miro.shah.core.coach.ports.OpeningStatsProvider
import io.miro.shah.core.coach.trust.DataSharing
import io.miro.shah.core.coach.trust.InMemoryTrustStore
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.MoveEntity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class TrustSettingsTest {
    @Test fun endpointIsStoredOnlyWhenValid_andRoundTrips() {
        val backend = MapPrefsBackend()
        val store = CoachSettingsStore(backend)
        store.update { it.copy(provider = Provider.OPENAI, baseUrl = " https://proxy.example.org/v1 ") }
        assertEquals("https://proxy.example.org/v1/", store.current.baseUrl)
        store.update { it.copy(baseUrl = "http://proxy.example.org") }       // plain http to another host: dropped
        assertNull(store.current.baseUrl)
        store.update { it.copy(baseUrl = "https://user:pw@proxy.example.org/") } // credentials in the URL: dropped
        assertNull(store.current.baseUrl)
        store.update { it.copy(baseUrl = "http://localhost:11434") }
        assertEquals("http://localhost:11434/", store.current.baseUrl)
        assertEquals(store.current, CoachSettingsStore(backend).current)
    }

    @Test fun consentLimitsAndAutoReportSurviveRestart_andDefaultToNothingShared() {
        val backend = MapPrefsBackend()
        assertEquals(DataSharing(), CoachSettingsStore(backend).current.sharing)
        assertFalse(CoachSettingsStore(backend).current.autoReport)
        val store = CoachSettingsStore(backend)
        store.update { it.copy(provider = Provider.ANTHROPIC, sharing = it.sharing.allow(Provider.ANTHROPIC, true).copy(gameHistory = true),
            limits = it.limits.copy(dailyQuestions = 10, dailyUsd = 0.25, paused = true), autoReport = true) }
        val again = CoachSettingsStore(backend).current
        assertTrue(again.sharing.allows(Provider.ANTHROPIC)); assertTrue(again.sharing.gameHistory); assertFalse(again.sharing.profile)
        assertEquals(10, again.limits.dailyQuestions); assertEquals(0.25, again.limits.dailyUsd, 0.0); assertTrue(again.limits.paused)
        assertTrue(again.autoReport)
    }

    @Test fun sourcePauseFlagsAndSoundsDefault() {
        val backend = MapPrefsBackend()
        val store = SettingsStore(backend)
        assertTrue(store.current.sounds); assertFalse(store.current.chessComPaused); assertFalse(store.current.lichessPaused)
        store.update { it.copy(chessComPaused = true, lichessPaused = true, sounds = false) }
        val again = SettingsStore(backend).current
        assertTrue(again.chessComPaused); assertTrue(again.lichessPaused); assertFalse(again.sounds)
    }

    @Test fun holdReasons_explainWhyNothingHappens() {
        val allow = DataSharing(listOf(Provider.ANTHROPIC))
        assertEquals(emptyList<SourceHold>(), SourceHold.compute(AppPrefs(), CoachSettings(), "fixture"))
        assertEquals(listOf(SourceHold.NO_CHESSCOM_ACCOUNT), SourceHold.compute(AppPrefs(), CoachSettings(), null))
        assertEquals(listOf(SourceHold.CHESSCOM_PAUSED, SourceHold.BACKGROUND_ANALYSIS_OFF, SourceHold.LICHESS_PAUSED),
            SourceHold.compute(AppPrefs(chessComPaused = true, backgroundAnalysis = false, lichessPaused = true), CoachSettings(), null))
        assertEquals(listOf(SourceHold.AI_NOT_ALLOWED),
            SourceHold.compute(AppPrefs(), CoachSettings(provider = Provider.ANTHROPIC), "fixture"))
        assertEquals(listOf(SourceHold.AI_GAMES_NOT_SHARED),
            SourceHold.compute(AppPrefs(), CoachSettings(provider = Provider.ANTHROPIC, sharing = allow), "fixture"))
        assertEquals(emptyList<SourceHold>(), SourceHold.compute(AppPrefs(),
            CoachSettings(provider = Provider.ANTHROPIC, sharing = allow.copy(gameHistory = true)), "fixture"))
    }

    @Test fun pausedExplorerSendsNothing_andOwnNamesComeFromTheLinkedAccount() = runTest {
        var asked = 0
        val inner = OpeningStatsProvider { _, _ -> asked++; error("must not be called while paused") }
        var paused = true
        val ports = CoachWiring.ports(CoachWiring.Inputs(
            engine = null,
            games = object : GameStore {
                override suspend fun games() = emptyList<GameEntity>()
                override suspend fun game(key: String): GameEntity? = null
                override suspend fun shahMoves(key: String) = emptyList<MoveEntity>()
            },
            summary = { null }, rapidRating = { null }, puzzles = { _, _, _, _ -> emptyList() },
            openings = inner, username = { "fixture_user" }, dailyGames = { null }, explorerPaused = { paused },
        ))
        val result = requireNotNull(ports.openings).stats("8/8/8/8/8/8/4k3/6K1 w - - 0 1", 1000)
        assertTrue(result is OpeningResult.Unavailable)
        assertEquals(0, asked)
        assertEquals(listOf("fixture_user"), ports.ownNames())
        paused = false
        assertTrue(runCatching { requireNotNull(ports.openings).stats("x", null) }.isFailure) // reaches the inner provider
        assertEquals(1, asked)
    }

    @Test fun autoReportPlanner_onlyNewAnalyses_limitedPerDay_andRemembersAttempts() {
        val c = listOf(ReportCandidate("old", 1_000), ReportCandidate("a", 5_000), ReportCandidate("b", 6_000))
        assertNull("switched off (since = 0)", AutoReportPlanner.pick(c, emptySet(), 0, 0))
        assertEquals("a", AutoReportPlanner.pick(c, emptySet(), 2_000, 0)?.gameKey)   // not "old": analysed before switch-on
        assertEquals("b", AutoReportPlanner.pick(c, setOf("a"), 2_000, 0)?.gameKey)
        assertNull(AutoReportPlanner.pick(c, setOf("a", "b"), 2_000, 0))
        assertNull("daily cap", AutoReportPlanner.pick(c, emptySet(), 2_000, AutoReportPlanner.MAX_PER_DAY))

        val trust = InMemoryTrustStore()
        val store = AutoReportStore(trust, clock = { 10_000L })
        store.since = 2_000; store.markAttempted("a")
        store.add(AutoReport("a", 10_000L, "Report A"))
        store.add(AutoReport("a", 10_000L, "Report A v2"))
        val again = AutoReportStore(trust, clock = { 10_000L })
        assertEquals(2_000L, again.since); assertEquals(setOf("a"), again.attempted)
        assertEquals(listOf("Report A v2"), again.reports.value.map { it.text })
        assertEquals(1, again.reportsToday(java.time.ZoneOffset.UTC))
    }
}

package io.miro.shah.coach

import io.miro.shah.core.coach.agent.LiveGameGuard
import io.miro.shah.core.data.db.GameEntity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class CoachWiringTest {
    @Test fun wiringUsesProfileAndLiveGamePorts() = runTest {
        val fen = "8/8/8/8/8/8/4k3/6K1 w - - 0 1"
        val ports = CoachWiring.ports(CoachWiring.Inputs(
            engine = null,
            games = object : GameStore {
                override suspend fun games() = emptyList<GameEntity>()
                override suspend fun game(key: String): GameEntity? = null
                override suspend fun shahMoves(key: String) = emptyList<io.miro.shah.core.data.db.MoveEntity>()
            },
            summary = { null },
            rapidRating = { 900 },
            puzzles = { _, _, _, _ -> emptyList() },
            openings = null,
            username = { "fixture" },
            dailyGames = { username ->
                assertEquals("fixture", username)
                listOf(ChessComLiveGameCheck.OngoingGame("https://www.chess.com/game/daily/123", fen))
            },
        ))
        assertEquals(900, ports.profile?.profile()?.chessComRapid)
        assertTrue(requireNotNull(ports.games).recent(10).isEmpty())
        assertTrue(requireNotNull(ports.puzzles).find("fork", 900, 3).isEmpty())
        val guard = requireNotNull(ports.liveGame)
        assertTrue(guard.isLive(fen.replace("0 1", "1 2"), null))
        assertTrue(guard.isLive(null, "https://www.chess.com/game/daily/123"))
        assertFalse(guard.isLive(null, "https://www.chess.com/game/daily/456"))
    }

    @Test fun trustedStoredGameAndTextGuard() = runTest {
        val check = ChessComLiveGameCheck({ "fixture" }, { it == "stored" }, { error("stored game should short-circuit") })
        assertFalse(check.isLive(null, "stored"))
        assertFalse(check.isLive(null, null))
        assertTrue(LiveGameGuard.mentionsLiveGame("I’m playing right now."))
        assertTrue(LiveGameGuard.mentionsLiveGame("أنا ألعبُ الآن"))
        assertTrue(LiveGameGuard.mentionsLiveGame("دا العب هسه"))
        assertFalse(LiveGameGuard.mentionsLiveGame("Review my finished game"))
    }
}

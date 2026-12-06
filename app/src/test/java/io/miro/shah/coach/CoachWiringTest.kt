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

    @Test fun coachSeesOnlyStudiedGames() = runTest {
        val pgn = io.miro.shah.core.chess.Pgn.write(io.miro.shah.core.chess.Game.fromUci(listOf("e2e4", "e7e5"), result = io.miro.shah.core.chess.GameResult.WHITE_WINS))
        fun game(key: String, origin: String, black: String = "Rival", human: Boolean? = null, declared: String? = null, timeClass: String? = "rapid") =
            GameEntity(key = key, origin = origin, white = "fixture", black = black, myColor = "white", result = "1-0", pgn = pgn,
                timeClass = timeClass, human = human, declaredSource = declared, endTimeMs = 1_000, createdAt = 0, updatedAt = 0)
        val all = listOf(
            game("synced", io.miro.shah.core.data.db.GameOrigin.CHESSCOM_SYNC, human = true),
            game("bot", io.miro.shah.core.data.db.GameOrigin.CHESSCOM_SYNC, black = "SomeoneElse-BOT"),
            game("practice", io.miro.shah.core.data.db.GameOrigin.SHAH_PLAY, black = "Engine L4", human = false),
            game("legacy-practice", io.miro.shah.core.data.db.GameOrigin.SHAH_PLAY, black = "Engine L4"),
            game("example", io.miro.shah.core.data.db.GameOrigin.EXAMPLE, human = true),
            game("own-file", io.miro.shah.core.data.db.GameOrigin.PGN_FILE, human = true, declared = io.miro.shah.core.data.library.DeclaredSource.OWN),
            game("published-file", io.miro.shah.core.data.db.GameOrigin.PGN_FILE, human = true, declared = io.miro.shah.core.data.library.DeclaredSource.PUBLISHED),
            game("bullet", io.miro.shah.core.data.db.GameOrigin.CHESSCOM_SYNC, human = true, timeClass = "bullet"),
        )
        val store = object : GameStore {
            override suspend fun games() = all
            override suspend fun game(key: String) = all.firstOrNull { it.key == key }
            override suspend fun shahMoves(key: String) = emptyList<io.miro.shah.core.data.db.MoveEntity>()
        }
        fun ports(classes: Set<String>) = CoachWiring.ports(CoachWiring.Inputs(
            engine = null, games = store, summary = { null }, rapidRating = { null }, puzzles = { _, _, _, _ -> emptyList() },
            openings = null, username = { "fixture" }, dailyGames = { null },
            studyFilter = { io.miro.shah.core.data.library.StudyFilter(classes) },
        ))
        val every = ports(io.miro.shah.core.data.library.TimeClasses.all.toSet())
        val repo = requireNotNull(every.games)
        assertEquals(setOf("synced", "own-file", "bullet"), repo.recent(50).map { it.id }.toSet())
        for (hidden in listOf("bot", "practice", "legacy-practice", "example", "published-file")) assertNull(hidden, repo.game(hidden))
        assertNotNull(repo.game("synced"))
        // The Today/Me rule includes the user's time-class choice (D4): bullet switched off => the coach cannot see it.
        val rapidOnly = requireNotNull(ports(setOf("rapid")).games)
        assertEquals(setOf("synced", "own-file"), rapidOnly.recent(50).map { it.id }.toSet())
        assertNull(rapidOnly.game("bullet"))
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

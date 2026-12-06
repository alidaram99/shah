package io.miro.shah.core.data.library

import io.miro.shah.core.chess.Pgn
import io.miro.shah.core.data.Outcomes
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.GameOrigin
import io.miro.shah.core.data.db.ShahDatabase

/**
 * C16: a short, complete example so a new user without games can open a full review. It is the historical
 * "Legal's mate" (Paris, 1750, public domain): Black pins the knight, grabs the queen with 5...Bxd1?? and is mated
 * on move 7 — a clear "defend f7" lesson. The user plays Black in the example. The review's evaluations are
 * computed by Shah's engine on the phone when the example is opened (nothing is pre-written), and the game never
 * counts in statistics, Today or the background queue ([StudyFilter]).
 */
object ExampleGame {
    const val KEY = "example:legal-1750"

    val PGN: String = """
        [Event "Paris"]
        [Site "Paris FRA"]
        [Date "1750.??.??"]
        [Round "?"]
        [White "Legal"]
        [Black "Saint Brie"]
        [Result "1-0"]
        [ECO "C41"]
        [Opening "Philidor Defense"]
        [Termination "checkmate"]

        1. e4 e5 2. Nf3 d6 3. Bc4 Bg4 4. Nc3 g6 5. Nxe5 Bxd1 6. Bxf7+ Ke7 7. Nd5# 1-0
    """.trimIndent()

    fun entity(now: Long): GameEntity {
        val game = Pgn.readGame(PGN)
        return GameEntity(
            key = KEY, origin = GameOrigin.EXAMPLE, pgn = PGN,
            white = game.white, black = game.black, myColor = "black", result = game.result.pgn,
            myOutcome = Outcomes.of(game.result.pgn, "black"), termination = "checkmate",
            plies = game.plyCount, openingName = game.tag("Opening"), eco = game.tag("ECO"),
            createdAt = now, updatedAt = now, human = true,
        )
    }

    /** Adds the example once (idempotent) and returns its key. */
    suspend fun ensure(db: ShahDatabase, now: Long = System.currentTimeMillis()): String {
        if (db.games().get(KEY) == null) db.games().insert(entity(now))
        return KEY
    }
}

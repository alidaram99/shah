package io.miro.shah.core.coach

import io.miro.shah.core.analysis.EngineEval
import io.miro.shah.core.analysis.GameAnalyzer
import io.miro.shah.core.analysis.PvLine
import io.miro.shah.core.analysis.Score
import io.miro.shah.core.analysis.Theme
import io.miro.shah.core.chess.Game
import io.miro.shah.core.chess.GameResult
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.ports.CoachPorts
import io.miro.shah.core.coach.ports.GameRef
import io.miro.shah.core.coach.ports.GameRepository
import io.miro.shah.core.coach.ports.OpeningMoveStat
import io.miro.shah.core.coach.ports.OpeningResult
import io.miro.shah.core.coach.ports.OpeningSource
import io.miro.shah.core.coach.ports.OpeningStats
import io.miro.shah.core.coach.ports.OpeningStatsProvider
import io.miro.shah.core.coach.ports.PlayerProfile
import io.miro.shah.core.coach.ports.PlayerProfileProvider
import io.miro.shah.core.coach.ports.PuzzleFinder
import io.miro.shah.core.coach.ports.PuzzleRef
import io.miro.shah.core.coach.ports.StoredGame
import io.miro.shah.core.coach.ports.ThemeCount

/** Test data. Players are invented; engine numbers are hand-written stand-ins shaped like Stockfish output. */
object Fixtures {
    val AFTER_NF3: Position = Position.START.playSan("e4").playSan("e5").playSan("Nf3")
    val AFTER_QH4: Position = AFTER_NF3.playSan("Qh4")

    /** 1. e4 e5 2. Nf3 Qh4?? 3. Nxh4 — the student (Black) leaves the queen en prise. */
    val qh4Game: Game = Game.fromSan(listOf("e4", "e5", "Nf3", "Qh4", "Nxh4"), result = GameResult.WHITE_WINS)

    private fun eval(pos: Position, cp: Int, uci: String) = EngineEval(pos.fen, listOf(PvLine(1, Score.Cp(cp), listOf(uci), 18)))

    /** Engine answers for the positions of [qh4Game] (and for the coach's own engine calls). */
    val engineAnswers: Map<String, (Position) -> EngineEval> = mapOf(
        AFTER_NF3.fen to { p -> EngineEval(p.fen, listOf(PvLine(1, Score.Cp(34), listOf("b8c6", "f1b5", "a7a6"), 18), PvLine(2, Score.Cp(45), listOf("g8f6", "f3e5"), 18))) },
        AFTER_QH4.fen to { p -> eval(p, 905, "f3h4") },
    )

    val qh4Analysis = GameAnalyzer.analyze(qh4Game, qh4Game.positions().map { p ->
        engineAnswers[p.fen]?.invoke(p) ?: eval(p, 30, p.legalMoves().first().uci)
    })

    val qh4Ref = GameRef("g1", "Opponent_A", "ShahTester", Side.BLACK, "1-0", "2026-11-30", "600+0", 712, 690,
        "King's Pawn", userAccuracy = qh4Analysis.accuracy[Side.BLACK], analysed = true)

    val profile = PlayerProfile(
        name = "Ali", chessComRapid = 690, lichessEquivalent = 1050, gamesAnalysed = 20, wins = 8, losses = 11, draws = 1,
        averageAccuracy = 71.4, themes = listOf(ThemeCount(Theme.HANGING_PIECE, 6, 5), ThemeCount(Theme.MISSED_THREAT, 4, 3)),
    )

    class Games(private val stored: List<StoredGame>) : GameRepository {
        override suspend fun recent(limit: Int) = stored.map { it.ref }.take(limit)
        override suspend fun game(id: String) = stored.firstOrNull { it.ref.id == id }
    }

    class Puzzles : PuzzleFinder {
        val asked = ArrayList<Triple<String, Int, Int>>()
        override suspend fun find(theme: String, rating: Int, count: Int): List<PuzzleRef> {
            asked += Triple(theme, rating, count)
            return List(count) { PuzzleRef("pz$it", AFTER_NF3.fen, rating + it * 10, listOf(theme), listOf("b8c6")) }
        }
    }

    class Openings : OpeningStatsProvider {
        val asked = ArrayList<Pair<String, Int?>>()
        override suspend fun stats(fen: String, lichessRating: Int?): OpeningResult {
            asked += fen to lichessRating
            return OpeningResult.Ok(OpeningStats(OpeningSource.LICHESS_PLAYERS, "1000-1399", 1000, "King's Pawn Game", listOf(
                OpeningMoveStat("b8c6", "Nc6", 600, 60.0, 48.5, 4.0, 47.5),
                OpeningMoveStat("e1e2", "Ke2", 10, 1.0, 50.0, 0.0, 50.0), // illegal here: must be dropped
                OpeningMoveStat("d7d6", "d6", 390, 39.0, 52.1, 3.3, 44.6),
            )))
        }
    }

    fun ports(engine: FakeEngine? = FakeEngine(engineAnswers), puzzles: Puzzles = Puzzles(), openings: Openings = Openings()) = CoachPorts(
        engine = engine,
        games = Games(listOf(StoredGame(qh4Ref, qh4Game, qh4Analysis))),
        profile = PlayerProfileProvider { profile },
        openings = openings,
        puzzles = puzzles,
    )
}

package io.miro.shah.feature.play

import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.engine.SearchLimit
import io.miro.shah.core.engine.Strength
import kotlin.random.Random

enum class BotStyle {
    BEGINNER,
    CASUAL,
    CLUB,
    TACTICAL,
    POSITIONAL,
    ENDGAME,
    MASTER,
}

/**
 * Curated UCI opening book (4?11 plies from [Position.START_FEN]) per colour so each bot persona
 * plays genuine style-consistent openings before handing over to Stockfish.
 */
data class BotOpeningBook(
    val whiteLines: List<List<String>>,
    val blackLines: List<List<String>>,
) {
    val allLines: List<List<String>> get() = whiteLines + blackLines

    /**
     * Picks a legal opening-book reply for [side] at [uciPath] (starting from [Position.START_FEN]).
     * Returns null once the game leaves the persona's book so the caller falls back to Stockfish.
     */
    fun pickMove(
        side: Side,
        uciPath: List<String>,
        position: Position,
        random: Random = Random.Default,
    ): String? {
        val lines = if (side == Side.WHITE) whiteLines else blackLines
        val candidates = lines.mapNotNull { line ->
            if (line.size > uciPath.size && uciPath.indices.all { line[it] == uciPath[it] }) {
                line[uciPath.size].takeIf { Move.parse(it)?.let(position::isLegal) == true }
            } else {
                null
            }
        }
        if (candidates.isEmpty()) return null
        return candidates[random.nextInt(candidates.size)]
    }
}

private fun bookLine(moves: String): List<String> =
    moves.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }

data class BotPersona(
    val id: String,
    val pgnName: String,
    val rating: Int,
    val level: Int,
    val style: BotStyle,
    val strength: Strength,
    val searchLimit: SearchLimit,
    val openingBook: BotOpeningBook,
)

object BotCatalog {
    val all: List<BotPersona> = listOf(
        BotPersona(
            id = "layla",
            pgnName = "Layla",
            rating = 450,
            level = 1,
            style = BotStyle.BEGINNER,
            strength = Strength.Skill(0),
            searchLimit = SearchLimit.MoveTime(200),
            openingBook = BotOpeningBook(
                // Simple classical development (Italian Giuoco Pianissimo, Four Knights, simple Colle).
                whiteLines = listOf(
                    bookLine("e2e4 e7e5 g1f3 b8c6 f1c4 f8c5 d2d3 g8f6"),
                    bookLine("e2e4 e7e5 g1f3 b8c6 b1c3 g8f6 f1c4 f8c5"),
                    bookLine("e2e4 c7c5 g1f3 d7d6 f1c4 g8f6 d2d3"),
                    bookLine("d2d4 d7d5 g1f3 g8f6 e2e3 e7e6 f1d3"),
                ),
                blackLines = listOf(
                    bookLine("e2e4 e7e5 g1f3 b8c6 f1c4 f8c5 b1c3 g8f6"),
                    bookLine("e2e4 e7e5 g1f3 b8c6 b1c3 g8f6 d2d4 e5d4"),
                    bookLine("d2d4 d7d5 c2c4 e7e6 b1c3 g8f6 g1f3 f8e7"),
                    bookLine("d2d4 d7d5 g1f3 g8f6 c1f4 e7e6 e2e3 f8d6"),
                ),
            ),
        ),
        BotPersona(
            id = "tareq",
            pgnName = "Tariq",
            rating = 700,
            level = 2,
            style = BotStyle.CASUAL,
            strength = Strength.Skill(2),
            searchLimit = SearchLimit.MoveTime(250),
            openingBook = BotOpeningBook(
                // Fast development, open diagonals, gambits (Evans, Scotch Gambit, Bishop's Opening).
                whiteLines = listOf(
                    bookLine("e2e4 e7e5 g1f3 b8c6 f1c4 f8c5 b2b4 c5b4 c2c3"),
                    bookLine("e2e4 e7e5 g1f3 b8c6 d2d4 e5d4 f1c4 f8c5 c2c3"),
                    bookLine("e2e4 e7e5 f1c4 g8f6 d2d3 f8c5 g1f3 b8c6"),
                    bookLine("e2e4 c7c5 f1c4 b8c6 g1f3 e7e6 d2d4 c5d4"),
                    bookLine("e2e4 e7e6 d2d4 d7d5 b1c3 g8f6 c1g5 f8e7"),
                ),
                blackLines = listOf(
                    bookLine("e2e4 e7e5 g1f3 b8c6 f1c4 g8f6 d2d3 f8c5"),
                    bookLine("e2e4 e7e5 g1f3 b8c6 f1b5 f8c5 c2c3 g8f6"),
                    bookLine("d2d4 d7d5 c2c4 e7e5 d4e5 d5d4 g1f3 b8c6"),
                    bookLine("d2d4 g8f6 c2c4 e7e6 b1c3 f8b4 d1c2 c7c5"),
                ),
            ),
        ),
        BotPersona(
            id = "reem",
            pgnName = "Reem",
            rating = 950,
            level = 4,
            style = BotStyle.CLUB,
            strength = Strength.Skill(4),
            searchLimit = SearchLimit.MoveTime(300),
            openingBook = BotOpeningBook(
                // Balanced club repertoire (Italian c3, Open Sicilian, Queen's Gambit, Tarrasch French).
                whiteLines = listOf(
                    bookLine("e2e4 e7e5 g1f3 b8c6 f1c4 f8c5 c2c3 g8f6 d2d3"),
                    bookLine("e2e4 c7c5 g1f3 b8c6 d2d4 c5d4 f3d4 g8f6 b1c3"),
                    bookLine("d2d4 d7d5 c2c4 e7e6 b1c3 g8f6 c1g5 f8e7"),
                    bookLine("e2e4 e7e6 d2d4 d7d5 b1d2 g8f6 e4e5 f6d7"),
                ),
                blackLines = listOf(
                    bookLine("e2e4 e7e5 g1f3 b8c6 f1c4 f8c5 c2c3 g8f6"),
                    bookLine("e2e4 c7c6 d2d4 d7d5 b1c3 d5e4 c3e4 c8f5"),
                    bookLine("d2d4 d7d5 c2c4 e7e6 b1c3 g8f6 c1g5 f8e7"),
                    bookLine("c2c4 e7e5 b1c3 g8f6 g1f3 b8c6 g2g3 f8b4"),
                ),
            ),
        ),
        BotPersona(
            id = "zaid",
            pgnName = "Zaid",
            rating = 1200,
            level = 5,
            style = BotStyle.TACTICAL,
            strength = Strength.Skill(7),
            searchLimit = SearchLimit.MoveTime(350),
            openingBook = BotOpeningBook(
                // Sharp tactical attacks & gambits (King's Gambit, Fried Liver, Smith-Morra, Steinitz French).
                whiteLines = listOf(
                    bookLine("e2e4 e7e5 f2f4 e5f4 g1f3 g7g5 f1c4 f8g7"),
                    bookLine("e2e4 e7e5 g1f3 b8c6 f1c4 g8f6 f3g5 d7d5 e4d5"),
                    bookLine("e2e4 c7c5 d2d4 c5d4 c2c3 d4c3 b1c3 b8c6"),
                    bookLine("e2e4 e7e6 d2d4 d7d5 b1c3 g8f6 e4e5 f6d7 f2f4"),
                ),
                // Sharp counter-attacks (Sicilian Dragon, Sicilian Sveshnikov, King's Indian Defense).
                blackLines = listOf(
                    bookLine("e2e4 c7c5 g1f3 d7d6 d2d4 c5d4 f3d4 g8f6 b1c3 g7g6"),
                    bookLine("e2e4 c7c5 g1f3 b8c6 d2d4 c5d4 f3d4 g8f6 b1c3 e7e5"),
                    bookLine("d2d4 g8f6 c2c4 g7g6 b1c3 f8g7 e2e4 d7d6 g1f3 e8g8"),
                    bookLine("c2c4 c7c5 b1c3 b8c6 g2g3 g7g6 f1g2 f8g7"),
                ),
            ),
        ),
        BotPersona(
            id = "salma",
            pgnName = "Salma",
            rating = 1500,
            level = 6,
            style = BotStyle.POSITIONAL,
            strength = Strength.Elo(1500),
            searchLimit = SearchLimit.MoveTime(400),
            openingBook = BotOpeningBook(
                // Patient structural squeezes (Queen's Gambit Carlsbad, Catalan, English, London).
                whiteLines = listOf(
                    bookLine("d2d4 d7d5 c2c4 e7e6 b1c3 g8f6 c4d5 e6d5 c1g5"),
                    bookLine("d2d4 g8f6 c2c4 e7e6 g2g3 d7d5 f1g2 f8e7 g1f3"),
                    bookLine("c2c4 e7e5 b1c3 g8f6 g2g3 d7d5 c4d5 f6d5 f1g2"),
                    bookLine("d2d4 d7d5 c1f4 g8f6 e2e3 e7e6 g1f3 c7c5 c2c3"),
                ),
                // Solid positional defenses (Caro-Kann, Queen's Gambit Declined, Nimzo-Indian).
                blackLines = listOf(
                    bookLine("e2e4 c7c6 d2d4 d7d5 e4e5 c8f5 g1f3 e7e6 f1e2"),
                    bookLine("e2e4 c7c6 d2d4 d7d5 b1c3 d5e4 c3e4 c8f5 e4g3 f5g6"),
                    bookLine("d2d4 d7d5 c2c4 e7e6 b1c3 g8f6 g1f3 f8e7 c1f4"),
                    bookLine("d2d4 g8f6 c2c4 e7e6 b1c3 f8b4 e2e3 e8g8 f1d3"),
                    bookLine("c2c4 c7c6 g1f3 d7d5 e2e3 g8f6 b1c3 e7e6"),
                ),
            ),
        ),
        BotPersona(
            id = "omar",
            pgnName = "Omar",
            rating = 1800,
            level = 8,
            style = BotStyle.ENDGAME,
            strength = Strength.Elo(1800),
            searchLimit = SearchLimit.MoveTime(450),
            openingBook = BotOpeningBook(
                // Clean technical trading lines (Exchange Ruy Lopez, Exchange French, Exchange Slav, Alapin).
                whiteLines = listOf(
                    bookLine("e2e4 e7e5 g1f3 b8c6 f1b5 a7a6 b5c6 d7c6 e1g1"),
                    bookLine("e2e4 e7e6 d2d4 d7d5 e4d5 e6d5 g1f3 g8f6 f1d3"),
                    bookLine("d2d4 d7d5 c2c4 c7c6 c4d5 c6d5 b1c3 g8f6 c1f4"),
                    bookLine("e2e4 c7c5 c2c3 g8f6 e4e5 f6d5 d2d4 c5d4 g1f3"),
                ),
                // Endgame-oriented defenses (Berlin, Petroff, Classical Slav).
                blackLines = listOf(
                    bookLine("e2e4 e7e5 g1f3 b8c6 f1b5 g8f6 e1g1 f6e4 d2d4"),
                    bookLine("e2e4 e7e5 g1f3 g8f6 f3e5 d7d6 e5f3 f6e4 d2d4"),
                    bookLine("d2d4 d7d5 c2c4 c7c6 g1f3 g8f6 b1c3 d5c4 a2a4"),
                    bookLine("c2c4 g8f6 b1c3 e7e6 g1f3 d7d5 d2d4 f8e7"),
                ),
            ),
        ),
        BotPersona(
            id = "harith",
            pgnName = "Harith",
            rating = 2200,
            level = 9,
            style = BotStyle.MASTER,
            strength = Strength.Elo(2200),
            searchLimit = SearchLimit.MoveTime(550),
            openingBook = BotOpeningBook(
                // Principled grandmaster mainlines (Ruy Lopez, Open Sicilian English Attack, Nimzo 4.Qc2, QGD).
                whiteLines = listOf(
                    bookLine("e2e4 e7e5 g1f3 b8c6 f1b5 a7a6 b5a4 g8f6 e1g1 f8e7"),
                    bookLine("e2e4 c7c5 g1f3 d7d6 d2d4 c5d4 f3d4 g8f6 b1c3 a7a6 c1e3"),
                    bookLine("d2d4 g8f6 c2c4 e7e6 b1c3 f8b4 d1c2 e8g8 a2a3"),
                    bookLine("d2d4 d7d5 c2c4 e7e6 b1c3 g8f6 c4d5 e6d5 c1g5 f8e7"),
                ),
                // Deep mainline defenses (Sicilian Najdorf, Gr?nfeld, Ragozin, Reversed Open Sicilian).
                blackLines = listOf(
                    bookLine("e2e4 c7c5 g1f3 d7d6 d2d4 c5d4 f3d4 g8f6 b1c3 a7a6"),
                    bookLine("d2d4 g8f6 c2c4 g7g6 b1c3 d7d5 c4d5 f6d5 e2e4"),
                    bookLine("d2d4 d7d5 c2c4 e7e6 b1c3 g8f6 g1f3 f8b4"),
                    bookLine("c2c4 e7e5 b1c3 g8f6 g1f3 b8c6 g2g3 d7d5 c4d5 f6d5"),
                ),
            ),
        ),
    )

    val DEFAULT: BotPersona = all.first { it.id == "reem" }

    fun byId(id: String): BotPersona? = all.firstOrNull { it.id == id }

    fun byPgnName(name: String?): BotPersona? {
        val trimmed = name?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return all.firstOrNull { it.pgnName.equals(trimmed, ignoreCase = true) }
    }

    fun forLevel(level: Int): BotPersona? = all.firstOrNull { it.level == level }
}

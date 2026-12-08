package io.miro.shah.feature.play

import io.miro.shah.core.engine.SearchLimit
import io.miro.shah.core.engine.Strength

enum class BotStyle {
    BEGINNER,
    CASUAL,
    CLUB,
    TACTICAL,
    POSITIONAL,
    ENDGAME,
    MASTER,
}

data class BotPersona(
    val id: String,
    val pgnName: String,
    val rating: Int,
    val level: Int,
    val style: BotStyle,
    val strength: Strength,
    val searchLimit: SearchLimit,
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
        ),
        BotPersona(
            id = "tareq",
            pgnName = "Tariq",
            rating = 700,
            level = 2,
            style = BotStyle.CASUAL,
            strength = Strength.Skill(2),
            searchLimit = SearchLimit.MoveTime(250),
        ),
        BotPersona(
            id = "reem",
            pgnName = "Reem",
            rating = 950,
            level = 4,
            style = BotStyle.CLUB,
            strength = Strength.Skill(4),
            searchLimit = SearchLimit.MoveTime(300),
        ),
        BotPersona(
            id = "zaid",
            pgnName = "Zaid",
            rating = 1200,
            level = 5,
            style = BotStyle.TACTICAL,
            strength = Strength.Skill(7),
            searchLimit = SearchLimit.MoveTime(350),
        ),
        BotPersona(
            id = "salma",
            pgnName = "Salma",
            rating = 1500,
            level = 6,
            style = BotStyle.POSITIONAL,
            strength = Strength.Elo(1500),
            searchLimit = SearchLimit.MoveTime(400),
        ),
        BotPersona(
            id = "omar",
            pgnName = "Omar",
            rating = 1800,
            level = 8,
            style = BotStyle.ENDGAME,
            strength = Strength.Elo(1800),
            searchLimit = SearchLimit.MoveTime(450),
        ),
        BotPersona(
            id = "harith",
            pgnName = "Harith",
            rating = 2200,
            level = 9,
            style = BotStyle.MASTER,
            strength = Strength.Elo(2200),
            searchLimit = SearchLimit.MoveTime(550),
        ),
    )

    val DEFAULT: BotPersona = all.first { it.id == "reem" }

    fun byId(id: String): BotPersona? = all.firstOrNull { it.id == id }

    fun forLevel(level: Int): BotPersona? = all.firstOrNull { it.level == level }
}
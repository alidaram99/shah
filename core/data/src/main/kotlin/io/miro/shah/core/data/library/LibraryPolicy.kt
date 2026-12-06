package io.miro.shah.core.data.library

import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.GameOrigin

/** Where the user said imported games come from (F18). Asked once per import, stored on every game. */
object DeclaredSource {
    /** The user's own games: analysed in the background and counted in the profile. */
    const val OWN = "own"
    /** Published games (books, tournaments, masters): analysable on request, never counted in the profile. */
    const val PUBLISHED = "published"
    /** Someone else's games shared with permission (a friend, a coach): like [PUBLISHED]. */
    const val PERMITTED = "permitted"

    val all = listOf(OWN, PUBLISHED, PERMITTED)
}

/**
 * D6: games against computers. Chess.com archives contain no "vs computer" games, but bot accounts, Shah's own
 * practice games and imported files do. A game is a bot game when either player:
 * - has the PGN title `BOT` (Lichess) or a `WhiteType`/`BlackType` of `program` (PGN standard), or
 * - is named like an engine or a bot account (`…-BOT`, `…_bot`, `Computer`, `Stockfish …`, `Engine L4`).
 * Bot games stay in the library and can be reviewed; they are excluded from statistics and from background
 * analysis. Unknown cases count as human (never hide a real game).
 */
object BotDetector {
    // Deliberately narrow: human names such as "Botvinnik", "Talbot", "Maia" or "Leela" must stay human.
    private val botName = Regex("(?i)^(.*[-_ .]bot|bot[-_ .].*|computer\\d*|.*\\bcomputer|engine( l?\\d+)?|stockfish.*|komodo.*|leela ?chess( ?zero)?|lc0.*|maia[-_ ]?\\d{3,4}|fairy-?stockfish.*)$")

    fun isBotName(name: String?): Boolean {
        val n = name?.trim().orEmpty()
        if (n.isEmpty()) return false
        return botName.matches(n)
    }

    /** [tag] looks up a PGN tag (case-insensitive); null for games without tags. */
    fun isBotGame(white: String?, black: String?, tag: (String) -> String? = { null }): Boolean {
        if (isBotName(white) || isBotName(black)) return true
        if (tag("WhiteTitle").equals("BOT", ignoreCase = true) || tag("BlackTitle").equals("BOT", ignoreCase = true)) return true
        if (tag("WhiteType").equals("program", ignoreCase = true) || tag("BlackType").equals("program", ignoreCase = true)) return true
        return false
    }

    /** Only the opponent matters for the owner's games (the owner is a person). */
    fun isBotOpponent(game: GameEntity): Boolean {
        val opponent = when (game.myColor) {
            "white" -> game.black
            "black" -> game.white
            else -> return isBotGame(game.white, game.black)
        }
        return isBotName(opponent)
    }
}

/** Chess.com time classes the user studies (D4). */
object TimeClasses {
    const val BULLET = "bullet"
    const val BLITZ = "blitz"
    const val RAPID = "rapid"
    const val DAILY = "daily"
    val all = listOf(RAPID, BLITZ, BULLET, DAILY)

    fun parse(stored: String?): Set<String> =
        stored?.split(',')?.map { it.trim().lowercase() }?.filter { it in all }?.toSet()?.takeIf { it.isNotEmpty() } ?: all.toSet()

    fun format(classes: Set<String>): String = all.filter { it in classes }.joinToString(",")

    /**
     * Chess.com's classification of a PGN `TimeControl` ("600+5", "180", "1/86400"): estimated duration
     * base + 40 × increment; < 3 min bullet, < 10 min blitz, ≥ 10 min rapid; `1/n` is daily. Null when unknown.
     */
    fun of(timeControl: String?): String? {
        val tc = timeControl?.trim().orEmpty()
        if (tc.isEmpty() || tc == "-" || tc == "?") return null
        if (tc.startsWith("1/")) return DAILY
        val base = tc.substringBefore('+').substringBefore(':').toLongOrNull() ?: return null
        val inc = tc.substringAfter('+', "0").toLongOrNull() ?: 0
        val est = base + 40 * inc
        return when {
            est < 180 -> BULLET
            est < 600 -> BLITZ
            else -> RAPID
        }
    }
}

/**
 * Which games feed the profile, Today and background analysis. Excluded: bot games (D6), the bundled example
 * (C16), imported files the user declared as not their own (F18), and Chess.com games of time classes the user
 * does not study (D4). Excluded games stay in "My games" and can always be reviewed.
 */
data class StudyFilter(val timeClasses: Set<String> = TimeClasses.all.toSet()) {
    fun studied(g: GameEntity): Boolean {
        if (g.origin == GameOrigin.EXAMPLE) return false
        if (!isHuman(g)) return false
        if (g.origin in GameOrigin.PGN_IMPORTS && g.declaredSource != DeclaredSource.OWN) return false
        if (g.origin in GameOrigin.CHESSCOM_ORIGINS && g.timeClass != null && g.timeClass !in timeClasses) return false
        return true
    }

    companion object {
        /** `human` is stored for new rows; older Shah practice games (vs the engine) have none. */
        fun isHuman(g: GameEntity): Boolean = g.human ?: (g.origin != GameOrigin.SHAH_PLAY && !BotDetector.isBotOpponent(g))
    }
}

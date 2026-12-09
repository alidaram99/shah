package io.miro.shah.navigation

import io.miro.shah.core.chess.Notation
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.agent.CoachAttachment
import io.miro.shah.core.data.profile.ErrorType
import io.miro.shah.feature.me.MeGameFilter
import io.miro.shah.feature.puzzles.PuzzleFilter
import io.miro.shah.feature.today.MomentKey
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

internal object ShellRoutes {
    /** Navigation v2 tab roots («المجلس» · العب · (نديم) · تعلّم · افتتاحيات). */
    const val HOME = "majlis"
    const val PLAY_HUB = "play-hub"
    const val LEARN = "learn"
    const val OPENINGS = "openings"
    const val LEARN_OPENINGS = "learn-openings"
    const val NADEEM_COURSES = "nadeem-courses"
    const val NADEEM_HISTORY = "nadeem-courses/history/{number}"
    const val CURRICULUM = "curriculum"
    const val GAME_PRACTICE = "game-practice"
    const val MASTER_GAMES = "master-games"
    const val MASTER_GAME = "master-games/{gameId}"
    fun masterGame(gameId: String) = "master-games/${encode(gameId)}"
    val PREP = pattern("opponent-prep", listOf("opponent"))
    fun prep(opponent: String? = null) = route("opponent-prep", "opponent" to opponent)
    fun nadeemHistory(number: Int) = "nadeem-courses/history/$number"
    /** «راجع مواضعك»: spaced review, continuous (no daily set). */
    const val PRACTICE = "practice"
    /** A course lesson, full screen. */
    const val COURSE_ITEM_ARG = "courseItem"
    val LESSON = pattern("lesson/{lessonId}", listOf(COURSE_ITEM_ARG))
    const val OPENING_LIBRARY = "opening-library"
    const val REPERTOIRE = "repertoire"
    const val REPERTOIRE_LINE_ARG = "line"
    val REPERTOIRE_DRILL = pattern("repertoire-drill", listOf(REPERTOIRE_LINE_ARG))
    fun repertoireDrill(line: String? = null) = route("repertoire-drill", REPERTOIRE_LINE_ARG to line)
    fun lesson(lessonId: String, courseItem: String? = null) =
        route("lesson/${encode(lessonId)}", COURSE_ITEM_ARG to courseItem)
    /** The moment trainer on the selector's next untried moment. */
    const val MOMENTS_NEXT = "moments/next"
    /** «العب من هنا»: an engine game from a position. */
    /** [level] (1–10) is the strength picked on the Play hub; without it the setup starts at its default. */
    val PLAY_FROM = pattern("play-from/{fen}", listOf("level"))
    fun playFrom(fen: String, level: Int? = null) = route("play-from/${encode(fen)}", "level" to level?.toString())
    /** The engine level carried in a route argument, if it is a valid one. */
    fun engineLevel(value: String?): Int? = value?.toIntOrNull()?.takeIf { it in 1..10 }
    const val GAMES = "games"
    const val COACH = "coach"
    const val ME = "me"
    const val REVIEW = "review/{gameId}?ply={ply}"
    /** The game report (Nadeem's summary, graph, the 10-class table, key moments): where a game opens before the review. */
    const val REPORT = "report/{gameId}"
    const val PLAY = "play"
    const val NEMESIS_ARG = "nemesis"
    /** Engine play with an optional Nemesis pattern target (`play?nemesis={nemesis}`). */
    val PLAY_ROUTE = pattern(PLAY, listOf(NEMESIS_ARG))
    fun play(nemesis: String? = null) = route(PLAY, NEMESIS_ARG to nemesis)
    /** An engine game with the strength picked on the Play hub (colour and clock still chosen on the setup screen). */
    const val PLAY_LEVEL = "play-level/{level}"
    fun playLevel(level: Int) = "play-level/$level"
    /** «العب ضد ظلّه»: Shadow Bot game built from a scouted opponent's archive + Lichess band prior + Stockfish. */
    val PLAY_SHADOW = pattern("play-shadow/{opponent}", listOf("side", "rating", "lineUci"))
    fun playShadow(
        opponent: String,
        side: Side? = null,
        rating: Int? = null,
        lineUci: List<String> = emptyList(),
    ) = route(
        "play-shadow/${encode(opponent)}",
        "side" to side?.name,
        "rating" to rating?.toString(),
        "lineUci" to pack(lineUci),
    )
    /** v0.2 "What the coach remembers" (M1) and its pattern detail (M2). */
    const val MEMORY = "memory"
    const val MEMORY_PATTERN = "memory/pattern/{key}"
    fun memoryPattern(key: String) = "memory/pattern/${encode(key)}"
    val MOMENT = pattern("moment/{gameId}/{ply}", listOf(COURSE_ITEM_ARG))
    const val COACH_PUSHED = "coach-chat?prompt={prompt}"
    val coachArgs = listOf("context", "prompt", "gameId", "ply")
    val puzzleArgs = listOf("theme", "minRating", "maxRating", "puzzleIds")
    val gamesArgs = listOf("phase", "pattern", "opening", "color", "timeClass", "errorType")
    val COACH_POSITION = pattern("coach-position/{fen}", coachArgs)
    val POSITION = pattern("position/{fen}", listOf("lineUci"))
    val PUZZLE = pattern("puzzle", puzzleArgs)
    val puzzleSolveArgs = puzzleArgs + listOf("mode", COURSE_ITEM_ARG)
    val PUZZLE_SOLVE = pattern("puzzle-solve", puzzleSolveArgs)
    val FILTERED_GAMES = pattern("games-filtered", gamesArgs)
    /** Library hub ("Add games"), PGN import (mode: `file` opens the picker, `paste`, `shared` = A5) and the C9 board. */
    const val LIBRARY = "library"
    val PGN_IMPORT = pattern("library/import", listOf("mode"))
    const val BOARD = "board/{fen}"

    fun pgnImport(mode: String) = route("library/import", "mode" to mode)

    fun board(fen: String) = "board/${encode(fen)}"

    fun review(gameId: String, ply: Int? = null) =
        route("review/${encode(gameId)}", "ply" to ply?.toString())

    fun report(gameId: String) = "report/${encode(gameId)}"

    /** A game with no move to show opens on its report; a game at a move opens the review there. */
    fun game(gameId: String, ply: Int? = null) = if (ply == null) report(gameId) else review(gameId, ply)

    fun moment(key: MomentKey, courseItem: String? = null) =
        route("moment/${encode(key.gameKey)}/${key.ply}", COURSE_ITEM_ARG to courseItem)

    fun position(fen: String, lineUci: List<String> = emptyList()) =
        route("position/${encode(fen)}", "lineUci" to pack(lineUci))

    fun coach(attachment: CoachAttachment? = null, prompt: String? = null): String {
        val fen = attachment?.fen ?: return route("coach-chat", "prompt" to prompt)
        return route("coach-position/${encode(fen)}", "context" to attachment.label,
            "gameId" to attachment.gameId, "ply" to attachment.ply?.toString(), "prompt" to prompt)
    }

    fun puzzles(theme: String? = null, min: Int? = null, max: Int? = null, ids: List<String> = emptyList()) =
        route("puzzle", "theme" to theme, "minRating" to min?.toString(),
            "maxRating" to max?.toString(), "puzzleIds" to pack(ids))

    fun puzzleSolve(mode: io.miro.shah.feature.puzzles.PuzzleMode, filter: PuzzleFilter?, courseItem: String? = null) =
        route("puzzle-solve", "mode" to mode.name, "theme" to filter?.theme,
            "minRating" to filter?.minRating?.toString(), "maxRating" to filter?.maxRating?.toString(),
            "puzzleIds" to pack(filter?.puzzleIds.orEmpty()), COURSE_ITEM_ARG to courseItem)

    fun games(filter: MeGameFilter) = route("games-filtered", "phase" to filter.phase,
        "pattern" to filter.pattern, "opening" to filter.opening, "color" to filter.color,
        "timeClass" to filter.timeClass, "errorType" to filter.errorType?.name)

    fun gamesFilter(arg: (String) -> String?) = MeGameFilter(arg("phase"), arg("pattern"),
        arg("opening"), arg("color"), arg("timeClass"), ErrorType.entries.firstOrNull { it.name == arg("errorType") })

    fun puzzleFilter(arg: (String) -> String?): PuzzleFilter? {
        val theme = arg("theme")
        val min = arg("minRating")?.toIntOrNull()?.takeIf { it >= 0 }
        val max = arg("maxRating")?.toIntOrNull()?.takeIf { it >= 0 }
        val ids = unpack(arg("puzzleIds"))
        if (theme == null && min == null && max == null && ids.isEmpty()) return null
        val lower = min ?: minOf(400, max ?: 400)
        return PuzzleFilter(theme, lower, (max ?: 1600).coerceAtLeast(lower), ids)
    }

    fun attachment(arg: (String) -> String?) = arg("fen")?.let {
        CoachAttachment(it, arg("gameId"), ply(arg("ply")), arg("context"))
    }

    /**
     * External `shah://coach?fen=…` link parsed directly into a [CoachAttachment] so the shell can open Nadeem's sheet
     * immediately without bouncing through a blank NavHost trampoline route and `popBackStack()` while the sheet opens.
     */
    fun externalCoach(link: String): CoachAttachment? {
        val uri = runCatching { URI(link) }.getOrNull() ?: return null
        if (uri.scheme != "shah" || uri.host != "coach") return null
        val fen = queryArguments(uri.rawQuery)["fen"]?.takeIf { it.length in 1..128 } ?: return null
        return CoachAttachment(fen = fen)
    }

    fun externalRoute(link: String): String? {
        val uri = runCatching { URI(link) }.getOrNull() ?: return null
        if (uri.scheme != "shah") return null
        val query = queryArguments(uri.rawQuery)
        return when (uri.host) {
            "game" -> uri.rawPath.removePrefix("/").takeUnless { '/' in it }?.let(::decode)
                ?.takeIf { it.length in 1..256 }?.let { game(it, ply(query["ply"])) }
            "position", "coach" -> query["fen"]?.takeIf { it.length in 1..128 }?.let {
                if (uri.host == "coach") coach(CoachAttachment(fen = it)) else position(it)
            }
            // «المجلس» (wave 9). shah://session links from v0.2 notifications land on the home: the session is gone.
            "majlis", "session" -> HOME
            "practice" -> PRACTICE
            // A5: a PGN opened or shared from another app waits in IncomingImports; the link only opens the screen.
            "import" -> pgnImport("shared")
            // v0.2: shah://memory, shah://memory/pattern/{code}.
            "memory" -> uri.rawPath.removePrefix("/").removePrefix("pattern/").takeIf { it.isNotEmpty() && uri.rawPath.startsWith("/pattern/") }?.let(::decode)?.let(::memoryPattern) ?: MEMORY
            // R23: shah://master-games and shah://master-games/{id}.
            "master-games" -> {
                val seg = uri.rawPath.orEmpty().removePrefix("/")
                if (seg.isEmpty()) MASTER_GAMES
                else seg.takeUnless { '/' in it }?.let(::decode)?.takeIf { it.length in 1..128 }?.let(::masterGame)
            }
            else -> null
        }
    }

    /**
     * The tab a screen belongs to, for the selected pill in the bottom bar. Me and memory live under their tab; the games
     * list belongs to the hub it was opened from ([previous] = the screen below it: Play, Learn or Openings), else to
     * the home. Everything else is its own tab (or none).
     */
    fun tabOf(destination: String?, previous: String?): String? = when (destination) {
        ME -> HOME
        MEMORY, MASTER_GAMES, MASTER_GAME -> LEARN
        GAMES, FILTERED_GAMES -> previous.takeIf { it == PLAY_HUB || it == LEARN || it == OPENINGS } ?: HOME
        else -> destination
    }

    fun ply(value: String?) = value?.toIntOrNull()?.takeIf { it >= 0 }

    fun unpack(value: String?) = value?.split(',')?.filter(String::isNotEmpty)?.mapNotNull(::decode).orEmpty()

    fun queryArguments(rawQuery: String?) = rawQuery.orEmpty().split('&').mapNotNull { pair ->
        val key = pair.substringBefore('=')
        decodeQueryValue(pair.substringAfter('=', "")).takeIf { key.isNotEmpty() }?.let { key to it }
    }.toMap()

    private fun pack(values: List<String>) = values.takeIf { it.isNotEmpty() }?.joinToString(",", transform = ::encode)

    private fun pattern(path: String, args: List<String>) = path + args.joinToString("&", prefix = "?") { "$it={$it}" }

    private fun route(path: String, vararg args: Pair<String, String?>): String {
        val query = args.mapNotNull { (key, value) -> value?.let { "$key=${encode(it)}" } }
        return if (query.isEmpty()) path else path + query.joinToString("&", prefix = "?")
    }

    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    private fun decode(value: String) = decodeQueryValue(value.replace("+", "%2B"))
    private fun decodeQueryValue(value: String) = runCatching { URLDecoder.decode(value, "UTF-8") }.getOrNull()
}

internal fun positionLine(fen: String, moves: List<String>): List<Position> {
    val start = runCatching { Position.fromFen(fen) }.getOrNull() ?: return emptyList()
    return listOf(start) + Notation.walk(start, moves)
}

package io.miro.shah.core.chess

/** Why a PGN record could not become a [Game]. */
enum class PgnRejectCode {
    MALFORMED,         // not readable as PGN
    UNFINISHED,        // result "*" or missing: possibly a live game; refused unless explicitly allowed
    RESULT_MISMATCH,   // Result tag disagrees with the termination marker
    UNSUPPORTED_VARIANT,
    INVALID_FEN,
    ILLEGAL_MAINLINE,
}

sealed interface PgnBuild {
    data class Ok(val game: Game, val warnings: List<String>) : PgnBuild
    data class Rejected(val code: PgnRejectCode, val detail: String) : PgnBuild
}

/** One record of a multi-game PGN file, read into a [Game] or explained. */
sealed interface PgnReadResult {
    val index: Int
    val raw: String

    data class Ok(override val index: Int, override val raw: String, val game: Game, val warnings: List<String>) : PgnReadResult
    data class Failed(override val index: Int, override val raw: String, val code: PgnRejectCode, val detail: String) : PgnReadResult
}

/** PGN comment commands (`[%clk 0:09:58.5]`) and clock text. */
object PgnCommands {
    private val command = Regex("\\[%([A-Za-z_][A-Za-z0-9_]*)\\s+([^\\]]*)]")
    private val clock = Regex("^(?:(\\d+):)?(\\d{1,2}):(\\d{1,2})(?:\\.(\\d{1,3}))?$")

    /** Splits a comment into its commands and the remaining free text (null when empty). */
    fun split(comment: String): Pair<List<PgnCommand>, String?> {
        val cmds = command.findAll(comment).map { PgnCommand(it.groupValues[1], it.groupValues[2].trim()) }.toList()
        val text = command.replace(comment, " ").replace(Regex("\\s+"), " ").trim()
        return cmds to text.ifEmpty { null }
    }

    /** "0:09:58.5" → 598500 ms; "1:02:03" → 3723000 ms; also "09:58". Null when unreadable. */
    fun parseClock(text: String): Long? {
        val m = clock.matchEntire(text.trim()) ?: return null
        val h = m.groupValues[1].ifEmpty { "0" }.toLong()
        val min = m.groupValues[2].toLong()
        val s = m.groupValues[3].toLong()
        if (min >= 60 || s >= 60) return null
        val fracText = m.groupValues[4]
        val frac = if (fracText.isEmpty()) 0L else fracText.padEnd(3, '0').toLong()
        return ((h * 60 + min) * 60 + s) * 1000 + frac
    }

    /** 598500 → "0:09:58.5"; 598000 → "0:09:58" (Chess.com style). */
    fun formatClock(ms: Long): String {
        require(ms >= 0)
        val totalS = ms / 1000
        val frac = ms % 1000
        val base = "%d:%02d:%02d".format(totalS / 3600, totalS / 60 % 60, totalS % 60)
        return when {
            frac == 0L -> base
            frac % 100 == 0L -> "$base.${frac / 100}"
            else -> "$base.%03d".format(frac)
        }
    }
}

/** Turns a raw PGN record into a validated [Game]. */
object PgnBuilder {
    private val standardVariants = setOf("standard", "chess", "from position")

    fun build(raw: RawPgnGame, allowUnfinished: Boolean = false): PgnBuild {
        val tagResult = raw.tag("Result")?.trim()
        val resultText = tagResult ?: raw.termination
        val result = GameResult.fromPgn(resultText)
        if (!allowUnfinished && (result == null || result == GameResult.UNFINISHED || raw.termination == "*")) {
            return PgnBuild.Rejected(PgnRejectCode.UNFINISHED, resultText.ifEmpty { "missing" })
        }
        if (raw.termination.isNotEmpty() && tagResult != null && raw.termination != tagResult) {
            return PgnBuild.Rejected(PgnRejectCode.RESULT_MISMATCH, "$tagResult / ${raw.termination}")
        }
        val variant = raw.tag("Variant")?.trim().orEmpty().ifEmpty { "Standard" }
        if (variant.lowercase() !in standardVariants) return PgnBuild.Rejected(PgnRejectCode.UNSUPPORTED_VARIANT, variant)
        val start = when (val f = Rules.parseFen(raw.tag("FEN")?.trim()?.takeIf { it.isNotEmpty() } ?: Position.START_FEN)) {
            is FenResult.Ok -> f.position
            is FenResult.Invalid -> return PgnBuild.Rejected(PgnRejectCode.INVALID_FEN, f.reason)
        }
        val warnings = ArrayList<String>()
        var failure: String? = null

        fun line(from: Position, raws: List<RawPgnMove>, path: String, main: Boolean): List<GameMove>? {
            var pos = from
            val out = ArrayList<GameMove>(raws.size)
            for ((i, r) in raws.withIndex()) {
                val parsed = Rules.parseSan(pos, r.san)
                if (parsed !is SanResult.Ok) {
                    val reason = (parsed as SanResult.Illegal).reason
                    if (main) failure = "ply ${i + 1}: '${r.san}' ($reason)"
                    else warnings += "$path, move ${i + 1}: $reason; variation dropped"
                    return null
                }
                val variations = r.variations.mapIndexedNotNull { vi, v -> line(pos, v, "$path/${i + 1}.$vi", false) }
                val commands = ArrayList<PgnCommand>()
                val texts = ArrayList<String>()
                for (c in r.comments) {
                    val (cmds, text) = PgnCommands.split(c)
                    commands += cmds
                    text?.let(texts::add)
                }
                val clk = commands.firstOrNull { it.name == "clk" }?.let { PgnCommands.parseClock(it.value) }
                out += GameMove(
                    uci = parsed.move.uci, san = Rules.san(pos, parsed.move), nags = r.nags.toList(), comments = texts,
                    startingComments = r.startingComments.toList(), clockMs = clk,
                    commands = commands.filterNot { it.name == "clk" && clk != null }, variations = variations,
                )
                pos = Rules.play(pos, parsed.move)
            }
            return out
        }

        val moves = line(start, raw.moves, "variation", true)
            ?: return PgnBuild.Rejected(PgnRejectCode.ILLEGAL_MAINLINE, failure ?: "illegal move")
        return PgnBuild.Ok(Game(raw.tags, start.fen, moves, result ?: GameResult.UNFINISHED, raw.gameComments), warnings)
    }
}

/** Writes PGN export format: Seven Tag Roster first, `%clk` and other commands, NAGs, variations, 80 columns. */
object PgnWriter {
    private val roster = listOf("Event", "Site", "Date", "Round", "White", "Black", "Result")

    fun write(game: Game): String = buildString {
        val tags = LinkedHashMap<String, String>()
        roster.forEach { name -> tags[name] = game.tag(name) ?: "?" }
        tags["Result"] = game.result.pgn
        val reserved = (roster + listOf("SetUp", "FEN")).map { it.lowercase() }.toSet()
        game.tags.filter { it.name.lowercase() !in reserved }.forEach { tags[it.name] = it.value }
        if (game.startFen != Position.START_FEN) {
            tags["SetUp"] = "1"
            tags["FEN"] = game.startFen
        }
        tags.forEach { (k, v) -> append('[').append(k).append(" \"").append(escapeTag(v)).append("\"]\n") }
        append('\n').append(movetext(game)).append("\n\n")
    }

    fun write(games: List<Game>): String = games.joinToString("") { write(it) }

    fun movetext(game: Game): String {
        val tokens = ArrayList<String>()
        game.gameComments.forEach { tokens += comment(it) }

        fun line(from: Position, moves: List<GameMove>, forceFirst: Boolean) {
            var pos = from
            var force = forceFirst
            for (m in moves) {
                m.startingComments.forEach { tokens += comment(it) }
                if (pos.sideToMove == Side.WHITE) tokens += "${pos.fullmoveNumber}."
                else if (force) tokens += "${pos.fullmoveNumber}..."
                tokens += m.san
                m.nags.forEach { tokens += "$$it" }
                val commandText = buildList {
                    m.clockMs?.let { add("[%clk ${PgnCommands.formatClock(it)}]") }
                    m.commands.forEach { add("[%${it.name} ${it.value}]") }
                }.joinToString(" ")
                if (commandText.isNotEmpty() || m.comments.isNotEmpty()) {
                    val first = listOfNotNull(commandText.ifEmpty { null }, m.comments.firstOrNull()).joinToString(" ")
                    tokens += comment(first)
                    m.comments.drop(1).forEach { tokens += comment(it) }
                    force = true
                } else force = false
                for (v in m.variations) {
                    tokens += "("
                    line(pos, v, true)
                    tokens += ")"
                    force = true
                }
                pos = Rules.play(pos, m.move)
            }
        }
        line(game.start, game.moves, true)
        tokens += game.result.pgn
        val out = StringBuilder()
        var col = 0
        var prev: String? = null
        for (t in tokens) {
            val glue = prev == "(" || t == ")"
            val needSpace = col > 0 && !glue
            if (col + (if (needSpace) 1 else 0) + t.length > 80 && col > 0 && !glue) {
                out.append('\n'); col = 0
            } else if (needSpace) {
                out.append(' '); col++
            }
            out.append(t); col += t.length
            prev = t
        }
        return out.toString()
    }

    private fun comment(text: String) = "{" + text.replace('{', '(').replace('}', ')').replace(Regex("\\s+"), " ").trim() + "}"
    private fun escapeTag(v: String) = v.replace("\\", "\\\\").replace("\"", "\\\"")
}

/** Entry point for PGN text: multi-game reading and writing. */
object Pgn {
    /** Reads every record; a broken record is reported and its neighbours are still read. */
    fun read(text: String, allowUnfinished: Boolean = false): List<PgnReadResult> =
        PgnParser.parse(text).map { rec ->
            when (rec) {
                is PgnRecord.Malformed -> PgnReadResult.Failed(rec.index, rec.raw, PgnRejectCode.MALFORMED, rec.reason)
                is PgnRecord.Parsed -> when (val b = PgnBuilder.build(rec.game, allowUnfinished)) {
                    is PgnBuild.Ok -> PgnReadResult.Ok(rec.index, rec.raw, b.game, b.warnings)
                    is PgnBuild.Rejected -> PgnReadResult.Failed(rec.index, rec.raw, b.code, b.detail)
                }
            }
        }

    /** The games that could be read. */
    fun readGames(text: String, allowUnfinished: Boolean = false): List<Game> =
        read(text, allowUnfinished).filterIsInstance<PgnReadResult.Ok>().map { it.game }

    /** Exactly one game; throws [IllegalArgumentException] with the reason otherwise. */
    fun readGame(text: String, allowUnfinished: Boolean = false): Game {
        val all = read(text, allowUnfinished)
        require(all.size == 1) { "Expected one game, found ${all.size}" }
        return when (val r = all.single()) {
            is PgnReadResult.Ok -> r.game
            is PgnReadResult.Failed -> throw IllegalArgumentException("${r.code}: ${r.detail}")
        }
    }

    fun write(game: Game): String = PgnWriter.write(game)
    fun write(games: List<Game>): String = PgnWriter.write(games)
}

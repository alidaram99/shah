package io.miro.shah.core.coach.tools

import io.miro.shah.core.coach.coachmode.MoveContext
import io.miro.shah.core.coach.coachmode.MoveExplainer
import io.miro.shah.core.coach.coachmode.followUps
import io.miro.shah.core.coach.coachmode.verifiedLines

import io.miro.shah.core.analysis.EngineFact
import io.miro.shah.core.analysis.Fact
import io.miro.shah.core.analysis.Finding
import io.miro.shah.core.analysis.HangingPieceFact
import io.miro.shah.core.analysis.MissedThreatFact
import io.miro.shah.core.analysis.MoveAnalysis
import io.miro.shah.core.analysis.MoveClass
import io.miro.shah.core.analysis.PieceOn
import io.miro.shah.core.analysis.OnlyMoveFact
import io.miro.shah.core.analysis.SacrificeFact
import io.miro.shah.core.analysis.Score
import io.miro.shah.core.analysis.PvCauseFact
import io.miro.shah.core.analysis.TacticFact
import io.miro.shah.core.analysis.VerifiedLine
import io.miro.shah.core.analysis.WinChance
import io.miro.shah.core.chess.Notation
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.grounding.EvidenceLedger
import io.miro.shah.core.coach.llm.ToolCall
import io.miro.shah.core.coach.llm.ToolResult
import io.miro.shah.core.coach.llm.ToolSpec
import io.miro.shah.core.coach.ports.CoachPorts
import io.miro.shah.core.coach.ports.GameRef
import io.miro.shah.core.coach.ports.OpeningResult
import io.miro.shah.core.coach.ports.OpeningSource
import io.miro.shah.core.coach.template.TemplateCoach
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import io.miro.shah.core.coach.trust.DataSharing
import io.miro.shah.core.coach.trust.Minimizer
import io.miro.shah.core.coach.trust.SharingCategory
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * The coach's tools: real app functions behind [CoachPorts]. Each result is compact JSON for the model, and every
 * position, line and number in it is registered in the session's [EvidenceLedger] — the only numbers the model may
 * quote. Results never contain the user's key, and text from games (names, comments) is data, not instructions.
 */
class CoachToolbox(
    private val ports: CoachPorts,
    private val language: CoachLanguage = CoachLanguage.EN,
    private val templates: TemplateCoach = TemplateCoach(language),
    val facts: ChessFacts = ChessFacts(ports.engine),
    /** M20: tools whose data the user has not allowed are not offered (null = all, for tests and the template coach). */
    private val sharing: DataSharing? = null,
) {
    private fun allowed(tool: String): Boolean {
        val category = SharingCategory.forTool(tool) ?: return true
        return sharing?.allows(category) ?: true
    }

    /** The learning-memory tools are offered only when the app wired the port (v0.2). */
    private fun available(tool: String): Boolean = when (tool) {
        "player_model", "due_reviews" -> ports.learning != null
        else -> true
    }

    val specs: List<ToolSpec> get() = allSpecs.filter { allowed(it.name) && available(it.name) }

    private val allSpecs: List<ToolSpec> = listOf(
        spec("analyse_position", "Ask the chess engine about a position (FEN). Returns the best lines in SAN with engine evaluations, " +
            "a plain verdict, and pieces that can be won right now. Use this before saying who is better or what the best move is.",
            props = mapOf("fen" to str("Position in FEN"), "lines" to int("Number of best lines, 1-3 (default 3)")), required = listOf("fen")),
        spec("explain_move", "Explain one move played from a position: the engine's class for it (best/mistake/blunder...), " +
            "board-verified facts (hanging piece, fork, pin, missed threat, missed mate...), the better move and a plain-language explanation.",
            props = mapOf("fen" to str("Position before the move, in FEN"), "move" to str("The move, in SAN (e.g. Nf3) or UCI (g1f3)"),
                "student_plays" to str("The colour the student plays, \"white\" or \"black\" (from the attached note); default white")),
            required = listOf("fen", "move")),
        spec("get_game", "Get one of the student's finished games: players, result, all moves, accuracy and the moves classed as errors.",
            props = mapOf("game_id" to str("Game id from list_recent_games")), required = listOf("game_id")),
        spec("list_recent_games", "List the student's most recent finished games (newest first) with ids, opponents, results and accuracy.",
            props = mapOf("limit" to int("How many, 1-20 (default 10)"))),
        spec("get_key_moments", "The most instructive moments of a game (blunders, missed wins, turning points) with verified facts " +
            "and the position before each move.", props = mapOf("game_id" to str("Game id")), required = listOf("game_id")),
        spec("get_profile", "The student's profile: rating, games analysed, results, accuracy, skill evidence, most frequent problems, goals."),
        spec("player_model", "What the app remembers about the student (works offline, no AI needed to compute it): recurring " +
            "weaknesses with counts and trend, which ones were trained and whether they repeated in later games, what is mastered, " +
            "facts with how each is known (measured / self_reported / inferred) and how many reviews are due. Read-only."),
        spec("due_reviews", "Spaced-repetition reviews that are due now (positions from the student's games, puzzles, patterns), most " +
            "overdue first. Read-only: the app schedules them.", props = mapOf("limit" to int("1-10 (default 5)"))),
        spec("opening_stats", "How often each move is played from a position and how it scores, from the Lichess opening explorer " +
            "(players near the student's level when available, otherwise master games).",
            props = mapOf("fen" to str("Position in FEN"), "rating" to int("Lichess-scale rating for 'players at this level' (optional)")),
            required = listOf("fen")),
        spec("find_puzzles", "Find training puzzles for a theme near a rating. Shows the puzzle positions, not the solutions.",
            props = mapOf(
                "theme" to buildJsonObject { put("type", "string"); put("enum", JsonArray(PUZZLE_THEMES.map(::JsonPrimitive))) },
                "rating" to int("Puzzle rating (optional, default from the profile)"),
                "count" to int("1-5 (default 3)"),
            ), required = listOf("theme")),
    )

    /** UI activity line for a running tool (SCREENS C1 "Using tools"). */
    fun label(tool: String, lang: CoachLanguage): String {
        val (ar, en) = when (tool) {
            "analyse_position" -> "أسأل المحرّك…" to "Asking the engine…"
            "explain_move" -> "أفحص النقلة…" to "Checking the move…"
            "get_game" -> "أراجع مباراتك…" to "Looking at your game…"
            "list_recent_games" -> "أبحث في مبارياتك…" to "Looking through your games…"
            "get_key_moments" -> "أبحث عن اللحظات المهمة…" to "Finding the key moments…"
            "get_profile" -> "أراجع ملفك…" to "Checking your profile…"
            "player_model" -> "أتذكّر تدريبك…" to "Remembering your training…"
            "due_reviews" -> "أشوف المراجعات المستحقة…" to "Checking your due reviews…"
            "opening_stats" -> "أبحث في قاعدة الافتتاحات…" to "Checking the opening explorer…"
            "find_puzzles" -> "أختار لك تمارين…" to "Picking puzzles for you…"
            else -> "أعمل…" to "Working…"
        }
        return if (lang == CoachLanguage.AR) ar else en
    }

    /** Runs one tool call. Never throws (except cancellation): failures become an error result the model can read. */
    suspend fun execute(call: ToolCall, ledger: EvidenceLedger, minimizer: Minimizer? = null): ToolResult = try {
        if (!allowed(call.name)) throw ToolInputException("the student has not allowed sharing this data with the AI; " +
            "answer without it and mention they can allow it in Settings")
        val input = minimizer?.let { m ->
            val id = (call.input["game_id"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (id != null) JsonObject(call.input + ("game_id" to JsonPrimitive(m.realGameId(id)))) else call.input
        } ?: call.input
        val raw = when (call.name) {
            "analyse_position" -> analysePosition(input.reqString("fen"), input.optInt("lines", 3, 1..3), ledger)
            "explain_move" -> explainMove(input.reqString("fen"), input.reqString("move"), ledger,
                (input["student_plays"] as? JsonPrimitive)?.takeIf { it.isString }?.content)
            "get_game" -> getGame(input.reqString("game_id"), ledger)
            "list_recent_games" -> listRecent(input.optInt("limit", 10, 1..20), ledger)
            "get_key_moments" -> keyMoments(input.reqString("game_id"), ledger)
            "get_profile" -> profile(ledger)
            "player_model" -> playerModel()
            "due_reviews" -> dueReviews(input.optInt("limit", 5, 1..10))
            "opening_stats" -> openingStats(input.reqString("fen"), input.optIntOrNull("rating", 400..3500), ledger)
            "find_puzzles" -> findPuzzles(input.reqString("theme"), input.optIntOrNull("rating", 400..3500),
                input.optInt("count", 3, 1..5), ledger)
            else -> throw ToolInputException("unknown tool '${call.name}'")
        }
        val out = minimizer?.json(raw) ?: raw
        ToolResult(call.id, call.name, out.toString())
    } catch (e: CancellationException) {
        throw e
    } catch (e: ToolInputException) {
        ToolResult(call.id, call.name, error(e.message), isError = true)
    } catch (e: ChessFactsException) {
        ToolResult(call.id, call.name, error(e.message), isError = true)
    } catch (e: Exception) {
        ToolResult(call.id, call.name, error("tool failed (${e.javaClass.simpleName})"), isError = true)
    }

    // ------------------------------------------------------------------ tools

    private suspend fun analysePosition(fen: String, lines: Int, ledger: EvidenceLedger): JsonObject {
        val a = facts.analyse(fen, lines)
        ledger.addPosition(a.position.fen)
        val stm = a.position.sideToMove
        return buildJsonObject {
            put("fen", a.position.fen)
            put("side_to_move", stm.name.lowercase())
            a.terminal?.let { put("game_over", it) }
            a.assessment?.let { put("verdict", templates.assessment(it)) }
            putJsonArray("lines") {
                a.lines.forEach { l ->
                    ledger.addLine(l.line); ledger.addScore(l.score)
                    val win = WinChance.forSide(l.score, stm)
                    ledger.addPercent(win)
                    addJsonObject {
                        put("rank", l.rank)
                        put("moves", l.line.text)
                        put("first_move", l.line.san.first())
                        scoreJson(l.score)
                        put("win_chance_for_side_to_move_pct", win.roundToInt())
                    }
                }
            }
            putJsonObject("pieces_that_can_be_won") {
                a.loose.forEach { (side, list) -> put(side.name.lowercase(), JsonArray(list.map(::JsonPrimitive))) }
            }
            put("note", "eval is in pawns from White's point of view (+ good for White); #N = mate in N")
        }
    }

    private suspend fun explainMove(fen: String, move: String, ledger: EvidenceLedger, studentPlays: String? = null): JsonObject {
        val e = facts.explain(fen, move)
        val parent = Position.fromFen(e.fenBefore)
        ledger.addPosition(parent.fen)
        ledger.addPositions(parent, listOf(e.uci))
        return buildJsonObject {
            put("move", Notation.numbered(parent, listOf(e.san)))
            put("side", e.side.name.lowercase())
            put("engine_checked", e.engineChecked)
            e.moveClass?.let { put("class", it.name.lowercase()) }
            e.analysis?.let { m -> moveNumbers(m, ledger) }
            put("facts", factsJson(e.facts, ledger))
            put("findings", findingsJson(e.findings, ledger))
            e.analysis?.let { m ->
                put("plain_explanation", templates.move(m))
                val you = io.miro.shah.core.coach.coachmode.Perspective.you(studentPlays)
                put("student_plays", you.name.lowercase())
                put("by", if (m.side == you) "student" else "opponent")
                coachExplanation(m, you, ledger)
            } ?: e.facts.firstOrNull()?.let { put("plain_explanation", templates.fact(it, mover = e.side)) }
            if (!e.engineChecked) put("note", "No engine: facts are board-verified candidates, no class or evaluation available.")
        }
    }

    private suspend fun getGame(id: String, ledger: EvidenceLedger): JsonObject {
        val repo = ports.games ?: throw ToolInputException("games are not available")
        val g = repo.game(id) ?: throw ToolInputException("no game with id '$id'")
        ledger.addPositions(g.game.start, g.game.uciMoves)
        val a = g.analysis
        return buildJsonObject {
            refJson(g.ref, ledger)
            put("start_fen", g.game.startFen)
            put("moves", Notation.numbered(g.game.start, g.game.sanMoves))
            put("analysed", a != null)
            if (a != null) {
                putJsonObject("accuracy_pct") {
                    a.accuracy.forEach { (s, v) -> if (v != null) { ledger.addPercent(v); put(s.name.lowercase(), v.roundToInt()) } }
                }
                putJsonArray("errors") {
                    a.moves.filter { it.moveClass?.isError == true }.take(24).forEach { m ->
                        addJsonObject {
                            put("ply", m.ply)
                            put("move", Notation.numbered(Position.fromFen(m.fenBefore), listOf(m.san)))
                            put("side", m.side.name.lowercase())
                            put("class", m.moveClass!!.name.lowercase())
                        }
                    }
                }
                put("key_moments", a.keyMoments.size)
            }
        }
    }

    private suspend fun listRecent(limit: Int, ledger: EvidenceLedger): JsonObject {
        val repo = ports.games ?: throw ToolInputException("games are not available")
        val games = repo.recent(limit)
        return buildJsonObject {
            putJsonArray("games") { games.forEach { r -> addJsonObject { refJson(r, ledger) } } }
            if (games.isEmpty()) put("note", "no games synced yet")
        }
    }

    private suspend fun keyMoments(id: String, ledger: EvidenceLedger): JsonObject {
        val repo = ports.games ?: throw ToolInputException("games are not available")
        val g = repo.game(id) ?: throw ToolInputException("no game with id '$id'")
        val a = g.analysis ?: return buildJsonObject { put("game_id", id); put("analysed", false) }
        ledger.addPositions(g.game.start, g.game.uciMoves)
        // R16: one rule for who "you" is (unknown colour = White, as everywhere in the app).
        val you = io.miro.shah.core.coach.coachmode.Perspective.you(g.ref.userSide)
        return buildJsonObject {
            put("game_id", id)
            put("analysed", true)
            put("student_plays", you.name.lowercase())
            putJsonArray("moments") {
                a.keyMoments.forEach { k ->
                    val m = a.moves.getOrNull(k.ply - 1) ?: return@forEach
                    addJsonObject {
                        put("ply", k.ply)
                        put("move", Notation.numbered(Position.fromFen(m.fenBefore), listOf(m.san)))
                        put("by", if (m.side == you) "student" else "opponent")
                        put("kind", k.kind.name.lowercase())
                        k.moveClass?.let { put("class", it.name.lowercase()) }
                        put("fen_before", m.fenBefore)
                        moveNumbers(m, ledger)
                        put("facts", factsJson(m.facts, ledger))
                        put("plain_explanation", templates.move(m, you))
                        coachExplanation(m, you, ledger)
                    }
                }
            }
        }
    }

    private suspend fun profile(ledger: EvidenceLedger): JsonObject {
        val p = ports.profile?.profile() ?: return buildJsonObject { put("available", false) }
        p.averageAccuracy?.let(ledger::addPercent)
        return buildJsonObject {
            p.name?.let { put("name", it) }
            p.chessComRapid?.let { put("chess_com_rapid", it) }
            p.lichessEquivalent?.let { put("lichess_scale_rating", it) }
            put("games_analysed", p.gamesAnalysed)
            p.progress?.let { put("skill_evidence", it.facts) }
            putJsonObject("results") { put("wins", p.wins); put("losses", p.losses); put("draws", p.draws) }
            p.averageAccuracy?.let { put("average_accuracy_pct", it.roundToInt()) }
            putJsonArray("frequent_problems") {
                p.themes.take(6).forEach { t -> addJsonObject { put("theme", t.theme.name.lowercase()); put("games", t.games); put("lost_games", t.lostGames) } }
            }
            if (p.favouriteOpenings.isNotEmpty()) put("openings", JsonArray(p.favouriteOpenings.map(::JsonPrimitive)))
            if (p.openings.isNotEmpty()) putJsonArray("opening_record") {
                p.openings.take(8).forEach { o ->
                    addJsonObject {
                        put("opening", o.name); put("colour", o.color); put("games", o.games)
                        put("wins", o.wins); put("draws", o.draws); put("losses", o.losses)
                        (o.score * 100).let { ledger.addPercent(it); put("score_pct", it.roundToInt()) }
                    }
                }
            }
            if (p.goals.isNotEmpty()) put("goals", JsonArray(p.goals.map(::JsonPrimitive)))
        }
    }

    private suspend fun playerModel(): JsonObject {
        val m = ports.learning?.playerModel() ?: return buildJsonObject { put("available", false) }
        fun pattern(p: io.miro.shah.core.coach.ports.LearnedPattern) = buildJsonObject {
            put("pattern", p.key.lowercase()); put("occurrences", p.occurrences); put("games", p.games)
            put("trend", p.trend.lowercase()); put("trained", p.trained); put("mastered", p.mastered)
            if (p.trained) put("clean_games_since_training", p.cleanGames)
            p.lastOutcome?.let { put("last_check_in_a_game", it.lowercase()) }
        }
        return buildJsonObject {
            put("studied_games", m.studiedGames)
            put("games_with_pattern_data", m.patternGames)
            put("weaknesses", JsonArray(m.weaknesses.take(8).map(::pattern)))
            put("mastered", JsonArray(m.mastered.take(8).map(::pattern)))
            putJsonArray("facts") {
                m.facts.take(20).forEach { f ->
                    addJsonObject {
                        put("key", f.key); put("value", f.value); put("basis", f.provenance.lowercase())
                        put("confidence", (f.confidence * 100).roundToInt() / 100.0)
                    }
                }
            }
            put("reviews_due", m.dueReviews)
            put("note", "trend compares the latest 10 analysed games with the 10 before; mastered = trained and not repeated in 5 games since")
        }
    }

    private suspend fun dueReviews(limit: Int): JsonObject {
        val memory = ports.learning ?: return buildJsonObject { put("available", false) }
        val due = memory.dueReviews(limit)
        return buildJsonObject {
            putJsonArray("due") {
                due.forEach { d ->
                    addJsonObject {
                        put("kind", d.kind.lowercase())
                        d.pattern?.let { put("pattern", it.lowercase()) }
                        d.puzzleId?.let { put("puzzle_id", it) }
                        put("from_student_game", d.fromOwnGame)
                        put("overdue_days", d.overdueDays)
                        put("reviews_so_far", d.reps)
                        put("forgotten_times", d.lapses)
                    }
                }
            }
            if (due.isEmpty()) put("note", "nothing is due")
        }
    }

    private suspend fun openingStats(fen: String, rating: Int?, ledger: EvidenceLedger): JsonObject {
        val provider = ports.openings ?: throw ToolInputException("the opening explorer is not available")
        val pos = facts.position(fen)
        val r = rating ?: ports.profile?.profile()?.lichessEquivalent
        return when (val res = provider.stats(pos.fen, r)) {
            is OpeningResult.Unavailable -> buildJsonObject { put("available", false); put("reason", res.reason) }
            is OpeningResult.Ok -> buildJsonObject {
                val s = res.stats
                ledger.addPosition(pos.fen)
                put("source", if (s.source == OpeningSource.MASTERS) "master games" else "Lichess players rated ${s.ratingRange} (rapid and blitz)")
                if (s.source == OpeningSource.MASTERS && r != null) put("note", "Players-at-your-level data needs a Lichess token; these are master games.")
                s.openingName?.let { put("opening", it) }
                put("total_games", s.totalGames)
                putJsonArray("moves") {
                    s.moves.filter { pos.isLegal(it.uci) }.take(8).forEach { m ->
                        listOf(m.playedPercent, m.whitePercent, m.drawPercent, m.blackPercent).forEach(ledger::addPercent)
                        addJsonObject {
                            put("move", pos.uciToSan(m.uci))
                            put("games", m.games)
                            put("played_pct", pct(m.playedPercent))
                            put("white_wins_pct", pct(m.whitePercent))
                            put("draws_pct", pct(m.drawPercent))
                            put("black_wins_pct", pct(m.blackPercent))
                        }
                    }
                }
            }
        }
    }

    private suspend fun findPuzzles(theme: String, rating: Int?, count: Int, ledger: EvidenceLedger): JsonObject {
        if (theme !in PUZZLE_THEMES) throw ToolInputException("unknown theme '$theme'")
        val finder = ports.puzzles ?: throw ToolInputException("puzzles are not available")
        val r = rating ?: ports.profile?.profile()?.lichessEquivalent?.minus(100) ?: DEFAULT_PUZZLE_RATING
        val found = finder.find(theme, r, count)
        return buildJsonObject {
            put("theme", theme)
            putJsonArray("puzzles") {
                found.forEach { p ->
                    val pos = runCatching { Position.fromFen(p.fen) }.getOrNull() ?: return@forEach
                    ledger.addPosition(pos.fen)
                    addJsonObject {
                        put("id", p.id); put("rating", p.rating); put("fen", pos.fen)
                        put("to_move", pos.sideToMove.name.lowercase())
                        put("themes", JsonArray(p.themes.map(::JsonPrimitive)))
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ JSON pieces

    private fun kotlinx.serialization.json.JsonObjectBuilder.refJson(r: GameRef, ledger: EvidenceLedger) {
        put("id", r.id)
        r.date?.let { put("date", it) }
        put("white", r.white); put("black", r.black)
        r.whiteRating?.let { put("white_rating", it) }; r.blackRating?.let { put("black_rating", it) }
        put("result", r.result)
        r.userSide?.let { put("student_plays", it.name.lowercase()) }
        r.outcomeForUser?.let { put("student_result", it.name.lowercase()) }
        r.timeControl?.let { put("time_control", it) }
        r.opening?.let { put("opening", it) }
        r.userAccuracy?.let { ledger.addPercent(it); put("student_accuracy_pct", it.roundToInt()) }
        put("analysed", r.analysed)
    }

    /**
     * R18: the full verified explanation (the template coach's layers, in the student's language, second person for
     * [you]) plus the lines to step through on the board and follow-up ideas. Every line and number in it is
     * registered in the ledger, so the model may quote them; it expands this, it does not replace it.
     */
    private fun kotlinx.serialization.json.JsonObjectBuilder.coachExplanation(m: MoveAnalysis, you: io.miro.shah.core.chess.Side, ledger: EvidenceLedger) {
        val e = runCatching { MoveExplainer(templates).explain(MoveContext.of(m, you)) }.getOrNull() ?: return
        for (l in e.verifiedLines()) ledger.addLine(l)
        // Win chances live in the "win…"/"only" facts; every other number is material points.
        for (g in e.grounds.values) g.numbers.forEach { n -> if (g.id.startsWith("win") || g.id.startsWith("only")) ledger.addPercent(n.toDouble()) else ledger.addMaterial(n) }
        putJsonObject("coach_explanation") {
            put("verdict_line", e.short.text)
            for (r in e.rows) put(r.kind.name.lowercase(), r.sentences.joinToString(" ") { it.text })
        }
        putJsonArray("lines_on_board") {
            e.lines.forEach { l ->
                addJsonObject {
                    put("title", l.title)
                    put("moves", Notation.numbered(Position.fromFen(l.startFen), l.steps.map { it.san }))
                    l.result?.let { put("result", it.text) }
                }
            }
        }
        put("follow_up_ideas", JsonArray(e.followUps(templates).map(::JsonPrimitive)))
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.moveNumbers(m: MoveAnalysis, ledger: EvidenceLedger) {
        m.winBest?.let { ledger.addPercent(it); put("win_chance_with_best_move_pct", it.roundToInt()) }
        m.winPlayed?.let { ledger.addPercent(it); put("win_chance_after_move_pct", it.roundToInt()) }
        m.loss?.let { ledger.addPercent(it) }
        m.accuracy?.let { ledger.addPercent(it) }
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.scoreJson(score: Score) {
        when (score) {
            is Score.Cp -> put("eval", evalText(score))
            is Score.Mate -> {
                put("eval", "#${score.white}")
                put("mate_in", abs(score.white))
                put("mating_side", score.mating!!.name.lowercase())
            }
        }
    }

    private fun factsJson(list: List<Fact>, ledger: EvidenceLedger): JsonArray = buildJsonArray {
        list.forEach { f -> add(factJson(f, ledger)) }
    }

    private fun factJson(f: Fact, ledger: EvidenceLedger): JsonObject = buildJsonObject {
        put("certainty", f.certainty.name.lowercase())
        when (f) {
            is PvCauseFact -> {
                ledger.addLine(f.line)
                f.materialGain?.let(ledger::addMaterial)
                put("type", "observed_pv_cause")
                put("role", f.role.name.lowercase())
                put("side", f.side.name.lowercase())
                put("line", f.line.text)
                put("ends_in_checkmate", f.mateInLine != null)
                f.materialGain?.let { put("observed_material_points", it) }
                f.hit?.let {
                    put("motif", it.motif.name.lowercase())
                    put("motif_ply", it.ply)
                    put("payoff_ply", it.payoffPly)
                }
            }
            is TacticFact -> {
                ledger.addLine(f.line); f.materialGain?.let(ledger::addMaterial); f.mateIn?.let(ledger::addMate)
                put("type", "tactic"); put("motif", f.motif.name.lowercase()); put("role", f.role.name.lowercase())
                put("side", f.side.name.lowercase())
                f.attacker?.let { put("attacker", it.toString()) }
                put("targets", JsonArray(f.targets.map { JsonPrimitive(it.toString()) }))
                put("line", f.line.text)
                f.materialGain?.let { put("material_points", it) }
                f.mateIn?.let { put("mate_in", it) }
                put("engine_agrees", f.engineEndorsed)
            }
            is HangingPieceFact -> {
                ledger.addLine(f.capture); ledger.addMaterial(f.materialLost)
                put("type", "hanging_piece"); put("role", f.role.name.lowercase()); put("piece", f.piece.toString())
                put("attackers", pieces(f.attackers)); put("defenders", pieces(f.defenders))
                put("capture", f.capture.text); put("material_points", f.materialLost); put("engine_agrees", f.engineEndorsed)
            }
            is MissedThreatFact -> {
                ledger.addLine(f.before)
                put("type", "missed_threat"); put("threat_before_the_move", f.before.text)
                put("threat_now", factJson(f.threat, ledger))
            }
            is EngineFact -> {
                f.best?.let(ledger::addLine); f.reply?.let(ledger::addLine)
                ledger.addScore(f.bestScore); ledger.addScore(f.playedScore)
                listOf(f.winBest, f.winPlayed, f.loss).forEach(ledger::addPercent)
                put("type", "engine")
                f.best?.let { put("best_line", it.text) }
                f.reply?.let { put("strongest_reply", it.text) }
                f.bestScore?.let { put("best_eval", scoreText(it)) }
                f.playedScore?.let { put("played_eval", scoreText(it)) }
                put("win_chance_best_pct", f.winBest.roundToInt())
                put("win_chance_played_pct", f.winPlayed.roundToInt())
            }
            is OnlyMoveFact -> {
                f.second?.let(ledger::addLine)
                listOf(f.winBest, f.winSecond).forEach(ledger::addPercent)
                put("type", "only_good_move")
                f.second?.let { put("next_best_line", it.text) }
                put("win_chance_best_pct", f.winBest.roundToInt())
                put("win_chance_next_best_pct", f.winSecond.roundToInt())
            }
            is SacrificeFact -> {
                ledger.addLine(f.line); ledger.addMaterial(f.invested)
                put("type", "sacrifice"); put("piece", f.piece.toString()); put("material_points", f.invested); put("line", f.line.text)
            }
        }
    }

    private fun findingsJson(list: List<Finding>, ledger: EvidenceLedger): JsonArray = buildJsonArray {
        list.forEach { fd ->
            fd.line?.let(ledger::addLine)
            addJsonObject {
                put("code", fd.code.name.lowercase()); put("certainty", fd.certainty.name.lowercase())
                fd.side?.let { put("side", it.name.lowercase()) }
                if (fd.squares.isNotEmpty()) put("squares", JsonArray(fd.squares.map(::JsonPrimitive)))
                fd.line?.let { put("line", it.text) }
            }
        }
    }

    private fun pieces(l: List<PieceOn>) = JsonArray(l.map { JsonPrimitive(it.toString()) })
    private fun pct(v: Double) = (v * 10).roundToInt() / 10.0
    private fun error(msg: String?) = buildJsonObject { put("error", msg ?: "error") }.toString()

    companion object {
        const val DEFAULT_PUZZLE_RATING = 900

        /** Lichess puzzle theme keys a 600–1200 player benefits from. */
        val PUZZLE_THEMES = listOf(
            "hangingPiece", "fork", "pin", "skewer", "discoveredAttack", "doubleAttack", "trappedPiece", "backRankMate",
            "mateIn1", "mateIn2", "defensiveMove", "capturingDefender", "deflection", "attraction", "sacrifice",
            "endgame", "pawnEndgame", "rookEndgame", "opening", "short",
        )

        fun evalText(s: Score.Cp): String = String.format(Locale.ROOT, "%+.1f", s.white / 100.0)
        fun scoreText(s: Score): String = when (s) { is Score.Cp -> evalText(s); is Score.Mate -> "#${s.white}" }

        private fun spec(name: String, description: String, props: Map<String, JsonElement> = emptyMap(), required: List<String> = emptyList()) =
            ToolSpec(name, description, buildJsonObject {
                put("type", "object")
                put("properties", JsonObject(props))
                if (required.isNotEmpty()) put("required", JsonArray(required.map(::JsonPrimitive)))
                put("additionalProperties", false)
            })

        private fun str(d: String) = buildJsonObject { put("type", "string"); put("description", d) }
        private fun int(d: String) = buildJsonObject { put("type", "integer"); put("description", d) }
    }
}

class ToolInputException(message: String) : Exception(message)

private fun JsonObject.reqString(k: String): String {
    val v = this[k]
    if (v !is JsonPrimitive || !v.isString || v.content.isBlank()) throw ToolInputException("'$k' (string) is required")
    return v.content
}

private fun JsonObject.optIntOrNull(k: String, range: IntRange): Int? {
    val v = this[k] ?: return null
    if (v is JsonNull) return null
    val i = (v as? JsonPrimitive)?.let { it.intOrNull ?: it.content.toDoubleOrNull()?.toInt() } ?: throw ToolInputException("'$k' must be an integer")
    if (i !in range) throw ToolInputException("'$k' must be in $range")
    return i
}

private fun JsonObject.optInt(k: String, default: Int, range: IntRange): Int = optIntOrNull(k, range) ?: default

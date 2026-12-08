package io.miro.shah.core.coach.template

import io.miro.shah.core.analysis.MomentKind
import io.miro.shah.core.chess.FenResult
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.agent.CoachAction
import io.miro.shah.core.coach.agent.CoachAttachment
import io.miro.shah.core.coach.agent.CoachMode
import io.miro.shah.core.coach.agent.CoachReply
import io.miro.shah.core.coach.agent.LiveGameGuard
import io.miro.shah.core.coach.coachmode.MoveContext
import io.miro.shah.core.coach.coachmode.MoveExplainer
import io.miro.shah.core.coach.coachmode.plainText
import io.miro.shah.core.coach.coachmode.verifiedLines
import io.miro.shah.core.coach.grounding.CheckedLine
import io.miro.shah.core.coach.ports.CoachPorts
import io.miro.shah.core.coach.ports.OpeningStat
import io.miro.shah.core.coach.tools.ChessFacts
import io.miro.shah.core.coach.tools.ChessFactsException
import io.miro.shah.core.coach.tools.CoachToolbox
import kotlinx.coroutines.CancellationException

/** What the basic coach understood the question to be. */
enum class Intent { LIVE_GAME, GREETING, LAST_GAME, STUDY, WHY_MOVE, OPENING, POSITION, OTHER }

object IntentDetector {
    private val GREETING = listOf("hi", "hello", "hey", "مرحبا", "اهلا", "هلا", "السلام", "صباح", "مساء")
    private val LAST_GAME = listOf("last game", "my game", "explain my", "review my", "اخر مباراه", "مباراتي", "اشرح", "اشرحلي", "راجع")
    private val STUDY = listOf("study", "practice", "practise", "improve", "train", "what should i", "puzzle", "ادرس", "اتمرن",
        "اتحسن", "تمرين", "تمارين", "شنو اسوي", "ماذا افعل", "ماذا ادرس", "ماذا اتدرب", "على ماذا اتدرب", "شنو ادرس", "اشتغل على", "my progress", "my strengths", "my weaknesses", "مستواي", "تقدمي")
    private val OPENING = listOf("opening", "openings", "repertoire", "افتتاح", "افتتاحيه", "افتتاحيات", "افتتاحياتي", "افتتاحتي")
    // "Explain this position" (the sheet's chip) and its Arabic wording; checked before "explain my game".
    private val POSITION = listOf("this position", "the position", "position", "what is going on", "whats going on",
        "هذا الموقف", "هذه الوضعيه", "الموقف", "الوضعيه", "وضعيه", "شنو الوضع")
    private val WHY = listOf("why", "bad", "mistake", "blunder", "wrong", "ليش", "لماذا", "ليه", "غلط", "خطا")

    fun detect(text: String): Intent {
        if (LiveGameGuard.mentionsLiveGame(text)) return Intent.LIVE_GAME
        val t = LiveGameGuard.normalise(text)
        val words = t.split(Regex("[^\\p{L}\\p{N}']+")).filter { it.isNotEmpty() }.toSet()
        fun has(keys: List<String>) = keys.any { k -> if (' ' in k) k in t else k in words || (k.length > 4 && k in t) }
        return when {
            has(OPENING) -> Intent.OPENING
            has(WHY) -> Intent.WHY_MOVE
            has(STUDY) -> Intent.STUDY
            has(POSITION) -> Intent.POSITION
            has(LAST_GAME) -> Intent.LAST_GAME
            has(GREETING) -> Intent.GREETING
            else -> Intent.OTHER
        }
    }
}

/**
 * The no-key coach chat (SCREENS C1 "Basic"). Answers a few intents from real data — explain my last game, what to
 * study, why was this move bad — and otherwise offers what it knows plus "Set up key". Never a dead end.
 */
class TemplateChat(
    private val coach: TemplateCoach,
    private val ports: CoachPorts,
    private val facts: ChessFacts = ChessFacts(ports.engine),
) {
    suspend fun reply(question: String, attachment: CoachAttachment? = null): CoachReply = try {
        if (ports.liveGame.isLive(attachment?.fen, attachment?.gameId)) live()
        else if (attachment?.moveUci != null) whyMove(question, attachment)
        else if (!pointsAtMove(attachment) && namedOpening(question) != null) opening(question)
        else when (IntentDetector.detect(question)) {
            Intent.LIVE_GAME -> live()
            Intent.GREETING -> intro()
            Intent.LAST_GAME -> lastGame(attachment?.gameId)
            Intent.STUDY -> study()
            Intent.WHY_MOVE -> whyMove(question, attachment)
            // "Why was this opening move bad?" with a move attached is still about that move.
            Intent.OPENING -> if (pointsAtMove(attachment)) whyMove(question, attachment) else opening(question)
            Intent.POSITION -> position(attachment)
            Intent.OTHER -> offer()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        offer()
    }

    private fun live() = CoachReply(coach.liveGameRefusal(), CoachMode.TEMPLATE, liveGameRefusal = true)
    private fun basic(text: String, actions: List<CoachAction> = emptyList()) = CoachReply(text, CoachMode.TEMPLATE, actions = actions)

    private suspend fun intro(): CoachReply {
        val profile = ports.profile?.profile()
        val progress = profile?.progress ?: return basic(coach.intro(profile))
        return basic(progress.reply, listOf(progress.next))
    }

    private suspend fun offer(): CoachReply {
        val known = intro()
        return basic(coach.keyOffer() + " " + known.text, known.actions + CoachAction.SetUpKey)
    }

    /**
     * "Explain this position" with a position attached, no key: the engine's verdict, its best move and a verified line
     * (shown on a mini board), and the pieces that can be taken right now. Every number comes from the engine / board.
     */
    private suspend fun position(a: CoachAttachment?): CoachReply {
        val fen = a?.fen ?: return basic(coach.attachHint())
        val analysis = try {
            // A quicker search than the 18 used for stored analysis: a chat answer should arrive in seconds.
            ChessFacts(ports.engine, POSITION_DEPTH).analyse(fen, 2)
        } catch (x: ChessFactsException) {
            return basic(coach.keyOffer() + " " + coach.attachHint(), listOf(CoachAction.SetUpKey))
        }
        val best = analysis.lines.firstOrNull()?.line
        val lines = listOfNotNull(best?.let { CheckedLine(it.text, it, engineBacked = true) })
        return CoachReply(coach.positionAnswer(analysis, a.studentSide), CoachMode.TEMPLATE, lines = lines)
    }

    private suspend fun lastGame(gameId: String?): CoachReply {
        val repo = ports.games ?: return offer()
        val id = gameId ?: repo.recent(1).firstOrNull()?.id ?: return basic(coach.noGames())
        val g = repo.game(id) ?: return basic(coach.noGames())
        val a = g.analysis ?: return basic(coach.notAnalysed(), listOf(CoachAction.OpenGame(id)))
        // R16: the one rule for who "you" is (unknown colour = White), as in Review and the home.
        val you = io.miro.shah.core.coach.coachmode.Perspective.you(g.ref.userSide)
        val first = a.keyMoments.filter { it.side == you }.minByOrNull { it.ply }
        return basic(coach.gameSummary(a, you), listOf(CoachAction.OpenGame(id, first?.ply)))
    }

    private fun stem(name: String) = name.substringBefore(':').trim().replace(GENERIC_END, "").trim()

    private fun pointsAtMove(a: CoachAttachment?) = a != null && (a.fen != null || a.ply != null)

    /** The opening of his own record that the question names (by full name, then by family; colour words break ties). */
    private suspend fun namedOpening(question: String): OpeningStat? {
        val stats = ports.profile?.profile()?.openings.orEmpty()
        if (stats.isEmpty()) return null
        val q = LiveGameGuard.normalise(question)
        fun hit(name: String) = LiveGameGuard.normalise(name).let { it.isNotBlank() && it in q }
        // Full name, then the family before ":", then the family without its generic last word ("Caro-Kann Defense" -> "Caro-Kann").
        val matches = stats.filter { hit(it.name) }
            .ifEmpty { stats.filter { hit(it.name.substringBefore(':').trim()) } }
            .ifEmpty { stats.filter { stem(it.name).let { st -> st.length >= MIN_STEM && hit(st) } } }
        if (matches.isEmpty()) return null
        val wantsWhite = WHITE_WORDS.any { it in q }
        val wantsBlack = BLACK_WORDS.any { it in q }
        val colour = when { wantsWhite && !wantsBlack -> "white"; wantsBlack && !wantsWhite -> "black"; else -> null }
        return matches.filter { colour == null || it.color == colour }.ifEmpty { matches }.maxByOrNull { it.games }
    }

    /** His record in an opening, and (from the games Shah analysed) whether the trouble starts early. No AI needed. */
    private suspend fun opening(question: String): CoachReply {
        val stat = namedOpening(question)
            ?: return basic(coach.openingsOverview(ports.profile?.profile()?.openings.orEmpty()))
        val repo = ports.games
        var analysed = 0
        var early = 0
        var show: CoachAction.OpenGame? = null
        if (repo != null) {
            val mine = repo.recent(RECENT_GAMES).filter { it.opening == stat.name && it.userSide?.let { s -> (s == Side.WHITE) == (stat.color == "white") } == true }
            for (ref in mine.take(EVIDENCE_GAMES)) {
                val a = repo.game(ref.id)?.analysis ?: continue
                analysed++
                val first = a.keyMoments.filter { it.side == ref.userSide && it.ply <= EARLY_PLIES && it.kind in MISTAKES }.minByOrNull { it.ply }
                if (first != null) { early++; if (show == null) show = CoachAction.OpenGame(ref.id, first.ply) }
            }
        }
        return basic(coach.openingAnswer(stat, TemplateCoach.OpeningEvidence(analysed, early)), listOfNotNull(show))
    }

    private suspend fun study(): CoachReply {
        val p = ports.profile?.profile()
        p?.progress?.let { return basic(it.reply, listOf(it.next)) }
        val top = p?.themes?.firstOrNull()
        val theme = top?.let { TemplateCoach.puzzleTheme(it.theme) } ?: "hangingPiece"
        val rating = p?.lichessEquivalent?.minus(100) ?: CoachToolbox.DEFAULT_PUZZLE_RATING
        val puzzles = ports.puzzles?.find(theme, rating, 5).orEmpty()
        val text = if (top != null) coach.studyLine(top.theme, top.games) else coach.studyDefault()
        val actions = if (puzzles.isEmpty()) emptyList() else listOf(CoachAction.Puzzles(theme, puzzles.map { it.id }))
        return basic(text, actions)
    }

    private suspend fun whyMove(question: String, a: CoachAttachment?): CoachReply {
        a?.moveContext?.takeIf { it.uci == a.moveUci && it.fenBefore == a.fen }?.let {
            return explained(MoveExplainer(coach).explain(it.copy(you = a.studentSide ?: it.you ?: it.mover)), emptyList())
        }
        // A move of an analysed game: the stored analysis already has the class and the facts.
        if (a?.gameId != null && a.ply != null) {
            val g = ports.games?.game(a.gameId)
            val m = g?.analysis?.moves?.getOrNull(a.ply - 1)
            if (m != null && a.moveUci?.let { it != m.uci || a.fen != m.fenBefore } != true)
                return explained(m, a.studentSide ?: io.miro.shah.core.coach.coachmode.Perspective.you(g.ref.userSide), listOf(CoachAction.OpenGame(a.gameId, a.ply)))
        }
        // A position plus a move named in the question.
        val pos = a?.fen?.let { (Position.parseFen(it) as? FenResult.Ok)?.position }
        val named = a?.moveUci?.takeIf { pos?.isLegal(it) == true } ?: pos?.let { p -> MOVE.findAll(question).map { it.value }.firstOrNull { runCatching { facts.move(p, it) }.isSuccess } }
        if (pos != null && named != null) {
            return try {
                val e = facts.explain(pos.fen, named)
                e.analysis?.let { return explained(it, a.studentSide ?: pos.sideToMove.takeIf { a.moveUci != null }, emptyList()) }
                val text = e.facts.firstOrNull()?.let { coach.fact(it, a.studentSide, e.side) }
                    ?: (coach.keyOffer() + " " + coach.attachHint())
                basic(text, if (e.engineChecked) emptyList() else listOf(CoachAction.SetUpKey))
            } catch (x: ChessFactsException) {
                offer()
            }
        }
        return basic(coach.keyOffer() + " " + coach.attachHint(), listOf(CoachAction.SetUpKey))
    }

    /**
     * R18: the full layered explanation of a move (verdict with the gain or loss, why, your opponent, better, plan,
     * thinking), the same one Review's coach mode shows, with its lines attached to step through on the board.
     */
    private fun explained(m: io.miro.shah.core.analysis.MoveAnalysis, you: io.miro.shah.core.chess.Side?, actions: List<CoachAction>): CoachReply {
        val e = runCatching { MoveExplainer(coach).explain(MoveContext.of(m, you)) }.getOrNull()
            ?: return basic(coach.move(m, you), actions)
        return explained(e, actions)
    }

    private fun explained(e: io.miro.shah.core.coach.coachmode.MoveExplanation, actions: List<CoachAction>): CoachReply {
        val lines = e.verifiedLines().map { CheckedLine(it.text, it, engineBacked = true) }
        return CoachReply(e.plainText(coach), CoachMode.TEMPLATE, lines = lines, actions = actions)
    }

    private companion object {
        const val RECENT_GAMES = 300
        const val POSITION_DEPTH = 14
        const val MIN_STEM = 5
        val GENERIC_END = Regex("\\s+(Defen[sc]e|Game|Opening|Attack|System|Variation|Gambit)$", RegexOption.IGNORE_CASE)
        /** Analysed games read per opening (each is one database read). */
        const val EVIDENCE_GAMES = 12
        /** "The first 10 moves" = 20 plies. */
        const val EARLY_PLIES = 20
        val MISTAKES = setOf(MomentKind.BLUNDER, MomentKind.MISSED_WIN, MomentKind.MISTAKE)
        val WHITE_WORDS = listOf("white", "ابيض")
        val BLACK_WORDS = listOf("black", "اسود")
        val MOVE = Regex("(?<![A-Za-z0-9])(?:O-O-O|O-O|[KQRBN][a-h]?[1-8]?x?[a-h][1-8]|[a-h]x[a-h][1-8](?:=?[QRBN])?|[a-h][1-8](?:=?[QRBN])?|[a-h][1-8][a-h][1-8][qrbn]?)[+#]?(?![A-Za-z0-9])")
    }
}

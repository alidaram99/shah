package io.miro.shah.core.coach.template

import io.miro.shah.core.chess.FenResult
import io.miro.shah.core.chess.Position
import io.miro.shah.core.coach.agent.CoachAction
import io.miro.shah.core.coach.agent.CoachAttachment
import io.miro.shah.core.coach.agent.CoachMode
import io.miro.shah.core.coach.agent.CoachReply
import io.miro.shah.core.coach.agent.LiveGameGuard
import io.miro.shah.core.coach.ports.CoachPorts
import io.miro.shah.core.coach.tools.ChessFacts
import io.miro.shah.core.coach.tools.ChessFactsException
import io.miro.shah.core.coach.tools.CoachToolbox
import kotlinx.coroutines.CancellationException

/** What the basic coach understood the question to be. */
enum class Intent { LIVE_GAME, GREETING, LAST_GAME, STUDY, WHY_MOVE, OTHER }

object IntentDetector {
    private val GREETING = listOf("hi", "hello", "hey", "مرحبا", "اهلا", "هلا", "السلام", "صباح", "مساء")
    private val LAST_GAME = listOf("last game", "my game", "explain my", "review my", "اخر مباراه", "مباراتي", "اشرح", "اشرحلي", "راجع")
    private val STUDY = listOf("study", "practice", "practise", "improve", "train", "what should i", "puzzle", "ادرس", "اتمرن",
        "اتحسن", "تمرين", "تمارين", "شنو اسوي", "ماذا افعل", "ماذا ادرس", "شنو ادرس", "اشتغل على")
    private val WHY = listOf("why", "bad", "mistake", "blunder", "wrong", "ليش", "لماذا", "ليه", "غلط", "خطا")

    fun detect(text: String): Intent {
        if (LiveGameGuard.mentionsLiveGame(text)) return Intent.LIVE_GAME
        val t = LiveGameGuard.normalise(text)
        val words = t.split(Regex("[^\\p{L}\\p{N}']+")).filter { it.isNotEmpty() }.toSet()
        fun has(keys: List<String>) = keys.any { k -> if (' ' in k) k in t else k in words || (k.length > 4 && k in t) }
        return when {
            has(WHY) -> Intent.WHY_MOVE
            has(STUDY) -> Intent.STUDY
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
        else when (IntentDetector.detect(question)) {
            Intent.LIVE_GAME -> live()
            Intent.GREETING -> basic(coach.intro(ports.profile?.profile()))
            Intent.LAST_GAME -> lastGame(attachment?.gameId)
            Intent.STUDY -> study()
            Intent.WHY_MOVE -> whyMove(question, attachment)
            Intent.OTHER -> offer()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        offer()
    }

    private fun live() = CoachReply(coach.liveGameRefusal(), CoachMode.TEMPLATE, liveGameRefusal = true)
    private fun basic(text: String, actions: List<CoachAction> = emptyList()) = CoachReply(text, CoachMode.TEMPLATE, actions = actions)

    private suspend fun offer(): CoachReply {
        val known = coach.intro(ports.profile?.profile())
        return basic(coach.keyOffer() + " " + known, listOf(CoachAction.SetUpKey))
    }

    private suspend fun lastGame(gameId: String?): CoachReply {
        val repo = ports.games ?: return offer()
        val id = gameId ?: repo.recent(1).firstOrNull()?.id ?: return basic(coach.noGames())
        val g = repo.game(id) ?: return basic(coach.noGames())
        val a = g.analysis ?: return basic(coach.notAnalysed(), listOf(CoachAction.OpenGame(id)))
        val you = g.ref.userSide ?: return basic(coach.notAnalysed(), listOf(CoachAction.OpenGame(id)))
        val first = a.keyMoments.filter { it.side == you }.minByOrNull { it.ply }
        return basic(coach.gameSummary(a, you), listOf(CoachAction.OpenGame(id, first?.ply)))
    }

    private suspend fun study(): CoachReply {
        val p = ports.profile?.profile()
        val top = p?.themes?.firstOrNull()
        val theme = top?.let { TemplateCoach.puzzleTheme(it.theme) } ?: "hangingPiece"
        val rating = p?.lichessEquivalent?.minus(100) ?: CoachToolbox.DEFAULT_PUZZLE_RATING
        val puzzles = ports.puzzles?.find(theme, rating, 5).orEmpty()
        val text = if (top != null) coach.studyLine(top.theme, top.games) else coach.studyDefault()
        val actions = if (puzzles.isEmpty()) emptyList() else listOf(CoachAction.Puzzles(theme, puzzles.map { it.id }))
        return basic(text, actions)
    }

    private suspend fun whyMove(question: String, a: CoachAttachment?): CoachReply {
        // A move of an analysed game: the stored analysis already has the class and the facts.
        if (a?.gameId != null && a.ply != null) {
            val g = ports.games?.game(a.gameId)
            val m = g?.analysis?.moves?.getOrNull(a.ply - 1)
            if (m != null) return basic(coach.move(m, g.ref.userSide), listOf(CoachAction.OpenGame(a.gameId, a.ply)))
        }
        // A position plus a move named in the question.
        val pos = a?.fen?.let { (Position.parseFen(it) as? FenResult.Ok)?.position }
        val named = pos?.let { p -> MOVE.findAll(question).map { it.value }.firstOrNull { runCatching { facts.move(p, it) }.isSuccess } }
        if (pos != null && named != null) {
            return try {
                val e = facts.explain(pos.fen, named)
                val text = e.analysis?.let { coach.move(it) }
                    ?: e.facts.firstOrNull()?.let { coach.fact(it, mover = e.side) }
                    ?: (coach.keyOffer() + " " + coach.attachHint())
                basic(text, if (e.engineChecked) emptyList() else listOf(CoachAction.SetUpKey))
            } catch (x: ChessFactsException) {
                offer()
            }
        }
        return basic(coach.keyOffer() + " " + coach.attachHint(), listOf(CoachAction.SetUpKey))
    }

    private companion object {
        val MOVE = Regex("(?<![A-Za-z0-9])(?:O-O-O|O-O|[KQRBN][a-h]?[1-8]?x?[a-h][1-8]|[a-h]x[a-h][1-8](?:=?[QRBN])?|[a-h][1-8](?:=?[QRBN])?|[a-h][1-8][a-h][1-8][qrbn]?)[+#]?(?![A-Za-z0-9])")
    }
}

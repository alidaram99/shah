package io.miro.shah.feature.learn

import io.miro.shah.core.analysis.Detectors
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Outcome
import io.miro.shah.core.chess.Position
import io.miro.shah.core.engine.Engine
import io.miro.shah.core.engine.Score
import io.miro.shah.core.engine.SearchLimit
import io.miro.shah.core.engine.Strength
import io.miro.shah.feature.today.EngineMoveJudge

/** A search result from the side to move's point of view. */
data class PlayoutScore(val cp: Int, val winPct: Double, val best: String?)

/** The engine as a play-out opponent and judge. */
interface PlayoutEngine {
    suspend fun move(fen: String, skill: Int?): String?
    suspend fun evaluate(fen: String): PlayoutScore
}

class StockfishPlayoutEngine(private val engine: Engine) : PlayoutEngine {
    override suspend fun move(fen: String, skill: Int?): String? =
        engine.bestMove(fen, SearchLimit.MoveTime(350), skill?.let { Strength.Skill(it.coerceIn(0, 20)) } ?: Strength.Full).move

    override suspend fun evaluate(fen: String): PlayoutScore {
        val e = engine.analyse(fen, SearchLimit.Depth(14, 2_000))
        val side = e.sideToMove
        val score = requireNotNull(e.score) { "no score" }
        val cp = when (score) {
            is Score.Cp -> if (side == io.miro.shah.core.engine.Side.WHITE) score.value else -score.value
            is Score.Mate -> if (score.winner == side) MATE_CP else -MATE_CP
        }
        return PlayoutScore(cp, EngineMoveJudge.win(score, side), e.bestMove)
    }

    private companion object { const val MATE_CP = 10_000 }
}

/** How a play-out ended. */
data class PlayoutEnd(val success: Boolean, val note: NoteKind, val refutation: String? = null)

data class PlayoutTurn(val reply: Pair<Position, String>? = null, val end: PlayoutEnd? = null)

/**
 * One run of a goal-driven play-out. The tablebase judges the endings it covers ("keep the result"); other play-outs
 * are judged by the engine and the board detectors. The first move that breaks the goal ends the run; a takeback (not
 * in tests) or a fresh start is how he goes on.
 */
class Playout(private val step: Step, start: Position, private val engine: PlayoutEngine?, isTest: Boolean) {
    private val goal = requireNotNull(step.goal)
    private val usesTablebase = step.opponent?.tablebase != null
    private val maxTakebacks = if (isTest) 0 else goal.maxTakebacks ?: 2
    private val history = ArrayList<Position>()
    private val seen = HashMap<String, Int>().apply { put(start.key, 1) }

    var position: Position = start
        private set
    var movesPlayed = 0
        private set
    var takebacksUsed = 0
        private set

    private val target: Int get() = when (goal.type) {
        "mate", "promote_keep_win" -> goal.maxMoves ?: 50
        else -> goal.moves ?: goal.maxMoves ?: 15
    }

    fun ui(failed: Boolean = false) = PlayoutUi(movesPlayed, target, goal.type, (maxTakebacks - takebacksUsed).coerceAtLeast(0), failed)

    /** Builds the tablebase (off the main thread). */
    fun prepare() {
        if (usesTablebase) Tablebase.probe(position)
    }

    suspend fun play(move: Move): PlayoutTurn {
        val before = position
        val child = before.play(move)
        history += before
        movesPlayed++
        position = child
        if (child.isCheckmate) return won(NoteKind.PLAY_MATE)
        if (child.isStalemate) return if (goal.type == "draw") won(NoteKind.PLAY_DRAW) else lost(NoteKind.PLAY_STALEMATE)
        return if (usesTablebase) afterTablebaseMove(before, move, child) else afterEngineMove(before, move, child)
    }

    private suspend fun afterTablebaseMove(before: Position, move: Move, child: Position): PlayoutTurn {
        if (Tablebase.keeps(before, move) == false) return lost(NoteKind.PLAY_LOST_RESULT, Tablebase.bestMove(child)?.uci)
        if (goal.type == "promote_keep_win" && move.promotion != null) return won(NoteKind.PLAY_PROMOTED)
        if (goal.type == "draw" && child.status().outcome == Outcome.INSUFFICIENT_MATERIAL) return won(NoteKind.PLAY_DRAW)
        if (goal.type != "draw" && movesPlayed >= target) return lost(NoteKind.PLAY_TOO_LONG)
        val reply = Tablebase.bestMove(child)?.uci ?: requireNotNull(engine).move(child.fen, null) ?: return lost(NoteKind.PLAY_DRAWN)
        val after = advance(child, reply)
        val answer = after to reply
        if (after.isCheckmate) return PlayoutTurn(answer, PlayoutEnd(false, NoteKind.PLAY_MATED))
        if (goal.type == "draw") {
            val drawn = after.isStalemate || after.status().outcome == Outcome.INSUFFICIENT_MATERIAL || (seen[after.key] ?: 0) >= 3
            if (drawn) return PlayoutTurn(answer, PlayoutEnd(true, NoteKind.PLAY_DRAW))
            if (movesPlayed >= target) return PlayoutTurn(answer, PlayoutEnd(true, NoteKind.PLAY_HELD))
        } else if (after.isStalemate) return PlayoutTurn(answer, PlayoutEnd(false, NoteKind.PLAY_STALEMATE))
        return PlayoutTurn(answer)
    }

    private suspend fun afterEngineMove(before: Position, move: Move, child: Position): PlayoutTurn {
        val engine = requireNotNull(engine) { "no engine" }
        val theirs = engine.evaluate(child.fen)
        when (goal.type) {
            "hold_eval" -> {
                // The phone's search is shallower than the one the content was checked with: allow a small margin.
                if (-theirs.cp < (goal.minCp ?: 0) - EVAL_MARGIN) return lost(NoteKind.PLAY_EVAL, theirs.best)
            }
            else -> {
                val drop = engine.evaluate(before.fen).winPct - (100.0 - theirs.winPct)
                if (drop >= ERROR_DROP) {
                    if (Detectors.hangingAllowed(before, move) != null) return lost(NoteKind.PLAY_HANGS, theirs.best)
                    if (Detectors.allowedTactic(before, move) != null || drop >= BLUNDER_DROP) return lost(NoteKind.PLAY_ALLOWS, theirs.best)
                }
            }
        }
        if (movesPlayed >= target) return won(if (goal.type == "hold_eval") NoteKind.PLAY_HELD else NoteKind.PLAY_CLEAN)
        val reply = engine.move(child.fen, step.opponent?.skillLevel) ?: return lost(NoteKind.PLAY_DRAWN)
        val after = advance(child, reply)
        val answer = after to reply
        return when {
            after.isCheckmate -> PlayoutTurn(answer, PlayoutEnd(false, NoteKind.PLAY_MATED))
            after.isStalemate || (seen[after.key] ?: 0) >= 3 -> PlayoutTurn(answer, PlayoutEnd(false, NoteKind.PLAY_DRAWN))
            else -> PlayoutTurn(answer)
        }
    }

    private fun advance(from: Position, uci: String): Position {
        val after = from.play(uci)
        position = after
        seen[after.key] = (seen[after.key] ?: 0) + 1
        return after
    }

    private fun won(note: NoteKind) = PlayoutTurn(end = PlayoutEnd(true, note))
    private fun lost(note: NoteKind, refutation: String? = null) = PlayoutTurn(end = PlayoutEnd(false, note, refutation))

    /** The engine failed after his move: put the move back so he can play it again. */
    fun undoPending() {
        if (history.isEmpty()) return
        position = history.removeAt(history.lastIndex)
        movesPlayed--
    }

    fun takeback(): Boolean {
        if (history.isEmpty() || takebacksUsed >= maxTakebacks) return false
        seen[position.key]?.let { if (it > 1) seen[position.key] = it - 1 else seen.remove(position.key) }
        undoPending()
        takebacksUsed++
        return true
    }

    private companion object {
        const val EVAL_MARGIN = 30
        const val ERROR_DROP = 10.0
        const val BLUNDER_DROP = 30.0
    }
}

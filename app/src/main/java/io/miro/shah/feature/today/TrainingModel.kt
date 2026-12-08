package io.miro.shah.feature.today

import io.miro.shah.core.analysis.Fact
import io.miro.shah.core.analysis.EngineFact
import io.miro.shah.core.analysis.MoveClass
import io.miro.shah.core.analysis.VerifiedLine
import io.miro.shah.core.coach.agent.CoachAttachment
import io.miro.shah.core.coach.coachmode.MoveAlternative
import io.miro.shah.core.coach.coachmode.MoveContext
import io.miro.shah.core.coach.coachmode.Verdict
import io.miro.shah.core.analysis.HangingPieceFact
import io.miro.shah.core.analysis.MissedThreatFact
import io.miro.shah.core.analysis.Motif
import io.miro.shah.core.analysis.Role
import io.miro.shah.core.analysis.TacticFact
import io.miro.shah.core.chess.FenResult
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.MomentEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** A training position is identified by (game, ply): moment rows are re-created on re-analysis, attempts are not. */
@Serializable
data class MomentKey(val gameKey: String, val ply: Int)

/**
 * One position from Ali's own games, ready to train: the position before his decision, what he played, the
 * engine's answer and the verified facts, plus the game context for the caption ("vs Ahmed (712) · Rapid · move 18").
 */
data class TrainingMoment(
    val key: MomentKey,
    val source: String,
    /** Position before the decision (his side to move). */
    val fen: String,
    val playedUci: String?,
    val bestUci: String?,
    /** Accepted first moves (UCI). Always contains [bestUci] when known. */
    val solutions: List<String>,
    /** Engine continuation from [fen] (UCI), first move = best. */
    val line: List<String>,
    /** Shah `MomentKind` or chesskey kind. */
    val kind: String,
    val moveClass: String?,
    val loss: Double?,
    val themes: List<String>,
    val facts: List<Fact>,
    val opponent: String?,
    val opponentRating: Int?,
    val timeClass: String?,
    val endTimeMs: Long?,
    /** Ali's colour in the game (the side to move in [fen]). */
    val mySide: Side,
) {
    val position: Position? by lazy { (Position.parseFen(fen) as? FenResult.Ok)?.position }
    val moveNumber: Int get() = position?.fullmoveNumber ?: ((key.ply + 1) / 2)
    val playedSan: String? get() = san(playedUci)
    val bestSan: String? get() = san(bestUci)

    internal fun recordedMove(): MoveContext? {
        val played = playedUci ?: return null
        val verdict = moveClass?.let { name -> MoveClass.entries.firstOrNull { it.name == name } }?.let(Verdict::of)
            ?: when (kind) {
                "BLUNDER", "blunder" -> Verdict.BLUNDER
                "MISSED_WIN", "missed" -> Verdict.MISS
                "MISTAKE", "mistake" -> Verdict.MISTAKE
                else -> null
            }
        val engine = facts.filterIsInstance<EngineFact>().firstOrNull()
        return MoveContext(fen, played, verdict, facts, line, engine?.winBest, engine?.winPlayed, mySide)
    }

    internal fun practiceMove(
        uci: String, verdict: Verdict, response: List<String> = emptyList(),
        assessed: List<Fact> = emptyList(),
    ): MoveContext {
        val pos = requireNotNull(position)
        val recorded = facts.filterIsInstance<EngineFact>().firstOrNull()
        val engine = assessed.filterIsInstance<EngineFact>().firstOrNull()
        val original = playedUci?.takeIf { it != uci && !verdict.isError }
        val alternative = original?.let { played ->
            recorded?.reply?.takeIf { it.startFen == pos.play(played).fen }
                ?.let { VerifiedLine.of(pos, listOf(played) + it.uci) }
                ?.let { MoveAlternative(it, recorded.winPlayed, fromGame = true) }
        }
        return MoveContext(fen, uci, verdict, assessed, line, engine?.winBest ?: recorded?.winBest,
            engine?.winPlayed ?: recorded?.winBest?.takeIf { uci == bestUci }, mySide,
            alternatives = listOfNotNull(alternative),
            continuation = if (line.firstOrNull() == uci) line else listOf(uci) + response)
    }

    internal fun coachAttachment(move: MoveContext?): CoachAttachment {
        val response = move?.facts?.filterIsInstance<EngineFact>()?.firstOrNull()?.reply?.uci.orEmpty()
        val playedLine = move?.continuation.orEmpty().ifEmpty { listOfNotNull(move?.uci) + response }
        return CoachAttachment(fen, key.gameKey, key.ply, san(move?.uci), mySide, move?.uci, playedLine, move)
    }

    fun san(uci: String?): String? = uci?.let { u -> position?.takeIf { it.isLegal(u) }?.uciToSan(u) }

    /** What the coach says before he tries (never names the answer). */
    val hook: MomentHook get() = MomentHook.of(this)

    /** The learning pattern this moment trains (from its verified facts), for the review card and Nadeem's memory. */
    val pattern: String? get() = when (val h = hook) {
        is MomentHook.LostPiece -> "HANGING_PIECE"
        MomentHook.MissedThreat -> "MISSED_THREAT"
        is MomentHook.MissedTactic -> when (h.motif) {
            Motif.FORK -> "FORK"
            Motif.PIN -> "PIN"
            Motif.MATE_IN_1, Motif.MATE_IN_2, Motif.BACK_RANK_MATE -> "MISSED_MATE"
            Motif.HANGING_PIECE -> "MISSED_FREE_PIECE"
            else -> "MISSED_TACTIC"
        }
        else -> themes.firstOrNull()?.let(io.miro.shah.core.data.profile.ProfileAggregates::pattern)
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun decodeFacts(text: String?): List<Fact> = if (text.isNullOrBlank()) emptyList() else
            runCatching { json.decodeFromString(ListSerializer(Fact.serializer()), text) }.getOrDefault(emptyList())

        /** Null when the row cannot be trained (no position, no answer, or not his move). */
        fun from(m: MomentEntity, g: GameEntity?): TrainingMoment? {
            val fen = m.fen ?: return null
            val pos = (Position.parseFen(fen) as? FenResult.Ok)?.position ?: return null
            val solutions = buildList {
                m.bestUci?.let(::add)
                m.solutions?.split(' ')?.filter { it.isNotBlank() }?.forEach { if (it !in this) add(it) }
            }.filter { pos.isLegal(it) }
            if (solutions.isEmpty()) return null
            val mine = when (g?.myColor ?: m.side) { "white" -> Side.WHITE; "black" -> Side.BLACK; else -> pos.sideToMove }
            val opponent = when (mine) { Side.WHITE -> g?.black; Side.BLACK -> g?.white }
            val oppRating = when (mine) { Side.WHITE -> g?.blackRating; Side.BLACK -> g?.whiteRating }
            return TrainingMoment(
                key = MomentKey(m.gameKey, m.ply), source = m.source, fen = pos.fen,
                playedUci = m.playedUci?.takeIf { pos.isLegal(it) }, bestUci = solutions.first(), solutions = solutions,
                line = m.line?.split(' ')?.filter { it.isNotBlank() }.orEmpty(), kind = m.kind, moveClass = m.moveClass,
                loss = m.loss, themes = m.themes?.split(' ')?.filter { it.isNotBlank() }.orEmpty(), facts = decodeFacts(m.factsJson),
                opponent = opponent, opponentRating = oppRating, timeClass = g?.timeClass, endTimeMs = g?.endTimeMs, mySide = mine,
            )
        }
    }
}

/** The one-sentence teaser before he tries (home, trainer), resolved to strings in the UI. */
sealed interface MomentHook {
    /** "You lost a knight here. Can you find the safe move?" */
    data class LostPiece(val piece: PieceKind) : MomentHook
    /** "There was a fork here. Can you find it?" */
    data class MissedTactic(val motif: Motif) : MomentHook
    /** "Your opponent had a threat here. Can you stop it?" */
    data object MissedThreat : MomentHook
    /** "You had a winning move here. Find it." */
    data object MissedWin : MomentHook
    /** "This move cost you. Can you find a better one?" */
    data object Generic : MomentHook

    companion object {
        fun of(m: TrainingMoment): MomentHook {
            m.facts.forEach { f ->
                when {
                    f is HangingPieceFact && f.role == Role.ALLOWED -> return LostPiece(f.piece.kind)
                    f is TacticFact && f.role == Role.MISSED -> return MissedTactic(f.motif)
                    f is MissedThreatFact -> return MissedThreat
                    f is TacticFact && f.role == Role.ALLOWED && f.targets.isNotEmpty() -> return LostPiece(f.targets.maxBy { it.kind.value }.kind)
                }
            }
            return when (m.kind) {
                "MISSED_WIN", "missed" -> MissedWin
                else -> Generic
            }
        }
    }
}

/** How a moment ended in this run of the trainer. */
enum class MomentStatus {
    TODO,
    /** Solved on the first try. */
    FOUND,
    /** Solved after a wrong try, or the answer was shown: comes back later. */
    REVISIT,
}

/** Shah's analysis progress, for the home's first-sync state ("Analysing your games… 3 of 10"). */
data class AnalysisProgress(val games: Int, val analysed: Int, val running: Int, val failed: Int)

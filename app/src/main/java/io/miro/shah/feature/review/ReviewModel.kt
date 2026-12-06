package io.miro.shah.feature.review

import io.miro.shah.core.analysis.Fact
import io.miro.shah.core.analysis.HangingPieceFact
import io.miro.shah.core.analysis.MissedThreatFact
import io.miro.shah.core.analysis.Motif
import io.miro.shah.core.analysis.Role
import io.miro.shah.core.analysis.SacrificeFact
import io.miro.shah.core.analysis.TacticFact
import io.miro.shah.core.chess.Game
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Pgn
import io.miro.shah.core.chess.PgnReadResult
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.data.GameDetail
import io.miro.shah.core.data.db.AnalysisEntity
import io.miro.shah.core.data.db.AnalysisSource
import io.miro.shah.core.data.db.AnalysisStatus
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.MomentEntity
import io.miro.shah.core.data.db.MoveEntity
import io.miro.shah.core.designsystem.components.Evaluation
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Move labels in one vocabulary over both sources: Shah's 8 classes and chesskey's 10 (GREAT, BOOK,
 * MISSED_OPPORTUNITY). The UI maps them to the design system's `MoveQuality` badges.
 */
enum class MoveLabel {
    BRILLIANT, GREAT, BEST, EXCELLENT, GOOD, BOOK, INACCURACY, MISTAKE, MISS, BLUNDER;

    val isError: Boolean get() = this == INACCURACY || this == MISTAKE || this == MISS || this == BLUNDER

    companion object {
        fun of(label: String?): MoveLabel? = when (label?.trim()?.uppercase()) {
            null, "" -> null
            "MISS", "MISSED_OPPORTUNITY", "MISSED_WIN" -> MISS
            else -> entries.firstOrNull { it.name == label.trim().uppercase() }
        }

        /** Error labels in the order the list rows show them (worst first). */
        val errors = listOf(BLUNDER, MISTAKE, MISS, INACCURACY)
    }
}

/** Where a move's label came from. */
enum class LabelSource { SHAH, CHESSKEY }

/** Where the game itself came from (row caption, overflow actions). */
enum class GameSourceKind {
    CHESSCOM, CHESSKEY, SHAH;

    companion object {
        /** Origin written by Play vs engine (see `PlayGameStore`). */
        const val SHAH_ORIGIN = "shah-play"

        fun of(game: GameEntity): GameSourceKind = when {
            game.origin == SHAH_ORIGIN -> SHAH
            game.origin == "chesskey-import" && game.pgn == null -> CHESSKEY
            game.url != null || game.chesscomUuid != null -> CHESSCOM
            game.origin == "chesskey-import" -> CHESSKEY
            else -> CHESSCOM
        }
    }
}

enum class GameOutcome { WIN, LOSS, DRAW }

/** One played move with everything the review knows about it (nothing is invented: absent = null/empty). */
data class ReviewPly(
    /** 1-based ply. */
    val ply: Int,
    val side: Side,
    val san: String,
    val uci: String,
    val fenBefore: String,
    val fenAfter: String,
    val label: MoveLabel? = null,
    val labelSource: LabelSource? = null,
    /** Engine's best move in [fenBefore] (UCI), when known. */
    val bestUci: String? = null,
    /** Engine's best line from [fenBefore] (UCI, legal-checked). */
    val bestLine: List<String> = emptyList(),
    /** Win chances (mover's view, 0–100) with best play / after the played move. */
    val winBest: Double? = null,
    val winPlayed: Double? = null,
    /** Rules-verified facts (`:core:analysis`), most important first. */
    val facts: List<Fact> = emptyList(),
    val owner: Boolean = false,
) {
    val move: Move get() = Move.parse(uci)!!
    val moveNumber: Int get() = (ply + 1) / 2
}

/** Why a key moment matters, from its facts (never free text). */
enum class MomentReason {
    LEFT_PIECE_HANGING, MISSED_FREE_PIECE, MISSED_THREAT, ALLOWED_MATE, MISSED_MATE, ALLOWED_TACTIC, MISSED_TACTIC,
    PLAYED_TACTIC, SACRIFICE, TURNING_POINT, BIG_LOSS, BRILLIANT, OTHER;
}

data class ReviewMoment(
    val id: Long,
    val ply: Int,
    val side: Side?,
    val label: MoveLabel?,
    val reason: MomentReason,
    /** Motif of the tactic behind [reason] when there is one (fork, pin…). */
    val motif: Motif? = null,
    val mine: Boolean,
)

data class ReviewHeader(
    val opponent: String?,
    val opponentRating: Int?,
    val myName: String?,
    val myRating: Int?,
    val mySide: Side?,
    val outcome: GameOutcome?,
    val timeClass: String?,
    val timeControl: String?,
    val endTimeMs: Long?,
    val source: GameSourceKind,
    val url: String?,
    val opening: String?,
    val termination: String?,
)

/** The whole game as the review shows it. Index i of [evals] is the position after ply i (0 = start). */
data class ReviewGame(
    val gameId: String,
    val header: ReviewHeader,
    val startFen: String,
    val plies: List<ReviewPly>,
    val evals: List<Evaluation?>,
    val accuracy: Map<Side, Double?>,
    val counts: Map<Side, Map<MoveLabel, Int>>,
    val moments: List<ReviewMoment>,
    /** Source of the labels shown (Shah's analysis wins over chesskey's when both are ready). */
    val labelSource: LabelSource?,
    /** Shah's own analysis is READY (evals + facts present). */
    val shahAnalysed: Boolean,
    val pgn: String,
) {
    val plyCount: Int get() = plies.size
    fun fenAt(index: Int): String = if (index <= 0) startFen else plies[index - 1].fenAfter
    fun hasEvals(): Boolean = evals.any { it != null }
}

sealed interface ReviewBuild {
    data class Ok(val game: ReviewGame) : ReviewBuild
    /** The game exists but has no moves yet (chesskey import waiting for its PGN from Chess.com). */
    data class NoMoves(val header: ReviewHeader) : ReviewBuild
    /** The PGN cannot be read. */
    data class Corrupt(val header: ReviewHeader, val pgn: String?) : ReviewBuild
}

/** Builds [ReviewGame] from `:core:data`'s [GameDetail]. Pure; unit-tested. */
object ReviewBuilder {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val factList = ListSerializer(Fact.serializer())

    fun header(game: GameEntity): ReviewHeader {
        val mySide = when (game.myColor) { "white" -> Side.WHITE; "black" -> Side.BLACK; else -> null }
        val opp = mySide?.opposite
        return ReviewHeader(
            opponent = when (opp) { Side.WHITE -> game.white; Side.BLACK -> game.black; null -> game.black },
            opponentRating = when (opp) { Side.WHITE -> game.whiteRating; Side.BLACK -> game.blackRating; null -> game.blackRating },
            myName = when (mySide) { Side.WHITE -> game.white; Side.BLACK -> game.black; null -> game.white },
            myRating = when (mySide) { Side.WHITE -> game.whiteRating; Side.BLACK -> game.blackRating; null -> game.whiteRating },
            mySide = mySide,
            outcome = when (game.myOutcome) { "WIN" -> GameOutcome.WIN; "LOSS" -> GameOutcome.LOSS; "DRAW" -> GameOutcome.DRAW; else -> null },
            timeClass = game.timeClass,
            timeControl = game.timeControl,
            endTimeMs = game.endTimeMs,
            source = GameSourceKind.of(game),
            url = game.url,
            opening = game.openingName,
            termination = game.termination,
        )
    }

    fun decodeFacts(text: String?): List<Fact> = if (text.isNullOrBlank()) emptyList() else
        runCatching { json.decodeFromString(factList, text) }.getOrDefault(emptyList())

    /** The analysis whose labels are shown: Shah's when READY, else a READY imported one. */
    fun shownAnalysis(detail: GameDetail): AnalysisEntity? = detail.shown

    fun build(detail: GameDetail): ReviewBuild {
        val g = detail.game
        val header = header(g)
        val pgn = g.pgn ?: return ReviewBuild.NoMoves(header)
        val parsed = Pgn.read(pgn, allowUnfinished = true).firstOrNull()
        val game: Game = (parsed as? PgnReadResult.Ok)?.game ?: return ReviewBuild.Corrupt(header, pgn)
        if (game.moves.isEmpty()) return ReviewBuild.NoMoves(header)

        val shown = shownAnalysis(detail)
        val source = when (shown?.source) {
            AnalysisSource.SHAH_ENGINE -> LabelSource.SHAH
            null -> null
            else -> LabelSource.CHESSKEY
        }
        val rows: Map<Int, MoveEntity> = shown?.let { a ->
            detail.movesBySource[a.source].orEmpty().filter { it.analysisId == a.id }.associateBy { it.ply }
        }.orEmpty().filter { (ply, row) ->
            val move = game.moves.getOrNull(ply - 1)
            move != null && (row.uci == null || row.uci == move.uci)
        }

        val positions = game.positions()
        val mySide = header.mySide
        val plies = game.moves.mapIndexed { i, m ->
            val ply = i + 1
            val before = positions[i]
            val after = positions[i + 1]
            val row = rows[ply]
            val side = before.sideToMove
            ReviewPly(
                ply = ply, side = side, san = m.san, uci = m.uci, fenBefore = before.fen, fenAfter = after.fen,
                label = MoveLabel.of(row?.classification), labelSource = if (row?.classification != null) source else null,
                bestUci = row?.bestUci?.takeIf { before.isLegal(it) },
                bestLine = legalPrefix(before, row?.pv?.split(' ')?.filter { it.isNotBlank() }.orEmpty()),
                winBest = row?.winBefore, winPlayed = row?.winAfter,
                facts = decodeFacts(row?.factsJson),
                owner = mySide != null && side == mySide,
            )
        }

        val evals = ArrayList<Evaluation?>(plies.size + 1)
        evals += rows[1]?.let { evalOf(it.evalBeforeCp, it.evalBeforeMate) }
        for (i in 1..plies.size) {
            val e = rows[i]?.let { evalOf(it.evalAfterCp, it.evalAfterMate) }
                ?: rows[i + 1]?.let { evalOf(it.evalBeforeCp, it.evalBeforeMate) }
                ?: if (positions[i].isCheckmate) Evaluation.Mate(if (positions[i].sideToMove == Side.WHITE) -1 else 1) else null
            evals += e
        }

        val counts = Side.entries.associateWith { s ->
            plies.filter { it.side == s }.mapNotNull { it.label }.groupingBy { it }.eachCount()
        }
        val accuracy = mapOf(
            Side.WHITE to (shown?.accuracyWhite ?: accFor(g, Side.WHITE, mySide)),
            Side.BLACK to (shown?.accuracyBlack ?: accFor(g, Side.BLACK, mySide)),
        )
        val momentRows = shown?.let { a -> detail.momentsBySource[a.source].orEmpty().filter { it.analysisId == a.id } }.orEmpty()
        val moments = momentRows.filter { it.origin != "exercise" && it.kind != "exercise" && it.ply in 1..plies.size }
            .distinctBy { it.ply }
            .sortedBy { it.ply }
            .map { moment(it, plies[it.ply - 1], mySide) }

        return ReviewBuild.Ok(
            ReviewGame(
                gameId = g.key, header = header, startFen = game.startFen, plies = plies, evals = evals,
                accuracy = accuracy, counts = counts, moments = moments, labelSource = source,
                shahAnalysed = detail.analyses.any { it.source == AnalysisSource.SHAH_ENGINE && it.status == AnalysisStatus.READY },
                pgn = pgn,
            ),
        )
    }

    private fun accFor(g: GameEntity, side: Side, mySide: Side?): Double? = when {
        side == mySide -> g.myAccuracy
        mySide != null -> g.opponentAccuracy
        else -> null
    } ?: when (side) {
        Side.WHITE -> g.chesscomAccuracyWhite
        Side.BLACK -> g.chesscomAccuracyBlack
    }

    private fun evalOf(cp: Int?, mate: Int?): Evaluation? = when {
        mate != null && mate != 0 -> Evaluation.Mate(mate)
        cp != null -> Evaluation.Cp(cp)
        else -> null
    }

    /** Keeps the legal prefix of an engine line (illegal output never reaches the board; hard rule 1). */
    fun legalPrefix(start: Position, uci: List<String>): List<String> {
        val out = ArrayList<String>()
        var pos = start
        for (u in uci) {
            if (!pos.isLegal(u)) break
            out += u
            pos = pos.play(u)
        }
        return out
    }

    private fun moment(m: MomentEntity, ply: ReviewPly, mySide: Side?): ReviewMoment {
        val facts = decodeFacts(m.factsJson).ifEmpty { ply.facts }
        val side = when (m.side) { "white" -> Side.WHITE; "black" -> Side.BLACK; else -> ply.side }
        val label = MoveLabel.of(m.moveClass) ?: ply.label
        val (reason, motif) = reasonOf(facts, m.kind, label)
        return ReviewMoment(m.id, m.ply, side, label, reason, motif, mine = mySide != null && side == mySide)
    }

    fun reasonOf(facts: List<Fact>, kind: String?, label: MoveLabel?): Pair<MomentReason, Motif?> {
        for (f in facts) when (f) {
            is MissedThreatFact -> return (if (f.threat.mateIn != null) MomentReason.ALLOWED_MATE else MomentReason.MISSED_THREAT) to f.threat.motif
            is HangingPieceFact -> return (if (f.role == Role.MISSED) MomentReason.MISSED_FREE_PIECE else MomentReason.LEFT_PIECE_HANGING) to null
            is TacticFact -> return when (f.role) {
                Role.ALLOWED -> if (f.mateIn != null) MomentReason.ALLOWED_MATE else MomentReason.ALLOWED_TACTIC
                Role.MISSED -> if (f.mateIn != null) MomentReason.MISSED_MATE else MomentReason.MISSED_TACTIC
                Role.PLAYED -> MomentReason.PLAYED_TACTIC
            } to f.motif
            is SacrificeFact -> return MomentReason.SACRIFICE to null
            else -> Unit
        }
        return when {
            kind == "BRILLIANT" || label == MoveLabel.BRILLIANT -> MomentReason.BRILLIANT
            kind == "TURNING_POINT" -> MomentReason.TURNING_POINT
            label?.isError == true -> MomentReason.BIG_LOSS
            else -> MomentReason.OTHER
        } to null
    }
}

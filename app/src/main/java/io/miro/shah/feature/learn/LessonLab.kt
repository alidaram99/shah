package io.miro.shah.feature.learn

import io.miro.shah.core.analysis.EngineFact
import io.miro.shah.core.analysis.HangingPieceFact
import io.miro.shah.core.analysis.PvCauseFact
import io.miro.shah.core.analysis.Role
import io.miro.shah.core.analysis.TacticFact
import io.miro.shah.core.analysis.GameAnalyzer
import io.miro.shah.core.analysis.MoveClass
import io.miro.shah.core.analysis.PvLine
import io.miro.shah.core.analysis.Score
import io.miro.shah.core.analysis.Thresholds
import io.miro.shah.core.analysis.WinChance
import io.miro.shah.core.analysis.VerifiedLine
import io.miro.shah.core.coach.coachmode.MoveAlternative
import io.miro.shah.core.chess.Game
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Rules
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.coachmode.MoveContext
import io.miro.shah.core.coach.coachmode.MoveExplanation
import io.miro.shah.core.coach.coachmode.MoveExplainer
import io.miro.shah.core.coach.coachmode.Threats
import io.miro.shah.core.coach.coachmode.Verdict
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.template.TemplateCoach
import io.miro.shah.core.data.analysis.EngineEvalMapper
import io.miro.shah.core.designsystem.MoveQuality
import io.miro.shah.core.designsystem.components.Evaluation
import io.miro.shah.core.engine.Engine
import io.miro.shah.core.engine.SearchLimit
import io.miro.shah.feature.today.ArrowType
import io.miro.shah.feature.today.ArrowUi
import kotlinx.coroutines.CancellationException
import io.miro.shah.core.analysis.EngineEval as AnalysisEval

/*
 * The live engine behind a lesson board: it reads any position, classes any move with the game analyzer (the same
 * ten classes as the game review) and says why in words addressed to the learner. It never invents: without an
 * engine there is no evaluation, no class and no arrow.
 */

/** What the engine says about one position. */
data class LabEval(
    val fen: String,
    /** White's point of view. */
    val evaluation: Evaluation? = null,
    val record: AnalysisEval? = null,
    /** The opponent's verified threat while it is the learner's turn (UCI). */
    val threat: String? = null,
) {
    val line: List<String> get() = record?.best?.pv.orEmpty()
    val best: String? get() = line.firstOrNull()
}

interface LessonLab {
    /** [threat] false skips the second search, for positions that are only read to class a move. */
    suspend fun read(fen: String, you: Side, threat: Boolean = true): LabEval
}

class EngineLessonLab(private val engine: Engine, private val limit: SearchLimit = SearchLimit.Depth(14, 1_500)) : LessonLab {
    private val cache = HashMap<String, LabEval>()
    private val threats = HashMap<Pair<String, Side>, String?>()

    override suspend fun read(fen: String, you: Side, threat: Boolean): LabEval {
        val pos = Position.fromFen(fen)
        if (pos.legalMoves().isEmpty()) {
            val ev = if (pos.isCheckmate) Evaluation.Mate(if (pos.sideToMove == Side.WHITE) -1 else 1) else Evaluation.Cp(0)
            return LabEval(fen, ev)
        }
        val read = cache[fen] ?: run {
            val record = EngineEvalMapper.toAnalysis(engine.analyse(fen, limit, multiPv = 3)).sanitized(pos)
            LabEval(fen, record.best?.score?.toEvaluation(), record).also { if (it.best != null) cache[fen] = it }
        }
        if (!threat || pos.sideToMove != you) return read
        val key = fen to you
        if (key !in threats) threats[key] = threat(pos, read.record?.best?.score)
        return read.copy(threat = threats[key])
    }

    /** "If you did nothing": kept only when it gains the opponent at least a mistake's worth, or the board proves it. */
    private suspend fun threat(pos: Position, now: Score?): String? {
        val passed = Rules.nullMove(pos) ?: return null
        val engineThreat = try {
            val found = engine.threat(pos.fen, limit)
            found?.let { EngineEvalMapper.toAnalysis(it).sanitized(passed).best }?.takeIf { line ->
                now != null && WinChance.forSide(line.score, passed.sideToMove) - WinChance.forSide(now, passed.sideToMove) >= Thresholds.MISTAKE
            }?.firstMove
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        return engineThreat ?: Threats.before(pos)?.line?.uci?.firstOrNull()
    }
}

private fun Score.toEvaluation(): Evaluation = when (this) {
    is Score.Cp -> Evaluation.Cp(white)
    is Score.Mate -> Evaluation.Mate(white)
}

/** The engine's judgement of one move. */
data class MoveRead(val quality: MoveQuality?, val context: MoveContext?, val evaluation: Evaluation?)

object LessonJudge {

    /**
     * Classes [uci] played in [fenBefore]. [reply] is the answer the board already shows: it replaces the engine's
     * own line after the move so the words and the board agree.
     */
    fun judge(
        fenBefore: String, uci: String, before: LabEval, after: LabEval, you: Side,
        reply: List<String> = emptyList(), gameMove: MoveAlternative? = null,
    ): MoveRead {
        var first = before.record
        var second = after.record
        if (reply.isNotEmpty()) {
            first = first?.copy(lines = first.lines.map { if (it.firstMove == uci) it.copy(pv = listOf(uci) + reply) else it })
            second = second?.best?.let { best ->
                second!!.copy(lines = listOf(PvLine(1, best.score, reply, best.depth, best.bound)) + second!!.lines.drop(1).filter { it.firstMove != reply.first() })
            } ?: second
        }
        val a = runCatching {
            GameAnalyzer.analyze(Game.fromUci(listOf(uci), fenBefore), listOf(first, second)).moves.firstOrNull()
        }.getOrNull()
        val cls = a?.moveClass ?: return MoveRead(null, null, after.evaluation)
        val verdict = if (a.forced) Verdict.FORCED else Verdict.of(cls)
        val parent = Position.fromFen(fenBefore)
        val alternatives = before.record?.lines.orEmpty().mapNotNull { pv ->
            val chance = WinChance.forSide(pv.score, parent.sideToMove)
            if (pv.firstMove == uci || chance >= (a.winPlayed ?: return@mapNotNull null)) return@mapNotNull null
            VerifiedLine.of(parent, pv.pv.take(8))?.let { MoveAlternative(it, chance) }
        }
        val context = MoveContext.of(a, you).copy(
            verdict = verdict,
            alternatives = (listOfNotNull(gameMove) + alternatives).distinctBy { it.line.uci.first() },
        )
        return MoveRead(if (a.forced) MoveQuality.Best else cls.quality(), context, after.evaluation)
    }

    private fun MoveClass.quality(): MoveQuality = when (this) {
        MoveClass.BRILLIANT -> MoveQuality.Brilliant
        MoveClass.GREAT -> MoveQuality.Great
        MoveClass.BEST -> MoveQuality.Best
        MoveClass.EXCELLENT -> MoveQuality.Excellent
        MoveClass.GOOD -> MoveQuality.Good
        MoveClass.INACCURACY -> MoveQuality.Inaccuracy
        MoveClass.MISTAKE -> MoveQuality.Mistake
        MoveClass.MISS -> MoveQuality.Miss
        MoveClass.BLUNDER -> MoveQuality.Blunder
    }
}

/** The same engine-backed explanation used in Review, from the learner's side. */
internal fun lessonExplanation(context: MoveContext, arabic: Boolean, hideAnswer: Boolean = false): MoveExplanation {
    // Before the learner asks for more, keep the lesson's answer out of the preview.
    val safeContext = if (!hideAnswer) context else context.copy(
        bestLine = emptyList(),
        facts = context.facts.mapNotNull { fact ->
            when {
                fact is EngineFact -> fact.copy(best = null)
                fact is TacticFact && fact.role == Role.MISSED -> null
                fact is HangingPieceFact && fact.role == Role.MISSED -> null
                fact is PvCauseFact && fact.role == Role.MISSED -> null
                else -> fact
            }
        },
    )
    return MoveExplainer(TemplateCoach(if (arabic) CoachLanguage.AR else CoachLanguage.EN)).explain(safeContext)
}

/**
 * Arrows for a position: on your turn your best move (unless [hideMine]) and what the opponent threatens; on the
 * opponent's turn their best move, drawn differently.
 */
fun labArrows(fen: String, read: LabEval, you: Side, hideMine: Boolean = false): List<ArrowUi> {
    val pos = Position.fromFen(fen)
    fun arrow(uci: String?, type: ArrowType) = uci?.let(Move::parse)?.let { ArrowUi(it.from, it.to, type) }
    return if (pos.sideToMove == you) {
        listOfNotNull(arrow(read.best.takeUnless { hideMine }, ArrowType.BEST), arrow(read.threat, ArrowType.THREAT))
    } else listOfNotNull(arrow(read.best, ArrowType.OPPONENT))
}

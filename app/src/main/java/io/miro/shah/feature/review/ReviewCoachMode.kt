package io.miro.shah.feature.review

import io.miro.shah.core.analysis.Thresholds
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.coachmode.MoveContext
import io.miro.shah.core.coach.coachmode.ShownLine
import io.miro.shah.core.coach.coachmode.TryResult
import io.miro.shah.core.coach.coachmode.Verdict

/** Review labels (Shah 9 + chesskey 10) as the coach's verdicts. */
fun MoveLabel.toVerdict(): Verdict = when (this) {
    MoveLabel.BRILLIANT -> Verdict.BRILLIANT
    MoveLabel.GREAT -> Verdict.GREAT
    MoveLabel.BEST -> Verdict.BEST
    MoveLabel.EXCELLENT -> Verdict.EXCELLENT
    MoveLabel.GOOD -> Verdict.GOOD
    MoveLabel.BOOK -> Verdict.BOOK
    MoveLabel.INACCURACY -> Verdict.INACCURACY
    MoveLabel.MISTAKE -> Verdict.MISTAKE
    MoveLabel.MISS -> Verdict.MISS
    MoveLabel.BLUNDER -> Verdict.BLUNDER
}

/** Verdict → the badge the board draws (FORCED has no badge of its own). */
fun Verdict.toLabel(): MoveLabel? = when (this) {
    Verdict.BRILLIANT -> MoveLabel.BRILLIANT
    Verdict.GREAT -> MoveLabel.GREAT
    Verdict.BEST -> MoveLabel.BEST
    Verdict.EXCELLENT -> MoveLabel.EXCELLENT
    Verdict.GOOD -> MoveLabel.GOOD
    Verdict.BOOK -> MoveLabel.BOOK
    Verdict.INACCURACY -> MoveLabel.INACCURACY
    Verdict.MISTAKE -> MoveLabel.MISTAKE
    Verdict.MISS -> MoveLabel.MISS
    Verdict.BLUNDER -> MoveLabel.BLUNDER
    Verdict.FORCED -> null
}

/** What the coach may use about a review move: stored label, facts, best line and win chances only. */
fun ReviewGame.coachContext(p: ReviewPly): MoveContext? {
    val label = p.label ?: return null
    val forced = runCatching { Position.fromFen(p.fenBefore).legalMoves().size == 1 }.getOrDefault(false)
    return MoveContext(
        fenBefore = p.fenBefore, uci = p.uci, verdict = if (forced) Verdict.FORCED else label.toVerdict(), facts = p.facts,
        bestLine = p.bestLine.ifEmpty { listOfNotNull(p.bestUci) }, winBest = p.winBest, winPlayed = p.winPlayed,
        you = header.mySide, opening = header.opening.takeIf { label == MoveLabel.BOOK },
    )
}

/** Badge for a tried move from its loss (win %, mover's view), with the same thresholds as the analysis. */
fun labelForLoss(loss: Double?): MoveLabel? = when {
    loss == null -> null
    loss >= Thresholds.BLUNDER -> MoveLabel.BLUNDER
    loss >= Thresholds.MISTAKE -> MoveLabel.MISTAKE
    loss >= Thresholds.INACCURACY -> MoveLabel.INACCURACY
    loss >= Thresholds.EXCELLENT -> MoveLabel.GOOD
    loss > Thresholds.BEST -> MoveLabel.EXCELLENT
    else -> MoveLabel.BEST
}

/** The engine's judgement of a try, as the dialog's [TryResult]. */
fun Judgement.toTry(uci: String, gameUci: String?, reason: String?): TryResult = when (kind) {
    Judgement.Kind.FOUND -> TryResult(uci, TryResult.Kind.BEST)
    Judgement.Kind.ALSO_GOOD -> TryResult(uci, TryResult.Kind.GOOD)
    Judgement.Kind.WRONG -> if (uci == gameUci) TryResult(uci, TryResult.Kind.SAME_AS_GAME, replyUci, reason)
        else TryResult(uci, TryResult.Kind.WRONG, replyUci, reason)
    Judgement.Kind.NOT_BEST_UNCHECKED -> TryResult(uci, TryResult.Kind.UNCHECKED)
}

/** A shown line being played on the board ([index] 0 = the start position). */
data class LinePlayback(val forPly: Int, val line: ShownLine, val index: Int, val auto: Boolean = false) {
    val fen: String get() = if (index == 0) line.startFen else line.steps[index - 1].fenAfter
    val lastMove: Move? get() = line.steps.getOrNull(index - 1)?.let { Move.parse(it.uci) }
    val step get() = line.steps.getOrNull(index - 1)
    val atEnd: Boolean get() = index >= line.steps.size
}

/** The side to move in a FEN (for the movable side of the dialog board). */
fun sideToMove(fen: String): Side = Position.fromFen(fen).sideToMove

package io.miro.shah.core.analysis

import io.miro.shah.core.chess.Side
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sqrt
import kotlinx.serialization.Serializable

/**
 * Win chance (0–100) from an engine score. Ported from chesskey Build 58 `analysis/EngineJudgment.points`
 * (the logistic Lichess uses, slope 0.00368208, centipawns clamped to ±4000; a forced mate counts as 100/0).
 */
object WinChance {
    const val SLOPE = 0.00368208

    /**
     * Version tag for the R6 Chess.com CAPS2 calibrated accuracy model (`cutoff_pow_sqrt_2p`).
     *
     * Calibration provenance (`tools/calibration/calibrate_accuracy.py`, `docs/NOTES-wave49.md`):
     * - Dataset: 60 public reviewed standard games of `alidaram9` (40 older train / 20 untouched newest holdout).
     * - Engine: Windows Stockfish 19, MultiPV 3, depth 12 (Android ships pinned Stockfish 15.1 NNUE).
     * - Owner-side MAE vs Chess.com CAPS2: Train 2.40 (5-fold CV 2.57), untouched Holdout 6.26
     *   (improved from pre-R6 baseline Train 8.31, Holdout 11.19).
     */
    const val ACCURACY_MODEL_VERSION = "r6-caps2-v1"

    /** Win-chance loss (percentage points) where per-move accuracy reaches 0.0 (near `Thresholds.BLUNDER`). */
    const val ACCURACY_LOSS_ZERO = 21.516921

    /** Power decay exponent for per-move accuracy on `[0, ACCURACY_LOSS_ZERO]`. */
    const val ACCURACY_LOSS_EXPONENT = 0.746844

    fun white(score: Score): Double = when (score) {
        is Score.Mate -> if (score.white > 0) 100.0 else 0.0
        is Score.Cp -> 100 / (1 + exp(-SLOPE * score.white.coerceIn(-4000, 4000)))
    }

    fun forSide(score: Score, side: Side): Double = white(score).let { if (side == Side.WHITE) it else 100 - it }

    /**
     * Per-move accuracy (0–100) from win-chance loss (0–100 scale), calibrated for Chess.com CAPS2
     * parity ([ACCURACY_MODEL_VERSION]): `100 * (1 - (loss / ACCURACY_LOSS_ZERO)^ACCURACY_LOSS_EXPONENT)`
     * clamped to `[0.0, 100.0]`.
     *
     * Guaranteed invariants: `moveAccuracy(0.0) == 100.0`, monotonically non-increasing for `loss >= 0.0`,
     * bounded in `[0.0, 100.0]`, and finite for all inputs (including `NaN` and infinities).
     */
    fun moveAccuracy(loss: Double): Double {
        if (loss.isNaN()) return 0.0
        if (loss <= 0.0) return 100.0
        if (!loss.isFinite() || loss >= ACCURACY_LOSS_ZERO) return 0.0
        val ratio = loss / ACCURACY_LOSS_ZERO
        return (100.0 * (1.0 - ratio.pow(ACCURACY_LOSS_EXPONENT))).coerceIn(0.0, 100.0)
    }
}

/**
 * Move classes. BRILLIANT is only given for a board-verified sacrifice that is also the engine's choice
 * (see [Thresholds]). GREAT is the only good move: the engine's choice with a gap of at least [Thresholds.GREAT_GAP]
 * to its second line (COACH-BRAIN §2.1, B600 value). MISS means a winning chance the opponent had just allowed was not taken, and the
 * analysis can name it (a verified tactic or a forced mate).
 */
@Serializable
enum class MoveClass { BRILLIANT, GREAT, BEST, EXCELLENT, GOOD, INACCURACY, MISTAKE, MISS, BLUNDER;
    val isError: Boolean get() = this == INACCURACY || this == MISTAKE || this == MISS || this == BLUNDER
}

/** Win-chance thresholds (mover's point of view, 0–100 scale), from chesskey `EngineJudgment.grade`. */
object Thresholds {
    /** Played move counts as best when it is the engine's first line or loses at most this much. */
    const val BEST = 0.5
    const val EXCELLENT = 2.0
    const val GOOD = 5.0          // loss < 5: good; ≥ 5: inaccuracy
    const val INACCURACY = 5.0
    const val MISTAKE = 10.0      // ≥ 10: mistake
    const val BLUNDER = 20.0      // ≥ 20: blunder

    /** A miss needs a winning best line (≥ this) that the played move fails to keep (≤ WINNING - 7). */
    const val WINNING = 64.0
    /** The chance is "new" when best play gained this much over the position before the opponent's move. */
    const val CHANCE_GAIN = 8.0

    /** Brilliant: loss at most this, position after at least BRILLIANT_MIN_AFTER, before at most BRILLIANT_MAX_BEFORE. */
    const val BRILLIANT_MAX_LOSS = 1.0
    const val BRILLIANT_MIN_AFTER = 45.0
    const val BRILLIANT_MAX_BEFORE = 90.0

    /** Great ("only move"): the second-best line keeps at least this much less (win %, mover's view). */
    const val GREAT_GAP = 15.0
}

/** Everything [classify] needs about one decision; all win chances are from the mover's point of view. */
data class Decision(
    val loss: Double,
    val playedIsTop: Boolean,
    val winBest: Double,
    val winPlayed: Double,
    /** Best-play win chance for this side before the opponent's previous move (null at the first move). */
    val winBeforeOpponentMove: Double?,
    /** Best line is a forced mate for the mover. */
    val bestIsMate: Boolean,
    /** The played move lets the opponent force mate. */
    val playedAllowsMate: Boolean,
    /** A named, verified chance existed (a tactic or mate found in the best line). */
    val namedChance: Boolean,
    /** Board-verified sacrifice along the played line (see [Sacrifice]). */
    val sacrifice: Boolean,
    /** Win-chance gap between the engine's first and second line (null: no second line known). */
    val secondBestGap: Double? = null,
    /** Not an "only move" even with a big gap: a recapture, ≤ 2 legal moves, checkmate itself, or taking a free piece (≥ 3). */
    val onlyMoveExcluded: Boolean = false,
)

object Classifier {
    fun classify(d: Decision): MoveClass {
        val gained = d.winBeforeOpponentMove != null && d.winBest - d.winBeforeOpponentMove >= Thresholds.CHANCE_GAIN
        val missed = d.namedChance && (gained || d.bestIsMate) && d.winBest >= Thresholds.WINNING &&
            d.winPlayed <= Thresholds.WINNING - 7 && d.loss >= Thresholds.MISTAKE && !d.playedAllowsMate &&
            (d.winBeforeOpponentMove == null || d.winPlayed >= d.winBeforeOpponentMove - 8)
        return when {
            d.loss >= Thresholds.BLUNDER && (!missed || d.winPlayed < 42) -> MoveClass.BLUNDER
            missed -> MoveClass.MISS
            d.loss >= Thresholds.MISTAKE -> MoveClass.MISTAKE
            d.loss >= Thresholds.INACCURACY -> MoveClass.INACCURACY
            d.sacrifice && d.loss <= Thresholds.BRILLIANT_MAX_LOSS && d.winPlayed >= Thresholds.BRILLIANT_MIN_AFTER &&
                d.winBest <= Thresholds.BRILLIANT_MAX_BEFORE -> MoveClass.BRILLIANT
            d.playedIsTop && !d.onlyMoveExcluded && (d.secondBestGap ?: 0.0) >= Thresholds.GREAT_GAP -> MoveClass.GREAT
            d.playedIsTop || d.loss <= Thresholds.BEST -> MoveClass.BEST
            d.loss < Thresholds.EXCELLENT -> MoveClass.EXCELLENT
            else -> MoveClass.GOOD
        }
    }
}

/**
 * Game accuracy (0–100), calibrated alongside [WinChance.moveAccuracy] ([MODEL_VERSION]).
 *
 * Aggregates per-move accuracies with the unweighted square-root power mean
 * `(mean(sqrt(acc_i)))^2`, which smoothly penalizes blunders (`acc_i = 0.0`) without
 * collapsing game accuracy like a harmonic mean and preserves exact `100.0` for zero-loss play.
 *
 * Calibration provenance (`tools/calibration/calibrate_accuracy.py`, `docs/NOTES-wave49.md`):
 * 60 reviewed games of `alidaram9` (40 older train / 20 untouched newest holdout), Stockfish 19
 * MultiPV 3 depth 12; untouched holdout owner MAE 6.26 vs 11.19 pre-R6 baseline.
 */
object Accuracy {
    const val MODEL_VERSION = WinChance.ACCURACY_MODEL_VERSION

    /** [moves] = (ply, accuracy) of one player's scored moves; [graph] = White win chance at positions 0..n (retained for API compatibility). */
    fun game(moves: List<Pair<Int, Double>>, graph: List<Double?>, minMoves: Int = 1): Double? {
        if (moves.isEmpty() || moves.size < minMoves) return null
        @Suppress("UNUSED_VARIABLE")
        val graphSize = graph.size
        var rootSum = 0.0
        for ((_, rawAcc) in moves) {
            val acc = if (rawAcc.isFinite()) rawAcc.coerceIn(0.0, 100.0) else 0.0
            rootSum += sqrt(acc)
        }
        val rootMean = rootSum / moves.size
        return (rootMean * rootMean).coerceIn(0.0, 100.0)
    }
}

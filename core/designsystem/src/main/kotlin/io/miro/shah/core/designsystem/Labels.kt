package io.miro.shah.core.designsystem

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.miro.shah.core.chess.Piece
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Side
import io.miro.shah.core.designsystem.board.BoardCastle
import io.miro.shah.core.designsystem.board.BoardSpeechNames
import io.miro.shah.core.designsystem.board.SpokenBoardMove
import io.miro.shah.core.designsystem.components.Evaluation
import io.miro.shah.core.designsystem.components.shortLabel
import kotlin.math.abs

/** Unicode LTR isolate (U+2066 … U+2069): SAN, numbers, usernames inside RTL text (DESIGN-SYSTEM §10). */
fun ltrIsolate(text: String): String = "⁦$text⁩"

/**
 * Formats an engine evaluation for inline text in both English and Arabic (DESIGN-SYSTEM §10):
 * returns `ltrIsolate("+1.4")`, `ltrIsolate("−0.8")` (U+2212 minus), `ltrIsolate("+12")`,
 * `ltrIsolate("0.0")`, `ltrIsolate("M3")`, or `ltrIsolate("−M3")`. Returns `""` when neither [cp]
 * nor a non-zero [mate] is present.
 */
fun formatEval(cp: Int?, mate: Int?): String = when {
    mate != null && mate != 0 -> ltrIsolate(if (mate > 0) "M$mate" else "−M${abs(mate)}")
    cp != null -> ltrIsolate(Evaluation.Cp(cp).shortLabel())
    else -> ""
}

/** Formats an [Evaluation] with LTR bidi isolation for inline text (coach copy, summaries, captions). */
fun Evaluation.formatted(): String = when (this) {
    is Evaluation.Cp -> formatEval(centipawns, null)
    is Evaluation.Mate -> formatEval(null, moves)
}

/**
 * Formats a signed integer (material advantage, rating/accuracy delta) using true minus (U+2212)
 * and LTR isolation so the sign never detaches or flips in Arabic RTL.
 */
fun formatSignedNumber(value: Int): String = ltrIsolate(
    when {
        value > 0 -> "+$value"
        value < 0 -> "−${abs(value)}"
        else -> "0"
    },
)

/** CLDR Arabic plural categories (zero, one, two, few, many, other). */
enum class ArabicPluralCategory { Zero, One, Two, Few, Many, Other }

/** Returns the CLDR Arabic plural category for non-negative integer [count] (uses `abs(count)`). */
fun arabicPluralCategory(count: Int): ArabicPluralCategory {
    val n = abs(count)
    val mod100 = n % 100
    return when {
        n == 0 -> ArabicPluralCategory.Zero
        n == 1 -> ArabicPluralCategory.One
        n == 2 -> ArabicPluralCategory.Two
        mod100 in 3..10 -> ArabicPluralCategory.Few
        mod100 in 11..99 -> ArabicPluralCategory.Many
        else -> ArabicPluralCategory.Other
    }
}

/** Plural-aware move count ("1 move" / "5 moves" / «نقلة واحدة» / «نقلتان» / «5 نقلات»). */
@Composable
fun formatMoveCount(count: Int): String = pluralStringResource(R.plurals.count_moves, count, count)

/** Non-composable plural-aware move count helper. */
fun formatMoveCount(context: Context, count: Int): String =
    context.resources.getQuantityString(R.plurals.count_moves, count, count)

/** Plural-aware key-moment count ("1 moment" / "3 moments" / «لحظة واحدة» / «لحظتان» / «3 لحظات»). */
@Composable
fun formatMomentCount(count: Int): String = pluralStringResource(R.plurals.count_moments, count, count)

/** Non-composable plural-aware key-moment count helper. */
fun formatMomentCount(context: Context, count: Int): String =
    context.resources.getQuantityString(R.plurals.count_moments, count, count)

/** Plural-aware day count ("1 day" / "5 days" / «يوم واحد» / «يومان» / «5 أيام» / «11 يوماً»). */
@Composable
fun formatDayCount(count: Int): String = pluralStringResource(R.plurals.count_days, count, count)

/** Non-composable plural-aware day count helper. */
fun formatDayCount(context: Context, count: Int): String =
    context.resources.getQuantityString(R.plurals.count_days, count, count)

/** Plural-aware review position count ("1 position" / "3 positions" / «موقف واحد» / «3 مواقف»). */
@Composable
fun formatPositionCount(count: Int): String = pluralStringResource(R.plurals.count_positions, count, count)

/** Non-composable plural-aware review position count helper. */
fun formatPositionCount(context: Context, count: Int): String =
    context.resources.getQuantityString(R.plurals.count_positions, count, count)

/** Plural-aware puzzle count ("1 puzzle" / "3 puzzles" / «لغز واحد» / «3 ألغاز»). */
@Composable
fun formatPuzzleCount(count: Int): String = pluralStringResource(R.plurals.count_puzzles, count, count)

/** Non-composable plural-aware puzzle count helper. */
fun formatPuzzleCount(context: Context, count: Int): String =
    context.resources.getQuantityString(R.plurals.count_puzzles, count, count)

/** Plural-aware game count ("1 game" / "5 games" / «مباراة واحدة» / «5 مباريات»). */
@Composable
fun formatGameCount(count: Int): String = pluralStringResource(R.plurals.count_games, count, count)

/** Non-composable plural-aware game count helper. */
fun formatGameCount(context: Context, count: Int): String =
    context.resources.getQuantityString(R.plurals.count_games, count, count)

/** Plural-aware mistake count ("1 mistake" / "3 mistakes" / «خطأ واحد» / «3 أخطاء»). */
@Composable
fun formatMistakeCount(count: Int): String = pluralStringResource(R.plurals.count_mistakes, count, count)

/** Non-composable plural-aware mistake count helper. */
fun formatMistakeCount(context: Context, count: Int): String =
    context.resources.getQuantityString(R.plurals.count_mistakes, count, count)

/** Plural-aware pattern count ("1 pattern" / "3 patterns" / «نمط واحد» / «3 أنماط»). */
@Composable
fun formatPatternCount(count: Int): String = pluralStringResource(R.plurals.count_patterns, count, count)

/** Non-composable plural-aware pattern count helper. */
fun formatPatternCount(context: Context, count: Int): String =
    context.resources.getQuantityString(R.plurals.count_patterns, count, count)

/** Plural-aware week count ("1 week" / "3 weeks" / «أسبوع واحد» / «3 أسابيع»). */
@Composable
fun formatWeekCount(count: Int): String = pluralStringResource(R.plurals.count_weeks, count, count)

/** Non-composable plural-aware week count helper. */
fun formatWeekCount(context: Context, count: Int): String =
    context.resources.getQuantityString(R.plurals.count_weeks, count, count)

/** Plural-aware month count ("1 month" / "3 months" / «شهر واحد» / «3 أشهر»). */
@Composable
fun formatMonthCount(count: Int): String = pluralStringResource(R.plurals.count_months, count, count)

/** Non-composable plural-aware month count helper. */
fun formatMonthCount(context: Context, count: Int): String =
    context.resources.getQuantityString(R.plurals.count_months, count, count)

@get:StringRes
val MoveQuality.labelRes: Int
    get() = when (this) {
        MoveQuality.Brilliant -> R.string.move_quality_brilliant
        MoveQuality.Great -> R.string.move_quality_great
        MoveQuality.Best -> R.string.move_quality_best
        MoveQuality.Excellent -> R.string.move_quality_excellent
        MoveQuality.Good -> R.string.move_quality_good
        MoveQuality.Book -> R.string.move_quality_book
        MoveQuality.Inaccuracy -> R.string.move_quality_inaccuracy
        MoveQuality.Mistake -> R.string.move_quality_mistake
        MoveQuality.Miss -> R.string.move_quality_miss
        MoveQuality.Blunder -> R.string.move_quality_blunder
    }

@Composable
fun MoveQuality.label(): String = stringResource(labelRes)

@get:StringRes
val BoardTheme.labelRes: Int
    get() = when (id) {
        "walnut" -> R.string.board_theme_walnut
        "slate" -> R.string.board_theme_slate
        "contrast" -> R.string.board_theme_contrast
        else -> R.string.board_theme_lapis
    }

@get:StringRes
val ArrowKind.labelRes: Int?
    get() = when (this) {
        ArrowKind.Best -> R.string.arrow_best
        ArrowKind.Played -> R.string.arrow_played
        ArrowKind.Threat -> R.string.arrow_threat
        ArrowKind.Idea -> R.string.arrow_idea
        ArrowKind.ObservedOpponent -> R.string.arrow_observed_opponent
        ArrowKind.Population -> R.string.arrow_population
        ArrowKind.ObservedField -> R.string.arrow_observed_field
        ArrowKind.Danger -> R.string.arrow_danger
        ArrowKind.OpponentBest -> R.string.arrow_opponent_best
        ArrowKind.User -> null
    }

@get:StringRes
val PieceKind.labelRes: Int
    get() = when (this) {
        PieceKind.KING -> R.string.piece_king
        PieceKind.QUEEN -> R.string.piece_queen
        PieceKind.ROOK -> R.string.piece_rook
        PieceKind.BISHOP -> R.string.piece_bishop
        PieceKind.KNIGHT -> R.string.piece_knight
        PieceKind.PAWN -> R.string.piece_pawn
    }

@get:StringRes
val Side.colorLabelRes: Int get() = if (this == Side.WHITE) R.string.color_white else R.string.color_black

@get:StringRes
val Side.nameRes: Int get() = if (this == Side.WHITE) R.string.side_white else R.string.side_black

/**
 * TalkBack label for a square: "e4, white knight" / «e4، حصان أبيض» (word order comes from the
 * string resource). The square name is always Latin (notation never translates).
 */
fun squareLabel(context: Context, square: Int, piece: Piece?): String {
    val arabic = isArabic(context)
    val name = BoardSpeechNames.coordinate(square, arabic)
    return if (piece == null) context.getString(R.string.a11y_square_empty, name)
    else context.getString(R.string.a11y_square_piece, name, BoardSpeechNames.piece(piece, arabic))
}

internal fun moveAnnouncement(context: Context, move: SpokenBoardMove): String {
    val arabic = isArabic(context)
    val side = context.getString(move.piece.side.nameRes)
    val piece = BoardSpeechNames.kind(move.piece.kind, arabic)
    val target = BoardSpeechNames.coordinate(move.to, arabic)
    val base = when (move.castle) {
        BoardCastle.KingSide -> context.getString(R.string.a11y_castle_short, side)
        BoardCastle.QueenSide -> context.getString(R.string.a11y_castle_long, side)
        null -> context.getString(
            if (move.capture) R.string.a11y_move_announce_capture else R.string.a11y_move_announce,
            side, piece, target,
        )
    }
    val separator = context.getString(R.string.a11y_board_separator)
    return buildString {
        append(base)
        move.promotion?.let {
            append(separator)
            append(context.getString(R.string.a11y_board_promotion, BoardSpeechNames.kind(it, arabic)))
        }
        if (move.check) {
            append(separator)
            append(context.getString(if (move.mate) R.string.a11y_checkmate_suffix else R.string.a11y_check_suffix))
        }
    }
}

internal fun isArabic(context: Context): Boolean =
    context.resources.configuration.locales[0].language == "ar"

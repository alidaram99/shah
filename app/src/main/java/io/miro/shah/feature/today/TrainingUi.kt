package io.miro.shah.feature.today

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.miro.shah.R
import io.miro.shah.core.analysis.Motif
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Position
import io.miro.shah.core.designsystem.ArrowKind
import io.miro.shah.core.designsystem.MoveQuality
import io.miro.shah.core.designsystem.board.BoardAnimation
import io.miro.shah.core.designsystem.board.BoardArrow
import io.miro.shah.core.designsystem.board.BoardBadge
import io.miro.shah.core.designsystem.board.BoardDecorations
import io.miro.shah.core.designsystem.board.BoardPosition
import io.miro.shah.core.designsystem.board.ChessBoardState
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.feature.puzzles.PuzzleThemes
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/*
 * Small UI helpers shared by the training screens (Today, Moment trainer, Puzzles, Me, Coach).
 * Numbers are always passed to string resources as Western-digit strings (DECISIONS Q3): `%d` would localise
 * digits in Arabic, so our strings use `%s`.
 */

private fun norm(args: Array<out Any?>): Array<Any> = args.map { a ->
    when (a) {
        null -> ""
        is Int, is Long -> a.toString()
        else -> a
    }
}.toTypedArray()

@Composable
fun tr(id: Int, vararg args: Any?): String = if (args.isEmpty()) stringResource(id) else stringResource(id, *norm(args))

@Composable
fun trPlural(id: Int, count: Int, vararg args: Any?): String = pluralStringResource(id, count, *norm(args))

/** SAN / squares inside text never reorder in RTL. */
fun san(s: String): String = ltrIsolate(s)

/** P1-9: a SAN chip in coach text that has no natural target on this screen (the move is not in a game being browsed). */
val NoSanAction: (String) -> Unit = {}

@Composable
fun isArabicUi(): Boolean = LocalConfiguration.current.locales[0].language == "ar"

@Composable
fun timeClassLabel(timeClass: String?): String = tr(
    when (timeClass) {
        "rapid" -> R.string.today_time_rapid
        "blitz" -> R.string.today_time_blitz
        "bullet" -> R.string.today_time_bullet
        "daily" -> R.string.today_time_daily
        else -> R.string.today_time_other
    },
)

/** "3 Dec" in the UI language, Western digits. */
@Composable
fun shortDate(ms: Long?): String? {
    ms ?: return null
    val locale = LocalConfiguration.current.locales[0]
    return remember(ms, locale) {
        DateTimeFormatter.ofPattern("d MMM", locale).format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
    }
}

/** "Saturday, 6 December". */
@Composable
fun longDate(ms: Long): String {
    val locale = LocalConfiguration.current.locales[0]
    return remember(ms / 86_400_000L, locale) {
        DateTimeFormatter.ofPattern("EEEE، d MMMM".takeIf { locale.language == "ar" } ?: "EEEE, d MMMM", locale)
            .format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
    }
}

@Composable
fun themeName(theme: String): String = PuzzleThemes.nameRes(theme)?.let { tr(it) } ?: PuzzleThemes.fallback(theme)

@Composable
fun opponentLine(opponent: String?, rating: Int?): String = when {
    opponent == null -> tr(R.string.today_vs_unknown)
    rating != null -> tr(R.string.today_vs_rating, ltrIsolate(opponent), rating)
    else -> tr(R.string.today_vs, ltrIsolate(opponent))
}

@Composable
fun hookText(hook: MomentHook): String = when (hook) {
    is MomentHook.LostPiece -> tr(R.string.today_hook_lost_piece, tr(
        when (hook.piece) {
            PieceKind.PAWN -> R.string.today_piece_a_pawn
            PieceKind.KNIGHT -> R.string.today_piece_a_knight
            PieceKind.BISHOP -> R.string.today_piece_a_bishop
            PieceKind.ROOK -> R.string.today_piece_a_rook
            PieceKind.QUEEN -> R.string.today_piece_a_queen
            PieceKind.KING -> R.string.today_piece_a_king
        },
    ))
    is MomentHook.MissedTactic -> tr(R.string.today_hook_missed_tactic, tr(
        when (hook.motif) {
            Motif.FORK -> R.string.today_motif_fork
            Motif.PIN -> R.string.today_motif_pin
            Motif.SKEWER -> R.string.today_motif_skewer
            Motif.DISCOVERED_ATTACK -> R.string.today_motif_discovered
            Motif.BACK_RANK_MATE -> R.string.today_motif_back_rank
            Motif.MATE_IN_1 -> R.string.today_motif_mate1
            Motif.MATE_IN_2 -> R.string.today_motif_mate2
            Motif.TRAPPED_PIECE -> R.string.today_motif_trapped
            Motif.HANGING_PIECE -> R.string.today_motif_hanging
            Motif.WINS_MATERIAL -> R.string.today_motif_material
        },
    ))
    MomentHook.MissedThreat -> tr(R.string.today_hook_missed_threat)
    MomentHook.MissedWin -> tr(R.string.today_hook_missed_win)
    MomentHook.Generic -> tr(R.string.today_hook_generic)
}

fun BoardUi.decorations(): BoardDecorations = BoardDecorations(
    arrows = arrows.map { BoardArrow(it.from, it.to, when (it.type) { ArrowType.BEST -> ArrowKind.Best; ArrowType.THREAT -> ArrowKind.Threat; ArrowType.PLAYED -> ArrowKind.Played; ArrowType.OPPONENT -> ArrowKind.OpponentBest }) },
    hint = hintSquare,
    badge = badge?.let { (sq, b) -> BoardBadge(sq, when (b) { BadgeType.BEST -> MoveQuality.Best; BadgeType.EXCELLENT -> MoveQuality.Excellent; BadgeType.MISTAKE -> MoveQuality.Mistake }) },
)

fun BoardMotion.animation(): BoardAnimation = when (this) {
    BoardMotion.USER -> BoardAnimation.UserTap
    BoardMotion.OPPONENT -> BoardAnimation.Opponent
    BoardMotion.UNDO -> BoardAnimation.Undo
    BoardMotion.STEP -> BoardAnimation.ReviewStep
    BoardMotion.NONE -> BoardAnimation.None
}

/** Applies a [BoardUi] to the board state whenever its version changes. */
@Composable
fun SyncBoard(state: ChessBoardState, board: BoardUi) {
    LaunchedEffect(board.version, board.fen) {
        val pos = BoardPosition.fromFen(board.fen) ?: return@LaunchedEffect
        val withCheck = runCatching { BoardPosition.fromPosition(Position.fromFen(board.fen)) }.getOrDefault(pos)
        state.setPosition(withCheck, board.lastMoveUci?.let(Move::parse), board.motion.animation())
    }
}

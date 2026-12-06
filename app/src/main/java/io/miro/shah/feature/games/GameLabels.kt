package io.miro.shah.feature.games

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import io.miro.shah.R
import io.miro.shah.core.chess.Piece
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.designsystem.MoveQuality
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.feature.review.GameOutcome
import io.miro.shah.feature.review.GameSourceKind
import io.miro.shah.feature.review.MoveLabel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Labels shared by My games, Review and Play (strings live in strings.xml). */
object GameLabels {
    /** Chess.com time control ("600+5", "180", "1/86400", "-") → "10+5", "3+0", "1d", null. */
    fun timeControl(tc: String?): String? {
        val t = tc?.trim().orEmpty()
        if (t.isEmpty() || t == "-" || t == "?") return null
        if (t.startsWith("1/")) return t.removePrefix("1/").toLongOrNull()?.let { "${it / 86_400}d" }
        val base = t.substringBefore('+').toLongOrNull() ?: return null
        val inc = t.substringAfter('+', "0").toLongOrNull() ?: 0
        val minutes = if (base % 60 == 0L) "${base / 60}" else "%.1f".format(Locale.ROOT, base / 60.0).trimEnd('0').trimEnd('.')
        return "$minutes+$inc"
    }

    fun quality(label: MoveLabel): MoveQuality = when (label) {
        MoveLabel.BRILLIANT -> MoveQuality.Brilliant
        MoveLabel.GREAT -> MoveQuality.Great
        MoveLabel.BEST -> MoveQuality.Best
        MoveLabel.EXCELLENT -> MoveQuality.Excellent
        MoveLabel.GOOD -> MoveQuality.Good
        MoveLabel.BOOK -> MoveQuality.Book
        MoveLabel.INACCURACY -> MoveQuality.Inaccuracy
        MoveLabel.MISTAKE -> MoveQuality.Mistake
        MoveLabel.MISS -> MoveQuality.Miss
        MoveLabel.BLUNDER -> MoveQuality.Blunder
    }

    /** Pieces each side has captured (by comparing with the full set; promotions clamp at zero) + material balance for White. */
    fun captured(fen: String): Captured {
        val pos = runCatching { Position.fromFen(fen) }.getOrNull() ?: return Captured(emptyList(), emptyList(), 0)
        val full = mapOf(PieceKind.QUEEN to 1, PieceKind.ROOK to 2, PieceKind.BISHOP to 2, PieceKind.KNIGHT to 2, PieceKind.PAWN to 8)
        fun missing(side: Side): List<Piece> = full.flatMap { (kind, n) ->
            val have = pos.squaresOf(side, kind).size
            List((n - have).coerceAtLeast(0)) { Piece(side, kind) }
        }
        fun material(side: Side) = PieceKind.entries.filter { it != PieceKind.KING }.sumOf { pos.squaresOf(side, it).size * it.value }
        return Captured(byWhite = missing(Side.BLACK), byBlack = missing(Side.WHITE), whiteBalance = material(Side.WHITE) - material(Side.BLACK))
    }

    data class Captured(val byWhite: List<Piece>, val byBlack: List<Piece>, val whiteBalance: Int) {
        fun by(side: Side) = if (side == Side.WHITE) byWhite else byBlack
        fun advantage(side: Side) = (if (side == Side.WHITE) whiteBalance else -whiteBalance).coerceAtLeast(0)
    }

    /** Opponent name of a Shah practice game stored as "Engine L4" → level 4. */
    fun engineLevel(name: String?): Int? = name?.let { Regex("^Engine L(\\d+)$").matchEntire(it.trim()) }?.groupValues?.get(1)?.toIntOrNull()
}

@Composable
@ReadOnlyComposable
fun timeClassLabel(timeClass: String?): String = stringResource(
    when (timeClass?.lowercase()) {
        "rapid" -> R.string.games_time_rapid
        "blitz" -> R.string.games_time_blitz
        "bullet" -> R.string.games_time_bullet
        "daily" -> R.string.games_time_daily
        "classical" -> R.string.games_time_classical
        else -> R.string.games_time_none
    },
)

@Composable
@ReadOnlyComposable
fun outcomeWord(o: GameOutcome?): String? = o?.let {
    stringResource(when (it) { GameOutcome.WIN -> R.string.games_result_win; GameOutcome.LOSS -> R.string.games_result_loss; GameOutcome.DRAW -> R.string.games_result_draw })
}

@Composable
@ReadOnlyComposable
fun sourceLabel(s: GameSourceKind): String = stringResource(
    when (s) {
        GameSourceKind.CHESSCOM -> R.string.games_source_chesscom; GameSourceKind.CHESSKEY -> R.string.games_source_chesskey
        GameSourceKind.SHAH -> R.string.games_source_shah; GameSourceKind.PGN -> R.string.games_source_pgn
        GameSourceKind.EXAMPLE -> R.string.games_source_example
    },
)

/** Opponent display name: engine games are localised, names are LTR-isolated. */
@Composable
@ReadOnlyComposable
fun opponentName(name: String?): String {
    val level = GameLabels.engineLevel(name)
    return when {
        level != null -> stringResource(R.string.games_engine_level, level)
        name.isNullOrBlank() -> stringResource(R.string.games_unknown_opponent)
        else -> ltrIsolate(name)
    }
}

@Composable
fun dayLabel(ms: Long?, zone: ZoneId = ZoneId.systemDefault()): String? {
    ms ?: return null
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val d = Instant.ofEpochMilli(ms).atZone(zone)
    val sameYear = d.year == java.time.LocalDate.now(zone).year
    return DateTimeFormatter.ofPattern(if (sameYear) "d MMM" else "d MMM yyyy", locale).format(d)
}

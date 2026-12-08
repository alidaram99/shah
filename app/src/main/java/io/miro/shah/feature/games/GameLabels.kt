package io.miro.shah.feature.games

import androidx.annotation.StringRes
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
import io.miro.shah.feature.play.BotCatalog
import io.miro.shah.feature.play.BotPersona
import io.miro.shah.feature.play.ShadowOpponent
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
    fun engineLevel(name: String?): Int? =
        name?.let { Regex("^Engine L(\\d+)$").matchEntire(it.trim()) }?.groupValues?.get(1)?.toIntOrNull()

    /** Matches a standard PGN bot persona tag ("Layla", "Reem", …) to its [BotPersona]. */
    fun botPersona(name: String?): BotPersona? = BotCatalog.byPgnName(name)

    /** Matches a standard PGN shadow tag ("Shadow: Samer_IQ") and returns the opponent username. */
    fun shadowUsername(name: String?): String? {
        val trimmed = name?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (!trimmed.startsWith(ShadowOpponent.PGN_PREFIX, ignoreCase = true)) return null
        return trimmed.substring(ShadowOpponent.PGN_PREFIX.length).trim().takeIf { it.isNotEmpty() }
    }

    /**
     * Pure non-Compose opponent display formatter for JVM tests and consistent Arabic/English localisation.
     * Standard PGN tags stay ASCII ("Reem", "Shadow: Samer_IQ", "Engine L4") while UI renders cleanly in Arabic.
     */
    fun formatOpponentName(name: String?, arabic: Boolean): String {
        val level = engineLevel(name)
        if (level != null) return if (arabic) "المحرّك · المستوى $level" else "Engine L$level"
        val persona = botPersona(name)
        if (persona != null) return if (arabic) arabicPersonaName(persona) else persona.pgnName
        val shadow = shadowUsername(name)
        if (shadow != null) return if (arabic) "ظلّ ${ltrIsolate(shadow)}" else "${ltrIsolate(shadow)}’s shadow"
        if (name.isNullOrBlank()) return if (arabic) "خصم غير معروف" else "Unknown opponent"
        return ltrIsolate(name)
    }

    fun arabicPersonaName(persona: BotPersona): String = when (persona.id) {
        "layla" -> "ليلى"
        "tareq" -> "طارق"
        "reem" -> "ريم"
        "zaid" -> "زيد"
        "salma" -> "سلمى"
        "omar" -> "عمر"
        "harith" -> "حارث"
        else -> persona.pgnName
    }

    /** Formats an integer percentage with localized percent sign (`%` in EN, `٪` U+066A in AR) and LTR isolation. */
    fun formatPercent(value: Int, arabic: Boolean): String =
        formatPercentText(value.toString(), arabic)

    /** Formats a decimal percentage (e.g. accuracy `82.4%` / `82.4٪`) with localized percent sign and LTR isolation. */
    fun formatPercent(value: Double, arabic: Boolean, decimals: Int = 1): String =
        formatPercentText("%.${decimals}f".format(Locale.ROOT, value), arabic)

    /** Formats a pre-formatted percentage token (e.g. `"<1"`, `"58"`) with `%` (EN) or `٪` (AR) and LTR isolation. */
    fun formatPercentText(numberText: String, arabic: Boolean): String =
        ltrIsolate(if (arabic) "${numberText}٪" else "${numberText}%")
}

@StringRes
fun botPersonaNameRes(persona: BotPersona): Int = when (persona.id) {
    "layla" -> R.string.play_bot_layla_name
    "tareq" -> R.string.play_bot_tareq_name
    "reem" -> R.string.play_bot_reem_name
    "zaid" -> R.string.play_bot_zaid_name
    "salma" -> R.string.play_bot_salma_name
    "omar" -> R.string.play_bot_omar_name
    "harith" -> R.string.play_bot_harith_name
    else -> R.string.play_bot_reem_name
}

@Composable
@ReadOnlyComposable
fun formatPercent(value: Int): String =
    GameLabels.formatPercent(value, LocalConfiguration.current.locales[0]?.language == "ar")

@Composable
@ReadOnlyComposable
fun formatPercent(value: Double, decimals: Int = 1): String =
    GameLabels.formatPercent(value, LocalConfiguration.current.locales[0]?.language == "ar", decimals)

@Composable
@ReadOnlyComposable
fun formatPercentText(numberText: String): String =
    GameLabels.formatPercentText(numberText, LocalConfiguration.current.locales[0]?.language == "ar")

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

/** Opponent display name: engine levels, bot personas and shadows are localised; human names are LTR-isolated. */
@Composable
@ReadOnlyComposable
fun opponentName(name: String?): String {
    val level = GameLabels.engineLevel(name)
    val persona = GameLabels.botPersona(name)
    val shadow = GameLabels.shadowUsername(name)
    return when {
        level != null -> stringResource(R.string.games_engine_level, level)
        persona != null -> stringResource(botPersonaNameRes(persona))
        shadow != null -> stringResource(R.string.play_shadow_name, ltrIsolate(shadow))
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

package io.miro.shah.core.designsystem.board

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.miro.shah.core.designsystem.BadgeGlyph
import io.miro.shah.core.designsystem.BadgeShape
import io.miro.shah.core.designsystem.BadgeTokens
import io.miro.shah.core.designsystem.InterFamily
import io.miro.shah.core.designsystem.MoveQuality
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.label
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Glyph text size in sp for a badge of [badgeDp] diameter: Inter Bold, `max(9sp, 0.55 * badgeDp)`,
 * divided by [fontScale] so dp-sized badges do not overflow at 200% system font scale (BOARD.md §5).
 */
internal fun badgeGlyphFontSizeSp(badgeDp: Float, fontScale: Float = 1f): Float {
    val target = max(BadgeTokens.glyphMinSize.value, badgeDp * BadgeTokens.glyphSizeOfBadge)
    return target / fontScale.coerceAtLeast(0.5f)
}

/** Tight letter spacing (`-0.5sp` at 1x font scale) for two-character glyphs ("!!", "?!", "??"). */
internal fun badgeGlyphLetterSpacingSp(glyphText: String, fontScale: Float = 1f): Float =
    if (glyphText.length > 1) BadgeTokens.glyphTwoCharLetterSpacing.value / fontScale.coerceAtLeast(0.5f) else 0f

/** Resolves effective badge diameter: mini badges expand to 18dp for diamond / 8-point star shapes. */
internal fun resolveBadgeSize(quality: MoveQuality, requestedSize: Dp): Dp =
    if (requestedSize == BadgeTokens.miniSize) BadgeTokens.miniSizeFor(quality.shape) else requestedSize

/** Pre-measured glyphs for badges of one diameter (no allocation while drawing). */
@Immutable
class BadgeGlyphs internal constructor(
    val diameterPx: Float,
    private val text: Map<BadgeGlyph, TextLayoutResult>,
    private val icons: Map<BadgeGlyph, Painter>,
) {
    internal fun text(g: BadgeGlyph) = text[g]
    internal fun icon(g: BadgeGlyph) = icons[g]
}

@Composable
fun rememberBadgeGlyphs(diameterPx: Float): BadgeGlyphs {
    val measurer = rememberTextMeasurer(cacheSize = 8)
    val density = LocalDensity.current
    val check = rememberVectorPainter(ShahIcons.Check)
    val thumb = rememberVectorPainter(ShahIcons.ThumbUp)
    val dot = rememberVectorPainter(ShahIcons.SmallDot)
    val book = rememberVectorPainter(ShahIcons.BookOpen)
    val eye = rememberVectorPainter(ShahIcons.EyeOffTarget)
    return remember(diameterPx, density, measurer, check, thumb, dot, book, eye) {
        val badgeDp = with(density) { diameterPx.toDp().value }
        val fontSize = badgeGlyphFontSizeSp(badgeDp, density.fontScale).sp
        val text = BadgeGlyph.entries.filter { it.text != null }.associateWith { g ->
            val letterSpacing = badgeGlyphLetterSpacingSp(g.text!!, density.fontScale).sp
            measurer.measure(
                g.text,
                TextStyle(
                    fontFamily = InterFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = fontSize,
                    textAlign = TextAlign.Center,
                    letterSpacing = letterSpacing,
                ),
                // Glyphs are notation: "?!" must never reorder to "!?" in RTL.
                layoutDirection = LayoutDirection.Ltr,
            )
        }
        val icons = mapOf(
            BadgeGlyph.Check to check, BadgeGlyph.ThumbUp to thumb, BadgeGlyph.Dot to dot,
            BadgeGlyph.Book to book, BadgeGlyph.EyeOff to eye,
        )
        BadgeGlyphs(diameterPx, text, icons)
    }
}

/**
 * Draws a move-quality badge centred at [center]: the tier SHAPE (8-point star, circle, rounded
 * square, diamond — colour is never the only cue), a [ringPx] ring in [ringColor], and the glyph.
 */
fun DrawScope.drawQualityBadge(
    quality: MoveQuality,
    center: Offset,
    diameterPx: Float,
    ringColor: Color,
    ringPx: Float,
    glyphs: BadgeGlyphs,
    scale: Float = 1f,
) {
    if (scale <= 0f) return
    scale(scale, center) {
        drawBadgeShape(quality.shape, center, diameterPx + ringPx * 2f, ringColor)
        drawBadgeShape(quality.shape, center, diameterPx, quality.color)
        val g = quality.glyph
        val layout = glyphs.text(g)
        val k = diameterPx / glyphs.diameterPx
        if (layout != null) {
            scale(k, center) {
                drawText(
                    layout,
                    color = quality.onColor,
                    topLeft = Offset(center.x - layout.size.width / 2f, center.y - layout.size.height / 2f),
                )
            }
        } else {
            val painter = glyphs.icon(g) ?: return@scale
            val s = diameterPx * if (g == BadgeGlyph.Dot) 0.5f else 0.62f
            translate(center.x - s / 2f, center.y - s / 2f) {
                with(painter) { draw(Size(s, s), colorFilter = ColorFilter.tint(quality.onColor)) }
            }
        }
    }
}

private fun DrawScope.drawBadgeShape(shape: BadgeShape, c: Offset, d: Float, color: Color) {
    when (shape) {
        BadgeShape.Circle -> drawCircle(color, d / 2f, c)
        BadgeShape.Rounded -> {
            val s = d * 0.88f
            drawRoundRect(color, Offset(c.x - s / 2f, c.y - s / 2f), Size(s, s), CornerRadius(s * 0.30f))
        }
        BadgeShape.Diamond -> {
            val s = d / sqrt(2f) * 1.02f
            rotate(45f, c) {
                drawRoundRect(color, Offset(c.x - s / 2f, c.y - s / 2f), Size(s, s), CornerRadius(s * 0.12f))
            }
        }
        BadgeShape.Star8 -> {
            // Two overlapping squares at 0° and 45° (a nod to Arab geometric art).
            val s = d / sqrt(2f) * 1.04f
            val tl = Offset(c.x - s / 2f, c.y - s / 2f)
            drawRect(color, tl, Size(s, s))
            rotate(45f, c) { drawRect(color, tl, Size(s, s)) }
        }
    }
}

/**
 * Badge position on a destination square (v1.1, DESIGN-SYSTEM-DELTAS §1.2): top-right of the square
 * at (+0.84, +0.16) squares from its top-left — absolute, never mirrors in RTL — clamped so h-file and
 * 8th-rank badges stay inside the board (cx <= 7.79 squares, cy >= 0.21 squares, and never closer to an
 * edge than half the badge).
 */
fun badgeCenter(geometry: BoardGeometry, square: Int, diameterPx: Float): Offset {
    val tl = geometry.topLeft(square)
    val sq = geometry.squarePx
    val half = diameterPx / 2f
    val lo = geometry.inset + half
    val hi = geometry.inset + geometry.boardPx - half
    val maxX = minOf(geometry.inset + BadgeTokens.maxCenterXOfSquares * sq, hi)
    val minY = maxOf(geometry.inset + BadgeTokens.minCenterYOfSquares * sq, lo)
    val x = (tl.x + BadgeTokens.centerXOfSquare * sq).coerceAtMost(maxX).coerceAtLeast(lo)
    val y = (tl.y + BadgeTokens.centerYOfSquare * sq).coerceAtLeast(minY).coerceAtMost(hi)
    return Offset(x, y)
}

/** Stand-alone badge for text and lists: 16dp mini (18dp for star/diamond) or 20dp full (coach line). */
@Composable
fun MoveQualityBadge(
    quality: MoveQuality,
    modifier: Modifier = Modifier,
    size: Dp = BadgeTokens.fullSize,
    withRing: Boolean = false,
) {
    val effectiveSize = resolveBadgeSize(quality, size)
    val density = LocalDensity.current
    val px = with(density) { effectiveSize.toPx() }
    val glyphs = rememberBadgeGlyphs(px)
    val ringColor = if (ShahTheme.colors.isDark) BadgeTokens.ringDark else BadgeTokens.ringLight
    val ringPx = if (withRing) with(density) { BadgeTokens.ringWidth.toPx() } else 0f
    val name = quality.label()
    Canvas(modifier.size(effectiveSize + if (withRing) 3.dp else 0.dp).semantics { contentDescription = name }) {
        drawQualityBadge(quality, this.center, px, ringColor, ringPx, glyphs)
    }
}


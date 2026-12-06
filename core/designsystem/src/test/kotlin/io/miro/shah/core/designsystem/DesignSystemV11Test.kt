package io.miro.shah.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.Squares.sq
import io.miro.shah.core.designsystem.board.BoardDecorations
import io.miro.shah.core.designsystem.board.BoardGeometry
import io.miro.shah.core.designsystem.board.badgeCenter
import io.miro.shah.core.designsystem.components.GameResultKind
import io.miro.shah.core.designsystem.components.NadeemState
import io.miro.shah.core.designsystem.icons.ShahIcons
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.pow

/** v1.1 «المجلس» deltas (DESIGN-SYSTEM-DELTAS §1–2): tokens, mqText, board marks, parity with tokens.json. */
class DesignSystemV11Test {

    private val root: JsonObject by lazy {
        val f = File("../../docs/design/tokens/tokens.json")
        assertTrue("Expected ${f.absolutePath} to exist", f.exists())
        Json.parseToJsonElement(f.readText(Charsets.UTF_8)).jsonObject
    }

    private fun hex(c: Color): String = "#%06X".format(c.value.shr(32).toLong() and 0xFFFFFF)

    // ---- coach surface ----

    @Test fun coachSurfaceAndEdgeValues() {
        assertEquals(Color(0xFF1C2336), DarkShahColors.coachSurface)
        assertEquals(Color(0xFF1A1F2C), DarkShahColors.coachSurfaceEnd)
        assertEquals(Color(0xFF33427A), DarkShahColors.coachEdge)
        assertEquals(Color(0xFFEEF2FD), LightShahColors.coachSurface)
        assertEquals(Color(0xFFF7F8FD), LightShahColors.coachSurfaceEnd)
        assertEquals(Color(0xFFC9D4F5), LightShahColors.coachEdge)
        assertNotNull(LightShahColors.coachSurfaceBrush)
        assertNotNull(DarkShahColors.coachSurfaceBrush)
    }

    @Test fun coachColoursMatchTokensJson() {
        val color = root["color"]!!.jsonObject
        for ((theme, c) in listOf("light" to LightShahColors, "dark" to DarkShahColors)) {
            val t = color[theme]!!.jsonObject
            fun v(k: String) = t[k]!!.jsonObject["\$value"]!!.jsonPrimitive.content.uppercase()
            assertEquals(v("coachSurface"), hex(c.coachSurface))
            assertEquals(v("coachSurfaceEnd"), hex(c.coachSurfaceEnd))
            assertEquals(v("coachEdge"), hex(c.coachEdge))
        }
    }

    // ---- mqText ----

    private val expectedDark = mapOf(
        MoveQuality.Brilliant to 0xFFF0B640, MoveQuality.Great to 0xFF9DB2F7, MoveQuality.Best to 0xFF5FD0B4,
        MoveQuality.Excellent to 0xFF5FD0B4, MoveQuality.Good to 0xFFB4BAC6, MoveQuality.Book to 0xFFD2AE86,
        MoveQuality.Inaccuracy to 0xFFF2C46B, MoveQuality.Mistake to 0xFFF5A36C, MoveQuality.Miss to 0xFFC3A6F5,
        MoveQuality.Blunder to 0xFFFF8A80,
    )
    private val expectedLight = mapOf(
        MoveQuality.Brilliant to 0xFF855600, MoveQuality.Great to 0xFF2A4DB8, MoveQuality.Best to 0xFF0B6B5E,
        MoveQuality.Excellent to 0xFF0B6B5E, MoveQuality.Good to 0xFF565B67, MoveQuality.Book to 0xFF7A5A36,
        MoveQuality.Inaccuracy to 0xFF8A5A00, MoveQuality.Mistake to 0xFFA4480C, MoveQuality.Miss to 0xFF6B35B0,
        MoveQuality.Blunder to 0xFFB3261E,
    )

    @Test fun mqTextMapsEveryClassExactlyAsTheDeltasTable() {
        for (q in MoveQuality.entries) {
            assertEquals(q.name, Color(expectedDark.getValue(q)), DarkShahColors.mqText(q))
            assertEquals(q.name, Color(expectedLight.getValue(q)), LightShahColors.mqText(q))
        }
        assertEquals(MoveQuality.entries.toSet(), LightMqText.keys)
        assertEquals(MoveQuality.entries.toSet(), DarkMqText.keys)
        // Fills stay fills: the blunder fill is not the dark text colour.
        assertNotEquals(MoveQuality.Blunder.color, DarkShahColors.mqText(MoveQuality.Blunder))
    }

    @Test fun mqTextMatchesTokensJson() {
        val mq = root["color"]!!.jsonObject["mqText"]!!.jsonObject
        for ((theme, map) in listOf("light" to LightMqText, "dark" to DarkMqText)) {
            val t = mq[theme]!!.jsonObject
            for (q in MoveQuality.entries) {
                val key = q.name.replaceFirstChar { it.lowercase() }
                assertEquals("$theme $key", t[key]!!.jsonObject["\$value"]!!.jsonPrimitive.content.uppercase(), hex(map.getValue(q)))
            }
        }
    }

    @Test fun mqTextPassesAaOnCoachSurfaceAndSurface() {
        for (c in listOf(LightShahColors, DarkShahColors)) {
            for (q in MoveQuality.entries) {
                for (bg in listOf(c.coachSurface, c.coachSurfaceEnd, c.surface)) {
                    val r = contrast(c.mqText(q), bg)
                    assertTrue("${q.name} dark=${c.isDark} ${"%.2f".format(r)}", r >= 4.5)
                }
            }
            assertTrue(contrast(c.textPrimary, c.coachSurface) >= 4.5)
            assertTrue(contrast(c.primary, c.coachSurface) >= 4.5)
        }
        // The reason mqText exists: the blunder fill fails as text on the dark coach surface.
        assertTrue(contrast(MoveQuality.Blunder.color, DarkShahColors.coachSurface) < 3.0)
    }

    // ---- board ----

    @Test fun boardMarkPulseAndDangerArrowTokens() {
        assertEquals(0.41f, BoardMark.pulseRadius, 1e-6f)
        assertEquals(0.07f, BoardMark.pulseStroke, 1e-6f)
        assertEquals(Color(0xFFC62F3A), BoardMark.pulse)
        assertEquals(1200, BoardMark.pulsePeriodMs)
        assertNull(BoardDecorations.None.pulse)
        assertEquals(sq("f2"), BoardDecorations(pulse = sq("f2")).pulse)

        val board = root["board"]!!.jsonObject
        val pulse = board["mark"]!!.jsonObject["pulse"]!!.jsonObject
        assertEquals(BoardMark.pulseRadius.toDouble(), pulse["radiusOfSquare"]!!.jsonPrimitive.double, 1e-6)
        assertEquals(BoardMark.pulseStroke.toDouble(), pulse["strokeOfSquare"]!!.jsonPrimitive.double, 1e-6)
        assertEquals(BoardMark.pulsePeriodMs, pulse["periodMs"]!!.jsonPrimitive.int)
        val danger = board["arrow"]!!.jsonObject["danger"]!!.jsonObject
        assertEquals("#C62F3A", danger["color"]!!.jsonPrimitive.content)
        assertEquals(ArrowKind.Danger.color.alpha.toDouble(), danger["alpha"]!!.jsonPrimitive.double, 1.0 / 255)
        val short = board["arrow"]!!.jsonObject["short"]!!.jsonObject
        assertEquals(ArrowGeometry.shortBelowSquares.toDouble(), short["belowSquares"]!!.jsonPrimitive.double, 1e-6)
        assertEquals(ArrowGeometry.shortStartInset.toDouble(), short["startInsetOfSquare"]!!.jsonPrimitive.double, 1e-6)
        assertEquals(ArrowGeometry.shortEndInset.toDouble(), short["endInsetOfSquare"]!!.jsonPrimitive.double, 1e-6)
        assertEquals(ArrowGeometry.haloOfSquare.toDouble(), board["arrow"]!!.jsonObject["halo"]!!.jsonObject["spreadOfSquare"]!!.jsonPrimitive.double, 1e-6)
    }

    @Test fun badgeIsClampedInsideTheBoard() {
        val badge = root["badge"]!!.jsonObject
        assertEquals(BadgeTokens.maxCenterXOfSquares.toDouble(), badge["maxCenterXOfSquares"]!!.jsonPrimitive.double, 1e-6)
        assertEquals(BadgeTokens.minCenterYOfSquares.toDouble(), badge["minCenterYOfSquares"]!!.jsonPrimitive.double, 1e-6)

        // Every square, both orientations, 800 px board: badge centre never past 7.79 / above 0.21 squares.
        for (side in Side.entries) {
            val g = BoardGeometry(800f, side)
            for (s in 0 until 64) {
                val c = badgeCenter(g, s, 40f)
                assertTrue(c.x <= 779f + 1e-3f)
                assertTrue(c.y >= 21f - 1e-3f)
                assertTrue(c.x - 20f >= 0f && c.y + 20f <= 800f)
            }
        }
        // Tiny board (20 px squares) where the 18dp minimum badge dominates: still fully inside.
        val tiny = BoardGeometry(160f)
        val h8 = badgeCenter(tiny, sq("h8"), 18f)
        assertEquals(151f, h8.x, 1e-3f)
        assertEquals(9f, h8.y, 1e-3f)
    }

    // ---- layout, motion, components ----

    @Test fun majlisLayoutAndMotionTokensMatchTokensJson() {
        val layout = root["layout"]!!.jsonObject
        val expected = mapOf(
            "bottomNavHeight" to ShahLayout.bottomNavHeight,
            "navFabRing" to ShahLayout.navFabRing,
            "navFabAvatar" to ShahLayout.navFabAvatar,
            "navFabRaise" to ShahLayout.navFabRaise,
            "navItemPillWidth" to ShahLayout.navItemPillWidth,
            "navItemPillHeight" to ShahLayout.navItemPillHeight,
            "coachCardRadius" to ShahLayout.coachCardRadius,
            "coachCardPadding" to ShahLayout.coachCardPadding,
            "coachCardMargin" to ShahLayout.coachCardMargin,
            "railTileWidth" to ShahLayout.railTileWidth,
            "railTileHeight" to ShahLayout.railTileHeight,
            "railTileBoard" to ShahLayout.railTileBoard,
            "railTileBoardRadius" to ShahLayout.railTileBoardRadius,
            "gameRowStripe" to ShahLayout.gameRowStripe,
            "statusChipHeight" to ShahLayout.statusChipHeight,
            "nadeemAvatarSmall" to ShahLayout.nadeemAvatarSmall,
            "nadeemAvatar" to ShahLayout.nadeemAvatar,
            "nadeemAvatarLarge" to ShahLayout.nadeemAvatarLarge,
            "nadeemAvatarHero" to ShahLayout.nadeemAvatarHero,
        )
        for ((k, v) in expected) assertEquals(k, layout[k]!!.jsonPrimitive.int.dp, v)
        assertEquals(78.dp, ShahLayout.bottomNavHeight)
        assertEquals(listOf(28.dp, 36.dp, 54.dp, 72.dp), listOf(ShahLayout.nadeemAvatarSmall, ShahLayout.nadeemAvatar, ShahLayout.nadeemAvatarLarge, ShahLayout.nadeemAvatarHero))

        val ring = root["motion"]!!.jsonObject["nadeemRing"]!!.jsonObject
        assertEquals(ShahMotion.nadeemRingMs, ring["duration"]!!.jsonPrimitive.int)
        assertEquals(1600, ShahMotion.nadeemRingMs)
        assertEquals(ShahMotion.nadeemRingFromScale.toDouble(), ring["fromScale"]!!.jsonPrimitive.double, 1e-6)
        assertEquals(ShahMotion.nadeemRingToScale.toDouble(), ring["toScale"]!!.jsonPrimitive.double, 1e-6)
    }

    @Test fun componentEnumsAndIcons() {
        assertEquals(listOf("Idle", "Talking", "Thinking"), NadeemState.entries.map { it.name })
        assertEquals(listOf("Win", "Loss", "Draw", "Unknown"), GameResultKind.entries.map { it.name })
        for (icon in listOf(ShahIcons.Home, ShahIcons.Knight, ShahIcons.Ladder, ShahIcons.Branch, ShahIcons.AnalysisBoard, ShahIcons.Bolt, ShahIcons.Search)) {
            assertFalse(icon.name, icon.autoMirror)
        }
    }

    @Test fun ltrIsolateWrapsInFsiPdiPair() {
        assertEquals("⁦Bb5+⁩", ltrIsolate("Bb5+"))
    }

    private fun lum(c: Color): Double {
        fun ch(v: Float): Double = if (v <= 0.04045f) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        return 0.2126 * ch(c.red) + 0.7152 * ch(c.green) + 0.0722 * ch(c.blue)
    }

    private fun contrast(a: Color, b: Color): Double {
        val la = lum(a); val lb = lum(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }
}

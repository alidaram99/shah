package io.miro.shah.core.designsystem.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Shah's own icons, drawn on a 24dp grid with 2dp round strokes (DESIGN-SYSTEM §6). Nothing here is
 * copied from another app. Directional icons set `autoMirror = true` so they flip in RTL; the crown,
 * check, clock-like and board-flip icons never mirror.
 *
 * (The Material Symbols artifact is not in the offline build cache, so the handful of generic
 * glyphs we need are drawn here too, in the same style.)
 */
object ShahIcons {
    val Back: ImageVector by lazy { stroke("back", autoMirror = true) { moveTo(19f, 12f); lineTo(5f, 12f); moveTo(11f, 6f); lineTo(5f, 12f); lineTo(11f, 18f) } }
    val Forward: ImageVector by lazy { stroke("forward", autoMirror = true) { moveTo(5f, 12f); lineTo(19f, 12f); moveTo(13f, 6f); lineTo(19f, 12f); lineTo(13f, 18f) } }
    val ChevronEnd: ImageVector by lazy { stroke("chevron_end", autoMirror = true) { moveTo(9.5f, 6f); lineTo(15.5f, 12f); lineTo(9.5f, 18f) } }
    val ChevronStart: ImageVector by lazy { stroke("chevron_start", autoMirror = true) { moveTo(14.5f, 6f); lineTo(8.5f, 12f); lineTo(14.5f, 18f) } }
    val ChevronDown: ImageVector by lazy { stroke("chevron_down") { moveTo(6f, 9.5f); lineTo(12f, 15.5f); lineTo(18f, 9.5f) } }
    val Close: ImageVector by lazy { stroke("close") { moveTo(6f, 6f); lineTo(18f, 18f); moveTo(18f, 6f); lineTo(6f, 18f) } }
    val Check: ImageVector by lazy { stroke("check") { moveTo(5f, 12.5f); lineTo(10f, 17.5f); lineTo(19f, 7f) } }
    val Plus: ImageVector by lazy { stroke("plus") { moveTo(12f, 5f); lineTo(12f, 19f); moveTo(5f, 12f); lineTo(19f, 12f) } }
    val Search: ImageVector by lazy { stroke("search") { circle(10.5f, 10.5f, 6f); moveTo(15f, 15f); lineTo(20f, 20f) } }
    val Send: ImageVector by lazy {
        stroke("send", autoMirror = true) { moveTo(4f, 12f); lineTo(20f, 4.5f); lineTo(15f, 20f); lineTo(11.5f, 13f); close(); moveTo(11.5f, 13f); lineTo(20f, 4.5f) }
    }
    val Refresh: ImageVector by lazy {
        stroke("refresh") { moveTo(19f, 12f); arcTo(7f, 7f, 0f, true, true, 16.5f, 6.6f); moveTo(17f, 3f); lineTo(17f, 7f); lineTo(13f, 7f) }
    }
    val MoreVert: ImageVector by lazy { fill("more_vert") { circle(12f, 5.5f, 1.8f); circle(12f, 12f, 1.8f); circle(12f, 18.5f, 1.8f) } }
    val Info: ImageVector by lazy { stroke("info") { circle(12f, 12f, 9f); moveTo(12f, 11f); lineTo(12f, 16.5f); moveTo(12f, 7.6f); lineTo(12f, 7.7f) } }
    val Warning: ImageVector by lazy {
        stroke("warning") { moveTo(12f, 3.5f); lineTo(21.5f, 20f); lineTo(2.5f, 20f); close(); moveTo(12f, 10f); lineTo(12f, 14f); moveTo(12f, 17f); lineTo(12f, 17.1f) }
    }
    val Error: ImageVector by lazy { stroke("error") { circle(12f, 12f, 9f); moveTo(12f, 7.5f); lineTo(12f, 13f); moveTo(12f, 16.4f); lineTo(12f, 16.5f) } }
    val CheckCircle: ImageVector by lazy { stroke("check_circle") { circle(12f, 12f, 9f); moveTo(8f, 12.3f); lineTo(10.8f, 15f); lineTo(16f, 9.3f) } }
    val Offline: ImageVector by lazy {
        stroke("offline") {
            moveTo(2.5f, 9f); arcTo(14f, 14f, 0f, false, true, 21.5f, 9f)
            moveTo(5.5f, 12.5f); arcTo(9f, 9f, 0f, false, true, 18.5f, 12.5f)
            moveTo(9f, 16f); arcTo(4.5f, 4.5f, 0f, false, true, 15f, 16f)
            moveTo(3f, 3f); lineTo(21f, 21f)
        }
    }

    /** Board flip: two curved arrows around a square. Never mirrored. */
    val BoardFlip: ImageVector by lazy {
        stroke("board_flip") {
            moveTo(9f, 9f); lineTo(15f, 9f); lineTo(15f, 15f); lineTo(9f, 15f); close()
            moveTo(4f, 10f); arcTo(8.5f, 8.5f, 0f, false, true, 17.5f, 4.8f); moveTo(17.8f, 2f); lineTo(17.8f, 5f); lineTo(14.8f, 5f)
            moveTo(20f, 14f); arcTo(8.5f, 8.5f, 0f, false, true, 6.5f, 19.2f); moveTo(6.2f, 22f); lineTo(6.2f, 19f); lineTo(9.2f, 19f)
        }
    }

    /** Brand mark: three saffron-able dots (ش) over a king-dome. Use with tint or two-layer [CrownDome] + [CrownDotsOnly]. Never mirrored. */
    val CrownDots: ImageVector by lazy {
        ImageVector.Builder("crown_dots", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) { circle(8.6f, 6.2f, 1.6f); circle(15.4f, 6.2f, 1.6f); circle(12f, 2.9f, 1.6f) }
            path(fill = SolidColor(Color.Black)) {
                moveTo(6f, 17f); curveTo(6f, 12.2f, 8.6f, 9.2f, 12f, 9.2f); curveTo(15.4f, 9.2f, 18f, 12.2f, 18f, 17f); close()
                moveTo(5f, 18.5f); lineTo(19f, 18.5f); lineTo(19f, 21f); lineTo(5f, 21f); close()
            }
        }.build()
    }

    /** King-dome silhouette layer of [CrownDots] (tinted bone `#F6F4EF` in the coach avatar). Never mirrored. */
    val CrownDome: ImageVector by lazy {
        ImageVector.Builder("crown_dome", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(6f, 17f); curveTo(6f, 12.2f, 8.6f, 9.2f, 12f, 9.2f); curveTo(15.4f, 9.2f, 18f, 12.2f, 18f, 17f); close()
                moveTo(5f, 18.5f); lineTo(19f, 18.5f); lineTo(19f, 21f); lineTo(5f, 21f); close()
            }
        }.build()
    }

    /** Three crown dots (ش) layer of [CrownDots] (tinted saffron `accent` in the coach avatar). Never mirrored. */
    val CrownDotsOnly: ImageVector by lazy {
        ImageVector.Builder("crown_dots_only", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) { circle(8.6f, 6.2f, 1.6f); circle(15.4f, 6.2f, 1.6f); circle(12f, 2.9f, 1.6f) }
        }.build()
    }

    // --- tab bar (outlined = inactive, filled = active) -------------------------------------------
    val Today: ImageVector by lazy {
        stroke("today") {
            circle(12f, 12f, 4f)
            for ((x1, y1, x2, y2) in SunRays) { moveTo(x1, y1); lineTo(x2, y2) }
        }
    }
    val TodayFilled: ImageVector by lazy {
        ImageVector.Builder("today_filled", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) { circle(12f, 12f, 5f) }
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
                for ((x1, y1, x2, y2) in SunRays) { moveTo(x1, y1); lineTo(x2, y2) }
            }
        }.build()
    }

    /** My games: a 2×2 mini board beside list lines. */
    val Games: ImageVector by lazy {
        stroke("games") {
            moveTo(3f, 5f); lineTo(11f, 5f); lineTo(11f, 13f); lineTo(3f, 13f); close()
            moveTo(7f, 5f); lineTo(7f, 13f); moveTo(3f, 9f); lineTo(11f, 9f)
            moveTo(14f, 7f); lineTo(21f, 7f); moveTo(14f, 11f); lineTo(19f, 11f); moveTo(3f, 18f); lineTo(21f, 18f)
        }
    }
    val GamesFilled: ImageVector by lazy {
        ImageVector.Builder("games_filled", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(2f, 4f); lineTo(7f, 4f); lineTo(7f, 9f); lineTo(2f, 9f); close()
                moveTo(7f, 9f); lineTo(12f, 9f); lineTo(12f, 14f); lineTo(7f, 14f); close()
            }
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(3f, 5f); lineTo(11f, 5f); lineTo(11f, 13f); lineTo(3f, 13f); close()
                moveTo(14f, 7f); lineTo(21f, 7f); moveTo(14f, 11f); lineTo(19f, 11f); moveTo(3f, 18f); lineTo(21f, 18f)
            }
        }.build()
    }

    /** Coach: speech bubble carrying the three crown dots. */
    val Coach: ImageVector by lazy {
        ImageVector.Builder("coach", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) { bubble() }
            path(fill = SolidColor(Color.Black)) { circle(9f, 11.5f, 1.2f); circle(15f, 11.5f, 1.2f); circle(12f, 8.5f, 1.2f) }
        }.build()
    }
    val CoachFilled: ImageVector by lazy {
        ImageVector.Builder("coach_filled", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black), stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineJoin = StrokeJoin.Round) { bubble() }
            path(fill = SolidColor(Color.White)) { circle(9f, 11.5f, 1.3f); circle(15f, 11.5f, 1.3f); circle(12f, 8.5f, 1.3f) }
        }.build()
    }
    val Me: ImageVector by lazy { stroke("me") { circle(12f, 8f, 4f); moveTo(4f, 21f); curveTo(4f, 16.5f, 7.6f, 14f, 12f, 14f); curveTo(16.4f, 14f, 20f, 16.5f, 20f, 21f) } }
    val MeFilled: ImageVector by lazy {
        fill("me_filled") {
            circle(12f, 8f, 4.5f)
            moveTo(3.5f, 21.5f); curveTo(3.5f, 16.2f, 7.4f, 13.5f, 12f, 13.5f); curveTo(16.6f, 13.5f, 20.5f, 16.2f, 20.5f, 21.5f); close()
        }
    }

    // --- v1.1 «المجلس» bottom nav and top bar (original simple shapes, 24dp grid) ----------------
    /** المجلس (home): a house with an arched door. Never mirrored. */
    val Home: ImageVector by lazy {
        stroke("home") {
            moveTo(3.5f, 11f); lineTo(12f, 3.8f); lineTo(20.5f, 11f)
            moveTo(6f, 9.2f); lineTo(6f, 20f); lineTo(18f, 20f); lineTo(18f, 9.2f)
            moveTo(10f, 20f); lineTo(10f, 16f); arcTo(2f, 2f, 0f, false, true, 14f, 16f); lineTo(14f, 20f)
        }
    }

    /** العب (play): a knight head in profile on a base. Filled; never mirrored (pieces keep their board shape). */
    val Knight: ImageVector by lazy {
        fill("knight") {
            moveTo(6.5f, 18.5f); lineTo(17.5f, 18.5f); lineTo(17.5f, 21f); lineTo(6.5f, 21f); close()
            moveTo(8.2f, 17f); curveTo(8.4f, 14.6f, 9.6f, 13f, 11.6f, 11.6f)
            lineTo(8.6f, 12.2f); lineTo(6.6f, 11f); lineTo(6.6f, 9.4f)
            lineTo(9.8f, 6.2f); lineTo(10.6f, 3.6f); lineTo(12.4f, 5.3f)
            curveTo(15.6f, 5.6f, 17.4f, 8.6f, 17.4f, 12.4f); lineTo(17.4f, 17f); close()
        }
    }

    /** تعلّم (learn): a ladder (the stage ladder). Never mirrored. */
    val Ladder: ImageVector by lazy {
        stroke("ladder") {
            moveTo(8f, 3f); lineTo(8f, 21f); moveTo(16f, 3f); lineTo(16f, 21f)
            moveTo(8f, 7f); lineTo(16f, 7f); moveTo(8f, 11.5f); lineTo(16f, 11.5f); moveTo(8f, 16f); lineTo(16f, 16f)
        }
    }

    /** افتتاحيات (openings): a branching move tree — one trunk, one side line. Never mirrored. */
    val Branch: ImageVector by lazy {
        stroke("branch") {
            circle(6.5f, 5f, 2f); circle(6.5f, 19f, 2f); circle(17.5f, 6.5f, 2f)
            moveTo(6.5f, 7f); lineTo(6.5f, 17f)
            moveTo(17.5f, 8.5f); curveTo(17.5f, 12.5f, 13f, 13f, 9.5f, 14.5f); lineTo(6.5f, 16.5f)
        }
    }

    /** Analysis board: a framed 2×2 board. Never mirrored. */
    val AnalysisBoard: ImageVector by lazy {
        ImageVector.Builder("analysis_board", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(4f, 4f); lineTo(12f, 4f); lineTo(12f, 12f); lineTo(4f, 12f); close()
                moveTo(12f, 12f); lineTo(20f, 12f); lineTo(20f, 20f); lineTo(12f, 20f); close()
            }
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineJoin = StrokeJoin.Round) {
                moveTo(4f, 4f); lineTo(20f, 4f); lineTo(20f, 20f); lineTo(4f, 20f); close()
            }
        }.build()
    }

    /** Energy / rating counter (status chip «⚡ 712»). Never mirrored. */
    val Bolt: ImageVector by lazy {
        fill("bolt") { moveTo(13.5f, 2f); lineTo(5f, 13.5f); lineTo(11f, 13.5f); lineTo(10f, 22f); lineTo(19f, 10f); lineTo(13f, 10f); close() }
    }

    // --- move-quality glyph icons (drawn white/ink on the badge) ----------------------------------
    val ThumbUp: ImageVector by lazy {
        stroke("thumb_up") {
            moveTo(7f, 11f); lineTo(7f, 20f); lineTo(4f, 20f); lineTo(4f, 11f); close()
            moveTo(7f, 11f); lineTo(11f, 4f); curveTo(12.5f, 4f, 13.5f, 5f, 13f, 7f); lineTo(12.5f, 9.5f); lineTo(18f, 9.5f)
            curveTo(19.5f, 9.5f, 20.4f, 10.8f, 20f, 12.2f); lineTo(18.2f, 18.5f); curveTo(17.9f, 19.4f, 17.1f, 20f, 16.2f, 20f); lineTo(7f, 20f)
        }
    }
    val SmallDot: ImageVector by lazy { fill("small_dot") { circle(12f, 12f, 3.5f) } }
    val BookOpen: ImageVector by lazy {
        stroke("book_open") {
            moveTo(12f, 6.5f); curveTo(10f, 5f, 6.5f, 4.5f, 3f, 5f); lineTo(3f, 18.5f); curveTo(6.5f, 18f, 10f, 18.5f, 12f, 20f)
            curveTo(14f, 18.5f, 17.5f, 18f, 21f, 18.5f); lineTo(21f, 5f); curveTo(17.5f, 4.5f, 14f, 5f, 12f, 6.5f); close()
            moveTo(12f, 6.5f); lineTo(12f, 20f)
        }
    }
    val EyeOffTarget: ImageVector by lazy {
        stroke("eye_off_target") {
            moveTo(2.5f, 12f); curveTo(5f, 7.5f, 8.3f, 5.5f, 12f, 5.5f); curveTo(15.7f, 5.5f, 19f, 7.5f, 21.5f, 12f)
            curveTo(19f, 16.5f, 15.7f, 18.5f, 12f, 18.5f); curveTo(8.3f, 18.5f, 5f, 16.5f, 2.5f, 12f); close()
            circle(12f, 12f, 3f)
            moveTo(4f, 4f); lineTo(20f, 20f)
        }
    }
    val KeyMoment: ImageVector by lazy { stroke("key_moment") { moveTo(12f, 3f); lineTo(21f, 12f); lineTo(12f, 21f); lineTo(3f, 12f); close(); moveTo(12f, 11.9f); lineTo(12f, 12.1f) } }
    val Hint: ImageVector by lazy {
        stroke("hint") {
            moveTo(9f, 18f); lineTo(15f, 18f); moveTo(10f, 21f); lineTo(14f, 21f)
            moveTo(9f, 15.5f); curveTo(6.5f, 14f, 5.5f, 11.8f, 5.5f, 9.5f); curveTo(5.5f, 5.9f, 8.4f, 3f, 12f, 3f)
            curveTo(15.6f, 3f, 18.5f, 5.9f, 18.5f, 9.5f); curveTo(18.5f, 11.8f, 17.5f, 14f, 15f, 15.5f); close()
        }
    }
    val Engine: ImageVector by lazy {
        stroke("engine") {
            circle(12f, 12f, 3f)
            for (i in 0 until 8) {
                val a = Math.toRadians(i * 45.0)
                moveTo(12f + 6.2f * kotlin.math.cos(a).toFloat(), 12f + 6.2f * kotlin.math.sin(a).toFloat())
                lineTo(12f + 9f * kotlin.math.cos(a).toFloat(), 12f + 9f * kotlin.math.sin(a).toFloat())
            }
            circle(12f, 12f, 6.2f)
        }
    }
    val Takeback: ImageVector by lazy {
        stroke("takeback", autoMirror = true) { moveTo(9f, 5f); lineTo(4f, 10f); lineTo(9f, 15f); moveTo(4f, 10f); lineTo(14f, 10f); curveTo(17.3f, 10f, 20f, 12.7f, 20f, 16f); lineTo(20f, 19f) }
    }
    val Play: ImageVector by lazy { fill("play", autoMirror = true) { moveTo(7f, 4.5f); lineTo(19.5f, 12f); lineTo(7f, 19.5f); close() } }
    val Copy: ImageVector by lazy {
        stroke("copy") { moveTo(8f, 8f); lineTo(20f, 8f); lineTo(20f, 20f); lineTo(8f, 20f); close(); moveTo(16f, 4f); lineTo(4f, 4f); lineTo(4f, 16f) }
    }
    /** Clipboard paste icon for secret/input fields (DESIGN-SYSTEM §8.13). Never mirrored. */
    val Paste: ImageVector by lazy {
        stroke("paste") {
            moveTo(9f, 3f); lineTo(15f, 3f); lineTo(15f, 6f); lineTo(9f, 6f); close()
            moveTo(9f, 4.5f); lineTo(6f, 4.5f); curveTo(5.2f, 4.5f, 4.5f, 5.2f, 4.5f, 6f)
            lineTo(4.5f, 19.5f); curveTo(4.5f, 20.3f, 5.2f, 21f, 6f, 21f)
            lineTo(18f, 21f); curveTo(18.8f, 21f, 19.5f, 20.3f, 19.5f, 19.5f)
            lineTo(19.5f, 6f); curveTo(19.5f, 5.2f, 18.8f, 4.5f, 18f, 4.5f); lineTo(15f, 4.5f)
        }
    }
    val Settings: ImageVector by lazy {
        stroke("settings") {
            circle(12f, 12f, 3f)
            moveTo(12f, 2.5f); lineTo(12f, 5f); moveTo(12f, 19f); lineTo(12f, 21.5f); moveTo(2.5f, 12f); lineTo(5f, 12f); moveTo(19f, 12f); lineTo(21.5f, 12f)
            moveTo(5.3f, 5.3f); lineTo(7f, 7f); moveTo(17f, 17f); lineTo(18.7f, 18.7f); moveTo(5.3f, 18.7f); lineTo(7f, 17f); moveTo(17f, 7f); lineTo(18.7f, 5.3f)
            circle(12f, 12f, 7f)
        }
    }

    // --- v0.2 session & memory icons (08-COMPONENTS-AND-TOKENS.md §1, §5, §7, §10) ----------------
    /** Horizontal dash for skipped stepper nodes (08 §1). Never mirrored. */
    val Dash: ImageVector by lazy { stroke("dash") { moveTo(6f, 12f); lineTo(18f, 12f) } }

    /** Calendar + cycle repeat icon for spaced-repetition chips and Review step (08 §5, §10). Never mirrored. */
    val EventRepeat: ImageVector by lazy {
        stroke("event_repeat") {
            moveTo(8f, 3f); lineTo(8f, 6f); moveTo(16f, 3f); lineTo(16f, 6f)
            moveTo(4f, 9f); lineTo(20f, 9f)
            moveTo(11f, 19f); lineTo(6f, 19f); curveTo(4.9f, 19f, 4f, 18.1f, 4f, 17f)
            lineTo(4f, 7f); curveTo(4f, 5.9f, 4.9f, 5f, 6f, 5f)
            lineTo(18f, 5f); curveTo(19.1f, 5f, 20f, 5.9f, 20f, 7f); lineTo(20f, 11f)
            moveTo(20.5f, 16.5f); arcTo(3.5f, 3.5f, 0f, true, true, 18.8f, 13.5f)
            moveTo(19.5f, 11.8f); lineTo(19.5f, 14.3f); lineTo(17f, 14.3f)
        }
    }

    /** Quality-over-time improving trend arrow (08 §7). Auto-mirrored for RTL time axis. */
    val TrendingUp: ImageVector by lazy {
        stroke("trending_up", autoMirror = true) {
            moveTo(3f, 17f); lineTo(9f, 11f); lineTo(13f, 15f); lineTo(20.5f, 7.5f)
            moveTo(15.5f, 7.5f); lineTo(20.5f, 7.5f); lineTo(20.5f, 12.5f)
        }
    }

    /** Quality-over-time steady trend arrow (08 §7). Auto-mirrored for RTL time axis. */
    val TrendingFlat: ImageVector by lazy {
        stroke("trending_flat", autoMirror = true) {
            moveTo(4f, 12f); lineTo(20f, 12f)
            moveTo(15.5f, 7.5f); lineTo(20f, 12f); lineTo(15.5f, 16.5f)
        }
    }

    /** Quality-over-time needs-attention trend arrow (08 §7). Auto-mirrored for RTL time axis. */
    val TrendingDown: ImageVector by lazy {
        stroke("trending_down", autoMirror = true) {
            moveTo(3f, 7f); lineTo(9f, 13f); lineTo(13f, 9f); lineTo(20.5f, 16.5f)
            moveTo(15.5f, 16.5f); lineTo(20.5f, 16.5f); lineTo(20.5f, 11.5f)
        }
    }

    /** Replay icon for "Came back" trend (08 §7). Never mirrored. */
    /** A lesson that comes later on the path. Never mirrored. */
    val Lock: ImageVector by lazy {
        stroke("lock") {
            moveTo(6f, 11f); lineTo(18f, 11f); lineTo(18f, 20f); lineTo(6f, 20f); close()
            moveTo(8.5f, 11f); lineTo(8.5f, 7.5f); arcTo(3.5f, 3.5f, 0f, false, true, 15.5f, 7.5f); lineTo(15.5f, 11f)
        }
    }

    /** "Prove it in a real game": a target. Never mirrored. */
    val Target: ImageVector by lazy { stroke("target") { circle(12f, 12f, 8.5f); circle(12f, 12f, 4.5f); circle(12f, 12f, 1f) } }

    val Replay: ImageVector by lazy {
        stroke("replay") {
            moveTo(12f, 5f); arcTo(7f, 7f, 0f, true, true, 5.6f, 14.8f)
            moveTo(12f, 5f); lineTo(8.5f, 5f)
            moveTo(11f, 2.5f); lineTo(8.5f, 5f); lineTo(11f, 7.5f)
        }
    }

    /** Hourglass icon for "Too early to tell" trend (08 §7). Never mirrored. */
    val HourglassEmpty: ImageVector by lazy {
        stroke("hourglass_empty") {
            moveTo(6f, 3f); lineTo(18f, 3f)
            moveTo(6f, 21f); lineTo(18f, 21f)
            moveTo(7.5f, 3f); lineTo(7.5f, 7f); curveTo(7.5f, 9.5f, 12f, 11.2f, 12f, 12f)
            curveTo(12f, 12.8f, 7.5f, 14.5f, 7.5f, 17f); lineTo(7.5f, 21f)
            moveTo(16.5f, 3f); lineTo(16.5f, 7f); curveTo(16.5f, 9.5f, 12f, 11.2f, 12f, 12f)
            curveTo(12f, 12.8f, 16.5f, 14.5f, 16.5f, 17f); lineTo(16.5f, 21f)
        }
    }

    /**
     * Monochrome 8-point star (Rub el Hizb — two overlapping squares at 0° and 45°, matching
     * BOARD §5 brilliant shape) for "Mastered" trend and streak lines (08 §7, 05 §D1).
     */
    val EightPointStar: ImageVector by lazy {
        fill("eight_point_star") {
            moveTo(5.5f, 5.5f); lineTo(18.5f, 5.5f); lineTo(18.5f, 18.5f); lineTo(5.5f, 18.5f); close()
            moveTo(12f, 2.81f); lineTo(21.19f, 12f); lineTo(12f, 21.19f); lineTo(2.81f, 12f); close()
        }
    }

    private val SunRays = listOf(
        floatArrayOf(12f, 2f, 12f, 4.5f), floatArrayOf(12f, 19.5f, 12f, 22f), floatArrayOf(2f, 12f, 4.5f, 12f), floatArrayOf(19.5f, 12f, 22f, 12f),
        floatArrayOf(4.9f, 4.9f, 6.7f, 6.7f), floatArrayOf(17.3f, 17.3f, 19.1f, 19.1f), floatArrayOf(4.9f, 19.1f, 6.7f, 17.3f), floatArrayOf(17.3f, 6.7f, 19.1f, 4.9f),
    )

    private operator fun FloatArray.component1() = this[0]
    private operator fun FloatArray.component2() = this[1]
    private operator fun FloatArray.component3() = this[2]
    private operator fun FloatArray.component4() = this[3]

    private fun PathBuilder.bubble() {
        moveTo(5f, 4f); lineTo(19f, 4f); curveTo(20.1f, 4f, 21f, 4.9f, 21f, 6f); lineTo(21f, 15f); curveTo(21f, 16.1f, 20.1f, 17f, 19f, 17f)
        lineTo(10f, 17f); lineTo(5.5f, 20.5f); lineTo(5.5f, 17f); lineTo(5f, 17f); curveTo(3.9f, 17f, 3f, 16.1f, 3f, 15f); lineTo(3f, 6f)
        curveTo(3f, 4.9f, 3.9f, 4f, 5f, 4f); close()
    }

    private fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
        moveTo(cx - r, cy)
        arcTo(r, r, 0f, true, true, cx + r, cy)
        arcTo(r, r, 0f, true, true, cx - r, cy)
        close()
    }

    private fun stroke(name: String, autoMirror: Boolean = false, block: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = autoMirror).apply {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathBuilder = block,
            )
        }.build()

    private fun fill(name: String, autoMirror: Boolean = false, block: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = autoMirror).apply {
            path(fill = SolidColor(Color.Black), pathFillType = PathFillType.NonZero, pathBuilder = block)
        }.build()
}

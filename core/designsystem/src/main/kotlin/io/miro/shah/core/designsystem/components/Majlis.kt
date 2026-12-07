package io.miro.shah.core.designsystem.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.miro.shah.core.chess.Side
import io.miro.shah.core.designsystem.R
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahMotion
import io.miro.shah.core.designsystem.ShahShape
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.board.BoardDecorations
import io.miro.shah.core.designsystem.board.BoardPosition
import io.miro.shah.core.designsystem.board.ChessBoard
import io.miro.shah.core.designsystem.board.ChessBoardState
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.ltrIsolate

/*
 * v1.1 «المجلس» components (DESIGN-SYSTEM-DELTAS §2). The prototype CSS (`tools/shell.css`) is the
 * reference implementation; sizes below quote it. All layouts use start/end, so they mirror in RTL;
 * boards inside never mirror (ChessBoard forces LTR).
 */

// -------------------------------------------------------------------------------------------------
// 1. NadeemAvatar
// -------------------------------------------------------------------------------------------------

/** What Nadeem (the coach) is doing: idle, talking (ring pulse 1.6 s) or thinking (crown dots). */
enum class NadeemState { Idle, Talking, Thinking }

/** Crown-dot centres and radius of [ShahIcons.CrownDotsOnly] on its 24-unit grid (top, start, end order of the pulse). */
private val CrownDotCentres = listOf(Offset(8.6f, 6.2f), Offset(12f, 2.9f), Offset(15.4f, 6.2f))
private const val CrownDotRadius = 1.6f

/** Mark size inside the avatar disc (the 28dp coach avatar draws an 18dp mark). */
private const val NadeemMarkOfAvatar = 18f / 28f

/**
 * Nadeem's avatar: the existing coach mark (bone king-head + three saffron ش dots, see [CoachAvatar])
 * on `primary` (light) or `primaryContainer` (dark). No new hue. Sizes 28/36/54/72 dp
 * ([ShahLayout.nadeemAvatarSmall] … [ShahLayout.nadeemAvatarHero]).
 *
 * [NadeemState.Talking] draws a `primary` ring pulse around the disc (1.6 s, scale 0.92 → 1.18, fades
 * out); [NadeemState.Thinking] pulses the three crown dots in sequence. With reduce motion both are
 * static (the ring stays visible at rest, the dots stay lit).
 *
 * @param contentDescription spoken name; pass null when a neighbouring label already names Nadeem.
 */
@Composable
fun NadeemAvatar(
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    state: NadeemState = NadeemState.Idle,
    contentDescription: String? = stringResource(R.string.nadeem_name),
) {
    val c = ShahTheme.colors
    val reduce = ShahTheme.reduceMotion
    val ringColor = c.primary
    val ring: Pair<State<Float>, State<Float>>? = if (state == NadeemState.Talking && !reduce) {
        val t = rememberInfiniteTransition(label = "nadeemRing")
        val spec = infiniteRepeatable<Float>(tween(ShahMotion.nadeemRingMs), RepeatMode.Restart)
        t.animateFloat(ShahMotion.nadeemRingFromScale, ShahMotion.nadeemRingToScale, spec, label = "ringScale") to
            t.animateFloat(ShahMotion.nadeemRingFromAlpha, 0f, spec, label = "ringAlpha")
    } else null
    val stateLabel = when (state) {
        NadeemState.Idle -> null
        NadeemState.Talking -> stringResource(R.string.nadeem_state_talking)
        NadeemState.Thinking -> stringResource(R.string.nadeem_state_thinking)
    }
    Box(
        modifier
            .size(size)
            .then(
                if (state == NadeemState.Talking) {
                    Modifier.drawBehind {
                        // CSS: inset -4px, 2px border → ring centre-line at r + 3dp.
                        val stroke = 2.dp.toPx()
                        val r = this.size.minDimension / 2f + 4.dp.toPx() - stroke / 2f
                        val scale = ring?.first?.value ?: 1f
                        val alpha = ring?.second?.value ?: 0.6f
                        drawCircle(ringColor, r * scale, alpha = alpha, style = Stroke(stroke))
                    }
                } else Modifier,
            )
            .background(coachAvatarBackground(c), CircleShape)
            .then(
                if (contentDescription != null) {
                    Modifier.semantics {
                        this.contentDescription = contentDescription
                        if (stateLabel != null) stateDescription = stateLabel
                    }
                } else Modifier,
            ),
        contentAlignment = Alignment.Center,
    ) {
        val mark = size * NadeemMarkOfAvatar
        Icon(ShahIcons.CrownDome, contentDescription = null, tint = CoachAvatarSilhouetteColor, modifier = Modifier.size(mark))
        if (state == NadeemState.Thinking) {
            CrownDotsThinking(mark, c.accent, reduce)
        } else {
            Icon(ShahIcons.CrownDotsOnly, contentDescription = null, tint = c.accent, modifier = Modifier.size(mark))
        }
    }
}

/** The three crown dots, pulsing in sequence like [CrownDotsPulse] (static under reduce motion). */
@Composable
private fun CrownDotsThinking(mark: Dp, color: Color, reduce: Boolean) {
    val t = if (reduce) null else rememberInfiniteTransition(label = "nadeemDots")
    val alphas = List(3) { i ->
        t?.animateFloat(
            0.35f, 0.35f,
            infiniteRepeatable(keyframes {
                durationMillis = 900
                0.35f at 0; 0.35f at i * 200; 1f at i * 200 + 150; 0.35f at i * 200 + 300
            }, RepeatMode.Restart),
            label = "nadeemDot$i",
        )
    }
    Canvas(Modifier.size(mark)) {
        val k = this.size.minDimension / 24f
        CrownDotCentres.forEachIndexed { i, p ->
            drawCircle(color, CrownDotRadius * k, Offset(p.x * k, p.y * k), alpha = alphas[i]?.value ?: 1f)
        }
    }
}

// -------------------------------------------------------------------------------------------------
// 2. CoachLine
// -------------------------------------------------------------------------------------------------

/**
 * Nadeem says one thing: avatar at the start + a `coachSurface` bubble (1dp `coachEdge`, start-top
 * corner 4dp, others 20dp) with an optional kicker («نديم · …») in `primary` label style. Max 2–3 lines
 * on home ([maxLines]). Reads as one TalkBack node.
 */
@Composable
fun CoachLine(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    kicker: String? = null,
    avatarSize: Dp = 54.dp,
    maxLines: Int = 3,
    state: NadeemState = NadeemState.Idle,
    onClick: (() -> Unit)? = null,
) {
    val c = ShahTheme.colors
    val shape = ShahShape.coachLine
    Row(
        modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        NadeemAvatar(
            size = avatarSize,
            state = state,
            contentDescription = if (kicker == null) stringResource(R.string.nadeem_name) else null,
        )
        Column(
            Modifier
                .weight(1f)
                .clip(shape)
                .background(c.coachSurfaceBrush)
                .border(1.dp, c.coachEdge, shape)
                .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
                .padding(horizontal = ShahLayout.coachCardPadding, vertical = 10.dp),
        ) {
            if (kicker != null) {
                Text(
                    kicker,
                    style = ShahTheme.type.caption.copy(fontWeight = FontWeight.Bold),
                    color = c.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
            }
            Text(text, style = ShahTheme.type.body, color = c.textPrimary, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
        }
    }
}

// -------------------------------------------------------------------------------------------------
// 9. RailTile
// -------------------------------------------------------------------------------------------------

/**
 * Horizontal-rail card (250 × ~108 dp): an 84dp read-only mini board (radius 8, inset) — or an icon
 * tile when [board] is null — then kicker (`primary`), title and subtitle (`textSecondary`), and an
 * optional [footer] (PowerBar, progress). One semantic button; the board is decorative for TalkBack
 * (the title describes it) and never steals the tap. Put tiles in a snap-scrolling LazyRow.
 */
@Composable
fun RailTile(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kicker: String? = null,
    subtitle: String? = null,
    board: BoardPosition? = null,
    decorations: BoardDecorations = BoardDecorations.None,
    icon: ImageVector? = null,
    footer: (@Composable () -> Unit)? = null,
    orientation: Side = Side.WHITE,
) {
    val c = ShahTheme.colors
    val shape = ShahShape.card
    Row(
        modifier
            .width(ShahLayout.railTileWidth)
            .heightIn(min = ShahLayout.railTileHeight)
            .clip(shape)
            .background(c.surface)
            .border(1.dp, c.outline, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(ShahSpace.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ShahSpace.md),
    ) {
        when {
            board != null -> Box(Modifier.size(ShahLayout.railTileBoard)) {
                val state = remember(board, orientation) { ChessBoardState(board, orientation) }
                ChessBoard(
                    state = state,
                    modifier = Modifier.size(ShahLayout.railTileBoard).clearAndSetSemantics {},
                    decorations = decorations,
                    inset = true,
                )
                // Swallow nothing, but sit above the board so its gesture handler never consumes the tile's tap.
                Box(Modifier.matchParentSize().pointerInput(Unit) {})
            }
            icon != null -> Box(
                Modifier.size(56.dp).clip(RoundedCornerShape(ShahSpace.md)).background(c.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = c.onPrimaryContainer, modifier = Modifier.size(28.dp))
            }
        }
        Column(Modifier.weight(1f)) {
            if (kicker != null) {
                Text(kicker, style = ShahTheme.type.caption.copy(fontWeight = FontWeight.Bold), color = c.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(title, style = ShahTheme.type.titleSmall.copy(fontWeight = FontWeight.Bold), color = c.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(subtitle, style = ShahTheme.type.caption.copy(fontWeight = FontWeight.Normal), color = c.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (footer != null) {
                Spacer(Modifier.height(6.dp))
                footer()
            }
        }
    }
}

// -------------------------------------------------------------------------------------------------
// 11. GameRow
// -------------------------------------------------------------------------------------------------

/** Result of a game for the [GameRow] stripe (the title text always states it too; colour is not the only cue). */
enum class GameResultKind { Win, Loss, Draw, Unknown }

/**
 * Recent-game row: 4dp result stripe at the start (`success` / `danger` / `outlineStrong`), title
 * («فوز/خسارة/تعادل ضد X (rating)»), subtitle (opening · time · date), optional [badges] (mini class
 * counts) and an optional [trailing] accuracy pill (numeric LTR isolate). Min 64dp, one button.
 */
@Composable
fun GameRow(
    title: String,
    subtitle: String,
    result: GameResultKind,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: String? = null,
    badges: (@Composable () -> Unit)? = null,
) {
    val c = ShahTheme.colors
    val stripe = when (result) {
        GameResultKind.Win -> c.success
        GameResultKind.Loss -> c.danger
        GameResultKind.Draw -> c.outlineStrong
        GameResultKind.Unknown -> c.outline
    }
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .height(IntrinsicSize.Min)
            .padding(horizontal = ShahSpace.lg, vertical = ShahSpace.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ShahSpace.md),
    ) {
        Box(
            Modifier
                .width(ShahLayout.gameRowStripe)
                .fillMaxHeight()
                .background(stripe, RoundedCornerShape(ShahLayout.gameRowStripe)),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = ShahTheme.type.titleSmall, color = c.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = ShahTheme.type.labelSmall.copy(fontWeight = FontWeight.Normal), color = c.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (badges != null) badges()
        }
        if (trailing != null) {
            Text(
                ltrIsolate(trailing),
                style = ShahTheme.type.number.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
                color = c.textPrimary,
                maxLines = 1,
                modifier = Modifier
                    .clip(ShahShape.chip)
                    .background(c.surfaceSunken)
                    .padding(horizontal = 10.dp, vertical = ShahSpace.xs),
            )
        }
    }
}

// -------------------------------------------------------------------------------------------------
// 28. BottomNav v2
// -------------------------------------------------------------------------------------------------

/** One side destination of [ShahBottomNav]. */
data class BottomNavItem(val label: String, val icon: ImageVector, val selected: Boolean, val onClick: () -> Unit)

/**
 * BottomNav v2 (replaces DESIGN-SYSTEM §8.5): 78dp + the navigation-bar inset, `navBar` fill with a
 * 1dp `outline` top edge. [start] items, a raised centre Nadeem button, then [end] items; the Row
 * follows layout direction, so in Arabic [start] sits at the right. Selected item = `navIndicator`
 * pill (60 × 32) with `onPrimaryContainer` icon and a bold `textPrimary` label.
 *
 * Centre: 62dp ring (`bg`, 1dp `outline`) holding a 54dp [NadeemAvatar], raised 22dp above the bar,
 * label in `primary` bold. The raised part draws (and takes taps) above the bar, so don't clip the
 * parent. Every slot is a `Role.Tab` in one selectable group; labels wrap instead of truncating.
 */
@Composable
fun ShahBottomNav(
    start: List<BottomNavItem>,
    end: List<BottomNavItem>,
    centreLabel: String,
    onCentre: () -> Unit,
    modifier: Modifier = Modifier,
    centreSelected: Boolean = false,
    centreState: NadeemState = NadeemState.Idle,
) {
    val c = ShahTheme.colors
    val outline = c.outline
    Column(
        modifier
            .fillMaxWidth()
            .background(c.navBar)
            .drawBehind { drawLine(outline, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }
            .windowInsetsPadding(WindowInsets.navigationBars),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = ShahLayout.bottomNavHeight).selectableGroup(),
            verticalAlignment = Alignment.Top,
        ) {
            start.forEach { NavSlot(it, Modifier.weight(1f)) }
            NavCentre(centreLabel, centreSelected, centreState, onCentre, Modifier.weight(1f))
            end.forEach { NavSlot(it, Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun NavSlot(item: BottomNavItem, modifier: Modifier) {
    val c = ShahTheme.colors
    Column(
        modifier
            .heightIn(min = ShahLayout.bottomNavHeight)
            .selectable(
                selected = item.selected,
                onClick = item.onClick,
                role = Role.Tab,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = false, radius = 36.dp, color = c.textPrimary),
            )
            .padding(top = ShahSpace.sm, bottom = 6.dp, start = 2.dp, end = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(ShahLayout.navItemPillWidth, ShahLayout.navItemPillHeight)
                .clip(ShahShape.chip)
                .background(if (item.selected) c.navIndicator else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Icon(item.icon, contentDescription = null, tint = if (item.selected) c.onPrimaryContainer else c.textSecondary, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(3.dp))
        NavLabel(item.label, if (item.selected) c.textPrimary else c.textSecondary, if (item.selected) FontWeight.Bold else FontWeight.Medium)
    }
}

@Composable
private fun NavCentre(label: String, selected: Boolean, state: NadeemState, onClick: () -> Unit, modifier: Modifier) {
    val c = ShahTheme.colors
    Column(
        modifier
            .raisedBy(ShahLayout.navFabRaise)
            .selectable(
                selected = selected,
                onClick = onClick,
                role = Role.Tab,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = false, radius = ShahLayout.navFabRing / 2 + 4.dp, color = c.primary),
            )
            .padding(top = ShahSpace.sm, bottom = 6.dp, start = 2.dp, end = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(ShahLayout.navFabRing)
                .background(c.bg, CircleShape)
                .border(1.dp, c.outline, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            NadeemAvatar(size = ShahLayout.navFabAvatar, state = state, contentDescription = null)
        }
        NavLabel(label, c.primary, FontWeight.Bold)
    }
}

@Composable
private fun NavLabel(text: String, color: Color, weight: FontWeight) {
    // Five slots share the width, so a large system font scale would push the labels to the screen edges
    // (wave9 emulator check, font 1.6). The labels follow the user's scale up to NAV_LABEL_MAX_SCALE only;
    // everything else in the app still uses the full scale.
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale.coerceAtMost(NAV_LABEL_MAX_SCALE))) {
        Text(
            text,
            style = ShahTheme.type.caption.copy(fontWeight = weight, letterSpacing = 0.sp),
            color = color,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private const val NAV_LABEL_MAX_SCALE = 1.3f

/** Draws and hit-tests the content [raise] higher, while reporting [raise] less height to the parent. */
private fun Modifier.raisedBy(raise: Dp): Modifier = layout { measurable, constraints ->
    val r = raise.roundToPx()
    val p = measurable.measure(constraints.copy(minHeight = 0))
    val h = (p.height - r).coerceIn(constraints.minHeight, constraints.maxHeight)
    layout(p.width, h) { p.place(0, -r) }
}

// -------------------------------------------------------------------------------------------------
// StatusChip (home top bar)
// -------------------------------------------------------------------------------------------------

/**
 * Pill status chip from the home top bar («● وصلت مباراة», «⚡ 712»): `surface`, 1dp `outline`,
 * 32dp tall, label 600. Optional leading [dotColor] (8dp) or [icon] (16dp). Wrap numbers in
 * [ltrIsolate] yourself if they share the chip with Arabic text. Clickable chips get a 48dp touch target.
 */
@Composable
fun StatusChip(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    dotColor: Color? = null,
    onClick: (() -> Unit)? = null,
) {
    val c = ShahTheme.colors
    val chip: @Composable (Modifier) -> Unit = { m ->
        Row(
            m
                .height(ShahLayout.statusChipHeight)
                .clip(ShahShape.chip)
                .background(c.surface)
                .border(1.dp, c.outline, ShahShape.chip)
                .padding(horizontal = ShahSpace.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (dotColor != null) Box(Modifier.size(8.dp).background(dotColor, CircleShape))
            if (icon != null) Icon(icon, contentDescription = null, tint = c.textPrimary, modifier = Modifier.size(16.dp))
            Text(text, style = ShahTheme.type.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = c.textPrimary, maxLines = 1)
        }
    }
    if (onClick != null) {
        Box(
            modifier
                .heightIn(min = ShahLayout.minTouch)
                .clip(ShahShape.chip)
                .clickable(role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { chip(Modifier) }
    } else {
        chip(modifier.semantics(mergeDescendants = true) {})
    }
}

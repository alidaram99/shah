package io.miro.shah.core.designsystem.components

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.miro.shah.core.designsystem.BadgeTokens
import io.miro.shah.core.designsystem.MoveQuality
import io.miro.shah.core.designsystem.R
import io.miro.shah.core.designsystem.board.MoveQualityBadge
import io.miro.shah.core.designsystem.ShahDuration
import io.miro.shah.core.designsystem.ShahEasing
import io.miro.shah.core.designsystem.ShahElevation
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahRadius
import io.miro.shah.core.designsystem.ShahShape
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahStateLayer
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.ltrIsolate

// -------------------------------------------------------------------------------------------------
// Cards (§8.2)
// -------------------------------------------------------------------------------------------------

enum class CardStyle { Flat, Hero }

/**
 * `surface`, radius `lg`, padding 16, no border in light. Hero = e1 (shadow in light; `surfaceRaised`
 * + 1dp outline in dark). Clickable cards get a clipped state layer and focus ring; disabled = 38%.
 */
@Composable
fun ShahCard(
    modifier: Modifier = Modifier,
    style: CardStyle = CardStyle.Flat,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    contentPadding: Dp = ShahLayout.cardPadding,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = ShahTheme.colors
    val shape = ShahShape.card
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val hero = style == CardStyle.Hero
    val fill = if (hero && c.isDark) c.surfaceRaised else c.surface
    Column(
        modifier
            .focusRing(focused, shape)
            .then(if (hero && !c.isDark) Modifier.shadow(ShahElevation.e1 * 2, shape, ambientColor = ShahElevation.shadowColor, spotColor = ShahElevation.shadowColor) else Modifier)
            .clip(shape)
            .background(fill)
            .then(if (hero && c.isDark) Modifier.border(1.dp, c.outline, shape) else Modifier)
            .then(
                if (onClick != null) Modifier.clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
                else Modifier,
            )
            .drawWithContent {
                drawContent()
                if (pressed) drawRect(c.textPrimary.copy(alpha = ShahStateLayer.pressed))
            }
            .alpha(if (enabled) 1f else ShahStateLayer.disabledContent)
            .padding(contentPadding),
        content = content,
    )
}

/** List card: whole card tappable, title + optional body, trailing auto-mirrored chevron. */
@Composable
fun ShahListCard(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    body: String? = null,
    leading: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
) {
    val c = ShahTheme.colors
    ShahCard(modifier.fillMaxWidth(), onClick = onClick, enabled = enabled) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (leading != null) { leading(); Spacer(Modifier.width(ShahSpace.md)) }
            Column(Modifier.weight(1f)) {
                Text(title, style = ShahTheme.type.titleSmall, color = c.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (body != null) Text(body, style = ShahTheme.type.bodySmall, color = c.textSecondary)
            }
            Icon(ShahIcons.ChevronEnd, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(24.dp))
        }
    }
}

// -------------------------------------------------------------------------------------------------
// Chips (§8.3)
// -------------------------------------------------------------------------------------------------

/** Filter chip: unselected `surface` + 1dp `outlineStrong`; selected `primaryContainer` + check. */
@Composable
fun ShahFilterChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val c = ShahTheme.colors
    val fill by animateColorAsState(if (selected) c.primaryContainer else c.surface, tween(ShahDuration.micro), label = "chipFill")
    ChipFrame(
        modifier = modifier.selectable(selected = selected, enabled = enabled, role = Role.Checkbox, onClick = onClick),
        fill = fill,
        border = if (selected) null else BorderStroke(1.dp, c.outlineStrong),
    ) {
        if (selected) Icon(ShahIcons.Check, contentDescription = null, tint = c.onPrimaryContainer, modifier = Modifier.size(16.dp))
        Text(label, style = ShahTheme.type.label, color = if (!enabled) c.textDisabled else if (selected) c.onPrimaryContainer else c.textPrimary)
    }
}

/** Suggestion chip (coach quick replies): `surfaceSunken`, with 1dp `outline` border in dark theme. */
@Composable
fun ShahSuggestionChip(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = ShahTheme.colors
    val border = if (c.isDark) BorderStroke(1.dp, c.outline) else null
    ChipFrame(modifier.clickable(role = Role.Button, onClick = onClick), c.surfaceSunken, border) {
        Text(label, style = ShahTheme.type.label, color = c.textPrimary)
    }
}

/**
 * SAN inside text: `surfaceSunken` (+ 1dp `outline` border in dark), radius `sm`, notation style,
 * LTR-isolated. Optional mini [quality] badge sits AFTER the SAN (matching strip & table). Tap
 * shows that position.
 */
@Composable
fun MoveChip(
    san: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    current: Boolean = false,
    quality: MoveQuality? = null,
) {
    val c = ShahTheme.colors
    Row(
        modifier
            .heightIn(min = 32.dp)
            .clip(ShahShape.moveChip)
            .background(if (current) c.primaryContainer else c.surfaceSunken)
            .then(if (c.isDark && !current) Modifier.border(1.dp, c.outline, ShahShape.moveChip) else Modifier)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = ShahSpace.sm, vertical = ShahSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ShahSpace.xs),
    ) {
        Text(ltrIsolate(san), style = ShahTheme.type.notation, color = if (current) c.onPrimaryContainer else c.textPrimary)
        if (quality != null) MoveQualityBadge(quality, size = BadgeTokens.miniSize)
    }
}

@Composable
private fun ChipFrame(modifier: Modifier, fill: Color, border: BorderStroke?, content: @Composable RowScope.() -> Unit) {
    Box(modifier.heightIn(min = ShahLayout.minTouch), contentAlignment = Alignment.Center) {
        Row(
            Modifier
                .heightIn(min = ShahLayout.chipHeight)
                .clip(ShahShape.chip)
                .background(fill)
                .then(if (border != null) Modifier.border(border, ShahShape.chip) else Modifier)
                .padding(horizontal = ShahSpace.lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ShahSpace.xs),
            content = content,
        )
    }
}

/** A single chip row that scrolls horizontally with 16dp fades at both edges (max 2 rows on main screens). */
@Composable
fun ChipRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val scroll = rememberScrollState()
    val fade = 16.dp
    Row(
        modifier
            .fillMaxWidth()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val f = fade.toPx()
                if (scroll.value > 0 || scroll.maxValue > 0) {
                    drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), 0f, f), blendMode = BlendMode.DstIn)
                    drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), size.width - f, size.width), blendMode = BlendMode.DstIn)
                }
            }
            .horizontalScroll(scroll)
            .padding(horizontal = ShahSpace.lg),
        horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

// -------------------------------------------------------------------------------------------------
// Segmented control (§8.4)
// -------------------------------------------------------------------------------------------------

/** 2–4 options, height 40, track `surfaceSunken`, selected thumb `surface` + e1, thumb slides at `short`. */
@Composable
fun ShahSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    require(options.size in 2..4) { "Segmented control takes 2–4 options" }
    val c = ShahTheme.colors
    val reduce = ShahTheme.reduceMotion
    if (LocalDensity.current.fontScale > 1f) {
        Column(modifier.fillMaxWidth().selectableGroup().clip(ShahShape.chip).background(c.surfaceSunken)) {
            options.forEachIndexed { i, label ->
                val selected = i == selectedIndex
                Box(
                    Modifier.fillMaxWidth().heightIn(min = ShahLayout.minTouch)
                        .background(if (selected) c.primaryContainer else Color.Transparent)
                        .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(i) })
                        .padding(horizontal = ShahSpace.md, vertical = ShahSpace.xs),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, style = ShahTheme.type.label, color = if (selected) c.onPrimaryContainer else c.textSecondary)
                }
            }
        }
        return
    }
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(ShahLayout.segmentedHeight + 8.dp)
            .padding(vertical = 4.dp),
    ) {
        val segW = maxWidth / options.size
        val thumbX by animateDpAsState(segW * selectedIndex, if (reduce) tween(0) else tween(ShahDuration.short, easing = ShahEasing.Standard), label = "thumb")
        Box(
            Modifier
                .fillMaxWidth()
                .height(ShahLayout.segmentedHeight)
                .clip(ShahShape.chip)
                .background(c.surfaceSunken),
        ) {
            // offset() follows layout direction, so in RTL the first option sits at the right.
            Box(
                Modifier
                    .offset(x = thumbX)
                    .width(segW)
                    .fillMaxHeight()
                    .padding(3.dp)
                    .shadow(if (c.isDark) 0.dp else ShahElevation.e1 * 2, ShahShape.chip)
                    .background(if (c.isDark) c.primaryContainer else c.surface, ShahShape.chip),
            )
            Row(Modifier.fillMaxWidth().fillMaxHeight().selectableGroup()) {
                options.forEachIndexed { i, label ->
                    val selected = i == selectedIndex
                    val selectedText = if (c.isDark) c.onPrimaryContainer else c.textPrimary
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(ShahShape.chip)
                            .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(i) }),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, style = ShahTheme.type.label, color = if (selected) selectedText else c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------------------------------------------------
// Bottom navigation / tab bar (§8.5)
// -------------------------------------------------------------------------------------------------

@Immutable
data class ShahTab(val label: String, val icon: ImageVector, val selectedIcon: ImageVector, val showDot: Boolean = false)

object ShahTabs {
    /**
     * The four destinations in order (start → end): Today · My games · Coach · Me. Labels come from
     * `:app` (`tab_today`, `tab_games`, `tab_coach`, `tab_me` — tab strings live in one module).
     */
    fun default(today: String, games: String, coach: String, me: String, todayDot: Boolean = false) = listOf(
        ShahTab(today, ShahIcons.Today, ShahIcons.TodayFilled, showDot = todayDot),
        ShahTab(games, ShahIcons.Games, ShahIcons.GamesFilled),
        ShahTab(coach, ShahIcons.Coach, ShahIcons.CoachFilled),
        ShahTab(me, ShahIcons.Me, ShahIcons.MeFilled),
    )
}

/**
 * 72dp + system inset, `navBar` fill, e2 only when content scrolls under it. Active: 64×32 indicator
 * pill, filled icon, label `onPrimaryContainer` 600. Inactive: outlined icon, `textSecondary`. Labels
 * always shown. In RTL "Today" is at the far right (Row order follows layout direction).
 */
@Composable
fun ShahTabBar(
    tabs: List<ShahTab>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    elevated: Boolean = false,
    windowInsetsPadding: Modifier = Modifier,
) {
    val c = ShahTheme.colors
    val newLabel = stringResource(R.string.a11y_new_items)
    Column(
        modifier
            .fillMaxWidth()
            .then(if (elevated && !c.isDark) Modifier.shadow(ShahElevation.e2, RoundedCornerShape(0.dp), ambientColor = ShahElevation.shadowColor, spotColor = ShahElevation.shadowColor) else Modifier)
            .background(if (elevated && c.isDark) c.surfaceRaised else c.navBar)
            .then(windowInsetsPadding),
    ) {
        if (elevated && c.isDark) Box(Modifier.fillMaxWidth().height(1.dp).background(c.outline))
        Row(Modifier.fillMaxWidth().height(ShahLayout.bottomNavHeight).selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
            tabs.forEachIndexed { i, tab ->
                val selected = i == selectedIndex
                val indicator by animateColorAsState(if (selected) c.navIndicator else Color.Transparent, tween(ShahDuration.short), label = "navInd")
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .selectable(
                            selected = selected,
                            onClick = { onSelect(i) },
                            role = Role.Tab,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = ripple(bounded = false, radius = 40.dp, color = c.textPrimary),
                        )
                        .semantics { if (tab.showDot) stateDescription = newLabel },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(Modifier.size(64.dp, 32.dp).clip(ShahShape.chip).background(indicator), contentAlignment = Alignment.Center) {
                        Icon(
                            if (selected) tab.selectedIcon else tab.icon,
                            contentDescription = null,
                            tint = if (selected) c.onPrimaryContainer else c.textSecondary,
                            modifier = Modifier.size(24.dp),
                        )
                        if (tab.showDot) {
                            Box(Modifier.align(Alignment.TopEnd).offset(x = (-14).dp, y = 3.dp).size(8.dp).background(c.accent, CircleShape))
                        }
                    }
                    Spacer(Modifier.height(ShahSpace.xs))
                    Text(
                        tab.label,
                        style = if (selected) ShahTheme.type.labelSmall.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold) else ShahTheme.type.labelSmall,
                        color = if (selected) c.onPrimaryContainer else c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

// -------------------------------------------------------------------------------------------------
// Top bars
// -------------------------------------------------------------------------------------------------

/**
 * Small top bar (64dp): optional back (auto-mirrored), title (`title`, heading), actions at the end.
 * [elevated] after content scrolls under it (e2: shadow in light, `surfaceRaised` + outline in dark).
 */
@Composable
fun ShahTopBar(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    subtitle: String? = null,
    elevated: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val c = ShahTheme.colors
    Column(
        modifier
            .fillMaxWidth()
            .then(if (elevated && !c.isDark) Modifier.shadow(ShahElevation.e2, RoundedCornerShape(0.dp), ambientColor = ShahElevation.shadowColor, spotColor = ShahElevation.shadowColor) else Modifier)
            .background(if (elevated && c.isDark) c.surfaceRaised else c.bg),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = ShahLayout.topBarHeight).padding(horizontal = ShahSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) ShahIconButton(ShahIcons.Back, stringResource(R.string.action_back), onBack)
            else Spacer(Modifier.width(ShahSpace.md))
            val lines = if (LocalDensity.current.fontScale > 1f) Int.MAX_VALUE else 1
            Column(Modifier.weight(1f).padding(horizontal = ShahSpace.xs)) {
                Text(title, style = ShahTheme.type.title, color = c.textPrimary, maxLines = lines, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
                if (subtitle != null) Text(subtitle, style = ShahTheme.type.caption, color = c.textSecondary, maxLines = lines, overflow = TextOverflow.Ellipsis)
            }
            Row(verticalAlignment = Alignment.CenterVertically, content = actions)
        }
        if (elevated && c.isDark) Box(Modifier.fillMaxWidth().height(1.dp).background(c.outline))
    }
}

/** Large title variant (tab roots): 48dp of headline above content; collapses into [ShahTopBar] on scroll (caller swaps). */
@Composable
fun ShahLargeTopBar(title: String, modifier: Modifier = Modifier, supporting: String? = null, actions: @Composable RowScope.() -> Unit = {}) {
    val c = ShahTheme.colors
    Column(modifier.fillMaxWidth().background(c.bg).padding(horizontal = ShahLayout.screenPadding)) {
        Row(Modifier.fillMaxWidth().height(ShahSpace.x5), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End, content = actions)
        Text(title, style = ShahTheme.type.headline, color = c.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
        if (supporting != null) Text(supporting, style = ShahTheme.type.bodySmall, color = c.textSecondary)
        Spacer(Modifier.height(ShahSpace.md))
    }
}

/** Section header inside lists/settings: `labelSmall` in `primary`, 16dp above the group. */
@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = ShahTheme.type.labelSmall,
        color = ShahTheme.colors.primary,
        modifier = modifier.padding(start = ShahLayout.screenPadding, end = ShahLayout.screenPadding, top = ShahSpace.lg, bottom = ShahSpace.xs).semantics { heading() },
    )
}

internal val isRtl: Boolean
    @Composable get() = LocalLayoutDirection.current == LayoutDirection.Rtl

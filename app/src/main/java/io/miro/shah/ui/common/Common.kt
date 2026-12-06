package io.miro.shah.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.ScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahShape
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.ShahTopBar
import io.miro.shah.core.designsystem.ltrIsolate

/**
 * The brand mark (DESIGN-SYSTEM §1): a king-head dome on a collar with the three dots of «ش» above it, two below
 * and one centred on top. Dots in saffron, silhouette in [ShahTheme.colors.primary]. Never mirrored.
 */
@Composable
fun BrandMark(size: Dp, modifier: Modifier = Modifier, description: String? = null) {
    val c = ShahTheme.colors
    Canvas(modifier.size(size).then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)) {
        val u = this.size.width / 48f // 48-unit grid, same geometry as the launcher icon foreground
        val dot = 3.4f * u
        drawCircle(c.accent, dot, Offset(17.6f * u, 12.4f * u))
        drawCircle(c.accent, dot, Offset(30.4f * u, 12.4f * u))
        drawCircle(c.accent, dot, Offset(24f * u, 5.6f * u))
        val dome = Path().apply {
            moveTo(12.5f * u, 35f * u)
            cubicTo(12.5f * u, 25f * u, 17.5f * u, 19f * u, 24f * u, 19f * u)
            cubicTo(30.5f * u, 19f * u, 35.5f * u, 25f * u, 35.5f * u, 35f * u)
            close()
        }
        drawPath(dome, c.primary)
        drawRoundRect(c.primary, Offset(10.5f * u, 37.5f * u), Size(27f * u, 5.5f * u), androidx.compose.ui.geometry.CornerRadius(2.2f * u))
    }
}

/** Wordmark: «شاه» in Arabic UI, "Shah" otherwise (onboarding and About only). */
@Composable
fun Wordmark(text: String, modifier: Modifier = Modifier) {
    Text(text, style = ShahTheme.type.display.copy(fontWeight = FontWeight.Bold), color = ShahTheme.colors.textPrimary, modifier = modifier)
}

/** Pushed full-screen layout: small top bar with back, scrolling body, system bars respected. */
@Composable
fun PushedScreen(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    actions: @Composable RowScope.() -> Unit = {},
    bottomBar: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxSize().background(ShahTheme.colors.bg)) {
        ShahTopBar(title, Modifier.statusBarsPadding(), onBack = onBack, elevated = scroll.value > 0, actions = actions)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).then(if (bottomBar == null) Modifier.navigationBarsPadding() else Modifier),
            content = content,
        )
        if (bottomBar != null) {
            Column(
                Modifier.fillMaxWidth().background(ShahTheme.colors.bg).navigationBarsPadding()
                    .padding(horizontal = ShahLayout.screenPadding, vertical = ShahSpace.md),
                content = bottomBar,
            )
        }
    }
}

/** Selectable option card (radio semantics): 2dp `primary` border when selected, disabled at 38 %. */
@Composable
fun OptionCard(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    showRadio: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = ShahTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .clip(ShahShape.card)
            .background(if (selected) c.primaryContainer.copy(alpha = 0.45f) else c.surface)
            .border(if (selected) 2.dp else 1.dp, if (selected) c.primary else c.outline, ShahShape.card)
            .selectable(selected = selected, enabled = enabled, role = if (showRadio) Role.RadioButton else Role.Button, onClick = onClick)
            .padding(horizontal = ShahSpace.lg, vertical = ShahSpace.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(Modifier.size(40.dp).background(if (enabled) c.primaryContainer else c.surfaceSunken, CircleShape), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = if (enabled) c.onPrimaryContainer else c.textDisabled, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(ShahSpace.md))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = ShahTheme.type.titleSmall, color = if (enabled) c.textPrimary else c.textDisabled)
            if (subtitle != null) Text(subtitle, style = ShahTheme.type.bodySmall, color = if (enabled) c.textSecondary else c.textDisabled)
        }
        if (trailing != null) trailing()
        if (showRadio) {
            RadioButton(
                selected = selected, onClick = null, enabled = enabled,
                colors = RadioButtonDefaults.colors(selectedColor = c.primary, unselectedColor = c.outlineStrong, disabledUnselectedColor = c.textDisabled),
            )
        }
    }
}

/** 32–56dp initial avatar on `primaryContainer` (players, the found Chess.com card). */
@Composable
fun InitialAvatar(name: String, size: Dp = 40.dp, modifier: Modifier = Modifier) {
    val c = ShahTheme.colors
    Box(modifier.size(size).background(c.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
        Text(name.take(1).uppercase(), style = ShahTheme.type.titleSmall, color = c.onPrimaryContainer)
    }
}

/** A result line: icon + text (+ optional trailing action), used in import/sync results. */
@Composable
fun ResultLine(icon: ImageVector, text: String, tint: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier, strong: Boolean = false, action: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(ShahSpace.md))
        Text(text, style = if (strong) ShahTheme.type.titleSmall else ShahTheme.type.body, color = ShahTheme.colors.textPrimary, modifier = Modifier.weight(1f))
        if (action != null) action()
    }
}

/** Centered column for onboarding-like pages, max content width on tablets. */
@Composable
fun PageColumn(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = ShahLayout.maxContentWidth).fillMaxWidth().padding(horizontal = ShahLayout.screenPadding), content = content)
    }
}

/** LTR-isolated username/handle text. */
fun handle(text: String) = ltrIsolate(text)

/** Text that stays centred (headlines on onboarding). */
val Center = TextAlign.Center

package io.miro.shah.core.designsystem.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.miro.shah.core.designsystem.R
import io.miro.shah.core.designsystem.ShahColors
import io.miro.shah.core.designsystem.ShahDuration
import io.miro.shah.core.designsystem.ShahEasing
import io.miro.shah.core.designsystem.ShahElevation
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahMotion
import io.miro.shah.core.designsystem.ShahShape
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahStateLayer
import io.miro.shah.core.designsystem.ShahTheme
import androidx.compose.animation.core.tween

/** DESIGN-SYSTEM §8.1. Exactly ONE [Primary] may be visible per screen. */
enum class ButtonVariant { Primary, Secondary, Outline, Ghost, Destructive }

enum class ButtonSize(val height: Dp) { Large(ShahLayout.buttonHeightLarge), Regular(ShahLayout.buttonHeight), Small(ShahLayout.buttonHeightSmall) }

private data class ButtonColors(val fill: Color, val pressedFill: Color, val content: Color, val border: Color?)

private fun ShahColors.buttonColors(v: ButtonVariant): ButtonColors = when (v) {
    ButtonVariant.Primary -> ButtonColors(primary, primaryPressed, onPrimary, null)
    ButtonVariant.Secondary -> ButtonColors(primaryContainer, primaryContainer, onPrimaryContainer, null)
    ButtonVariant.Outline -> ButtonColors(Color.Transparent, Color.Transparent, textPrimary, outlineStrong)
    ButtonVariant.Ghost -> ButtonColors(Color.Transparent, Color.Transparent, primary, null)
    ButtonVariant.Destructive -> ButtonColors(danger, danger, onDanger, null)
}

/**
 * Shah button. States: enabled, pressed (fill → `primaryPressed` for primary, +12% state layer for the
 * rest, scale 0.97 at `micro`), focused (2dp `focusRing` outside with a 2dp gap), disabled, loading
 * (label replaced by a 20dp spinner, width locked, not tappable, TalkBack "Loading").
 * Small buttons keep a 48dp touch target.
 */
@Composable
fun ShahButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: ButtonVariant = ButtonVariant.Primary,
    size: ButtonSize = ButtonSize.Regular,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: ImageVector? = null,
    fullWidth: Boolean = false,
    contentColor: Color? = null,
) {
    val c = ShahTheme.colors
    val bc = c.buttonColors(variant)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        if (pressed && enabled && !loading && !ShahTheme.reduceMotion) ShahMotion.pressScale else 1f,
        tween(ShahDuration.micro, easing = ShahEasing.Standard), label = "press",
    )
    val shape = ShahShape.button
    val fill = when {
        !enabled -> if (variant == ButtonVariant.Ghost || variant == ButtonVariant.Outline) Color.Transparent else c.surfaceSunken
        pressed && variant == ButtonVariant.Primary -> bc.pressedFill
        else -> bc.fill
    }
    val activeContent = contentColor ?: bc.content
    val content = if (enabled) activeContent else c.textDisabled
    val loadingLabel = stringResource(R.string.state_loading)
    val hPad = if (variant == ButtonVariant.Ghost) ShahSpace.md else ShahSpace.xxl

    Box(
        modifier
            .defaultMinSize(minHeight = ShahLayout.minTouch)
            .then(if (fullWidth) Modifier.fillMaxWidthCompat() else Modifier)
            .semantics(mergeDescendants = true) {
                if (loading) {
                    contentDescription = loadingLabel
                    stateDescription = loadingLabel
                }
            }
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled && !loading,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .scale(scale)
                .focusRing(focused, shape)
                .sizeIn(minWidth = ShahLayout.buttonMinWidth, minHeight = size.height)
                .then(if (fullWidth) Modifier.fillMaxWidthCompat() else Modifier)
                .clip(shape)
                .drawWithContent {
                    drawRect(fill)
                    if (pressed && variant != ButtonVariant.Primary && enabled) drawRect(activeContent.copy(alpha = ShahStateLayer.pressed))
                    drawContent()
                }
                .then(if (bc.border != null) Modifier.border(BorderStroke(1.dp, if (enabled) bc.border else c.outline), shape) else Modifier)
                .padding(horizontal = hPad),
            contentAlignment = Alignment.Center,
        ) {
            // Keep the label laid out (invisible) while loading so the width doesn't jump.
            Row(
                horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.drawWithContent { if (!loading) drawContent() },
            ) {
                if (icon != null) Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(20.dp))
                Text(text, style = ShahTheme.type.label, color = content, textAlign = TextAlign.Center)
            }
            if (loading) CircularProgressIndicator(Modifier.size(20.dp), color = content, strokeWidth = 2.dp)
        }
    }
}

/** 24dp icon in a 48dp target. [contentDescription] is required (both languages via strings.xml). */
@Composable
fun ShahIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = ShahTheme.colors.textPrimary,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier
            .size(ShahLayout.minTouch)
            .focusRing(focused, CircleShape)
            .clip(CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = ripple(bounded = true, color = ShahTheme.colors.textPrimary),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = if (enabled) tint else ShahTheme.colors.textDisabled, modifier = Modifier.size(24.dp))
    }
}

/** Extended FAB (My games › New game): primary, icon + label, e3, 56dp. */
@Composable
fun ShahExtendedFab(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = ShahTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(ShahSpace.lg)
    Row(
        modifier
            .focusRing(focused, shape)
            .shadow(if (c.isDark) 0.dp else ShahElevation.e3, shape, ambientColor = ShahElevation.shadowColor, spotColor = ShahElevation.shadowColor)
            .clip(shape)
            .drawWithContent { drawRect(if (pressed) c.primaryPressed else c.primary); drawContent() }
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .sizeIn(minHeight = ShahLayout.buttonHeightLarge)
            .padding(PaddingValues(start = ShahSpace.lg, end = ShahSpace.xl)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
    ) {
        Icon(icon, contentDescription = null, tint = c.onPrimary, modifier = Modifier.size(24.dp))
        Text(text, style = ShahTheme.type.label, color = c.onPrimary)
    }
}

/** 2dp focus ring drawn 2dp outside the shape (keyboard/switch access only). Does not change layout. */
@Composable
fun Modifier.focusRing(focused: Boolean, shape: Shape): Modifier {
    if (!focused) return this
    val ring = ShahTheme.colors.focusRing
    return this.drawWithContent {
        drawContent()
        val gap = 2.dp.toPx()
        val w = 2.dp.toPx()
        val grow = gap + w / 2f
        val outline = shape.createOutline(Size(size.width + 2 * grow, size.height + 2 * grow), layoutDirection, this)
        translate(-grow, -grow) { drawOutline(outline, ring, style = Stroke(w)) }
    }
}

private fun Modifier.fillMaxWidthCompat(): Modifier = this.fillMaxWidth()

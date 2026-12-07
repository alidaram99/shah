package io.miro.shah.core.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.miro.shah.core.designsystem.R
import io.miro.shah.core.designsystem.ShahElevation
import io.miro.shah.core.designsystem.ShahHaptic
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahShape
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.rememberShahHaptics

// -------------------------------------------------------------------------------------------------
// List rows, switch, slider (§8.17)
// -------------------------------------------------------------------------------------------------

/**
 * Settings/list row: 56dp (one line) or 72dp (with summary), leading 24dp icon in `textSecondary`,
 * title `titleSmall`, summary `bodySmall`, trailing control or chevron. The whole row is tappable.
 */
@Composable
fun ShahListRow(
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    leadingIcon: ImageVector? = null,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    showChevron: Boolean = onClick != null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = ShahTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = if (summary != null) ShahLayout.listRowTwoLine else ShahLayout.listRow)
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = ShahLayout.screenPadding, vertical = ShahSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) {
            Icon(leadingIcon, contentDescription = null, tint = if (enabled) c.textSecondary else c.textDisabled, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(ShahSpace.lg))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = ShahTheme.type.titleSmall, color = if (enabled) c.textPrimary else c.textDisabled, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (summary != null) Text(summary, style = ShahTheme.type.bodySmall, color = if (enabled) c.textSecondary else c.textDisabled)
        }
        if (trailing != null) { Spacer(Modifier.width(ShahSpace.md)); trailing() }
        else if (showChevron) Icon(ShahIcons.ChevronEnd, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(24.dp))
    }
}

/** List row with a switch; tapping the row toggles. Haptic ToggleOn/ToggleOff. */
@Composable
fun ShahSwitchRow(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier, summary: String? = null, leadingIcon: ImageVector? = null, enabled: Boolean = true) {
    val haptics = rememberShahHaptics()
    val toggle = { v: Boolean -> haptics.perform(if (v) ShahHaptic.ToggleOn else ShahHaptic.ToggleOff); onCheckedChange(v) }
    ShahListRow(
        title, modifier.semantics(mergeDescendants = true) {}, summary, leadingIcon,
        onClick = { toggle(!checked) }, enabled = enabled, showChevron = false,
        trailing = { ShahSwitch(checked, null, enabled = enabled) },
    )
}

/** M3 switch in Shah colours: on = `primary` track; off = `surfaceSunken` + 2dp `outlineStrong`. Mirrors in RTL. */
@Composable
fun ShahSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val c = ShahTheme.colors
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = c.onPrimary,
            checkedTrackColor = c.primary,
            checkedBorderColor = c.primary,
            uncheckedThumbColor = c.outlineStrong,
            uncheckedTrackColor = c.surfaceSunken,
            uncheckedBorderColor = c.outlineStrong,
            disabledCheckedTrackColor = c.textDisabled,
            disabledUncheckedTrackColor = c.surfaceSunken,
            disabledUncheckedThumbColor = c.textDisabled,
            disabledUncheckedBorderColor = c.textDisabled,
        ),
    )
}

/** Slider: 4dp track, active `primary`, inactive `surfaceSunken`; discrete sliders show ticks. */
@Composable
fun ShahSlider(value: Float, onValueChange: (Float) -> Unit, modifier: Modifier = Modifier, steps: Int = 0, valueRange: ClosedFloatingPointRange<Float> = 0f..1f, enabled: Boolean = true) {
    val c = ShahTheme.colors
    Slider(
        value = value, onValueChange = onValueChange, modifier = modifier, enabled = enabled, steps = steps, valueRange = valueRange,
        colors = SliderDefaults.colors(
            thumbColor = c.primary, activeTrackColor = c.primary, inactiveTrackColor = if (c.isDark) c.outline else c.surfaceSunken,
            activeTickColor = c.onPrimary, inactiveTickColor = c.outlineStrong,
        ),
    )
}

// -------------------------------------------------------------------------------------------------
// Inputs (§8.13)
// -------------------------------------------------------------------------------------------------

/**
 * Masks a saved secret as 8 bullets plus its last 4 characters ("••••••••3f9A", DESIGN-SYSTEM §8.13).
 * Empty strings stay empty; values of 4 or fewer characters show 8 bullets only so short secrets
 * are never revealed in full.
 */
class LastFourMask(
    private val bulletCount: Int = 8,
    private val visibleSuffix: Int = 4,
    private val maskChar: Char = '•',
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        if (raw.isEmpty()) return TransformedText(AnnotatedString(""), OffsetMapping.Identity)
        val prefix = maskChar.toString().repeat(bulletCount)
        val suffix = if (raw.length > visibleSuffix) raw.takeLast(visibleSuffix) else ""
        val out = prefix + suffix
        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int {
                val o = offset.coerceIn(0, raw.length)
                if (suffix.isEmpty()) return (o * out.length / raw.length).coerceIn(0, out.length)
                val hiddenLen = raw.length - suffix.length
                return if (o <= hiddenLen) {
                    (o * bulletCount / hiddenLen).coerceIn(0, bulletCount)
                } else {
                    (bulletCount + (o - hiddenLen)).coerceIn(0, out.length)
                }
            }

            override fun transformedToOriginal(offset: Int): Int {
                val t = offset.coerceIn(0, out.length)
                if (suffix.isEmpty()) return (t * raw.length / out.length).coerceIn(0, raw.length)
                val hiddenLen = raw.length - suffix.length
                return if (t <= bulletCount) {
                    (t * hiddenLen / bulletCount).coerceIn(0, hiddenLen)
                } else {
                    (hiddenLen + (t - bulletCount)).coerceIn(0, raw.length)
                }
            }
        }
        return TransformedText(AnnotatedString(out), mapping)
    }
}

/** Resolves text/placeholder style for [ShahTextField]: forces LTR & left alignment when [forceLtr]. */
internal fun resolveFieldTextStyle(
    body: TextStyle,
    notation: TextStyle,
    forceLtr: Boolean,
    color: Color,
): TextStyle = if (forceLtr) {
    notation.copy(
        fontSize = body.fontSize,
        color = color,
        textDirection = TextDirection.Ltr,
        textAlign = TextAlign.Left,
    )
} else {
    body.copy(color = color)
}

/** Trailing Paste ghost button for secret/key inputs (DESIGN-SYSTEM §8.13). */
@Composable
fun PasteTrailingButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    ShahButton(
        text = stringResource(R.string.action_paste),
        onClick = onClick,
        modifier = modifier,
        variant = ButtonVariant.Ghost,
        size = ButtonSize.Small,
        enabled = enabled,
        icon = ShahIcons.Paste,
    )
}

/**
 * Filled text field: label ABOVE (not floating, keeps Arabic legible), `surfaceSunken`, radius `md`,
 * 56dp, 1dp `outlineStrong`. Focused: 2dp `primary`. Error: 2dp `danger` + icon + message. [secret]
 * masks the value (AI key): no reveal toggle; when `secret && readOnly` (saved state) displays
 * [LastFourMask] ("••••••••3f9A"). When `ltr || secret`, input and placeholder run LTR left-aligned
 * while the label above stays in the app's reading direction. Use [trailing] for actions such as
 * [PasteTrailingButton].
 */
@Composable
fun ShahTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    error: String? = null,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    secret: Boolean = false,
    singleLine: Boolean = true,
    ltr: Boolean = false,
    imeAction: ImeAction = ImeAction.Done,
    onImeAction: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = ShahTheme.colors
    var focused by remember { mutableStateOf(false) }
    val forceLtr = ltr || secret
    val borderColor = when {
        error != null -> c.danger
        focused -> c.primary
        !enabled -> c.outline
        else -> c.outlineStrong
    }
    val borderW = if (error != null || focused) 2.dp else 1.dp
    val textStyle = resolveFieldTextStyle(
        body = ShahTheme.type.body,
        notation = ShahTheme.type.notation,
        forceLtr = forceLtr,
        color = if (enabled) c.textPrimary else c.textDisabled,
    )
    val placeholderStyle = textStyle.copy(color = c.textSecondary)
    val visualTransformation = when {
        secret && readOnly -> remember { LastFourMask() }
        secret -> remember { PasswordVisualTransformation() }
        else -> VisualTransformation.None
    }
    val onIme by rememberUpdatedState(onImeAction)
    Column(modifier) {
        Text(label, style = ShahTheme.type.labelSmall, color = c.textSecondary, modifier = Modifier.padding(bottom = ShahSpace.xs))
        CompositionLocalProvider(LocalTextSelectionColors provides TextSelectionColors(c.primary, c.primary.copy(alpha = 0.3f))) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = enabled,
                readOnly = readOnly,
                singleLine = singleLine,
                textStyle = textStyle,
                cursorBrush = SolidColor(c.primary),
                visualTransformation = visualTransformation,
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (secret) KeyboardType.Password else KeyboardType.Text,
                    autoCorrectEnabled = !forceLtr,
                    imeAction = imeAction,
                ),
                keyboardActions = KeyboardActions(onAny = { onIme?.invoke() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused }
                    .semantics { if (error != null) error(error) },
                decorationBox = { inner ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .background(if (readOnly) c.surface else c.surfaceSunken, ShahShape.input)
                            .border(borderW, borderColor, ShahShape.input)
                            .padding(
                                start = ShahSpace.lg,
                                end = if (trailing != null) ShahSpace.xs else ShahSpace.lg,
                                top = if (trailing != null) ShahSpace.xs else ShahSpace.md,
                                bottom = if (trailing != null) ShahSpace.xs else ShahSpace.md,
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            val fieldDirection = if (forceLtr) LayoutDirection.Ltr else LocalLayoutDirection.current
                            CompositionLocalProvider(LocalLayoutDirection provides fieldDirection) {
                                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                                    if (value.isEmpty() && placeholder != null) {
                                        Text(placeholder, style = placeholderStyle, modifier = Modifier.fillMaxWidth())
                                    }
                                    inner()
                                }
                            }
                        }
                        if (trailing != null) {
                            Spacer(Modifier.width(ShahSpace.xs))
                            trailing()
                        }
                    }
                },
            )
        }
        if (error != null) {
            Row(Modifier.padding(top = ShahSpace.xs), verticalAlignment = Alignment.CenterVertically) {
                Icon(ShahIcons.Error, contentDescription = null, tint = c.danger, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(ShahSpace.xs))
                Text(error, style = ShahTheme.type.bodySmall, color = c.danger)
            }
        }
    }
}

// -------------------------------------------------------------------------------------------------
// Bottom sheet (§8.10) and dialog (§8.11)
// -------------------------------------------------------------------------------------------------

/**
 * Sheet content layout: 32×4 handle 8dp from the top, title, optional supporting text, content, then
 * actions pinned at the bottom (primary full-width on top, ghost below). Used inside
 * [ShahModalBottomSheet]; also usable statically (previews, embedded sheets).
 */
@Composable
fun ShahSheetContent(
    title: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    actions: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = ShahTheme.colors
    Column(modifier.fillMaxWidth().padding(horizontal = ShahSpace.xxl).padding(bottom = ShahSpace.lg)) {
        Box(Modifier.fillMaxWidth().padding(top = ShahSpace.sm, bottom = ShahSpace.lg), contentAlignment = Alignment.Center) {
            Box(Modifier.size(32.dp, 4.dp).background(c.outlineStrong, ShahShape.chip))
        }
        Text(title, style = ShahTheme.type.title, color = c.textPrimary, modifier = Modifier.semantics { heading() })
        if (supporting != null) {
            Spacer(Modifier.height(ShahSpace.xs))
            Text(supporting, style = ShahTheme.type.bodySmall, color = c.textSecondary)
        }
        Spacer(Modifier.height(ShahSpace.lg))
        content()
        if (actions != null) {
            Spacer(Modifier.height(ShahSpace.xxl))
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ShahSpace.xs), content = actions)
        }
    }
}

/** Static sheet surface (top radius `xxl`, e3) for previews and the gallery. */
@Composable
fun ShahSheetSurface(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val c = ShahTheme.colors
    Column(
        modifier
            .fillMaxWidth()
            .then(if (!c.isDark) Modifier.shadow(ShahElevation.e3, ShahShape.sheet, ambientColor = ShahElevation.shadowColor, spotColor = ShahElevation.shadowColor) else Modifier)
            .background(if (c.isDark) c.surfaceRaised else c.surface, ShahShape.sheet)
            .then(if (c.isDark) Modifier.border(1.dp, c.outline, ShahShape.sheet) else Modifier),
        content = content,
    )
}

/**
 * Modal bottom sheet in Shah style. [dismissible] = false while an operation runs (e.g. an update
 * download): swipe/scrim don't dismiss; show a Cancel action instead.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShahModalBottomSheet(
    onDismissRequest: () -> Unit,
    dismissible: Boolean = true,
    /** Default: `surfaceRaised` (dark) / `surface` (light). Nadeem's sheet uses `bg` so his bubbles stand out. */
    containerColor: androidx.compose.ui.graphics.Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = ShahTheme.colors
    val canDismiss by rememberUpdatedState(dismissible)
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { v ->
        canDismiss || v != androidx.compose.material3.SheetValue.Hidden
    })
    ModalBottomSheet(
        onDismissRequest = { if (canDismiss) onDismissRequest() },
        sheetState = state,
        shape = ShahShape.sheet,
        containerColor = containerColor ?: if (c.isDark) c.surfaceRaised else c.surface,
        scrimColor = c.scrim,
        dragHandle = null,
        tonalElevation = 0.dp,
    ) {
        Column(Modifier.navigationBarsPadding(), content = content)
    }
}

/** Dialog body (static): `surface`, radius `xl`, max width 360, padding 24; ghost Cancel + confirm at inline-end. */
@Composable
fun ShahDialogContent(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    destructive: Boolean = false,
) {
    val c = ShahTheme.colors
    Column(
        modifier
            .widthIn(max = 360.dp)
            .then(if (!c.isDark) Modifier.shadow(ShahElevation.e4, ShahShape.dialog, ambientColor = ShahElevation.shadowColor, spotColor = ShahElevation.shadowColor) else Modifier)
            .background(if (c.isDark) c.surfaceRaised else c.surface, ShahShape.dialog)
            .then(if (c.isDark) Modifier.border(1.dp, c.outline, ShahShape.dialog) else Modifier)
            .padding(ShahSpace.xxl),
    ) {
        Text(title, style = ShahTheme.type.title, color = c.textPrimary, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(ShahSpace.md))
        Text(body, style = ShahTheme.type.body, color = c.textSecondary)
        Spacer(Modifier.height(ShahSpace.xxl))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm, Alignment.End)) {
            ShahButton(stringResource(R.string.action_cancel), onCancel, variant = ButtonVariant.Ghost)
            ShahButton(confirmLabel, onConfirm, variant = if (destructive) ButtonVariant.Destructive else ButtonVariant.Primary)
        }
    }
}

/** Only for destructive/blocking decisions (Resign, Remove AI key, Discard game). */
@Composable
fun ShahDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
) {
    Dialog(onDismissRequest = onDismiss) {
        ShahDialogContent(title, body, confirmLabel, onConfirm, onDismiss, destructive = destructive)
    }
}

internal val SheetShapeTopOnly = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

/** Used by previews to label things for TalkBack without visible text. */
internal fun Modifier.a11yLabel(text: String): Modifier = semantics { contentDescription = text }

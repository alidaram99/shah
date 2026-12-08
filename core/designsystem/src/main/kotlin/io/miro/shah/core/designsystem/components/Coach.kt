package io.miro.shah.core.designsystem.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.miro.shah.core.designsystem.InterFamily
import io.miro.shah.core.designsystem.R
import io.miro.shah.core.designsystem.ShahColors
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahShape
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.board.BoardDecorations
import io.miro.shah.core.designsystem.board.ChessBoard
import io.miro.shah.core.designsystem.board.ChessBoardState
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.ltrIsolate

/** Coach message lifecycle (DESIGN-SYSTEM §8.8). */
enum class CoachMessageState { Done, Streaming, Thinking, ToolWorking, Error, Stopped }

/** Bone silhouette tint for [CoachAvatar] (6.7:1 on light `primary`, 10.8:1 on dark `primaryContainer`). */
internal val CoachAvatarSilhouetteColor = Color(0xFFF6F4EF)

/** Avatar background: `primary` in light (saffron dots reach 3.36:1) and `primaryContainer` in dark (6.49:1). */
internal fun coachAvatarBackground(colors: ShahColors): Color =
    if (colors.isDark) colors.primaryContainer else colors.primary

private val SAN_TOKEN_REGEX = Regex(
    "(?<![A-Za-z0-9-])(?:[KQRBN][a-h]?[1-8]?x?[a-h][1-8]|[a-h](?:x[a-h])?[1-8](?:=[QRBN])?|O-O(?:-O)?)[+#]?(?![A-Za-z0-9=])",
)
private val PERCENT_TOKEN_REGEX = Regex(
    """(?<!\u2066)(?<![A-Za-z0-9.])\d{1,3}(?:[.,]\d{1,2})?%(?!\u2069)""",
)
private val INLINE_TOKEN_REGEX = Regex("${SAN_TOKEN_REGEX.pattern}|${PERCENT_TOKEN_REGEX.pattern}")
private val BARE_SQUARE_REGEX = Regex("^[a-h][1-8]$")
private val MOVE_NUMBER_PREFIX_REGEX = Regex("""\d+\.(?:\.\.|…)?\s*$""")

/**
 * Formats coach prose with inline move chips and notation font (DESIGN-SYSTEM §8.8):
 * - SAN moves (`Nxe5`, `Qg5`, `exd5`, `e8=Q+`, `O-O`, `1. e4`) are wrapped in [ltrIsolate], styled
 *   with Inter (`tnum`) + `surfaceSunken` background, and linked via [LinkAnnotation.Clickable]
 *   calling [onSan].
 * - Bare square names (`g2`, `e5`) and unisolated percentages (`53%`) receive [ltrIsolate] and
 *   Inter (`tnum`) without a link or chip fill so RTL text never flips `%` to the left (`%53`).
 */
@Composable
fun coachText(raw: String, onSan: ((String) -> Unit)?): AnnotatedString =
    coachText(raw, ShahTheme.colors.surfaceSunken, onSan)

/** Pure overload of [coachText] taking an explicit [chipBackground] (usable in unit tests). */
fun coachText(raw: String, chipBackground: Color, onSan: ((String) -> Unit)?): AnnotatedString {
    val notationStyle = SpanStyle(fontFamily = InterFamily, fontFeatureSettings = "tnum")
    val chipStyle = notationStyle.copy(background = chipBackground)
    return buildAnnotatedString {
        var cursor = 0
        for (match in INLINE_TOKEN_REGEX.findAll(raw)) {
            val start = match.range.first
            val end = match.range.last + 1
            if (start > cursor) append(raw.substring(cursor, start))
            val token = match.value
            if (token.endsWith("%")) {
                withStyle(notationStyle) { append(ltrIsolate(token)) }
            } else {
                val isBareSquare = BARE_SQUARE_REGEX.matches(token) &&
                    !MOVE_NUMBER_PREFIX_REGEX.containsMatchIn(raw.substring(0, start))
                if (isBareSquare || onSan == null) {
                    withStyle(notationStyle) { append(ltrIsolate(token)) }
                } else {
                    withLink(
                        LinkAnnotation.Clickable(
                            tag = token,
                            styles = TextLinkStyles(style = chipStyle),
                        ) { onSan(token) },
                    ) {
                        withStyle(chipStyle) { append(ltrIsolate(token)) }
                    }
                }
            }
            cursor = end
        }
        if (cursor < raw.length) append(raw.substring(cursor))
    }
}

/**
 * 28dp coach avatar: two-layer crown-dots mark (bone silhouette + saffron `accent` dots) on
 * `primary` in light and `primaryContainer` in dark (DESIGN-SYSTEM §8.8).
 */
@Composable
fun CoachAvatar(modifier: Modifier = Modifier) {
    val c = ShahTheme.colors
    val label = stringResource(R.string.coach_avatar)
    Box(
        modifier
            .size(ShahLayout.coachAvatar)
            .background(coachAvatarBackground(c), CircleShape)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(ShahIcons.CrownDome, contentDescription = null, tint = CoachAvatarSilhouetteColor, modifier = Modifier.size(18.dp))
        Icon(ShahIcons.CrownDotsOnly, contentDescription = null, tint = c.accent, modifier = Modifier.size(18.dp))
    }
}

/**
 * Coach message: start-aligned (right in RTL), max 85% width, `coachBubble` + 1dp `outline` (light),
 * radius `lg` with the start-top corner at `xs`. Avatar once per group ([showAvatar]).
 * [checkedByEngine] adds the evidence line under any claim that cites an evaluation or line (hard rule 1).
 */
@Composable
fun CoachMessage(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    state: CoachMessageState = CoachMessageState.Done,
    showAvatar: Boolean = true,
    checkedByEngine: Boolean = false,
    toolLine: String? = null,
    onRetry: (() -> Unit)? = null,
    embeds: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val c = ShahTheme.colors
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val bubbleMax = maxWidth * 0.85f
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            if (showAvatar) CoachAvatar() else Spacer(Modifier.width(ShahLayout.coachAvatar))
            Spacer(Modifier.width(ShahSpace.sm))
            val error = state == CoachMessageState.Error
            Column(
                Modifier
                    .widthIn(max = bubbleMax)
                    .clip(ShahShape.coachBubble)
                    .background(if (error) c.dangerContainer else c.coachBubble)
                    .then(if (!c.isDark && !error) Modifier.border(1.dp, c.outline, ShahShape.coachBubble) else Modifier)
                    .semantics(mergeDescendants = false) { if (state == CoachMessageState.Streaming) liveRegion = LiveRegionMode.Polite }
                    .padding(horizontal = ShahSpace.lg, vertical = ShahSpace.md),
                verticalArrangement = Arrangement.spacedBy(ShahSpace.sm),
            ) {
                when (state) {
                    CoachMessageState.Thinking -> ThinkingRow()
                    CoachMessageState.ToolWorking -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), color = c.primary, strokeWidth = 2.dp)
                        Spacer(Modifier.width(ShahSpace.sm))
                        Text(toolLine ?: "", style = ShahTheme.type.bodySmall, color = c.textSecondary)
                    }
                    else -> {
                        if (error) {
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
                            ) {
                                Icon(
                                    ShahIcons.Error,
                                    contentDescription = null,
                                    tint = c.onDangerContainer,
                                    modifier = Modifier.padding(top = 2.dp).size(20.dp),
                                )
                                Text(
                                    text,
                                    style = ShahTheme.type.body,
                                    color = c.onDangerContainer,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                            }
                        } else {
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(text, style = ShahTheme.type.body, color = c.onCoachBubble, modifier = Modifier.weight(1f, fill = false))
                                if (state == CoachMessageState.Streaming) StreamingCaret()
                            }
                        }
                        if (embeds != null) embeds()
                        if (checkedByEngine && !error) EngineEvidenceLine()
                        if (state == CoachMessageState.Stopped) Text(stringResource(R.string.coach_stopped), style = ShahTheme.type.caption, color = c.textSecondary)
                        if (error && onRetry != null) {
                            ShahButton(
                                stringResource(R.string.action_try_again),
                                onRetry,
                                variant = ButtonVariant.Ghost,
                                size = ButtonSize.Small,
                                icon = ShahIcons.Refresh,
                                contentColor = c.onDangerContainer,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CoachMessage(
    text: String,
    modifier: Modifier = Modifier,
    state: CoachMessageState = CoachMessageState.Done,
    showAvatar: Boolean = true,
    checkedByEngine: Boolean = false,
    toolLine: String? = null,
    onRetry: (() -> Unit)? = null,
    embeds: (@Composable ColumnScope.() -> Unit)? = null,
    onSanClick: ((String) -> Unit)? = null,
) = CoachMessage(
    text = if (onSanClick != null) coachText(text, onSanClick) else AnnotatedString(text),
    modifier = modifier,
    state = state,
    showAvatar = showAvatar,
    checkedByEngine = checkedByEngine,
    toolLine = toolLine,
    onRetry = onRetry,
    embeds = embeds,
)

/** User message: end-aligned, `userBubble`, radius `lg` with the end-top corner at `xs`. */
@Composable
fun UserMessage(text: String, modifier: Modifier = Modifier) {
    val c = ShahTheme.colors
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Text(
            text,
            style = ShahTheme.type.body,
            color = c.onUserBubble,
            modifier = Modifier
                .widthIn(max = maxWidth * 0.85f)
                .clip(ShahShape.userBubble)
                .background(c.userBubble)
                .padding(horizontal = ShahSpace.lg, vertical = ShahSpace.md),
        )
    }
}

/** "Checked by the engine" «تم التحقّق بالمحرّك»: `caption` + 16dp check in `success`. */
@Composable
fun EngineEvidenceLine(modifier: Modifier = Modifier) {
    val c = ShahTheme.colors
    Row(modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Icon(ShahIcons.CheckCircle, contentDescription = null, tint = c.success, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(ShahSpace.xs))
        Text(stringResource(R.string.coach_checked_by_engine), style = ShahTheme.type.caption, color = c.success)
    }
}

/**
 * Mini-board card embed: board at bubble width (max 280dp), radius `sm`, arrows/highlights drawn,
 * caption, and a ghost "Open on board". Tapping the board itself also opens it (one tap).
 */
@Composable
fun CoachMiniBoard(
    state: ChessBoardState,
    caption: String,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    decorations: BoardDecorations = BoardDecorations.None,
) {
    val c = ShahTheme.colors
    val open = stringResource(R.string.coach_open_on_board)
    Column(modifier.widthIn(max = ShahLayout.miniBoardMax), verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
        Box(Modifier.fillMaxWidth()) {
            ChessBoard(state = state, modifier = Modifier.fillMaxWidth(), decorations = decorations, inset = true)
            // Catch taps over the (read-only) board so the whole board opens it.
            Box(Modifier.matchParentSize().clickable(role = Role.Button, onClickLabel = open, onClick = onOpen))
        }
        Text(caption, style = ShahTheme.type.caption, color = c.textSecondary)
        ShahButton(open, onOpen, variant = ButtonVariant.Ghost, size = ButtonSize.Small, icon = ShahIcons.ChevronEnd)
    }
}

@Composable
private fun ThinkingRow() {
    val c = ShahTheme.colors
    val reduce = ShahTheme.reduceMotion
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
        Text(stringResource(R.string.coach_thinking), style = ShahTheme.type.bodySmall, color = c.textSecondary)
        Spacer(Modifier.width(ShahSpace.sm))
        CrownDotsPulse(reduce)
    }
}

/** Three crown dots pulsing in sequence (600 ms); static under reduce motion. */
@Composable
fun CrownDotsPulse(reduceMotion: Boolean = ShahTheme.reduceMotion, color: Color = ShahTheme.colors.accent) {
    val t = if (reduceMotion) null else rememberInfiniteTransition(label = "dots")
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(3) { i ->
            val a = t?.animateFloat(
                0.35f, 0.35f,
                infiniteRepeatable(keyframes {
                    durationMillis = 600 * 3 / 2
                    0.35f at 0; 0.35f at i * 200; 1f at i * 200 + 150; 0.35f at i * 200 + 300
                }, RepeatMode.Restart),
                label = "dot$i",
            )
            Box(Modifier.size(6.dp).alpha(a?.value ?: 1f).background(color, CircleShape))
        }
    }
}

@Composable
private fun StreamingCaret() {
    val c = ShahTheme.colors
    val reduce = ShahTheme.reduceMotion
    val blink = if (reduce) null else rememberInfiniteTransition(label = "caret").animateFloat(
        1f, 0f, infiniteRepeatable(keyframes { durationMillis = 1000; 1f at 0; 1f at 499; 0f at 500; 0f at 999 }, RepeatMode.Restart), label = "caretA",
    )
    val a by (blink ?: androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(1f) })
    Box(Modifier.padding(start = 2.dp, bottom = 4.dp).size(2.dp, 16.dp).alpha(a).background(c.primary))
}

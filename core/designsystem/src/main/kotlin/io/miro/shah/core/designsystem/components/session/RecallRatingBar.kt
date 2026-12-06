package io.miro.shah.core.designsystem.components.session

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.miro.shah.core.designsystem.R
import io.miro.shah.core.designsystem.ShahDuration
import io.miro.shah.core.designsystem.ShahEasing
import io.miro.shah.core.designsystem.ShahHaptic
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahMotion
import io.miro.shah.core.designsystem.ShahShape
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahStateLayer
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.focusRing
import io.miro.shah.core.designsystem.rememberShahHaptics
import kotlin.math.roundToInt

/**
 * Self-assessment grades for [RecallRatingBar] (02-SESSION-STEPS.md §S3b, 08-COMPONENTS-AND-TOKENS.md §4).
 * Maps 1:1 to FSRS grades (Again / Hard / Good / Easy) using plain learner-facing labels.
 */
enum class RecallGrade {
    Again,
    Hard,
    Good,
    Easy,
}

@Immutable
data class RecallRatingOption(
    val grade: RecallGrade,
    /** Short interval label shown under the button title (e.g. "In 5 days" / «بعد 5 أيام»). */
    val intervalLabel: String,
    /** Optional full date string read by TalkBack (e.g. "Sunday 13 December" / «الأحد 13 كانون الأول»). */
    val nextDateLabel: String? = null,
    /** Optional custom label override; defaults to [recallGradeLabel]. */
    val labelOverride: String? = null,
)

/** Pure bucket representation of the 00-OVERVIEW.md §5.2 interval wording table. */
sealed interface RecallIntervalBucket {
    data object Moment : RecallIntervalBucket
    data object Tomorrow : RecallIntervalBucket
    data class Days(val count: Int) : RecallIntervalBucket
    data class Weeks(val count: Int) : RecallIntervalBucket
    data class Months(val count: Int) : RecallIntervalBucket
}

/**
 * Classifies a scheduled next-review day count into the 00-OVERVIEW.md §5.2 wording buckets:
 * - `<= 0` → Moment ("In a moment" / «بعد قليل»)
 * - `1` → Tomorrow ("Tomorrow" / «غداً»)
 * - `2..6` → exact Days
 * - `7..13` → 1 Week ("In a week" / «بعد أسبوع»)
 * - `14..29` → nearest whole Weeks (`>= 2`)
 * - `30..59` → 1 Month ("In a month" / «بعد شهر»)
 * - `>= 60` → nearest whole Months (`>= 2`)
 */
fun classifyRecallInterval(days: Int): RecallIntervalBucket = when {
    days <= 0 -> RecallIntervalBucket.Moment
    days == 1 -> RecallIntervalBucket.Tomorrow
    days in 2..6 -> RecallIntervalBucket.Days(days)
    days in 7..13 -> RecallIntervalBucket.Weeks(1)
    days in 14..29 -> RecallIntervalBucket.Weeks((days / 7.0).roundToInt().coerceIn(2, 4))
    days in 30..59 -> RecallIntervalBucket.Months(1)
    else -> RecallIntervalBucket.Months((days / 30.0).roundToInt().coerceAtLeast(2))
}

/** Formats a next-review interval in days using 00-OVERVIEW.md §5.2 wording (EN + 6-form AR plurals). */
@Composable
fun formatRecallInterval(days: Int): String = when (val bucket = classifyRecallInterval(days)) {
    RecallIntervalBucket.Moment -> stringResource(R.string.recall_interval_moment)
    RecallIntervalBucket.Tomorrow -> stringResource(R.string.recall_interval_tomorrow)
    is RecallIntervalBucket.Days -> pluralStringResource(R.plurals.interval_in_days, bucket.count, bucket.count)
    is RecallIntervalBucket.Weeks -> pluralStringResource(R.plurals.interval_in_weeks, bucket.count, bucket.count)
    is RecallIntervalBucket.Months -> pluralStringResource(R.plurals.interval_in_months, bucket.count, bucket.count)
}

/** Non-composable overload of [formatRecallInterval] for ViewModels / TalkBack builders. */
fun formatRecallInterval(context: Context, days: Int): String = when (val bucket = classifyRecallInterval(days)) {
    RecallIntervalBucket.Moment -> context.getString(R.string.recall_interval_moment)
    RecallIntervalBucket.Tomorrow -> context.getString(R.string.recall_interval_tomorrow)
    is RecallIntervalBucket.Days -> context.resources.getQuantityString(R.plurals.interval_in_days, bucket.count, bucket.count)
    is RecallIntervalBucket.Weeks -> context.resources.getQuantityString(R.plurals.interval_in_weeks, bucket.count, bucket.count)
    is RecallIntervalBucket.Months -> context.resources.getQuantityString(R.plurals.interval_in_months, bucket.count, bucket.count)
}

@get:StringRes
val RecallGrade.labelRes: Int
    get() = when (this) {
        RecallGrade.Again -> R.string.recall_grade_again
        RecallGrade.Hard -> R.string.recall_grade_hard
        RecallGrade.Good -> R.string.recall_grade_good
        RecallGrade.Easy -> R.string.recall_grade_easy
    }

@Composable
fun recallGradeLabel(grade: RecallGrade): String = stringResource(grade.labelRes)

/** Spec §4 / S3b hint rule: Easy is omitted when a hint was used. */
fun visibleRecallGrades(hintUsed: Boolean): List<RecallGrade> =
    if (hintUsed) listOf(RecallGrade.Again, RecallGrade.Hard, RecallGrade.Good)
    else listOf(RecallGrade.Again, RecallGrade.Hard, RecallGrade.Good, RecallGrade.Easy)

/** Spec §4 / S3b hint rule: Good is suggested by default; Hard is suggested after a hint. */
fun suggestedRecallGrade(hintUsed: Boolean): RecallGrade =
    if (hintUsed) RecallGrade.Hard else RecallGrade.Good

/** Spec §4: switches to a 2×2 grid at fontScale >= 1.5. */
fun shouldUseRecallRatingGrid(fontScale: Float): Boolean = fontScale >= 1.5f

/**
 * Builds the TalkBack label for a rating button (08-COMPONENTS-AND-TOKENS.md §4, 02-SESSION-STEPS.md):
 * e.g. "Knew it. Next review in 5 days, Sunday 13 December. Suggested." /
 * «عرفتها. موعدها التالي بعد 5 أيام، الأحد 13 كانون الأول. مقترح.».
 */
fun recallRatingContentDescription(
    gradeLabel: String,
    intervalLabel: String,
    nextDateLabel: String?,
    isSuggested: Boolean,
    templateWithoutDate: String,
    templateWithDate: String,
    suggestedSuffix: String,
): String {
    val base = if (!nextDateLabel.isNullOrBlank()) {
        String.format(templateWithDate, gradeLabel, intervalLabel, nextDateLabel)
    } else {
        String.format(templateWithoutDate, gradeLabel, intervalLabel)
    }
    return if (isSuggested) "$base $suggestedSuffix" else base
}

/**
 * Self-assessment rating bar for the Review step (08-COMPONENTS-AND-TOKENS.md §4, 02-SESSION-STEPS.md §S3b).
 *
 * Shows 4 equal-width buttons (or 3 when [hintUsed] is true — Easy is hidden and Hard becomes
 * suggested). Switches to a 2×2 grid at `fontScale >= 1.5`. One tap triggers `SegmentTick` haptic
 * and calls [onSelect]. While [committing] is true (<= 150ms), all buttons are disabled with no spinner.
 *
 * Intentionally does NOT use `selectableGroup` (these are one-shot actions, not a radio selection).
 */
@Composable
fun RecallRatingBar(
    options: List<RecallRatingOption>,
    onSelect: (RecallGrade) -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    hintUsed: Boolean = false,
    suggestedGrade: RecallGrade = suggestedRecallGrade(hintUsed),
    committing: Boolean = false,
    selectedGrade: RecallGrade? = null,
    hintCaption: String? = null,
    useGridOverride: Boolean? = null,
) {
    val c = ShahTheme.colors
    val allowed = remember(hintUsed) { visibleRecallGrades(hintUsed).toSet() }
    val visibleOptions = remember(options, allowed) { options.filter { it.grade in allowed } }
    if (visibleOptions.isEmpty()) return

    val useGrid = useGridOverride ?: shouldUseRecallRatingGrid(LocalDensity.current.fontScale)
    val effectiveHintCaption = hintCaption ?: if (hintUsed) stringResource(R.string.recall_hint_caption) else null

    Column(modifier.fillMaxWidth()) {
        if (!title.isNullOrBlank()) {
            Text(
                text = title,
                style = ShahTheme.type.bodySmall,
                color = c.textSecondary,
            )
            Spacer(Modifier.height(ShahSpace.sm))
        }

        if (useGrid) {
            val rows = visibleOptions.chunked(2)
            Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
                rows.forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
                    ) {
                        rowItems.forEach { option ->
                            RecallRatingButton(
                                option = option,
                                isSuggested = option.grade == suggestedGrade,
                                isSelected = option.grade == selectedGrade,
                                committing = committing,
                                onClick = { onSelect(option.grade) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (rowItems.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
            ) {
                visibleOptions.forEach { option ->
                    RecallRatingButton(
                        option = option,
                        isSuggested = option.grade == suggestedGrade,
                        isSelected = option.grade == selectedGrade,
                        committing = committing,
                        onClick = { onSelect(option.grade) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        if (!effectiveHintCaption.isNullOrBlank()) {
            Spacer(Modifier.height(ShahSpace.sm))
            Text(
                text = effectiveHintCaption,
                style = ShahTheme.type.bodySmall,
                color = c.textSecondary,
            )
        }
    }
}

@Composable
private fun RecallRatingButton(
    option: RecallRatingOption,
    isSuggested: Boolean,
    isSelected: Boolean,
    committing: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = ShahTheme.colors
    val haptics = rememberShahHaptics()
    val reduceMotion = ShahTheme.reduceMotion
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val enabled = !committing
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled && !reduceMotion) ShahMotion.pressScale else 1f,
        animationSpec = tween(ShahDuration.micro, easing = ShahEasing.Standard),
        label = "recallPress",
    )

    val gradeLabel = option.labelOverride ?: recallGradeLabel(option.grade)
    val a11y = recallRatingContentDescription(
        gradeLabel = gradeLabel,
        intervalLabel = option.intervalLabel,
        nextDateLabel = option.nextDateLabel,
        isSuggested = isSuggested,
        templateWithoutDate = stringResource(R.string.recall_a11y_next),
        templateWithDate = stringResource(R.string.recall_a11y_next_with_date),
        suggestedSuffix = stringResource(R.string.recall_a11y_suggested_suffix),
    )

    val fill = when {
        isSuggested && pressed && enabled -> c.primaryPressed
        isSuggested -> c.primary
        isSelected -> c.primaryContainer
        else -> Color.Transparent
    }
    val titleColor = when {
        isSuggested -> c.onPrimary
        isSelected -> c.onPrimaryContainer
        else -> c.textPrimary
    }
    val intervalColor = when {
        isSuggested -> c.onPrimary
        isSelected -> c.onPrimaryContainer
        else -> c.textSecondary
    }
    val border = when {
        isSuggested -> null
        isSelected -> BorderStroke(1.5.dp, c.primary)
        else -> BorderStroke(1.dp, c.outlineStrong)
    }
    val committingAlpha = if (committing && !isSelected && !isSuggested) 0.65f else 1f

    Box(
        modifier = modifier
            .scale(scale)
            .alpha(committingAlpha)
            .focusRing(focused, ShahShape.button)
            .heightIn(min = ShahLayout.ratingButtonHeight)
            .clip(ShahShape.button)
            .drawWithContent {
                if (fill != Color.Transparent) drawRect(fill)
                if (pressed && !isSuggested && enabled) {
                    drawRect(titleColor.copy(alpha = ShahStateLayer.pressed))
                }
                drawContent()
            }
            .then(if (border != null) Modifier.border(border, ShahShape.button) else Modifier)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = {
                    haptics.perform(ShahHaptic.Segment)
                    onClick()
                },
            )
            .semantics(mergeDescendants = true) { contentDescription = a11y }
            .padding(horizontal = 6.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = gradeLabel,
                style = ShahTheme.type.label,
                color = titleColor,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(ShahSpace.xxs))
            Text(
                text = option.intervalLabel,
                style = ShahTheme.type.bodySmall,
                color = intervalColor,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

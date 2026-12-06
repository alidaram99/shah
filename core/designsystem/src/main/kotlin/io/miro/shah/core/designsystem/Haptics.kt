package io.miro.shah.core.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

/** Settings › Sound & haptics › Vibration (default on). The system touch-feedback setting still applies. */
val LocalHapticsEnabled = staticCompositionLocalOf { true }

/** Semantic haptics (DESIGN-SYSTEM §7.3). Wrong answers deliberately have no haptic. */
enum class ShahHaptic { PickUp, MoveCommitted, Capture, Illegal, Correct, ToggleOn, ToggleOff, LongPress, Segment }

@Stable
class ShahHaptics internal constructor(private val feedback: HapticFeedback, private val enabled: Boolean) {
    fun perform(h: ShahHaptic) {
        if (!enabled) return
        feedback.performHapticFeedback(
            when (h) {
                ShahHaptic.PickUp, ShahHaptic.Segment -> HapticFeedbackType.SegmentTick
                ShahHaptic.MoveCommitted -> HapticFeedbackType.GestureEnd
                ShahHaptic.Capture, ShahHaptic.Correct -> HapticFeedbackType.Confirm
                ShahHaptic.Illegal -> HapticFeedbackType.Reject
                ShahHaptic.ToggleOn -> HapticFeedbackType.ToggleOn
                ShahHaptic.ToggleOff -> HapticFeedbackType.ToggleOff
                ShahHaptic.LongPress -> HapticFeedbackType.LongPress
            },
        )
    }
}

@Composable
fun rememberShahHaptics(): ShahHaptics {
    val fb = LocalHapticFeedback.current
    val enabled = LocalHapticsEnabled.current
    return remember(fb, enabled) { ShahHaptics(fb, enabled) }
}

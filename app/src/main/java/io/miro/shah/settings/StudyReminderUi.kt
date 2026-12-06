package io.miro.shah.settings

import android.Manifest
import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.miro.shah.AppContainer
import io.miro.shah.R
import io.miro.shah.core.designsystem.ShahShape
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.BannerKind
import io.miro.shah.core.designsystem.components.ButtonSize
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.InlineBanner
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.core.designsystem.components.ShahFilterChip
import io.miro.shah.core.designsystem.components.ShahListRow
import io.miro.shah.core.designsystem.icons.ShahIcons
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale

/** "8:00 PM" / "20:00": follows the phone's 12/24-hour setting, Western digits (DECISIONS Q3). */
@Composable
internal fun reminderTimeLabel(time: LocalTime, dayPeriod: Boolean = true): String {
    val context = LocalContext.current
    val h = time.hour
    val m = "%02d".format(time.minute)
    return if (android.text.format.DateFormat.is24HourFormat(context)) "%02d:%s".format(h, m)
    else if (!dayPeriod) "${if (h % 12 == 0) 12 else h % 12}:$m"
    else "${if (h % 12 == 0) 12 else h % 12}:$m ${stringResource(if (h < 12) R.string.mem_time_am else R.string.mem_time_pm)}"
}

// ============================================================================================ N2 settings page

/** Settings › Study reminder (N2). Content of a [ShellPage]. */
@Composable
internal fun ColumnScope.StudyReminderPage(c: AppContainer) {
    val context = LocalContext.current
    val store = remember { ReminderStore(context) }
    var prefs by remember { mutableStateOf(store.reminder) }
    var blocked by remember { mutableStateOf(ReminderScheduler.isBlocked(context)) }
    var picker by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<ReminderCopy?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) blocked = ReminderScheduler.isBlocked(context) }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) { preview = ReminderScheduler.previewCopy(context) }
    fun save(next: ReminderPrefs) {
        prefs = next
        ReminderScheduler.ensureChannel(context)
        ReminderScheduler.setPrefs(context, next)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        ReminderScheduler.onPermissionResult(context)
        blocked = ReminderScheduler.isBlocked(context)
        if (granted && ReminderScheduler.canPost(context)) save(prefs.copy(enabled = true))
    }
    fun turnOn() {
        ReminderScheduler.ensureChannel(context)
        if (ReminderScheduler.shouldRequestPermission(context)) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else save(prefs.copy(enabled = true))
    }

    if (blocked) {
        InlineBanner(stringResource(R.string.mem_rem_blocked), kind = BannerKind.Warning,
            actionLabel = stringResource(R.string.mem_rem_open_android), onAction = { ReminderScheduler.openAndroidSettings(context) })
    }
    ReminderPreviewCard(preview, prefs)
    val on = prefs.enabled && !blocked
    val onState = stringResource(if (on) R.string.trust_state_on else R.string.trust_state_off)
    ShahListRow(
        stringResource(R.string.mem_rem_daily), Modifier.semantics { stateDescription = onState },
        summary = if (blocked) stringResource(R.string.mem_rem_blocked_short) else null,
        onClick = { if (!blocked) { if (on) save(prefs.copy(enabled = false)) else turnOn() } },
        enabled = !blocked, showChevron = false,
        trailing = { io.miro.shah.core.designsystem.components.ShahSwitch(on, null, enabled = !blocked) },
    )
    ShahListRow(
        stringResource(R.string.mem_rem_time), summary = stringResource(R.string.mem_rem_time_around, reminderTimeLabel(prefs.time)),
        onClick = { picker = true }, enabled = on,
    )
    if (on && ReminderRules.timeIsQuiet(prefs)) {
        Text(stringResource(R.string.mem_rem_time_quiet), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.warning,
            modifier = Modifier.padding(horizontal = 16.dp))
    }
    DaysRow(prefs.days, enabled = on) { save(prefs.copy(days = it)) }
    ShahListRow(
        stringResource(R.string.mem_rem_quiet), summary = stringResource(R.string.mem_rem_quiet_value,
            reminderTimeLabel(ReminderRules.QUIET_START), reminderTimeLabel(ReminderRules.QUIET_END)),
        showChevron = false, enabled = on,
    )
    Text(stringResource(R.string.mem_rem_footer), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary,
        modifier = Modifier.padding(horizontal = 16.dp))
    if (picker) TimePickerDialog(prefs.time, onDismiss = { picker = false }) { t ->
        picker = false
        save(prefs.copy(hour = t.hour, minute = t.minute))
    }
}

@Composable
private fun ReminderPreviewCard(copy: ReminderCopy?, prefs: ReminderPrefs) {
    val context = LocalContext.current
    val text = remember(copy) { ReminderText.compose(context, copy ?: ReminderCopy.Idea(null), 10) }
    val cd = stringResource(R.string.mem_rem_preview_cd, text.title, text.body)
    val c = ShahTheme.colors
    Column(
        Modifier.fillMaxWidth().background(c.surfaceSunken, ShahShape.card).padding(ShahSpace.lg)
            .semantics(mergeDescendants = true) { contentDescription = cd },
        verticalArrangement = Arrangement.spacedBy(ShahSpace.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
            Icon(ShahIcons.CrownDots, null, tint = c.textSecondary, modifier = Modifier.size(16.dp))
            Text(stringResource(R.string.mem_rem_preview_app), style = ShahTheme.type.labelSmall, color = c.textSecondary)
        }
        Text(text.title, style = ShahTheme.type.titleSmall, color = c.textPrimary)
        Text(text.body, style = ShahTheme.type.bodySmall, color = c.textSecondary)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DaysRow(selected: Set<DayOfWeek>, enabled: Boolean, onChange: (Set<DayOfWeek>) -> Unit) {
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val first = WeekFields.of(locale).firstDayOfWeek
    val ordered = (0..6).map { first.plus(it.toLong()) }
    var lastRejected by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
        Text(stringResource(R.string.mem_rem_days), style = ShahTheme.type.titleSmall, color = if (enabled) ShahTheme.colors.textPrimary else ShahTheme.colors.textDisabled,
            modifier = Modifier.semantics { heading() })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm), verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
            ordered.forEach { day ->
                val isOn = day in selected
                ShahFilterChip(day.getDisplayName(TextStyle.SHORT, locale), isOn, enabled = enabled, onClick = {
                    val next = if (isOn) selected - day else selected + day
                    if (next.isEmpty()) lastRejected = true else { lastRejected = false; onChange(next) }
                })
            }
        }
        if (lastRejected) Text(stringResource(R.string.mem_rem_days_min), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.warning)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TimePickerDialog(initial: LocalTime, onDismiss: () -> Unit, onPick: (LocalTime) -> Unit) {
    val context = LocalContext.current
    val state = rememberTimePickerState(initial.hour, initial.minute, android.text.format.DateFormat.is24HourFormat(context))
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.background(ShahTheme.colors.surface, ShahShape.dialog).padding(ShahSpace.xxl),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(ShahSpace.lg),
        ) {
            Text(stringResource(R.string.mem_rem_time), style = ShahTheme.type.title, color = ShahTheme.colors.textPrimary, modifier = Modifier.semantics { heading() })
            TimePicker(state)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm, Alignment.End)) {
                ShahButton(stringResource(R.string.mem_cancel), onDismiss, variant = ButtonVariant.Ghost)
                ShahButton(stringResource(R.string.mem_rem_time_set), { onPick(LocalTime.of(state.hour, state.minute)) })
            }
        }
    }
}

// ============================================================================================ N1 primer

/**
 * N1 permission primer: an inline card the Recap shows **once the first session is finished** (never at launch, never
 * during a step). It asks at most twice (the second time at least 7 days later, [PrimerPolicy]) and renders nothing
 * when it must not be shown or the reminder is already on / blocked in Android.
 *
 * ```
 * // In the Recap, after the memory card:
 * StudyReminderPrimer(onDone = { /* optional: card finished (declined, allowed or denied) */ })
 * ```
 * "Remind me": API 33+ shows Android's own permission dialog; a granted answer turns the reminder on at the chosen
 * time (all days) and arms [ReminderScheduler]. [onDone] is called once the person has answered ("Not now", allowed or
 * denied); the card then keeps showing its own result line, so the caller can ignore [onDone] or hide the slot.
 */
@Composable
fun StudyReminderPrimer(onDone: () -> Unit = {}, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val store = remember { ReminderStore(context) }
    val show = rememberSaveable {
        PrimerPolicy.shouldShow(store.primerAsks, store.primerLastAskMs, System.currentTimeMillis(),
            reminderOn = store.reminder.enabled, blocked = ReminderScheduler.isBlocked(context))
            .also { if (it) { store.primerAsks = store.primerAsks + 1; store.primerLastAskMs = System.currentTimeMillis() } }
    }
    if (!show) return
    var stage by rememberSaveable { mutableStateOf(PrimerStage.ASKING) }
    val trainedHour = remember { java.time.LocalTime.now().hour }
    var hour by rememberSaveable { mutableIntStateOf(PrimerPolicy.presetFor(trainedHour)) }
    var minute by rememberSaveable { mutableIntStateOf(0) }
    var custom by rememberSaveable { mutableStateOf(false) }
    var picker by remember { mutableStateOf(false) }
    val time = LocalTime.of(hour, minute)

    fun enable() {
        ReminderScheduler.ensureChannel(context)
        ReminderScheduler.setPrefs(context, ReminderPrefs(enabled = true, hour = hour, minute = minute))
        stage = PrimerStage.ALLOWED
        onDone()
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        ReminderScheduler.onPermissionResult(context)
        if (granted && ReminderScheduler.canPost(context)) enable() else { stage = PrimerStage.DENIED; onDone() }
    }

    ShahCard(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
            Icon(io.miro.shah.ui.common.MemoryIcons.Bell, null, tint = ShahTheme.colors.primary, modifier = Modifier.size(24.dp))
            Text(stringResource(R.string.mem_primer_title), style = ShahTheme.type.titleSmall, color = ShahTheme.colors.textPrimary, modifier = Modifier.semantics { heading() })
        }
        Spacer(Modifier.height(ShahSpace.sm))
        when (stage) {
            PrimerStage.ASKING -> {
                Text(stringResource(R.string.mem_primer_body), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
                Spacer(Modifier.height(ShahSpace.md))
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm), verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
                    listOf(8 to R.string.mem_primer_morning, 20 to R.string.mem_primer_evening, 22 to R.string.mem_primer_night).forEach { (h, label) ->
                        ShahFilterChip(stringResource(label, reminderTimeLabel(LocalTime.of(h, 0), dayPeriod = false)), !custom && hour == h && minute == 0,
                            onClick = { custom = false; hour = h; minute = 0 })
                    }
                    ShahFilterChip(if (custom) reminderTimeLabel(time) else stringResource(R.string.mem_primer_other), custom, onClick = { picker = true })
                }
                Spacer(Modifier.height(ShahSpace.md))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    ShahButton(stringResource(R.string.mem_primer_not_now), { stage = PrimerStage.DECLINED; onDone() }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                    ShahButton(stringResource(R.string.mem_primer_remind), {
                        if (ReminderScheduler.shouldRequestPermission(context)) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else if (!ReminderScheduler.canPost(context)) { stage = PrimerStage.DENIED; onDone() }
                        else enable()
                    }, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
                }
            }
            PrimerStage.ALLOWED -> InlineBanner(stringResource(R.string.mem_primer_allowed, reminderTimeLabel(time)), kind = BannerKind.Success)
            PrimerStage.DENIED -> Text(stringResource(R.string.mem_primer_denied), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
            PrimerStage.DECLINED -> Text(stringResource(R.string.mem_primer_declined), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
        }
    }
    if (picker) TimePickerDialog(time, onDismiss = { picker = false }) { t -> picker = false; custom = true; hour = t.hour; minute = t.minute }
}

private enum class PrimerStage { ASKING, ALLOWED, DENIED, DECLINED }

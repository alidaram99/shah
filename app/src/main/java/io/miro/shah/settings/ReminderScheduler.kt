package io.miro.shah.settings

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.miro.shah.AppContainer
import io.miro.shah.R
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.designsystem.formatPositionCount
import io.miro.shah.feature.puzzles.PuzzleThemes
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The daily study reminder (06-NOTIFICATIONS, P0-9). One public surface for the rest of the app:
 *
 * ```
 * ReminderScheduler.apply(context)          // (re)schedules from the stored choices; call after changing them
 * ReminderScheduler.setPrefs(context, p)    // store + apply
 * ReminderScheduler.isBlocked(context)      // Android has notifications (or the channel) off for Shah
 * ReminderScheduler.openAndroidSettings(context)
 * ```
 *
 * Mechanism: one inexact alarm (`AlarmManager.setWindow`, 15 minutes, no `SCHEDULE_EXACT_ALARM`), re-armed after each
 * delivery, after boot, after a time-zone or clock change and after an app update. The receiver decides at delivery
 * time ([ReminderRules.decide]): at most one notification a day, never in quiet hours, never right after he used
 * Shah. It never counts minutes or days in a row. Content is built on the phone; nothing is sent anywhere.
 */
object ReminderScheduler {
    const val CHANNEL_ID = "study_reminder"
    /** The default deep link in the notification (the home, المجلس); due positions open the review instead. */
    const val DEEP_LINK = "shah://majlis"

    internal const val ACTION_FIRE = "io.miro.shah.action.STUDY_REMINDER"
    internal const val ACTION_SNOOZE = "io.miro.shah.action.STUDY_REMINDER_LATER"
    internal const val ACTION_SNOOZE_FIRE = "io.miro.shah.action.STUDY_REMINDER_SNOOZED"
    private const val NOTIFICATION_ID = 4201

    fun store(context: Context) = ReminderStore(context)

    fun setPrefs(context: Context, prefs: ReminderPrefs) {
        store(context).reminder = prefs
        apply(context)
    }

    /** Arms the next window from the stored choices, or cancels when the reminder is off / can never arrive. */
    fun apply(context: Context, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()) {
        val app = context.applicationContext
        val am = app.getSystemService(AlarmManager::class.java) ?: return
        val trigger = ReminderRules.nextTrigger(now, zone, store(app).reminder)
        val pending = firePending(app, ACTION_FIRE)
        if (trigger == null) { am.cancel(pending); return }
        am.setWindow(AlarmManager.RTC, trigger, ReminderRules.WINDOW_MINUTES * 60_000L, pending)
    }

    fun cancel(context: Context) {
        val app = context.applicationContext
        app.getSystemService(AlarmManager::class.java)?.cancel(firePending(app, ACTION_FIRE))
    }

    // ---------------------------------------------------------------------------------------------- Android state

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(CHANNEL_ID, context.getString(R.string.mem_rem_channel_name), NotificationManager.IMPORTANCE_DEFAULT)
        channel.description = context.getString(R.string.mem_rem_channel_desc)
        channel.enableVibration(true)
        channel.vibrationPattern = longArrayOf(0, 120)
        nm.createNotificationChannel(channel)
    }

    /** Android would not show our notification right now (permission refused, notifications off for the app, or the channel off). */
    fun canPost(context: Context): Boolean {
        val app = context.applicationContext
        if (!NotificationManagerCompat.from(app).areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = app.getSystemService(NotificationManager::class.java)?.getNotificationChannel(CHANNEL_ID)
            if (channel != null && channel.importance == NotificationManager.IMPORTANCE_NONE) return false
        }
        return true
    }

    /** API 33+: the runtime permission has not been asked for yet, so a dialog can still be shown (the switch must stay usable). */
    fun shouldRequestPermission(context: Context): Boolean {
        val app = context.applicationContext
        return Build.VERSION.SDK_INT >= 33 && !store(app).permissionAsked &&
            ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    }

    /** Call with the result of Android's permission dialog (a second ask is not offered: Settings explains instead). */
    fun onPermissionResult(context: Context) { store(context).permissionAsked = true }

    /** The state the settings page shows as "blocked by Android": cannot post, and a dialog cannot fix it. */
    fun isBlocked(context: Context): Boolean = !canPost(context) && !shouldRequestPermission(context)


    fun openAndroidSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    // ---------------------------------------------------------------------------------------------- delivery

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The user's language for a notification built outside any Activity (the app's chosen language, else the phone's). */
    internal fun localized(context: Context): Context {
        val app = context.applicationContext
        val tag = AppContainer.from(app).settings.current.language.tag ?: return app
        val config = Configuration(app.resources.configuration)
        config.setLocale(Locale.forLanguageTag(tag))
        return app.createConfigurationContext(config)
    }

    internal fun deliver(context: Context, snoozed: Boolean, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()) {
        val app = context.applicationContext
        val store = store(app)
        val data = AppContainer.from(app).data
        val snapshot = runBlocking { snapshot(data) }
        val decision = ReminderRules.decide(
            ReminderRules.Delivery(now, zone, store.reminder, store.lastPostedDate, snapshot, store.lastForegroundMs, canPost(app), snoozed),
        )
        if (decision is ReminderRules.Decision.Show) {
            ensureChannel(app)
            val text = ReminderText.compose(localized(app), decision.copy)
            post(app, text.title, text.body, canSnooze = store.snoozeDate != Instant.ofEpochMilli(now).atZone(zone).toLocalDate(),
                link = ReminderRules.linkFor(decision.copy))
            if (!snoozed) store.lastPostedDate = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        }
    }

    private fun <T> runBlocking(block: suspend () -> T): T = kotlinx.coroutines.runBlocking(Dispatchers.Default) { block() }

    internal suspend fun snapshot(data: ShahData): ReminderSnapshot {
        val due = runCatching { io.miro.shah.feature.practice.ShahCardReviewRepository(data).due(emptySet(), Int.MAX_VALUE).size }.getOrDefault(0)
        val moment = runCatching { data.profile.observeTodayMoments(1).first().isNotEmpty() }.getOrDefault(false)
        val theme = runCatching { data.profile.observePuzzleRecommendation().first().theme }.getOrNull()
        return ReminderSnapshot(due, moment, theme)
    }

    /** Settings preview and the notification share this: today's copy for the situation right now. */
    suspend fun previewCopy(context: Context): ReminderCopy? = runCatching {
        ReminderRules.copyFor(snapshot(AppContainer.from(context).data))
    }.getOrNull()

    /** Debug/test hook: posts [copy] now through the same builder (used by the debug gallery, never by the app). */
    internal fun postNow(context: Context, copy: ReminderCopy) {
        ensureChannel(context)
        val text = ReminderText.compose(localized(context), copy)
        post(context, text.title, text.body, canSnooze = true, link = ReminderRules.linkFor(copy))
    }

    private fun post(context: Context, title: String, body: String, canSnooze: Boolean, link: String = DEEP_LINK) {
        val open = PendingIntent.getActivity(
            context, 0, Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage(context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_shah)
            .setContentTitle(title).setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open).setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER).setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        if (canSnooze) {
            builder.addAction(0, context.getString(R.string.mem_rem_later), firePending(context, ACTION_SNOOZE, receiverOnly = true))
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, builder.build())
        }
    }

    internal fun snooze(context: Context, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()) {
        val app = context.applicationContext
        val store = store(app)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        NotificationManagerCompat.from(app).cancel(NOTIFICATION_ID)
        if (store.snoozeDate == today) return
        store.snoozeDate = today
        val at = now + ReminderRules.SNOOZE_MINUTES * 60_000L
        // Quiet hours still win: the delivery check refuses a snooze that lands in them.
        app.getSystemService(AlarmManager::class.java)
            ?.setWindow(AlarmManager.RTC, at, ReminderRules.WINDOW_MINUTES * 60_000L, firePending(app, ACTION_SNOOZE_FIRE))
    }

    private fun firePending(context: Context, action: String, receiverOnly: Boolean = false): PendingIntent =
        PendingIntent.getBroadcast(
            context, action.hashCode(), Intent(context, ReminderReceiver::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /** Remembers when Shah was last on screen (for "opened in the last 60 minutes"). Called once from `AppContainer.onAppStart`. */
    fun trackForeground(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityPaused(activity: android.app.Activity) { store(app).lastForegroundMs = System.currentTimeMillis() }
            override fun onActivityCreated(activity: android.app.Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: android.app.Activity) = Unit
            override fun onActivityResumed(activity: android.app.Activity) = Unit
            override fun onActivityStopped(activity: android.app.Activity) = Unit
            override fun onActivitySaveInstanceState(activity: android.app.Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: android.app.Activity) = Unit
        })
    }

    /** Called by `AppContainer.onAppStart`: keeps the alarm armed whatever happened while the app was not running. */
    fun onAppStart(app: Application) {
        trackForeground(app)
        runCatching { ensureChannel(app); apply(app) }
    }
}

/** Alarm, boot, time-zone, clock and update broadcasts: all end in [ReminderScheduler]. Not exported. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val action = intent.action
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                when (action) {
                    ReminderScheduler.ACTION_FIRE -> { runCatching { ReminderScheduler.deliver(context, snoozed = false) }; ReminderScheduler.apply(context) }
                    ReminderScheduler.ACTION_SNOOZE_FIRE -> runCatching { ReminderScheduler.deliver(context, snoozed = true) }
                    ReminderScheduler.ACTION_SNOOZE -> ReminderScheduler.snooze(context)
                    Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIMEZONE_CHANGED, "android.intent.action.TIME_SET",
                    Intent.ACTION_MY_PACKAGE_REPLACED -> ReminderScheduler.apply(context)
                }
            } finally {
                pending.finish()
            }
        }
    }
}

/** N3 copy: title ≤ 30 characters, body ≤ 90 (fits the collapsed shade). */
object ReminderText {
    data class Text(val title: String, val body: String)

    fun compose(context: Context, copy: ReminderCopy): Text = when (copy) {
        is ReminderCopy.Due -> Text(
            context.getString(R.string.mem_rem_title_due),
            context.getString(if (copy.hasMoment) R.string.mem_rem_body_due_moment else R.string.mem_rem_body_due,
                formatPositionCount(context, copy.count)),
        )
        ReminderCopy.Moment -> Text(context.getString(R.string.mem_rem_title_moment), context.getString(R.string.mem_rem_body_moment))
        is ReminderCopy.Idea -> Text(
            context.getString(R.string.mem_rem_title_idea),
            context.getString(R.string.mem_rem_body_idea_open, copy.theme?.let { themeLabel(context, it) } ?: context.getString(R.string.mem_rem_idea_generic)),
        )
    }



    private fun themeLabel(context: Context, theme: String) =
        PuzzleThemes.nameRes(theme)?.let(context::getString) ?: PuzzleThemes.fallback(theme)

}

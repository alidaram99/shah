package io.miro.shah.feature.share

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import io.miro.shah.AppContainer
import io.miro.shah.MainActivity
import io.miro.shah.R
import io.miro.shah.core.data.GameDetail
import io.miro.shah.core.data.db.AnalysisStatus
import io.miro.shah.core.data.db.transaction
import io.miro.shah.feature.review.ReviewBuild
import io.miro.shah.feature.review.ReviewBuilder
import io.miro.shah.settings.AppLocale
import io.miro.shah.settings.AppPrefs
import io.miro.shah.settings.ThemeMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class MomentWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = goAsync()
        val request = refresh()
        AppContainer.from(context).appScope.launch {
            try {
                withTimeoutOrNull(8_000) { rendered.first { it >= request } }
            } finally {
                pending.finish()
            }
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        refresh()
    }

    companion object {
        private val requests = MutableStateFlow(0L)
        private val rendered = MutableStateFlow(-1L)

        internal fun refresh(): Long = requests.updateAndGet { it + 1 }

        private fun ids(context: Context, manager: AppWidgetManager): IntArray =
            manager.getAppWidgetIds(ComponentName(context, MomentWidget::class.java))

        @OptIn(ExperimentalCoroutinesApi::class)
        internal fun observe(context: Context, container: AppContainer) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            container.appScope.launch {
                // Keep the database observer active only while a launcher has an instance. Room invalidates
                // after the analysis transaction commits, including work completed by the background worker.
                requests.flatMapLatest { request ->
                    if (ids(context, manager).isEmpty()) flowOf(request to null)
                    else {
                        val db = container.data.db
                        db.invalidationTracker.createFlow("games", "analyses", "moves", "moments")
                            .conflate().map {
                                request to db.transaction {
                                    val analysis = db.analyses().latestWithStatus(AnalysisStatus.READY)
                                        ?: return@transaction null
                                    val game = db.games().get(analysis.gameKey) ?: return@transaction null
                                    val sources = db.analyses().forGame(analysis.gameKey)
                                        .filter { it.status == AnalysisStatus.READY }
                                    val detail = GameDetail(
                                        game, sources,
                                        sources.associate { it.source to db.analyses().moves(it.id) },
                                        sources.associate { it.source to db.analyses().moments(it.id) },
                                        null,
                                    )
                                    val review = (ReviewBuilder.build(detail) as? ReviewBuild.Ok)?.game
                                        ?: return@transaction null
                                    val ply = decisivePly(review) ?: return@transaction null
                                    WidgetMoment(review.gameId, ply, review.momentFrame(ply))
                                }
                            }
                    }
                }.combine(container.settings.prefs, ::Pair).collect { (snapshot, prefs) ->
                    val (request, moment) = snapshot
                    val widgetIds = ids(context, manager)
                    if (widgetIds.isNotEmpty()) manager.updateAppWidget(widgetIds, views(context, prefs, moment))
                    rendered.value = request
                }
            }
        }

        private fun views(base: Context, prefs: AppPrefs, moment: WidgetMoment?): RemoteViews {
            val context = AppLocale.wrap(base, prefs.language)
            val dark = when (prefs.theme) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> base.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                    Configuration.UI_MODE_NIGHT_YES
            }
            val foreground = if (dark) 0xfff7f5ef.toInt() else 0xff172424.toInt()
            val background = if (dark) 0xff172424.toInt() else 0xfff7f5ef.toInt()
            val title = context.getString(R.string.moment_widget_title)
            val verdict = moment?.frame?.verdict(context) ?: context.getString(R.string.moment_widget_empty)
            val tap = Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                data = if (moment == null) Uri.parse("shah://majlis")
                else Uri.Builder().scheme("shah").authority("game").appendPath(moment.gameId)
                    .appendQueryParameter("ply", moment.ply.toString()).build()
            }
            return RemoteViews(context.packageName, R.layout.moment_widget).apply {
                setInt(R.id.moment_widget_root, "setBackgroundColor", background)
                setTextColor(R.id.moment_widget_title, foreground)
                setTextColor(R.id.moment_widget_verdict, foreground)
                setTextViewText(R.id.moment_widget_title, title)
                setTextViewText(R.id.moment_widget_verdict, verdict)
                setViewVisibility(R.id.moment_widget_board, if (moment == null) View.GONE else View.VISIBLE)
                if (moment != null) setImageViewBitmap(R.id.moment_widget_board, MomentImage.board(context, moment.frame, 224))
                setOnClickPendingIntent(R.id.moment_widget_root,
                    PendingIntent.getActivity(context, 0, tap, PendingIntent.FLAG_IMMUTABLE))
            }
        }
    }
}

private data class WidgetMoment(val gameId: String, val ply: Int, val frame: MomentFrame)

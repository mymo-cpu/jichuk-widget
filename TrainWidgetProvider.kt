package com.jichuk.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class TrainWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        RefreshReceiver.refreshNow(context)
    }

    override fun onEnabled(context: Context) {
        RefreshReceiver.refreshNow(context)
    }

    override fun onDisabled(context: Context) {
        RefreshReceiver.cancel(context)
    }

    companion object {
        fun hasWidgets(ctx: Context): Boolean =
            AppWidgetManager.getInstance(ctx)
                .getAppWidgetIds(ComponentName(ctx, TrainWidgetProvider::class.java)).isNotEmpty()

        fun render(ctx: Context, trains: List<Train>?, error: String?) {
            val manager = AppWidgetManager.getInstance(ctx)
            val ids = manager.getAppWidgetIds(ComponentName(ctx, TrainWidgetProvider::class.java))
            if (ids.isEmpty()) return

            val views = RemoteViews(ctx.packageName, R.layout.widget_train)

            // 위젯을 누르면 즉시 새로고침
            val tap = PendingIntent.getBroadcast(
                ctx, 1,
                Intent(ctx, RefreshReceiver::class.java).setAction(RefreshReceiver.ACTION_REFRESH),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.root, tap)

            val time = SimpleDateFormat("HH:mm", Locale.KOREA).format(Date())
            views.setTextViewText(R.id.updated, if (error == null) "$time 갱신" else "$time ⚠")

            val rows = listOf(
                Triple(R.id.chrono1, R.id.status1, R.id.dest1),
                Triple(R.id.chrono2, R.id.status2, R.id.dest2)
            )
            rows.forEachIndexed { i, (chrono, status, dest) ->
                val t = trains?.getOrNull(i)
                when {
                    t == null -> {
                        showStatus(views, chrono, status, "--")
                        val text = if (i == 0) (error ?: "열차 정보 없음") else ""
                        views.setTextViewText(dest, text)
                    }
                    t.arrivingNow -> {
                        showStatus(views, chrono, status, "도착")
                        views.setTextViewText(dest, t.destination)
                    }
                    t.arriveAtMillis - System.currentTimeMillis() < 30_000 -> {
                        showStatus(views, chrono, status, "곧 도착")
                        views.setTextViewText(dest, t.destination)
                    }
                    else -> {
                        // Chronometer 카운트다운: 위젯 갱신 없이도 초 단위로 줄어든다
                        val remain = t.arriveAtMillis - System.currentTimeMillis()
                        val base = SystemClock.elapsedRealtime() + remain
                        views.setViewVisibility(chrono, View.VISIBLE)
                        views.setViewVisibility(status, View.GONE)
                        views.setChronometer(chrono, base, "%s", true)
                        views.setChronometerCountDown(chrono, true)
                        val clock = SimpleDateFormat("HH:mm", Locale.KOREA).format(Date(t.arriveAtMillis))
                        views.setTextViewText(dest, "후 · ${t.destination} ($clock)")
                    }
                }
            }
            manager.updateAppWidget(ids, views)
        }

        private fun showStatus(v: RemoteViews, chrono: Int, status: Int, text: String) {
            v.setChronometer(chrono, SystemClock.elapsedRealtime(), "%s", false)
            v.setViewVisibility(chrono, View.GONE)
            v.setViewVisibility(status, View.VISIBLE)
            v.setTextViewText(status, text)
        }
    }
}

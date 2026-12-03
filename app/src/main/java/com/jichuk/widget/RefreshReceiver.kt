package com.jichuk.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import java.util.concurrent.Executors

/**
 * 1분마다 API를 다시 불러 위젯을 갱신한다.
 * 화면이 꺼져 있으면 네트워크를 쓰지 않는다 (RTC 알람은 화면이 꺼진 동안 기기를 깨우지 않음).
 */
class RefreshReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        if (!TrainWidgetProvider.hasWidgets(app)) return

        val pending = goAsync()
        executor.execute {
            try {
                val power = app.getSystemService(Context.POWER_SERVICE) as PowerManager
                val manual = intent.action == ACTION_REFRESH && intent.getBooleanExtra(EXTRA_SCHEDULED, false).not()
                if (power.isInteractive || manual) {
                    val key = Prefs.apiKey(app)
                    if (key.isBlank()) {
                        TrainWidgetProvider.render(app, null, "앱에서 인증키를 입력하세요")
                    } else {
                        try {
                            TrainWidgetProvider.render(app, ArrivalRepository.fetch(key), null)
                        } catch (e: Exception) {
                            TrainWidgetProvider.render(app, null, "불러오기 실패: ${e.message ?: "네트워크"}")
                        }
                    }
                }
                scheduleNext(app)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_REFRESH = "com.jichuk.widget.REFRESH"
        private const val EXTRA_SCHEDULED = "scheduled"
        private const val INTERVAL_MS = 60_000L
        private val executor = Executors.newSingleThreadExecutor()

        fun refreshNow(ctx: Context) {
            ctx.sendBroadcast(Intent(ctx, RefreshReceiver::class.java).setAction(ACTION_REFRESH))
        }

        private fun alarmIntent(ctx: Context) = PendingIntent.getBroadcast(
            ctx, 0,
            Intent(ctx, RefreshReceiver::class.java)
                .setAction(ACTION_REFRESH)
                .putExtra(EXTRA_SCHEDULED, true),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        fun scheduleNext(ctx: Context) {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val at = System.currentTimeMillis() + INTERVAL_MS
            val pi = alarmIntent(ctx)
            val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
            if (canExact) {
                am.setExact(AlarmManager.RTC, at, pi)
            } else {
                am.set(AlarmManager.RTC, at, pi) // 권한 없으면 다소 늦게 갱신될 수 있음
            }
        }

        fun cancel(ctx: Context) {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.cancel(alarmIntent(ctx))
        }
    }
}

package com.jichuk.widget

import android.app.Activity
import android.app.AlarmManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val input = findViewById<EditText>(R.id.keyInput)
        val result = findViewById<TextView>(R.id.result)
        input.setText(Prefs.apiKey(this))

        findViewById<Button>(R.id.saveBtn).setOnClickListener {
            val key = input.text.toString().trim()
            Prefs.setApiKey(this, key)
            result.text = "불러오는 중…"
            thread {
                val main = try {
                    val trains = ArrivalRepository.fetch(key)
                    if (trains.isEmpty()) "서울방향 열차 정보가 없습니다 (운행 종료 시간일 수 있음)"
                    else trains.joinToString("\n") { t ->
                        val min = ((t.arriveAtMillis - System.currentTimeMillis()) / 60000).coerceAtLeast(0)
                        val clock = SimpleDateFormat("HH:mm", Locale.KOREA).format(Date(t.arriveAtMillis))
                        "${t.destination}  ${if (t.arrivingNow) "도착" else "${min}분 후"} ($clock)  · ${t.message}"
                    }
                } catch (e: Exception) {
                    "실패: ${e.message}"
                }
                val text = main + "\n\n[원본 정보]\n" + runCatching { ArrivalRepository.debugText(key) }.getOrElse { "-" }
                runOnUiThread { result.text = text }
                RefreshReceiver.refreshNow(this)
            }
        }

        findViewById<Button>(R.id.alarmBtn).setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                startActivity(
                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName"))
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val btn = findViewById<Button>(R.id.alarmBtn)
        val am = getSystemService(ALARM_SERVICE) as AlarmManager
        val ok = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        btn.text = if (ok) "알람 권한 허용됨 ✓" else "알람 권한 설정 열기"
        btn.isEnabled = !ok
    }
}

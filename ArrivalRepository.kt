package com.jichuk.widget

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

data class Train(
    val arriveAtMillis: Long,   // 예상 도착 시각 (epoch ms)
    val destination: String,    // 예: 오금행
    val message: String,        // 예: 전역 출발, 3번째 전역
    val arrivingNow: Boolean    // 당역 진입/도착
)

/** 서울시 실시간 지하철 도착정보 API에서 지축역 서울방향(구파발 방면) 열차를 가져온다. */
object ArrivalRepository {

    private const val STATION = "지축"
    private const val LINE3_ID = "1003"
    // 지축에서 서울로 가는 열차는 다음 역이 구파발 → trainLineNm 에 "구파발방면" 포함
    private const val SEOUL_SIDE_NEXT_STATION = "구파발"

    fun fetch(apiKey: String): List<Train> {
        val name = URLEncoder.encode(STATION, "UTF-8")
        val url = URL("http://swopenapi.seoul.go.kr/api/subway/$apiKey/json/realtimeStationArrival/0/20/$name")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
        }
        val body = try {
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
        return parse(body, System.currentTimeMillis())
    }

    /** 앱 화면 확인용: API가 보내준 서울방향 원본 정보 */
    fun debugText(apiKey: String): String {
        val name = URLEncoder.encode(STATION, "UTF-8")
        val url = URL("http://swopenapi.seoul.go.kr/api/subway/$apiKey/json/realtimeStationArrival/0/20/$name")
        val body = url.openStream().bufferedReader(Charsets.UTF_8).use { it.readText() }
        val list = JSONObject(body).optJSONArray("realtimeArrivalList") ?: return "(원본 없음)"
        val sb = StringBuilder()
        for (i in 0 until list.length()) {
            val o = list.getJSONObject(i)
            if (o.optString("subwayId") != LINE3_ID) continue
            sb.append("${o.optString("trainLineNm")} | ${o.optString("arvlMsg2")} | cd=${o.optString("arvlCd")} | ${o.optString("barvlDt")}초 | ${o.optString("recptnDt").takeLast(8)}\n")
        }
        return sb.toString()
    }

    fun parse(body: String, now: Long): List<Train> {
        val root = JSONObject(body)

        // 에러 응답 처리 (형식이 두 가지라 둘 다 확인)
        val err = root.optJSONObject("errorMessage") ?: root
        val code = err.optString("code", "")
        if (code.isNotEmpty() && code != "INFO-000" && code != "INFO-200") {
            throw IllegalStateException("${err.optString("message", code)} ($code)")
        }

        val list = root.optJSONArray("realtimeArrivalList") ?: return emptyList()
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.KOREA).apply {
            timeZone = TimeZone.getTimeZone("Asia/Seoul")
        }

        val trains = mutableListOf<Train>()
        for (i in 0 until list.length()) {
            val o = list.getJSONObject(i)
            if (o.optString("subwayId") != LINE3_ID) continue
            val lineNm = o.optString("trainLineNm")
            if (!lineNm.contains(SEOUL_SIDE_NEXT_STATION)) continue

            val msg2 = o.optString("arvlMsg2")
            val arvlCd = o.optString("arvlCd")
            // 이미 지축을 떠난 열차(당역 출발)는 제외
            if (arvlCd == "2" || msg2.contains("$STATION 출발")) continue
            val received = runCatching { fmt.parse(o.optString("recptnDt"))!!.time }
                .getOrDefault(now)
                .coerceAtMost(now) // 서버 시계가 앞서는 경우 방지
            val seconds = estimateSeconds(o.optString("barvlDt").toIntOrNull() ?: 0, msg2, arvlCd)

            val dest = o.optString("bstatnNm").ifBlank { lineNm.substringBefore("행").trim() }
                .let { if (it.endsWith("행")) it else "${it}행" }
            val arrivingNow = arvlCd == "0" || arvlCd == "1"

            trains += Train(
                arriveAtMillis = received + seconds * 1000L,
                destination = dest,
                message = msg2,
                arrivingNow = arrivingNow
            )
        }
        return trains
            .filter { it.arrivingNow || it.arriveAtMillis > now } // 이미 지나간 열차 제외
            .sortedBy { it.arriveAtMillis }
            .take(2)
    }

    /** barvlDt(초)가 0으로 오는 경우가 있어 메시지로 추정한다. */
    private fun estimateSeconds(barvlDt: Int, msg: String, arvlCd: String): Int {
        if (barvlDt > 0) return barvlDt
        Regex("(\\d+)분\\s*(?:(\\d+)초)?").find(msg)?.let {
            val m = it.groupValues[1].toInt()
            val s = it.groupValues[2].toIntOrNull() ?: 0
            return m * 60 + s
        }
        Regex("\\[?(\\d+)]?번째 전역").find(msg)?.let { return it.groupValues[1].toInt() * 150 } // 역 간 약 2분 30초
        return when (arvlCd) {
            "0", "1" -> 0          // 당역 진입 / 도착
            "2" -> 0               // 당역 출발
            "3", "4", "5" -> 150   // 전역 출발/진입/도착
            else -> 180
        }
    }
}

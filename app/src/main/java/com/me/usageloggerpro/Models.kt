package com.me.usageloggerpro

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AppStat(
    val pkg: String,
    var label: String,
    var fg: Long = 0,        // screen-এ খোলা থাকার সময় (ms)
    var fs: Long = 0,        // foreground service চলার সময় (ms) = background কাজ
    var launches: Int = 0,
    var last: Long = 0
)

data class DayTotal(val date: String, val fg: Long, val fs: Long, val launches: Int = 0)
data class AppTotal(val pkg: String, val label: String, val fg: Long, val fs: Long, val launches: Int, val days: Int)
data class BatSample(val ts: Long, val level: Int, val charging: Boolean)

object Fmt {
    fun dateStr(ms: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(ms))
    fun dateTime(ms: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(ms))
    fun shortDT(ms: Long): String = SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(ms))

    /** Digital Wellbeing-এর মতো: "4 hrs, 38 mins" */
    fun long(ms: Long): String {
        val s = ms / 1000
        val h = s / 3600
        val m = (s % 3600) / 60
        return when {
            h > 0 && m > 0 -> "$h hr${if (h > 1) "s" else ""}, $m min${if (m > 1) "s" else ""}"
            h > 0 -> "$h hr${if (h > 1) "s" else ""}"
            m > 0 -> "$m min${if (m > 1) "s" else ""}"
            else -> "$s sec"
        }
    }

    fun dur(ms: Long): String {
        val s = ms / 1000
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return when {
            h > 0 -> "${h}h ${m}m"
            m > 0 -> "${m}m ${sec}s"
            else -> "${sec}s"
        }
    }
}

package com.me.usageloggerpro

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.BatteryManager
import android.os.Process
import java.util.Calendar

object Collector {

    fun hasAccess(ctx: Context): Boolean {
        val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = ops.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun dayStart(daysAgo: Int): Long {
        val c = Calendar.getInstance()
        c.add(Calendar.DAY_OF_YEAR, -daysAgo)
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    fun batteryLevel(ctx: Context): Int {
        val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        return bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    }

    fun isCharging(ctx: Context): Boolean {
        val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        return bm.isCharging
    }

    /**
     * Android-এর event log থেকে সেকেন্ড পর্যন্ত হিসাব:
     *  fg = app screen-এ খোলা ছিল
     *  fs = app-এর foreground service চলেছে (গান, download, location ইত্যাদি = background কাজ)
     */
    fun compute(ctx: Context, start: Long, end: Long): List<AppStat> {
        val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val pm = ctx.packageManager
        val map = HashMap<String, AppStat>()
        val fgOpen = HashMap<String, Long>()
        val fsOpen = HashMap<String, Long>()
        val seen = HashSet<String>()
        val seenFs = HashSet<String>()
        val ev = usm.queryEvents(start, end) ?: return emptyList()
        val e = UsageEvents.Event()

        fun st(p: String): AppStat = map.getOrPut(p) { AppStat(p, p) }

        while (ev.hasNextEvent()) {
            ev.getNextEvent(e)
            val p = e.packageName ?: continue
            val key = p + "/" + (e.className ?: "")
            val t = e.timeStamp
            when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> {
                    fgOpen[key] = t
                    val s = st(p)
                    s.launches = s.launches + 1
                    s.last = t
                }
                UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> {
                    val s0 = fgOpen.remove(key)
                    val s = st(p)
                    if (s0 != null) {
                        s.fg = s.fg + (t - s0)
                        s.last = t
                    } else if (!seen.contains(p)) {
                        s.fg = s.fg + (t - start)
                        s.last = t
                    }
                }
                UsageEvents.Event.FOREGROUND_SERVICE_START -> {
                    if (!fsOpen.containsKey(key)) fsOpen[key] = t
                    seenFs.add(p)
                    st(p)
                }
                UsageEvents.Event.FOREGROUND_SERVICE_STOP -> {
                    val s0 = fsOpen.remove(key)
                    val s = st(p)
                    if (s0 != null) {
                        s.fs = s.fs + (t - s0)
                    } else if (!seenFs.contains(p)) {
                        s.fs = s.fs + (t - start)
                    }
                    seenFs.add(p)
                }
            }
            seen.add(p)
        }

        val maxOpenFg = 4L * 3600 * 1000
        for ((k, s0) in fgOpen) {
            val s = st(k.substringBefore('/'))
            s.fg = s.fg + minOf(end - s0, maxOpenFg)
        }
        for ((k, s0) in fsOpen) {
            val s = st(k.substringBefore('/'))
            s.fs = s.fs + (end - s0)
        }

        val out = map.values.filter { it.fg > 0 || it.fs > 0 }
        for (s in out) {
            s.label = try {
                pm.getApplicationLabel(pm.getApplicationInfo(s.pkg, 0)).toString()
            } catch (x: Exception) {
                s.pkg
            }
        }
        return out.sortedByDescending { it.fg }
    }

    /** ডাটাবেস আপডেট + txt log + battery sample। Worker ও app দুই জায়গা থেকেই ডাকা হয়। */
    @Synchronized
    fun sample(ctx: Context): String {
        if (!hasAccess(ctx)) return "Usage access দেওয়া হয়নি"
        val db = Db.get(ctx)
        val now = System.currentTimeMillis()
        val toWrite = LinkedHashMap<String, List<AppStat>>()

        for (d in 0..6) {
            val s = dayStart(d)
            val e = if (d == 0) now else dayStart(d - 1)
            val date = Fmt.dateStr(s)
            val exists = db.hasDay(date)
            if (d <= 1 || !exists) {
                val rows = compute(ctx, s, e)
                if (rows.isNotEmpty()) {
                    db.saveDay(date, rows)
                    if (d <= 1) toWrite[date] = rows
                }
            }
        }

        val level = batteryLevel(ctx)
        val charging = isCharging(ctx)
        db.addBattery(BatSample(now, level, charging))

        for ((date, rows) in toWrite) {
            FileOut.write(ctx, "usage_$date.txt", dayText(date, rows, level, charging))
        }
        return "Data আপডেট হয়েছে (${Fmt.dateTime(now)})"
    }

    private fun dayText(date: String, rows: List<AppStat>, level: Int, charging: Boolean): String {
        val sb = StringBuilder()
        sb.appendLine("Date: $date")
        sb.appendLine("Last updated: ${Fmt.dateTime(System.currentTimeMillis())}")
        sb.appendLine("Battery at update: $level% (${if (charging) "charging" else "not charging"})")
        sb.appendLine("Total screen time: ${Fmt.dur(rows.sumOf { it.fg })}")
        sb.appendLine("=== Screen-এ ব্যবহার করা সব app ===")
        var i = 1
        for (r in rows.filter { it.fg > 0 }) {
            sb.appendLine("${i++}. ${r.label} — ${Fmt.dur(r.fg)} (opened ${r.launches}x, last ${Fmt.dateTime(r.last).takeLast(5)})")
        }
        sb.appendLine()
        sb.appendLine("=== Background-এ কাজ করা app (foreground service) ===")
        i = 1
        for (r in rows.filter { it.fs > 0 }.sortedByDescending { it.fs }) {
            sb.appendLine("${i++}. ${r.label} — ${Fmt.dur(r.fs)}")
        }
        return sb.toString()
    }
}

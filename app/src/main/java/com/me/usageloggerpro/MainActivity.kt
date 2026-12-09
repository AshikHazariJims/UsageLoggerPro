package com.me.usageloggerpro

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {

    private lateinit var content: LinearLayout
    private lateinit var tabBar: LinearLayout

    private var tab = 0
    private var rangeDays = 7
    private var topN = 10
    private var liveMin = 60
    private var lastExport: Uri? = null
    private var lastMime = "text/csv"

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        tabBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(24))
        }
        val sv = ScrollView(this).apply { addView(content) }
        root.addView(tabBar, LinearLayout.LayoutParams(MATCH, WRAP))
        root.addView(sv, LinearLayout.LayoutParams(MATCH, 0, 1f))
        setContentView(root)

        val req = PeriodicWorkRequestBuilder<UsageWorker>(15, TimeUnit.MINUTES).build()
        WorkManager.getInstance(this)
            .enqueueUniquePeriodicWork("usage_sample", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    override fun onResume() {
        super.onResume()
        render()
        if (Collector.hasAccess(this)) {
            Thread {
                try { Collector.sample(this) } catch (e: Exception) {}
                runOnUiThread { render() }
            }.start()
        }
    }

    // ---------- helpers ----------
    private fun tv(text: String, size: Float = 14f, bold: Boolean = false, color: Int = 0xFF212121.toInt()): TextView =
        TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(4), 0, dp(2))
        }

    private fun btn(text: String, onClick: () -> Unit): Button =
        Button(this).apply {
            this.text = text
            isAllCaps = false
            setOnClickListener { onClick() }
        }

    private fun chips(labels: List<String>, selected: Int, onSelect: (Int) -> Unit): LinearLayout {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((i, l) in labels.withIndex()) {
            val b = Button(this).apply {
                text = if (i == selected) "● $l" else l
                isAllCaps = false
                textSize = 12f
                setOnClickListener { onSelect(i) }
            }
            row.addView(b, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        return row
    }

    private fun toast(s: String) = runOnUiThread { Toast.makeText(this, s, Toast.LENGTH_LONG).show() }

    // ---------- render ----------
    private fun render() {
        tabBar.removeAllViews()
        val names = listOf("History", "Live", "Export")
        for ((i, n) in names.withIndex()) {
            val b = Button(this).apply {
                text = if (i == tab) "● $n" else n
                isAllCaps = false
                setOnClickListener { tab = i; render() }
            }
            tabBar.addView(b, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        content.removeAllViews()
        if (!Collector.hasAccess(this) && tab != 2) {
            content.addView(tv("আগে Usage access দিতে হবে। Export tab → 'Usage access' বাটন।", 15f, true))
            return
        }
        when (tab) {
            0 -> renderHistory()
            1 -> renderLive()
            else -> renderExport()
        }
    }

    private fun renderHistory() {
        val ranges = listOf(7, 30, 90, 365)
        content.addView(chips(listOf("7 din", "30 din", "90 din", "1 bosor"), ranges.indexOf(rangeDays)) {
            rangeDays = ranges[it]; render()
        })
        val db = Db.get(this)
        val from = Fmt.dateStr(Collector.dayStart(rangeDays - 1))
        val dailyMap = db.daily(from).associateBy { it.date }
        val days = (rangeDays - 1 downTo 0).map { Fmt.dateStr(Collector.dayStart(it)) }
        val hours = days.map { (dailyMap[it]?.fg ?: 0L) / 3600000f }

        val total = dailyMap.values.sumOf { it.fg }
        val withData = dailyMap.size
        val best = dailyMap.values.maxByOrNull { it.fg }
        content.addView(tv("মোট screen time", 13f, color = 0xFF757575.toInt()))
        content.addView(tv(Fmt.dur(total), 24f, true))
        content.addView(
            tv(
                "Data আছে: $withData দিন · দিনে গড়: ${Fmt.dur(if (withData > 0) total / withData else 0)}" +
                    (if (best != null) "\nসবচেয়ে বেশি: ${best.date} (${Fmt.dur(best.fg)})" else ""), 13f
            )
        )
        content.addView(tv("প্রতিদিনের screen time (ঘণ্টা)", 14f, true))
        content.addView(BarChartView(this, days, hours), LinearLayout.LayoutParams(MATCH, dp(200)))

        val apps = db.perApp(from)
        if (apps.isEmpty()) {
            content.addView(tv("এই range-এ এখনো data নেই। App চালু থাকলে data জমবে।"))
            return
        }
        val top10 = apps.take(10)
        val pie = top10.map { Pair(it.label, it.fg.toFloat()) }.toMutableList()
        val others = apps.drop(10).sumOf { it.fg }
        if (others > 0) pie.add(Pair("Others", others.toFloat()))
        content.addView(tv("Top 10 app (pie)", 14f, true))
        content.addView(PieChartView(this, pie), LinearLayout.LayoutParams(MATCH, dp(230)))

        val opts = listOf(10, 20, 50, 0)
        content.addView(tv("সব app-এর list", 14f, true))
        content.addView(chips(listOf("Top 10", "Top 20", "Top 50", "All"), opts.indexOf(topN)) {
            topN = opts[it]; render()
        })
        val shown = if (topN == 0) apps else apps.take(topN)
        val maxFg = max1(shown.maxOfOrNull { it.fg } ?: 1L)
        for ((i, a) in shown.withIndex()) {
            content.addView(tv("${i + 1}. ${a.label}   —   ${Fmt.dur(a.fg)}", 14f, true))
            val avg = if (a.days > 0) a.fg / a.days else 0L
            content.addView(
                tv(
                    "দিনে গড় ${Fmt.dur(avg)} · background ${Fmt.dur(a.fs)} · খোলা ${a.launches} বার",
                    12f, color = 0xFF757575.toInt()
                )
            )
            val pb = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 1000
                progress = (1000L * a.fg / maxFg).toInt()
            }
            content.addView(pb, LinearLayout.LayoutParams(MATCH, dp(8)))
        }
    }

    private fun max1(v: Long) = if (v < 1) 1L else v

    private fun renderLive() {
        val mins = listOf(15, 60, 360, 1440)
        content.addView(chips(listOf("15 min", "1 ghonta", "6 ghonta", "24 ghonta"), mins.indexOf(liveMin)) {
            liveMin = mins[it]; render()
        })
        val now = System.currentTimeMillis()
        val winStart = now - liveMin * 60000L
        val stats = Collector.compute(this, winStart, now)
        val db = Db.get(this)
        val samples = db.battery(winStart - 20 * 60000L)
        val lvNow = Collector.batteryLevel(this)

        var batLine = "Battery এখন: $lvNow%"
        if (samples.isNotEmpty()) {
            val first = samples.first()
            val diff = lvNow - first.level
            batLine += "\n${Fmt.shortDT(first.ts)}-এ ছিল ${first.level}% → পরিবর্তন: ${if (diff > 0) "+" else ""}$diff%"
        }
        content.addView(tv(batLine, 15f, true))

        content.addView(tv("Battery graph (শেষ ২৪ ঘণ্টা)", 14f, true))
        val chartFrom = now - maxOf(liveMin * 60000L, 24 * 3600000L)
        content.addView(LineChartView(this, db.battery(chartFrom)), LinearLayout.LayoutParams(MATCH, dp(170)))
        content.addView(tv("সবুজ লাইন = charging", 11f, color = 0xFF757575.toInt()))

        val bg = stats.filter { it.fs > 0 }.sortedByDescending { it.fs }
        content.addView(tv("⚙ Background-এ কাজ করেছে (foreground service)", 15f, true))
        if (bg.isEmpty()) content.addView(tv("এই সময়ে কোনো app background service চালায়নি।", 13f))
        for ((i, a) in bg.withIndex()) {
            content.addView(tv("${i + 1}. ${a.label} — ${Fmt.dur(a.fs)}", 14f))
        }

        val fg = stats.filter { it.fg > 0 }.sortedByDescending { it.fg }
        content.addView(tv("📱 Screen-এ ব্যবহার করেছেন", 15f, true))
        if (fg.isEmpty()) content.addView(tv("কোনো app খোলা হয়নি।", 13f))
        for ((i, a) in fg.withIndex()) {
            content.addView(tv("${i + 1}. ${a.label} — ${Fmt.dur(a.fg)} (খোলা ${a.launches}x)", 14f))
        }
        content.addView(
            tv(
                "\nসতর্কতা: Android কোনো app-এর আলাদা battery % বাইরের app-কে দেয় না। " +
                    "তাই এখানে দেখা যায় কোন app কতক্ষণ চলেছে (screen ও background service) এবং battery কত কমেছে। " +
                    "App-ভিত্তিক battery % দেখতে নিচের Export tab-এর 'System battery usage' বাটন ব্যবহার করুন।",
                12f, color = 0xFF757575.toInt()
            )
        )
    }

    private fun renderExport() {
        val db = Db.get(this)
        val (days, first) = db.info()
        val access = Collector.hasAccess(this)
        content.addView(tv(if (access) "Usage access: চালু ✔" else "Usage access: বন্ধ ✘", 15f, true))
        content.addView(tv("জমানো data: $days দিন (শুরু: $first)\nAuto-sample: প্রতি ১৫ মিনিটে\nFile: Documents/UsageLogPro/", 13f))

        content.addView(btn("Usage access দিন / দেখুন") {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        })
        content.addView(btn("এখনই data refresh + txt log লিখুন") {
            Thread {
                val r = try { Collector.sample(this) } catch (e: Exception) { "Error: ${e.message}" }
                toast(r)
                runOnUiThread { render() }
            }.start()
        })
        content.addView(btn("export_all.csv বানান (সব দিনের data)") {
            Thread {
                val uri = FileOut.write(this, "export_all.csv", FileOut.usageCsv(db), "text/csv")
                if (uri != null) { lastExport = uri; lastMime = "text/csv" }
                toast(if (uri != null) "Saved: Documents/UsageLogPro/export_all.csv" else "File লিখতে পারেনি")
            }.start()
        })
        content.addView(btn("battery_log.csv বানান") {
            Thread {
                val uri = FileOut.write(this, "battery_log.csv", FileOut.batteryCsv(db), "text/csv")
                if (uri != null) { lastExport = uri; lastMime = "text/csv" }
                toast(if (uri != null) "Saved: Documents/UsageLogPro/battery_log.csv" else "File লিখতে পারেনি")
            }.start()
        })
        content.addView(btn("শেষ export-করা file share/backup করুন") {
            val u = lastExport
            if (u == null) {
                toast("আগে একটা CSV বানান")
            } else {
                val i = Intent(Intent.ACTION_SEND).apply {
                    type = lastMime
                    putExtra(Intent.EXTRA_STREAM, u)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(i, "Backup পাঠান"))
            }
        })
        content.addView(btn("System battery usage (app-ভিত্তিক %) খুলুন") {
            try {
                startActivity(Intent(Intent.ACTION_POWER_USAGE_SUMMARY))
            } catch (e: Exception) {
                try { startActivity(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)) } catch (x: Exception) { toast("খুলতে পারেনি") }
            }
        })
        content.addView(
            tv(
                "\nMIUI-তে জরুরি: Settings → Apps → Manage apps → Usage Logger Pro → Autostart ON, " +
                    "Battery saver → No restrictions, আর Recent apps-এ app-টি lock করুন।\n\n" +
                    "App uninstall করলে app-এর ভেতরের history চলে যায় (txt/csv file থাকে)। " +
                    "নতুন version একই key দিয়ে sign করা, তাই উপরে install করলে data থাকবে। মাঝে মাঝে CSV backup নিন।",
                12f, color = 0xFF757575.toInt()
            )
        )
    }
}

package com.me.usageloggerpro

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

val PALETTE = intArrayOf(
    0xFF1E88E5.toInt(), 0xFFE53935.toInt(), 0xFF43A047.toInt(), 0xFFFB8C00.toInt(),
    0xFF8E24AA.toInt(), 0xFF00ACC1.toInt(), 0xFFFDD835.toInt(), 0xFF6D4C41.toInt(),
    0xFFD81B60.toInt(), 0xFF3949AB.toInt(), 0xFF9E9E9E.toInt()
)

/** প্রতিদিনের মোট সময়ের bar chart (ঘণ্টায়) */
class BarChartView(ctx: Context, private val labels: List<String>, private val hours: List<Float>) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(c: Canvas) {
        val d = resources.displayMetrics.density
        val w = width.toFloat()
        val h = height.toFloat()
        val left = 40 * d
        val bottom = 20 * d
        val top = 8 * d
        val plotW = w - left - 4 * d
        val plotH = h - bottom - top
        p.textSize = 11 * d
        p.color = Color.GRAY
        val maxV = max(1f, ceil(hours.maxOrNull() ?: 1f))

        p.strokeWidth = 1f
        for (i in 0..2) {
            val y = top + plotH * (1 - i / 2f)
            p.color = 0xFFDDDDDD.toInt()
            c.drawLine(left, y, w, y, p)
            p.color = Color.GRAY
            c.drawText(String.format("%.0fh", maxV * i / 2f), 2 * d, y + 4 * d, p)
        }
        val n = hours.size
        if (n == 0) return
        val bw = plotW / n
        p.color = PALETTE[0]
        for (i in 0 until n) {
            val bh = plotH * (hours[i] / maxV)
            val gap = if (bw > 4 * d) bw * 0.15f else 0f
            c.drawRect(left + i * bw + gap, top + plotH - bh, left + (i + 1) * bw - gap, top + plotH, p)
        }
        p.color = Color.GRAY
        val y = h - 4 * d
        c.drawText(labels.first().substring(5), left, y, p)
        c.drawText(labels.last().substring(5), w - 40 * d, y, p)
        if (n > 4) c.drawText(labels[n / 2].substring(5), left + plotW / 2 - 15 * d, y, p)
    }
}

/** Top app-দের pie chart */
class PieChartView(ctx: Context, private val items: List<Pair<String, Float>>) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(c: Canvas) {
        val d = resources.displayMetrics.density
        val total = items.sumOf { it.second.toDouble() }.toFloat()
        p.textSize = 12 * d
        if (total <= 0f) {
            p.color = Color.GRAY
            c.drawText("কোনো data নেই", 8 * d, 24 * d, p)
            return
        }
        val size = min(height.toFloat() - 8 * d, width / 2f)
        val rect = RectF(4 * d, 4 * d, 4 * d + size, 4 * d + size)
        var start = -90f
        for ((i, it) in items.withIndex()) {
            val sweep = 360f * it.second / total
            p.color = PALETTE[i % PALETTE.size]
            c.drawArc(rect, start, sweep, true, p)
            start += sweep
        }
        val lx = size + 16 * d
        for ((i, it) in items.withIndex()) {
            val y = 16 * d + i * 19 * d
            p.color = PALETTE[i % PALETTE.size]
            c.drawRect(lx, y - 10 * d, lx + 10 * d, y, p)
            p.color = Color.DKGRAY
            val name = if (it.first.length > 16) it.first.take(15) + "…" else it.first
            c.drawText("$name ${(100f * it.second / total).toInt()}%", lx + 16 * d, y, p)
        }
    }
}

/** Battery % এর line graph */
class LineChartView(ctx: Context, private val s: List<BatSample>) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(c: Canvas) {
        val d = resources.displayMetrics.density
        val w = width.toFloat()
        val h = height.toFloat()
        val left = 36 * d
        val top = 8 * d
        val bottom = 20 * d
        val plotW = w - left - 6 * d
        val plotH = h - top - bottom
        p.textSize = 11 * d
        for (g in listOf(0, 25, 50, 75, 100)) {
            val y = top + plotH * (1 - g / 100f)
            p.color = 0xFFDDDDDD.toInt()
            p.strokeWidth = 1f
            c.drawLine(left, y, w, y, p)
            p.color = Color.GRAY
            c.drawText("$g%", 2 * d, y + 4 * d, p)
        }
        if (s.size < 2) {
            p.color = Color.GRAY
            c.drawText("Data জমছে... (প্রতি ১৫ মিনিটে sample নেওয়া হয়)", left + 4 * d, top + plotH / 2, p)
            return
        }
        val t0 = s.first().ts
        val t1 = s.last().ts
        val span = max(1L, t1 - t0).toFloat()
        p.strokeWidth = 2.5f * d / 1.5f
        var px = 0f
        var py = 0f
        for ((i, b) in s.withIndex()) {
            val x = left + plotW * (b.ts - t0) / span
            val y = top + plotH * (1 - b.level / 100f)
            if (i > 0) {
                p.color = if (b.charging) 0xFF43A047.toInt() else PALETTE[0]
                c.drawLine(px, py, x, y, p)
            }
            px = x
            py = y
        }
        p.color = Color.GRAY
        p.strokeWidth = 1f
        c.drawText(Fmt.shortDT(t0), left, h - 4 * d, p)
        c.drawText(Fmt.shortDT(t1), w - 80 * d, h - 4 * d, p)
    }
}

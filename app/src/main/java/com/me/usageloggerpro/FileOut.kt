package com.me.usageloggerpro

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.util.Locale

object FileOut {
    const val REL = "Documents/UsageLogPro/"

    fun write(ctx: Context, name: String, text: String, mime: String = "text/plain"): Uri? {
        return try {
            val resolver = ctx.contentResolver
            val collection = MediaStore.Files.getContentUri("external")
            var existing: Uri? = null
            resolver.query(
                collection, arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?",
                arrayOf(name, REL), null
            )?.use { if (it.moveToFirst()) existing = ContentUris.withAppendedId(collection, it.getLong(0)) }

            try {
                val uri = existing ?: insert(ctx, collection, name, mime)
                resolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) }
                uri
            } catch (e: Exception) {
                // আগের install-এর file হলে নতুন নামে লেখা হয়
                val dot = name.lastIndexOf('.')
                val alt = name.substring(0, dot) + "_" + System.currentTimeMillis() + name.substring(dot)
                val uri = insert(ctx, collection, alt, mime)
                resolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) }
                uri
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun insert(ctx: Context, collection: Uri, name: String, mime: String): Uri {
        val v = ContentValues()
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        v.put(MediaStore.MediaColumns.MIME_TYPE, mime)
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, REL)
        return ctx.contentResolver.insert(collection, v)!!
    }

    private fun esc(s: String) = "\"" + s.replace("\"", "\"\"") + "\""

    fun usageCsv(db: Db): String {
        val sb = StringBuilder("\uFEFF")
        sb.append("date,package,app,screen_minutes,background_service_minutes,launches\n")
        for (r in db.allRows()) {
            val fg = String.format(Locale.US, "%.2f", r[3].toLong() / 60000.0)
            val fs = String.format(Locale.US, "%.2f", r[4].toLong() / 60000.0)
            sb.append(r[0]).append(',').append(r[1]).append(',').append(esc(r[2])).append(',')
                .append(fg).append(',').append(fs).append(',').append(r[5]).append('\n')
        }
        return sb.toString()
    }

    fun batteryCsv(db: Db): String {
        val sb = StringBuilder("\uFEFF")
        sb.append("time,battery_percent,charging\n")
        for (s in db.battery(0)) {
            sb.append(Fmt.dateTime(s.ts)).append(',').append(s.level).append(',')
                .append(if (s.charging) "yes" else "no").append('\n')
        }
        return sb.toString()
    }

    fun parseCsvLine(line: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var q = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            if (q) {
                if (ch == '"') {
                    if (i + 1 < line.length && line[i + 1] == '"') { sb.append('"'); i++ } else q = false
                } else sb.append(ch)
            } else {
                when (ch) {
                    '"' -> q = true
                    ',' -> { out.add(sb.toString()); sb.setLength(0) }
                    else -> sb.append(ch)
                }
            }
            i++
        }
        out.add(sb.toString())
        return out
    }
}

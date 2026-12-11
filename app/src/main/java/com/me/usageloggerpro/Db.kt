package com.me.usageloggerpro

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class Db private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "usage.db", null, 1) {

    companion object {
        @Volatile private var inst: Db? = null
        fun get(ctx: Context): Db = inst ?: synchronized(this) {
            inst ?: Db(ctx.applicationContext).also { inst = it }
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE usage(date TEXT, pkg TEXT, label TEXT, fg INTEGER, fs INTEGER, " +
                "launches INTEGER, last INTEGER, PRIMARY KEY(date, pkg))"
        )
        db.execSQL("CREATE TABLE battery(ts INTEGER PRIMARY KEY, level INTEGER, charging INTEGER)")
    }

    override fun onUpgrade(db: SQLiteDatabase, o: Int, n: Int) {}

    fun hasDay(date: String): Boolean =
        readableDatabase.rawQuery("SELECT 1 FROM usage WHERE date=? LIMIT 1", arrayOf(date)).use { it.moveToFirst() }

    fun saveDay(date: String, rows: List<AppStat>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("usage", "date=?", arrayOf(date))
            for (r in rows) {
                val cv = ContentValues()
                cv.put("date", date)
                cv.put("pkg", r.pkg)
                cv.put("label", r.label)
                cv.put("fg", r.fg)
                cv.put("fs", r.fs)
                cv.put("launches", r.launches)
                cv.put("last", r.last)
                db.insertWithOnConflict("usage", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun daily(fromDate: String): List<DayTotal> {
        val out = ArrayList<DayTotal>()
        readableDatabase.rawQuery(
            "SELECT date, SUM(fg), SUM(fs), SUM(launches) FROM usage WHERE date>=? GROUP BY date ORDER BY date",
            arrayOf(fromDate)
        ).use { c ->
            while (c.moveToNext()) out.add(DayTotal(c.getString(0), c.getLong(1), c.getLong(2), c.getInt(3)))
        }
        return out
    }

    fun perApp(fromDate: String): List<AppTotal> {
        val out = ArrayList<AppTotal>()
        readableDatabase.rawQuery(
            "SELECT pkg, MAX(label), SUM(fg), SUM(fs), SUM(launches), COUNT(*) FROM usage " +
                "WHERE date>=? GROUP BY pkg ORDER BY SUM(fg) DESC",
            arrayOf(fromDate)
        ).use { c ->
            while (c.moveToNext())
                out.add(AppTotal(c.getString(0), c.getString(1), c.getLong(2), c.getLong(3), c.getInt(4), c.getInt(5)))
        }
        return out
    }

    /** (দিনের সংখ্যা, প্রথম তারিখ) */
    fun info(): Pair<Int, String> {
        readableDatabase.rawQuery("SELECT COUNT(DISTINCT date), MIN(date) FROM usage", null).use { c ->
            if (c.moveToFirst()) return Pair(c.getInt(0), c.getString(1) ?: "-")
        }
        return Pair(0, "-")
    }

    fun allRows(): List<Array<String>> {
        val out = ArrayList<Array<String>>()
        readableDatabase.rawQuery(
            "SELECT date, pkg, label, fg, fs, launches FROM usage ORDER BY date, fg DESC", null
        ).use { c ->
            while (c.moveToNext())
                out.add(arrayOf(c.getString(0), c.getString(1), c.getString(2),
                    c.getLong(3).toString(), c.getLong(4).toString(), c.getInt(5).toString()))
        }
        return out
    }

    fun addBattery(s: BatSample) {
        val cv = ContentValues()
        cv.put("ts", s.ts)
        cv.put("level", s.level)
        cv.put("charging", if (s.charging) 1 else 0)
        writableDatabase.insertWithOnConflict("battery", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun battery(sinceTs: Long): List<BatSample> {
        val out = ArrayList<BatSample>()
        readableDatabase.rawQuery(
            "SELECT ts, level, charging FROM battery WHERE ts>=? ORDER BY ts", arrayOf(sinceTs.toString())
        ).use { c ->
            while (c.moveToNext()) out.add(BatSample(c.getLong(0), c.getInt(1), c.getInt(2) == 1))
        }
        return out
    }

    /** একটি নির্দিষ্ট দিনের সব app */
    fun day(date: String): List<AppStat> {
        val out = ArrayList<AppStat>()
        readableDatabase.rawQuery(
            "SELECT pkg, label, fg, fs, launches, last FROM usage WHERE date=? ORDER BY fg DESC", arrayOf(date)
        ).use { c ->
            while (c.moveToNext())
                out.add(AppStat(c.getString(0), c.getString(1), c.getLong(2), c.getLong(3), c.getInt(4), c.getLong(5)))
        }
        return out
    }

    /** export_all.csv থেকে import (আগে থেকে থাকা দিনের data বদলায় না) */
    fun importUsage(rows: List<List<String>>): Int {
        val db = writableDatabase
        var n = 0
        db.beginTransaction()
        try {
            for (r in rows) {
                if (r.size < 6) continue
                val fgMin = r[3].toDoubleOrNull() ?: continue
                val fsMin = r[4].toDoubleOrNull() ?: continue
                val cv = ContentValues()
                cv.put("date", r[0])
                cv.put("pkg", r[1])
                cv.put("label", r[2])
                cv.put("fg", Math.round(fgMin * 60000.0))
                cv.put("fs", Math.round(fsMin * 60000.0))
                cv.put("launches", r[5].toIntOrNull() ?: 0)
                cv.put("last", 0L)
                if (db.insertWithOnConflict("usage", null, cv, SQLiteDatabase.CONFLICT_IGNORE) != -1L) n++
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return n
    }

    fun importBattery(rows: List<List<String>>): Int {
        val db = writableDatabase
        val f = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
        var n = 0
        db.beginTransaction()
        try {
            for (r in rows) {
                if (r.size < 3) continue
                val parsed: Long? = try { f.parse(r[0])?.time } catch (e: Exception) { null }
                val ts = parsed ?: continue
                val lv = r[1].toIntOrNull() ?: continue
                val cv = ContentValues()
                cv.put("ts", ts)
                cv.put("level", lv)
                cv.put("charging", if (r[2].trim() == "yes") 1 else 0)
                if (db.insertWithOnConflict("battery", null, cv, SQLiteDatabase.CONFLICT_IGNORE) != -1L) n++
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return n
    }
}

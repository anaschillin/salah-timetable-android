package io.github.anaschillin.salah.store

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import io.github.anaschillin.salah.core.DayRow
import io.github.anaschillin.salah.core.PrayerField
import io.github.anaschillin.salah.core.Timetable
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** App-private database. No external storage, cloud, or system provider. */
class TimetableDb(context: Context) : SQLiteOpenHelper(context, "salah_offline.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE settings (key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL)")
        db.execSQL("CREATE TABLE published_times (date TEXT NOT NULL, field TEXT NOT NULL, minute INTEGER NOT NULL CHECK(minute BETWEEN 0 AND 1439), PRIMARY KEY(date, field))")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        error("No migration exists from version $oldVersion to $newVersion; preserve user data")
    }
    private fun set(db: SQLiteDatabase, key: String, value: String) {
        db.insertWithOnConflict("settings", null, ContentValues().apply {
            put("key", key); put("value", value)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }
    private fun get(key: String): String? {
        readableDatabase.query("settings", arrayOf("value"), "key=?", arrayOf(key), null, null, null).use {
            return if (it.moveToFirst()) it.getString(0) else null
        }
    }
    fun mosqueName(): String? = get("mosque_name")
    fun mosqueZone(): ZoneId? = get("mosque_zone")?.let { ZoneId.of(it) }

    /** Whole-source replace in one transaction: either all approved rows persist, or none do. */
    fun approve(timetable: Timetable, mosqueName: String, zone: ZoneId) {
        require(mosqueName.trim().length in 1..100)
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("published_times", null, null)
            for (row in timetable.rows) {
                for ((field, time) in row.times) {
                    db.insertOrThrow("published_times", null, ContentValues().apply {
                        put("date", row.date.toString())
                        put("field", field.name)
                        put("minute", time.hour * 60 + time.minute)
                    })
                }
            }
            set(db, "mosque_name", mosqueName.trim())
            set(db, "mosque_zone", zone.id)
            set(db, "source_sha256", timetable.sourceHash)
            set(db, "source_kind", timetable.sourceType)
            set(db, "source_layout", timetable.layout)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun load(): Timetable? {
        val sha = get("source_sha256") ?: return null
        val dates = sortedMapOf<LocalDate, MutableMap<PrayerField, LocalTime>>()
        readableDatabase.query("published_times", arrayOf("date", "field", "minute"), null, null, null, null, "date ASC, field ASC").use { cursor ->
            while (cursor.moveToNext()) {
                val date = LocalDate.parse(cursor.getString(0))
                val field = PrayerField.valueOf(cursor.getString(1))
                val minute = cursor.getInt(2)
                dates.getOrPut(date) { mutableMapOf() }[field] = LocalTime.of(minute / 60, minute % 60)
            }
        }
        if (dates.isEmpty()) return null
        return Timetable(dates.map { DayRow(it.key, it.value.toMap()) }, sha,
            get("source_kind") ?: "pdf", get("source_layout") ?: "generic-text-table-v1")
    }
    fun erase() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("published_times", null, null)
            db.delete("settings", null, null)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
}

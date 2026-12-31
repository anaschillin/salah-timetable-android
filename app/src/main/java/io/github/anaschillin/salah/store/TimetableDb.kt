package io.github.anaschillin.salah.store

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import io.github.anaschillin.salah.core.DayRow
import io.github.anaschillin.salah.core.PrayerField
import io.github.anaschillin.salah.core.Timetable
import io.github.anaschillin.salah.core.YearSource
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Bind consent to the precise set of approved files shown during review. */
data class SavedTimetable(val name: String?, val zone: ZoneId?, val sources: Map<Int, YearSource>) {
    fun review(candidate: Timetable, mosqueName: String, mosqueZone: ZoneId): ImportReview {
        val year = candidate.sources.keys.single()
        val replaceAll = sources.isNotEmpty() && (name != mosqueName.trim() || zone != mosqueZone ||
            sources.values.any { it.layout != candidate.layout })
        return ImportReview(this, mosqueName.trim(), mosqueZone, year, candidate.sources.getValue(year), replaceAll)
    }
}

data class ImportReview internal constructor(
    val saved: SavedTimetable, val name: String, val zone: ZoneId, val year: Int,
    val source: YearSource, val replaceAll: Boolean,
) {
    val canAddYear = saved.sources.isNotEmpty() && !replaceAll && year !in saved.sources
    val added = if (replaceAll || year !in saved.sources) setOf(year) else emptySet()
    val replaced = if (!replaceAll && year in saved.sources) setOf(year) else emptySet()
    val kept = if (replaceAll) emptySet() else saved.sources.keys - year
    val removed = if (replaceAll) saved.sources.keys else emptySet()
}

/** App-private database. No external storage, cloud, or system provider. */
class TimetableDb(context: Context) : SQLiteOpenHelper(context, "salah_offline.db", null, 2) {
    private fun createSources(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE year_sources (year INTEGER PRIMARY KEY NOT NULL,
            source_sha256 TEXT NOT NULL, source_kind TEXT NOT NULL, source_layout TEXT NOT NULL)""")
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE settings (key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL)")
        db.execSQL("CREATE TABLE published_times (date TEXT NOT NULL, field TEXT NOT NULL, minute INTEGER NOT NULL CHECK(minute BETWEEN 0 AND 1439), PRIMARY KEY(date, field))")
        createSources(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        check(oldVersion == 1 && newVersion == 2) { "Unsupported database upgrade" }
        // SQLiteOpenHelper runs this in a transaction. Preserve every v1 row and setting.
        createSources(db)
        db.execSQL("""INSERT INTO year_sources (year, source_sha256, source_kind, source_layout)
            SELECT DISTINCT CAST(substr(date,1,4) AS INTEGER),
                (SELECT value FROM settings WHERE key='source_sha256'),
                COALESCE((SELECT value FROM settings WHERE key='source_kind'), 'pdf'),
                COALESCE((SELECT value FROM settings WHERE key='source_layout'), 'generic-text-table-v1')
            FROM published_times""")
    }

    private fun set(db: SQLiteDatabase, key: String, value: String) {
        check(db.insertWithOnConflict("settings", null, ContentValues().apply {
            put("key", key); put("value", value)
        }, SQLiteDatabase.CONFLICT_REPLACE) != -1L)
    }
    private fun get(key: String): String? {
        readableDatabase.query("settings", arrayOf("value"), "key=?", arrayOf(key), null, null, null).use {
            return if (it.moveToFirst()) it.getString(0) else null
        }
    }
    fun mosqueName(): String? = get("mosque_name")
    fun mosqueZone(): ZoneId? = get("mosque_zone")?.let { ZoneId.of(it) }

    /** One consistent read for the renewal alarm, including any retained later years. */
    internal fun approvedEndAndZone(): Pair<LocalDate, ZoneId>? =
        readableDatabase.rawQuery("""SELECT MAX(date),
            (SELECT value FROM settings WHERE key='mosque_zone') FROM published_times""", null).use {
            if (!it.moveToFirst() || it.isNull(0) || it.isNull(1)) null
            else LocalDate.parse(it.getString(0)) to ZoneId.of(it.getString(1))
        }

    private fun sources(db: SQLiteDatabase): Map<Int, YearSource> {
        val result = sortedMapOf<Int, YearSource>()
        db.rawQuery("SELECT year, source_sha256, source_kind, source_layout FROM year_sources ORDER BY year", null).use {
            while (it.moveToNext()) result[it.getInt(0)] = YearSource(it.getString(1), it.getString(2), it.getString(3))
        }
        return result
    }

    fun saved(): SavedTimetable = SavedTimetable(mosqueName(), mosqueZone(), sources(readableDatabase))

    /** Recheck the review under the write lock. Never prune an unrelated year. */
    fun approve(timetable: Timetable, mosqueName: String, zone: ZoneId,
        reviewed: ImportReview? = null, removalConfirmed: Boolean = false, addOnly: Boolean = false): Timetable {
        require(mosqueName.trim().length in 1..100)
        val db = writableDatabase
        db.beginTransaction()
        try {
            val plan = saved().review(timetable, mosqueName, zone)
            check(plan == reviewed || (reviewed == null && plan.saved.sources.isEmpty())) {
                "Approved timetable changed. Review the import again."
            }
            // An add-year picker must never reach either deletion path, even with a stale review.
            check(!addOnly || plan.canAddYear) { "Adding a year cannot replace saved dates." }
            check(!plan.replaceAll || removalConfirmed) { "Confirm removal of all saved dates" }
            for (year in plan.removed + plan.replaced) {
                db.delete("published_times", "date >= ? AND date <= ?", arrayOf("$year-01-01", "$year-12-31"))
                db.delete("year_sources", "year=?", arrayOf(year.toString()))
            }
            for (row in timetable.rows) {
                require(row.date.year == plan.year && row.times.isNotEmpty())
                for ((field, time) in row.times) {
                    db.insertOrThrow("published_times", null, ContentValues().apply {
                        put("date", row.date.toString())
                        put("field", field.name)
                        put("minute", time.hour * 60 + time.minute)
                    })
                }
            }
            db.insertOrThrow("year_sources", null, ContentValues().apply {
                put("year", plan.year)
                put("source_sha256", plan.source.sha256)
                put("source_kind", plan.source.kind)
                put("source_layout", plan.source.layout)
            })
            set(db, "mosque_name", plan.name)
            set(db, "mosque_zone", zone.id)
            // Retire the v1 single-file metadata only on an explicitly approved import.
            db.delete("settings", "key IN ('source_sha256','source_kind','source_layout')", null)
            val combined = checkNotNull(readTable(db))
            db.setTransactionSuccessful()
            return combined
        } finally { db.endTransaction() }
    }

    fun load(): Timetable? {
        val db = readableDatabase
        if (db.inTransaction()) return readTable(db)
        db.beginTransactionNonExclusive()
        try {
            val table = readTable(db)
            db.setTransactionSuccessful()
            return table
        } finally { db.endTransaction() }
    }

    private fun readTable(db: SQLiteDatabase): Timetable? {
        val saved = sources(db)
        val dates = sortedMapOf<LocalDate, MutableMap<PrayerField, LocalTime>>()
        db.query("published_times", arrayOf("date", "field", "minute"), null, null, null, null, "date ASC, field ASC").use { cursor ->
            while (cursor.moveToNext()) {
                val date = LocalDate.parse(cursor.getString(0))
                val field = PrayerField.valueOf(cursor.getString(1))
                val minute = cursor.getInt(2)
                dates.getOrPut(date) { mutableMapOf() }[field] = LocalTime.of(minute / 60, minute % 60)
            }
        }
        if (dates.isEmpty() && saved.isEmpty()) return null
        return Timetable.fromDatabase(dates.map { DayRow(it.key, it.value.toMap()) }, saved)
    }
    fun erase() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("published_times", null, null)
            db.delete("year_sources", null, null)
            db.delete("settings", null, null)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
}

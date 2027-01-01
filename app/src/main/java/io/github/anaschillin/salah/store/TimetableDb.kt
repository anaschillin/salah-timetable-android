package io.github.anaschillin.salah.store

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import io.github.anaschillin.salah.core.DayRow
import io.github.anaschillin.salah.core.PrayerField
import io.github.anaschillin.salah.core.Timetable
import io.github.anaschillin.salah.core.YearSource
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Bind consent to the precise set of approved files shown during review. */
data class SavedTimetable(val name: String?, val zone: ZoneId?, val sources: Map<Int, YearSource>,
    val masjidId: Long? = null) {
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

internal data class Masjid(val id: Long, val name: String, val zone: ZoneId, val sources: Map<Int, YearSource>) {
    fun saved() = SavedTimetable(name, zone, sources, id)
}

internal data class MasjidSelection(val all: List<Masjid>, val primary: Masjid, val active: Masjid,
    val returnAt: Instant? = null) {
    val lastHolidayDay: LocalDate? get() = returnAt?.minusSeconds(1)?.atZone(active.zone)?.toLocalDate()
}

internal data class ApprovedMasjid(val selection: MasjidSelection, val masjid: Masjid, val table: Timetable)

/** App-private database. A masjid owns its published times and one source per approved year. */
class TimetableDb(context: Context) : SQLiteOpenHelper(context, "salah_offline.db", null, 3) {
    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE settings (key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL)")
        createMasjids(db)
    }

    private fun createMasjids(db: SQLiteDatabase) {
        // Never recycle an ID. A widget pinned to a deleted masjid must not follow a later import.
        db.execSQL("""CREATE TABLE masjids (id INTEGER PRIMARY KEY AUTOINCREMENT,
            name TEXT NOT NULL, zone TEXT NOT NULL)""")
        db.execSQL("""CREATE TABLE masjid_selection (singleton INTEGER PRIMARY KEY CHECK(singleton=1),
            primary_id INTEGER NOT NULL REFERENCES masjids(id),
            active_id INTEGER NOT NULL REFERENCES masjids(id), return_at INTEGER)""")
        db.execSQL("""CREATE TABLE year_sources (masjid_id INTEGER NOT NULL REFERENCES masjids(id) ON DELETE CASCADE,
            year INTEGER NOT NULL, source_sha256 TEXT NOT NULL, source_kind TEXT NOT NULL, source_layout TEXT NOT NULL,
            PRIMARY KEY(masjid_id,year))""")
        db.execSQL("""CREATE TABLE published_times (masjid_id INTEGER NOT NULL REFERENCES masjids(id) ON DELETE CASCADE,
            date TEXT NOT NULL, field TEXT NOT NULL, minute INTEGER NOT NULL CHECK(minute BETWEEN 0 AND 1439),
            PRIMARY KEY(masjid_id,date,field))""")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        check(oldVersion in 1..2 && newVersion == 3) { "Unsupported database upgrade" }
        // SQLiteOpenHelper wraps the entire migration in one transaction, including the version change.
        db.execSQL("ALTER TABLE published_times RENAME TO previous_times")
        if (oldVersion == 2) db.execSQL("ALTER TABLE year_sources RENAME TO previous_sources")
        createMasjids(db)
        val hasRows = db.rawQuery("SELECT 1 FROM previous_times LIMIT 1", null).use { it.moveToFirst() }
        if (hasRows) {
            db.execSQL("""INSERT INTO masjids (id,name,zone) SELECT 1,
                (SELECT value FROM settings WHERE key='mosque_name'),
                (SELECT value FROM settings WHERE key='mosque_zone')""")
            db.execSQL("INSERT INTO masjid_selection VALUES (1,1,1,NULL)")
            db.execSQL("INSERT INTO published_times SELECT 1,date,field,minute FROM previous_times")
            if (oldVersion == 1) {
                db.execSQL("""INSERT INTO year_sources SELECT DISTINCT 1, CAST(substr(date,1,4) AS INTEGER),
                    (SELECT value FROM settings WHERE key='source_sha256'),
                    COALESCE((SELECT value FROM settings WHERE key='source_kind'), 'pdf'),
                    COALESCE((SELECT value FROM settings WHERE key='source_layout'), 'generic-text-table-v1')
                    FROM previous_times""")
            }
        }
        if (oldVersion == 2) {
            db.execSQL("""INSERT INTO year_sources SELECT 1,year,source_sha256,source_kind,source_layout
                FROM previous_sources""")
            db.execSQL("DROP TABLE previous_sources")
        }
        if (hasRows) {
            val migrated = checkNotNull(selection(db, Instant.EPOCH)).primary
            readTable(db, migrated) // Reject inconsistent dates, invalid fields, timezones or missing sources.
        }
        db.execSQL("DROP TABLE previous_times")
    }

    private inline fun <T> transaction(block: (SQLiteDatabase) -> T): T {
        val db = writableDatabase
        if (db.inTransaction()) return block(db)
        db.beginTransactionNonExclusive()
        try {
            val result = block(db)
            db.setTransactionSuccessful()
            return result
        } finally { db.endTransaction() }
    }

    private fun selection(db: SQLiteDatabase, now: Instant): MasjidSelection? {
        val sources = mutableMapOf<Long, MutableMap<Int, YearSource>>()
        db.rawQuery("""SELECT masjid_id,year,source_sha256,source_kind,source_layout
            FROM year_sources ORDER BY masjid_id,year""", null).use {
            while (it.moveToNext()) sources.getOrPut(it.getLong(0)) { linkedMapOf() }[it.getInt(1)] =
                YearSource(it.getString(2), it.getString(3), it.getString(4))
        }
        val all = mutableListOf<Masjid>()
        db.rawQuery("SELECT id,name,zone FROM masjids ORDER BY id", null).use {
            while (it.moveToNext()) {
                val id = it.getLong(0)
                all.add(Masjid(id, it.getString(1), ZoneId.of(it.getString(2)), sources.getValue(id)))
            }
        }
        if (all.isEmpty()) {
            check(sources.isEmpty())
            return null
        }
        db.rawQuery("SELECT primary_id,active_id,return_at FROM masjid_selection WHERE singleton=1", null).use { c ->
            check(c.moveToFirst())
            val primary = all.single { it.id == c.getLong(0) }
            val active = all.single { it.id == c.getLong(1) }
            val until = if (c.isNull(2)) null else Instant.ofEpochMilli(c.getLong(2))
            if (until != null && !now.isBefore(until)) {
                // Persist the return so rolling the clock back cannot re-enable an expired trip.
                setSelection(db, primary.id, primary.id, null)
                return MasjidSelection(all, primary, primary)
            }
            return MasjidSelection(all, primary, active, until)
        }
    }

    internal fun selection(now: Instant = Instant.now()) = transaction { selection(it, now) }

    private fun setSelection(db: SQLiteDatabase, primary: Long, active: Long, returnAt: Instant?) {
        db.execSQL("INSERT OR REPLACE INTO masjid_selection VALUES (1,?,?,?)",
            arrayOf(primary, active, returnAt?.toEpochMilli()))
    }

    internal fun select(masjid: Masjid, makePrimary: Boolean = false, lastDay: LocalDate? = null,
        now: Instant = Instant.now()) = transaction { db ->
        val state = checkNotNull(selection(db, now))
        check(masjid in state.all) { "This timetable changed. Choose the masjid again." }
        val primary = if (makePrimary) masjid else state.primary
        val returnAt = lastDay?.let {
            require(masjid != primary && !it.isBefore(now.atZone(masjid.zone).toLocalDate()))
            it.plusDays(1).atStartOfDay(masjid.zone).toInstant()
        }
        setSelection(db, primary.id, masjid.id, returnAt)
    }

    /** Removing an active secondary returns home. Pinned widgets retain their unavailable ID. */
    internal fun remove(masjid: Masjid) = transaction { db ->
        val state = checkNotNull(selection(db, Instant.now()))
        check(masjid in state.all && masjid != state.primary)
        if (state.active == masjid) setSelection(db, state.primary.id, state.primary.id, null)
        check(db.delete("masjids", "id=?", arrayOf(masjid.id.toString())) == 1)
        forgetLegacyMetadata(db)
    }

    fun mosqueName(): String? = selection()?.active?.name
    fun mosqueZone(): ZoneId? = selection()?.active?.zone

    /** Keep the single annual renewal tied to home, even while travelling. */
    internal fun approvedEndAndZone(): Pair<LocalDate, ZoneId>? =
        readableDatabase.rawQuery("""SELECT MAX(t.date),m.zone FROM masjid_selection s
            JOIN masjids m ON m.id=s.primary_id JOIN published_times t ON t.masjid_id=m.id
            GROUP BY m.id,m.zone""", null).use {
            if (!it.moveToFirst()) null else LocalDate.parse(it.getString(0)) to ZoneId.of(it.getString(1))
        }

    fun saved() = selection()?.active?.saved() ?: SavedTimetable(null, null, emptyMap())

    private fun forgetLegacyMetadata(db: SQLiteDatabase) {
        db.delete("settings", "key IN ('mosque_name','mosque_zone','source_sha256','source_kind','source_layout')", null)
    }

    /** Recheck the identity and all reviewed years under the write lock. */
    fun approve(timetable: Timetable, mosqueName: String, zone: ZoneId,
        reviewed: ImportReview? = null, removalConfirmed: Boolean = false, addOnly: Boolean = false,
        addMasjid: Boolean = false): Timetable = transaction { db ->
        val name = mosqueName.trim()
        require(name.length in 1..100)
        val state = selection(db, Instant.now())
        val target = if (addMasjid) null else state?.active
        if (addMasjid) check(!addOnly && reviewed != null && state != null)
        val saved = target?.saved() ?: SavedTimetable(null, null, emptyMap())
        val plan = saved.review(timetable, name, zone)
        check(plan == reviewed || (reviewed == null && state == null)) {
            "Approved timetable changed. Review the import again."
        }
        check(!addOnly || plan.canAddYear) { "Adding a year cannot replace saved dates." }
        check(!plan.replaceAll || removalConfirmed) { "Confirm removal of this masjid’s saved dates" }
        check(state?.all.orEmpty().none { it.id != target?.id && it.name.equals(name, ignoreCase = true) }) {
            "Choose a different masjid name."
        }
        val identity = ContentValues().apply { put("name", name); put("zone", zone.id) }
        val id = if (target == null) db.insertOrThrow("masjids", null, identity) else {
            check(db.update("masjids", identity, "id=?", arrayOf(target.id.toString())) == 1)
            target.id
        }
        if (state == null) setSelection(db, id, id, null)
        val key = id.toString()
        for (year in plan.removed + plan.replaced) {
            db.delete("published_times", "masjid_id=? AND date >= ? AND date <= ?",
                arrayOf(key, "$year-01-01", "$year-12-31"))
            db.delete("year_sources", "masjid_id=? AND year=?", arrayOf(key, year.toString()))
        }
        for (row in timetable.rows) {
            require(row.date.year == plan.year && row.times.isNotEmpty())
            for ((field, time) in row.times) {
                db.insertOrThrow("published_times", null, ContentValues().apply {
                    put("masjid_id", id)
                    put("date", row.date.toString())
                    put("field", field.name)
                    put("minute", time.hour * 60 + time.minute)
                })
            }
        }
        db.insertOrThrow("year_sources", null, ContentValues().apply {
            put("masjid_id", id)
            put("year", plan.year)
            put("source_sha256", plan.source.sha256)
            put("source_kind", plan.source.kind)
            put("source_layout", plan.source.layout)
        })
        forgetLegacyMetadata(db)
        readTable(db, checkNotNull(selection(db, Instant.now())).all.single { it.id == id })
    }

    /** Resolve active or pinned metadata and rows at one instant in one transaction. */
    internal fun approved(fixedId: Long? = null, now: Instant = Instant.now()): ApprovedMasjid? = transaction { db ->
        val state = selection(db, now) ?: return@transaction null
        val masjid = if (fixedId == null) state.active
            else state.all.singleOrNull { it.id == fixedId } ?: return@transaction null
        ApprovedMasjid(state, masjid, readTable(db, masjid))
    }

    fun load(): Timetable? = approved()?.table

    private fun readTable(db: SQLiteDatabase, masjid: Masjid): Timetable {
        val dates = sortedMapOf<LocalDate, MutableMap<PrayerField, LocalTime>>()
        db.query("published_times", arrayOf("date", "field", "minute"), "masjid_id=?",
            arrayOf(masjid.id.toString()), null, null, "date ASC, field ASC").use { cursor ->
            while (cursor.moveToNext()) {
                val date = LocalDate.parse(cursor.getString(0))
                val field = PrayerField.valueOf(cursor.getString(1))
                val minute = cursor.getInt(2)
                dates.getOrPut(date) { mutableMapOf() }[field] = LocalTime.of(minute / 60, minute % 60)
            }
        }
        return Timetable.fromDatabase(dates.map { DayRow(it.key, it.value.toMap()) }, masjid.sources)
    }

    fun erase(expected: SavedTimetable? = null) = transaction { db ->
        // The single-masjid confirmation must never delete a second import made in the meantime.
        if (expected != null) {
            val all = checkNotNull(selection(db, Instant.now())).all
            check(all.singleOrNull()?.saved() == expected)
        }
        db.delete("masjid_selection", null, null)
        db.delete("masjids", null, null)
        db.delete("settings", null, null)
        Unit
    }
}

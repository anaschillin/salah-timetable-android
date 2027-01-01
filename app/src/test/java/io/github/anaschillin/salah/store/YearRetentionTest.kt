package io.github.anaschillin.salah.store

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import io.github.anaschillin.salah.pdf.PdfTextExtractor
import java.io.ByteArrayOutputStream
import io.github.anaschillin.salah.core.*
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class YearRetentionTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val file = "salah_offline.db"
    private val zone = ZoneId.of("Europe/London")
    private val name = "Test Masjid"
    private val december = LocalDate.of(2026, 12, 31)
    private val january = december.plusDays(1)
    private val times = mapOf(PrayerField.FAJR_BEGIN to LocalTime.of(6, 8),
        PrayerField.FAJR_JAMAAT to LocalTime.of(7, 0),
        PrayerField.MAGHRIB_BEGIN to LocalTime.of(16, 0),
        PrayerField.ISHA_BEGIN to LocalTime.of(18, 0),
        PrayerField.ISHA_JAMAAT to LocalTime.of(19, 0))
    private fun year(year: Int, hash: String, layout: String = "generic-text-table-v1"): Timetable {
        val start = LocalDate.of(year, 1, 1)
        return Timetable((0 until start.lengthOfYear()).map { DayRow(start.plusDays(it.toLong()), times) },
            hash.repeat(64), layout = layout)
    }

    @Before fun start() { context.deleteDatabase(file) }
    @After fun finish() { context.deleteDatabase(file) }

    private fun withDb(block: (TimetableDb) -> Unit) {
        val db = TimetableDb(context)
        try { block(db) } finally { db.close() }
    }

    private fun makeV1(empty: Boolean) {
        val v1 = context.openOrCreateDatabase(file, Context.MODE_PRIVATE, null)
        try {
            v1.execSQL("CREATE TABLE settings (key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL)")
            v1.execSQL("CREATE TABLE published_times (date TEXT NOT NULL, field TEXT NOT NULL, minute INTEGER NOT NULL CHECK(minute BETWEEN 0 AND 1439), PRIMARY KEY(date,field))")
            v1.execSQL("INSERT INTO settings VALUES ('custom_setting', 'keep')")
            if (!empty) {
                for ((key, value) in mapOf("source_sha256" to "a".repeat(64), "source_kind" to "pdf",
                    "source_layout" to "mosque_a_annual_v1", "mosque_name" to name, "mosque_zone" to zone.id)) {
                    v1.execSQL("INSERT INTO settings VALUES (?,?)", arrayOf(key, value))
                }
                v1.execSQL("INSERT INTO published_times VALUES ('2026-12-30','FAJR_BEGIN',368), ('2026-12-31','ISHA_JAMAAT',1140)")
            }
            v1.version = 1
        } finally { v1.close() }
    }

    @Test fun migrationPreservesEverySettingAndPublishedValueAcrossReopen() {
        makeV1(false)
        repeat(2) {
            withDb { db ->
                val table = requireNotNull(db.load())
                assertEquals(3, db.readableDatabase.version)
                assertEquals(listOf(DayRow(december.minusDays(1), mapOf(PrayerField.FAJR_BEGIN to LocalTime.of(6, 8))),
                    DayRow(december, mapOf(PrayerField.ISHA_JAMAAT to LocalTime.of(19, 0)))), table.rows)
                assertEquals(YearSource("a".repeat(64), "pdf", "mosque_a_annual_v1"), table.sources[2026])
                assertEquals(name, db.mosqueName())
                assertEquals(zone, db.mosqueZone())
                db.readableDatabase.rawQuery("SELECT key, value FROM settings", null).use { c ->
                    val settings = mutableMapOf<String, String>()
                    while (c.moveToNext()) settings[c.getString(0)] = c.getString(1)
                    assertEquals(mapOf("custom_setting" to "keep", "source_sha256" to "a".repeat(64),
                        "source_kind" to "pdf", "source_layout" to "mosque_a_annual_v1",
                        "mosque_name" to name, "mosque_zone" to zone.id), settings)
                }
            }
        }
    }

    private fun annualPdf(pages: List<String>): ByteArray {
        // Generate all 14 pages in memory. Never bundle an actual mosque PDF.
        PDFBoxResourceLoader.init(context)
        val bytes = ByteArrayOutputStream()
        PDDocument().use { pdf ->
            for (text in pages) {
                val page = PDPage()
                pdf.addPage(page)
                PDPageContentStream(pdf, page).use { stream ->
                    stream.beginText()
                    stream.setFont(PDType1Font.HELVETICA, 7f)
                    stream.newLineAtOffset(20f, 750f)
                    stream.setLeading(13f)
                    for (line in text.lines()) {
                        stream.showText(line)
                        stream.newLine()
                    }
                    stream.endText()
                }
            }
            pdf.save(bytes)
        }
        return bytes.toByteArray()
    }

    private fun parseAnnual(data: ByteArray) =
        PdfTimetableParser.parse(PdfTextExtractor.extract(context, data), TextTableParser.sha256(data))

    @Test fun secondAnnualLayoutKeepsBothPrimaryYearsAndIsolatesMissingJamaatOnWidgets() {
        val calendars = PublishedPdfLayoutsTest()
        val first = PdfTimetableParser.parse(calendars.aAnnual(2026), "a".repeat(64))
        val next = PdfTimetableParser.parse(calendars.aAnnual(2027), "b".repeat(64))
        val data = annualPdf(calendars.bMarchConflict())
        val second = parseAnnual(data)
        withDb { db ->
            db.approve(first, name, zone)
            db.approve(next, name, zone, db.saved().review(next, name, zone), addOnly = true)
            val blank = SavedTimetable(null, null, emptyMap())
            db.approve(second, "Away", zone, blank.review(second, "Away", zone), addMasjid = true)
        }
        withDb { db ->
            val state = requireNotNull(db.selection())
            assertEquals(state.primary, state.active)
            val home = requireNotNull(db.load())
            assertEquals(first.rows + next.rows, home.rows)
            assertEquals(first.sources + next.sources, home.sources)
            assertNull(PublishedPdfLayouts.sourceNotice(home))
            val away = state.all.single { it.name == "Away" }
            db.select(away)
            val saved = requireNotNull(db.load())
            assertEquals(second.rows, saved.rows)
            assertEquals(second.sources, saved.sources)
            assertEquals(TextTableParser.sha256(data), saved.sourceHash)
            assertNotNull(PublishedPdfLayouts.sourceNotice(saved))
            val now = Instant.parse("2027-03-28T11:00:00Z")
            val snapshot = WidgetSnapshot.create(saved, away.name, zone, now, true)
            assertEquals("13:20", snapshot.rows[1].beginning)
            assertEquals("—", snapshot.rows[1].jamaat)
            assertEquals("Asr", snapshot.jamaatDisplay?.name)
            assertEquals("—", snapshot.rows[3].jamaat)
            assertEquals("05:00", snapshot.fasting?.suhoor)
            assertEquals("18:17", snapshot.fasting?.iftar)
            assertEquals(true, snapshot.fasting?.usesMaghrib)
            val pinned = requireNotNull(db.approved(state.primary.id)).table
            assertEquals("13:45", WidgetSnapshot.create(pinned, name, zone, now, true).rows[1].jamaat)
            db.select(state.primary)
            assertEquals(home.rows, db.load()?.rows)
        }
    }

    @Test fun migratedMosqueAAcceptsNextAnnualPdfThroughAndroidExtractor() {
        makeV1(false)
        val data = annualPdf(PublishedPdfLayoutsTest().aAnnual(2027))
        val incoming = parseAnnual(data)
        assertEquals(365, incoming.rows.size)
        assertEquals(january, incoming.start)
        assertEquals("mosque_a_annual_v1", incoming.layout)
        withDb { db ->
            val plan = db.saved().review(incoming, name, zone)
            assertTrue(plan.canAddYear)
            assertEquals(setOf(2026), plan.kept)
            db.approve(incoming, name, zone, plan, addOnly = true)
        }
        withDb { db ->
            val both = requireNotNull(db.load())
            assertEquals(367, both.rows.size)
            assertEquals(december.minusDays(1), both.start)
            assertEquals(december, both.rows[1].date)
            assertEquals(incoming.rows, both.rows.drop(2))
            assertEquals("a".repeat(64), both.sources.getValue(2026).sha256)
            assertEquals(TextTableParser.sha256(data), both.sources.getValue(2027).sha256)
        }
    }

    @Test fun sehriAndSuhoorShareOneSavedKeyAcrossYearsAndReopen() {
        val old = PdfTimetableParser.parse(listOf("Date | Sehri Ends | Fajr Begin\n2026-12-31 | 06:01 | 06:08"),
            "a".repeat(64))
        val next = PdfTimetableParser.parse(listOf("Date | Suhoor Ends | Fajr Begins\n2027-01-01 | 06:02 | 06:09"),
            "b".repeat(64))
        withDb { it.approve(old, name, zone) }
        withDb { db ->
            val plan = db.saved().review(next, name, zone)
            assertTrue(plan.canAddYear)
            db.approve(next, name, zone, plan, addOnly = true)
        }
        withDb { db ->
            val both = requireNotNull(db.load())
            assertEquals(old.sources + next.sources, both.sources)
            assertEquals(old.rows + next.rows, both.rows)
            assertEquals(listOf("06:01", "06:02"),
                both.rows.map { DashboardLogic.publishedFastingTimes(it).suhoorEnd.toString() })
            db.readableDatabase.rawQuery("SELECT COUNT(*) FROM published_times WHERE field='SEHRI_END'", null).use {
                assertTrue(it.moveToFirst())
                assertEquals(2, it.getInt(0))
            }
        }
    }

    @Test fun emptyV1StillUpgradesAndAcceptsFirstImport() {
        makeV1(true)
        withDb { db ->
            assertNull(db.load())
            assertEquals(3, db.readableDatabase.version)
            assertEquals(366, db.approve(year(2028, "a"), name, zone).rows.size)
        }
    }

    @Test fun retainedYearsDriveAllRolloverConsumersAndReplacementIsYearScoped() {
        val a = year(2026, "a")
        val b = year(2027, "b")
        withDb { db ->
            db.approve(a, name, zone)
            val review = db.saved().review(b, name, zone)
            assertEquals(setOf(2027), review.added)
            assertEquals(setOf(2026), review.kept)
            assertTrue(review.replaced.isEmpty() && review.removed.isEmpty())
            assertEquals(730, db.approve(b, name, zone, review).rows.size)
        }
        withDb { db ->
            val both = requireNotNull(db.load())
            assertEquals(a.rows + b.rows, both.rows)
            assertEquals(a.sources + b.sources, both.sources)
            val night = Instant.parse("2026-12-31T19:00:00Z")
            assertEquals(PrayerField.FAJR_BEGIN, PrayerEvents.next(both, zone, night, false)?.field)
            assertEquals(january, PrayerEvents.next(both, zone, night, true)?.at?.toLocalDate())
            assertEquals(december, PrayerEvents.previousJamaat(both, zone,
                Instant.parse("2027-01-01T00:00:00Z"))?.at?.toLocalDate())
            assertEquals(january, IslamicNight.forEvening(both, december, zone)?.fajr?.toLocalDate())
            assertEquals(b.rows.first(), DashboardLogic.rowForDate(both, DashboardLogic.selectedDate(december, 1)))
            val browser = TimetableBrowserLogic.window(both, december.minusDays(1), TimetableBrowserLogic.Range.FIVE)
            assertEquals(5, browser.publishedCount)
            assertEquals(january, browser.days[2].date)
            assertEquals(730, TimetableBrowserLogic.window(both, january, TimetableBrowserLogic.Range.ALL).publishedCount)
            val snapshot = WidgetSnapshot.create(both, name, zone, night, true)
            assertEquals("Fri 1 Jan", snapshot.dailyDate)
            assertEquals("Fajr", snapshot.salahDisplay?.name)
            assertEquals("07:00", snapshot.jamaatDisplay?.time)
            assertEquals(january, snapshot.mosqueWidget?.jamaat?.date)
            assertNull(snapshot.coverage)
            val replacement = Timetable(b.rows.take(1), "c".repeat(64))
            val plan = db.saved().review(replacement, name, zone)
            assertEquals(setOf(2027), plan.replaced)
            assertEquals(setOf(2026), plan.kept)
            val latest = db.approve(replacement, name, zone, plan)
            assertEquals(a.rows + replacement.rows, latest.rows)
            assertEquals(a.sources + replacement.sources, latest.sources)
            assertThrows(IllegalStateException::class.java) { db.approve(replacement, name, zone, plan) }
            assertEquals(latest.rows, db.load()?.rows)
        }
    }

    @Test fun mismatchesNeedSeparateConsentAndCancellationIsReadOnly() {
        withDb { db ->
            val first = year(2026, "a")
            db.approve(first, name, zone)
            val next = year(2027, "b")
            val saved = db.saved()
            for ((candidate, mosque, timezone) in listOf(Triple(next, "Other", zone),
                Triple(next, name, ZoneId.of("Asia/Dubai")), Triple(year(2027, "b", "other"), name, zone))) {
                val plan = saved.review(candidate, mosque, timezone)
                assertTrue(plan.replaceAll)
                assertEquals(setOf(2026), plan.removed)
                assertTrue(plan.kept.isEmpty())
                assertThrows(IllegalStateException::class.java) { db.approve(candidate, mosque, timezone, plan) }
                assertEquals(saved, db.saved())
                assertEquals(first.rows, db.load()?.rows)
            }
            val result = db.approve(next, "Other", zone, saved.review(next, "Other", zone), removalConfirmed = true)
            assertEquals(next.rows, result.rows)
            assertEquals(next.sources, result.sources)
            assertEquals("Other", db.mosqueName())
            db.erase()
            assertTrue(db.saved().sources.isEmpty())
        }
    }

    @Test fun addOnlyNeverAcceptsReplacementEvenWithRemovalConsent() {
        withDb { db ->
            val original = year(2026, "a")
            db.approve(original, name, zone)
            val saved = db.saved()
            val future = year(2027, "b")
            for ((candidate, mosque, timezone) in listOf(Triple(year(2026, "c"), name, zone),
                Triple(future, "Other", zone), Triple(future, name, ZoneId.of("Asia/Dubai")),
                Triple(year(2027, "d", "other"), name, zone))) {
                val review = saved.review(candidate, mosque, timezone)
                assertFalse(review.canAddYear)
                assertThrows(IllegalStateException::class.java) {
                    db.approve(candidate, mosque, timezone, review, removalConfirmed = true, addOnly = true)
                }
                assertEquals(saved, db.saved())
                assertEquals(original.rows, db.load()?.rows)
            }
            val stale = saved.review(future, name, zone)
            db.approve(future, name, zone, stale, addOnly = true)
            assertThrows(IllegalStateException::class.java) { db.approve(future, name, zone, stale, addOnly = true) }
            assertEquals(original.rows + future.rows, db.load()?.rows)
        }
    }

    @Test fun insertionFailureAfterDeletionRollsBackRowsAndProvenance() {
        withDb { db ->
            val first = year(2026, "a")
            db.approve(first, name, zone)
            val replacement = year(2026, "c")
            val plan = db.saved().review(replacement, name, zone)
            db.writableDatabase.execSQL("""CREATE TRIGGER reject_day BEFORE INSERT ON published_times
                WHEN NEW.date='2026-01-02' BEGIN SELECT RAISE(ABORT, 'synthetic insert failure'); END""")
            assertThrows(android.database.SQLException::class.java) {
                db.approve(replacement, name, zone, plan)
            }
            assertEquals(first.rows, db.load()?.rows)
            assertEquals(first.sources, db.saved().sources)
        }
    }

    @Test fun importCandidatesRemainStrictlySingleYear() {
        assertThrows(IllegalArgumentException::class.java) {
            Timetable(listOf(DayRow(december, times), DayRow(january, times)), "test")
        }
        assertThrows(UnrecognisedTimetable::class.java) {
            PdfTimetableParser.parse(listOf("Date | Fajr Begin\n2026-12-31 | 06:00\n2027-01-01 | 06:00"), "a".repeat(64))
        }
    }

    @Test fun schemaTwoMigrationKeepsBothYearsAndOverlappingMasjidsIsolated() {
        makeV1(false)
        val old = context.openOrCreateDatabase(file, Context.MODE_PRIVATE, null)
        try {
            old.execSQL("""CREATE TABLE year_sources (year INTEGER PRIMARY KEY NOT NULL,
                source_sha256 TEXT NOT NULL, source_kind TEXT NOT NULL, source_layout TEXT NOT NULL)""")
            old.execSQL("INSERT INTO published_times VALUES ('2027-01-01','SEHRI_END',365),('2027-01-01','FAJR_BEGIN',370)")
            for (y in 2026..2027) old.execSQL("INSERT INTO year_sources VALUES(?,?,?,?)",
                arrayOf(y, (if (y == 2026) "a" else "b").repeat(64), "pdf", "mosque_a_annual_v1"))
            old.version = 2
        } finally { old.close() }

        val second = Timetable(listOf(DayRow(january, mapOf(PrayerField.FAJR_BEGIN to LocalTime.of(5, 12)))),
            "c".repeat(64))
        val away = ZoneId.of("Asia/Dubai")
        val blank = SavedTimetable(null, null, emptyMap())
        withDb { db ->
            val home = checkNotNull(db.approved())
            assertEquals(3, db.readableDatabase.version)
            assertEquals(home.masjid, home.selection.primary)
            assertEquals(listOf(2026, 2027), home.table.sources.keys.toList())
            assertEquals("a".repeat(64), home.table.sources.getValue(2026).sha256)
            assertEquals("b".repeat(64), home.table.sources.getValue(2027).sha256)
            assertEquals(LocalTime.of(6, 5), home.table.rows.last().times[PrayerField.SEHRI_END])
            assertEquals(LocalTime.of(6, 10), home.table.rows.last().times[PrayerField.FAJR_BEGIN])
            val stale = db.saved().review(year(2028, "e", "mosque_a_annual_v1"), name, zone)
            db.approve(second, "Away", away, blank.review(second, "Away", away), addMasjid = true)
            assertEquals(home.masjid, db.selection()?.active)
            assertThrows(IllegalStateException::class.java) {
                db.approve(second, "away", away, blank.review(second, "away", away), addMasjid = true)
            }
            assertThrows(IllegalStateException::class.java) { db.erase(home.masjid.saved()) }
            val other = checkNotNull(db.selection()).all.single { it.name == "Away" }
            db.select(other)
            assertThrows(IllegalStateException::class.java) {
                db.approve(year(2028, "e", "mosque_a_annual_v1"), name, zone, stale, addOnly = true)
            }
            assertEquals(second.rows, db.load()?.rows)
            assertEquals(home.table.rows, db.approved(home.masjid.id)?.table?.rows)
            assertEquals(january to zone, db.approvedEndAndZone())
        }
        withDb { db ->
            val state = checkNotNull(db.selection())
            val home = checkNotNull(db.approved(state.primary.id))
            assertEquals("Away", db.mosqueName())
            assertEquals(away, db.mosqueZone())
            val replacement = year(2027, "d")
            db.approve(replacement, "Away", away, db.saved().review(replacement, "Away", away))
            assertEquals(replacement.rows, db.load()?.rows)
            assertEquals(home.table.rows, db.approved(home.masjid.id)?.table?.rows)
            assertEquals(home.table.sources, db.approved(home.masjid.id)?.table?.sources)
            assertThrows(IllegalStateException::class.java) { db.remove(state.primary) }
            assertThrows(IllegalStateException::class.java) { db.remove(state.active) }
            db.remove(checkNotNull(db.selection()).active)
            assertEquals(home.masjid, db.selection()?.active)
            assertNull(db.approved(state.active.id))
            db.approve(second, "Away", away, blank.review(second, "Away", away), addMasjid = true)
            assertNull(db.approved(state.active.id))
            assertEquals(home.table.rows, db.load()?.rows)
        }
    }

    @Test fun failedMigrationLeavesOriginalSchemaAndRowsAvailableForRecovery() {
        makeV1(false)
        val old = context.openOrCreateDatabase(file, Context.MODE_PRIVATE, null)
        try { old.execSQL("DELETE FROM settings WHERE key='mosque_zone'") } finally { old.close() }
        assertThrows(android.database.SQLException::class.java) { withDb { it.load() } }
        val unchanged = context.openOrCreateDatabase(file, Context.MODE_PRIVATE, null)
        try {
            assertEquals(1, unchanged.version)
            unchanged.rawQuery("SELECT SUM(minute) FROM published_times", null).use {
                assertTrue(it.moveToFirst())
                assertEquals(1508, it.getInt(0))
            }
            unchanged.execSQL("INSERT INTO settings VALUES('mosque_zone','Europe/London')")
        } finally { unchanged.close() }
        withDb { assertEquals(2, it.load()?.rows?.size) }
    }
}

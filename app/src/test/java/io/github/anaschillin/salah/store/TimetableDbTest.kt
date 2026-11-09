package io.github.anaschillin.salah.store

import io.github.anaschillin.salah.core.DayRow
import io.github.anaschillin.salah.core.PrayerField
import io.github.anaschillin.salah.core.Timetable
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

/**
 * On-device SQL storage semantics tested on JVM with Android framework emulation.
 * Does not claim actual APK upgrade; that needs a side-by-side device test.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class TimetableDbTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val databaseName = "salah_offline.db"

    // Android API 28 SQLiteOpenHelper has close(), but is not AutoCloseable
    // under Robolectric's SDK classloader: Kotlin's .use() casts and crashes.
    private inline fun <T> withDb(block: (TimetableDb) -> T): T {
        val db = TimetableDb(context)
        return try { block(db) } finally { db.close() }
    }

    @Before fun cleanStart() { context.deleteDatabase(databaseName) }
    @After fun cleanFinish() { context.deleteDatabase(databaseName) }

    @Test fun approvedPdfSurvivesDatabaseCloseAndReopen() {
        val day = LocalDate.of(2026, 11, 8)
        val hash = "c".repeat(64)
        val candidate = Timetable(listOf(DayRow(day, mapOf(
            PrayerField.FAJR_BEGIN to LocalTime.of(5, 17),
            PrayerField.FAJR_JAMAAT to LocalTime.of(6, 40),
            PrayerField.MAGHRIB_BEGIN to LocalTime.of(16, 24),
            PrayerField.MAGHRIB_JAMAAT to LocalTime.of(16, 27),
        ))), hash, "pdf", "mosque_a_annual_v1")

        withDb { db ->
            db.approve(candidate, "Nuneaton Muslim Society", ZoneId.of("Europe/London"))
        }
        withDb { reopened ->
            assertEquals("Nuneaton Muslim Society", reopened.mosqueName())
            assertEquals(ZoneId.of("Europe/London"), reopened.mosqueZone())
            val actual = reopened.load()
            assertNotNull(actual)
            assertEquals(hash, actual!!.sourceHash)
            assertEquals(candidate.layout, actual.layout)
            assertEquals(candidate.rows, actual.rows)
        }
    }

    @Test fun closingAndOpeningDoesNotAlterDataAndExplicitDeleteRemovesIt() {
        val candidate = Timetable(
            listOf(DayRow(LocalDate.of(2026, 11, 8), mapOf(
                PrayerField.ISHA_BEGIN to LocalTime.of(18, 21),
            ))), "a".repeat(64))
        withDb { it.approve(candidate, "My Mosque", ZoneId.of("Europe/London")) }
        withDb { assertEquals(candidate.rows, it.load()?.rows) }
        withDb { it.erase() }
        withDb {
            assertNull(it.load())
            assertNull(it.mosqueName())
            assertNull(it.mosqueZone())
        }
    }
}

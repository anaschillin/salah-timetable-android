package io.github.anaschillin.salah.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.LinearLayout
import com.google.android.material.shape.MaterialShapeDrawable
import io.github.anaschillin.salah.core.DayRow
import io.github.anaschillin.salah.core.PrayerField
import io.github.anaschillin.salah.core.Timetable
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Native measured Views with synthetic published times, never the user's data. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-night-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TodayVisualTest {
    private val date = LocalDate.of(2026, 12, 25)
    private val zone = ZoneId.of("Europe/London")
    private val times = mapOf(
        PrayerField.FAJR_BEGIN to LocalTime.of(6, 9), PrayerField.FAJR_JAMAAT to LocalTime.of(7, 0),
        PrayerField.SUNRISE to LocalTime.of(8, 16), PrayerField.DHUHR_BEGIN to LocalTime.of(12, 11),
        PrayerField.JUMUAH_JAMAAT to LocalTime.of(12, 45), PrayerField.DHUHR_JAMAAT to LocalTime.of(13, 0),
        PrayerField.ASR_BEGIN to LocalTime.of(14, 11), PrayerField.ASR_JAMAAT to LocalTime.of(15, 0),
        PrayerField.MAGHRIB_BEGIN to LocalTime.of(15, 57), PrayerField.MAGHRIB_JAMAAT to LocalTime.of(16, 0),
        PrayerField.ISHA_BEGIN to LocalTime.of(18, 4), PrayerField.ISHA_JAMAAT to LocalTime.of(18, 15))
    private val timetable = Timetable(listOf(DayRow(date, times), DayRow(date.plusDays(1), times)), "fictional")
    private fun descendants(view: View): List<View> =
        listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) }
            else emptyList()

    private fun scenario(name: String, widthDp: Int, theme: String, use24: Boolean,
                         mode: String = "STANDARD", focus: String = "BOTH", timeline: Boolean = true,
                         now: Instant = Instant.parse("2026-12-25T14:55:00Z"),
                         fixture: Timetable = timetable, offset: Int = 0,
                         verify: (View) -> Unit = {}) {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences(OfflineDashboard.PREFS, 0)
        prefs.edit().clear().putString(SalahPalette.APPEARANCE_KEY, theme).putString("mode", mode)
            .putString("prayer_timeline_focus", focus).putBoolean("show_prayer_timeline", timeline)
            .putBoolean("use_24h", use24).putBoolean("show_islamic_night", false).commit()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val root = OfflineDashboard(activity, fixture, "My Mosque", zone, initialOffset = offset, nowProvider = { now }).view()
            val w = (widthDp * activity.resources.displayMetrics.density).toInt()
            root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            root.layout(0, 0, w, root.measuredHeight)
            val all = descendants(root)
            val labels = all.filterIsInstance<TextView>()
            assertEquals(offset == 0, labels.any { it.text.toString() == "NEXT SALAH" })
            assertEquals(offset == 0, labels.any { it.text.toString() == "NEXT JAMAAT" })
            val railCount = if (!timeline) 0 else if (focus == "BOTH") 2 else 1
            assertEquals(railCount, all.filterIsInstance<PrayerDayRail>().size)
            for (label in labels.filter { it.text.toString().matches(Regex("(?is).*\\d{1,2}:\\d{2}.*")) }) {
                assertTrue("$name: time has positive width: ${label.text}", label.width > 0)
                val layout = requireNotNull(label.layout)
                assertTrue("$name: complete time text: ${label.text}", layout.getLineEnd(layout.lineCount - 1) >= label.text.length)
                for (line in 0 until layout.lineCount) {
                    assertEquals("$name: no ellipsis in a time", 0, layout.getEllipsisCount(line))
                    assertTrue("$name: time line fits: ${label.text}", layout.getLineWidth(line) <= layout.width + 2f)
                }
            }
            verify(root)
            val bitmap = Bitmap.createBitmap(w, root.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(SalahPalette.background(activity))
            root.draw(canvas)
            val dir = File(System.getProperty("widgetPreviewDir", "build/widget-previews")).apply { mkdirs() }
            File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        } finally {
            controller.pause().stop().destroy()
            prefs.edit().clear().commit()
        }
    }

    private fun prayerCells(root: View) = descendants(root).filterIsInstance<TextView>()
        .filter { it.contentDescription?.toString()?.matches(Regex(".* (Beginning|Jamaat), .*")) == true }
    private fun prayerGroup(cell: TextView) = (cell.parent.parent as LinearLayout)

    private fun assertPrimaryRow(root: View, prayer: String?, expectedNext: Set<String>) {
        val cells = prayerCells(root)
        assertEquals("five exact Beginning/Jamaat pairs", 10, cells.size)
        val groups = cells.map(::prayerGroup).distinct()
        assertEquals(5, groups.size)
        val selected = groups.filter { it.isSelected }
        assertEquals(if (prayer == null) 0 else 1, selected.size)
        assertEquals("independent next events remain accessible", expectedNext,
            cells.filter { it.contentDescription.endsWith(", next published event") }
                .map { it.contentDescription.toString().substringBefore(",") }.toSet())
        for (cell in cells) {
            assertEquals("show the published time only, without a redundant Next label",
                cell.contentDescription.toString().substringAfter(", ").substringBefore(", "),
                cell.text.toString())
        }
        assertTrue("no separate time pills", cells.all { it.background == null })
        assertEquals("highlight must not increase the main prayer line height",
            1, groups.map { it.getChildAt(0).height }.distinct().size)
        for (group in groups) {
            val table = group.parent as LinearLayout
            val main = group.getChildAt(0) as LinearLayout
            assertEquals(table.width - table.paddingLeft - table.paddingRight, group.width)
            assertEquals(group.width - group.paddingLeft - group.paddingRight, main.width)
            assertEquals(3, main.childCount)
            assertTrue("row padding contains all three columns", (0 until main.childCount).all {
                val child = main.getChildAt(it)
                child.left >= 0 && child.right <= main.width
            })
            if (group.isSelected) {
                val bg = group.background as MaterialShapeDrawable
                assertEquals(SalahPalette.selectedSurface(group.context), bg.fillColor?.defaultColor)
                assertEquals(prayer, (main.getChildAt(0) as TextView).text.toString())
                assertEquals(SalahPalette.selectedInk(group.context), (main.getChildAt(0) as TextView).currentTextColor)
            } else assertNull(group.background)
        }
    }

    @Test fun phoneMidnightTodayShowsIndependentNextEventsAndFriday() =
        scenario("today-midnight-phone", 328, "midnight", true) { root ->
            val views = descendants(root)
            val texts = views.filterIsInstance<TextView>().map { it.text.toString() }
            assertTrue(texts.contains("15:57"))
            assertTrue(texts.contains("15:00"))
            assertTrue(texts.contains("Jumu'ah"))
            assertTrue(texts.contains("Sunrise · 08:16"))
            assertTrue(texts.indexOf("Fajr") < texts.indexOf("Sunrise · 08:16"))
            assertTrue(texts.indexOf("Sunrise · 08:16") < texts.indexOf("Jumu'ah"))
            assertTrue(views.filterIsInstance<PrayerDayRail>().any { it.contentDescription.contains("Asr 15:00, next published event") })
            assertPrimaryRow(root, "Asr", setOf("Maghrib Beginning", "Asr Jamaat"))
            val maghribBeginning = prayerCells(root).first { it.contentDescription.startsWith("Maghrib Beginning,") }
            assertEquals(SalahPalette.primary(root.context), maghribBeginning.currentTextColor)
            val asrBeginning = prayerCells(root).first { it.contentDescription.startsWith("Asr Beginning,") }
            assertEquals(SalahPalette.muted(root.context), asrBeginning.currentTextColor)
        }

    @Test fun seasonalAndDetailedViewsUseTheSameApprovedRows() {
        val fastingDay = LocalDate.of(2026, 2, 25)
        val values = times + mapOf(PrayerField.SEHRI_END to LocalTime.of(5, 51),
            PrayerField.IFTAR to LocalTime.of(16, 2))
        val source = Timetable(listOf(DayRow(fastingDay, values)), "ab".repeat(32))
        scenario("today-ramadan", 328, "midnight", true, mode = "DETAILED",
            fixture = source, now = Instant.parse("2026-02-25T13:20:00Z")) { root ->
            assertPrimaryRow(root, "Asr", setOf("Asr Beginning", "Asr Jamaat"))
            val items = descendants(root).filterIsInstance<TextView>().map { it.text.toString() }
            assertTrue(items.containsAll(listOf("Suhoor ends", "05:51", "Iftar", "16:02")))
            assertTrue(items.indexOf("NEXT JAMAAT") < items.indexOf("Suhoor ends"))
            assertTrue(items.indexOf("Iftar") < items.indexOf("Fajr"))
            assertTrue(items.indexOf("Isha") < items.indexOf("Prayer day"))
        }
        scenario("today-source", 328, "ivory", false, mode = "DETAILED") { root ->
            assertPrimaryRow(root, "Asr", setOf("Maghrib Beginning", "Asr Jamaat"))
            val items = descendants(root).filterIsInstance<TextView>().map { it.text.toString() }
            assertTrue(items.none { "SHA-256" in it || "generic-text-table" in it || it == "Iftar" })
            assertTrue(items.any { it.startsWith("Suhoor ends") })
            assertTrue(items.any { "moonsighting" in it })
            assertTrue(items.any { "Maghrib begins at sunset" in it })
        }
    }

    @Test fun coincidentDotsKeepAllFiveLabelsClearAndPublishedTimesAccessible() {
        val clustered = times.mapValues { LocalTime.NOON }
        val fixture = Timetable(listOf(DayRow(date, clustered)), "overlap")
        scenario("today-clustered", 288, "emerald", true, fixture = fixture) { root ->
            for (rail in descendants(root).filterIsInstance<PrayerDayRail>()) {
                assertEquals(listOf("F", "D", "A", "M", "I"), rail.labels.map { it.initial })
                assertEquals(5, rail.labels.map { it.row }.distinct().size)
                assertEquals(1, rail.labels.map { it.center }.distinct().size)
                assertTrue("Jumu'ah 12:00" in rail.contentDescription)
                assertTrue("Isha 12:00" in rail.contentDescription)
            }
        }
    }

    @Test fun ramadanWithoutIftarUsesOnlyPublishedMaghribBeginning() {
        val fastingDay = LocalDate.of(2026, 2, 25)
        scenario("today-ramadan-fallback", 328, "ivory", false,
            fixture = Timetable(listOf(DayRow(fastingDay, times)), "fallback"),
            now = Instant.parse("2026-02-25T13:20:00Z")) { root ->
            val items = descendants(root)
            assertTrue(items.any { it.contentDescription?.toString()?.equals("Iftar (Maghrib begins), 3:57 pm", true) == true })
            assertTrue(items.any { it.contentDescription == "Suhoor ends, not published" })
        }
    }

    @Test fun matchingNextEventsHighlightFullAsrRow() =
        scenario("today-midnight-whole-asr", 328, "midnight", true,
            now = Instant.parse("2026-12-25T13:00:00Z")) { root ->
            assertPrimaryRow(root, "Asr", setOf("Asr Beginning", "Asr Jamaat"))
        }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h800dp-notnight-xhdpi")
    fun selectedFajrIncludesSunriseInSameSurface() =
        scenario("today-ivory-whole-fajr", 328, "ivory", false,
            now = Instant.parse("2026-12-25T05:00:00Z")) { root ->
            assertPrimaryRow(root, "Fajr", setOf("Fajr Beginning", "Fajr Jamaat"))
            val group = prayerGroup(prayerCells(root).first { it.contentDescription.startsWith("Fajr Beginning,") })
            val sunrise = descendants(group).filterIsInstance<TextView>().single { it.text.startsWith("Sunrise ·") }
            assertTrue(sunrise.text.toString().equals("Sunrise · 8:16 am", ignoreCase = true))
            assertTrue(sunrise.bottom <= group.height)
        }

    @Test fun nextBeginningFallbackWhenNoJamaatPublished() {
        val noJamaat = Timetable(timetable.rows.map { row ->
            row.copy(times = row.times.filterKeys { !it.congregation })
        }, "fixture-no-jamaat")
        scenario("today-emerald-whole-beginning-only", 328, "emerald", true,
            now = Instant.parse("2026-12-25T13:00:00Z"), fixture = noJamaat) { root ->
            assertPrimaryRow(root, "Asr", setOf("Asr Beginning"))
        }
    }

    @Test fun noLiveRowHighlightOnTomorrowSchedule() =
        scenario("today-midnight-tomorrow-no-highlight", 328, "midnight", true, offset = 1) { root ->
            assertPrimaryRow(root, null, emptySet())
        }

    @Test fun afterIshaDoesNotHighlightTodaysFajrForTomorrowsEvent() =
        scenario("today-midnight-after-isha-no-highlight", 328, "midnight", true,
            now = Instant.parse("2026-12-25T20:00:00Z")) { root ->
            assertPrimaryRow(root, null, emptySet())
        }

    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h800dp-notnight-xhdpi")
    fun narrowIvoryCompactTwelveHourAndTomorrowDate() =
        scenario("today-ivory-compact-rollover", 288, "ivory", false, "COMPACT", "JAMAAT",
            now = Instant.parse("2026-12-25T20:00:00Z")) { root ->
            val labels = descendants(root).filterIsInstance<TextView>().map { it.text.toString() }
            assertTrue(labels.contains("Fajr · Tomorrow"))
            assertTrue(labels.any { it.equals("7:00 am", ignoreCase = true) })
            assertFalse(labels.contains("DAILY PRAYER TIMES"))
            assertTrue(prayerCells(root).isEmpty())
        }

    @Test
    @Config(sdk = [34], qualifiers = "w720dp-h1000dp-night-xhdpi")
    fun expandedDetailedAmoledWithoutTimeline() =
        scenario("today-amoled-tablet", 688, "amoled", true, "DETAILED", timeline = false) { root ->
            val labels = descendants(root).filterIsInstance<TextView>().map { it.text.toString() }
            assertTrue(labels.contains("DAILY PRAYER TIMES"))
            assertTrue(labels.contains("Sunrise · 08:16"))
            assertPrimaryRow(root, "Asr", setOf("Maghrib Beginning", "Asr Jamaat"))
        }

    @Test fun manualFastingCountdownChangesAtPublishedInstantsWithoutChangingPrayerTargets() {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences(OfflineDashboard.PREFS, 0)
        prefs.edit().clear().putString(OfflineDashboard.FASTING_MODE, "ALWAYS").commit()
        val data = times + mapOf(PrayerField.SEHRI_END to LocalTime.of(6, 3), PrayerField.IFTAR to LocalTime.of(16, 2))
        val first = DayRow(date, data)
        val fixture = Timetable(listOf(first, DayRow(date.plusDays(1), data)), "synthetic")
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            var now = Instant.parse("2026-12-25T06:02:59Z")
            val dashboard = OfflineDashboard(controller.get(), fixture, "Sample Mosque", zone, nowProvider = { now })
            val root = dashboard.view()
            fun labels() = descendants(root).filterIsInstance<TextView>().map { it.text.toString() }
            assertTrue("Suhoor ends in 00:00:01" in labels())
            now = now.plusSeconds(1)
            dashboard.tick()
            assertTrue("Iftar in 09:59:00" in labels())
            now = Instant.parse("2026-12-25T16:02:00Z")
            dashboard.tick()
            assertTrue("Tomorrow · Suhoor ends in 14:01:00" in labels())
            descendants(root).filterIsInstance<TextView>().first { it.text == "Tomorrow" }.performClick()
            assertFalse(labels().any { " in " in it && ("Iftar" in it || "Suhoor" in it) })
            prefs.edit().putString(OfflineDashboard.FASTING_MODE, "OFF").commit()
            dashboard.view()
            assertFalse("View fasting timetable" in labels())
        } finally { controller.pause().stop().destroy(); prefs.edit().clear().commit() }
    }
}

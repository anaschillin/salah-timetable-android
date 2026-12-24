# Native offline dashboard

This app includes an Android-native presentation layer on top of the same locally approved PDF source. It is **not** a WebView copy of the Home Assistant card and does not load Home Assistant or web content. Source dates and prayer times always come from the local SQLite `TimetableDb` and its approved `DayRow` entries.

## Layout and behaviours

- **Standard (default):** mosque heading, on-device clock, Yesterday/Today/Tomorrow tabs, independent live next Salah beginning, next Jamaat and previous Jamaat panels, and a five-prayer Begin/Jamaat timetable. Panels are stacked on phone-width screens and pair the upcoming panels at widths >=620dp, with previous Jamaat on its own row.
- **Compact:** one combined three-panel summary card; today's timetable is collapsible. Yesterday and Tomorrow always show the daily timetable if source data exists.
- **Detailed:** Standard plus Sehri, PDF layout/source fingerprint, timezone, and provenance details. **Sunrise is shown in a muted sub-row directly below Fajr**, aligned with the Beginning column, rather than as a footer or extra prayer. No Jamaat is shown for Sunrise.
- **Display options:** Compact/Standard/Detailed, independent next Salah, next Jamaat and previous Jamaat toggles, a calculated Hijri-date toggle, and 24-hour/12-hour time format. Stored only in private SharedPreferences. Enabled panels fill the available width rather than leaving blank columns.
- **Day tabs:** when viewing Yesterday or Tomorrow, hide the live hero cards; show that day's *published* values. The selected tab never changes the live countdown inputs.
- **Missing data:** show an em dash for an absent published time, or an explicit error when a date is absent. Never guess or derive Salah/Jamaat times.
- **Midnight:** the activity's lifecycle-bound 1-second ticker re-renders as the mosque's local civil date changes. No extra system service or permission is needed.

## Important provenance choices

- **Jumu'ah:** on Fridays, the midday row and live summary are labelled **Jumu'ah** rather than Dhuhr, including yesterday/tomorrow and the full-year browser. The published Dhuhr beginning time and Friday Jumu'ah Jamaat remain unmodified; other weekdays remain labelled Dhuhr. When a separate Jumu'ah value exists it takes precedence. Otherwise retain the explicit published midday Jamaat field (shown as Midday Jamaat in the live panel), never estimate a congregation time. The publication's combined Dhuhr/Jumu'ah column is not treated as an additional Jamaat. Sunrise is a contextual event beneath Fajr in Detailed mode, never a congregational prayer. Standard and Compact retain their existing sunrise footer.
- **Iftar:** in the currently inspected Nuneaton calendar, `Maghrib (Iftaar)` labels a published Jamaat column that can differ from sunset/Maghrib beginning (for example, 8 Nov 2026, 16:27 versus 16:24). The dashboard therefore does **not** display the existing core `IFTAR` field as if it were sunset. It displays Maghrib beginning and Maghrib Jamaat as separate values; the detailed mode explains the source wording. Correcting the internal Iftar alias is a separate source-adapter task.
- **Hijri date:** the optional date shown in this preview comes from Android/JDK's calculated Hijrah calendar, **not** from the printed Hijri column on the PDF and not from a local moonsighting authority. It is clearly marked calculated.
- **No background images** in this first dashboard increment, so no third-party image downloads or embedded external assets are needed. Backgrounds, monthly calendar, kiosk mode, full review and multiple mosques are separate milestones.

## Tests and release gates

`DashboardLogicTest` covers next/previous boundaries, tab selection, Friday Jumu'ah, absent times, 12/24-hour formatting and intervals. `PublishedPdfLayoutsTest` from the parser branch continues to run. GitHub Actions runs `:app:testDebugUnitTest` and `:app:assembleDebug` and enforces the no-permissions manifest check.

This is a debug test build. Complete real-device visual/responsiveness testing at narrow/wide DP sizes before merging. The source parser is not yet production-qualified; no public release is authorized.


## Home Assistant-aligned card placement (0.2.4)

The summary uses **one parent shell** instead of separate oversized cards. The
responsive policy uses the **measured available dashboard width** (including
multi-window resizing), not a hard-coded device category:

- **Three panels, >=620dp:** two upcoming panels share the first row and previous Jamaat fills the next row.
- **Two panels, >=620dp:** equal-width paired summaries in one card, separated
  by a thin vertical rule; published times stay with their respective event.
- **Two panels, narrower:** stacked summaries in the same card with one
  thin horizontal divider; at >=340dp published Beginning/Jamaat times use a
  right-hand vertical column to avoid excess card height.
- **One panel enabled:** it takes the full summary width and receives enlarged
  event/countdown typography, with the times on the right where space permits.
- **Compact:** one shared summary card; timetable remains collapsible. No
  accidental tall empty view is used as a divider.
- **No panels enabled:** summary shell omitted entirely.
- **Small widths <340dp:** published times stack below countdown to avoid
  clipping. No fixed-width columns or remote assets.

Android 15+ status bar insets are applied to the content scroll view, avoiding
the previously clipped mosque name on edge-to-edge devices. All layout and
time-zone choices remain local and unchanged from previous versions.
`DashboardLogicTest` covers placement decisions at widths around both
breakpoints, in all modes and with each card toggle.


## Detailed-mode Fajr sunrise placement (0.2.5)

The published sunrise value is displayed on its own subdued line directly
beneath the Fajr times, before the Dhuhr separator. It aligns with the
Beginning-time column and has no Jamaat cell. The old standalone Sunrise
footer is suppressed **only in Detailed mode** to prevent duplication; the
Standard and Compact modes retain their previous footer display. If a
published sunrise time is missing, the sub-row displays `—` rather than
estimating it. This changes presentation only; the underlying PDF parser,
prayer data and countdown calculations are unchanged.


## Full timetable browser and date lookup (0.2.6)

The top-level **Dashboard | Timetable** tabs separate the live summary from
long-range lookup. The new Timetable screen opens the *already-approved*
private SQLite rows; it never rereads the PDF or fetches online information.

- **Jump to date:** Android calendar picker, restricted to the approved source
  coverage, with missing dates shown explicitly.
- **Jump to month:** jump to any month covered by the imported source.
- **Display period:** Next 5, 10, 14, 30 or 60 days; a custom 1–366 day
  period; or **Entire imported timetable**. For day windows, the selected
  starting date is included. Windows are capped at the final published source
  date; the next year is never silently predicted.
- **Entire imported timetable:** show all calendar days between source start
  and end, grouped by month. The browser uses a native recycled `ListView`
  so a 365/366-day source does not inflate hundreds of cards at once.
- **Published columns:** Fajr, Dhuhr/Jumu'ah, Asr, Maghrib and Isha
  Beginning/Jamaat, with Sunrise and Sehri Ends below Fajr where provided.
  Missing data stays a dash; unknown dates show an explicit message.
- **Preferences:** selected period and custom day count are stored in private
  SharedPreferences; the imported prayer dates stay in the existing database.
  Erasing the approved timetable also clears browser preferences.

The time format follows the existing Dashboard preference. No new app
permissions, cloud dependencies, URL importers or external storage APIs.
`TimetableBrowserLogicTest` verifies inclusive windows, month/year limits,
365-day viewing, leap days, missing dates and custom-range bounds.

**Device test required:** long-range scrolling, month/date lookup and
existing Preview APK update preserving saved data before merging.

## Material 3 visual theme (0.2.11 preview)

Both activities use native Material 3 components. The default **Classic dark**
appearance intentionally restores the previous dashboard palette (deep navy
background, emerald highlights and subdued prayer panels), regardless of
system light/dark mode. Display options offers an opt-in **Material You**
appearance, which follows the device's DayNight theme and adopts wallpaper
colours where Android supports dynamic colour. Appearance persists in private
SharedPreferences and applies to both dashboard and timetable browser.

- Material buttons and a segmented Yesterday/Today/Tomorrow control retain
  their previous actions and tab offsets.
- Display options use Material radio controls, switches and a Material dialog.
- PDF review uses outlined Material input fields; the browser keeps its
  recycled year-long list and existing range/date selectors.
- No internet or user-granted permission, WebView, remotely loaded assets or data migration. Material's AndroidX dependency contributes only its package-local signature receiver permission, checked by CI.
  The existing app ID and pinned Preview signing certificate are unchanged.

The installed Preview is version `0.2.11-poc-preview` (versionCode 15).
Test light/dark appearance, large fonts, split-screen widths, date browsing,
PDF review, and an in-place upgrade preserving the SQLite timetable and
SharedPreferences. Android UI/device verification is still required.

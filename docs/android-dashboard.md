# Native offline dashboard (0.2.0 preview)

This branch adds an Android-native presentation layer on top of the same locally approved PDF source. It is **not** a WebView copy of the Home Assistant card and does not load Home Assistant or web content. Source dates and prayer times always come from the local SQLite `TimetableDb` and its approved `DayRow` entries.

## Layout and behaviours

- **Standard (default):** mosque heading, on-device clock, Yesterday/Today/Tomorrow tabs, live next beginning and previous Jamaat panels, and a five-prayer Begin/Jamaat timetable. Panels are stacked on phone-width screens and share a row on widths >=600dp.
- **Compact:** one combined Next/Previous summary card; today's timetable is collapsible. Yesterday and Tomorrow always show the daily timetable if source data exists.
- **Detailed:** Standard plus Sehri, PDF layout/source fingerprint, timezone, and provenance details. Sunrise is shown separately from the five prayers.
- **Display options:** Compact/Standard/Detailed, independent Next/Previous toggles, a calculated Hijri-date toggle, and 24-hour/12-hour time format. Stored only in private SharedPreferences. If one live panel is hidden, the other fills the available width rather than leaving a blank column.
- **Day tabs:** when viewing Yesterday or Tomorrow, hide the live hero cards; show that day's *published* values. The selected tab never changes the live countdown inputs.
- **Missing data:** show an em dash for an absent published time, or an explicit error when a date is absent. Never guess or derive Salah/Jamaat times.
- **Midnight:** the activity's lifecycle-bound 1-second ticker re-renders as the mosque's local civil date changes. No extra system service or permission is needed.

## Important provenance choices

- **Jumu'ah:** on Fridays, the publication's combined Dhuhr/Jumu'ah column appears under Jumu'ah, not as an additional Dhuhr Jamaat. Sunrise is shown as a contextual event, not a congregational prayer.
- **Iftar:** in the currently inspected Nuneaton calendar, `Maghrib (Iftaar)` labels a published Jamaat column that can differ from sunset/Maghrib beginning (for example, 8 Nov 2026, 16:27 versus 16:24). The dashboard therefore does **not** display the existing core `IFTAR` field as if it were sunset. It displays Maghrib beginning and Maghrib Jamaat as separate values; the detailed mode explains the source wording. Correcting the internal Iftar alias is a separate source-adapter task.
- **Hijri date:** the optional date shown in this preview comes from Android/JDK's calculated Hijrah calendar, **not** from the printed Hijri column on the PDF and not from a local moonsighting authority. It is clearly marked calculated.
- **No background images** in this first dashboard increment, so no third-party image downloads or embedded external assets are needed. Backgrounds, monthly calendar, kiosk mode, full review and multiple mosques are separate milestones.

## Tests and release gates

`DashboardLogicTest` covers next/previous boundaries, tab selection, Friday Jumu'ah, absent times, 12/24-hour formatting and intervals. `PublishedPdfLayoutsTest` from the parser branch continues to run. GitHub Actions runs `:app:testDebugUnitTest` and `:app:assembleDebug` and enforces the no-permissions manifest check.

This is a debug test build. Complete real-device visual/responsiveness testing at narrow/wide DP sizes before merging. **This PR is stacked on the PDF adapter PR #1 and must be rebased/retargeted to `main` after #1 is merged.** The source parser is not yet production-qualified; no public release is authorized.

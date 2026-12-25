# Native offline dashboard and timetable

The Android-native dashboard and timetable browser use approved local PDF rows stored in app-private SQLite (`TimetableDb` and `DayRow`). They do not require Home Assistant, a WebView, or network access.

## Dashboard display

- **Standard (default):** mosque heading, on-device clock, Yesterday/Today/Tomorrow tabs, independent live next Salah beginning, next Jamaat and previous Jamaat panels, and a five-prayer Begin/Jamaat timetable.
- **Compact:** one combined summary card; today's timetable is collapsible. Yesterday and Tomorrow always show the selected day's published timetable if available.
- **Detailed:** Standard plus Sehri, PDF layout/source fingerprint, timezone and provenance details. Sunrise appears in a subdued sub-row directly beneath Fajr, aligned with the Beginning column, with no Jamaat. Standard and Compact display Sunrise in the footer. Missing published Sunrise is a dash.
- **Display options:** display mode, independent next Salah/Jamaat and previous Jamaat toggles, optional calculated Hijri date, optional Islamic night card, and 12/24-hour format. Settings stay in private SharedPreferences.
- **Day tabs:** live summary panels appear only on Today; the other tabs show the selected day's published values without changing the live event calculation.
- **Missing data:** missing times are shown as a dash; absent dates are identified explicitly. Never invent times.

## Live events and responsive placement

One clock snapshot feeds independent next Salah, next Jamaat and previous Jamaat calculations. Check exact published instants, mosque-local midnight, next-day rollover, missing dates, and ambiguous/nonexistent local times. The activity uses a lifecycle-bound one-second ticker, not a background service.

The summary uses a single parent shell and measured available width, including multi-window:

- At widths of at least 620dp, paired upcoming panels share a row; previous Jamaat fills a separate row when all three are enabled. Two enabled panels share the row.
- Narrower widths stack panels; at widths of at least 340dp published Beginning/Jamaat times can be inline on the right, and at smaller widths they stack below countdowns.
- A single enabled panel fills the shell. With none enabled the shell is omitted.
- Android 15+ status bar insets are applied to the content scroll view.

## Islamic night guidance

The optional card displays the night following the selected date, using published Maghrib beginning to the following civil day's Fajr beginning in the mosque's timezone. The midpoint is half the actual elapsed duration; the start of the final third is two-thirds of the duration. This is derived guidance, not separately published timetable data. Missing, ambiguous or invalid endpoints remain unavailable; Compact mode retains its collapsed daily-view behaviour.

## Timetable browser

The **Dashboard | Timetable** tabs separate the live summary from longer-range lookup. The browser uses approved private SQLite rows, not the original PDF or online data.

- Jump to a date or month within source coverage.
- View the next 5, 10, 14, 30 or 60 days, a custom 1–366 day window, or the entire approved timetable. The selected starting date is included and windows end at the last covered date.
- The full timetable uses a recycled native `ListView` grouped by month; missing dates are shown explicitly.
- Displays five published prayer pairs, with Sunrise and Sehri Ends below Fajr where available. Missing cells stay a dash.
- Time format follows the dashboard preference. Period and custom window persist privately; erasing the timetable also clears browser preferences.

## Home-screen widgets

Four native RemoteViews widgets read approved local rows, mosque timezone and 12/24-hour preference:

- **Daily Salah timetable:** launcher-dependent 4×2 target, 156dp minimum height; published Sunrise beneath Fajr and explicitly published Friday Khutbah beneath Jumu'ah when present. The rounded highlight tracks the next published Jamaat, and earlier rows dim once their Jamaat passes. After the published Isha Jamaat passes, the date and rows advance to tomorrow if tomorrow's published Fajr is the next congregation; otherwise the current table stays in place with no invented values.
- **Next Salah and Jamaat:** launcher-dependent 4×1 target; the next Salah beginning on the left and the independent next Jamaat on the right, with equal-width columns, matching bold autosizing time fields, equal side insets and 12dp bottom padding. Labels size independently so the countdown does not shrink one time relative to the other. The Jamaat label includes an approximate hours:minutes countdown at the latest refresh. If both upcoming events occur on the same future date, that explicit date is moved into the shared heading; otherwise an event-specific date is shown where necessary.
- **Next Jamaat countdown:** approximately 2×2, with mosque, explicit event date, next published congregation time and approximate hours:minutes estimate. The three event lines share one autosizing, centered block so countdown and published time stay adjacent at different host heights. No event is fabricated when the timetable is missing or exhausted.
- **Five-prayer Jamaat strip:** approximately 4×1; the five daily prayer columns follow the same date/rollover rules as the daily table. Configure Jamaat only (default), Beginning only, or Beginning and Jamaat. Combined mode stacks beginning above bold Jamaat, with an explicit header order; a chevron identifies next and a tick identifies passed times independently for each published event. Single-time mode wraps AM/PM onto its own line; combined mode uses compact single-line 12-hour values. Missing cells show a dash. Hosts reporting less than 280dp show the relevant next published event(s), with their dates as needed, instead of squeezing five columns into the space.
- Long mosque names in daily/upcoming headers can ellipsize independently of the date; the square allows up to two title lines and a separate full-width date. Headers use inset padding and reserve refresh space. The strip keeps a short content title and distributes the prayer columns across its full padded width.
- All widgets use consistent 20sp top-aligned refresh glyphs with 48×48dp refresh targets and support tap-to-open, missing/expired coverage status, resize and 12/24-hour times. Fresh headers omit the refresh timestamp. On a read failure, the last successful timestamp is shown if available without displaying cached or invented times. A launcher that suspends the app cannot independently reveal stale state.
- A single non-waking, inexact RTC alarm targets the earliest published prayer beginning, Jamaat or mosque-local midnight. When an upcoming or square countdown is enabled and the screen is interactive, it also requests best-effort minute updates for the approximate countdown. No alarms wake the device, no exact alarm or other permission is requested, and no foreground service runs. Delivery may be delayed or batched by Android. Clock/timezone changes, widget resize, import/deletion and app open also refresh. Reboot recovery relies on the host's periodic widget update or app open; actual device scheduling remains an acceptance gate. See [widget enhancement roadmap](widget-enhancement-roadmap.md).

## Appearance

Native Material 3 controls, outlined import fields, responsive cards and segmented day selection. **Classic dark** uses deep navy, emerald highlights and subdued panels by default regardless of system theme. **Material You** follows device light/dark mode and Android 12+ wallpaper colours where supported. Appearance persists privately and applies to both dashboard and browser. Widgets have independent appearance settings: Follow system (default), Light, Dark and AMOLED black. Configure a placed widget via the launcher when it offers configuration/reconfiguration, or open Dashboard → Display options → Widgets (before import, Widget settings). Choose the instance; the preview shows a bounded, detached rendering of the same native RemoteViews and current approved snapshot. If unavailable, the settings remain usable. Save applies the settings only to that instance; Cancel discards changes. Supported controls include mosque name (daily, upcoming and square), approximate countdown (upcoming and square) and past dimming (daily and strip; the strip retains its status markers), and strip prayer time content (Jamaat only, Beginning only, or both). The published date remains visible. Removed instances and timetable deletion clear widget preferences. No permission or new data source is involved. No remote backgrounds or externally loaded assets. The separate Preview-only App updates control offers opt-in authenticated release checks/downloads; the timetable remains offline. See [installation and update instructions](install-preview-apk.md).

## Published source distinctions

- **Jumu'ah:** Friday midday labels read Jumu'ah (otherwise Dhuhr). Separate published Jumu'ah Jamaat takes precedence; otherwise retain the explicit midday Jamaat field, identified as Midday Jamaat in the live panel where applicable. The published Dhuhr beginning is unchanged. Do not infer a new congregation.
- **Iftar:** a Nuneaton calendar's `Maghrib (Iftaar)` column describes published Jamaat, which may differ from sunset/Maghrib beginning. Display the two times independently; never present the existing `IFTAR` field as sunset. Correcting the adapter alias remains a [roadmap item](implementation-roadmap.md).
- **Hijri date:** optional Android/JDK calculated Hijrah date, not a printed source date or local moonsighting date. Label it calculated.

## Testing and release gates

`DashboardLogicTest`, `TimetableBrowserLogicTest`, `WidgetSnapshotTest`, `WidgetSizingTest`, `WidgetTest` and `PublishedPdfLayoutsTest` cover the model, boundaries, browser, widget snapshots/layout/lifecycle, and source compatibility. See [README](../README.md) for CI and privacy checks. CI also renders synthetic widget PNGs using the actual native RemoteViews layouts for visual review, including active and post-Isha states at 286×76dp and 286×256dp, plus the expanded 286×130dp view. Visual tests check refresh-control height, equal left/right time typography and complete label/time fit, equal side padding, 12dp bottom padding, 48dp refresh targets and label-to-time adjacency, including a 250×72dp minimum, a 286×105dp render with a reported 250×72dp size, a 286×200dp render with a reported 286×130dp size, a 286×76dp post-Isha view in 12-hour format, a 286×76dp Friday pre-Fajr view, and a 250×156dp Friday daily view including published Sunrise and Khutbah. Daily rows reserve extra height for displayed contextual lines rather than for an empty Khutbah line. The additional square and strip have measured native layout tests and synthetic PNG renders for minimum/default and stretched sizes, Friday, 12-hour rollover, and label-to-time adjacency. The revised header spacing and long-name layouts, per-widget configuration and new palette options require physical acceptance; CI launches the actual configuration activity for all four bound widget types and tests that editing and cancelling remain available. Visual tests measure long-name header bounds, date fit, refresh separation and edge insets, and cover Friday with and without a published Khutbah at standard and minimum sizes. Narrow layouts may reduce label sizes to fit the countdown; physical-device visual acceptance remains open. The synthetic standard/minimum Friday snapshots without Khutbah show the highlighted Jumu’ah row matching the other single-line rows; the compact Friday snapshot retains complete, adjacent label/time pairs and the bottom inset. These do not replace physical Samsung launcher screenshots. Device validation must cover both themes, large fonts, measured widths, screen rotation, day selection, widget sizes/refresh, source coverage and [in-place upgrade](install-preview-apk.md). The parser is not production-qualified; public release remains blocked on source and security audits.

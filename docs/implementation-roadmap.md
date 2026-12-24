# Salah Timetable Android — implementation roadmap

Planning date: 22 December 2026. Scope: improve everyday usability while keeping the app distinctive as an offline, published-masjid-timetable application. Inspired by the feature categories discussed in [Deen Tracker's announcement](https://www.reddit.com/r/MuslimDevelopers/comments/1yr083t/deen_tracker_prayer_times_now_available_on_android/), not its design or assets.

## Release milestones

| Preview | Scope | Acceptance gate |
| --- | --- | --- |
| 0.2.12 | Islamic night card and pure calculation model | Maghrib beginning to next-day Fajr beginning; midpoint and start of last third, selected dates, DST, missing values and persisted display switch. No new permissions. |
| 0.2.13 | Live next Jamaat and shared dashboard event state | Independent next Salah/Jamaat and optional counters; Friday semantics, rollover, missing rows, timezone and refresh tests. |
| 0.2.14–0.2.17 | Native home-screen widgets | Start with daily timetable and combined next Salah/Jamaat; scalable sizes, selectable 12/24h, light/dark, source name, local store, tap to app, deletion/re-import refresh and truthful stale/empty states. No continuous background polling or new permissions for the first widget preview. |
| Next | Material 3 Expressive polish | Keep Classic and Material You choices and compact/standard/detailed layouts; review responsive typography, shapes, hierarchy, contrast and accessibility. Use stable native Material APIs; no wholesale UI rewrite unless separately approved. |
| Next | Salah/Jamaat reminders | Opt-in per prayer/event with configurable offsets, channels and privacy-conscious lock-screen text. Establish narrowly scoped manifest allowlist and feature-off behavior first. Verify permission denial, scheduling reliability, timezone changes, battery restrictions, reboot, import, deletion, missing dates and notification revocation. |
| Next | Fajr and Tahajjud alarms | Separate opt-in alarms with configurable offsets and snooze; use derived last-third times only when valid. Verify Android exact-alarm capability and permission policy; no claim of guaranteed delivery, no silent fallback to wrong times. |
| Next | Data improvements | Versioned SQLite migration for multiple masjids and successive years; transactional import, explicit approval, renewal warnings, coverage checks, and optional local share/export via system picker or chooser. |
| Later | Extras | Qibla compass with sensor accuracy, optional calculated Hijri widget, Ramadan details, explicit local prayer calculation fallback only if separately approved and clearly distinguished from published data; consider optional tracking only after core experience is stable. |

## Architecture and constraints

- One source of truth: approved PDF rows and masjid IANA timezone. No inferred Jamaat values. Separate derived night guidance from published times.
- Keep no INTERNET permission, external storage permission, ads, analytics, accounts, cloud backups or automatic updates. Widgets should read private data only. Any alarm/notification or reboot permissions require explicit scope review and an updated privacy test before implementation.
- Existing app ID, Preview test certificate and DB preserved. Increment Preview version code for each independently testable feature; do not merge until CI and physical phone/tablet smoke tests pass.
- Validate each Android feature in isolated branch/PR; use CI to produce installable signed Preview artifacts and automatically publish a test-only GitHub prerelease on successful same-repository feature-branch pushes. Confirm existing imports survive installation over previous Preview. Public-release security assessment of PDF parser and full source audit remain release blockers.
- User-visible missing, stale and disabled states are required. Never fill coverage gaps with guessed prayer times.

## First change: Islamic night

Show the night following the chosen date, not necessarily the ongoing night before Fajr. Use published Maghrib beginning (sunset) and next civil day's Fajr beginning. Divide the actual elapsed duration by two and use two-thirds for the start of the final third. This is derived guidance, not separately published timetable data. Use date and zone labels and honor the 12/24-hour preference. Reject missing, ambiguous or invalid endpoints instead of using alternative fields. The display switch defaults on; Compact retains its collapsed view. No notification scheduling yet.

Test gates: normal overnight interval, spring and autumn clock changes, non-London timezone, absent and ambiguous endpoints, invalid duration, last date of coverage, saved display preference and real device inspection. Existing regression, build, privacy and certificate CI gates remain mandatory.

## Second change: independent live countdowns

A single clock snapshot feeds the next Salah beginning, next Jamaat and previous Jamaat. Each has a separate display switch (all on by default). Upcoming cards roll independently at exact published instants; the previous Jamaat changes at the exact congregation time. The two upcoming panels share a row on wide displays and previous Jamaat fills the next row. Phone and Compact layouts stack panels in one shell. Friday uses explicit Jumu'ah when present; otherwise the published midday Jamaat field is retained and identified, not estimated. No future event is shown if today's row is missing; no missing day is jumped over. Ambiguous/nonexistent DST endpoints are not silently assigned an instant. The same pure live state is ready to support widgets. No permissions or database changes.

## Third change: home-screen widgets

Two native RemoteViews widgets: daily prayer Begin/Jamaat table and upcoming Salah/Jamaat snapshot. Both read the app-private approved timetable, masjid timezone and saved 12/24h setting, with date and refresh timestamp. Add through the Android launcher, tap the widget to open the app, or use its Refresh control. The Android app-widget host requests updates at 30-minute intervals (not an exact delivery guarantee); no background polling, notification permissions, exact alarms or internet. App open/import/delete/settings changes also trigger updates. Home screen only for this first preview; Samsung lock-screen support and a separate Hijri widget are later device-tested additions. Long-press to resize within minimum dimensions; verify typography and day rollover on actual launchers before merge.

### Widget layout follow-up (0.2.15)
Device feedback showed excessive unused height with the original 4×4/4×3 defaults. Both providers now request 4×2 cells, allow reduced minimum height, combine the timestamp and refresh action with the header, distribute rows across available space, and scale text per instance on resize. Existing launcher placements may need manual resize or removal/re-addition to adopt the new size. Validate at default, minimum and enlarged sizes, including 12-hour times and font scaling.

### Second widget sizing follow-up (0.2.16)
The daily card is now allowed to shrink to 156dp. The upcoming card requests 4×1 and uses a compact horizontal refresh control on short hosts; larger sizes use a two-column layout. The timestamp specifies the snapshot date, so same-day events omit redundant dates while next-day events explicitly retain their date. Actual cells depend on launcher grid and font size; manual re-add or resize may be needed.


### Widget visual follow-up (0.2.17)
Next Jamaat has primary visual emphasis in both upcoming layouts; the daily table highlights the next published congregation today and dims passed published times as of the snapshot. No live countdowns or new permissions are added. Further work is tracked separately in the [home-screen widget enhancement roadmap](widget-enhancement-roadmap.md); the current PR remains limited to widget presentation and its acceptance tests.

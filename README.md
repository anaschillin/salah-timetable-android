# Salah Timetable Android

**Installation:** [Test newer APKs alongside the original app without deleting your saved data](docs/install-preview-apk.md). The Preview build has a distinct app ID and a fixed test signing certificate.

A **standalone, privacy-first Android app** for approved local mosque prayer timetables. It imports a PDF from the Android system picker, parses it entirely on the device, asks for approval, stores the timetable in app-private SQLite, and provides a responsive Salah/Jamaat dashboard. **No Home Assistant, internet connection, URL imports, accounts or analytics** are required.

## Current status

**Development Preview — not a public release.** The current build configuration is version `0.2.41-poc-preview` (version code 45). The app supports offline PDF import, dashboard, full timetable browser and home-screen widgets. A full field-by-field annual comparison against the source PDF and PDF parser security assessment remain release blockers.

## What works in the preview

- PDF-only selection using `ACTION_OPEN_DOCUMENT`, with no broad storage permission.
- Local PDF text extraction and bounded validation: max 4 MiB, 16 pages and 256 KiB extracted text; **no OCR**.
- Tested text-layout adapters: ISO-date table, Mosque A annual/monthly, and Mosque B 2026 annual. Other PDFs may be rejected. See [PDF compatibility](docs/pdf-compatibility.md).
- Explicit approval before saving; missing prayers and days remain missing, not calculated.
- Transactional local SQLite storage, mosque name/timezone, source SHA-256, replacement and deletion.
- Native Android dashboard, Today/Yesterday/Tomorrow tabs, independent live next Salah, next Jamaat and previous Jamaat countdowns.
- **Native home-screen widgets:** long-press the launcher, choose Daily Salah timetable or Next Salah and Jamaat. The default targets are 4×2 cells for daily and 4×1 for upcoming (launcher-dependent); the upcoming widget places the next Salah beginning on the left and next Jamaat on the right in equal-width columns with matching, explicitly fitted bold time typography and keeps tomorrow's date explicit. The daily widget highlights the next published congregation, dims passed Jamaat rows, displays published Sunrise and Friday Khutbah when available, with row height adapting to the displayed context and text size scaling with the reported widget bounds, and advances to tomorrow’s approved Fajr after Isha. The upcoming card shows an estimated hours:minutes countdown at the last refresh. Two additional launcher choices are a 2×2 next Jamaat square with a tightly grouped, dimension-fitted event, time and approximate countdown, and a five-prayer Jamaat strip (4×1 target) with vertically centered, adjacent labels and times explicitly fitted to the launcher-reported dimensions, including 4×2 resizing. Filmstrip columns reserve a physical gutter plus an ink-width safety margin; sizes are capped at a more restrained readable scale. The daily table, next-event and countdown widgets (including dashboard modules) also use bounded display typography so larger values do not overwhelm headings or adjacent content. The strip supports per-widget Jamaat-only (default), beginning-only, or both (beginning above Jamaat). It marks next and passed times independently and falls back to the relevant next published event(s) when the reported width is too narrow. All four request smaller resize minima (daily 210×140dp, upcoming 180×64dp, square 96×96dp, strip 200×64dp); actual launcher grid limits vary. Android 12+ hosts receive size-specific views when they supply supported sizes; older hosts use paired orientation bounds. All five support manual refresh with 48dp targets, symmetric upcoming padding, and tap-to-open. Daily and upcoming headers reserve an independent date field so long mosque names can truncate without hiding the date. Square headings truncate independently of the date; all layouts reserve refresh space and use more generous edge insets. Fresh headers omit timestamps; read failures can show the last successful timestamp. A single non-waking inexact alarm targets the next event or mosque-local midnight, with best-effort minute refreshes while the screen is interactive and an upcoming or square countdown is enabled. Android can delay these and the existing 30-minute host refresh; no exact timing or always-live countdown is promised. Widgets request no additional permissions.
- **Salah dashboard widget:** a fifth, configurable large 4×4 target (launcher-dependent, requested minimum 250×280dp). Combines next beginning/Jamaat, next Jamaat countdown, five-prayer filmstrip and daily timetable on one surface. All four sections start enabled and can be toggled independently per instance at the top of the configuration screen. Tap the dashboard header/settings gear to configure that placement directly. The daily timetable and filmstrip have independent choices of beginning-only, Jamaat-only or both; the daily table defaults to both. Disabled sections are removed from the weighted layout and remaining text is refitted; all-off shows configuration guidance. The existing four standalone widgets remain available.
- **Widget settings:** each placed widget has its own Follow system, Light, Dark or AMOLED appearance and Compact, Balanced (default), Large or Extra large typography preference; optional mosque name, countdown or past dimming depending on the widget. Configure via the launcher (where supported) or Dashboard → Display options → Widgets. The preview renders a bounded image of the actual native widget layout with approved data; if rendering fails, settings remain available. Optional content releases its layout space: hidden mosque headings reduce table/square header height where safe, absent contextual rows reduce the table font reserve, shorter countdown labels refit without reducing the time fields, and single-time strips have more room for their remaining values. Published dates remain visible. Save applies locally. Existing placements retain their saved settings and use Balanced typography until edited; preferred sizes remain limited by the host dimensions. No new permissions.
- **Timetable tab:** full-year scrolling view, calendar date lookup, month jumping and saved 5/10/14/30/60/custom-day windows. Missing source dates are identified, not filled in.
- Compact/Standard/Detailed display modes, optional independent countdown cards, responsive single/two-card layout, 24h/12h preference, and optional **calculated** Hijri date.
- Optional Islamic night card: derives midnight and the start of the last third from the selected day's approved Maghrib beginning and the next day's approved Fajr beginning, using the masjid timezone. Missing or ambiguous endpoints remain unavailable. Compact mode shows the card only with the expanded/selected daily view.
- Material 3 UI uses a dark emerald look by default (**Classic**), while **Material You** is an optional appearance following the phone's light/dark and Android 12+ wallpaper colours. Material controls, outlined import fields and responsive cards remain. Display preferences stay private.
- **App updates:** Preview can opt into automatic daily GitHub release checks and APK downloads with a locally encrypted fine-grained read-only repository token. SHA-256, package ID, signer and newer build are checked; Android requires user-confirmed installation. Off by default. The production build keeps manual browser guidance.

[Dashboard design and behaviour](docs/android-dashboard.md) explains published source distinctions including sunset versus the mosque's `Maghrib (Iftaar)` column, and the scope of the calculated Hijri date.

## Privacy and security contract

1. The main (production) manifest requests no permissions. The Preview-only manifest adds `INTERNET` and `REQUEST_INSTALL_PACKAGES` solely for opt-in APK updates; no storage, location, camera, microphone or notification permissions. AndroidX/Material adds its package-private signature-only receiver permission. CI enforces these exact variant allowlists.
2. Only the PDF explicitly selected through Android's system picker is opened. Choosing a locally stored file avoids the system picker handing back a cloud-backed document.
3. PDF bytes are processed in memory and not retained by the app. Approved rows, mosque information and the source fingerprint are saved in app-private SQLite. Display preferences stay in app-private SharedPreferences.
4. The packaged Material Components UI library uses no network at runtime. No remote backgrounds, downloaded UI assets, ads, telemetry or cloud backup are used. Preview update requests contain only release authentication; approved timetable data is never accessed by the updater. Automatic backup and device extraction are disabled/excluded where supported by Android.
5. Unsupported, ambiguous or scanned PDFs fail closed; a failed import does not overwrite existing approved rows.
6. **Security release gate:** PDFBox-Android 2.0.27.0 is derived from an older PDFBox, and processing hostile PDFs has not been sandboxed or time-limited. Memory/output limits alone are not sufficient. Review PDF parser CVEs, resource exhaustion handling and supply chain before any distribution.
7. Removing app-private data via the app does not guarantee sanitisation of physical flash blocks. The original selected PDF remains in its own folder.

## Build and testing

Use JDK 17, Android SDK API 36 and Gradle 8.13:

```sh
gradle :app:testDebugUnitTest :app:assembleDebug
python3 scripts/verify_privacy.py
```

The **Android CI / Preview Release** workflow runs once per pull-request update and on non-documentation-only pushes to `main`. Superseded automatic runs are cancelled. PR checks validate the proposed merge and upload `salah-timetable-preview-apk` (a ZIP containing `salah-timetable-android-preview.apk`) and native widget previews after the applicable checks. Feature-branch pushes alone no longer start a second build. To publish an installable testing prerelease, open [Actions](https://github.com/anaschillin/salah-timetable-android/actions), select **Android CI / Preview Release → Run workflow**, choose the repository `feature/*` branch and enable **Publish signed testing APK**. That explicitly requested run builds and verifies the exact branch commit once, then publishes the same APK artifact with its SHA-256 checksum to [GitHub prereleases](https://github.com/anaschillin/salah-timetable-android/releases). Visual-review commits (prefix `visual-review:`) are ineligible for publishing; main, PRs and tag refs never publish. Dispatch without the checkbox runs CI only. The release keeps the existing updater-compatible tag format and pinned public test-only signing key, not a production signing identity. PR validation remains enabled for documentation-only PRs so required checks cannot remain pending. A synthetic **fictional** sample PDF is included strictly for parser tests and must not be used as actual prayer times.

## Roadmaps and current quality gates

- [Implementation roadmap](docs/implementation-roadmap.md): pending application improvements, security and release gates.
- [Widget enhancement roadmap](docs/widget-enhancement-roadmap.md): pending widget timing, layout, configuration and reminder improvements.
- [Repository instructions](AGENTS.md): required roadmap and documentation maintenance.

This repository is independent of the [Home Assistant Salah Timetable integration](https://github.com/anaschillin/home-assistant-salah-timetable). Project source is MIT-licensed; third-party PDFBox-Android notices and licences apply.

### Current test priorities

The Preview includes exact-instant boundary tests (next beginning, previous Jamaat, midnight, clock changes), the on-screen source/version summary and a deterministic SQLite persistence test. [See safe upgrade checklist](docs/install-preview-apk.md). Android CI validates the unchanged preview signing certificate. Verify the Material 3 light/dark appearance, dynamic colour, date tabs, settings and preserved app data on a device before merging.

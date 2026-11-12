# Salah Timetable Android

**Installation:** [Test newer APKs alongside the original app without deleting your saved data](docs/install-preview-apk.md). The Preview build has a distinct app ID and a fixed test signing certificate.

A **standalone, privacy-first Android app** for approved local mosque prayer timetables. It imports a PDF from the Android system picker, parses it entirely on the device, asks for approval, stores the timetable in app-private SQLite, and provides a responsive Salah/Jamaat dashboard. **No Home Assistant, internet connection, URL imports, accounts or analytics** are required.

## Current status

**0.2.2 dashboard preview — development build, not a public release.** The offline PDF import from [PR #1](https://github.com/anaschillin/salah-timetable-android/pull/1) was verified on a real Android device with the Nuneaton Muslim Society 2026 calendar: the app displayed 365 days and published times for 8 November matching the PDF. A full field-by-field annual check and PDF parser security assessment remain open.

This dashboard branch is stacked on PR #1 for development; it is not yet merged into `main`.

## What works in the preview

- PDF-only selection using `ACTION_OPEN_DOCUMENT`, with no broad storage permission.
- Local PDF text extraction and bounded validation: max 4 MiB, 16 pages and 256 KiB extracted text; **no OCR**.
- Tested text-layout adapters: ISO-date table, Mosque A annual/monthly, and Mosque B 2026 annual. Other PDFs may be rejected. See [PDF compatibility](docs/pdf-compatibility.md).
- Explicit approval before saving; missing prayers and days remain missing, not calculated.
- Transactional local SQLite storage, mosque name/timezone, source SHA-256, replacement and deletion.
- Native Android dashboard, Today/Yesterday/Tomorrow tabs, live next beginning and previous Jamaat countdowns.
- **Second Timetable tab:** full-year scrolling view, calendar date lookup, month jumping and saved 5/10/14/30/60/custom-day windows. Missing source dates are identified, not filled in.
- Compact/Standard/Detailed display modes, optional independent countdown cards, responsive single/two-card layout, 24h/12h preference, and optional **calculated** Hijri date.
- Display preferences are private and require no runtime permission.
- **App updates guide:** installed version and a one-tap link to the signed Preview build list in an external browser; manual system installer, no in-app networking, APK installer permission, credential storage, or automatic updates.

[Dashboard design and behaviour](docs/android-dashboard.md) explains published source distinctions including sunset versus the mosque's `Maghrib (Iftaar)` column, and the scope of the calculated Hijri date.

## Privacy and security contract

1. The app's manifest requests **no permissions**, including `INTERNET`, storage, location, camera, microphone or notifications.
2. Only the PDF explicitly selected through Android's system picker is opened. Choosing a locally stored file avoids the system picker handing back a cloud-backed document.
3. PDF bytes are processed in memory and not retained by the app. Approved rows, mosque information and the source fingerprint are saved in app-private SQLite. Display preferences stay in app-private SharedPreferences.
4. No external UI libraries, remote backgrounds, external URLs, ads, telemetry, cloud backup or auto-updates are used. Automatic backup and device extraction are disabled/excluded where supported by Android.
5. Unsupported, ambiguous or scanned PDFs fail closed; a failed import does not overwrite existing approved rows.
6. **Security release gate:** PDFBox-Android 2.0.27.0 is derived from an older PDFBox, and processing hostile PDFs has not been sandboxed or time-limited. Memory/output limits alone are not sufficient. Review PDF parser CVEs, resource exhaustion handling and supply chain before any distribution.
7. Removing app-private data via the app does not guarantee sanitisation of physical flash blocks. The original selected PDF remains in its own folder.

## Build and testing

Use JDK 17, Android SDK API 36 and Gradle 8.13:

```sh
gradle :app:testDebugUnitTest :app:assembleDebug
python3 scripts/verify_privacy.py
```

The GitHub Actions workflow publishes `salah-timetable-offline-debug` as a ZIP containing `app-debug.apk` after tests, build and privacy checks pass. It is a debug APK, not a signed production release. A synthetic **fictional** sample PDF is included strictly for parser tests and must not be used as actual prayer times.

## Next milestones

- Independently compare every approved source field and all 365 days against the original Nuneaton PDF; review Iftar/Maghrib alias and preserve Istewa.
- Test dashboard on different screen widths, fonts, orientations, timezone boundaries and device dates.
- Complete audited Ramadan, multi-source and multi-mosque import policies.
- Monthly calendar, kiosk mode, vetted local backgrounds and optional mobile widgets after core reliability.

This repository is independent of the [Home Assistant Salah Timetable integration](https://github.com/anaschillin/home-assistant-salah-timetable). Project source is MIT-licensed; third-party PDFBox-Android notices and licences apply.

### Current test priorities

The 0.2.2 Preview includes exact-instant boundary tests (next beginning, previous Jamaat, midnight, clock changes), the on-screen source/version summary and a deterministic SQLite persistence test. [See safe upgrade checklist](docs/install-preview-apk.md). Android CI validates the unchanged preview signing certificate; on-device in-place upgrade is still pending verification.

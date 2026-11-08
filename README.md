# Salah Timetable — Standalone Android (proof of concept)

**Status: source prototype, not yet device-tested or signed for distribution.** This is a new standalone Android application, independent of [the Home Assistant integration](https://github.com/anaschillin/home-assistant-salah-timetable). It is designed to run offline, with user-selected PDFs and no accounts, server, analytics, telemetry or automatic downloads.

## Included in this initial prototype

- Native Android activity with a PDF-only system document picker (`ACTION_OPEN_DOCUMENT`).
- On-device PDF text extraction via `com.tom-roush:pdfbox-android:2.0.27.0`.
- Strict parser for **one generic format only**: text PDF tables with explicit `YYYY-MM-DD` dates, repeated headers, `HH:MM` times, and `|` or at least two spaces separating columns. Header labels must explicitly identify Beginning/Start or Jamaat. Annual/monthly fragments are both accepted; all rows must be from one calendar year.
- Maximum 4 MiB PDF, 16 pages, 256 KiB extracted text. No OCR.
- Review summary before approval, with warnings for missing dates and five daily beginnings; no missing values are fabricated.
- Transactional local SQLite storage, source SHA-256 metadata, whole-source replacement, local delete.
- Mosque name and manually selected IANA timezone; today's published daily timetable; live next beginning and Jamaat countdowns.

**Important compatibility limit:** The existing Home Assistant-specific mosque annual/monthly/Ramadan adapters are **not ported yet**. This app is not a drop-in replacement for those formats. The generic parser is intentionally strict: unsupported and ambiguous PDFs are rejected rather than risk incorrect Salah times. The current prototype stores **one mosque / one approved PDF**; multiple mosques, combining annual/monthly/Ramadan, expiry warnings, widgets, and notifications are future features.

## Privacy contract

1. The AndroidManifest declares **no permissions**, including no `INTERNET`, `ACCESS_NETWORK_STATE`, `READ_EXTERNAL_STORAGE`, `MANAGE_EXTERNAL_STORAGE`, location, microphone, camera or notification permission.
2. Files are selected via the Android document picker; the app itself never scans device folders or obtains blanket storage access.
3. The PDF is held only in process memory for extraction and fingerprinting. Original PDF bytes are **not** saved in the app database. The original document stays wherever the user selected it.
4. Approved prayer rows, selected timezone, mosque name and source fingerprint are stored in the app's **private SQLite database**.
5. Cloud Auto Backup and device-to-device extraction are disabled/excluded using manifest and data-extraction rules. OEM/platform behaviour still requires on-device verification.
6. There are no runtime permission requests, SDK analytics hooks, adverts, trackers or URL import APIs. `scripts/verify_privacy.py` checks the source manifest and merged manifest (when built).
7. The **system document picker can show cloud-backed document providers**. To avoid even a document provider fetching the PDF over the network, choose a locally stored file (e.g. the phone's Downloads folder). This app itself has no internet permission.
8. No promise of secure deletion of physical flash blocks is made. Erasing private app data uses Android database deletion; full physical sanitisation is OS/hardware dependent.

## Security release gate

**Not suitable for distribution yet.** The chosen PDFBox-Android 2.0.27.0 port is based on an old upstream PDFBox release. Before any public release, audit current PDF parsing vulnerabilities and dependencies, assess replacement with a maintained Android-compatible parser, and sandbox/time-limit untrusted PDF processing. The 4 MiB input and 256 KiB extracted-text limits do not, on their own, bound PDF decompression cost. Do not install production releases until Android CI, real-device tests and this audit pass.

## Test PDF

`samples/synthetic-text-table-2026.pdf` is a deliberately artificial, text-based test document demonstrating the supported column format. **Its times are fabricated test values, not religious guidance or valid published Salah times.** It must never be used as a real timetable.

## Build

Open the project in Android Studio with JDK 17+, install API 36, sync dependencies, and build the `app` debug variant. Alternatively install Gradle 8.13 and run:

```sh
gradle :app:testDebugUnitTest :app:assembleDebug
python3 scripts/verify_privacy.py
```

The debug APK should then be at `app/build/outputs/apk/debug/app-debug.apk`. The GitHub Actions workflow performs the build, unit tests, privacy manifest check, and uploads the debug APK as a workflow artifact. No Gradle wrapper JAR is bundled; use Android Studio, Gradle 8.13, or CI.

### Core-only smoke test (without Android SDK)

```sh
kotlinc app/src/main/java/io/github/anaschillin/salah/core/*.kt scripts/core_smoke.kt -include-runtime -d /tmp/salah-core-smoke.jar
java -jar /tmp/salah-core-smoke.jar
```

## Next development milestones

1. Port every current Home Assistant PDF-specific adapter using the original fixtures and independent reference outputs. Add Android PDF extractor comparison tests to detect text-layout differences. Do not declare a layout supported until verified.
2. Add full date-by-date review and source comparisons; presently the review previews first three rows only.
3. Add multiple mosques, independent monthly/annual/Ramadan sources, expiry reminders and conflict validation.
4. Adapt Compact/Standard/Detailed dashboards while keeping display code HA-independent.
5. Device-test memory limits, PDF parsing, manifest permissions, date/timezone edge cases and backup exclusions on current and older Android devices.

## Licensing

The prototype app source in this package is offered under MIT (see `LICENSE`). The PDFBox-Android library is Apache 2.0 licensed; third-party notices must be reviewed before distribution.

## PDF compatibility

The PDF preview now includes a limited set of reviewed Mosque A annual/monthly and Mosque B 2026 annual text-layout adapters. See [PDF compatibility and limitations](docs/pdf-compatibility.md). This is an early proof of concept; real-device PDF extraction has not yet been verified.

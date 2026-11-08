# Salah Timetable Android

Standalone, privacy-first Android app for mosque Salah/Jamaat timetables imported from **local PDFs only**. This is a separate project from [the Home Assistant integration](https://github.com/anaschillin/home-assistant-salah-timetable).

## Status

**Proof of concept — source import pending.** The initial Kotlin/Android source has been prepared locally, but has not yet been uploaded to this GitHub repository. There is no verified installable APK or passing Android CI build yet.

## Privacy requirements

- Entirely offline: no internet permission, accounts, servers, URL imports, analytics or telemetry.
- PDF selection through Android's system document picker; no broad storage permission.
- Parse and validate locally; require explicit review and approval.
- Save approved prayer times in app-private SQLite storage.
- Exclude app data from cloud backup and supported device transfers.
- Never invent missing prayer times; reject unsupported PDFs.
- No notification permission for the core MVP.

## MVP

Local PDF selection → extraction of supported text-based layouts → review → approve → private storage → daily dashboard/countdowns. Initial support for known mosque-specific PDF layouts is **not** yet validated on Android; scanned PDFs/OCR are out of scope.

## Development

The prepared source archive is available in the original ChatGPT development conversation. It needs to be imported and built with the Android SDK. No production compatibility claims are made yet.

# Offline PDF compatibility (proof of concept)

The Android app imports **local, selectable-text PDFs only**. It has no URL import, cloud service, OCR, or internet permission.

| Layout | Status | Source provenance |
| --- | --- | --- |
| ISO `Date | Fajr Begin | ...` or aligned text table | Kotlin parser with synthetic tests | `TextTableParser` |
| Mosque A full-year calendar (cover, contact page, twelve monthly tables) | Kotlin adapter with synthetic extracted-text tests | `mosque_a_annual_v1` |
| Mosque A monthly page(s) | Kotlin adapter with synthetic extracted-text tests | `mosque_a_monthly_v1` |
| Mosque B 2026 annual calendar | Kotlin adapter with synthetic extracted-text tests | `mosque_b_annual_v1` |
| Mosque B Ramadan override, arbitrary mosque PDFs, scanned PDFs | **Not supported** | Require a reviewed adapter / OCR design |

These adapters were ported from the MIT-licensed [`home-assistant-salah-timetable` project](https://github.com/anaschillin/home-assistant-salah-timetable/tree/main/custom_components/salah_timetable/parsers). Dates and published 12-hour columns follow each inspected layout's explicit rules. Repeated quotation-mark Jamaat cells resolve from prior published cells **within the same month only**. The app rejects missing rows, inconsistent dates, unexpected headings, unknown layouts, impossible clocks, and ambiguous matches; **no prayer time is calculated or invented**.

## Important limitations

- The Nuneaton Muslim Society 2026 annual PDF was inspected locally (14 pages, 365 rows). Its printed cells were compared with a desktop PDFBox 1.8 source-order extraction and independently with pypdf. This is **not** proof of PDFBox-Android 2.0.27.0 device parity. The 0.1.2 PoC preserves source-order text and accepts degraded ditto glyphs only in already-established Jamaat columns. The original PDF was **not** committed to GitHub; Android device import and review are still required.
- Original mosque PDFs may evolve layout/column placement between years. Such revisions must be explicitly reviewed and tested before being accepted.
- The app currently replaces an approved timetable rather than merging annual/monthly/Ramadan sources. Multi-source overrides are future work.
- Mosque A has one printed `Istewa` column, which the PoC's canonical model does not yet retain. Its published value is still parsed and validated but not displayed. Mosque A's printed Maghrib Jamaat/Iftar time is represented in both corresponding fields.
- Mosque B does not publish a Maghrib Jamaat time in its inspected layout; the app does **not** create one.

## If import fails

The app displays a persistent error dialog explaining that the PDF was not imported. It does **not** retain the rejected PDF. To add a new mosque layout, provide the exact PDF to a developer for an explicit parser and regression fixture; avoid sending PDFs containing private details.

## Developer checks

Run `gradle :app:testDebugUnitTest :app:assembleDebug` using the Android SDK. `PublishedPdfLayoutsTest` checks synthetic annual/monthly layout recognition, representative prayer times, Friday-only Jumu'ah, missing published values, strict rejection and generic compatibility. The existing Android CI publishes a debug APK on a successful run. No production-APK claim is made until tested on a real device with known source PDFs.

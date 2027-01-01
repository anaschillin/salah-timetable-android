# Offline PDF compatibility

The Android app imports **local, selectable-text PDFs only**. It has no URL import, cloud service, OCR, or network access for parsing. Only the separately opted-in Preview APK updater has internet capability.

| Layout | Status | Source provenance |
| --- | --- | --- |
| ISO `Date | Fajr Begin | ...` or aligned text table | Kotlin parser with synthetic tests (including an optional explicitly labelled Khutbah column for Friday context) | `TextTableParser` |
| Mosque A full-year calendar (cover, contact page, twelve monthly tables) | Kotlin adapter with synthetic extracted-text tests | `mosque_a_annual_v1` |
| Mosque A monthly page(s) | Kotlin adapter with synthetic extracted-text tests | `mosque_a_monthly_v1` |
| Mosque B 2026 and 2027 annual calendars | Shared layout ID for adding the second year. Distinct printed headings, clipped date labels and Ramadan page checks | `mosque_b_annual_v1` |
| Mosque B Ramadan override, arbitrary mosque PDFs, scanned PDFs | **Not supported** | Require a reviewed adapter / OCR design |

The original mosque adapters were ported from the MIT-licensed [`home-assistant-salah-timetable` project](https://github.com/anaschillin/home-assistant-salah-timetable/tree/main/custom_components/salah_timetable/parsers). Dates and published 12-hour columns follow each inspected layout's explicit rules. Repeated quotation-mark Jamaat cells resolve from prior published cells **within the same month only**. The app rejects missing rows, inconsistent dates, unexpected headings, unknown layouts, impossible clocks, and ambiguous matches; **no prayer time is calculated or invented**.

## Column names

The app uses **Suhoor** for the published fasting cutoff. Existing approved timetables keep their original values and need no reimport. The time remains separate from Fajr.

| Generic PDF heading | App field |
| --- | --- |
| Suhoor, Suhur, Sehri or Sahri, optionally followed by End or Ends | Suhoor |
| Iftar or Iftaar | Iftar |
| Dhuhr, Dhur, Zuhr or Zohar with a start or congregation heading | Dhuhr begins or Dhuhr Jamaat |
| Asr or Asar, Maghrib or Magrib, Isha or Esha with a start or congregation heading | Corresponding prayer beginning or Jamaat |
| Jumu’ah, Jumuah, Jummah or Jumah with a congregation or Khutbah heading | Jumu’ah Jamaat or Khutbah |

The generic table still starts with **Date**. Beginning columns accept Begin, Begins, Beginning, Start or Starts. Congregation columns accept Jamaat, Jama’at, Jamah, Jamaah or Jama’ah. Case and separators are normalised. The reader matches complete headings, rejects unknown and duplicate fields, and requires the same field order on each page. A bare prayer name such as Fajr is ambiguous.

[TimetableColumn.kt](../app/src/main/java/io/github/anaschillin/salah/core/TimetableColumn.kt) defines spellings and maps them to published fields. Add an equivalent name to the matching entry and cover it in a parser test. Keep display wording in `PrayerField.title` and the persisted key `SEHRI_END` stable. Mosque A and B check their complete printed headers and allow the four fasting names only in the existing fasting slot. Other changes to those layouts require separate review.

## Mosque B annual calendars

The 2027 reader checks the cover, twelve consecutive month tables and the 1448 AH Ramadan page. January prints **Dhur** and the other months print **Zohar**. February puts Sehri on the second header line. March to May print Sehri above End. No other month supplies Suhoor. The twelve monthly tables supply the 365 dates. The last page repeats dates and cannot override them. Magrib Start provides Maghrib beginning. Where an Iftar time is needed, the app labels its Maghrib fallback. There is no published Maghrib Jamaat column.

**28 March 2027** has one ordering conflict in the reviewed edition. Dhuhr begins at 13:20 and Jamaat is printed as 12:40. The review and Settings → Approved timetable flag this specific pair. Only that Jamaat is left blank and excluded from countdowns. Confirm it with the masjid. A corrected PDF with a valid pair retains both values and clears the warning on replacement. Other ordering conflicts still reject the file.

The original PDF stays outside the repository. Desktop checks compared 3,770 time cells in source order with the positions of the printed columns, including 120 Suhoor values. All 30 repeated Ramadan rows agreed with the monthly tables. This comparison does not establish Android extraction parity on the original file.

## Import review and saved years

- A PDF must cover a single calendar year with at most 366 dated rows. The generic reader checks the order of the available beginnings, Suhoor, Sunrise and congregation times. Isha and Isha Jamaat before 12 noon are unsupported even when other fields are missing. A violation rejects the entire file and reports the date and conflicting values. The mosque-specific readers retain their own checks.
- For a separate masjid, choose **Settings → Masjids → Manage masjids → Add masjid**. This opens a new review with a blank name. It cannot replace another masjid, even if dates or PDF layouts overlap. Names must be distinct, ignoring case. Verify the timezone and PDF yourself.
- For the same mosque, choose **Settings → Approved timetable → Add another year**. Check the mosque and dates in the review. This uses the saved name and timezone, rejects a different layout or an existing year, and checks again before saving. It works in either order. If only 2027 is saved, add the original 2026 PDF and verify **Keep: 2027** and **Remove: None**. If the database is empty, choose the current year's PDF first, then add the other year.
- Use **Import / replace PDF** to replace an existing year or correct details for the active masjid. Check the mosque name and timezone before approval. The review updates the years to add, replace, keep and remove as these fields change. Matching name, timezone and layout preserve other years. Replacing a year requires confirmation and replaces **every date in that year**, even for a shorter PDF. No older year is pruned automatically.
- Changing any of these three details requires explicit confirmation to remove **all saved dates for the active masjid**, including when switching between annual and monthly layouts. The warning identifies each difference. Cancel or reject to keep the current data. For a new year with a matching layout, **Use saved mosque** resets the name and timezone and returns to review without saving. A failed save rolls back the whole transaction.
- SQLite schema 3 gives each masjid a stable ID. The upgrade from either earlier schema assigns existing rows and year-specific source metadata to the primary masjid in one transaction. Approval checks the masjid ID and reviewed years again before changing dates. The active selection never fills gaps in another masjid’s timetable.

## Important limitations

- The Nuneaton Muslim Society 2026 annual source contains 14 pages and 365 days. Desktop PDFBox and pypdf source-order comparisons and a device import support compatibility, but do not establish complete field-by-field Android PDFBox parity. The parser preserves source-order text and accepts degraded ditto glyphs only in established Jamaat columns. The original PDF is not included in the repository. A full comparison against the approved source is required before production distribution.
- Original mosque PDFs may evolve layout/column placement between years. Such revisions must be explicitly reviewed and tested before being accepted.
- Khutbah is retained only for explicit generic-table columns; no legacy adapter guesses a sermon start time from Jamaat. Merging monthly, annual or Ramadan sources within a year remains unsupported.
- Mosque A has one printed `Istewa` column, which the canonical model does not yet retain. Its published value is still parsed and validated but not displayed. Mosque A's printed Maghrib Jamaat/Iftar time is represented in both corresponding fields.

## If import fails

The app displays a persistent error dialog explaining that the PDF was not imported. It does **not** retain the rejected PDF. To add a new mosque layout, provide the exact PDF to a developer for an explicit parser and regression fixture; avoid sending PDFs containing private details.

## Developer checks

Run `gradle :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease` using the Android SDK. `PublishedPdfLayoutsTest` checks synthetic annual/monthly layout recognition, representative prayer times, Friday-only Jumu'ah, missing published values, strict rejection and generic compatibility. YearRetentionTest reads a synthetic annual calendar through the Android extractor, saves it as a second masjid and compares both primary years after reopening. Android CI publishes the signed test-only Preview artifact after successful build, tests and privacy checks. No production-APK claim is made until tested on a real device with known source PDFs.

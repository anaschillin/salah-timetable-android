# Install and update the Preview APK

**Do not uninstall Salah Timetable or clear its app data to install an update.** Doing so deletes locally approved timetable data.

The test build is **Salah Timetable Preview**, application ID `io.github.anaschillin.salah.offline.preview`. It can be installed alongside the separate `io.github.anaschillin.salah.offline` application. Each has its own private SQLite database; on first installation of Preview, select and approve the original PDF within Preview itself. Do not delete your other installation unless you explicitly choose to.

## Download and install

1. Open [GitHub prereleases](https://github.com/anaschillin/salah-timetable-android/releases) in a browser signed into an account with repository access.
2. Select the successful build for the intended branch/commit; download `salah-timetable-android-preview.apk` from Assets. The release includes a SHA-256 checksum. Alternatively, download the `salah-timetable-preview-apk` CI artifact and extract its ZIP.
3. Open the APK using Android's system installer. Choose Update when offered for the existing Preview application.
4. Cancel and report any signing or installation conflict; do not uninstall an existing app to work around it.

Android requires the same package ID and signing certificate for an in-place update, with a non-downgraded versionCode. The Preview uses a pinned test-only certificate, so compatible upgrades preserve the database and settings. Increasing versionCode alone cannot repair a signing mismatch.

## Built-in App updates guide

The Dashboard's **App updates • version & downloads** control shows the installed version and version code and opens the GitHub build list via the external browser. This is a manual update guide: the app does not contact GitHub, check for updates automatically, download an APK or request installer permission. The browser and Android system installer handle the download and installation. CI artifacts may expire; prerelease assets can be downloaded directly.

## Verify in-place upgrades

Before upgrading, open the existing Preview and note the mosque, source fingerprint, coverage, daily prayer times and display options. Do not delete the approved timetable.

After upgrading:

- Confirm the installed version and version code match the intended build.
- Check that the dashboard opens without requiring PDF reimport, with identical mosque, source SHA-256, date coverage, published times and display preferences.
- Verify Today/Yesterday/Tomorrow, independent live event transitions, Friday Jumu'ah labels, 12/24-hour formatting and midnight/resume.
- Check Classic dark and Material You, compact/standard/detailed display, date/month lookup, full-year scrolling and PDF review/rejection.
- Verify existing widgets, manual refresh, resize, next/past highlighting and tap-to-open; distinguish widget snapshots from dashboard live countdowns.

CI verifies the package ID and signing certificate; tests cover SQLite persistence. Physical upgrade/data-retention verification is required before claiming it has passed.

## Security limitations

The pinned Preview key is deliberately public and **not secret**. Anyone with it could sign packages under the Preview app ID. Only install builds you trust from this repository; never distribute these as production or Play Store releases. Production requires a separately managed private signing key and reviewed migration/release process. The app does not extract another application's data.

The app has no network access, telemetry, broad storage permission or user-granted runtime permissions; all approved data stays private. See [README](../README.md) for the full privacy and security contract.

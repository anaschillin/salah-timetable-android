# Install the side-by-side Preview APK

Early CI debug APKs used runner-generated signing keys. Android requires the
same signing certificate to update an installed application. A different debug
certificate triggers an installation conflict even when the app ID is unchanged.
Increasing versionCode alone cannot repair the mismatch.

**Do not uninstall your existing Salah Timetable installation just to test a
UI fix.** Removing it deletes its locally approved timetable.

From Android 0.2.1, the GitHub Actions artifact is
`salah-timetable-preview-apk` with file
`salah-timetable-android-preview.apk`. The installed launcher is
**Salah Timetable Preview**, with app ID
`io.github.anaschillin.salah.offline.preview`.

Install this alongside the old `io.github.anaschillin.salah.offline`
application. The old timetable remains intact. The Preview app has a
separate private SQLite database, so select and approve the same original
PDF again there. Do not delete the old app until you choose to do so.

Future Preview APKs have a **pinned, test-only signing key**. They can update
this Preview installation in place, preserving its database, provided the key
and app ID remain unchanged and the versionCode is not downgraded.

## Security limitation

The pinned key is deliberately committed for repeatable developer testing.
It is **not secret**, so these builds must never be distributed as production
or Play Store releases. An attacker with this key could sign malicious updates
under the Preview app ID; install only APKs you trust from this repository.

Production builds need a separate private signing key held securely outside
the repository and a reviewed migration/release process. No attempt is made
to extract data from the already-installed old application; that would require
the matching original signing key or an export feature already inside it.

Privacy contract is unchanged: no internet, telemetry, broad storage or
runtime permissions, and app-private storage only.

## 0.2.2 Preview: verify an in-place update without reimporting

**Before installing the updated Preview APK:** Open the existing **Salah Timetable Preview**
app and note the selected mosque, the date coverage, the daily prayers and the short
source SHA-256 displayed under **Display options**. Do **not** remove the app or
select Delete saved timetable.

Download the newer Preview APK directly from the corresponding [GitHub prerelease](https://github.com/anaschillin/salah-timetable-android/releases) under Assets (no ZIP extraction required), or from this repo's successful GitHub Actions run. Feature-branch prereleases are tagged to the tested commit and include a SHA-256 checksum. A browser signed in to GitHub with access to this private repository is required.
Open it normally and choose **Update** when Android offers that action; if Android
shows a signing conflict or requires removing the old Preview app, cancel and
report the exact message.

After installation, launch **Salah Timetable Preview** and check:

1. The dashboard opens directly without asking for a PDF again.
2. The previously approved mosque, 365 dates, source fingerprint and prayer times
   remain unchanged. Display options should be unchanged as well.
3. The installed version reads `0.2.2-poc-preview`.
4. Next Beginning and Previous Jamaat still update at the published boundaries,
   after midnight, and after resuming the app.

CI checks the signed package ID and certificate again and JVM tests verify
SQLite close/reopen persistence. **The physical upgrade and app-data retention
check cannot be claimed complete until a user verifies it on the device.**


## Built-in App Updates guide (Preview 0.2.7)

The Dashboard includes an **App updates • version & downloads** control.
It shows the currently installed version and version code, explains how
Android preserves app data across correctly signed upgrades, and opens the
private GitHub Actions build list in the user's external browser.

This is a **manual update guide, not an automatic update checker**. The
application itself does **not** contact GitHub, use the network, download
any APK, request `REQUEST_INSTALL_PACKAGES`, or initiate installation.
GitHub browser sign-in is required to access artifacts from this private
repository; workflow artifacts are time-limited ZIP downloads. Users must
select a successful build for their intended branch, extract the ZIP and
open the contained APK through Android's usual system installer.

The Preview package ID and signing certificate remain pinned, and each
new build increments `versionCode`. Install **over** the existing Preview;
never uninstall it just to test a new build, because the approved private
SQLite timetable would be erased. A different package ID/certificate cannot
update an existing installation in place.

A real in-app update service can be planned once there is a stable,
independently authenticated version manifest and direct APK release asset.
A native HTTP updater would need the `INTERNET` permission and explicit
opt-in. Installing packages directly from within the app would require
additional sensitive installer capabilities, so this debug prototype uses
the external browser and system installer instead. Production distribution
must use its own securely managed signing identity; the publicly known
Preview test signing certificate is not a production trust root.

## Material 3 Preview 0.2.11 Friday labels upgrade check

Use the successful `feature/material3-theme` build (versionCode 15) and
install it **over** an existing Preview. Do not uninstall or clear app data.
Confirm the approved mosque and source SHA-256 are preserved, and check:

- Classic dark restores the former emerald/charcoal style by default. Display options → Appearance → Material You follows system light/dark and Android 12+ wallpaper colours.
- Yesterday/Today/Tomorrow segmented selection and its live countdown policy.
- Compact/Standard/Detailed, display toggles and 12/24-hour time format.
- Timetable browsing, date/month lookup and full-year scrolling.
- Review/reject a PDF without accidentally replacing the approved source.

Material Components is packaged inside the offline APK. The app still makes
no network requests and requires no extra runtime permissions.

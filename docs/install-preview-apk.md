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

Download the newer Preview APK from this repo's successful GitHub Actions run.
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

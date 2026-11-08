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

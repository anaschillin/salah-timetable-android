# Android release build

The production application ID is `salah.timetable.com`. Its storage is independent of Preview and earlier installations. Keep the original PDFs to import on a new installation. Both variants target API 36 and support API 26 and later.

## Build without production credentials

Use JDK 21 for Android 16 Robolectric tests, Gradle 8.13 and the Android SDK described in the [README](../README.md#build-and-testing).

```sh
gradle --no-daemon :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease \
  :app:testReleaseUnitTest --tests '*Android16ReleaseTest' --tests '*YearRetentionTest'
python3 scripts/verify_privacy.py
python3 scripts/verify_release.py
```

The unsigned verification APK is `app/build/outputs/apk/release/app-release-unsigned.apk`. It has debugging disabled, uses R8 with optimized defaults and shrinks resources. The release build excludes Bouncy Castle PQC resources and checks that no PQC classes survive optimization. Only Preview includes the update UI, background job and install provider. The one optional PDFBox JPEG 2000 decoder warning is scoped to that image class. The importer still requires selectable text.

The APK checks use build tools 35.0.0 under `ANDROID_HOME`. They check both package IDs and SDK levels, the release debug flag, permissions, update components, DEX content and release resources. The release-source Android 16 tests cover the synthetic text PDF, Back, keyboard and cutout insets, and navigation at phone and tablet widths. They also check the Ramadan provider registration and render the saved Suhoor and Iftar values from a synthetic PDF table headed “Sehri Ends”.

## Optimized emulator check

The separate `releaseSmoke` build type copies release settings and uses the same offline code, resource shrinking and R8 rules. Its manifest marks it test-only. It uses the existing public test signer with the isolated `salah.timetable.com.smoketest` ID. The production APK stays unsigned in CI. The workflow never publishes the emulator package.

On a fresh, disposable English Android 16 emulator with no other emulator attached, run the following from the repository root. The script changes that emulator's display settings and imports only the fictional PDFs in `samples/`.

```sh
gradle --no-daemon :app:assembleReleaseSmoke
adb -e install -t app/build/outputs/apk/releaseSmoke/app-releaseSmoke.apk
python3 scripts/release_smoke.py
```

The check uses the Android file picker, approves the 14 sample dates, relaunches the app, verifies the source fingerprint and exercises Back and resizing. It also opens Month → Fasting, checks 16 missing November dates and confirms that the November-only sample has no saved dates during calculated Ramadan. On the tablet layout it imports the same PDF for a second masjid, switches to it, verifies the selection survives a restart and returns to all 14 primary dates. It then adds a different 14-page annual layout, checks the 28 March warning before approval, switches to the new masjid and verifies 365 dates after restart. Returning to the primary masjid must still show its 14 dates. The CI screenshots contain synthetic data. The signed production package still needs its own installation and import check before distribution.

## Owner-managed signing

Use a trusted machine with an existing private keystore outside the checkout. Set the four environment variables from a private secret store. Never put their values in Git, chat, logs or command arguments.

| Environment variable | Purpose |
| --- | --- |
| `SALAH_RELEASE_STORE_FILE` | Absolute path to the keystore |
| `SALAH_RELEASE_STORE_PASSWORD` | Keystore password |
| `SALAH_RELEASE_KEY_ALIAS` | Signing key alias |
| `SALAH_RELEASE_KEY_PASSWORD` | Signing key password |

Run `gradle --no-daemon -PsignRelease=true :app:assembleRelease` on that machine. Signing is explicit. Missing settings and the public Preview certificate are rejected. CI also checks that enabling signing without a keystore fails before an APK is built. Normal CI has no production credentials and does not publish a production app. Use `apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk` and compare the certificate fingerprint with the owner's record. Archive the matching R8 mapping privately.

## Before distribution

- Test selecting a trusted local PDF in the optimized app. Check the year, published dates, representative times and fingerprint. Approve, restart and check the saved dates. Reject a second import and verify the first is unchanged. Validate an in-place upgrade with two approved years. Add a second masjid with overlapping dates and verify isolated switching, deletion and pinned widgets.
- On Android 16, check system bars, display cutouts, keyboard, widgets and Back on a phone and a tablet. Verify navigation survives a resize and returns from Settings to the prior destination.
- Complete the [source audit and parser security review](implementation-roadmap.md) before public distribution.

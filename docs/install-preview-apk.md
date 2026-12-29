# Install and update the Preview APK

**Do not uninstall Salah Timetable or clear its app data to install an update.** Doing so deletes locally approved timetable data.

The test build is **Salah Timetable Preview**, application ID `io.github.anaschillin.salah.offline.preview`. It can be installed alongside the separate `io.github.anaschillin.salah.offline` application. Each has its own private SQLite database; on first installation of Preview, select and approve the original PDF within Preview itself. Do not delete your other installation unless you explicitly choose to.

## Download and install

Successful same-repository `feature/*` PRs into `main` automatically publish a test prerelease when both the version code and name increase relative to the base and that version has not already been released. Repeated commits at the same released version only produce CI artifacts; increment the app version for a new device-test build. A manual fallback remains in **Actions → Android CI / Preview Release → Run workflow**, selecting a trusted feature branch and enabling **Publish signed testing APK**. It also prevents duplicate versions. The in-app updater continues to discover prereleases in the existing format.

1. Open [GitHub prereleases](https://github.com/anaschillin/salah-timetable-android/releases) in a browser signed into an account with repository access.
2. Select the successful build for the intended branch/commit; download `salah-timetable-android-preview.apk` from Assets. The release includes a SHA-256 checksum. Alternatively, download the `salah-timetable-preview-apk` CI artifact and extract its ZIP.
3. Open the APK using Android's system installer. Choose Update when offered for the existing Preview application.
4. Cancel and report any signing or installation conflict; do not uninstall an existing app to work around it.

Android requires the same package ID and signing certificate for an in-place update, with a non-downgraded versionCode. The Preview uses a pinned test-only certificate, so compatible upgrades preserve the database and settings. Increasing versionCode alone cannot repair a signing mismatch.

## Optional automatic Preview updates

Install the updater-enabled Preview manually once, over the existing installation. Open **Settings → App → App updates** (also available before import), then choose **Enable automatic checks and downloads**. The private repository requires a GitHub fine-grained personal access token restricted to this repository with Contents: Read-only. Enter it only on the phone. It is encrypted using Android Keystore and excluded from backup. Do not use an account-wide token, send it in chat or commit it.

The app checks daily on launch and via best-effort Android background scheduling, downloads only newer Preview releases from this repository, verifies the released SHA-256, package identity, pinned and installed signer and newer version code. Tap **Check now** to see a spinner during checking and any download/verification. Reopening App updates during the same operation shows its progress instead of starting a second check. **Close** hides the dialog without cancelling the opted-in work; **Disable updates** still revokes the token and cancels scheduled checks. When an open progress dialog finishes with a verified update, it immediately shows a single **Update available** dialog with the installed version, new version and **Install update** / **Later** / **Options**. A successful automatic download offers the same dialog once per version in the foreground; Later or Back dismisses it without deleting the APK or disabling updates. Reopen App updates to install later or choose Options for Check now, disable and browser links. If no update is available or checking fails, the status menu reports that outcome instead. Install re-verifies the exact offered APK. If Android requires allowing installation from this app, it opens the system setting and resumes the same consent on return when granted and the activity is still alive; otherwise reopen App updates. Android always presents system confirmation. No silent installation. Job delivery can be delayed and is scheduled again when the app opens after reboot. Disable updates to cancel scheduling, delete stored credentials and downloaded APK. The manual browser path is always available.

The Preview certificate is public test-only; it does not establish publisher authenticity independently. Trust relies on the authenticated GitHub repository and HTTPS. Never enable automatic Preview updates against an untrusted repository or use the public test certificate for production. Production builds remain offline.

## Verify in-place upgrades

Before upgrading, open the existing Preview and note the mosque, source fingerprint, coverage, daily prayer times and display options. Do not delete the approved timetable.

After upgrading:

- Confirm the installed version and version code match the intended build.
- Check that the dashboard opens without requiring PDF reimport, with identical mosque, source SHA-256, date coverage, published times and display preferences.
- Verify Today/Yesterday/Tomorrow, independent live event transitions, Friday Jumu'ah labels, 12/24-hour formatting and midnight/resume. Check that the next Jamaat has a single rounded full-row highlight (including Fajr context), time cells have no redundant Next labels, a different next Beginning has accent-coloured text without its own pill, and non-live days have no selected row.
- Confirm the Today and Timetable navigation stays fixed while scrolling, Settings Back returns to the selected day or timetable date, and screen rotation or split-screen resize retains the destination. Test the side rail on an expanded window and larger system font sizes.
- Check System, Emerald, Ivory, Midnight, AMOLED and Dynamic appearance, widget inheritance and overrides, compact/standard/detailed display, date/month lookup, full-year scrolling and PDF review/rejection.
- Verify existing widgets, manual refresh, resize, next/past highlighting and tap-to-open; distinguish widget snapshots from dashboard live countdowns. Open Settings → Home-screen widgets → Manage widgets, open all six configuration screens (especially the large daily timetable), configure two instances differently, cancel an edit, resize, reboot and confirm the choices persist independently. Existing instances should keep their default appearance until edited. Test each strip content choice, including both times with independent status markers, 12-hour format and narrow fallback. Resize the same strip from 4×1 to 4×2 and back; verify labels and times grow/shrink within readable type limits, without clipping, excessive unused space or neighbouring numbers visually joining. Check the square time has breathing room and upcoming/daily headings remain subordinate to times. Toggle the mosque name and countdown off/on on compact and expanded widgets, and compare the remaining text and body height; ensure the published date remains. Check the header and date with a long mosque name at minimum and resized widget sizes; ensure the refresh control and published times are still readable.

- For the updater, check both manual and automatic completion, installed/new version and Install update on the same dialog, Later and reopening, unchanged/missing/failed update, Close during checking, Options → disable, return from unknown-app installation settings (grant and deny), Android installer cancellation and successful in-place upgrade. Ensure no duplicate dialogs or installation without consent.

CI verifies the package ID and signing certificate; tests cover SQLite persistence. Physical upgrade/data-retention verification is required before claiming it has passed.

## Security limitations

The pinned Preview key is deliberately public and **not secret**. Anyone with it could sign packages under the Preview app ID. Only install builds you trust from this repository; never distribute these as production or Play Store releases. Production requires a separately managed private signing key and reviewed migration/release process. The app does not extract another application's data.

The production app has no network access. Preview uses network and package-install capabilities only for explicitly enabled updates. Neither variant sends timetable data, uses telemetry or requests broad storage access. See [README](../README.md) for the full privacy and security contract.


For My Mosque, verify the obsolete Style selector is absent and existing settings are retained. Test Both, Beginning and Jamaat; the whole next prayer is automatically shaded. At full 360×235dp, 4×2 and wide 4×1, verify all five named prayers, their selected time rows and aligned rail, including all ten times in Both. The full, medium and vertical reflow timetable must not repeat the highlighted prayer in a next-event headline; the freed space goes to the table, with refresh and future date preserved. Only a host that cannot fit readable timetable data displays a next-event summary. Resize from 4×3 to 4×1 and back; confirm no clipped header or times and no unlabeled rail. Include smaller system font and Compact typography, after-Isha date at 4×1, narrow/tall reflow and narrow next-event fallback. Check resize, refresh, explicit sample/date, after-Isha tomorrow rollover, missing coverage, Friday, 12/24-hour, theme overrides and text scaling. Check Monday 28 Dec 2026 samples at 00:59, 06:30, 07:01 and 18:16 against the approved timetable. Confirm the rail is approximate snapshot progress, not a live clock.

For the Salah dashboard widget, add a 4×4 placement; tap its header/settings gear to open the correct instance, test independent beginning/Jamaat daily-table and filmstrip modes, test each module independently, all enabled, all disabled, the **Use next times and timetable** preset (save and cancel), shrinking to a labelled compact view, growing again to restore exactly the saved sections, separate estimate on/off, both-time filmstrip, future event dates and two instances with different configurations. Check separate 48dp settings/refresh actions do not obscure any prayer content. Verify text growth and no clipped labels on the actual launcher.

For widget typography acceptance, choose Compact, Balanced, Large and Extra large on each placed widget, compare the live preview with the Samsung launcher, then save distinct sizes for two instances. Resize and hide content to verify refitting rather than clipping; larger settings may be constrained by small host bounds.

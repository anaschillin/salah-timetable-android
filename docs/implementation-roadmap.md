# Salah Timetable Android — implementation roadmap

This living backlog tracks outstanding improvements to the standalone, offline published-mosque-timetable application. Current implemented behaviour is described in [README](../README.md) and the [dashboard reference](android-dashboard.md). See the [widget enhancement roadmap](widget-enhancement-roadmap.md) for widget-specific work.

The [design baseline](design-baseline.md) governs UI work. The [adaptive app and widget design proposal](adaptive-design-proposal.md) records research and recommended sequencing; all new features and dependencies are proposals until separately scoped.

## Open milestones

| ID | Scope | Acceptance gate |
| --- | --- | --- |
| A1 | PDF source validation and security audit | Independently compare all fields and dates with the approved annual source; review parser CVEs, resource exhaustion, sandbox/time-limit design and dependency supply chain before public distribution. |
| A2 | Source adapter improvements | Preserve Istewa, distinguish published Maghrib Jamaat/Iftar from sunset, and review Ramadan, annual/monthly and successive-year layouts. Add explicit fixtures, reject ambiguity and require approval before replacing rows. |
| A3 | Adaptive app shell and design system (high priority proposal) | Agree original Today-first app design, shared semantic colour/type/spacing tokens, adaptive bottom bar/rail, existing date tabs, browser, modes and shared System/Emerald/Ivory/Midnight/AMOLED/Dynamic palette. Physically validate the theme system independently of layout changes. Add destinations only when their feature ships; verify accessibility, window/font scaling, state restoration and data retention. Preserve Views/RemoteViews; evaluate incremental Compose only with approved scope. See [design proposal](adaptive-design-proposal.md). |
| A4 | Widget enhancements | Follow the [widget enhancement roadmap](widget-enhancement-roadmap.md) for timing, freshness, variants, configuration, accessibility and lock-screen feasibility. |
| A5 | Salah/Jamaat reminders | Coordinate with widget backlog W9; opt-in per event, offsets, channels and lock-screen privacy. Review permissions and verify scheduling, denial, revocation, timezone, battery, reboot, deletion and missing coverage. |
| A6 | Fajr and Tahajjud alarms | Separate opt-in alarms with configurable offsets and snooze; use derived last-third times only when valid. Verify exact-alarm capability and policy; no guaranteed delivery or silent fallback to wrong times. |
| A7 | Multi-source and multi-mosque storage (high priority proposal) | Lossless versioned SQLite migration for multiple mosques, source revisions and successive years; transactional approved import, renewal/coverage checks and audited Ramadan overrides. Primary/secondary selection, explicit temporary Holiday mosque with timezone and expiry, per-widget fixed/follow-active selection; no automatic GPS switching or mixed sources. Optional local share/export via Android picker. Verify migration, missing coverage, travel/return, widget independence and provenance. |
| A8 | Additional application modes and Ramadan (high priority for seasonal mode) | Monthly calendar, kiosk mode, vetted local backgrounds; approved Ramadan override on covered dates, manually selectable mode, clear Sehri end, Fajr, sunset and published Iftar/Jamaat distinctions, optional valid night endpoints. No invented times or assumed local moonsighting. Verify before/during/after Ramadan, conflicting source rejection and missing coverage. |
| A11 | Wear OS companion (high priority proposal; separate PRs) | Review a local-only transfer approach and dependency/privacy impact first; then implement an offline watch timetable, tile and complications against approved published values. Validate disconnected use, revision/expiry/deletion, Friday, midnight, timezone, battery and physical watches. No cloud or new permission without separate approval. |
| A9 | Longer-term options | Qibla compass with sensor accuracy, optional tracking only after core reliability and explicit local prayer calculation fallback only if separately approved and clearly differentiated from published values. |
| A12 | Quran reader and exact-line bookmarks (high priority proposal) | Choose and proofread a licensed 13-line IndoPak edition, verify matching font/script/layout rights, preserve page/line and verse/word anchors, exact line selection, multiple local bookmarks, resume after process death and rotation, search/index, RTL and accessible zoom; no reflow presented as fixed Mushaf. |
| A13 | Offline Duas and adhkar (medium priority proposal) | Reviewed licensed content with Arabic, optional translation/transliteration, references, sourced counts, local favourites and continuation; test RTL/accessibility and no network. |
| A14 | Salawat and FCPM (medium priority proposal) | Private local reading/counter and explicit external official link; confirm partner rights/API and consent before any content import, pledge submission or online stream. No inferred integration. |
| A15 | Nearby masjid directory (medium priority proposal) | Evaluate licensed offline directory and manual locality search first; optional on-demand coarse/foreground location and directions only with separate permission/privacy approval. Distinguish directory entry from an approved timetable; denial and offline fallback work. |
| A16 | Quran audio player (medium priority proposal) | Local licensed/user-imported recordings, reciter/riwayah/source metadata, integrated player and resume/queue/repeat; only verified ayah timestamps permit highlighting. Background playback, downloads or streaming require separately approved permission, rights and privacy decisions; verify audio focus, lock screen and offline mode. |

## Architecture and constraints

- Approved PDF rows and mosque IANA timezone are the source of truth. Never infer Jamaat values or fill missing dates with guesses. Separate derived Islamic night/Hijri guidance from source data.
- Production has no INTERNET or automatic updates. Preview-only opt-in APK updates are available and described in the installation guide; no broad storage permission, ads, analytics, accounts or cloud backups. Widgets read private data only. Any alarm, notification or reboot permissions require explicit scope review and updated privacy tests before implementation.
- Preserve app ID, Preview test certificate and database; increment version code for independently testable code changes. Confirm installation over the existing Preview preserves data.
- Keep separate feature PRs. Use PR CI for merge validation and automatic signed preview prereleases for new versions on trusted same-repository feature PRs. Prevent duplicate version publication; retain manual dispatch as a fallback. Merge only after CI, relevant physical-device acceptance and approval.
- Verify source coverage, missing/stale/disabled states, responsive screen sizes, font scaling, timezone boundaries, midnight, Friday and DST. Do not silently substitute data.
- The source parser security assessment and full source audit are public-release blockers.

## Backlog maintenance

Follow [AGENTS.md](../AGENTS.md): review this document and the widget roadmap for each task, capture valid new ideas with priority and acceptance criteria, and retire completed backlog items after their acceptance gates are met. Keep the current feature reference in README and topical docs instead of maintaining historical release summaries here.

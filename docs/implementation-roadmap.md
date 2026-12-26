# Salah Timetable Android — implementation roadmap

This living backlog tracks outstanding improvements to the standalone, offline published-mosque-timetable application. Current implemented behaviour is described in [README](../README.md) and the [dashboard reference](android-dashboard.md). See the [widget enhancement roadmap](widget-enhancement-roadmap.md) for widget-specific work.

## Open milestones

| ID | Scope | Acceptance gate |
| --- | --- | --- |
| A1 | PDF source validation and security audit | Independently compare all fields and dates with the approved annual source; review parser CVEs, resource exhaustion, sandbox/time-limit design and dependency supply chain before public distribution. |
| A2 | Source adapter improvements | Preserve Istewa, distinguish published Maghrib Jamaat/Iftar from sunset, and review Ramadan, annual/monthly and successive-year layouts. Add explicit fixtures, reject ambiguity and require approval before replacing rows. |
| A3 | Material 3 Expressive polish | Retain Classic and Material You and compact/standard/detailed layouts; review responsive typography, shapes, hierarchy, contrast and accessibility. Use the reference prayer app’s information hierarchy and flexibility as inspiration while retaining a distinct Salah Timetable visual identity and offline semantics. Use stable native APIs; no wholesale rewrite without separate approval. |
| A4 | Widget enhancements | Follow the [widget enhancement roadmap](widget-enhancement-roadmap.md) for timing, freshness, variants, configuration, accessibility and lock-screen feasibility. |
| A5 | Salah/Jamaat reminders | Coordinate with widget backlog W9; opt-in per event, offsets, channels and lock-screen privacy. Review permissions and verify scheduling, denial, revocation, timezone, battery, reboot, deletion and missing coverage. |
| A6 | Fajr and Tahajjud alarms | Separate opt-in alarms with configurable offsets and snooze; use derived last-third times only when valid. Verify exact-alarm capability and policy; no guaranteed delivery or silent fallback to wrong times. |
| A7 | Multi-source and multi-mosque storage | Versioned SQLite migration for multiple mosques and successive years, transactional import and approval, renewal warnings, coverage checks, audited Ramadan overrides and optional local share/export via Android picker or chooser. |
| A8 | Additional application modes | Monthly calendar, kiosk mode, vetted local backgrounds and Ramadan details; preserve current offline defaults and source semantics. |
| A11 | Wear OS companion (high priority proposal; separate PRs) | Review a local-only transfer approach and dependency/privacy impact first; then implement an offline watch timetable, tile and complications against approved published values. Validate disconnected use, revision/expiry/deletion, Friday, midnight, timezone, battery and physical watches. No cloud or new permission without separate approval. |
| A9 | Longer-term options | Qibla compass with sensor accuracy, optional tracking only after core reliability and explicit local prayer calculation fallback only if separately approved and clearly differentiated from published values. |


## Architecture and constraints

- Approved PDF rows and mosque IANA timezone are the source of truth. Never infer Jamaat values or fill missing dates with guesses. Separate derived Islamic night/Hijri guidance from source data.
- Production has no INTERNET or automatic updates. Preview-only opt-in APK updates are available and described in the installation guide; no broad storage permission, ads, analytics, accounts or cloud backups. Widgets read private data only. Any alarm, notification or reboot permissions require explicit scope review and updated privacy tests before implementation.
- Preserve app ID, Preview test certificate and database; increment version code for independently testable code changes. Confirm installation over the existing Preview preserves data.
- Keep separate feature PRs. Use PR CI for merge validation and automatic signed preview prereleases for new versions on trusted same-repository feature PRs. Prevent duplicate version publication; retain manual dispatch as a fallback. Merge only after CI, relevant physical-device acceptance and approval.
- Verify source coverage, missing/stale/disabled states, responsive screen sizes, font scaling, timezone boundaries, midnight, Friday and DST. Do not silently substitute data.
- The source parser security assessment and full source audit are public-release blockers.

## Backlog maintenance

Follow [AGENTS.md](../AGENTS.md): review this document and the widget roadmap for each task, capture valid new ideas with priority and acceptance criteria, and retire completed backlog items after their acceptance gates are met. Keep the current feature reference in README and topical docs instead of maintaining historical release summaries here.

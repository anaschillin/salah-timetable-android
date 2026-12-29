# Home-screen widget enhancement roadmap

## Scope

This living backlog tracks pending home-screen widget improvements. Current widget behaviour is described in the [dashboard reference](android-dashboard.md). Items below are proposals or outstanding work, not claims of implemented features. All work must preserve the app's offline, published-mosque-timetable approach. Refer to the [overall implementation roadmap](implementation-roadmap.md) for non-widget milestones and the [design baseline](design-baseline.md) for mandatory design standards; see the [adaptive design proposal](adaptive-design-proposal.md) for the researched responsive widget family and concrete layout acceptance targets.

## Prioritized backlog

| ID | Enhancement | Priority | Suggested follow-up PR |
| --- | --- | --- | --- |
| W1 | Event-driven refresh and automatic prayer transitions | High | Widget timing and reliability |
| W2 | Live next Salah/Jamaat countdowns | High | Live widget countdowns |
| W3 | Stale snapshot, missing coverage and renewal guidance | High | Widget timing and reliability |
| W6 | Per-widget appearance and content options | High | Widget customization and physical acceptance |
| W12 | Configurable all-in-one dashboard widget | High | Modular dashboard physical acceptance |
| W13 | Prayer timeline widget (implementation preview; acceptance pending) | High | Phase 2C native/physical verification |
| W11 | Circular countdown and optional prayer icons/progress | High | Separate widget variant after W6 |
| W7 | Sunrise, calculated Hijri date and Friday context | Medium | Widget customization |
| W8 | Responsive layout policy, readable typography and accessibility | High | First widget design PR, then every subsequent PR |
| W9 | Local prayer reminders | Medium | Optional reminder scheduling |
| W10 | Lock-screen widget feasibility | Later | Separate device/platform feasibility PR |

**Current visual acceptance:** the owner approved the merged upcoming/filmstrip and shared theme preview, reporting correct per-widget and app theme behaviour. Detailed measured launcher resizing, large fonts, stale/rollover and alternate-launcher checks remain open. Dashboard compact/full restoration, preset and header hit areas are the next physical-device acceptance scope; square and further filmstrip role budgeting remain follow-ups.

### W1 — Event-driven refresh and automatic transitions

Validate the permission-free inexact scheduling implementation on physical launchers. Reuse the existing approved timetable model; keep next Salah and next Jamaat independent. Exact transition delivery is not guaranteed.

- Determine the next relevant published event or mosque-local midnight, whichever occurs first. Recompute on delivery using current time and approved data, not cached target assumptions.
- Investigate Android-supported scheduling mechanisms and their delivery, battery and permission constraints before choosing one. Prefer permission-free, inexact scheduling where practical; exact alarm access is a separate opt-in decision, not assumed as part of this roadmap.
- Recalculate after import/replacement/deletion, settings or timezone changes, clock changes, device reboot where supported and necessary, and widget add/remove/resize. Cancel obsolete schedules when no widgets remain. No idle wakeups or foreground service; best-effort one-shot minute refreshes are requested only when an upcoming or square countdown widget exists and the screen is interactive; My Mosque additionally requests a best-effort 15-minute refresh while installed. Reboot rescheduling without a boot permission depends on the launcher or app being restarted.
- Handle delayed or skipped callbacks, Doze, Samsung battery restrictions, DST gaps/overlaps, day rollover and end-of-coverage. After Isha, show tomorrow's published Fajr only if the next civil day's row and event are known.

**Acceptance:** transition each event independently; stale callbacks cannot restore obsolete values; Friday/next-day rollover and changed Jamaat times use the approved row. Device tests show actual scheduling behaviour rather than promising exact or guaranteed refresh. No new permission without review and privacy-CI coverage.

### W2 — Live countdowns

- Validate the approximate hours/minutes (e.g. `in ~18 min` or `in ~1 h 25 min`) Jamaat countdown and explore reliable live countdown alternatives. Show the published event date explicitly when not today; normal headers omit the timestamp, while the estimate remains labelled and read failures expose the last successful refresh if known.
- Investigate native RemoteViews Chronometer countdown support (including launcher/API differences) and use a monotonic time base where appropriate. Do not run per-second app background jobs. Validate how counters behave when clock/timezone changes, the display sleeps or the launcher delays refreshing.
- Integrate with W1: a countdown must stop or transition safely when a target is reached. Never display a negative countdown, continue counting an expired event as upcoming, or imply a new event if its published value is unavailable. If reliable rollover cannot be achieved, retain static times and an honest snapshot label.
- Consider non-colour-only urgent emphasis in the final 10 minutes (e.g. amber and a label), with adequate contrast; make this optional.

**Acceptance:** verify before/at/after target, overdue refresh, midnight, DST, time changes, missing/expired data, screen-off/resume, manual refresh, 12/24-hour preference, and Samsung/stock Android launcher behaviour. Countdown urgency must stay meaningful under large text and accessibility settings.

### W3 — Stale snapshots and timetable coverage

- Differentiate a stale rendered snapshot from missing/expired approved source coverage and from storage/read failures. A local annual PDF is not inherently stale merely because it was imported months ago.
- Verify the conditional last-successful timestamp and retry on read failures. Investigate missed-refresh detection and ways to signal a stale host snapshot without relying on app execution. Investigate host-side expiry limitations: if background execution is suspended, do not promise that a stale banner appears automatically.
- For missing days or source expiry, show no approved times and open the app to review/import a new PDF. Consider an opt-in renewal warning before coverage ends, based on actual coverage rather than elapsed time since import.

**Acceptance:** simulate missed refresh, date change, failed database load, deletion, replacement, expired annual coverage and missing internal dates. Never silently fall back to fabricated prayer times.

### W6 — Per-widget appearance and content settings

- Physically validate the native configuration screen, launcher reconfiguration (where supported), in-app picker and bounded RemoteViews image preview. The daily widget configuration previously closed on a physical Samsung device; confirm the configuration opens, including large launcher dimensions, and settings remain usable if preview rendering fails. Confirm independent theme settings (inherit app, system, Ivory, Emerald, Midnight, AMOLED, Dynamic), mosque heading for supported layouts, optional estimate and past dimming, and per-strip Jamaat-only, beginning-only and combined content. Check independent event markers and readable both-time 12-hour/24-hour modes at minimum and stretched sizes. Check cancel, save, add/remove, restart, upgrade and invalid/unbound widget IDs. Saved preferences preserve existing placements; My Mosque uses the newly specified Both and Midnight defaults where a placement has no saved preferences. Physically check the new Compact/Balanced/Large/Extra large typography options on each widget, including live preview, individual persistence, monotonic growth where space allows, minimum/expanded hosts and upgrade from placements without a saved typography setting.
- Palette acceptance: owner confirmed app inheritance and independent widget schemes in Preview; CI covers fixed contrast and legacy preference mapping. Remaining physical checks include app/browser rendering, Dynamic wallpaper updates, older-device fallback, font scaling and preference persistence. Follow-up proposals: rounded corner and background opacity controls after wallpaper contrast review, selectable Salah/Jamaat focus, optional content/prayer selection and date display (never hide a required future event date). Test narrow sizes and system/display font scaling before shipping.
- Keep all options local; no external image downloads or networking. Preserve the app-wide 12/24-hour setting by default. Mosque selection depends on multi-mosque storage.

**Acceptance:** independent widget instances retain chosen settings after restart and APK upgrade; existing widgets render after upgrade; cancel leaves preferences unchanged, deleted instances are cleaned up, invalid settings fall back safely, contrast and fit remain acceptable across all themes. Physically verify the configurator on Samsung and another supported launcher where available.

### W12 — Configurable dashboard widget

- Keep existing standalone widgets; provide one larger dashboard with optional next Salah/Jamaat, countdown, five-prayer filmstrip and timetable modules, using one shared header.
- Fit text to measured bounds and redistribute layout weights when sections are disabled. Validate the opt-in next-times + timetable preset, separate estimate line, and compact representation that preserves the configured choices and restores them on growth. Confirmed new placements default to the simpler preset only after establishing reliable new-vs-existing placement identification; existing placements and unsaved legacy defaults must remain unchanged. Retain per-instance settings and handle all-off explicitly. Put the section switches first, add direct configuration from the header, and support independent daily table and strip time-column selection. Hidden columns redistribute horizontal space.

**Acceptance:** verify existing configured and unsaved placements retain their module masks across upgrade, confirmed new placements use next times + daily timetable, uncertain IDs keep the legacy fallback, and deletion/recreation does not alter other instances; verify each toggle, all combinations, staged preset Save/Cancel, auto compact-to-full resizing without altering saved settings, estimate space reclaimed, non-overlapping action targets, 12/24-hour, future dates, long mosque names, theme and independent instances on Samsung and another launcher; review native visual artifacts before recommending an APK.

### W13 — Prayer timeline widget

- My Mosque revision: retain the existing provider and per-instance settings. Use one automatically highlighted timeline with an exact five-column grid and vertical five-row reflow on narrow roomy hosts; ignore the obsolete style preference. Both (default) follows Jamaat, showing the same prayer’s beginning; single-time modes use their own focus. Timeline has equally spaced markers aligned to the native text columns; the active interval alone is time-proportional, with fixed published gaps and a rounded remaining-time label. Highlight the whole next prayer rather than adding a second style selector.
- Full 360×235dp, medium and vertical reflow variants remove the duplicated next-event hero, preserve mosque/date/as-of and refresh, and allocate the recovered space to larger, fitted time typography and a bounded prayer group, not full-height highlights. Medium 4×2 grids use top-aligned metadata, time-first row budgets and clearer rail markers; full grids retain centred placement. Short 4×1 surfaces use a centred timetable-first strip, preserving exact selected rows and named rail markers, explicit future date and side refresh. Single-time short grids combine the date/countdown, refresh and mode label in a single 48×48dp side action to reclaim the previous 32dp gutter; Both and narrow fallback retain separate refresh. Only a truly constrained host uses a readable next-event summary without the unlabeled rail. Owner reported stretched highlights, small text and rail against the edge at 4×1/4×2; verify these sizes independently with Beginning-only, Jamaat-only, Both, small font and Compact typography. Measure physical time sizes, rail top and highlight bottom inset and bounded group height with synthetic 360×64→74dp and 360×150→162dp hosts; measure the left action, increased prayer-cell width, top-aligned 4×2 header and exact 360×162dp responsive alternative; confirm actual Samsung launcher placement before acceptance. Android 12+ responsive variants preserve reported portrait/landscape pairs and supplement stale or incomplete bounds with resize and inset-safe alternatives. Use a distinct native medium layout, including wide hosts over 220dp high. Owner reported the Balanced settings preview differs from the Samsung launcher at 4×2; compare the new local reported-size/orientation/font-scale diagnostic and native host selection at 392×176dp, 376×160dp inset-safe, 720×106dp landscape and 440×230dp wide medium. Native size-selection checks cover portrait, inset-safe, landscape and wide medium layouts. Owner device screenshots confirm all three 4×1 modes display the selected values and the 4×2 mosque header now sits near the top, with Large typography working. Final 4×2 refinement: reduce the visible metadata-to-rail gap within the existing 48dp refresh target, tighten the labelled rail to 22dp where the label metrics fit, reclaim unused optional rail-label budget for larger name/time rows, and preserve deliberate bottom inset and bounded highlight. Test Balanced and Large on 360×150dp reported rendered at 360×162dp, and at exact 360×162dp in all three modes; retain future-date and large-system-font 12-hour checks. Recheck the refined 4×2 at both presets and the unchanged 4×1 on Samsung before merge; actual launcher dp remain unmeasured. Preserve configured themes and use Midnight for new defaults. After focus Isha, show tomorrow’s date and values; unknown coverage shows an explicit refresh prompt. Best-effort 15-minute inexact cadence plus published boundaries; no exact-alarm permission.
- **Acceptance:** verify the four owner sample times (28 Dec 2026), all three time modes with automatic whole-prayer emphasis, legacy preferences without a style selector, both formats, compact and enlarged system text, all typography preferences, narrow vertical reflow, Friday, missing/future coverage, native full/compact/minimum images, aligned rail, whole-column shading, saved settings, reapply, actual 4×1 smaller than reported, and the native host selecting a compact variant from stale tall options during resize. Verify 4×1 displays five named prayers and both selected time rows on a sufficiently wide host. Verify full, medium and narrow vertical timetables show no duplicate next-Salah/Jamaat heading, all selected times remain visible, reclaimed height expands the prayer rows, and tomorrow’s date is retained, including the complete second timestamp/date line at 286×130dp (verify the native parent bounds and rendered ink, not just the text value). Only the genuinely constrained fallback shows the next event. Verify physical launcher and refresh before merge. Optional dashboard integration remains deferred.

### W11 — Circular countdown, icons and progress

- Design an original circular next-event countdown widget, with optional simple prayer icons and an event-progress indicator. Choose a clearly defined interval from actual published events, not an inferred Jamaat or fabricated prayer window.
- Reuse approved data and W2 expiry constraints. Prefer native host rendering with static snapshot fallback; no per-second background tasks, new permission or copied artwork.
- Consider optional icons and a progress treatment for existing widgets only where space/contrast tests support them. The supplied square-widget concept suggests a five-point chronological indicator; investigate it as an opt-in variant with explicit elapsed-time semantics, not a prayer-completion tracker. Preserve the existing refresh action.

**Acceptance:** measured native renders for square and stretched bounds, missing/expired data, 12/24h, Friday and midnight rollover; no negative or falsely live countdown or invisible label. Physical launcher and battery tests before merge. Watch companion is tracked separately in [A11](implementation-roadmap.md).

### W7 — Additional timetable context

- Validate published Sunrise and Friday Khutbah sublabels at compact/expanded sizes; hide absent values. Add only reviewed Khutbah source adapters where an explicit column exists. Neither field is a prayer beginning or Jamaat.
- Optional Hijri date or separate Hijri widget, explicitly labelled calculated if derived from the existing Hijrah calendar. Do not imply a printed or local moonsighting date unless that data source is genuinely supported.
- Continue correct Friday Jumu'ah labelling and use the published midday Jamaat rules. Display a Khutbah time only if explicit source support is introduced and validated; do not derive it from Dhuhr or Jumu'ah.
- In an expanded upcoming view, consider the following published event, including tomorrow's time when it differs. Don't squeeze additional content into the smallest widgets.

**Acceptance:** correct Friday and non-Friday rows, source provenance, missing values, next-day changes and selection of optional fields; no fabricated Khutbah, Sunrise, Hijri source or Jamaat values.

### W8 — Accessibility and responsive layout

- Owner-reported detached Sunrise and cluttered headers (implementation preview; acceptance pending): retain fitted metadata and refresh controls; embed Sunrise inside Fajr, Khutbah inside Jumu’ah, and omit optional context rather than detach it. Remove daily table column headings and current-day strip mode/date headings; preserve accessible field descriptions and explicit future dates. Group the next filmstrip prayer name and time(s) in a single outline in all modes; in both mode retain a distinct Beginning caret if the next events differ. Validate current/next-day date, 12/24h, past state, compact/expanded layouts, missing context, Friday, large fonts and actual Samsung launcher screenshots. Verify readable text, no detached footer, no header gap, one grouped selection, and no overlapping refresh target.

- Verify the spacing regression reported on Samsung: square and remaining strip date/action headers need breathing room; long mosque names must wrap or ellipsize without losing the published date or obstructing the 48dp refresh target. Native tests should cover minimum and default sizes, equal upcoming time typography and ordering, and centered, evenly distributed strip cells; physical launcher retest is pending.
- Recheck the reported Samsung 4×1 and 4×2 filmstrip readability regression: the previous native-autosize preview failed CI. Validate explicit dimension-fitted peer fonts, smaller resize minima, modern size-specific RemoteViews, legacy orientation pairs, and actual growth/shrink-back after resize callbacks in all modes, including 12-hour values. Audit the upcoming, daily and square widgets for equivalent resize behavior, minimum bounds, 12-hour values and larger text. Physical 4×1 readability and 4×2 scaling remain acceptance gates. Specifically recheck the reported crowded filmstrip values, disproportionately large square time, label hierarchy and daily table headings on the Samsung launcher. Require visible ink gaps between neighbours, bounded role-specific typography and usable growth on larger sizes, including dashboard modules. Check adaptive balanced typography against the latest Samsung screenshot, the smaller filmstrip refresh glyph and inset dashboard highlight row. Verify that optional content is removed from sizing budgets: table and square headers, absent Sunrise/Khutbah rows, inline countdown labels, square countdown line, single-time strip rows. Required date and status remain visible; compare measured bounds and font sizes with options enabled and disabled.
- **W8 roomy-host typography regression:** owner-approved v0.2.50 screenshots showed undersized text and excessive empty space on the expanded daily, square and all-module dashboard, with compact upcoming/dual strip values also small. Retest adaptive role-size growth in the next preview (same Midnight palette and refresh targets), including representative 330×400dp daily/dashboard, 160×190dp square, 330×92dp upcoming and dual strip resize; exact physical dp bounds are not known. Acceptance: full values and dates, legible hierarchy, no clipping, intact module choices and measured larger primary text.
- Test compact and expanded configurations on different launcher grids, small/large phones and tablets, portrait/landscape, large font and display scaling, long mosque names and 12-hour times.
- Use accessible descriptions for prayer, Beginning, Jamaat, time and status; ensure reading order, visible non-colour cues for next/past states, sufficient contrast in normal/highlight/urgent states, and practical touch targets for refresh and opening the app.
- Verify rounded highlight treatment, balanced beginning-left/Jamaat-right typography and vertically centered five-prayer strip against the supplied reference mockups at actual launcher sizes; preserve table alignment and compact sizing without excessive dead space. Prefer native supported RemoteViews features; evaluate Glance only if it offers measurable benefits and can preserve compatibility, privacy and dependency constraints.

- Proposal: split a pure measured-bounds layout policy from the existing RemoteViews renderer, with compact/standard/expanded templates, semantic type roles, minimum readability targets and content-aware fallbacks. Five-cell strip single-time for short hosts; both-time mode uses explicit stacked rows or an honest alternative when it cannot fit. Separate time/countdown/label roles in square and upcoming. Test actual hit areas and header overlays; no critical times silently reduced to tiny text. Hiding content must release bounded space. Preserve provider IDs and per-instance settings.
- Establish curated native render goldens and role-floor/fallback tests; measure actual launcher dp versus reported bounds on Samsung/Pixel and record chosen variant. See [design proposal](adaptive-design-proposal.md) for the detailed audit and initial thresholds (not confirmed launcher measurements).

**Acceptance:** TalkBack and real launcher checks; no clipping, overlap, unreadably small text, hidden controls or giant unused space. Check compact and expanded variants separately, including label-to-value adjacency, hero text scaling and complete two-line fit at deliberately mismatched reported and actual launcher heights, using measured actual host bounds and physical-device screenshots against the reference; do not treat XML validity alone as visual acceptance. Inspect synthetic native RemoteViews PNG artifacts from CI before recommending an APK; confirm the result on physical launchers. Validate both default and resized widgets with manual and automatic refresh.

### W9 — Local prayer reminders

- Optional per-prayer Beginning and/or Jamaat notifications, configurable offsets (including 10/15 minutes before), channels and privacy-conscious lock-screen text. Off by default; no background activity or permission prompts when disabled.
- Use the same approved event model; handle schedules after import, replacement, deletion, reboot, timezone changes and permission revocation. Don't send outdated or duplicate reminders after a delayed callback.
- Review notification and exact-alarm permissions separately, with explicit approval, platform policy verification and manifest allowlist/privacy tests. Fajr and Tahajjud alarms belong to the separate overall roadmap; they are not required for widget delivery.

**Acceptance:** opt-in, denial, revocation, disabled behaviour, event offsets, cancellation, timezone/DST and battery-restricted devices work as designed; do not claim guaranteed notification delivery.

### W10 — Lock-screen widget feasibility

Investigate platform and launcher support, particularly Samsung One UI and relevant Android versions. Distinguish supported home-screen widgets from lock-screen/AOD integration; do not advertise compatibility until demonstrated on actual supported devices. Minimize prayer/time visibility on the lock screen when the user prefers privacy. No unsupported system hooks or new privileged permissions.

**Acceptance:** document supported environments and limitations, validate placement and behaviour on physical devices, and keep unsupported devices unaffected.

## Delivery sequence and release gates

1. W1 + W3: agree on the scheduling and freshness contract; deliver a reliable refresh foundation.
2. W2: add countdowns against that foundation, with safe expiry behaviour.
3. W8 + W6 + W12: prioritise a coherent responsive-layout policy and visual proof for all five existing widget variants, starting with strip/upcoming then square/daily/hub. W7 context follows where it fits; include W8 checks in every PR. W1–W3 timing/freshness correctness remains required for countdown changes.
4. With the owner-approved Today layout and shared timeline (A3/A17) merged, verify the standalone W13 timeline widget implementation preview in Phase 2C. Square and filmstrip polish can proceed separately without blocking the app visual redesign.
5. W11: circular countdown and optional progress/icons once safe expiry and appearance foundations are validated.
6. W9: reminders as an independent opt-in feature; coordinate with the broader alarm roadmap.
7. W10: feasibility first, then a separate implementation if supported.

For each code PR, increment version code/name for the installable preview, retain the existing preview app ID and pinned signing certificate, and publish the test APK through the existing GitHub Actions pipeline. Run pure Kotlin event/model tests, Robolectric RemoteViews/lifecycle tests, Android build and privacy checks; verify XML resources, upgrade/data retention, no-timetable and coverage gaps, Friday and next-day rollovers, ambiguous/nonexistent local times, multiple widget sizes and light/dark display.

Real-device gates: Samsung Galaxy S24 Ultra / One UI (current feedback device), plus a stock Android launcher and tablet/other sizing configuration where available. Record actual update behaviour under screen lock, idle/Doze and battery saver when testing timing-related features. Widgets remain network-free; the separately approved Preview updater is the only opt-in networking feature. Keep the no-analytics, no-cloud and approved-PDF-only contract. No additional permission, scheduling guarantee, data source, or major UI framework change without a separate reviewed decision. Public release remains subject to the broader project's security and PDF audit gates.

## Out of scope

General app UI redesign, multi-mosque and multi-year storage, new PDF source adapters, monthly calendar, Qibla and prayer tracking remain in the [overall implementation roadmap](implementation-roadmap.md). They should not be bundled into widget follow-up PRs except when a separately approved prerequisite is necessary.

# Salah Timetable design baseline

**Status:** Governing design baseline for new visual work. This describes the intended design and acceptance criteria, not a claim that every existing screen/widget already complies. See [current behaviour](android-dashboard.md), [research and rationale](adaptive-design-proposal.md), [app roadmap](implementation-roadmap.md) and [widget roadmap](widget-enhancement-roadmap.md). If a change knowingly deviates, document the reason and follow-up in its PR.

## Product principles

1. Prayer times first: show approved masjid-published Salah Beginning and Jamaat as independent events. Never silently calculate, substitute, infer congregations or hide missing coverage. Required future event dates, mosque/timezone, source and relevant status must remain clear.
2. Calm, useful and recognisable: use consistent Material 3-inspired hierarchy; use the shared Emerald/Ivory identity, Midnight and AMOLED alternatives, optional Dynamic system tones. Use restrained surfaces, one primary emphasis and generous, intentional breathing room. Avoid unnecessary borders, duplicated information and decorative controls.
3. Offline and private by default: no unnecessary permissions, accounts, telemetry or cloud dependency. The only currently approved network use is explicitly opted-in Preview updates. Separate scope and privacy review before any new permission/source/integration. Preserve existing data, widget IDs and per-instance settings during upgrades.
4. Adapt the information architecture to space, rather than shrinking an entire UI. Prioritise legibility and accessibility before decoration. Do not copy proprietary layouts, imagery, fonts, content or source code from reference packages.

## Shared visual system

| Token family | Baseline |
| --- | --- |
| Colours | Semantic background, surface, container, ink, muted, accent/onAccent, past, selected surface/ink and outline. Centralised Android resources shared between app and RemoteViews; never scatter new hex codes through renderers. |
| Spacing | 4/8/12/16/24dp rhythm. App 16dp typical outer margin; widget 8–12dp normal inset, increase only where room permits. Equal outer edges, deliberate internal gaps, avoid unoccupied placeholder space. |
| Shape | Rounded app cards typically 16–24dp, widget surfaces compatible with launcher rounding. No nested cards unless grouping genuinely improves understanding. Widget styles target 12dp horizontal and 10dp vertical insets (8dp below 80dp), 24dp radius or host system radius on Android 12+, tabular time figures, and distinct readable roles. Short bounds can require a clearly labelled next-event summary; preserve dates and refresh controls. |
| App text | System sans for app chrome; 14–16sp body, 12–14sp supporting, 18–22sp titles, 28–40sp key numeric values when space permits. Arabic reading uses independently licensed/proofread fonts. |
| Widget text | Distinct semantic time, label, estimate and metadata roles. Aim for 14–16sp or greater for essential times, 12sp labels, 11–12sp metadata; hero 24–38sp at compact bounds, with additional measured growth on roomy widgets (square up to a 52sp balanced preference) only when it preserves supporting text. Compact dual-time/12h layouts may need measured exceptions; avoid sub-10sp essential values, prefer a truthful reduced layout. |
| Numerical alignment | Equal font sizes and weights for peer Beginning/Jamaat values; consistent columns and vertical baseline. Where status markers/AM-PM consume room, use secondary typography or separate row, never drop a required date or suffix. |
| Accessibility | Target 4.5:1 contrast for normal text and 3:1 for large text, meaningful reading order and descriptions, state signalled by text/shape as well as colour. Use 48dp targets for distinct controls; no overlapping hitboxes. Respect font and display scaling, RTL, and screen resizing. |

Foreground asynchronous app actions should provide honest, accessible in-progress and terminal states. Use themed indeterminate feedback when completion duration is unknown; do not imply progress percentages without measurement. Dismissing UI must not silently change an independently opted-in background operation. A verified Preview APK should have one foreground Material offer with both installed/new versions, Install update and Later; avoid a toast followed by a separate install menu. Keep update options accessible and Android installation confirmation mandatory.

Shared token names and formatters should be reused across native Views and RemoteViews. The renderers need not share a UI framework. Retain the current Android Views/RemoteViews stack for Phase 1; any Compose or Glance migration requires separate measurable benefit and scope review.

### Colour baseline

The shared fixed palette uses subdued selected surfaces rather than bright filled bars. Widget selected pills use a 1.5dp outline from the current theme and a 14dp radius. Essential published times stay high contrast; past values are muted but still readable. Keep visible non-colour status markers and descriptions. The active Today timetable uses one continuous rounded selected surface for the entire next Jamaat row, including its prayer name, both aligned time columns and published context. If no next Jamaat is on the live displayed day, select the next Beginning instead. Display the published times without redundant Next labels inside cells. A different next Beginning uses accent text but no separate filled pill; retain the independent accessible status and explicit next-event names in the enabled summary or timeline. Passed time cells stay muted; a non-live date never receives a current-event highlight. Theme selection must not alter times, layout settings, or widget IDs.

| Role | Emerald (dark) | Ivory (light) | Midnight | AMOLED |
|---|---|---|---|---|
| Background | `#17211F` | `#F5F5EF` | `#151D2A` | `#000000` |
| Surface | `#202D29` | `#FFFFFA` | `#1B2533` | `#111713` |
| Container | `#263630` | `#EBEEE6` | `#243142` | `#1A231E` |
| Ink | `#F1F5F0` | `#202D26` | `#F2F0E9` | `#F1F5F0` |
| Muted | `#A8B8B0` | `#516259` | `#A8B3C4` | `#A8B8B0` |
| Accent | `#9AD4B1` | `#286247` | `#E5C88B` | `#9AD4B1` |
| On accent | `#153324` | `#FFFFFF` | `#35270E` | `#153324` |
| Past | `#859990` | `#5B6E62` | `#8996A8` | `#859990` |
| Selected surface | `#30463A` | `#DCEBDF` | `#3B3528` | `#203229` |
| Selected ink | `#E1F6E7` | `#244A34` | `#F5E4BC` | `#E1F6E7` |
| Outline | `#65796E` | `#778B7D` | `#63738A` | `#576D5F` |

System resolves to Ivory or Emerald according to device mode. Dynamic is explicitly opt-in and uses Android 12+ system tones; older versions fall back to System. Fixed themes use one shared token file (`app/src/main/res/values/palette_colors.xml`); dynamic and system resource aliases remain configuration-aware. Default app theme is System; new widget settings inherit app appearance unless explicitly overridden. Saved legacy Classic and Material You preferences map to Emerald and Dynamic. Do not change saved per-widget overrides when the app theme changes.

## App information architecture

Introduce only working destinations, progressively:

- **Today:** active mosque/date and compact header, an optional original prayer-day timeline near the top, independent next Beginning/Jamaat and correctly labelled countdown, spacious aligned five-row table, existing yesterday/today/tomorrow and compact/standard/detailed settings. Timetable browser one tap away. Ramadan and Islamic night context optional. Keep previous events and provenance accessible without dominating the screen.
- **Quran:** continue reading, fixed 13-line IndoPak Mushaf, Surah/Juz/page index, exact edition/page/line bookmarks and verse/word anchors, optional audio screen and mini-player. Exact edition, font and text licensing and proofreading precede distribution.
- **Worship:** local sourced Duas, morning/evening/post-Salah adhkar, favourites, Salawat/Durood and optional authorised FCPM integration. No invented references or forced accounts.
- **Masajid:** saved primary/secondary mosques, approved timetable imports, temporary holiday selection with explicit return/expiry, optional location search. A directory listing is not a verified timetable.
- Settings via top bar; Ramadan as a contextual mode, not a separate permanent tab. Active audio mini-player only when playback exists; a fullscreen reader may hide navigation.

Phase 2B initially exposes Today and Timetable as the two working primary destinations, a fixed top-bar Settings action, and bottom navigation below 600dp of available width or a side rail at/above 600dp. Do not show navigation for empty first-run or subordinate Settings/import screens. Revisit the navigation model when future destinations are ready. Use list-detail/supporting panes where larger windows permit. Preserve navigation, source selection and reading state after rotate, resize and process recreation. Do not expose empty destinations prematurely.

### Prayer-day timeline (A17 / W13)

Design an original, restrained chronological rail using shared palette roles; the supplied visual reference establishes the usability idea of seeing where one is in the prayer day, not a design to reproduce. Prefer a clean time rail with a labelled elapsed/next segment and selected event, not a decorative solar arc, weather artwork, or astronomical position claim. Mark approved Salah Beginning and Jamaat separately (user-selectable focus, with both mode when readable), optionally show published Sunrise as context. Use mosque-local time and exact approved source values. Mark elapsed *time*, never infer prayer completion. In Today, a moving indicator may be tied to real clock time and explicitly separated from the next Jamaat. For past/future date selection do not show a live indicator for that day. Preserve required dates for tomorrow and distinguish missing values; do not interpolate absent events or invent solar positions. Intervals may be time-proportional only when accurate and legible; if closely spaced markers collide, use clearly ordered labels or a reduced representation rather than misleading spacing. Provide an accessible textual equivalent and readable times, 12/24h, Friday Jumu'ah, DST and coverage/rollover tests. Keep the standalone widget approximate as of its snapshot; reuse permission-free refresh and explicit expiry behaviour. No new permissions, external imagery or network.

**My Mosque (W13 revision):** the standalone widget intentionally differs from Today’s elapsed-day rails. It uses one ordinal rail centred over five equal prayer columns; only the active interval is proportional to elapsed time. Use a single style with one whole-prayer column or row highlight; retire the redundant style preference. Both (default) follows published Jamaat and retains the beginning in the same highlighted prayer group; single-time modes hide the other row. Midnight defaults use #151D2A, #F4F1EA, #A9B2C0, #E0C68A, #4A566B and #3A3628; retain saved theme overrides. Use 24dp corners and 16dp full padding, fitted times around 14–20sp, names/header 12–16sp and labels 11sp. Full 360×235dp, medium and narrow vertical reflow layouts have no repeated next-Salah/Jamaat hero when the timetable is visible. Retain mosque/date/as-of metadata, refresh and requested rows; reduce optional gap labels at compact bounds. Give the remaining area to weighted prayer rows with peer typography. Fit timetable text against physical readability minima independent of system font scaling; narrower tall placements use a five-row native timetable rather than losing published values. Short 4×1 placements prioritise an aligned slim rail, five names and all selected time rows over the redundant next-prayer headline. Use measured, flex-height rows, compact date or countdown context and an independent side refresh. If five columns cannot fit at a readable size, show the selected next time(s) and future date without a meaningless unlabeled rail. Android 12+ provides conservative responsive breakpoints as well as reported exact sizes to avoid clipping during resize; test smaller actual bounds and stale host options. Missing coverage must show the explicit refresh prompt; roll to tomorrow after focus Isha. Exact times are published, estimates rounded and inexact refresh about every 15 minutes plus boundaries. Preserve previous provider and settings.

## Widget family

Cell spans are suggestions, not real dp: select layout from host-reported width AND height, current content, font and measured text. Respect host padding once. Do not rely on launcher autosize or assume a fixed grid. Use distinct compact/standard/expanded representations. Hide optional views rather than reserving invisible rows.

| Widget | Compact priority | Expanded priority |
| --- | --- | --- |
| Next Beginning/Jamaat | Two equally prominent times, clear short labels, essential date. Countdown only if legible; whole surface opens app. | Same two times, optional separate countdown, mosque/date and refresh with non-overlapping target. |
| Five-prayer filmstrip | One configured time row or two only if legible; five aligned columns, no crowding. Selected prayer and past status clear. | Intentional growth and additional configured row; split AM/PM where measured fit improves; selected-prayer emphasis; optional refresh when actual room allows. |
| Next Jamaat square | One event, readable label, time, explicit future date; optional estimate. | Independent typography budgets for time, name and estimate; optional native progress only when source/expiry are correct. |
| Daily timetable | Five prayer rows and selected known columns; no unreadably small full table. | Aligned Begin/Jamaat columns, clear next and past states, published Sunrise within the Fajr row and Khutbah within Jumu’ah when space permits; suppress optional context when it cannot fit, never detach it into a footer. |
| Modular dashboard | Preserve chosen modules but show honest compact alternative if all cannot fit. | Offer the hero + timetable preset rather than repeated time rows; favour it by default for confirmed new placements after a complete first enumeration has preserved legacy defaults. Other modules freely configurable and restored on growth. Existing placements keep their saved selection. |
| My Mosque | Five named columns, selected times, slim aligned rail, date/estimate and whole-prayer shading; explicit next-event fallback on genuinely narrow hosts. | Full five-column timeline with whole-prayer shading, published gap labels and approximate active-interval progress; no repeated next-event summary; weighted rows reclaim the freed height. |

A compact widget may omit a dedicated refresh control if its 48dp hit area would overlap content; tapping the whole widget opens the app and triggers normal refresh. Larger hosts should retain an accessible inline refresh without overlaps. Manual update/scheduling semantics and approved data remain unchanged. Always preserve independently selected Beginning/Jamaat modes, dates, stale/missing states and per-instance configuration. Do not silently drop an enabled time column; if needed, show a clearly labelled relevant next-event fallback retaining both types and dates.

### Responsive layout policy

Keep a pure layout-policy model independent of Android rendering and snapshot calculation; gradually move shared size/role budgets there. Choose the representation before fitting; measure text at current font metrics in its actual slot, prefer shared peer sizes and a practical floor. Keep Sunrise with Fajr in the app and immediately beneath the main Fajr line inside the widget prayer row, not as a sixth prayer or a Jamaat value. Omit redundant daily table column headings and routine current-day filmstrip mode/date header; retain prayer names and explicit future dates, beginning regular/Jamaat bold order and accessible field descriptions. Apply one rounded highlight to the selected filmstrip prayer group (Jamaat in both mode); a different next beginning retains its own caret and status. Enlarge supporting mosque/date/context roles modestly within existing action and primary-time budgets. Compact role preferences are starting points, not fixed maxima: increase time and supporting text preferences with actual row/section height on roomy hosts, subject to measured width and height, and keep the data pair prominent. If essential information cannot be rendered safely, change representation or show an explicit fallback, not tiny clipped text. Reduce optional content first. Test both the reported and actual host size, including mismatches. Removing a control or module should reclaim its layout area. Keep configuration previews based on the native renderer.

Initial Phase 1 thresholds are tunable hypotheses, not device guarantees: nominal strip 4×1/4×2, next-event 4×1/4×2, square 2×2, timetable 4×2/4×3, hub 4×4+. Prefer the smallest defensible mode, then grow space/text; confirm on a real launcher before changing defaults further. Do not conflate snapshot estimates and live countdowns. Recheck timing and refresh under W1–W3 before any new countdown mechanism.

## Delivery and review gates

- Phase 1: responsive widget policy, strip/upcoming and dashboard refinements (W8/W6/W12); owner-approved merge complete; remaining device coverage is tracked in the roadmaps. Keep native render tests. Remaining square and filmstrip refinements are non-blocking W8 follow-ups.
- Phase 2A (owner accepted; wider device checks remain): Today-first layout and app prayer-day timeline (A3/A17), using shared semantic tokens and existing approved timetable model.
- Phase 2B (owner accepted; wider device checks remain): adaptive app shell, working Today/Timetable navigation and grouped Settings (A3); verify date/position retention and import/reject, no empty future destinations.
- Phase 2C (implementation preview; device acceptance required): redesign standalone My Mosque (W13) using the owner style specification and approved timetable source. Native render and responsive checks precede release; optional dashboard integration remains deferred.
- Phase 3: lossless multi-mosque migration, primary/secondary/holiday and Ramadan (A7/A8/A2); current source and security audits remain release blockers.
- Phase 4: licensed 13-line reader and local bookmarks (A12), Duas/adhkar and FCPM (A13/A14).
- Phase 5: local Quran audio, optional authorised catalogue/download/background playback and mosque finder (A16/A15), Wear OS separately (A11).

Every UI PR links this baseline and the applicable roadmap ID. Show native visual evidence for compact and expanded modes, with short/long names, Friday, upcoming tomorrow, both time formats, missing/stale states, light/dark/AMOLED, font scaling, relevant configuration toggles and exact in-place upgrade behaviour. Track actual sizes and font roles; assert legibility, full time text, date and readable status as well as bounds. Use deterministic existing Robolectric screenshot artifacts and review images, then physical device tests (Samsung S24 Ultra / One UI plus Pixel/stock/tablet when available). No claiming visual acceptance or merging before actual verification/approval. Preserve version/signature, privacy CI and existing release policy. Future functionality requires separate approved source, licensing, permission and migration decisions.

## References

[Android widget design](https://developer.android.com/design/ui/mobile/guides/widgets) · [Widget sizing](https://developer.android.com/design/ui/mobile/guides/widgets/sizing) · [Flexible layouts](https://developer.android.com/develop/ui/views/appwidgets/layouts) · [Widget quality](https://developer.android.com/docs/quality-guidelines/widget-quality) · [Adaptive navigation](https://developer.android.com/develop/adaptive-apps/guides/build-adaptive-navigation) · [Accessibility](https://developer.android.com/design/ui/mobile/guides/foundations/accessibility). The [research proposal](adaptive-design-proposal.md) records competitor analysis and source/rights considerations, but this document is the design source of truth.

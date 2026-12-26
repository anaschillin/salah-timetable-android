# Repository instructions

Applies to the entire Salah Timetable Android repository.

## Required workflow for every task

1. Read this file, [README.md](README.md), the [implementation roadmap](docs/implementation-roadmap.md), and the [widget enhancement roadmap](docs/widget-enhancement-roadmap.md), and the [design baseline](docs/design-baseline.md) before planning or editing. Read other relevant documents and inspect the current code, configuration and tests; do not rely on past conversation or outdated documentation.
2. Identify the agreed task scope and existing backlog items. Keep unrelated features in separate PRs. Capture worthwhile new ideas, requested enhancements, defects and follow-up work in the appropriate roadmap even if they are outside the active PR. Do not implement or promise them without scope approval.
3. Update the relevant roadmap in the same PR whenever work changes its scope, priorities, dependencies, assumptions, acceptance criteria or remaining work. Give new items stable IDs where useful, a concise rationale, priority and testable acceptance criteria. Deduplicate against existing items and link between roadmaps instead of maintaining parallel backlogs. Mark unverified ideas as proposals; never label them shipped. Remove completed items from the active backlog after their acceptance gates are met, documenting the resulting current behaviour in the appropriate reference doc.
4. Before committing or opening/updating a PR, review README.md and **all first-party documentation under docs/**, including both roadmaps. Correct any stale statements affected by this work and remove obsolete historical references you encounter. Verify relevant source paths, links, features, limitations, version information and build/test commands.
5. Include the documentation review and any roadmap updates in the final PR summary. If no changes are needed, state that they were reviewed and remain current. Do not create meaningless edits solely to demonstrate a review.

## Design governance

- Use [docs/design-baseline.md](docs/design-baseline.md) as the design source of truth for app screens, home-screen widgets, navigation, visual tokens, responsive layout and accessibility. Follow its acceptance gates and link it in visual PRs. Keep proposals distinct from shipped behaviour; document deviations and follow-up work in the relevant roadmap. Do not copy proprietary reference UI or assets. Phase changes are scoped and tested independently.

## Living documentation policy

- README and reference guides describe the current implementation, how to use it, the current configuration, supported behaviour and limitations. Keep a single accurate statement for each feature; consolidate scattered historical sections into topical sections.
- Remove previous-version feature headings, old branch and PR references, superseded release instructions, outdated screenshots, obsolete feature descriptions and chronological change logs from living documentation. Use Git history, GitHub PRs and release notes for past changes. Where a version is necessary for installation or testing, use the actual current version from the build configuration or instruct the reader how to verify it.
- Roadmaps contain only open work, proposals, current constraints, dependencies and acceptance gates. Do not turn them into a completed-feature history. Keep supported behaviour separate from proposed changes.
- Preserve applicable security warnings, privacy commitments, known limitations, necessary upgrade/migration compatibility, source-data provenance, license/attribution and test evidence that still informs current decisions. Do not discard these just because they were first documented in an older version. Never rewrite Git history or remove licenses as part of documentation cleanup.
- Distinguish implemented, CI-tested, physically tested and planned work. Never claim a test passed, a build was released or a feature was complete without verifying it.

## Engineering and release safeguards

- Keep the application standalone and privacy-first: local approved PDF rows and mosque timezone are the source of truth; do not invent prayer or Jamaat times, silently fill gaps or introduce telemetry, cloud dependencies or unnecessary permissions. Only the explicitly opted-in Preview APK updater may access the network; production and widgets remain offline.
- Preserve the existing Preview application ID, pinned test-only signing certificate and app-private timetable data. Any new permission, data source, schema migration or major framework change requires explicit scope review.
- For code changes, follow the repository build and privacy checks in README. Increment the Preview version for independently testable app changes and use the existing APK release pipeline. Documentation-only changes do not require a version bump.
- For visual changes, compare the supplied reference and actual on-device screenshots at each supported size. Add measured layout regression tests for reported clipping/spacing issues; XML validity and model tests alone are not visual acceptance. Keep compact and expanded layout acceptance separate. Inspect CI native widget-render artifacts before recommending a new APK after a visual regression. Do not call a mockup matched until the rendered device screenshot supports that claim.
- Use targeted unit/regression tests, build/CI and physical launcher/device checks as appropriate. Report unrun checks and blockers honestly. Do not merge unapproved work.

## Completion checklist

- [ ] Read both roadmaps and the design baseline; checked scope and design compliance.
- [ ] Captured relevant new ideas and updated affected backlog entries (or confirmed no change).
- [ ] Reviewed README and all first-party docs; removed stale history and verified current behaviour and links.
- [ ] Preserved applicable provenance, security, privacy and compatibility requirements.
- [ ] Ran relevant tests/checks or clearly reported why they could not be run.
- [ ] Kept changes and commit/PR summary within the agreed scope.

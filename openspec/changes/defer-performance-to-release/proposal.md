# Proposal

## Why

Performance is measured all through development: an emulator benchmark and profile run every night (23 to 49 minutes in the last six runs, four of which failed), benchmark runs at the end of changes, timing bounds in the unit tests, and a check that blocks a PR when a new screen has no startup-profile rules. All eight pending feature changes plan more of the same. Nobody outside the owner's devices uses the app yet, so this costs time and money with every change and protects no user. The owner wants it done once, before a release goes out, and not during development.

## What Changes

- **One release performance gate.** All performance measurement moves to a single gate, owned by `play-readiness`: startup, frame timing, latency targets, timing bounds, startup-profile generation and startup-profile coverage. It runs before the first closed testing release and before every later release promoted to production (approved by the owner). A missed or missing result holds the release until it is fixed or the owner accepts it.
- **PRs stop measuring.** The profile coverage check and the timing bounds in the Android unit tests no longer run on PRs or in the normal local checks. Tests that mix a timing bound with a functional check are split, and the functional part stays on PRs.
- **No scheduled benchmarks.** Benchmarks and profile generation start only by hand. The automatic "benchmark regression" issue goes away, because a run started by hand reports to whoever started it (approved by the owner). The nightly sync property tests stay nightly with their alert.
- **The committed startup profile keeps shipping** as it is. It is not regenerated during development, so screens added before the gate start without profile rules until then.
- **Targets stay, their proof moves.** No performance target in any spec is removed or relaxed. The rule that every scenario needs a passing test before merge gets one exception: performance targets are proven at the gate.
- **Pending changes stop measuring.** `workout-logging`, `timers-notifications`, `records-summary`, `home-current`, `progress-views`, `goals-achievements`, `body-metrics` and `full-backup` no longer write or run benchmark journeys, profile journeys or timing tests (approved by the owner). `play-readiness` writes them once, for the finished app.
- **Startup target check corrected.** The benchmark comparison accepts a cold start of 800 ms on the reference device, while the spec says 500 ms. It is set to 500 ms, and a missed target makes the command fail.

**Kept on every PR**, because they are cheap guards and not measurements: no disk or network work on the main thread (StrictMode, in journeys that run anyway), the Compose stability check (reads reports of a compile that runs anyway), and the optimised release build (R8). R8 is the only one with a job of its own: about 5 minutes in PR #97, in parallel with longer jobs, so it does not delay the PR. It also catches release-only breakage, so it stays.

### Non-goals

- Building a production pipeline, or automating the gate as part of one. None exists for the app yet.
- Changing, relaxing or adding performance targets.
- Removing the benchmark module, its journeys or the existing timing tests.
- Gating builds for the owner's own devices on the internal testing track.
- Backend checks. The backend's few timing bounds run in the existing backend tests against a local storage emulator and stay there, on every PR (approved by the owner). Health and latency reporting after deployments is unchanged.
- Rewriting archived changes. Open measurement tasks there stay as history.

## Capabilities

### New Capabilities

None. The gate itself is specified in `release-readiness`, which `play-readiness` introduces. This change amends that pending spec.

### Modified Capabilities

- `ui-foundation`: the startup and frame-timing targets are measured at the release performance gate instead of nightly, with no automatic regression alert. New requirements say when performance is measured, and which cheap guards stay on every PR.

## Impact

- **Code**: Android test configuration, about 14 test classes (split, renamed or trimmed), one architecture rule, and the benchmark comparison script. No app code, so users see no difference.
- **CI**: the nightly Android workflow keeps only the sync property tests. A new workflow that is only started by hand holds the performance checks. Required checks keep their names.
- **Rules and docs**: `AGENTS.md`, `android/AGENTS.md`, `openspec/config.yaml`, `docs/foundation/testing.md`, `docs/foundation/tech-stack.md`, `docs/foundation/security.md`, `docs/roadmap.md`.
- **Pending changes**: the nine changes named above. Apply this change before `workout-logging` starts, so that change already follows the new rule.
- **Offline behaviour and sync**: no impact.
- **Performance**: no change to the app. Regressions are found later than today; the design lists this as the main trade-off.
- **Security**: no impact on the app. One workflow job with permission to write issues gets a smaller task, and no secret or permission is added.
- **Cost**: no new resource or service. Less CI and agent work per change.

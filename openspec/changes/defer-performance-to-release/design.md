# Design

## Context

What measures performance today:

| Check | Where it runs | After this change |
|---|---|---|
| `BaselineProfileCoverageTest` | `quickCheck`, every PR | Gate |
| Timing bounds: six `*TimingTest` classes and bounds inside seven other test classes (D2) | `quickCheck`, every PR | Gate; functional parts stay |
| Benchmarks, profile generation, comparison with `benchmark/baseline.json` | `android-nightly`, scheduled; locally once per change | Gate, started by hand |
| `benchmark-regression` issue (`report-benchmark-issue.mjs`) | `android-nightly` | Removed |
| Sync property tests with 20,000 histories and their alert issue | `android-nightly` | Unchanged |
| StrictMode, `composeStabilityCheck`, R8 in `android-assemble` | Every PR | Unchanged |

Facts that shape the design:

- `android-nightly.yml` holds both the benchmarks and the sync property tests, and its alert job waits for both.
- `compare-benchmarks.mjs` always exits 0, also when a target is missed, and its startup target is 800 ms while `ui-foundation` says 500 ms.
- `:benchmark` is not compiled by any PR check, today or after this change.
- `release-readiness` is not a main spec yet. It exists only in the pending `play-readiness` change, so its gate requirement is changed there (D5) and not through a delta here.
- Only `ui-foundation` names nightly runs and alerts for app performance. Other main specs (`calendar`, `authentication`, `data-sync`, `default-content`, `exercise-library`, `plan-editor`, `recovery-validation`, `scheduling`, `gyms`, `portable-format`) state targets or say "when the startup benchmark runs", which stays correct. The new `ui-foundation` requirement says when they are measured, so they need no delta.

## Goals / Non-Goals

**Goals:**
- No PR, nightly run or feature change measures performance.
- One documented way to run every performance check, and one owner for the rule that blocks a release.
- No functional assertion is lost when timing bounds leave the PR checks.

**Non-Goals:**
- No new Gradle module, source set, plugin or dependency.
- No edits to app code, targets in specs, or archived changes.
- No deferral of backend tests. `AccountDeletionStorageTests` and `SyncEndpointTests` keep their bounds: they run in seconds inside `backend-test` and also prove behaviour.

## Decisions

### D1. Deferred JVM tests are selected by class name and one Gradle property

- The deferred set is every class named `*TimingTest` plus `BaselineProfileCoverageTest`.
- `android/app/build.gradle.kts` excludes that set from every unit test task. With `-PperformanceGate` the filter is reversed, and only that set runs: `.\gradlew.bat :app:testDebugUnitTest -PperformanceGate`.
- `quickCheck`, Roborazzi, Kover and targeted runs need no change. Running one deferred test locally needs the property together with `--tests`.
- An architecture rule in `ArchitectureRules.kt` fails when a unit test outside `*TimingTest` uses `measureTime`, `measureTimedValue`, `measureTimeMillis`, `measureNanoTime`, `System.nanoTime` or `TimeSource.Monotonic`. Without it, bounds would creep back in with the next feature. Timeouts that only stop a hung test (`withTimeout`, JUnit `timeout`, a polling deadline) stay allowed.

*Alternatives:* a JUnit category needs an annotation on each class and is as easy to forget. A separate source set or test task needs its own Android wiring and dependency locks. Both add more than a name filter for the same result.

### D2. Mixed tests are split, not dropped

"PR" is what must still be asserted by a test that runs on every PR. "Gate" is what moves to, or stays in, a `*TimingTest`.

| Test today | PR | Gate |
|---|---|---|
| `CalendarMappingTimingTest` | Already covered by `CalendarViewModelTest` (six-week months, a row per program) | Whole class |
| `ScheduleProjectorTimingTest` | Entry counts for one and three worst-case programs a year ahead, in a functional test | Both bounds |
| `ExerciseFilterTimingTest` | One match in 1,000 rows, in a functional test | Bound |
| `GymLookupTimingTest` | The hostile plate sets still finish: a hang guard against bad data, as a 5 s JUnit timeout in `PlateSolverTest` | The three speed bounds |
| `LargeProgramTimingTest` | 27 rows for the large program; the refusal of the typical program, in functional tests | The three bounds |
| `ImportTimingTest` | A file near 1 MiB reaches the preview with the right root; 1,000 exercises are stored, in functional tests | Both bounds |
| `LargeProgramWriteTest` | The write succeeds and reads only its block's sets | 250 ms bound |
| `LargePlanImportTest` | Options are read once; 630 blocks and 3,780 sets are stored | 30 s bound |
| `PlanHistoryTest` (one method) | Copy and delete of the large program succeed | Both 10 s bounds |
| `PortableReaderTest` (one method) | `TooLarge`, and reading stops at the limit | 1 s bound |
| `PlanRecoveryCheckerTest` (one method) | The reference program's size, where other tests use it | 16 ms and 50 ms bounds |
| `RecoveryEvaluatorTest` (one method) | Everything; the existing `withTimeout(5_000)` is the same bound, so only the duplicate clock check goes | Nothing |
| `SyncResponsivenessTest` (one method) | Pages of 100 rows are stored one transaction each, and edits proceed meanwhile | 1 s bound |
| `BaselineProfileCoverageTest` | Nothing | Whole class |

Before a functional assertion is left out as "already covered", the covering test and assertion are named in the apply report. No bound is loosened when it moves.

### D3. A manual workflow for the gate's CI part

`.github/workflows/android-performance.yml`, `workflow_dispatch` only, `contents: read`, on the branch chosen when starting it:

- **`timing`**: the D1 command. Fails on a missed bound or a missing profile rule.
- **`benchmarks`**: the present `android-benchmarks` job, moved with its emulator setup, summary table and artifact (which includes the regenerated profile). It fails when a journey fails or gives no result. Differences from `baseline.json` are listed by name in the summary and do not fail it: software-rendered emulator numbers are a trend, and the reference device decides.

`android-nightly.yml` keeps its schedule, its manual start, `sync-properties` and a small alert job for it (`report-sync-alert`) with the same issue title. `report-benchmark-issue.mjs` and its test are deleted, and open issue #25 is closed with a link to this change after the merge.

`android/ci/performance-gate.test.mjs` (Node, no dependency) runs with the other script tests in `android-device-build`. It fails when a workflow other than `android-performance.yml` runs a benchmark, generates a profile or sets `performanceGate`; when that workflow gets any trigger besides `workflow_dispatch`; when the nightly loses its schedule, the property tests or their alert; when the D1 exclusion disappears from the build file; or when the committed profile is missing or empty.

`android-scope.sh` needs no change: an unknown workflow file already runs the full Android checks. `android-scope.test.sh` gets the new file in its "runs everything" list. `workflow-lint` covers the new file as it is.

*Alternative:* keep everything in `android-nightly.yml` and skip the benchmark job on schedule. Rejected: a manual start would mix two unrelated jobs, and the alert logic stays tangled.

### D4. The reference-device check fails when a target is missed

`compare-benchmarks.mjs`: the startup target becomes 500 ms, and with `--targets` the command exits 1 if anything fails, including an invalid or missing measurement. Without `--targets` it keeps reporting with exit 0. The gate runs it without `--baseline`, because the stored baseline comes from the emulator.

### D5. The gate is defined once, in `play-readiness`

The gate has these parts, all against the release candidate:

| # | Part | How | Blocks the release when |
|---|---|---|---|
| 1 | Timing bounds and profile coverage | `android-performance` workflow, `timing` job | It fails |
| 2 | Journeys complete and the profile can be generated | Same workflow, `benchmarks` job | It fails. A trend difference alone does not block |
| 3 | Targets on the S25 Ultra | `:benchmark:connectedBenchmarkReleaseAndroidTest` with the phone attached, then `compare-benchmarks.mjs --results <json> --targets` | It fails or was not run |

Order: extend the journeys, regenerate and commit the profile, run parts 1 and 2, then part 3. Results go in the release PR. A result counts for a commit that differs from the measured one only in version number or documentation. After a fix, only the parts it affects run again. The owner may accept a missed target in the release PR; nobody else can.

When it is required: before the first closed testing release and before every release promoted to the production track (approved by the owner). Later closed testing updates and internal-track builds do not need it. No pipeline enforces it. It is a blocking task in `play-readiness`, and a later production-launch change takes the same requirement over from the `release-readiness` spec.

**Amendments to `play-readiness`:**

- `specs/release-readiness/spec.md`: replace "Release build performance targets are re-verified" with:

```markdown
### Requirement: Performance gate before a release to testers or production
Before the first closed testing release, and before every release promoted to production, all performance targets in the specs SHALL be measured on the release candidate. The measurement SHALL use a build with the release's optimisation and profiles, on the reference device where a target names it. A missed or missing result SHALL hold the release until it is fixed or the owner accepts it in the release PR.

#### Scenario: Reference device measurement
- **GIVEN** a release-equivalent build on the S25 Ultra
- **WHEN** the startup and frame-timing benchmarks run
- **THEN** the median cold start is at most 500 ms
- **AND** at least 95% of frames meet the deadline with P99 at most 50 ms

#### Scenario: Target missed
- **GIVEN** a gate result misses a target
- **WHEN** the result is recorded
- **THEN** the release is held until the target is met or the owner accepts the result in the release PR

#### Scenario: Gate not run
- **GIVEN** no gate result exists for the release candidate
- **WHEN** the release is about to be promoted
- **THEN** it is held until the gate has run

#### Scenario: Screen missing from the startup profile
- **GIVEN** a screen has no rules in the committed startup profile
- **WHEN** the gate runs
- **THEN** it fails and names the screen

#### Scenario: Internal testing build
- **GIVEN** a build for the owner's own devices on the internal testing track
- **WHEN** it is uploaded
- **THEN** no gate result is needed
```

- `design.md`: add "D15. Release performance gate" with the table and rules above and the inventory in D6. Point the Performance section, the D13 "Startup and frame timing" row and Migration Plan step 6 to it. Remove the sentence about nightly benchmarks alerting.
- `tasks.md`: replace slice 8 as below, and make 9.2 also wait for 8.4.
  - 8.1 Write the missing journeys, trace sections, generated data and timing tests for the D15 inventory, and add their targets to `compare-benchmarks.mjs`.
  - 8.2 Extend the profile journey to every screen, including Home with the health notice, regenerate the profile and commit it.
  - 8.3 Run `android-performance` on the release candidate and record the results; both jobs pass.
  - 8.4 (owner, blocks 9.2) Run the benchmarks on the S25 Ultra and record the comparison; it passes, or the owner accepts each miss in the PR.
  - 8.5 The existing 8.3 (`quickCheck`, `connectedCheck`).
- `proposal.md`: "Release build verified" and the Performance impact name the gate.

### D6. What the gate measures

`play-readiness` D15 takes this list. "Exists" means a journey or timing test is already in the repository.

| Capability | Targets | State |
|---|---|---|
| `ui-foundation`, `authentication`, `data-sync`, `default-content` | Cold start signed out, signed in with changes waiting, and on a fresh install; navigation frames; local write during sync | Exists, except a signed-out start of an install that is already set up |
| `plan-editor`, `recovery-validation` | Large program open, scroll and drag; edit and recovery check bounds | Exists |
| `calendar`, `scheduling` | First content, month swipe and list frames; projection bounds | Exists |
| `exercise-library`, `gyms`, `portable-format` | Filter, lookup and import bounds; Exercises list scrolling while searching | Exists |
| `workout-focus`, `rest-timers`, `notifications` | SET DONE to frame, rapid sets with the rest panel, list expand and drag at 120 Hz, restore after process death, card action latency | To write |
| `personal-records`, `workout-summary`, `goals`, `achievements` | Detection, recalculation and evaluation bounds; Finish to summary; celebration frames; archive | To write |
| `home-dashboard`, `progress-insights` | Cards after cold start, view swipe, Progress sections and trends with ten years of history | To write |
| `body-metrics`, `full-backup` | History with 1,000 entries; backup and restore of ten years, and frames meanwhile | To write |

### D7. Pending feature changes keep the guards and drop the measuring

Rule for all eight: targets in their specs stay word for word. Journeys, profile extensions, timing tests and "record the results in the PR" go. What stays is anything a normal test can prove: work off the main thread, optimistic updates, query counts, limited recomposition, StrictMode in the Maestro flow and the stability check. In each design, "How measured" and the testing table say "at the release performance gate (`play-readiness` D15)" and no longer "nightly" or "in `quickCheck`". In each proposal, the last sentence of the Performance bullet says the same.

| Change | Tasks to amend | Other design lines | What the task still delivers |
|---|---|---|---|
| `workout-logging` | 4.1, 10.4, follow-up "Owner hands-on checkpoint" | Risks on history cost and 120 Hz | 4.1: one indexed query per key set, asserted by query count. 10.4: the tap shows before the write, only the affected rows recompose, no main-thread I/O |
| `timers-notifications` | 2.4, 9.2, heading 9 | - | 2.4: the offline test. 9.2: ticking redraws only the panel and the mini bar slot, state is stored off the main thread. The post-throttle count test stays |
| `records-summary` | 3.3, 4.3, 9.2, heading 9 | Risks on detection and the 3 s bound | 3.3: the offline test. 4.3: progress and repository tests. 9.2: detection off the main thread, stability check |
| `home-current` | 6.3, heading 6 | Risk on cards after the first frame | Mapping off the main thread, elapsed time redraws only its text, stability check |
| `progress-views` | 8.2, heading 8 | Risks on cold start and the in-memory aggregate | Incremental update re-reads only the changed workout, downsampling limits the points, stability check |
| `goals-achievements` | 4.1, 12.2, heading 12 | Risk on `WorkoutAggregateStore` | 4.1: its JUnit tests. 12.2: evaluation off the main thread and only for affected goals, stability check |
| `body-metrics` | 2.2, 5.1 | - | 2.2: its Compose test and the 1,000-entry Robolectric test without a time bound. 5.1: its JUnit and Turbine tests |
| `full-backup` | 7.1, heading 7 | - | A generated history larger than one page round-trips in pages, never held in memory as a whole, stability check |

Tasks that name a performance requirement deliver its functional part. The requirement's targets are listed under "Outstanding verification" as "Not run: release performance gate", which does not block the merge.

### D8. Project rules

| File | Edit |
|---|---|
| `openspec/config.yaml`, Performance | "Every change states its performance impact and keeps the PR guards (StrictMode, Compose stability, R8). Targets are measured only at the release performance gate (play-readiness), never per change." |
| Same, Testing | Exception: performance targets and scenarios are proven at the gate; a change reports them as not run and is not blocked. No new timing bounds outside `*TimingTest`, and feature changes add none |
| Same, Planning flow | No spike for performance bounds: mark them "(assumed)". Spikes for sizes, thresholds, font scales and API capabilities stay |
| Same, Apply flow, last sentence | "Benchmarks, baseline profile generation and timing tests never run during a change: they run only at the release performance gate." |
| Same, design rule on Performance | "main-thread impact, expected latency, and which targets the release performance gate must measure" |
| `AGENTS.md` | "Emulator and performance runs": replace the local benchmark and nightly bullets with the gate rule. Coverage rule: the same exception. Models table: "benchmark and profile runs (release gate only)" |
| `android/AGENTS.md` | `quickCheck` no longer includes the coverage test; the gate commands, workflow and `--targets` behaviour; no nightly benchmark; script test list |
| `docs/foundation/testing.md` | Performance row, nightly mention under "When Android CI runs", and a short "Release performance gate" section that points to `play-readiness` |
| `docs/foundation/tech-stack.md` | Performance row: guards on PRs, measurement at the gate |
| `docs/foundation/security.md` | The opening comparison with performance no longer holds; drop it |
| `docs/roadmap.md` | Open speed checks of rows 1, 11 and 12, and the archived calendar measurement (its task 8.3), move to the `play-readiness` row; add this change |

## Performance

No app code changes, so there is no main-thread impact and no latency change. PRs run fewer tests, and nights run one short job. The targets this change touches are measured at the gate (D5). Nothing is measured in this change.

## Security

- **Assets, data at rest, data in transit, authn/authz:** not applicable. No app, backend or infrastructure code changes.
- **Trust boundaries and untrusted inputs:** the new workflow takes no inputs and can be started only by people with write access. It checks out with `persist-credentials: false`, has `contents: read` and uses no secret.
- **Abuse and failure:** the hostile plate set guard protects against bad data that hangs the app, so it stays on PRs as a timeout (D2; proven by `PlateSolverTest`). The import size limit keeps its functional proof (`PortableReaderTest`).
- **Supply chain:** the moved job keeps its pinned action SHAs. The issue-writing permission stays limited to the sync alert job.
- **Secretless:** confirmed, no exception.

## Cost

No cost impact. No resource or paid service is added.

## Risks / Trade-offs

- [A slowdown is found months after the change that caused it, and is harder to trace] -> Accepted by the owner. The PR guards prevent the most common causes, the owner's smoke tests show gross slowness, and the workflow can be started by hand at any time if something feels slow.
- [The gate finds many problems at once, right before the closed test] -> It is its own slice in `play-readiness`, before the release slice, so fixes have a place.
- [Benchmark journeys break unnoticed when screens change] -> True today as well, since PRs do not compile `:benchmark`. Task 8.1 in `play-readiness` repairs and extends them once.
- [Screens added before the gate start slower, because the profile lacks their rules] -> Accepted. Only the owner's devices are affected.
- [`baseline.json` gets old, so the first trend comparison means little] -> The trend never blocks. The gate run records a new baseline.
- [A functional assertion is lost in the split] -> D2 lists each one, and the apply report maps old assertions to new tests.
- [Required checks could pass while the exclusion is broken] -> `performance-gate.test.mjs` checks both directions.

## Migration Plan

One PR from `chore/defer-performance-to-release`, merged before `workout-logging` starts. Rollback is a revert. The manual workflow can be started only once it is on `main`, so its first real run is at the gate or whenever the owner wants one.

## Open Questions

None. The owner approved these:

- The gate is required before the first closed test and before every production release (D5).
- Feature changes write no benchmarks or timing tests (D7).
- There is no automatic issue for benchmark regressions (D3).
- Backend timing checks stay on PRs.

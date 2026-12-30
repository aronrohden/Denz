# Tasks

## 1. The user starts a planned session or a quick workout, it is stored as a snapshot, and the calendar shows it as performed

- [ ] 1.1 Add the four tables and the `user_preferences` auto-finish columns per design D3/D17/D22 (convention, indexes, `DenzDatabase` version +1, migration). Verify with the schema convention test (no allowlist entry) and a `MigrationTestHelper` test from the previous schema
- [ ] 1.2 Deliver the pure `domain.workout` model, `WorkoutEdit` (apply/inverse), `WorkoutRules` limits and validation, and `SnapshotBuilder` per D2/D3/D4/D6, covering the "Planned targets are snapshot at start" requirement (names, blocks, options, plan notes, kinds, targets, cooldowns, tracking type and convention copies). Driven by pure JUnit and the seeded property tests (apply then inverse restores)
- [ ] 1.3 Deliver `ActiveWorkoutStore`, `WorkoutWriter` (single writer, overlay reconciliation, write-failure snackbar) and `InstallId` per D5/D9. Verify with Robolectric + in-memory Room tests for optimistic apply, ordered writes, overlay with a concurrent emission and rehydration
- [ ] 1.4 Deliver the "Start a planned session", "Start a quick workout" and "One active workout per device at a time" requirements: `WorkoutStarter`, a renamable quick workout name, the start guard, and `WorkoutLoggingBridgeImpl` replacing `NoWorkoutLogging` (performed flows incl. range by start zone and `Performed.exerciseIds` for exercises with at least one completed set, `activeWorkout`, `canStart`, `start`, `logDestination`) so Start and Start early appear in the calendar and session preview. Verify with repository and bridge tests and calendar Compose tests with a seeded workout. Cover the "Performed sessions feed the schedule" requirement (travel date, quick workout in the "Other" row, discard removes it)
- [ ] 1.5 Deliver a first `WorkoutRoute` in the root `NavHost` (outside the navigation suite, D10) that shows the workout's exercises and sets read-only, reading exercises through the new `ExerciseRepository.observeByIds` (adds to exercise-master-data, D11; archived included), and the "Interim Home entry" requirement (`WorkoutEntryCard`: Start empty workout / Resume). Verify with a Robolectric Room test for the by-ids read, Compose tests and Roborazzi screenshots
- [ ] 1.6 Register `workout_log`, `workout_exercise`, `workout_set`, `machine_setting_note` and the auto-finish preference fields in `SyncRegistry` and `sync-types.json` per D18, and contribute `WorkoutExerciseReferenceCheck` per D15. Cover the "Logs protect the exercises they use" requirement and the "Workout in progress on the other device" scenario. Verify with the schema ↔ registry ↔ contract checks, a reference-check test, a two-device harness test and `dotnet test backend`
- [ ] 1.7 Fix the schedule for a phase that was trained before its planned start and then had all its days replaced, per D15: it is not scheduled again and later sessions do not move (scheduling's "Plan edits change the future and never the past" requirement). Verify with pure projector regression tests in `SchedulePlanEditTest` that check dates, statuses and `isComplete` for a phase with repeats left, a finished phase and a forever phase
- [ ] 1.8 Run `.\gradlew.bat quickCheck` and `.\gradlew.bat connectedCheck` and confirm both pass

## 2. The user logs sets with one tap SET DONE in a full-height focus screen, sees statuses, undoes the last set, and finishes or discards the workout

- [ ] 2.1 Deliver the focus-mode workout screen layout per D10/D11 (top bar with Minimise, Finish and overflow, current-exercise `LazyColumn`, `PinnedActionBar` with SET DONE) for the "Focus mode uses the full height" and "Leave the workout screen at any time" requirements (back, predictive back, minimise, workout stays active). Verify with Compose navigation tests and phone/tablet screenshots asserting no navigation bar or rail
- [ ] 2.2 Deliver the "SET DONE logs the prefilled values in one tap", "Required values follow the tracking type" and "Pending sets are prefilled" requirements with `CurrentRules`, `RequiredValues` and `PrefillRules`: advance, next exercise, disabled SET DONE with hint, bodyweight without weight, unknown tracking type read-only, all prefill sources incl. carry forward and warm-up rules, and the "One value per set for one-sided exercises" requirement (one value per field, exercise help with the weaker-side hint, D11). Driven by pure JUnit and ViewModel tests
- [ ] 2.3 Deliver the "Sets and exercises show their status" requirement (`StatusRules`, icons and colours, TalkBack descriptions) and the "Completed sets can be corrected during the workout" requirement. Verify with pure tests, Compose tests and greyscale screenshots
- [ ] 2.4 Deliver the "Undo the last set" requirement (pinned Undo beside SET DONE for app-shell's undo window, about 10 s and longer under the accessibility timeout, or until the next set, values kept, set current again). Verify with ViewModel tests using a controlled clock and a Compose test
- [ ] 2.5 Deliver the "Finish a workout" and "Discard a workout" requirements: Finish workout as the primary action when nothing is pending, pending sets skipped on finish, log detail opened as the interim destination through `afterFinishDestination` (D14), undo for finish and discard, and scheduling recalculating after discard. Verify with store/writer tests, a bridge test (dates return) and Compose tests
- [ ] 2.6 Run `.\gradlew.bat quickCheck` and confirm it passes

## 3. Values follow the chosen gym: gym choice, gym-step steppers, regional typed input, plate calculator and missing-equipment suggestions

- [ ] 3.1 Deliver the "Choose the gym at workout start" requirement: "Training at" chip preset by `DefaultGymResolver`, `GymSheet`, gym id and name copy, completed values untouched, virtual gym when none exists. Verify with ViewModel and Compose tests
- [ ] 3.2 Deliver the "Steppers move by the gym's real weights" requirement through `GymWeights` profiles per D8: Range, Bar and Increment steps, Free without buttons, reps ±1, duration ±5 s, distance ±0.1, disabled at range ends, lb grids. Verify with ViewModel tests against fake profiles and gyms' real profiles, and Compose semantics tests (adjustable value, announcements)
- [ ] 3.3 Deliver the "Values can be typed in the region's format" requirement: app-shell's strict parser, m:ss input, `PlanRules` ranges, inline errors, nothing stored on rejection, debounced typed values in `SavedStateHandle`. Verify with tests under da-DK and en-US, kg and lb
- [ ] 3.4 Deliver the "Plate calculator" requirement (`PlateSheet` for total-including-bar options, exact and nearest with apply, not offered otherwise) and the "Missing equipment suggests a swap" requirement (warning pill, available options in order with Suggested, Replace and Keep, log anyway). Verify with ViewModel tests over `PlateSolver` results and availability, plus Compose tests and screenshots
- [ ] 3.5 Run `.\gradlew.bat quickCheck` and confirm it passes

## 4. Each set shows its target, last result and PB, and honest increase and "First time" hints

- [ ] 4.1 Deliver `HistoryReader` per D7 (one indexed query per key set, finished workouts only, current workout excluded) and the "Last result" requirement (most recent, per option, Nth or last set, skipped-only workouts ignored). Verify with Robolectric Room tests, including one that asserts by query count one indexed query per key set
- [ ] 4.2 Deliver the "Minimal PB during logging" requirement (`MinimalPb` per tracking type, effective thresholds, assisted direction, warm-ups and out-of-range values excluded) and the "Warm-up sets never count for progression" requirement. Verify with pure JUnit
- [ ] 4.3 Deliver the "Weight-increase suggestion" requirement (`IncreaseSuggestion`: all preconditions, next gym step, assisted step down, fallback increment, top of range, tap applies to pending working sets) and the "First time for never-done combinations" requirement. Verify with pure JUnit and ViewModel tests
- [ ] 4.4 Deliver the "Each set shows target, last result and PB" requirement in `SetRow` (omitted values, "First time" pill, rich tooltip details, TalkBack reading). Verify with Compose tests and screenshots
- [ ] 4.5 Run `.\gradlew.bat quickCheck` and confirm it passes

## 5. The user changes the workout on the fly without touching the plan

- [ ] 5.1 Deliver the "Do a pending exercise now", "Change only what cannot be done as planned" (plain-text equipment, quiet Change action and sheet, only Skip after the first completed set), "Values follow the changed equipment" (stats follow the option, plan target only for the planned option) and "Replace an exercise" requirements as `WorkoutEdit`s with undo, choosing the replacement with its equipment in exercise-master-data's `ExercisePickerSheet` (the same exercise with other equipment becomes an equipment change). Verify with pure, ViewModel and Compose tests, including that the plan session is unchanged
- [ ] 5.2 Deliver the "Add an exercise mid-workout" (`ExercisePickerSheet` returning exercise and equipment, end of list, 3 sets, limits hide add actions), "Add a set", "Skip an exercise" and "Skip and reopen sets while active" requirements. Verify with pure and ViewModel tests and Compose tests for undo and reopen
- [ ] 5.3 Deliver the "Execution-time recovery warnings" requirement per D12 (`RecoveryExecutionCheck` for quick workouts and added or replaced entries, pills with `DetailPopup`, nothing when Off, never blocking). Verify with ViewModel tests using a fake check and recovery inputs
- [ ] 5.4 Run `.\gradlew.bat quickCheck` and confirm it passes

## 6. The session progress bar, the expanded list and the mini workout bar let the user move around freely

- [ ] 6.1 Deliver the "Session progress bar" requirement (weighted segments with status shapes and icons, current marker, same-frame updates, 40 exercises without scrolling, merged TalkBack summary). Verify with Compose tests and greyscale screenshots
- [ ] 6.2 Deliver the "Expanded exercise list with jump, swap and reorder" requirement: `BottomSheetScaffold` peek and expand, Jump, Do now, drag through `ReorderableLazyList`, Move up/down with announcements, back collapses first, log-only order. Verify with Compose gesture tests and a plan-unchanged test
- [ ] 6.3 Deliver the "Tablet shows the list beside the current exercise" requirement (two panes at ≥ 840 dp). Verify with screenshots at 600, 840 and 1,280 dp
- [ ] 6.4 Deliver the "Mini workout bar on every other screen" requirement: add the bottom accessory slot to app-shell's `DenzNavigationScaffold` per D10 (adds to app-shell: above the bar on phones, beside the rail on tablets, stays visible when the bar hides on scroll, its height in the content padding), `MiniWorkoutBar` in that slot and on `LogDetailRoute`, `MiniBarViewModel`, name, current exercise, elapsed time, empty cooldown slot, tap to return, hidden on the workout screen and when no workout is owned. Verify with Compose tests on each top-level destination, Settings and the log detail, a hide-on-scroll test and a scroll-to-end test
- [ ] 6.5 Run `.\gradlew.bat quickCheck` and confirm it passes

## 7. Notes on workouts, exercises and sets, and machine-settings notes that come back per gym

- [ ] 7.1 Deliver the "Notes on workouts, exercises and sets" requirement (plain text ≤ 1,000, inline errors, read-only plan notes, autosave). Verify with ViewModel and Compose tests
- [ ] 7.2 Deliver the "Machine-settings note per exercise and gym" requirement with `MachineNoteRepository` and derived ids per D3 (shown per gym, editable, ≤ 200). Verify with Robolectric Room tests and a two-device harness test for the "Same machine note on two devices" scenario
- [ ] 7.3 Run `.\gradlew.bat quickCheck` and confirm it passes

## 8. A workout is never lost: it survives process death, auto-finishes when abandoned, asks for review and can continue on another device

- [ ] 8.1 Deliver the "Workouts survive process death" requirement: rehydration after the first frame, restored `WorkoutRoute` with sheet and scroll state, typed values flushed on `ON_STOP`. Verify with Robolectric recreation tests and an instrumented process-kill test
- [ ] 8.2 Deliver `AutoFinishRules` and `AutoFinishSupervisor` per D9 for the "Abandoned workouts auto-finish" requirement (inactivity, midnight in the start zone, new start, earliest wins, due-instant semantics, owner install only, all rules off). Verify with pure tests incl. DST and zone cases, and supervisor tests with a fake clock, lifecycle and sync arrival
- [ ] 8.3 Deliver the "Auto-finished workouts ask for review" requirement (review count, note on the log detail and the Home card, dismiss synced, none when nothing skipped) and the "Continue a workout on another device" requirement (ownership transfer, hidden while busy). Verify with ViewModel tests and two-device harness tests
- [ ] 8.4 Deliver the "Settings Workout section" requirement per D17 (three synced auto-finish rows with the timeout stepper, two device switches) and the "Keep the screen on during workouts" and "Haptic feedback on set done" requirements. Verify with Settings ViewModel and Compose tests, a two-device sync test for the user preferences, and Robolectric assertions on the keep-screen-on flag and haptic calls
- [ ] 8.5 Run `.\gradlew.bat quickCheck` and `.\gradlew.bat connectedCheck` and confirm both pass

## 9. The user reviews and edits past workouts, sees volume, and saves a quick workout as a session

- [ ] 9.1 Deliver the "Log detail shows a performed workout" requirement (`LogDetailRoute` from the calendar and after finish, start time in the log's zone, active-and-owned routes to the workout screen, in-progress elsewhere shows Continue here). Verify with ViewModel, navigation and Compose tests
- [ ] 9.2 Deliver the "Past workouts can be edited" requirement (values, completed ↔ skipped, add and remove sets with undo, notes, plan untouched, derived values follow). Verify with ViewModel and Room tests and a two-device harness test for the "Edits on two devices" and "Discard wins" scenarios
- [ ] 9.3 Deliver the "Volume uses bodyweight when known" requirement with `VolumeRules` and the `BodyweightSource` seam bound to `NoBodyweight` per D13 (reps fallback, assisted clamped). Verify with pure tests and a fake source returning a bodyweight
- [ ] 9.4 Deliver the "Save a quick workout as a session" requirement with `SessionFromWorkout` and `PlanWriter`'s subtree insert (draft program, completed sets only, warm-ups kept, undo and Open, not offered for planned workouts). Verify with pure tests and a Robolectric test reading the created plan
- [ ] 9.5 Deliver the "Stored and synced workout data cannot break logging" requirement per D16. Verify with tests seeding invalid values, unknown codes, dangling rows and invalid zones
- [ ] 9.6 Run `.\gradlew.bat quickCheck` and confirm it passes

## 10. Other features can follow the live workout, and logging stays fast, accessible and private end to end

- [ ] 10.1 Deliver the "Workout progress is available to other features" requirement per D15 (`active` snapshot with entry, exercise, option and set ids, `ensureLoaded`, buffered `events` for set completed, undone and finished, `observeLatestFinishedAt`, `observePendingReviews`, `afterFinishDestination`). Verify with Turbine tests, an on-demand load test after a simulated process death, and a slow-consumer test showing logging is not delayed
- [ ] 10.2 Deliver the "The workout screen is accessible" requirement across the workout screen, list, mini bar and log detail (200% in portrait and landscape with SET DONE and steppers visible, 56 dp primary controls, TalkBack readings). Verify with ATF-checked Roborazzi screenshots and Compose assertions
- [ ] 10.3 Deliver the "Workout content never reaches system logs" requirement (Konsist rule from D21 and a captured-log check in the Maestro flow). Verify that the rule fails on a violating sample
- [ ] 10.4 Deliver the functional part of the "Workout screen performance" requirement: the tap shows before the write, only the affected rows recompose, and there is no main-thread I/O. Verified by ViewModel and Compose tests and StrictMode in the Maestro flow
- [ ] 10.5 Add the Maestro flow from D23 (offline planned workout journey incl. da-DK typed input, mini bar, process kill, finish, log edit, quick workout saved as a session) to the smoke set. Cover the "Logging works offline and signed out" and "Focus mode works offline and signed out" requirements. Verify it passes locally
- [ ] 10.6 Run `.\gradlew.bat quickCheck`, `.\gradlew.bat connectedCheck` and `maestro test android\maestro` and confirm all pass

## 11. The owner can build a signed, versioned release bundle and install Denz from the Google Play internal testing track

- [ ] 11.1 Introduce `android/buildSrc` per D20 with the version formula (`android/version.properties` at 0.1.0), the monotonic check in `android-assemble`, the repository keystore scan in `quickCheck` and the debug-key guard, replacing app-shell's interim debug-key release signing with the `DENZ_UPLOAD_*` signing config (unsigned when absent). Verify with `buildSrc` unit tests and the `android-assemble` job's commands run locally (unsigned `bundleRelease`, version check against the merge base, workflow lint), and cover the "Owner builds reach the Google Play internal testing track" scenarios for missing key, debug key, keystore and version code
- [ ] 11.2 (owner, after the PENDING upload-key approval) Create the upload key with `keytool` per play-readiness D2, create the app `dk.rohden.denz` in Play Console, enrol Play App Signing and set up the internal testing track with the owner as tester. Verify that Play Console > App integrity lists both certificates and record their SHA-1 fingerprints in the PR
- [ ] 11.3 Add both confirmed SHA-1 fingerprints to `infra/identity/env/dev.tfvars` `android_signature_hashes`. Verify formatting, validation and identity root tests for the exact redirects. After independent clearance the agent prepares and applies the separately owner-approved dev identity plan under `sign-in` D5 and `azure-foundation` D4. Verify a clean re-plan and record only the redacted outcome in the PR
- [ ] 11.4 (owner) Build the signed bundle locally, tag `v0.1.0` on the merged commit, upload it to the internal testing track and install it from Play on the S25 Ultra. Verify that sign-in to dev works and that Settings > About shows 0.1.0 (1000)
- [ ] 11.5 Run `.\gradlew.bat quickCheck` and confirm it passes

## 12. The complete workout logging feature passes every local check and is ready for the owner's real gym session

- [ ] 12.1 Run the local checks behind `android-quick`, `android-assemble`, `android-device` and the backend checks for the contract entries (`docs/foundation/testing.md`, "Local verification"), and confirm from the `deploy-dev` workflow file that it will deploy the sync allowlist after merge
- [ ] 12.2 Add owner checkpoint instructions to the PR description: install from the internal testing track (or a local release build if the key approval is still pending), and what to try in a real gym session (start from the calendar, gym choice, steppers, typed values, SET DONE, undo, Change equipment, Do now, plate calculator, machine note, leave via the mini bar, an app kill, finish, edit the log, a quick workout saved as a session). Verify the steps against a local emulator
- [ ] 12.3 Deliver the security review per `docs/foundation/security.md`, run by a reviewer separate from the implementer: map each threat in design.md's Security section to its mitigation and the test that proves it, check untrusted-input validation, secrets and personal data in code/logs/fixtures, permissions, exported components and RBAC, and new dependencies and actions, and run the local scans (`docs/foundation/testing.md`, "Local verification") with no new suppression. Record findings with severity, status and evidence in the PR body; an open HIGH or CRITICAL finding blocks the PR. Verified by the findings table in the PR and the local scan output
- [ ] 12.4 Run `.\gradlew.bat quickCheck`, `.\gradlew.bat connectedCheck` and `maestro test android\maestro` and confirm all pass

## Workflow follow-up

- Owner hands-on checkpoint: log a real gym session with the Play-installed build on the S25 Ultra before `timers-notifications` starts. Record the feedback in the PR.
- Archive the change after the PR is merged and the checkpoint feedback is resolved.

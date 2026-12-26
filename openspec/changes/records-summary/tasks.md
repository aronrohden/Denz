# Tasks

## 1. During a workout, Reps × Weight sets show their real PB from the records engine instead of the minimal PB

- [ ] 1.1 Deliver the core of "Records are derived per exercise and equipment option", "Only completed working sets count" and "What counts as a new record" in `domain.records` per design D3/D4: record keys, input rows, ordering, strict comparison with ties never new, first-time baselines, and the timeline fold with current, as-of and per-workout events. Driven first by pure JUnit tests for each scenario and the seeded property tests (prefix fold, brute-force best, no tie events)
- [ ] 1.2 Deliver "Heaviest weight at the qualifying reps", "Estimated one-rep max" (Epley over 1–12 reps) and "Most reps at a weight" with weight buckets, plus "Weight-entry conventions decide record direction" for total, per hand, single, stack, weighted, assisted and bodyweight options. Verified by pure JUnit tests for every scenario of those requirements, including values entered in lb
- [ ] 1.3 Add `RecordsRepository.observeTimelines` with the memo per design D5/D6 on workout-logging's `HistoryReader.observe` rows (which already carry set id, `completed_at`, positions and tracking-type/convention copies), reading effective thresholds from `ExerciseRepository`, dropping out-of-range, non-finite and unknown-code rows, and excluding other installs' active workouts. Verified by Robolectric + in-memory Room tests for memo hits on unchanged rows, refolds on change, memo release without collectors, the "Another device's active workout", "Discarded workout never counts" and "Out-of-range value never counts" scenarios
- [ ] 1.4 Deliver "PB shown during logging" and "Records are shown in the user's units and region format" for Reps × Weight: remove `MinimalPb` and its call sites, show the main record from `LiveRecords` on each working set including earlier sets of the same workout, open `RecordsTooltipContent` in a rich tooltip, follow a change of equipment, and format through `records.ui.RecordTexts` per design D9. Verified by `WorkoutViewModel` tests with Turbine, Compose/Roborazzi tests of the PB line and tooltip under da-DK/en-US and kg/lb, and migrated tests for the former minimal-PB scenarios
- [ ] 1.5 Add the Konsist rules from design D15 (allowed packages, pure domain, no clock or zone calls, no Room types in `records.ui`/`summary.ui`, no record entity or sync registration, no record values in logs). Verify each rule detects a violating sample
- [ ] 1.6 Run `.\gradlew.bat quickCheck` and confirm it passes

## 2. Reps, Duration, Distance, Distance + Duration and Weight + Distance exercises show their records, including pace with a minimum distance

- [ ] 2.1 Deliver "Reps, duration and distance records", "Distance and duration records with minimum distance for pace" and "Weight and distance record with minimum distance" in `RecordRules` per design D3, with pace in seconds per metre and the main record per tracking type. Driven by pure JUnit tests for every scenario, including the 5 km qualifier and the no-qualifying-run case
- [ ] 2.2 Show these records on the workout screen PB line and tooltip with durations as m:ss or h:mm:ss, metres below 1 km, km or mi, and pace per km or per mi (8:03 /mi). Verified by ViewModel tests and Roborazzi screenshots for each tracking type in light/dark and at 200% font scale
- [ ] 2.3 Deliver "Unreadable data never breaks records": options with unknown tracking types or conventions get no records and other records are unaffected. Verified by repository and ViewModel tests with a synced unknown code
- [ ] 2.4 Run `.\gradlew.bat quickCheck` and confirm it passes

## 3. Completing a set that beats a record shows a New PB badge with a short celebration, haptic and announcement

- [ ] 3.1 Deliver "New record detected when a set is completed" with `LiveRecords` per design D7: per-set new record types during the active workout, one badge listing every new type, warm-ups never celebrated, and the badge removed by Undo last set or an edit. Driven by pure JUnit tests for `LiveRecords` and `WorkoutViewModel` tests with fake store events
- [ ] 3.2 Deliver "In-workout celebration": `PbBadge` with the personal-record gold, trophy icon and text, a one-shot celebration of at most 500 ms built from `DenzMotion` tokens, played only for freshly completed sets (never after rehydration, sync or old-set edits), instant with "Remove animations", one extra haptic gated by "Haptic feedback on set done", and the TalkBack announcement. Verified by Compose tests with a controlled clock and animator scale 0, a Robolectric haptic assertion for setting on and off, an announcement test, and greyscale Roborazzi screenshots
- [ ] 3.3 Deliver "Records work offline and signed out" for detection: an offline, signed-out workout detects and shows a new record at once. Verified by a ViewModel test with no network or account and by the timing test that detection finishes within 5 ms with 5,000 earlier sets
- [ ] 3.4 Run `.\gradlew.bat quickCheck` and confirm it passes

## 4. Records stay correct after log edits, discards, synced logs and threshold changes, with visible progress for long recalculations

- [ ] 4.1 Deliver "Records follow log changes": edits, added and removed sets, completed ↔ skipped, discard and undo of discard, and synced arrivals refold only the affected keys and update shown records without reopening a screen. Verified by Robolectric + Room repository tests and a workout-screen ViewModel test for "Records update while shown"
- [ ] 4.2 Deliver "Records follow threshold changes": option minimum reps and minimum distance and the global default refold observed keys without a query, and options with their own threshold ignore the default. Verified by repository tests with fake thresholds for each scenario
- [ ] 4.3 Deliver "Long recalculations show non-blocking progress": `RecomputeStatus` progress while refolds are pending and restart on new input per design D6, `UpdatingRecordsPill` after the 300 ms debounce on the PB line and summary victories, and progress on the Settings Planning "PB minimum reps (default)" row, with previous values kept on screen. Verified by repository tests with a controlled dispatcher, Settings and workout Compose tests, and a JVM timing test folding all keys over 100,000 generated rows
- [ ] 4.4 Deliver "Records are never synced": two devices with the same logs show the same records and no record data appears in uploads. Verified with sync's two-device harness and the registry check
- [ ] 4.5 Run `.\gradlew.bat quickCheck` and confirm it passes

## 5. Finishing a workout opens a summary that leads with new PBs, shows the session stats and volume, and offers Edit log and Done

- [ ] 5.1 Deliver "Summary opens after finishing a workout" per design D12: `WorkoutSummaryRoute` in the root NavHost, workout-logging's `afterFinishDestination(workoutId)` repointed to it, the finish undo prompt on the summary reopening the active workout, and "Pinned Edit log and Done" with Done and back returning to the opening destination. Driven by navigation and ViewModel tests for each scenario
- [ ] 5.2 Deliver "Victories come first", "New personal records in the summary" and "Session stats" with `RecordsRepository.observeSessionRecords`: best new value per type with the record it beat, the count header, workout order, no first-time entries, duration (auto-finished ending at the last completed set), exercises done, working sets and the read-only status strip. Verified by `WorkoutSummaryViewModel` tests with Turbine and Roborazzi screenshots
- [ ] 5.3 Deliver "The summary is never empty" with `SummarySections` per design D12, and the volume line with bodyweight reps from `VolumeRules` and `BodyweightSource`. Verified by pure JUnit tests for every lead rule and Compose tests for the no-victories, duration-only and nothing-completed cases
- [ ] 5.4 Deliver "Auto-finished workouts show the review note" with the Review action opening the log detail and following the review rules, and the discarded-elsewhere state. Verified by ViewModel and Compose tests for each scenario
- [ ] 5.5 Deliver "Summary works offline and signed out" and "Summary layout and accessibility": capped content width on tablets, 200% font in portrait and landscape with pinned actions reachable, TalkBack descriptions for strip and victories, and meaning never by colour alone. Verified by Roborazzi with ATF on phone and tablet, light and dark
- [ ] 5.6 Run `.\gradlew.bat quickCheck` and confirm it passes

## 6. The summary compares the volume or distance with everyday objects from a reviewed catalogue

- [ ] 6.1 Deliver "Comparison catalogue and choice" in `domain.comparison` per design D10: the drafted catalogue (at least 8 mass and 6 distance items with cited sources pinned in a test fixture), the chooser with the [2, 20] preference, the per-workout stable choice and fallbacks, and count formatting. Verified by pure JUnit tests for each scenario, including determinism per seed
- [ ] 6.2 Deliver "Volume with a fun comparison" on the summary: plural names from resources through `records.ui.ComparisonTexts`, units following the setting with the count unchanged, the distance line with a distance comparison, and no comparison below the lightest item. Verified by ViewModel tests and Roborazzi screenshots under da-DK/en-US and kg/lb
- [ ] 6.3 List the drafted catalogue content for owner review in the PR description and verify every item appears there with its source
- [ ] 6.4 Run `.\gradlew.bat quickCheck` and confirm it passes

## 7. The summary celebrates new records once and hosts achievements, goal progress and the body card when later changes provide them

- [ ] 7.1 Deliver "Summary celebration" per design D13: plays only after Finish with PB or achievement victories (including an achievement that arrives after the summary opened), at most 800 ms from `DenzMotion` tokens, never again after rotation or process death, instant with "Remove animations", one haptic gated by "Haptic feedback on set done", and none without victories. Verified by Compose tests with a controlled clock and animator scale, a saved-state restore test and a Robolectric haptic assertion
- [ ] 7.2 Deliver "Achievements and goal progress from this session" and "Body card when due" with the hooks from design D11 (`SessionAchievementsSource`, `SessionGoalProgressSource` with the optional before/after texts, `SummaryBodyCardSource` with empty bindings) and the body card slot. Verified by ViewModel and Roborazzi tests with fakes showing each hook filled and empty, goal progress with and without texts, and goal progress leading when there are no PBs
- [ ] 7.3 Run `.\gradlew.bat quickCheck` and confirm it passes

## 8. Any finished workout's summary can be reopened from its log detail and always matches the current logs

- [ ] 8.1 Deliver "Summary reachable from the log detail": a Summary action in the log detail top bar for completed and auto-finished workouts, hidden for workouts in progress, opening the summary without a celebration. Verified by log detail Compose and navigation tests
- [ ] 8.2 Deliver "Summary follows log changes": victories, stats and volume update while shown when the workout, earlier logs or thresholds change, including a corrected earlier log removing a later victory. Verified by `WorkoutSummaryViewModel` tests with in-memory Room edits
- [ ] 8.3 Run `.\gradlew.bat quickCheck` and confirm it passes

## 9. The whole records and summary journey passes end to end within its performance targets

- [ ] 9.1 Extend the Maestro smoke flow: offline, start a workout, complete a PB set and see the badge, finish, see the summary with the victory and comparison, Edit log and correct the set, return to the updated summary, Done, then reopen the summary from the calendar's log detail, StrictMode clean. Verify it passes locally and in the `android-device` job
- [ ] 9.2 Deliver "Records performance" and "Summary performance" measurement: macrobenchmark journeys for SET DONE to badge, Finish to summary first content and frame timing during the celebration and summary scroll; baseline profile extended with the summary and records tooltip; Compose stability check covering the new UiState and record models. Verify the benchmarks run on a local device or emulator and record the results in the PR
- [ ] 9.3 Add the assumed rules for owner review to the PR description (Epley over 1–12 reps, ties, first-time baselines, records within the same workout, reused haptics setting, auto-finished duration, exercise done rule, comparison range and catalogue) and verify each matches the spec text
- [ ] 9.4 Deliver the security review per `docs/foundation/security.md`, run by a reviewer separate from the implementer: map each threat in design.md's Security section to its mitigation and the test that proves it, check untrusted-input validation, secrets and personal data in code/logs/fixtures, permissions, exported components and RBAC, and new dependencies and actions, and confirm `security-scan`, `dependency-review` and `codeql` are green with no new suppression. Record findings with severity, status and evidence in the PR body; an open HIGH or CRITICAL finding blocks the PR. Verified by the findings table in the PR and the green scan checks
- [ ] 9.5 Run `.\gradlew.bat quickCheck`, `.\gradlew.bat connectedCheck` and `maestro test android\maestro` and confirm all pass, and confirm all required CI checks are green on the PR

## Workflow follow-up

- Owner reviews the comparison catalogue and the assumed record rules in the PR.
- Archive the change after the PR is merged.

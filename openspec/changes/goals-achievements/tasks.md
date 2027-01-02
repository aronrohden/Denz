# Tasks

## 1. The user creates a performance goal offline from Home > Progress, sees its baseline or the already-met message, and finds it in the goals list

- [ ] 1.1 Deliver the `goal` table, DAO and migration per design D3 (sync-ready convention, indexes, unknown codes preserved and hidden), its `SyncRegistry` and `sync-types.json` entry per D13, and `GoalReferenceCheck` joining the exercise reference set per D5. Verified by the schema convention, schema ↔ registry ↔ contract and reference-check tests in `quickCheck` and a `MigrationTestHelper` test in `connectedCheck`
- [ ] 1.2 Deliver the pure performance rules in `domain.goals` per design D4.1, D4.2 and D4.7: offered target kinds per tracking type and convention, mapping to records types with the goal's own qualifier, pace conversion for time for a distance, baseline with its date, inferred direction, already met with equality, limits and ranges. Driven by JUnit tests for the "Performance goal targets", "Baseline from history", "Already met at creation" and "Direction is inferred" scenarios, including assisted, rep maximum, option filter and warm-ups
- [ ] 1.3 Deliver `GoalWriter` and `GoalRepository` create per design D5 (single writer, re-check of limit and already met inside the transaction, `IdGenerator`/`Clock`) and `GoalEvaluationRepository.observeDraft` over the new `RecordsRepository.observeSets`, with the workout's zone on record sets, per D4.1/D6/D7. Verified by Robolectric in-memory Room tests with Turbine for the sets and setup per key, no "Updating records" caused by goals, create, the 50-goal limit and a goal met between preview and Create
- [ ] 1.4 Deliver the "Create a goal" requirement for the Performance type: `GoalEditorRoute` with type row, exercise-master-data's `ExercisePickerSheet` (exercise with equipment), target-kind chips, reps stepper, unit-aware decimal input, the preview card ("Now: …" or the already-met message) and the pinned Create goal action disabled with its reason, state in `SavedStateHandle`. Driven by ViewModel tests and Roborazzi screenshots (light/dark, phone/tablet, 200% portrait/landscape, ATF) for each editor scenario including leaving without creating
- [ ] 1.5 Deliver the goals list (`GoalsRoute`, Active then History order per design D10) and a first `ProgressSlots.goals` binding with the "Set a goal" empty state, up to 3 active goals and "All goals", registered in the Home graph composition root. Verified by Compose tests inside progress-views' fake host for the "Goals are global", "Goal history" and "GOALS section on Home > Progress" scenarios, plus a test that a deleted program leaves a goal unchanged
- [ ] 1.6 Deliver "Goals work offline and signed out" for creation: no network or sign-in needed and no main-thread I/O. Verified by a Robolectric test with a fake offline `NetworkMonitor` and signed-out state, and the Konsist rules from design D15 (packages, pure domain, single writer, no Room in UI, no logging of goal values)
- [ ] 1.7 Run `.\gradlew.bat quickCheck` and `.\gradlew.bat connectedCheck` and confirm both pass

## 2. The user follows an active goal's progress and pace, and edits, extends or abandons it with undo

- [ ] 2.1 Deliver `PaceRule`, `GoalStatusRule` and the progress rule per design D4.5/D4.6 (28-day window, 3-point minimum, least-squares projection to the deadline, achieved-first status, expiry from the day after the deadline in the current zone, progress from baseline or zero, clamped). Points are the best value per workout since creation (D4.1), also when it does not improve. Driven by JUnit tests with fixed dates and zones for the "Progress", "Pace towards a deadline", "Goal statuses and expiry" and "Optional deadline" scenarios
- [ ] 2.2 Deliver `GoalEvaluationRepository.observeAll` per design D7 with the per-goal memo, type-gated inputs and `DayTicker`. Verified by Robolectric tests with Turbine that a new set re-evaluates only the goals of its key, that a midnight tick expires a goal, and by a seeded property test that memoised evaluation equals fresh evaluation
- [ ] 2.3 Deliver `GoalDetailRoute` per design D10: status pill, value and progress, pace with its explanation popup, `DenzLineChart` with points, target line and the baseline-to-deadline line, read-only states for achieved and abandoned goals. Verified by ViewModel tests and Roborazzi screenshots per status including greyscale checks and TalkBack descriptions for the "Goal screens are accessible" scenarios
- [ ] 2.4 Deliver the "Edit an active goal", "Extend an expired goal" and "Abandon a goal" requirements: autosaved target and deadline edits with the refused-target message, Extend with a deadline picker limited to today or later, Abandon and Extend with undo prompts, through `GoalWriter`. Driven by ViewModel tests with Turbine and Compose tests for each scenario
- [ ] 2.5 Run `.\gradlew.bat quickCheck` and confirm it passes

## 3. Finishing a workout that meets a performance goal records one achievement and shows it, with goal progress, on the workout summary

- [ ] 3.1 Deliver the `achievement` table, DAO, migration and sync registration per design D3/D13, and `recordAchievement` per D8 (deterministic id, insert, move to earlier evidence, no-op on equal or later evidence, no-op on tombstones, never removed). Verified by schema/registry tests, `MigrationTestHelper` in `connectedCheck`, and Robolectric tests plus a seeded property test that random arrival orders converge on the earliest evidence
- [ ] 3.2 Deliver `AchievementRecorder` per design D7 for performance goals: started after the first frame, evidence only from finished workouts after goal creation and before the end of the deadline day, nothing for active or discarded workouts, no removal after a log correction. Driven by Robolectric tests for the "What meets a goal", "Achievement is recorded when the evidence is final" and "Achievements are facts once earned" scenarios
- [ ] 3.3 Deliver the summary hooks per design D9: `GoalSessionAchievementsSource` and `GoalSessionProgressSource` replacing the empty bindings, `SessionGoalDelta` before/after per type, and filling the existing before/after texts of records-summary's `SessionGoalProgress`. Verified by ViewModel and Roborazzi tests of the summary for the "Achievements on the workout summary" and "Goal progress on the workout summary" scenarios, including the celebration when an achievement arrives after the summary opened
- [ ] 3.4 Run `.\gradlew.bat quickCheck` and `.\gradlew.bat connectedCheck` and confirm both pass

## 4. A set that reaches a goal during a workout shows "Goal reached" with one short celebration, and undo removes it

- [ ] 4.1 Deliver `LiveGoals` and `observeLive(workoutKeys)` per design D9 (timeline `asOf` the workout per performance goal, finished period total per volume goal, first crossing set, inside the existing mapping pass). Driven by JUnit tests for crossing, earlier sets in the same workout, sets done before the goal was created, an undone Finish, undo and edit
- [ ] 4.2 Deliver the "Goal reached during a workout" and "Goal celebration on the workout screen" requirements in `workout.ui`: `GoalReachedBadge` (secondary, check icon, text), celebration from the fresh mark of `WorkoutViewModel.setDone`, shared with new records and judged once per design D9, with `CelebrationModifier` and the brief badge when the set is out of view, haptic gated by "Haptic feedback on set done", polite announcement, no celebration after restore or rotation or for a set completed from the notification, combined with a PB on the same set. Verified by ViewModel tests with Turbine, Compose tests with a controlled clock and animator scale 0, a Robolectric haptic assertion and Roborazzi screenshots
- [ ] 4.3 Run `.\gradlew.bat quickCheck` and confirm it passes

## 5. The user browses the achievements archive and opens an achievement with its details and journey chart

- [ ] 5.1 Deliver `JourneyPoints` per design D10 (points from creation to the achievement, always including the stored baseline and value, deadline line). Driven by JUnit tests for the "Journey chart" scenarios including removed source data
- [ ] 5.2 Deliver `AchievementsRoute` and `AchievementDetailRoute` per design D10: newest-first list, title, value, date in the evidence zone, source line with a log link or "no longer available", time taken, journey chart and its TalkBack description. Verified by ViewModel tests and Roborazzi screenshots for the "Achievement details", "Achievements archive" and "Achievement screens are accessible" scenarios with 500 achievements
- [ ] 5.3 Run `.\gradlew.bat quickCheck` and confirm it passes

## 6. Volume goals count weight lifted or distance in a week or month, reach their target and expire or extend at period end

- [ ] 6.1 Deliver the volume rules per design D4/D6: periods from the region's first day or calendar month, optional exercise filter, totals from progress-views' aggregates with bodyweight lookup, waiting for `coveredFrom`, the crossing workout as evidence, running-total pace, using progress-views' `ExerciseWork` per-exercise `distanceM` and `workingSets` per D6. Driven by JUnit and Robolectric tests for the "Volume goals" scenarios and the volume pace and extend scenarios
- [ ] 6.2 Deliver the Volume type in the editor (weight or distance, period choice, exercise filter) and its rows, detail and summary progress. Verified by ViewModel tests and Roborazzi screenshots, including the already-met volume scenario and "Extend a volume goal"
- [ ] 6.3 Run `.\gradlew.bat quickCheck` and confirm it passes

## 7. Weekly consistency goals show this week's count and streaks on weeks that never change with the region

- [ ] 7.1 Deliver `GoalWeeks` and `Streaks` per design D4.4: the stored first day captured at creation, counted sessions (finished, at least one completed working set, planned or quick, local date in the log's zone), creation week counting all its sessions, current and best streak. Driven by JUnit tests under da-DK and en-US for the "Weekly consistency goals", "Sessions that count for weekly goals", "Weeks start on the region's first day, fixed per goal" and "Streaks" scenarios, including DST weeks and a region change
- [ ] 7.2 Deliver the weekly type in the editor, rows ("2/4 this week", streak), the detail week strip with met/missed icons, and summary progress "2/4 → 3/4". Verified by ViewModel tests and Roborazzi screenshots including greyscale week icons, and a test that no achievement is ever recorded for a weekly goal
- [ ] 7.3 Run `.\gradlew.bat quickCheck` and confirm it passes

## 8. Phase and program completion goals track sessions done, pace against the projected end, and are achieved when the phase or program completes

- [ ] 8.1 Deliver the completion rules per design D4.3/D4.5 on the schedule projection: finite phases and programs only, done of total, completion with skipped sessions, end early and skipped phase, completion after creation in the current or a later run, program completion from the lifecycle, projected-end pace, draft programs, and the read-only projection accessor if missing. Driven by JUnit tests with fixed dates for the "Phase and program completion goals" and "When a phase counts as completed" scenarios and the completion pace scenarios
- [ ] 8.2 Deliver the completion types in the editor (program and finite phase pickers), rows, detail, recorder evidence (phase or program source with the last session) and the summary listing. Verified by Robolectric recorder tests with a fake projection, including completion by a skip decision, and Roborazzi screenshots
- [ ] 8.3 Run `.\gradlew.bat quickCheck` and confirm it passes

## 9. Body goals are hidden until body metrics exist, and with a body data source they baseline, progress and are achieved by a new entry

- [ ] 9.1 Deliver the `BodyGoalSource` hook bound to the empty `NoBodyGoalData` (stays empty until `body-metrics` binds it) and `BodyGoalMetric` per design D11, the body rules (latest entry as baseline, inferred or chosen direction, entries measured after creation, ranges), and the Body type hidden and body inputs never collected while the source is unavailable. Driven by JUnit tests and Robolectric tests with a fake available source for the "Body goals" scenarios, including the backdated entry and the explicit direction choice
- [ ] 9.2 Deliver the Body type in the editor, rows and detail with cm/in following the distance unit, and recording on a saved entry, using the fake source. Verified by ViewModel tests and Roborazzi screenshots, and record the `body-metrics` binding follow-up in the PR description
- [ ] 9.3 Run `.\gradlew.bat quickCheck` and confirm it passes

## 10. Home > Progress highlights new achievements, lists recent ones and shows the ACHIEVEMENTS entry

- [ ] 10.1 Deliver `AchievementSeenStore` per design D12 (seen and celebrated sets, 500-id cap, silent baseline on first run) and `GoalRecentAchievementsSource` replacing `NoRecentAchievements`. Verified by Robolectric tests with a temp DataStore and Turbine
- [ ] 10.2 Deliver "New" achievement rows with one celebration in the GOALS slot and `AchievementsEntryHost` as `ProgressSlots.achievementsEntry` (count, latest, "New" mark, empty text), with seen marking on opening. Verified by Compose tests inside progress-views' fake host for the "New achievements are highlighted", "Achievements archive" and "Celebration stays in the app" scenarios, and the Konsist ban on notification classes
- [ ] 10.3 Run `.\gradlew.bat quickCheck` and confirm it passes

## 11. Goals and achievements sync between phone and tablet and converge on one achievement per goal

- [ ] 11.1 Verify with sync's two-device harness the "Goals sync across devices" and "Achievements sync" scenarios: goal appears on the tablet, concurrent target and deadline edits, sign-in upload, abandon on one device while the other achieves, both devices detect, earlier evidence arrives later, a weekly goal on devices with different regions. Fix any gap found in the recorder or readers
- [ ] 11.2 Deliver the "Untrusted goal data" handling per design D14 (unknown codes hidden and preserved, invalid values, dangling references with Abandon only, achievements before their goal hidden) and extend the portable-format privacy test with goals and achievements present for the "Goals stay personal" and "Achievements stay personal" scenarios. Verified by Robolectric and JVM tests, and `dotnet test backend` for the generic contract tests
- [ ] 11.3 Run `.\gradlew.bat quickCheck` and `dotnet test backend` and confirm both pass

## 12. The complete goals and achievements journey runs offline in the smoke flow with the performance guards

- [ ] 12.1 Add the Maestro journey per design D16 (offline: create a goal with the already-met message first, workout, goal badge, finish, summary achievement, Progress "New" row, archive, detail) to the smoke set, StrictMode clean. Verify it passes locally on an emulator
- [ ] 12.2 Deliver the functional part of the "Goal evaluation performance" and "Achievement detection performance" requirements: evaluation runs off the main thread and only for affected goals, and the stability check covers the new UiState models. Verified by tests with a controlled dispatcher that assert which goals are re-evaluated, and the stability check
- [ ] 12.3 Deliver the security review per `docs/foundation/security.md`, run by a reviewer separate from the implementer: map each threat in design.md's Security section to its mitigation and the test that proves it, check untrusted-input validation, secrets and personal data in code/logs/fixtures, permissions, exported components and RBAC, and new dependencies and actions, and run the local scans (`docs/foundation/testing.md`, "Local verification") with no new suppression. Record findings with severity, status and evidence in the PR body; an open HIGH or CRITICAL finding blocks the PR. Verified by the findings table in the PR and the local scan output
- [ ] 12.4 List the assumed rules and open questions from design.md for owner review in the PR description, then run `.\gradlew.bat quickCheck`, `.\gradlew.bat connectedCheck` and `maestro test android\maestro` and confirm all pass, and run every other local check for the areas the change touched (`docs/foundation/testing.md`, "Local verification")

## Workflow follow-up

- `/opsx-update` of `body-metrics` so it binds `BodyGoalSource` and shares its metric list and units (design D11).
- Archive the change after the PR is merged.

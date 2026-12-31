# Design

## Context

This change builds on unarchived changes and reuses their decisions by name without redefining them:
- `app-shell`:
  - components: `DenzNavigationScaffold` (D6/D7, which has no bottom accessory slot; this change adds it, D10), `DenzScaffold`, `PinnedActionBar`, `DenzTopAppBar` with overflow, `StatusPill`/`StatusIcon`, `DetailPopup`, `PillRow`, `DenzIcons`;
  - undo and one-shot prompts as UiState (D4) and the `UndoSnackbar` window (D12: long duration, about 10 s, extended by the platform's accessibility timeout), called "the undo window" below;
  - `domain.format`: strict decimal parser, regional formatting, region-neutral form, plus `RegionalSettings`;
  - navigation scaffold, motion and predictive back;
  - checks: Konsist (D18), `quickCheck` (D19), CI jobs (D20), StrictMode (D21), Maestro (D22), benchmarks and baseline profile (D23);
  - interim release signing with the shared debug key (D1), which this change keeps.
- `local-user-settings`: Hilt (D9), `DenzDatabase` and migrations (D4), the **sync-ready entity convention** (D3), `IdGenerator`/`Clock`, the application scope, the user-preferences/device-preferences split (D5), `domain.units` (D8), Settings sections composed in code (D10) and the debounced-autosave pattern.
- `sync`: `SyncRegistry` and `backend/contracts/sync-types.json` (D4 field kinds and checks), default-valued fields (D10), the undo hold for tombstones, equal to the undo window (D11), and the two-device harness (D18).
- `exercise-master-data`:
  - `data.masterdata`: exercises, options with convention and position, equipment with default increment;
  - `domain.exercise`: `TrackingType`/`MetricSet`, `WeightConvention`, `LoadRules` with `load`, `betterDirection` and `nextHarder`, unknown codes preserved (D9);
  - the effective PB threshold computed in `ExerciseRepository` (D9), `ExerciseReferenceCheck` (D7), `DurationStepper`/`IntStepper` (D12) and `ExercisePickerSheet` (D12).
  - This change adds to `data.masterdata` one by-ids read, `ExerciseRepository.observeByIds(ids)` (D11 here), because the workout needs names, options, muscles and cooldowns for exactly its own exercises (archived ones included). `timers-notifications` reuses it.
- `gyms`: `GymWeights.observe(gymId?, equipmentId)` returning availability and a `WeightProfile` with `stepUp`/`stepDown`/`plates`, plus `PlateSolver` results (D6/D7), `DefaultGymResolver` and the virtual everything-available gym (D4), and `DefaultIds.derived` (D3).
- `program-editor`: `domain.program` (`PlanTree`, `SetKind`, `PlanRules` value limits D11, `PlanCopier`), `ProgramRepository`, `PlanWriter` and its subtree insert used by copy and import (D7/D14/D17), the optimistic-overlay pattern (D7) and the `ReorderableLazyList` helper (D9).
- `scheduling-calendar`:
  - `WorkoutLoggingBridge` (D11, implemented here) with `Performed` and `OccurrenceKey` (D5);
  - `ProgramRepository.observeSession(sessionId)` (D14);
  - the start rules and `StartAheadSheet`, and the deferral of plan recalculation while `activeWorkout` is true (D7);
  - `SessionPreview` Start (D14).
- `recovery-validation`: `RecoveryExecutionCheck` (D10), `RecoveryInputsReader` (D3), `ProjectedSessionsSource` (D9, bound by scheduling).
- `play-readiness` (applied later): the Google Play track, release signing and versioning (D1–D3) and the release performance gate (D15). Nothing of it is built here.
- `body-metrics` (applied later): `BodyweightTimeline.asOf` and `BodyweightLoad` (D7/D8). Its D12 expects a bodyweight source here that returns none until it arrives.

See proposal.md (Why) and `specs/workout-logging`, `specs/workout-focus` for the required behaviour.

Constraints that shape the approach:
- **SET DONE < 50 ms, 120 Hz.** No logging action may wait for Room. The S25 Ultra frame deadline is 8.3 ms, so per-action work on the main thread must stay in the sub-millisecond range.
- **Process death.** Android may end the process between any two sets, and the user may walk away for hours. Room is the source of truth, and every action is durable within one write.
- **Logs are facts that sync and stay editable.** Per-field merge and delete-wins apply to every row, and history must stay meaningful when plans, gyms or master data change.
- **Size.** A large workout is 15 exercises × 6 sets (about 110 rows). The limit is 40 × 50. Years of history can reach about 100,000 set rows, which history lookups must handle.

## Goals / Non-Goals

**Goals:**
- One pure `domain.workout` model and rule set (statuses, prefill, last result, minimal PB, suggestion, auto-finish, volume, edits with inverses), shared by the workout screen, log detail, the scheduling bridge and later `records-summary`, `timers-notifications` and `home-current`.
- An in-memory active workout that every action updates synchronously, persisted by a single background writer.
- Four synced tables following the convention with no allowlist entry.
- A workout screen built from existing shared components, with no new dependency.

**Non-Goals:**
- No full PB engine, summary screen, cooldown timer, notification or Home dashboard (later changes).
- No background job for auto-finish (D9).
- No plan writes from workouts except "Save as session" through `PlanWriter`'s existing subtree insert.
- No separate draft table for typed values. Pending set columns hold them (D3).
- No Google Play track, upload key, release signing change, version scheme, store listing or prod environment (`play-readiness`).

## Decisions

### D1. Dependencies and lean-architecture justification

No new runtime dependency needs owner approval.

| Need | Provided by | Status |
|---|---|---|
| Tables, reactive reads, migration | Room | Platform |
| Bottom sheet with a peek strip, side pane | Material 3 `BottomSheetScaffold`, window size classes | Platform |
| Drag reorder of exercises | program-editor's `ReorderableLazyList` (designsystem) | Exists |
| Keep screen on | `View.keepScreenOn` through `LocalView` in a `DisposableEffect` | Platform |
| Haptic confirmation | `View.performHapticFeedback(HapticFeedbackConstants.CONFIRM)` (API 30+), which respects the system touch-feedback setting | Platform |
| Foreground/background signal for auto-finish | `androidx.lifecycle` `ProcessLifecycleOwner` (lifecycle-process) | Platform (Jetpack) |

Deliberately not added: a timer, notification or foreground-service library (out of scope) and a third-party reorder library (program-editor D1).

### D2. Package layout additions

```
dk.rohden.denz.domain.workout    pure: Workout/WorkoutExercise/WorkoutSet model, SetStatus, ExerciseStatus,
                                 WorkoutState, StatusRules, CurrentRules, RequiredValues, PrefillRules,
                                 LastResultRule, HistorySummary, MinimalPb, IncreaseSuggestion, FirstTimeRule, AutoFinishRules,
                                 VolumeRules, WorkoutEdit (sealed + apply + inverse), WorkoutRules (validation, limits),
                                 SnapshotBuilder (PlanTree session -> workout), SessionFromWorkout (workout -> PlanTree)
dk.rohden.denz.data.workout      entities, DAOs, WorkoutRepository (logs, history, latest finished),
                                 WorkoutWriter (single writer), ActiveWorkoutStore, WorkoutStarter, AutoFinishSupervisor,
                                 HistoryReader, MachineNoteRepository, WorkoutLoggingBridgeImpl,
                                 WorkoutExerciseReferenceCheck, BodyweightSource + NoBodyweight, InstallId
dk.rohden.denz.workout.ui        WorkoutRoute/Screen/ViewModel, ExerciseCard, SetRow, ValueStepper use, ProgressStrip,
                                 ExerciseList (sheet and pane), GymSheet, ChangeSheet, MissingEquipmentContent,
                                 PlateSheet, NotesSheet, MiniWorkoutBar
dk.rohden.denz.logdetail.ui      LogDetailRoute/Screen/ViewModel
dk.rohden.denz.settings.ui       (exists) + Workout section
dk.rohden.denz.home.ui           (exists, placeholder) + interim WorkoutEntryCard
```

- `domain.workout` is shared by this change's two UIs, the scheduling bridge and three later features, so it meets the "shared by 2+ features" rule. It imports only `domain..` (exercise, program, gym, units, format), Kotlin and `java.time`.
- `data.workout` is shared data, like `data.program`.

### D3. Tables

All four tables **follow the sync-ready entity convention**. Only their own fields are listed. Every set and exercise row carries `workout_id`, so a whole workout is read and tombstoned with one indexed query per table (program-editor D3 pattern).

| Table | Field | Type | Notes |
|---|---|---|---|
| `workout_log` | `program_id`, `run_id`, `phase_id`, `day_id`, `session_id` | TEXT (nullable), `run_id` indexed | occurrence key (scheduling D5). All `NULL` for quick workouts |
| | `iteration` | INTEGER (nullable) | phase iteration of the occurrence |
| | `name` | TEXT NOT NULL | session name copy or "Quick workout", ≤ 60 |
| | `program_name`, `phase_name`, `day_label` | TEXT (nullable) | snapshot copies, ≤ 60 / 40 / 40 |
| | `started_at` | INTEGER NOT NULL (instant), indexed | |
| | `zone_id` | TEXT NOT NULL | IANA id at start, ≤ 64 |
| | `state` | TEXT NOT NULL | `active` \| `completed` \| `auto_finished`, unknown preserved and read-only |
| | `finished_at` | INTEGER (nullable) | |
| | `auto_finish_reason` | TEXT (nullable) | `inactivity` \| `midnight` \| `new_start` |
| | `review_pending` | INTEGER NOT NULL (0/1) | auto-finish note still to review |
| | `review_count` | INTEGER NOT NULL | exercises with sets skipped by auto-finish |
| | `last_activity_at` | INTEGER NOT NULL | last logging action |
| | `owner_install_id` | TEXT NOT NULL | install that owns the active workout (D9) |
| | `current_exercise_id` | TEXT (nullable) | the current exercise entry |
| | `gym_id` | TEXT (nullable) | |
| | `gym_name` | TEXT (nullable) | copy, ≤ 40 |
| | `note` | TEXT (nullable) | ≤ 1,000 |
| `workout_exercise` | `workout_id` | TEXT NOT NULL, indexed | |
| | `position` | INTEGER NOT NULL | ties broken by id |
| | `exercise_id` | TEXT NOT NULL, indexed | |
| | `option_id` | TEXT (nullable), indexed | current option |
| | `planned_option_id` | TEXT (nullable) | snapshot. The plan target shows only while `option_id` = this |
| | `block_id` | TEXT (nullable) | source block (informative, never resolved) |
| | `tracking_type`, `convention` | TEXT NOT NULL | copies, kept with the option, so history keeps its meaning |
| | `plan_note`, `note` | TEXT (nullable) | ≤ 1,000 |
| `workout_set` | `workout_id`, `exercise_entry_id` | TEXT NOT NULL, indexed | |
| | `position` | INTEGER NOT NULL | display: warm-ups first, then position, id |
| | `kind` | TEXT NOT NULL | `warmup` \| `working` |
| | `status` | TEXT NOT NULL | `pending` \| `completed` \| `skipped`. Current is derived |
| | `reps`, `weight_kg`, `duration_seconds`, `distance_m` | nullable | actuals when completed. While pending, only values the user entered (prefill source 1) |
| | `target_reps`, `target_weight_kg`, `target_duration_seconds`, `target_distance_m`, `cooldown_seconds` | nullable | snapshot targets and cooldown |
| | `completed_at` | INTEGER (nullable) | |
| | `note` | TEXT (nullable) | ≤ 1,000 |
| `machine_setting_note` | `exercise_id`, `gym_id` | TEXT NOT NULL, indexed | id = `DefaultIds.derived("machine_setting_note", exercise_id, gym_id)` (gyms D3 precedent, assumed) |
| | `text` | TEXT NOT NULL | ≤ 200 |

- **Statuses, current set, last result, PB, suggestion, first time and volume are derived** and never stored. `current_exercise_id` and `last_activity_at` are stored because they are facts needed to restore after process death and to apply auto-finish.
- **Typed but not completed values** live in the pending set's value columns. They survive process death and show on another device, and they need no draft table.
- **Option switch** rewrites `option_id` and `convention`. It is allowed only before any set of the entry is completed (spec), so completed values never change meaning.
- **Unknown codes** (state, status, kind, tracking type, convention) are preserved and make the affected row read-only (exercise-master-data D9 pattern).

Alternatives considered: one JSON column with the workout's sets was rejected by the convention (no per-field merge, and two devices editing different sets would conflict). Referencing plan rows instead of copying targets was rejected by the owner's snapshot decision. Storing the current set was rejected because it is derivable from the current exercise and the statuses.

### D4. Start and snapshot (`WorkoutStarter`, `SnapshotBuilder`)

- **Planned start**: `WorkoutLoggingBridgeImpl.start(occurrence)`, called by scheduling's Start and Start early after its own start rules, calls `WorkoutStarter.startPlanned(occurrence)`, which:
  1. reads the session's blocks and sets once (`ProgramRepository.observeSession(sessionId).first()`) and the program, phase and day names;
  2. resolves the gym with `DefaultGymResolver`, the zone from `RegionalSettings`, and `InstallId`;
  3. builds the rows with the pure `SnapshotBuilder`: blocks in order, effective option (program-editor D3), sets in display order with kind, targets and effective cooldown, plan notes, and copies of tracking type and convention.
- The ids come from `IdGenerator`. `ActiveWorkoutStore` receives the in-memory `Workout` first and navigation opens `WorkoutRoute(workoutId)` at once. `WorkoutWriter` then inserts all rows in one transaction (about 110 rows, < 30 ms in the background).
- **Quick start**: `WorkoutStarter.startQuick()`, the same path with an empty workout named "Quick workout" (string resource, stored as text). `home-current` calls it.
- **Guard**: both starts are refused while this install owns an active workout (spec). The bridge's `canStart` is `true`, and scheduling hides Start through `activeWorkout`.
- **"Another workout starts" rule**: after a start, `AutoFinishSupervisor` (D9) evaluates the install's other active workouts, if any, with the new `started_at`.
- A snapshot is never refreshed. Plan edits after start reach the log only through user edits.

### D5. Active workout: in-memory store, overlay and single writer

- `ActiveWorkoutStore` (application singleton, `data.workout`) holds `StateFlow<Workout?>` for the active workout owned by this install. On process start (in the background, right after the first frame), it rehydrates from one indexed query per table for that workout. The rehydration is exposed as `suspend fun ensureLoaded()`, which returns once the store reflects Room (at once when already loaded). Code that runs without a screen, such as `timers-notifications`' notification actions, calls it before applying an edit.
- **Every action is a pure `WorkoutEdit`:**
  - set actions: `CompleteSet`, `UndoComplete`, `EditValues`, `SkipSet`, `ReopenSet`, `AddSet`, `RemoveSet`;
  - exercise actions: `SkipExercise`, `DoNow`, `Jump`, `Reorder`, `SwitchOption`, `ReplaceExercise`, `AddExercise`, `ApplySuggestion`;
  - workout actions: `EditNote`, `SetGym`, `Rename`, `Finish`, `Unfinish`, `Discard`, `Restore`, `AutoFinish`, `MarkReviewed`.

  `WorkoutEdit.apply(workout, now)` returns the new workout, and `inverse(workoutBefore)` returns the undo edit. Edits that count as activity also set `last_activity_at`.
- **Applying an edit**: the store applies it on the main thread with `Dispatchers.Main.immediate`. It is a copy of a few small immutable lists, in microseconds. The store publishes the new state and enqueues the edit with a sequence number to `WorkoutWriter`. The ViewModel maps state to `WorkoutUiState` on a single-parallelism `Dispatchers.Default` slice. The tap is therefore on screen one or two frames later, never after storage.
- **`WorkoutWriter`** (application scope, one coroutine, `Mutex`) writes each edit in one Room transaction with the convention's per-field helpers. Konsist allows only it to call the workout DAOs' write methods.
- **Overlay reconciliation** (program-editor D7 pattern): the store observes Room for the workout and re-applies uncommitted edits (sequence number above the last committed one) on top of each emission. Changes from sync (another device editing the same workout) therefore merge in without flicker. On a write failure the edit is dropped and an error snackbar shows (not expected for local SQLite).
- **Typed values**: field text lives in `SavedStateHandle`. Valid values become `EditValues` after a 300 ms debounce, and are flushed on SET DONE, on leaving the screen and on `ON_STOP`.
- **Undo**: `CompleteSet` produces the pinned undo (D11) carrying `UndoComplete`. Do now, Skip exercise, change of equipment (`SwitchOption`), Replace, finish, discard and remove set use app-shell's undo prompt. For change of equipment and Replace, the undo also ends once a set of that exercise is completed. Sync's undo hold equals the undo window, so a discarded workout undone in time never leaves the device.
- **Past workouts** (log detail) use the same edits and writer without the store. Their ViewModel applies edits to its own overlay over the Room `Flow` of that workout.

Alternative considered: a ViewModel-only state that writes per action and waits for Room. Rejected, because a Room round trip plus invalidation is several frames and would miss the 50 ms target under load. The store also serves the mini bar, the bridge and later features without a second source.

### D6. Status, current and prefill rules (`domain.workout`, pure)

- `StatusRules` derive set and exercise statuses from `status` and the current pointer. Exercise statuses use working sets only (spec). An exercise with pending sets that is not current and has a completed working set is partial.
- `CurrentRules`:
  - the current exercise is `current_exercise_id` when it is live and has pending sets;
  - otherwise it is the next exercise in order with pending sets, wrapping to earlier ones;
  - otherwise there is none, and the primary action becomes Finish workout;
  - the current set is the current exercise's first pending set in display order.

  `CompleteSet` and `SkipExercise` move the pointer by these rules. `Jump`, `DoNow` and `ReopenSet` set it explicitly.
- `PrefillRules.prefill(exercise, history, firstTime)` computes every pending set's shown values from the five ordered sources in the spec, field by field. Carry forward needs "did the user change the completed set from its prefill". The function walks the sets in display order and recomputes each set's prefill at its position, so that is pure and deterministic. Cost is O(sets per exercise).
- `RequiredValues` maps `MetricSet` and convention to the required fields (spec table). `weightEntered = false` for bodyweight (exercise-master-data `LoadRules`).
- Validation reuses program-editor `PlanRules` ranges for reps, weight, duration and distance, and adds notes ≤ 1,000, the machine note ≤ 200, the name ≤ 60, and the limits of 40 exercises × 50 sets (`WorkoutRules`).

### D7. History: last result, minimal PB, suggestion, first time

- `HistoryReader.observe(keys: Set<(exerciseId, optionId)>, excludeWorkoutId)` runs one indexed query:
  - it joins live `workout_set` (working sets, skipped ones as well as completed, because the suggestion needs last time's skipped sets; last result, PB and first time use the completed ones only) with live `workout_exercise` and live `workout_log` with state `completed` or `auto_finished`;
  - it filters on `exercise_id IN (…)` and returns `(exercise, option, workout id, started_at, entry position, set id, set position, status, completed_at, values, targets, tracking_type and convention copies)` ordered by `started_at` descending. The set id, `completed_at` and the copies are included now so `records-summary` can build on the same query unchanged.

  The rows map on `Dispatchers.Default` to a `HistorySummary` per key: the last workout's sets (with that workout's full status list for the suggestion), the PB inputs, and `everDone`. The keys come from the workout's exercises with `distinctUntilChanged`, so swaps and additions re-query only when the set of keys changes. The query is read once per key set and is not a live Room query, which would run again at every set of the running workout. History that syncs from another device while the workout screen is open therefore shows after the screen is reopened. With 100,000 set rows and an index on `workout_exercise.exercise_id`, one key's history is a few thousand rows, read in well under 50 ms.
- `LastResultRule`: the most recent workout's completed working sets for that key, with position N → Nth, or the last one (spec).
- `MinimalPb`: the per-tracking-type best (spec), with the effective PB minimum reps or distance from `ExerciseRepository` (exercise-master-data D9) and `LoadRules.betterDirection`. Out-of-range values are excluded (D16). `records-summary` replaces the call sites with its PB engine (dependency recorded for it). No seam interface is added.
- `IncreaseSuggestion`:
  - applies only to `reps_weight` with an entered weight;
  - preconditions on last time's workout for that key: every working set completed, every target reps reached where a target existed, and no later working set lighter than an earlier one (for assisted: no more assistance);
  - result: the profile's `stepUp(topWeight)` at the current gym, or `stepDown(leastAssistance)` for assisted (gyms D6, combined with `LoadRules.betterDirection`). `Increment` profiles give the default-increment fallback. `null` when no step exists.
  - `ApplySuggestion` writes the value into every pending working set's weight (source 1).
- `FirstTimeRule`: `!everDone`. When the key differs from the planned key, targets (source 3) and last results (source 4) are skipped, so inputs start empty.
- Until the history has loaded (≤ 100 ms after the workout opens), last result, PB and suggestion are absent. Targets and SET DONE work at once. No spinner.

### D8. Gym, steppers, plate calculator, missing equipment

- The workout's gym is `gym_id`, or the resolved default when `NULL`. `GymWeights.observe(gymId, equipmentId)` per distinct equipment of the workout gives availability and the `WeightProfile`. Profiles are built off the main thread and held in the ViewModel state, so a stepper tap is one binary search (< 1 ms, gyms D6/D7).
- **Steppers**:
  - weight: − / + call `stepDown`/`stepUp` and are hidden for the `Free` profile (typing only);
  - reps: ±1;
  - duration: ±5 s with `DurationStepper`;
  - distance: ±0.1 display unit;
  - the buttons are disabled at the range ends.

  Per hand, single and stack values are per implement, the same scale as entry (gyms D6). Assisted shows "Assistance".
- **Plate calculator** (`PlateSheet`, `DetailPopup` bottom sheet): offered when the option's convention is `total_incl_bar`. It shows `profile.plates(weight)` (exact, or nearest lower and higher) with bar weight and per-side plates heaviest first, and "Use 60 kg" applies `EditValues`.
- **Missing equipment**: the availability of the current option's equipment at the gym. When it is unavailable, a warning `StatusPill` shows. Its `DetailPopup` lists the exercise's live options whose equipment is available, in position order with the first marked "Suggested", plus Replace with another exercise and Keep. Choosing one is `SwitchOption`.
- **Gym change** (`GymSheet`, from the gym chip below the top bar): `SetGym` writes `gym_id` and the `gym_name` copy. Profiles re-resolve, and completed values are untouched.

### D9. Auto-finish (`AutoFinishRules`, `AutoFinishSupervisor`)

- `InstallId`: a random UUID per install in the device-preferences DataStore, created on first use. A workout's `owner_install_id` is set at start and on Continue here. Only the owning install treats it as its active workout, shows the mini bar and applies the rules. Every other install shows its log detail as in progress. Ownership alone does not stop a stale finish: a device that handed its workout over and has not synced since still believes it is the owner. The three safeguards under "Stale owner" below cover that.
- `AutoFinishRules.due(workout, prefs, laterStartsOfOtherWorkouts, zoneRules) → (instant, reason)?` (pure):
  - inactivity: `last_activity_at + timeout`;
  - midnight: the start of the day after the local date of the **count-from instant** in `zone_id`;
  - new start: the earliest `started_at` of any other live workout started after the count-from instant.

  It returns the earliest enabled instant.
- **Count-from instant**: the takeover instant when the workout was continued on another device, otherwise `started_at`. It needs no new column. Only the insert and Continue here write `owner_install_id`, so its synced stamp `owner_install_id_changed_at` is the instant of the last takeover:
  - the insert gives that stamp and `created_at` the same time, so the workout was taken over exactly when the stamp is later than `created_at`. Comparing with `started_at` would be wrong, because the insert runs slightly after the start;
  - the mapping exposes it on the `Workout` model as a nullable `continuedAt`, and `ContinueHere` sets it at once in memory. `AutoFinishSupervisor` passes the count-from instant to `observeFirstStartAfter`;
  - the stamp syncs with its field, so every device derives the same instant. If the server or `stamp` moves it (a wrong clock), it stays the best known takeover time;
  - `last_activity_at` cannot serve, because it moves with every action.
- `AutoFinishSupervisor` (application scope) evaluates the owned active workout:
  - after the first frame on process start;
  - on `ProcessLifecycleOwner` `ON_START`;
  - on every change of the workout, the preferences or the set of live workouts (sync arrivals included).

  When a due instant is in the past, it first syncs (safeguard 1 below) and then applies `AutoFinish(instant, reason)`: pending sets become skipped, `state = auto_finished`, `finished_at = instant`, `review_count` = exercises with newly skipped sets, and `review_pending = review_count > 0`. Otherwise it waits with a `delay` until the instant while the process lives (re-armed on change).
- **Stale owner**: three safeguards keep a device that has not synced from destroying what was logged elsewhere.
  1. **Pull before the finish.** When an instant is due and the account is signed in (not waiting for a new sign-in) and `NetworkMonitor.isOnline()`, the supervisor calls `SyncScheduler.syncNow()` and observes `sync_state` until `last_success_at` is at or after the start of the wait. A run succeeds only after its pull is complete.
     - The wait ends early when a run that started after the wait began records a failure, and after 15 s at the latest (assumed). Signed out, offline, failed or timed out: it goes on without the pull.
     - Rows that arrive restart the evaluation (`collectLatest`). The wait belongs to the workout and its due instant, so a restart continues the same wait and its limit and never asks for a second sync.
     - Afterwards it evaluates again from the store and the current later starts, on the main thread as today: still active, still owned by this install, still due, and at the newly calculated instant. Otherwise it does nothing.
     - The wait is a coroutine in the application scope. No screen waits for it, and the workout stays usable meanwhile. An action made during the wait counts.
  2. **Early stamps.** `WorkoutWriter` stamps every field that `AutoFinish` changes with the workout's stored `last_activity_at` instead of the clock. `stamp(previous, last_activity_at)` moves it to 1 ms after the field's own stamp where that is later. The finish therefore still syncs when nobody else changed the field, and loses to any later change made elsewhere. `finished_at` keeps the due instant as its value. Undo, review and later edits are stamped with the clock as usual.
  3. **Continue here re-stamps.** In the same transaction, `WorkoutWriter` writes these fields with the takeover instant as stamp (through `stamp`), although their values do not change: `state` (active), `finished_at`, `auto_finish_reason`, `review_pending` and `review_count` of the workout, and `status` of every pending set. `changeField` skips equal values, so this is an explicit re-stamp. The five workout fields go together, so an active workout never carries a finish time or review note from the old device. Completed and skipped sets and all values keep their stamps.

  Safeguard 1 avoids the wrong finish when online. Safeguards 2 and 3 make the merge correct when the device was offline or the other device had not uploaded yet.
- **No background work** (assumed): a workout abandoned while the app is not running is finished, with the correct instant, the next time the owning install runs Denz. Meanwhile its log detail shows it in progress on other devices. Scheduling already counts started workouts as performed, so calendars show it as done on every device and stay right. This keeps the change free of WorkManager jobs and battery cost.
- **Continue here** (log detail of another install's in-progress workout) writes `owner_install_id` and `last_activity_at`, both at the takeover instant, re-stamps the fields of safeguard 3 and loads the workout into the store. It is hidden while this install owns an active workout.
- **Review**: opening the log detail from the note, or dismissing it, applies `MarkReviewed` (`review_pending = 0`) through `WorkoutWriter`. `WorkoutRepository.observePendingReviews()` lists finished workouts with `review_pending = 1`, newest first, for the interim Home entry (D19) and later `home-current`.

### D10. Focus mode, navigation and the mini bar

- **Route placement**: `WorkoutRoute(workoutId)` and `LogDetailRoute(workoutId)` are destinations of the root `NavHost` for which `DenzNavigationScaffold` shows no bottom bar or rail (`showsNavigation = false`). The workout screen therefore has no navigation bar and uses `DenzScaffold` with its own insets. `LogDetailRoute` uses the normal top bar and back. Back and predictive back pop to the opening destination (Home if opened from a deep start, assumed). The app-shell motion system applies.
- **Mini bar slot (adds to `app-shell`)**: app-shell's `DenzNavigationScaffold` has no slot for it, so this change adds a generic bottom accessory slot: above the bottom bar on phones, at the bottom of the content area beside the rail on tablets. The content area shrinks by the accessory's height, and that height counts as consumed bottom inset, so screens need no extra content padding and lists can scroll the last item clear (spec). When the bottom bar hides on scroll, the accessory stays visible at the bottom edge above the system bar (assumed: it is the way back to the workout). `DenzApp` fills the slot once, for every destination except `WorkoutRoute`. That includes the ones without a bottom bar or rail (`LogDetailRoute` and `ImportRoute`), where the bar sits at the bottom edge above the system bar. No screen places the bar itself.
- **Mini bar**: `MiniWorkoutBar` fills that slot. It collects `ActiveWorkoutStore` through a small `MiniBarViewModel` (activity scope). It shows when a workout is owned and the current destination is not `WorkoutRoute`, with name, current exercise "Cable Row 2/3" (full name, exercise-master-data D18) and the elapsed time (a `ticker` recomposing only the time text once per second). It also has a cooldown slot that renders nothing until `timers-notifications` fills it.
- **Workout screen layout** (phone):
  - top bar: a Minimise navigation icon (down chevron with label; same effect as back), workout name, Finish, overflow (Rename for quick workouts, workout note, Discard);
  - gym chip ("Training at: Central"): directly below the top bar, above the scrolling content, because it does not fit in the bar at 200% font scale (owner decision);
  - body: `BottomSheetScaffold` with the progress strip as the sheet's peek and the full exercise list as its expanded content;
  - content: a `LazyColumn` for the current exercise: header (`ExerciseTitle` from exercise-master-data D18 with the equipment as plain text, a Change text button, status, `PillRow` with first time, suggestion, missing equipment and recovery), plan note, machine-settings note, plate button, then `SetRow`s, then an "Up next" row;
  - `PinnedActionBar`: SET DONE (or Finish workout) with the undo slot beside it.
- **Current set in view** (`keepCurrentSetInView`, phone and tablet): the content scrolls the current set's value fields and steppers into view, clear of the progress strip and `PinnedActionBar`, when another set becomes current, the window size changes, or something appears above them (such as pills, notes or the plate button). They and SET DONE are therefore visible without the user scrolling, also at 200% font scale and in landscape. A newly current exercise is first scrolled to its name. On very small screens or at 200% font scale the name may still scroll out of view to make room for the fields. A screen restored as it was keeps its scroll position.
- **Tablet** (≥ 840 dp, assumed): a two-pane `Row` with the exercise list pane (same list composable, reorderable) at a fixed width and the current exercise pane. There is no sheet.
- **Progress strip**: a `Row` of weighted segments (`Modifier.weight(1f)`, 2 dp gaps), each shaped and iconed by status. At 40 exercises a phone segment is about 7 dp, which still fits without scrolling (assumed). It carries one merged semantics node with the summary description and a tap/drag-up handle of at least 48 dp.
- **Expanded list**: `ReorderableLazyList` rows (status, `ExerciseTitle`, "2/3"). Tap on an exercise with pending sets is `Jump` and collapses the sheet. Tap on one with no pending set (finished or skipped) shows or hides its `SetRow`s and Add set below the row, and leaves the current exercise and the sheet as they are. Reopening or adding a set there makes that exercise current and collapses the sheet. The row action is Do now. Drag and TalkBack Move up/down are `Reorder`. Back collapses first (`BackHandler` while expanded).
- **Keep screen on**: `WorkoutRoute` sets `LocalView.current.keepScreenOn` while the device preference is on, and resets it in `onDispose`.
- **Haptics**: `CompleteSet` from the UI calls `performHapticFeedback(CONFIRM)` when the device preference is on. Undo gives none.

### D11. Interaction details

- **SET DONE** is a single `Button` in `PinnedActionBar`, at least 56 dp tall (assumed). When required values are missing, it is disabled and the supporting text names them (`RequiredValues`).
- **Undo last set** shows as a text button beside SET DONE for the undo window (app-shell D12: about 10 s, longer under the accessibility timeout) or until the next `CompleteSet`, modelled as an app-shell undo prompt in `WorkoutUiState`.
- **Exercise help**: an info icon in the exercise header opens a `DetailPopup` with short logging help, including "For one-sided work, log the weaker side". It is shown for every exercise, because master data has no one-sided flag.
- **Set rows**:
  - the current set has value fields with steppers and a target/last/PB line;
  - the value fields are one per line, or side by side on low, wide windows (height < 480 dp and width ≥ 600 dp, such as a phone in landscape), where the lines would not all fit;
  - a completed set is tappable to edit (inline fields);
  - a skipped set offers Reopen while the workout is active;
  - row long-press gives Skip set, Add note and Remove (pending sets only);
  - target, last and PB open a `DetailPopup` rich tooltip.
- **Change** is a low-emphasis text button in the exercise header that opens `ChangeSheet` with "Use other equipment" (the other live options with availability icons, left out when there are none), "Replace with another exercise" and "Skip exercise". After the first completed set only Skip is offered, with the hint. There is no equipment chip and no exercise overflow menu: equipment is part of the name, and swapping is for when the plan cannot be followed (owner decision). The exercise note has its own "Add note" row in the card.
- **Replace and add** open exercise-master-data's `ExercisePickerSheet` (D12), which returns the chosen exercise and equipment option (including one created with its "New exercise" action), so there is no equipment step afterwards. `ReplaceExercise` with the exercise already in place becomes `SwitchOption`.
- **Exercise data**: the workout screen and log detail read the workout's exercises through `ExerciseRepository.observeByIds(ids)`, added to `data.masterdata` by this change: one indexed `id IN (…)` query over exercises and their options, archived ones included, mapped off the main thread. The ids come from the workout's entries with `distinctUntilChanged`.
- **Value semantics**: each value is an adjustable control with increase/decrease actions, and changes are announced through `LiveRegion` polite.

### D12. Recovery warnings

- For quick workouts, and for entries added or replaced during any workout, the ViewModel calls `RecoveryExecutionCheck.check` on `Dispatchers.Default` with:
  - the candidate: the entry's exercise at the workout's `started_at`, timed;
  - performed workouts of the last 7 days (assumed window) from `WorkoutLoggingBridge` (`observePerformedInRange`, D15);
  - planned sessions from `ProjectedSessionsSource` (bound by scheduling) for the next 7 days;
  - `RecoveryInputs` and the cross-program preference.
- The resulting `RecoveryWarning`s map to `StatusPill`s ("Chest 20h/48h") with `DetailPopup` reasons, built with recovery-validation's string pattern. Mode `Off` returns none (recovery-validation D10). Warnings never gate any edit.

### D13. Volume and the bodyweight seam

- `VolumeRules.volume(workout, bodyweightAt)` sums `reps × load` over completed sets of `reps_weight` exercises whose convention enters or implies weight:
  - load comes from `LoadRules.load(entered, bodyweight?)`, with assisted clamped at 0 to match body-metrics D8;
  - sets whose load is `null` (bodyweight needed and unknown) add to `bodyweightReps` and set `needsBodyweight`.

  Warm-ups count (assumed: the brief excludes them only from PBs, progression and completed in full). Other tracking types add nothing.
- `BodyweightSource` (interface, `data.workout`): `observeLookup(): Flow<BodyweightLookup>` with `asOf(instant, zone): Double?`. Its only binding here is `NoBodyweight` (always `null`). `body-metrics` binds it to `BodyweightTimeline` (its D12), with no change here. The interface is justified by a present, recorded consumer and keeps body data out of this change.
- The log detail shows "Volume 1.440 kg + 45 bodyweight reps" in the region's format. `records-summary` and `progress-views` reuse `VolumeRules`.

### D14. Log detail and edits of past workouts

- `LogDetailViewModel` observes the workout's three tables (`workout_id` indexed). Mapping runs on `Dispatchers.Default`: statuses, volume, review note, targets, and the start time in the log's `zone_id` formatted with `RegionalSettings`.
- An edit uses the same `WorkoutEdit`s through `WorkoutWriter` with an optimistic overlay: `EditValues`, `ChangeStatus` (completed ↔ skipped), `AddSet`, `RemoveSet`, `EditNote` and `Discard`. Edits are allowed for any state. Plans are never touched. Statuses and volume follow through the log detail's Room `Flow` of the workout. Last results, PBs and suggestions, which only the workout screen shows, follow at its next history read (D7).
- **Routing**: `logDestination(logId)` returns `WorkoutRoute` when the workout is owned and active here. It returns `LogDetailRoute` otherwise, which shows Continue here for another install's active workout.
- **After finish**: the workout screen navigates to `afterFinishDestination(workoutId)` with `WorkoutRoute` popped. It returns `LogDetailRoute(workoutId)` in this change and is the single place `records-summary` repoints to its summary route. The finish undo prompt is shown on that destination.
- **Save as session** (finished quick workouts):
  - the pure `SessionFromWorkout` builds a `PlanTree` program with lifecycle draft, named after the workout, with one phase, one day and one session;
  - blocks are the entries with a completed set, in order, keeping their options;
  - completed working sets become working sets with actuals as targets, completed warm-ups become warm-ups, and the cooldown follows the exercise;
  - `PlanWriter`'s subtree insert (the copy/import path, program-editor D14/D17) stores it in one transaction, and its receipt drives the undo prompt plus an Open action to the program screen.
  - The workout limits equal the plan limits (program-editor D11), so a workout within them fits completely. A synced workout can be larger (D16). Then the first 40 entries with a completed set and the first 50 completed sets of each are saved.

### D15. Bridge to scheduling and hooks for later features

- `WorkoutLoggingBridgeImpl` replaces `NoWorkoutLogging` (scheduling D11):
  - `observePerformed(runIds)` and `observePerformedInRange(from, to)`: the range query widens by ±14 h on `started_at` and filters by the local date in `zone_id`;
  - `activeWorkout`: an owned active workout exists;
  - `canStart = true`, `start(occurrence)`, `logDestination(logId)`;
  - `Performed.exerciseIds`: the exercises of the log with at least one completed set, required by scheduling-calendar's bridge (its D11/D12) and recovery-validation's `RecoveryExecutionCheck` (its D10).

  `Performed.state` maps `active` → `STARTED`. Discarded (tombstoned) workouts disappear from the flows.
- **Replaced phase trained before its planned start** (fix deferred by scheduling-calendar, its D6 and Risks; possible only once sessions can be performed). Scheduling's rule for a phase whose days were all replaced compares the date the days were added with the cursor. For a phase trained early the cursor is still the planned start, so the rule misses it, schedules the phase again and moves later sessions. `RunMembership` and `AddedDays` change as follows:
  - a phase also counts as replaced when all its current days were created after the start instant of the first session performed on its deleted days. This applies to fixed-length and forever phases and is decided once, when the walk reaches the phase, because the condition stays true after the cursor has moved;
  - a finished phase continues from the day after the last session performed on its deleted days, also when that is before the cursor, but never before scheduling's limit of the pull (its D6);
  - the other D6 cases (repeat to continue with, last repeat, ended phase) stay as they are.
- **Hooks**, all from `ActiveWorkoutStore`:
  - `active: StateFlow<ActiveWorkoutSnapshot?>` with the workout id, name, `started_at`, the current pointer, and the exercises in order (entry id, exercise id, option id, status, and sets with id, kind, status and snapshot cooldown), so consumers can resolve exercises through `ExerciseRepository.observeByIds`;
  - `ensureLoaded()` (D5) for consumers that run without a screen;
  - `events: SharedFlow<WorkoutEvent>` (`SetCompleted(setId, exerciseId, cooldownSeconds, at)`, `SetUndone`, `Finished`), emitted after the in-memory apply with `tryEmit` on a buffered flow, so consumers never slow logging.
  - `WorkoutRepository.observeLatestFinishedAt()` is for body-metrics D12, and `observePendingReviews()` (D9) for `home-current`;
  - `afterFinishDestination` (D14) for `records-summary`, which also replaces `MinimalPb`'s call sites (D7).

  `timers-notifications`, `home-current`, `records-summary` and `body-metrics` consume these (dependencies recorded).
- **Reference check**: `WorkoutExerciseReferenceCheck` joins the `ExerciseReferenceCheck` set:
  - an exercise is referenced when a live `workout_exercise` row in a live workout has that `exercise_id`;
  - an option is referenced when such a row has it as `option_id` or `planned_option_id` (indexed `EXISTS`).

### D16. Untrusted data

- Readers re-validate rows from disk and sync:
  - values outside `PlanRules` ranges are shown but excluded from history, PB, suggestion and volume;
  - unknown codes make the row read-only (D3);
  - entries or sets whose workout or entry is missing or tombstoned are hidden;
  - a `zone_id` that `ZoneId.of` rejects falls back to UTC for display (assumed);
  - names and notes over their limits are cut with an ellipsis for display.
- History and PB computations are linear in the rows read. The limits (40 exercises, 50 sets per exercise) apply to the plan snapshot and to local additions, and they cap `review_count` and Save as session. They are not applied on read: a synced workout over the limits is read and shown in full, so no data is hidden, and the work grows with its number of rows.

### D17. Settings > Workout

- `user_preferences` gains four columns, all with `_changed_at = 0` for the existing row (default-valued, sync D10):
  - `auto_finish_inactivity` (INTEGER 0/1, default 1);
  - `auto_finish_inactivity_seconds` (REAL, default 10,800, 1,800–43,200 in 1,800 steps);
  - `auto_finish_midnight` (default 1);
  - `auto_finish_new_start` (default 1).
- DataStore gains `keep_screen_on_workout` (default true, assumed), `set_done_haptics` (default true, assumed) and `install_id`.
- `WorkoutSettingsSection` sits after Planning (exercise-master-data D13) and before later sections. It has three switch rows and a duration row (`DurationStepper` in 30-min steps, disabled while its switch is off), then the two device switches. Writes are optimistic through `UserPreferencesRepository` and `DevicePreferencesRepository`.

### D18. Sync integration

| Code | Fields (kind, limits) |
|---|---|
| `workout_log` | `program_id`, `run_id`, `phase_id`, `day_id`, `session_id`, `gym_id`, `current_exercise_id` ref nullable; `iteration` integer 0–10,000 nullable; `name` text ≤ 60; `program_name` text ≤ 60, `phase_name`, `day_label`, `gym_name` text ≤ 40 nullable; `started_at`, `last_activity_at` instant; `finished_at` instant nullable; `zone_id` text ≤ 64; `state`, `auto_finish_reason` code; `review_pending` boolean; `review_count` integer 0–40; `owner_install_id` text ≤ 36; `note` text ≤ 1,000 nullable |
| `workout_exercise` | `workout_id`, `exercise_id` refs; `option_id`, `planned_option_id`, `block_id` refs nullable; `position` integer 0–9,999; `tracking_type`, `convention` code; `plan_note`, `note` text ≤ 1,000 nullable |
| `workout_set` | `workout_id`, `exercise_entry_id` refs; `position` integer 0–9,999; `kind`, `status` code; `reps`, `target_reps` integer 0–100,000 nullable; `weight_kg`, `target_weight_kg` real 0–10,000; `duration_seconds`, `target_duration_seconds`, `cooldown_seconds` real 0–604,800; `distance_m`, `target_distance_m` real 0–100,000,000 (all nullable, hard bounds wider than the UI ranges); `completed_at` instant nullable; `note` text ≤ 1,000 nullable |
| `machine_setting_note` | `exercise_id`, `gym_id` refs; `text` text ≤ 200 |
| `user_preferences` (exists) | + the four auto-finish fields (boolean, real 1,800–43,200) |

- Entries are added to `SyncRegistry` and `sync-types.json`. The schema ↔ registry ↔ contract checks and the generic backend tests cover them. The only backend code is the multi-line rule below.
- **Multi-line text**: the backend refuses every control character in a text field today, so a note with a line break never syncs. Plan notes in `program_block` already have this problem.
  - A text field may declare `"multiline": true` in `sync-types.json`. Absent means false, and `SyncTypeRegistry` refuses it on other kinds. It is an optional member of `FieldSpec` in the backend and in the app's `SyncRegistry`. Both canonical forms include it only when it is declared.
  - `SyncValidator` accepts `\n` and `\r` in declared fields only. All other control characters, and line breaks in every other text field, stay `invalid_value`. Length limits do not change.
  - Declared: `workout_log.note`, `workout_exercise.note` and `plan_note`, `workout_set.note`, `machine_setting_note.text` (the app edits it in the same multi-line sheet and `isValidMachineNote` allows line breaks) and `program_block.notes`.
  - The registry version changes, and `backend/contracts/fixtures/sync/push-response.json` with it. Devices with the new app fetch everything once (sync D12). Notes that were refused are sent again without an edit, because refusals from another registry version are dropped.
  - Older clients keep working: the request and response shapes do not change, they already read any string, and the backend accepts everything it accepted before. The OpenAPI document stays the same, so the contract compatibility check (`oasdiff` in the backend workflow) must pass without the `api-breaking-change` label.
- **Convergence**:
  - two devices editing different sets merge per field;
  - the same field resolves by the later stamp;
  - discard (tombstone) wins;
  - machine notes use derived ids, so concurrent creation is one row;
  - auto-finish is applied only by the install that believes it is the owner. After Continue here an unsynced old owner can still apply it, so it pulls first, its changes carry early stamps, and Continue here re-stamps the active state and the pending sets (D9). Later changes from elsewhere win.
- **Partial arrival**: sets before their entry or workout are hidden until it arrives.
- The two-device harness covers the spec's sync scenarios, including a live workout seen on the other device, Continue here, a stale owner that auto-finishes online and offline, and notes with line breaks. The fake server applies the backend's text rule for single-line and multi-line fields, so a refused note fails the test.

### D19. Interim Home entry

`home.ui` (app-shell placeholder plus the local-user-settings welcome card) gains `WorkoutEntryCard` with a small ViewModel over `ActiveWorkoutStore` and `WorkoutRepository.observePendingReviews()`:
- Resume "Push · Cable Row" when a workout is owned;
- otherwise Start empty workout;
- the review note row when a workout has `review_pending`.

`home-current` replaces the card with its active-workout card and quick-workout entry (dependency recorded).

### D21. Konsist and checks added

| Rule | Purpose |
|---|---|
| `domain.workout`, `data.workout`, `workout.ui`, `logdetail.ui` are allowed packages. `domain.workout` imports only `domain..`, Kotlin and `java.time` | layout, pure domain |
| `workout.ui`, `logdetail.ui` and `home.ui` never import `data.workout` `*Dao`/`*Entity` | no Room in UI |
| Only `WorkoutWriter` calls the workout DAOs' write methods | single writer |
| `domain.workout` never calls `Instant.now`, `LocalDate.now` or `ZoneId.systemDefault` | time and zone are inputs |
| No `Log.*`/`println` with arguments from `domain.workout`/`data.workout` model types (existing logging rule extended) | no workout content in logs |
| `DefaultIds` callers extended with `data.workout` (machine notes only) | one identity rule |

### D22. Database migration

`DenzDatabase` version +1 from the version current at apply time:
- the four tables, with indexes on `workout_id`, `exercise_entry_id`, `exercise_id`, `option_id`, `run_id`, `started_at`, and (`exercise_id`, `gym_id`);
- the four `user_preferences` columns.

It is tested with `MigrationTestHelper` in `connectedCheck`. The schema convention test covers the tables with no allowlist entry.

### D23. Testing approach

| Area (spec requirement) | Test type | Runs in |
|---|---|---|
| `StatusRules`, `CurrentRules`, `RequiredValues`, `PrefillRules` (all five sources, carry forward, warm-ups, first time), `LastResultRule`, `MinimalPb` (every tracking type, assisted, thresholds), `IncreaseSuggestion` (each precondition, assisted, fallback, top of range), `AutoFinishRules` (each rule, earliest wins, counted from the start and from a takeover, DST and zone cases in Europe/Copenhagen and America/New_York), `VolumeRules`, `SnapshotBuilder`, `SessionFromWorkout`, `WorkoutRules` | Pure JUnit with fixed clocks; da-DK/en-US and kg/lb where formatting matters | quickCheck |
| `ScheduleProjector`: phase trained before its planned start, then all days replaced (D15): repeats left, finished and forever phase; dates, statuses and `isComplete` | Pure JUnit, with scheduling's existing plan-edit and property tests | quickCheck |
| `WorkoutEdit` | Property tests with seeded generated workouts (hand-written generators, scheduling D17 style): `apply` then `inverse` restores; statuses stay consistent; the current pointer always points at pending sets or none | quickCheck |
| `ActiveWorkoutStore` + `WorkoutWriter`: optimistic apply, ordered writes, overlay with concurrent sync emission, rehydration and `ensureLoaded`, write failure; `AutoFinishSupervisor` with fake clock and lifecycle, and its wait for a sync (success, ownership or activity changed by the pull, failure, 15 s limit, offline, signed out, one sync per due instant); stamps of `AutoFinish` and `ContinueHere`, and `continuedAt` from the stored stamps; `HistoryReader` queries; `ExerciseRepository.observeByIds` (archived included); reference check; bridge flows (range by zone); machine note derived ids | Robolectric + in-memory Room + Turbine, fake `Clock`/`IdGenerator`/`InstallId` | quickCheck |
| ViewModels: workout UiState mapping, undo prompts, debounced typed values with `SavedStateHandle` restore, recovery pills with a fake check, gym switch, log detail edits, Save as session, Settings Workout, interim Home card | JUnit + coroutines-test + Turbine | quickCheck |
| Screens: workout screen (phone, tablet two-pane, light/dark, 200% portrait/landscape), set rows, pills and popups, plate sheet, Change sheet, progress strip and expanded list (greyscale statuses), mini bar on each top-level destination, log detail, Settings, Home card, TalkBack labels and announcements | Compose UI on Robolectric + Roborazzi with ATF | quickCheck |
| Reorder gestures and Move actions; keep-screen-on flag set and cleared; haptic call gated by the setting | Compose UI tests with injected input; Robolectric view assertions | quickCheck |
| Sync: registry/contract checks; two-device scenarios (different sets, same field, discard wins, live workout seen elsewhere, Continue here, stale owner online and offline, notes with line breaks, same machine note); line breaks accepted only in multi-line fields, other control characters refused everywhere | sync's checks and harness; backend generic tests, `SyncValidator` and `SyncTypeRegistry` tests | quickCheck / `dotnet test backend` |
| Process death: recreate the activity with saved state and kill the process mid-workout | Robolectric recreation tests and an instrumented test | quickCheck / `connectedCheck` |
| Migration | `MigrationTestHelper` | `connectedCheck` |
| Journey: offline → start planned session → SET DONE ×3 → stepper → type "62,5" (da-DK) → Change to other equipment → Do now → skip set → undo → leave to Plan → mini bar → return → process kill and relaunch → finish → log detail edit; quick workout → Save as session | Maestro flow (smoke tag), StrictMode clean | Local emulator (`maestro test`) |
| Performance: SET DONE latency (trace section from tap to frame), workout screen frame timing at 120 Hz with rapid sets, list expand and drag, cold restore into the workout screen | Macrobenchmark journeys and profile coverage, written in `play-readiness` | at the release performance gate (`play-readiness` D15) |

## Performance

- **Main-thread impact**:
  - Per action: one pure `WorkoutEdit.apply` on a model of at most 40 × 50 sets (microseconds) and a state publish. Mapping to UiState runs on a single `Dispatchers.Default` slice. Room writes run in `WorkoutWriter` on Room's executors.
  - Row models are `@Immutable` with stable keys. Completing a set recomposes two set rows, the strip segment and the action bar.
  - Steppers use prebuilt gym profiles (a binary search per tap). History, PB and suggestion are computed off the main thread when the set of keys changes, never per tap.
  - The mini bar's elapsed time recomposes one text per second. Scheduling's plan recalculation stays deferred while `activeWorkout` is true (scheduling D7).
  - Rehydration and auto-finish evaluation start after the first frame.
- **Expected latency** (targets, S25 Ultra, release):
  - SET DONE to the updated frame: < 50 ms (spec), expected 1–2 frames (8–17 ms). The write commits in < 10 ms in the background.
  - Stepper, jump, Do now, reorder: next frame.
  - Workout start: the workout screen in the first frame after navigation. The snapshot insert (about 110 rows) takes < 30 ms in the background. History values appear within 100 ms.
  - Frames: ≥ 95% within the 8.3 ms deadline while logging, scrolling, expanding and dragging, P99 ≤ 50 ms.
  - Process-death restore: the workout screen interactive at the current set within 1 s of launch. Rehydration is about 6 indexed queries for ≤ 2,000 rows (< 50 ms) inside the app-shell cold-start budget.
  - Log detail first content < 300 ms with no spinner.
- **Memory**: the active workout is a few hundred small objects. History summaries hold per-key aggregates, not all rows.
- **How measured**: at the release performance gate (`play-readiness` D15). This change adds no benchmarks, profile extensions or timing tests. StrictMode in the Maestro flow and the Compose stability check for the new UiState and row models stay on every PR.

## Security

- **Secretless**: confirmed for the app, backend and CI. No new tokens, endpoints or CI secrets. Logs sync through `sync`'s authenticated channel unchanged.
- **Assets**: workout logs (training data, health-adjacent but not body measurements), notes, machine notes and gym names. They live in the app-private Room database under the existing at-rest protections, and auto-backup stays off.
- **Trust boundaries**:
  - (1) user input in values, notes and names;
  - (2) rows from disk or sync written by other versions or devices;
  - (3) plan rows copied at snapshot (already validated by program-editor, re-checked here);
  - (4) gym and master-data rows used for steps and plates (validated by their owners, used defensively).
- **Untrusted inputs**:
  - values go through app-shell's strict parser and `WorkoutRules` ranges;
  - notes are plain text, length-limited, control characters other than line breaks refused by the app and, for the declared multi-line fields, by the backend (D18), never rendered as links or markup. Every other text field still refuses line breaks;
  - synced rows are re-validated on read (D16), and all queries use Room parameters.
- **Privacy / logging**: no workout name, exercise, value or note is written to logcat, crash data or build output (Konsist rule D21, plus a captured-log test in the Maestro flow). `owner_install_id` is a random id with no device information.
- **Permissions**: none added. Keep-screen-on is a window flag, and haptics need no permission.
- **Authn/authz**: unchanged. Rows are partitioned by the signed-in user's object id (`sync`).

## Cost

- **Azure**: no new resource. When signed in, a typical workout adds about 1 + 10 + 60 Table Storage entities and a few dozen transactions, so a few thousand entities per month at most. That is negligible within the approved dev estimate (< $1/month, azure-foundation). Pricing source: https://azure.microsoft.com/pricing/details/storage/tables/.
- Cheaper alternatives: not applicable.

## Risks / Trade-offs

- [The in-memory store and Room diverge after a crash during a write] → Each edit is one transaction, and rehydration reads Room. At most the last uncommitted action is lost, and typed values are flushed on `ON_STOP`.
- [Auto-finish only runs when the owning install runs Denz, so the log detail of an abandoned workout shows "in progress" on other devices until then] → Accepted (assumed). Scheduling counts it as performed, and the finish instant is still correct when it is applied. A background job can be added later without changing the rules.
- [A lost phone leaves its workout owned by it forever] → Continue here on another device takes ownership.
- [A device that handed its workout over but has not synced auto-finishes it, and its skipped sets override what was logged later elsewhere] → It pulls first when signed in and online, its finish carries early stamps, and Continue here re-stamps the active state and pending sets (D9). A device clock that is wrong by minutes can still let the stale finish win for a field. The server limits clocks that are ahead, and the user can reopen the sets.
- [The old device completed a set that it had not uploaded when the user chose Continue here elsewhere] → The later re-stamp makes that set pending again. Its logged values are kept and show in the pending set, so one SET DONE restores it. Accepted (assumed), because without the re-stamp a stale finish could skip every pending set.
- [Opening the app with a workout that is due can show it as active for up to 15 s while the sync runs] → Only when signed in and online with a slow answer. The app stays usable and the finish instant is unaffected.
- [Carry forward can surprise a user who changes one set on purpose (for example a lighter back-off set)] → Only unedited pending sets change, the values are visible before SET DONE, and the rule is recorded as assumed for owner review.
- [Equipment and Replace locked after the first completed set] → A conservative rule that protects history meaning. The workaround (add the exercise again) is explained in the hint in `ChangeSheet`. Owner review.
- [History query cost grows with years of logs] → Indexed by exercise and filtered by key set. The cost is measured at the release performance gate (`play-readiness` D15). Aggregate tables can be added later without changing behaviour.
- [Two devices editing a live workout at the same time] → Per-field merge works. Only the owner applies auto-finish and shows the mini bar, and a stale owner's auto-finish loses to later changes (D9). Concurrent current-pointer changes resolve by the later stamp.
- [Snapshot copies a block whose exercise is later deleted] → Logged exercises can only be archived (reference check). Unlogged entries of a deleted exercise show as unresolved and read-only.
- [The minimal PB differs from `records-summary`'s full engine] → Clearly scoped and replaced there. The difference is only in which PB is shown during logging.
- [The 120 Hz target on large workouts at 200% font] → Lazy rows with stable models. Measured at the release performance gate (`play-readiness` D15) with the large workout, and the tablet two-pane layout on the Tab S9.
- Trade-off: no stored derived values means every device recomputes statuses, history and volume. This costs milliseconds and guarantees correctness after edits and sync.

## Migration Plan

- **Database**: version +1 with the four tables and the preference columns, tested with `MigrationTestHelper`. Existing installs have no logs. Existing preferences get the defaults with change time 0.
- **Scheduling**: the `NoWorkoutLogging` binding is replaced. Start and Start early appear, and past days stay without performed sessions until the first workout.
- **Home**: the interim entry card is added to the placeholder.
- **Release build**: unchanged. It keeps app-shell's interim debug-key signing and the dev configuration until `play-readiness`.
- **Rollout**: the existing required checks (`android-quick`, `android-assemble`, `android-device`, and the backend checks for the `sync-types.json` entries and the multi-line rule, including the contract compatibility check). No new required checks. After merge, `deploy-dev` deploys the backend with the allowlist before devices upload logs. Until then, rows are kept and retried automatically (sync D12).
- **Owner checkpoint**: a real gym session with a local release build, installed over adb on the S25 Ultra, before `timers-notifications` starts. The build has the same signature as earlier local builds, so it updates them and keeps their data.
- **Rollback**: revert the PR. An older build refuses the newer database version, so test devices clear app data (owner test data only). Synced logs stay in Table Storage and are ignored by older clients.

## Open Questions

- Assumed parameters that can be tuned without changing the approach:
  - undo window equal to app-shell's undo snackbar (about 10 s, longer under the accessibility timeout);
  - stepper steps (5 s, 0.1 km/mi);
  - 3 sets for added exercises;
  - limits of 40 exercises × 50 sets;
  - recovery window ±7 days;
  - inactivity range 30 min–12 h;
  - tablet two-pane breakpoint 840 dp;
  - keep screen on and haptics default on;
  - machine note ≤ 200;
  - UTC fallback for invalid zones.
- Whether the owner later wants a background job so abandoned workouts finish without opening the app.

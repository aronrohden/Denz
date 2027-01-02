# Design

## Context

This change builds on unarchived changes and reuses their decisions by name without redefining them:
- `app-shell`: `DenzScaffold`, `PinnedActionBar`, `DenzTopAppBar` with overflow, `StatusPill`/`StatusIcon`, `DetailPopup`, undo and one-shot prompts as UiState (D4) shown in the `UndoSnackbar` window (D12: long duration, about 10 s, extended by the platform's accessibility timeout; "the undo window" below), `DenzSemanticColors` with "goal achieved" (secondary + check icon) and "missed" (error) (D5), `DenzMotion` tokens ≤ 300 ms and the animator-scale rule (D10), `DenzIcons` (D13), `domain.format`, the strict decimal parser and `RegionalSettings` incl. first day of week (D14), Konsist (D18), `quickCheck` (D19), StrictMode (D21), Maestro (D22), benchmarks and baseline profile (D23).
- `local-user-settings`: Hilt and the application scope (D9), `DenzDatabase` and migrations (D4), the **sync-ready entity convention** (D3), `IdGenerator`/`Clock`, the device-preferences DataStore (D5), `domain.units` (D8), the debounced-autosave editor pattern (D10).
- `sync`: `SyncRegistry` and `backend/contracts/sync-types.json` (D4 field kinds and checks), per-field merge with delete wins (D7/D8), the undo hold for tombstones (D11: equal to app-shell's undo window, about 10 s, longer under the accessibility timeout), the two-device harness (D18).
- `exercise-master-data`: `ExerciseRepository` (names incl. archived, options, effective thresholds), `domain.exercise` (`TrackingType`, `WeightConvention`, `LoadRules.betterDirection`, unknown codes preserved, D9), `ExercisePickerSheet` (D12, returns the chosen or newly created exercise with its option; archived exercises not offered), `IntStepper` (D12), `ExerciseReferenceCheck` (D7), `DefaultIds` (D4).
- `gyms`: `DefaultIds.derived(kind, parts…)` for deterministic ids (D3).
- `program-editor`: `ProgramRepository` (programs, phases with `PhaseLength`, lifecycle with `lifecycle_changed_at`).
- `scheduling-calendar`: `ScheduleRepository.observeProjections(horizon)` (shared flow, D7), `Projection` with occurrence statuses, `isComplete` and the end date of finite sequences (D6), `ScheduleSkeleton` slot keys (D5), `DayTicker.today` (D10), `WorkoutLoggingBridge` (D11).
- `workout-logging`: `ActiveWorkoutStore.workout` (the full active workout in memory, D5), `VolumeRules`, `BodyweightSource` (D13), the untrusted-data rules and `PlanRules` ranges (D16/D6), `WorkoutViewModel` mapping on a `Dispatchers.Default` slice (D5), root-`NavHost` routes (D10).
- `records-summary`: `domain.records` (`RecordKey`, `RecordType`, `RecordSet`, `RecordRules`, `RecordSetup`, `RecordTimeline.fold(key, sets, setup)` with `current()`/`asOf()`, `Pace`, `Epley`, D3/D4), `RecordsRepository` in `data.records`, the only reader of `RecordDao`'s rows (finished workouts only, D5/D6), `LiveRecords` and the celebration of a fresh set, which `WorkoutViewModel.setDone` marks before it applies the edit (`NewRecordCelebration`, `FreshSet`, `PbCelebration`, brief badge, D7), `records.ui` (`RecordTexts`, `CelebrationModifier`), the summary hooks in `data.summary` (D11): `SessionAchievementsSource.observe(workoutId): Flow<List<SessionAchievement(id, title, iconCode)>>` with `NoSessionAchievements` and `SessionGoalProgressSource.observe(workoutId): Flow<List<SessionGoalProgress(goalId, title, before: Float, after: Float, achieved, beforeText?, afterText?)>>` with `NoSessionGoalProgress`; the summary celebration rule (D13: `fromFinish`, PB or achievement victories, `celebrated` flag in `SavedStateHandle`).
- `progress-views` (applied earlier): the slot contract (D9) `ProgressSlots.goals` and `ProgressSlots.achievementsEntry`, each `ProgressSlot(isShown: Flow<Boolean>, content: @Composable (onLink: (ProgressLink) -> Unit) -> Unit)?` bound to `null` (hidden); `RecentAchievementsSource.observeSince(date): Flow<List<RecentAchievement(id, title, iconKey, achievedAt: Instant, link: ProgressLink)>>` with `NoRecentAchievements`; `ProgressLink.Destination(route)` and the composition root in the Home graph (D9); `WorkoutAggregateStore` and its `AggregateSnapshot(aggregates, coveredFrom, complete)` of `WorkoutAggregate(…, perExercise: Map<exerciseId, ExerciseWork(sets, workingSets, fixedVolumeKg, distanceM)>, bodyweightSets, distanceM)` (D3, fingerprint flow shared `WhileSubscribed(5 s)`); `WeekWindow`/`PeriodWindow` (D4); `designsystem.chart` with `DenzLineChart` on Vico (D7).
- `body-metrics` (applied **after** this change): `BodyMetricsRepository.observeHistory(metric)` / `observeLatestPerMetric()`, `BodyEntry` (`metric`, `value`, `measured_at`, `zone_id`), the metric codes and canonical units (D3/D4/D5). This change cannot read them because they do not exist yet; it consumes body data only through its own `BodyGoalSource` hook, which stays empty until `body-metrics` binds it (D11). `body-metrics`' D12 row for this change currently says "nothing to add", which does not hold (D11, Open Questions).

See proposal.md (Why) and `specs/goals`, `specs/achievements` for the required behaviour.

Constraints that shape the approach:
- **Facts versus derived values.** Goals and achievement entries are synced facts. Status, progress, pace, streaks, weekly counts and "met" are derived on each device and never stored.
- **SET DONE < 50 ms** (workout-logging) and new-record detection < 5 ms (records-summary). The in-workout goal check must stay inside the same background mapping pass.
- **Earlier-applied consumers.** `records-summary` and `progress-views` leave hooks and slots with empty bindings. This change binds them. `body-metrics` comes later and must bind this change's body seam.
- **Size.** Up to 50 active goals (spec), 100,000 set rows over 10 years, about 2,000 finished workouts, a few hundred achievements.

## Goals / Non-Goals

**Goals:**
- One pure `domain.goals` rule set (targets, baseline, already met, direction, progress, pace, expiry, weeks, streaks, met evidence) used by the editor, the goals screens, the Progress slots, the summary hooks, the in-workout check and the recorder.
- Two small synced tables following the convention with no allowlist entry.
- Evaluation that reuses existing read models (the record sets of records-summary, progress' workout aggregates, the schedule projection) instead of new queries over the logs.
- Achievement detection that is idempotent and converges across devices by construction.

**Non-Goals:**
- No stored evaluation cache, weekly results table or "met" flag (derived only).
- No background job. Detection runs while the app process runs (D7).
- No notification, channel or permission.
- No new dependency (Vico already added by `progress-views`).
- No backend code beyond the `sync-types.json` entries.

## Decisions

### D1. Dependencies and lean-architecture justification

No new dependency.

| Need | Provided by | Status |
|---|---|---|
| Tables, reactive reads, migration | Room | Platform, exists |
| Journey and progress charts | `designsystem.chart` (`DenzLineChart`, `DenzMiniChart`) on Vico | Approved by the owner, added by `progress-views` |
| Date picker for deadlines | Material 3 `DatePicker` with `selectableDates` (scheduling D13 precedent) | Platform |
| Seen and celebrated markers | Preferences DataStore (local-user-settings D5) | Platform, exists |
| Celebration and haptic | records-summary `CelebrationModifier`, `View.performHapticFeedback` | Exists |
| Linear trend fit | Plain Kotlin least squares in `domain.goals` (about 20 lines) | No dependency |

Deliberately not added: a statistics library for the trend fit (a two-variable least-squares fit does not justify one), WorkManager jobs for detection (D7), and a notification path (spec forbids it; Konsist D16).

### D2. Package layout additions

```
dk.rohden.denz.domain.goals    pure: Goal (model), GoalType, TargetKind, Direction, BodyGoalMetric, GoalRules
                               (validation, limits, offered kinds per tracking type/convention), GoalTitle (parts),
                               GoalWeeks (week of a local date for a stored first day), Streaks, GoalStatusRule,
                               PaceRule (trend fit, minimum points), GoalEvaluator (per type -> GoalEvaluation),
                               MetEvidence + EvidenceOrder, LiveGoals (overlay of the active workout),
                               SessionGoalDelta (before/after for one workout), JourneyPoints
dk.rohden.denz.data.goals      entities + DAOs (goal, achievement), GoalRepository, GoalWriter (single writer),
                               GoalInputs (per-type input flows), GoalEvaluationRepository (memo, observeAll,
                               observeDraft), AchievementRecorder, AchievementSeenStore (DataStore),
                               BodyGoalSource + NoBodyGoalData, hook bindings (GoalSessionAchievementsSource,
                               GoalSessionProgressSource, GoalRecentAchievementsSource), GoalReferenceCheck
dk.rohden.denz.goals.ui        GoalsSectionHost + ViewModel (Progress slot), AchievementsEntryHost + ViewModel
                               (Progress slot), GoalsRoute/Screen/ViewModel, GoalEditorRoute/Screen/ViewModel,
                               GoalDetailRoute/Screen/ViewModel, AchievementsRoute/Screen/ViewModel,
                               AchievementDetailRoute/Screen/ViewModel, GoalTexts, GoalRow, GoalStatusPill,
                               GoalReachedBadge
dk.rohden.denz.workout.ui      (exists) goal badge and celebration from LiveGoals
```

- `domain.goals` is used by the goals UI, the summary hooks, the Progress slots and the workout screen, so it meets the "shared by 2+ features" rule. It imports only `domain..` (records, exercise, workout, schedule, progress, units, format), Kotlin and `java.time`.
- `goals.ui` is reached from Home > Progress (slots), the summary (hooks) and its own routes in the Home graph.

### D3. Tables

Both tables **follow the sync-ready entity convention**. Only their own fields are listed. Values are canonical (kg, m, s; reps and sessions as counts; body fat in percent per body-metrics D3).

| Table | Field | Type | Notes |
|---|---|---|---|
| `goal` | `type` | TEXT NOT NULL | `performance` \| `weekly` \| `phase` \| `program` \| `body` \| `volume`; unknown preserved, hidden (spec) |
| | `target_kind` | TEXT (nullable) | performance: `weight_for_reps`, `e1rm`, `added_weight_for_reps`, `assistance_for_reps`, `reps_in_set`, `duration`, `distance`, `time_for_distance`, `weight_for_distance`; volume: `volume_weight`, `volume_distance` |
| | `exercise_id`, `option_id` | TEXT (nullable), indexed | performance (both); volume (exercise only, optional) |
| | `min_reps` | INTEGER (nullable) | 1–50, for `*_for_reps` |
| | `qualifier_distance_m` | REAL (nullable) | for `time_for_distance`, `weight_for_distance` |
| | `body_metric` | TEXT (nullable) | body-metrics codes: `bodyweight`, `body_fat`, `waist`, `chest`, `hips`, `arm`, `thigh`, `neck` |
| | `program_id`, `phase_id` | TEXT (nullable), indexed | completion goals |
| | `target_value` | REAL NOT NULL | for `time_for_distance`: seconds for the qualifier distance; weekly: sessions per week |
| | `direction` | TEXT NOT NULL | `at_least` \| `at_most` |
| | `baseline_value` | REAL (nullable) | stored at creation, never recomputed |
| | `baseline_at` | INTEGER (nullable) | instant of the baseline evidence (for "Now: … (3 Dec)" and the journey chart) |
| | `period_start_day` | INTEGER (nullable) | volume: epoch day of the period start |
| | `deadline_day` | INTEGER (nullable) | epoch day, inclusive. Volume: the period end. Weekly: always `NULL` |
| | `week_first_day` | INTEGER (nullable) | weekly: ISO day of week 1–7 captured from `RegionalSettings` at creation |
| | `abandoned_at` | INTEGER (nullable) | abandonment is a fact; undo writes `NULL` back |
| `achievement` | `goal_id` | TEXT NOT NULL, indexed | id = `DefaultIds.derived("achievement", goal_id)` (D8) |
| | `achieved_at` | INTEGER NOT NULL, indexed | instant of the evidence, not of detection |
| | `zone_id` | TEXT NOT NULL | the evidence's zone (log or body entry zone; current zone for decisions) |
| | `value`, `target_value` | REAL NOT NULL | the reached value and the target at that moment (snapshot) |
| | `baseline_value` | REAL (nullable) | snapshot for the journey chart endpoints |
| | `source_kind` | TEXT NOT NULL | `set` \| `workout` \| `body_entry` \| `phase` \| `program` |
| | `workout_id`, `set_id`, `body_entry_id`, `program_id`, `phase_id` | TEXT (nullable) | source references (never resolved for meaning, only for links) |
| | `set_position` | INTEGER (nullable) | display "set 3" |
| | `source_name`, `program_name`, `phase_name` | TEXT (nullable) | snapshots ≤ 60 / 60 / 40, so details survive later edits and deletions |

- **Goal creation time** is the convention's `created_at`. "After creation" compares evidence instants with it.
- **Goal status is not stored**: `GoalStatusRule` (D5). `abandoned_at` and `deadline_day` are the only lifecycle facts.
- **No delete**: goals and achievements are never tombstoned by the app (spec "no delete", "facts once earned"). Tombstones that arrive from sync are honoured by the readers (convention), so a future delete feature needs no schema change.
- Indexes: `goal(exercise_id)`, `goal(program_id)`, `achievement(goal_id)`, `achievement(achieved_at)`, `achievement(workout_id)` for the summary hook.

Alternatives considered: one table per goal type (six near-identical tables and registry entries, rejected), a JSON "target" column (defeats per-field merge, convention rule), and a stored `status` column (derived data that goes stale after sync, deadlines and edits; rejected by the brief).

### D4. Goal rules and evaluation (`domain.goals`, pure)

`GoalEvaluator.evaluate(goal, inputs, today, nowZone) → GoalEvaluation(current, progress, pace, weekly?, metEvidence?, points)` with one function per type. All inputs are immutable values built by `GoalInputs` (D6).

| Type | Value series (`points`) | Met evidence | Progress |
|---|---|---|---|
| performance | best goal-qualifying value per finished workout after creation (records fold with the goal's qualifier, D4.1) | first qualifying set in `EvidenceOrder` after `created_at` and before the end of `deadline_day` that meets the target | (current − baseline) / (target − baseline), baseline 0 when absent |
| volume | running total of the period per workout local date | the finished workout whose inclusion makes the total reach the target, in `EvidenceOrder` | total / target |
| weekly | sessions per week since the creation week | none (never met) | this week's count / N |
| phase | sessions done of the phase's occurrences in the current run | the completion moment (D4.3) after `created_at` | done / total |
| program | sessions done of the program's occurrences | program `lifecycle = completed` with `lifecycle_changed_at` after `created_at` | done / total |
| body | entries of the metric measured after creation | first entry (by `measured_at`, then id) that reaches the target | as performance |

**D4.1 Performance targets on the records engine.** The goal maps to a `RecordKey(exercise_id, option_id)` and a `RecordType` (`weight_for_reps` → `HEAVIEST`, `assistance_for_reps` → `LEAST_ASSISTANCE`, `added_weight_for_reps` → `HEAVIEST` on the weighted convention, `e1rm` → `E1RM`, `reps_in_set` → `MOST_REPS`, `duration` → `LONGEST_DURATION`, `distance` → `LONGEST_DISTANCE`, `time_for_distance` → `FASTEST_PACE`, `weight_for_distance` → `HEAVIEST_AT_DISTANCE`). It reads the validated `RecordSet`s and the current `RecordSetup` of its key from `RecordsRepository.observeSets` (D6) and folds them with `RecordTimeline.fold(key, sets, setup)`, where the setup's threshold is replaced by the goal's `min_reps` or `qualifier_distance_m`. A kind without its own qualifier (`e1rm`) keeps the exercise's PB threshold, so it agrees with the record shown. `observeTimelines` is not used, because its timelines are folded with the PB threshold. Qualification and direction come from `RecordRules` and `LoadRules.betterDirection` (one source of truth). `time_for_distance` converts pace: time = pace × qualifier distance, so "6 km in 29:30" gives 5 km in 24:35 (spec, assumed rule). A set's instant is its `completed_at`, or its workout's `started_at` when that is missing (assumed). After creation only sets with an instant after `created_at` are used: their fold's `current()` is the current value, a fold per workout gives `points`, and the evidence is the first set in `EvidenceOrder` whose `RecordRules.qualifying` value meets the target. The timeline's events are not used as points: they hold improvements only, so workouts that repeat a value would be missing from the pace. Warm-ups, out-of-range values and unknown codes are excluded by records-summary D5/D14.

**D4.2 Baseline, already met and direction** (`GoalRules`, also used by the editor):
- Baseline: performance = the fold's best before now (`current()`), with its set's instant as `baseline_at`; body = latest entry; volume = period total so far; phase/program = done count; weekly = none.
- Direction: performance from `betterDirection` of the record type (`FASTEST_PACE`, `LEAST_ASSISTANCE` → `at_most`); volume, weekly, completion → `at_least`; body from baseline versus target (target < baseline → `at_most`, > → `at_least`), and the user's explicit choice when there is no baseline (spec, assumed).
- Already met: `meets(baseline, target, direction)` with records-summary's 1e-6 epsilon, so an equal value is met. Phase/program: completed in the current run or program completed. Weekly: never.
- Editing the target re-runs `meets(current, newTarget)` with the value since creation.

**D4.3 Phase completion** (`GoalEvaluator.phase`): from the `Projection` of the program's current run, the phase's occurrences over all iterations. Completed when every occurrence is `DONE` or `SKIPPED` with at least one `DONE`, or the phase was ended early (`end_phase`, remaining slots dropped) with at least one `DONE`. A `skip_phase` decision never completes it (spec, assumed). The completion moment is the latest of the resolving events (performed `startedAt` or the decision's `created_at`). If `Projection` does not expose per-occurrence phase ids and dropped slots at apply time, a small read-only accessor is added to `domain.schedule` (assumed, additive). Completion in older runs after goal creation is caught while that run was current (the recorder is always running, D7); a restart later never removes a recorded achievement.

**D4.4 Weeks and streaks** (`GoalWeeks`, `Streaks`):
- A workout's local date is `started_at` in its own `zone_id` (progress-views D4 / scheduling rule). Its week is computed with the goal's stored `week_first_day`, never the current region (spec). `GoalWeeks` reuses `WeekWindow`'s arithmetic with an explicit first day.
- Counted sessions: finished workouts with at least one completed working set (spec), from progress-views' aggregates (D6).
- Weeks run from the creation week to the current week. Current streak = consecutive met weeks ending with the last closed week, plus the current week when met. Best streak = longest run. O(weeks), ≤ 520 for 10 years.

**D4.5 Pace** (`PaceRule`):
- Window = the goal's points after creation with local dates in today − 27 … today (assumed 28 days). Fewer than 3 points → `NOT_ENOUGH_DATA` (assumed minimum).
- Fit: ordinary least squares of value on epoch day over the window points (exact, deterministic; a single-day window falls back to `NOT_ENOUGH_DATA`).
- Projected value at the deadline = fit at `deadline_day`. `ON_TRACK` when it meets the target in the goal's direction, else `BEHIND`. This is the brief's comparison of the recent trend with the straight line from baseline to target by the deadline, expressed as "does the trend reach the line's end". The straight line itself is drawn on the journey and detail charts (D10).
- Volume: points are the running totals (monotonic), so the fit is the recent accumulation rate.
- Phase/program: `ON_TRACK` when the projected end date of the phase (latest projected date of its occurrences) or program (`Projection` end date) is on or before `deadline_day`; `NOT_ENOUGH_DATA` for draft programs.

**D4.6 Status** (`GoalStatusRule`): achieved if a live achievement row exists for the goal; else abandoned if `abandoned_at`; else expired if `deadline_day < today` (phone's current zone via `DayTicker`); else active. Achievement first means late synced evidence and a concurrent abandon both end as achieved (spec, assumed).

**D4.7 Limits and validation** (`GoalRules`): 50 active goals (counted over status active), target ranges reuse `PlanRules` (reps, weight, duration, distance) and body-metrics' plausibility ranges for body metrics (20–400 kg, 2–75 %, 0.10–3.00 m, D4 there; duplicated as constants until `body-metrics` exposes them, D11), `time_for_distance` from 10 m (the pace limit of `RecordRules`), weekly N 1–14, volume target up to 10,000,000 kg / 100,000 km, deadlines today … today + 10 years (assumed). Readers re-validate rows from disk and sync (D14).

### D5. Writes (`GoalWriter`, `GoalRepository`)

- `GoalWriter` (application scope, one coroutine, `Mutex`) is the only caller of the goal DAOs' write methods (Konsist). Operations: `create(goal)`, `updateTarget`, `updateDeadline`, `extend(deadline)`, `abandon`, `unabandon`, `recordAchievement(entry)`. Each is one Room transaction with the convention's per-field helpers. ViewModels apply edits optimistically to their UiState first (local-user-settings D10 pattern).
- **Create** builds the row with `IdGenerator`, `Clock`, the editor's evaluated baseline, the inferred direction, and `week_first_day` from `RegionalSettings` for weekly goals. The writer re-checks the active limit and "already met" inside the transaction against the latest evaluation (so a goal met between preview and tap is still refused, with the message).
- **Edit** (target, deadline) uses the debounced-autosave pattern (300 ms, flush on leave). A refused target never reaches the writer.
- **Undo** (app-shell D4 prompt, shown for the undo window) for abandon and extend writes the previous value back through the same per-field helpers. Sync's undo hold (equal to the undo window) applies to tombstones only, not to these field writes, so another device may see a short-lived abandon; acceptable.
- `GoalReferenceCheck` joins exercise-master-data's `ExerciseReferenceCheck` set: an exercise or option referenced by a live goal can only be archived, not deleted, so goal titles keep resolving.

### D6. Inputs per goal type (`GoalInputs`)

| Type | Source (existing seam) | Observed only while |
|---|---|---|
| performance | `RecordsRepository.observeSets(keys of active/expired performance goals)` and `ExerciseRepository` names/options | such a goal exists |
| volume, weekly | `WorkoutAggregateStore` snapshot (progress-views D3) + `BodyweightSource.observeLookup()`. Uses `ExerciseWork.workingSets` (completed non-warm-up sets) for weekly counting and the per-exercise `ExerciseWork.distanceM` for distance goals such as "100 km Running", both provided by progress-views D3 | such a goal exists |
| phase, program | `ScheduleRepository.observeProjections(defaultHorizon)` (shared flow) + `ProgramRepository` lifecycle and names | such a goal exists |
| body | `BodyGoalSource.observeHistory(metric)` (D11; empty `NoBodyGoalData` until `body-metrics` binds it) | such a goal exists and `BodyGoalSource.available` is true |
| all | `GoalRepository.observeGoals()`, `observeAchievements()`, `DayTicker.today`, units, `RegionalSettings` | always (cheap) |

- Each source flow applies `distinctUntilChanged` on immutable values. A type's source is collected only while a goal of that type needs it (`flatMapLatest` on the set of needed keys/metrics), so users without volume goals never keep `WorkoutAggregateStore` subscribed (progress-views keeps it `WhileSubscribed`).
- **Adds to `records-summary`** (small, additive): `RecordsRepository.observeSets(keys): Flow<Map<RecordKey, RecordInput(sets, setup)>>` exposes the validated sets and setup it already builds before folding, with `distinctUntilChanged`. It bypasses the timeline memo and `status`, so goals never trigger "Updating records". `RecordRow` and `RecordSet` gain the workout's `zoneId` (unknown → UTC), which goals need for local dates. The recorder reads the workout, program and phase names for its snapshot once, when it writes.
- `WorkoutAggregateStore` publishes `coveredFrom`. Volume and weekly evaluation waits until `coveredFrom` ≤ the earliest needed day (period start or creation week start), so a half-loaded store never produces a wrong "met".

### D7. Evaluation and recording (`GoalEvaluationRepository`, `AchievementRecorder`)

- **`GoalEvaluationRepository`** (application singleton) combines the inputs with `conflate` and maps with `mapLatest` on `Dispatchers.Default.limitedParallelism(1)`. **Memo per goal**: (goal row, the goal's input slice, today) → `GoalEvaluation`. A new emission re-evaluates only goals whose slice changed. A logged set, body entry or synced change therefore re-evaluates the few goals it touches ("incremental"). API:
  - `observeAll(): Flow<Map<goalId, GoalView>>` (goal + evaluation + status), shared with `WhileSubscribed(5 s)` plus the recorder's permanent subscription;
  - `observeDraft(draft): Flow<DraftEvaluation>` for the editor (baseline, `baseline_at`, direction, already-met value and date), using the same rules on a single goal.
- **`AchievementRecorder`** (application scope) subscribes from the existing background startup initializer after the first frame (scheduling's `RunCompletionWatcher` precedent). For each goal with status active or expired and a `metEvidence`, it calls `GoalWriter.recordAchievement`. Evidence is only ever built from final data: finished workouts (record sets and aggregates exclude active workouts), saved body entries, projection resolutions. Discarded workouts disappear from the inputs. So active or discarded sets never record (spec).
- **No background job (assumed)**: detection runs while the process runs. Sync arrivals (which run WorkManager in the same process) and app start both trigger evaluation. An achievement reached through data that arrives while Denz is not running is recorded the next time it runs, with the evidence's instant. No notification is needed, so nothing is lost.
- **Timing after Finish**: Finish changes the workout tables → the record set and aggregate flows re-emit → evaluation (memo hits for untouched goals) → write. Target < 500 ms (spec). The summary hook observes the table (D9), so the achievement appears in the summary as soon as it is written; records-summary D13 starts the celebration when victories exist and the `celebrated` flag is false, so a late-arriving achievement still celebrates if no PB already did.

### D8. One achievement per goal, earliest evidence (`recordAchievement`)

- Id = `DefaultIds.derived("achievement", goal_id)`, so every device computes the same row id. Inside the transaction:
  - no row → insert with all fields from the evidence;
  - live row whose evidence is later in `EvidenceOrder` than the new one → update all evidence fields (earliest evidence wins, spec, assumed);
  - live row with equal or earlier evidence → no-op (equal values are no-ops under the convention, so no stamp changes);
  - tombstoned row (only possible from a future feature or another client) → no-op; tombstones are final (sync D11).
- `EvidenceOrder` = (`achieved_at`, source id) so ties are broken identically on every device.
- **Convergence**: both devices write the same values from the same evidence. If they briefly hold different evidence, each device's later knowledge rewrites all evidence fields in one write with fresh stamps, so per-field LWW converges to the earliest evidence, never to a mix of two sources (fields that differ are written together; fields that are equal are equal anyway).
- **Facts once earned**: the recorder only inserts or moves evidence earlier. It never removes an entry when evidence disappears (log corrected, workout discarded): `GoalEvaluation.metEvidence` becoming `null` is ignored when a row exists (spec "facts once earned").
- Weekly goals have no `metEvidence`, so they never produce a row.

### D9. Summary hooks and in-workout check

- **`GoalSessionAchievementsSource`** replaces `NoSessionAchievements`: `achievement` rows with `workout_id = workoutId` (indexed) mapped to `SessionAchievement(id, title, iconCode)` with `GoalTexts`.
- **`GoalSessionProgressSource`** replaces `NoSessionGoalProgress`: for active goals and goals achieved by this workout, pure `SessionGoalDelta.of(goal, inputs, workoutId)` computes the value with and without the workout's sets (performance: the goal's timeline `asOf` the workout, without and with its sets (`including`); volume: period total minus the workout's aggregate; weekly: count minus one; completion: done minus the workout's occurrences). Only goals with after > before are listed (spec). It fills the existing `beforeText`/`afterText`, so the summary reads "2/4 → 3/4" or "60% → 75%".
- **In-workout** (`LiveGoals`, pure, like `LiveRecords`): `WorkoutViewModel` additionally collects `GoalEvaluationRepository.observeLive(workoutKeys)`: for active performance goals on the workout's keys, their timeline `asOf` the workout, which leaves out its own rows after an undone Finish; for active volume goals whose period contains today, their finished total. `LiveGoals.evaluate(liveGoals, workout)` folds the active workout's completed working sets that were done after the goal's creation in order, built by the same function as in `LiveRecords` (made shared), and returns, per set, the goals it reaches (first set that crosses). It runs in the existing mapping pass on the Default slice (microseconds per set, < 5 ms budget, spec). The celebration uses records-summary's fresh mark, which `WorkoutViewModel.setDone` sets before it applies the edit, so the set and its celebration arrive in one state. Store events are not used: they arrive after the state and cannot tell a tap on the screen from one in the notification. There is one mark and one one-shot state: `PbCelebration` becomes a set celebration with the beaten record, the reached goals, or both. The mark is judged once, when both the timelines of the set's key and the live goals are loaded ("not loaded" differs from "no goals"), so a set without a PB does not use up the mark before its goals are checked. Logging never waits for this. Hiding the screen or undo clears the mark. A set completed from the notification, a restore and a sync give the badge only. When the set's badge is out of view, the brief badge shows the same content. The set row shows `GoalReachedBadge` (secondary + check icon + "Goal reached", never colour alone) with `CelebrationModifier`, the `LONG_PRESS` haptic gated by `set_done_haptics` (records-summary D7 reuse, assumed) and a polite live-region announcement. When a set is both a PB and reaches a goal, one celebration plays and both badges show (assumed). Undo or edit re-evaluates and removes the badge. Nothing is written until Finish (D7).

### D10. Screens and Progress slots

- **Routes** (Home graph, type-safe, app-shell motion and predictive back): `GoalsRoute`, `GoalEditorRoute`, `GoalDetailRoute(goalId)`, `AchievementsRoute`, `AchievementDetailRoute(achievementId)`. Registered in the composition root and reached from the slots through `ProgressLink.Destination(route)` (progress-views D9).
- **`ProgressSlots.goals`** = `ProgressSlot(isShown, content)` per progress-views D9, with `content` = `GoalsSectionHost(onLink)` and its own `GoalsSectionViewModel` (the filling content owns its header and ViewModel). `isShown` emits `true` once goals have loaded (empty state "Set a goal" is content, spec); until its first emission Progress treats the slot as `Pending`. Content: "New" achievement rows for unseen achievements (D12) with a one-time celebration, then up to 3 active goals in the goals-screen order (`GoalRow`: title, progress bar, value/target, `GoalStatusPill` for pace or "2/4 this week" + streak), then "All goals" and a Create action, each calling `onLink(ProgressLink.Destination(route))`.
- **`ProgressSlots.achievementsEntry`** = `ProgressSlot` with `AchievementsEntryHost(onLink)` (count, latest achievement, "New" mark, empty text from the spec; `isShown` `true` once loaded), opening `AchievementsRoute`.
- **`RecentAchievementsSource`** = `GoalRecentAchievementsSource.observeSince(date)`: achievements with `achieved_at` local date ≥ `date` as `RecentAchievement(id, title, iconKey per goal type, achievedAt, link = ProgressLink.Destination(AchievementDetailRoute(id)))`.
- The slots and the source are bound in the Home graph composition root, replacing the `null` slots and `NoRecentAchievements`; Progress' ordering is never edited (progress-views D9).
- **Goals screen**: `LazyColumn` with Active (deadline soonest, then newest) and History (achieved, expired, abandoned by latest status instant: `achieved_at`, `deadline_day + 1`, `abandoned_at`). `PinnedActionBar` with Create goal.
- **Editor** (`GoalEditorRoute`, full screen, state in `SavedStateHandle`): type segmented row (Body hidden while `BodyGoalSource.available` is false, D11); per-type fields (exercise-master-data's `ExercisePickerSheet` returning the exercise and equipment option together, target-kind chips filtered by `GoalRules.offeredKinds`, `IntStepper` for reps, decimal field with the strict parser in the user's unit, time field m:ss / h:mm:ss for durations, period choice This week / This month / Next month / Pick a month, program and finite phase pickers, metric chips, direction choice only without baseline). A preview card from `observeDraft` shows "Now: …" or the already-met message (`DetailPopup` not needed: inline text). `PinnedActionBar` primary "Create goal", disabled with the missing field or the already-met reason as supporting text (spec, assumed explicit commit).
- **Detail**: header (title, `GoalStatusPill`), value/target/progress, pace with a `DetailPopup` explaining it ("Recent trend reaches 81.2 kg by 31 May"), `DenzLineChart` with the points, target line, the baseline→deadline straight line (dashed, branding: dash pattern as well as colour) and a deadline marker; weekly goals show a week strip (met/missed icons per week, latest 12) and current/best streak; top bar Edit target, Change deadline, overflow Abandon; expired shows pinned Extend (primary) and Abandon. Achieved/abandoned are read-only with "View achievement".
- **Archive and achievement detail**: newest first lazy list; detail shows title, value, date/time in the evidence zone, source line with a link to `LogDetailRoute(workoutId)` when the workout still exists (otherwise "Workout no longer available"), "in 6 weeks" from `created_at` to `achieved_at` (weeks below 1 year, days below 2 weeks, assumed format), and the journey chart from `JourneyPoints` (goal points from creation to `achieved_at`, always including the stored baseline and value so the chart survives removed sources). TalkBack description per spec.
- **Colours** (branding): achieved = secondary + check icon; expired and behind = error + icon + text (assumed for behind); on track = primary + icon; not enough data and abandoned = onSurfaceVariant + icon. Every pill has text and a content description.
- Layouts use the 600 dp content-width helper on tablets; all lists are lazy with stable keys and `@Immutable` row models.

### D11. Body goals before and after `body-metrics`

- `BodyGoalSource` (interface, `data.goals`): `available: Boolean`, `observeHistory(metricCode): Flow<List<BodyGoalPoint(entryId, value, measuredAt, zoneId)>>` in body-metrics' D3 order. **Explicit hook, empty until `body-metrics` fills it**: the binding here is `NoBodyGoalData` (`available = false`, empty flow). While it is bound, the editor hides the Body type, `GoalInputs` never collects body data and the recorder never sees body evidence, so no body goal can be created or achieved. The interface has a present, recorded consumer (`BodyweightSource`/`NoBodyweight` precedent); tests use a fake available source to prove body goals end to end.
- `domain.goals.BodyGoalMetric` mirrors body-metrics' codes, kinds and canonical units; the length display unit follows the distance unit (cm/in, body-metrics D4 rule, duplicated as one small mapping).
- **`body-metrics` must bind this hook** (applied next, not done in this change): bind `BodyGoalSource` to `BodyMetricsRepository.observeHistory` (mapping `BodyEntry` to `BodyGoalPoint`, `available = true`) and replace the duplicated metric constants and ranges with `BodyMetric`/`BodyUnits`/`BodyValueRules`. Its D12 row "nothing to add" must be updated through `/opsx-update` of `body-metrics` (recorded in Open Questions, the tasks' workflow follow-up and the PR). Until then the Body type is not offered (spec).

### D12. Seen and celebrated markers (device-local)

- `AchievementSeenStore` (DataStore, device preference, never synced): `achievements_seen_ids` and `achievements_celebrated_ids`, string sets capped at the newest 500 ids (assumed bound; older achievements count as seen).
- On first run of this feature, every existing achievement id is added to both sets silently (progress-views' silent milestone baseline precedent), so restoring from sync on a new device does not show dozens of "New" rows (assumed). Later synced arrivals are "New".
- The GOALS section plays one celebration per id not yet in the celebrated set and then adds it. Opening the achievement or the archive adds ids to the seen set.

### D13. Sync integration

| Code | Fields (kind, limits) |
|---|---|
| `goal` | `type`, `target_kind`, `body_metric`, `direction` code (`target_kind`, `body_metric` nullable); `exercise_id`, `option_id`, `program_id`, `phase_id` ref nullable; `min_reps` integer 1–50 nullable; `qualifier_distance_m` real 0–100,000,000 nullable; `target_value` real 0–100,000,000; `baseline_value` real 0–100,000,000 nullable; `baseline_at`, `abandoned_at` instant nullable; `period_start_day`, `deadline_day` integer 0–2,932,896 nullable; `week_first_day` integer 1–7 nullable |
| `achievement` | `goal_id` ref; `achieved_at` instant; `zone_id` text ≤ 64; `value`, `target_value` real 0–100,000,000; `baseline_value` real nullable; `source_kind` code; `workout_id`, `set_id`, `body_entry_id`, `program_id`, `phase_id` ref nullable; `set_position` integer 0–9,999 nullable; `source_name`, `program_name` text ≤ 60 nullable; `phase_name` text ≤ 40 nullable |

- Entries are added to `SyncRegistry` and `sync-types.json`. The schema ↔ registry ↔ contract checks and the generic backend tests cover them without backend code. The registry hash changes, so devices re-pull once (sync D12).
- **Convergence**: goal edits merge per field (deadline on one device, target on the other both survive, spec). Achievements converge by deterministic id and earliest evidence (D8). Partial arrival: an achievement before its goal is hidden until the goal arrives (readers join on a live goal).
- `sign-in`'s `LocalDataDetector` counts both tables by default; `portable-format` excludes them (its allowlist DTOs never include goals, spec privacy test extended, D15).

### D14. Untrusted data

- Unknown `type`, `target_kind`, `direction`, `source_kind` or `body_metric` codes: the row is kept and hidden from lists and evaluation (spec, assumed hidden like body-metrics' unknown metrics).
- Values outside D4.7 ranges or non-finite: the goal shows "Goal data not valid" and only Abandon (assumed); achievements with invalid values are hidden.
- Missing or tombstoned references (exercise, option, program, phase): the goal shows the reason from string resources and only Abandon (spec). A `deadline_day` or `period_start_day` out of range is treated as no deadline / hidden respectively.
- Evaluation is linear in rows read and bounded by 50 active goals and existing read-model bounds, so hostile synced data cannot cause unbounded work.

### D15. Konsist and checks added

| Rule | Purpose |
|---|---|
| `domain.goals`, `data.goals`, `goals.ui` are allowed packages. `domain.goals` imports only `domain..`, Kotlin and `java.time` | layout, pure domain |
| `domain.goals` never calls `Instant.now`, `LocalDate.now` or `ZoneId.systemDefault` | today and zone are inputs |
| Only `GoalWriter` calls the goal DAOs' write methods | single writer |
| `goals.ui` never imports `*Dao`/`*Entity` | no Room in UI |
| `goals..` never references `NotificationManager`/`NotificationCompat` | celebration in app only (spec) |
| No `Log.*`/`println` with `domain.goals`/`data.goals` model types (existing rule extended) | no goal or body values in logs |
| The portable-format privacy test seeds goals and achievements and asserts none appear in any shared payload | goals stay personal |

### D16. Testing approach

| Area (spec requirement) | Test type | Runs in |
|---|---|---|
| `GoalRules` (offered kinds per tracking type × convention, limits, ranges, direction, already met incl. equality), `GoalEvaluator` per type (performance kinds on records rows incl. assisted, rep max, pace conversion, option filter, warm-ups; volume periods, exercise filter, bodyweight pending; weekly counting rules; phase completion with skip, end early, skipped phase, restart; program completion; body after-creation rule), `GoalWeeks`/`Streaks` (da-DK and en-US first days, stored first day ignoring region, DST weeks, zone of log), `PaceRule` (minimum points, window edges, on track/behind, volume, completion projected end), `GoalStatusRule` (achieved first, expiry day boundary), `EvidenceOrder`, `SessionGoalDelta`, `LiveGoals`, `JourneyPoints` | Pure JUnit with fixed dates and zones (Europe/Copenhagen, America/New_York); seeded property tests: evaluation is independent of storage order; incremental memo equals fresh evaluation; recording is idempotent and earliest-evidence converges for random arrival orders | quickCheck |
| `GoalWriter` transactions (create re-check, limit, edits, abandon/undo, extend, `recordAchievement` insert/move/no-op), DAOs, `RecordsRepository.observeSets` (zone, no "Updating records"), `GoalEvaluationRepository` memo and type-gated inputs, `AchievementRecorder` (finish, discard, body entry via a fake `BodyGoalSource`, phase via a fake projection, sync-like inserts, no removal on correction), hook bindings, `AchievementSeenStore` incl. silent baseline, `GoalReferenceCheck` | Robolectric + in-memory Room + Turbine, fake `Clock`/`IdGenerator`/`DayTicker`, temp DataStore | quickCheck |
| ViewModels: editor (draft evaluation, already met, explicit direction, Body hidden, saved state), detail (autosave edits, refused target, extend/abandon undo), goals list order, slots (empty, new rows, celebration once), archive, workout goal badge and fresh-only celebration (set completed from the notification, PB and goal on one set, goals loaded after records, undo, hidden screen) | JUnit + coroutines-test + Turbine | quickCheck |
| Screens: editor per type, detail per status and type (chart, week strip), goals list, GOALS slot and ACHIEVEMENTS entry inside progress-views' fake host, archive, achievement detail (source removed), summary with filled hooks, workout set badge; light/dark, phone/tablet, 200% portrait/landscape, greyscale status check, TalkBack descriptions and announcement | Compose UI on Robolectric + Roborazzi with ATF | quickCheck |
| Sync: registry/contract checks; two-device scenarios (goal appears, concurrent target/deadline edits, abandon vs achieve, both devices detect, earlier evidence arrives, weekly goal across regions) | sync's checks and two-device harness; backend generic tests | quickCheck / `dotnet test backend` |
| Privacy: shared program file with goals and achievements present contains none | portable-format privacy test | quickCheck |
| Migration | `MigrationTestHelper` | `connectedCheck` |
| Journey: offline → create "Barbell Chest Press 8RM ≥ 100 kg" (already-met message first, then valid) → workout → 100 × 8 SET DONE → badge → finish → summary achievement → Progress GOALS "New" → archive → detail | Maestro flow (smoke tag), StrictMode clean | Local emulator (`maestro test`) |
| Performance: `LiveGoals` per set with 50 goals, evaluation of 50 goals over 100,000 rows, recorder latency after Finish, GOALS slot and archive first content | Timing tests and macrobenchmark journeys, written in `play-readiness` | at the release performance gate (`play-readiness` D15) |

## Performance

- **Main-thread impact**:
  - None from goals logic. Evaluation, draft evaluation, live goal checks, deltas and journey points run on `Dispatchers.Default` (evaluation on a single-parallelism slice). The main thread renders immutable UiState only.
  - SET DONE keeps workout-logging's path. `LiveGoals` adds microseconds to the existing background mapping pass, not to the tap. The badge celebration animates `graphicsLayer` only.
  - Lists are lazy with stable keys; charts use `designsystem.chart` (downsampled, background model building, progress-views D7).
- **Incremental evaluation**: per-goal memo keyed by the goal's input slice; type-gated sources (D6), so a logged set re-folds at most the performance goals of that key and the volume goals of that period; a body entry re-evaluates only goals of that metric.
- **Expected latency** (targets, S25 Ultra, release):
  - In-workout check: < 5 ms after the set is applied (spec), expected < 0.5 ms for 50 goals.
  - Finish → achievement recorded: < 500 ms (spec), expected < 150 ms (memo hits, one transaction).
  - Progress updates after a body entry or sync: < 300 ms (spec).
  - Editor baseline: < 300 ms after the target is entered (one key fold or one aggregate lookup), no spinner; Create stays disabled until the draft has evaluated.
  - Full evaluation of 50 goals over 100,000 rows at start: < 2 s in the background after the first frame (spec), expected < 500 ms (records' folds are O(n) per key; aggregates are shared with Progress).
  - GOALS slot, goals screen, archive with 500 achievements: first content < 300 ms; frames ≥ 95% within deadline, P99 ≤ 50 ms.
- **Memory**: evaluations hold points per goal (≤ a few hundred each); the memo is bounded by 50 active goals plus history goals shown.
- **How measured**: at the release performance gate (`play-readiness` D15). This change adds no benchmarks, profile extensions or timing tests. StrictMode in the Maestro flow and the Compose stability check for the new UiState and row models stay on every PR.

## Security

- **Secretless**: confirmed. No keys, tokens, endpoints, permissions, exported components or CI secrets. Goals and achievements sync through `sync`'s authenticated channel unchanged. No exception is requested.
- **Assets**: goals and achievement entries (personal fitness data); body goals' targets, baselines and achieved values are health data. Seen/celebrated ids in DataStore (no personal content).
- **Health-data handling**: body goals and their achievements get exactly body-metrics D14's protection: app-private Room under Android file-based encryption, auto-backup off, HTTPS, Azure service-side encryption, partition from the token's `oid` only, never in shared files (privacy test, D15), never in logs (Konsist), no notifications. The no-field-encryption position is the same one flagged there for the step-0 security review.
- **Trust boundaries**: (1) user input in the editor (strict parser, ranges, picker-limited dates); (2) rows from disk or sync written by other versions or devices (D14); (3) in-process inputs from logs, aggregates, projections and body data (validated by their owners, re-checked here).
- **Untrusted inputs**: unknown codes hidden, dangling references inert, values range-checked, bounded work. All SQL through Room parameters. Snapshot names are plain text, length-limited.
- **Authn/authz**: unchanged.

## Cost

No cost impact. No Azure resource or paid service is added. When signed in, each goal is one Table Storage entity plus a few edits, and each achievement one entity: a handful per user per month, negligible within the owner-approved dev estimate (< $1/month, azure-foundation). Pricing source: https://azure.microsoft.com/pricing/details/storage/tables/. Cheaper alternatives are not applicable.

## Risks / Trade-offs

- [`body-metrics` is applied after this change and its design says "nothing to add" for goals] → `BodyGoalSource` with an empty binding hides the Body type; the binding is a few lines in `body-metrics`, recorded here and in Open Questions for an `/opsx-update` of that change.
- [This change adds small pieces to earlier-applied changes' code (`RecordsRepository.observeSets`, the zone on record sets and the shared set celebration in records-summary; the `Projection` per-phase accessor in scheduling-calendar if missing)] → Each is additive, named here as "adds to <change>", with defaults that keep the owner's behaviour; the implementer records in the PR which were added.
- [Detection runs only while Denz runs] → Achievements carry the evidence's instant, so late recording is correct; nothing user-visible depends on background detection (no notifications).
- [Week first day fixed at creation surprises a user who changes region] → Required by "never rewrite past weeks" and keeps devices with different regions consistent. Open question whether future weeks should follow a region change.
- [Pace with a 28-day window and 3 points may flip between on track and behind on noisy body data] → Pure `PaceRule`, assumed values listed for owner review; tunable without approach change.
- [Earliest-evidence moves can change an achievement's date after it was shown] → Only when earlier real evidence arrives by sync; converges on every device; accepted.
- [No achievement removal means a typo set (within ranges) creates an achievement forever] → Ranges limit typos; listed as an open question for the owner; the schema already tolerates tombstones if removal is added later.
- [Abandon undo is a field write without sync's hold, so another device can briefly show "Abandoned"] → Converges within one sync; harmless.
- [Volume goals keep `WorkoutAggregateStore` subscribed during workouts] → Only while a volume or weekly goal exists; the store's per-write cost is one fingerprint query (progress-views D3), measured at the release performance gate (`play-readiness` D15).
- [`observeSets` re-runs its query in the background at every SET DONE, for up to 50 goals' exercises] → Room runs it off the main thread and SET DONE does not wait; unchanged sets stop at `distinctUntilChanged`, so nothing is folded again. Measured at the release performance gate (`play-readiness` D15).
- [One celebration for a set that is both a PB and reaches a goal could hide the goal] → Both badges show; the summary lists both.
- Trade-off: no stored evaluation means every device recomputes. Milliseconds of work in exchange for correctness after any edit, sync or deadline change.

## Migration Plan

- **Database**: `DenzDatabase` version +1 from the version current at apply time: `goal` and `achievement` with their indexes. Tested with `MigrationTestHelper` in `connectedCheck`. The schema convention and registry tests cover both with no allowlist entry.
- **Bindings replaced**: `NoSessionAchievements`, `NoSessionGoalProgress` (records-summary), `NoRecentAchievements` and the `null` goals/achievements slots (progress-views). `BodyGoalSource` stays `NoBodyGoalData` until `body-metrics`.
- **Preferences**: two DataStore keys created on first run with the silent baseline (D12).
- **Rollout**: existing required checks (`android-quick`, `android-assemble`, `android-device`, backend checks for the `sync-types.json` entries). No new required checks. After merge, `deploy-dev` deploys the backend allowlist; until then rows are kept with a rejection and retried automatically when the server's registry version changes (sync D12).
- **Rollback**: revert the PR. Older builds refuse the newer database version, so test devices clear app data (owner test data only, before Play release). Cloud rows of the new types stay and are ignored by older clients; summary and Progress fall back to their empty bindings.

## Open Questions

- `body-metrics` needs an `/opsx-update` to bind `BodyGoalSource` and share `BodyMetric`/`BodyUnits` (its D12 row currently says "nothing to add").
- Assumed tunable values that do not change the approach: 3 points in 28 days for pace, 50 active goals, weekly N 1–14, rep range 1–50, up to 3 goals in the GOALS section, 500-id seen cap, the "in 6 weeks" duration format, behind shown in the error colour.
- Whether a region change should move the first day of future weeks for existing weekly goals (currently fixed at creation).
- Whether the owner wants to remove an achievement earned by a wrong log entry (currently not possible).
- Whether a recurring weekly goal should ever celebrate streak milestones (currently streaks only, no achievement).

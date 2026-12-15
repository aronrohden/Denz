# Design

## Context

This change builds on unarchived changes and reuses their decisions by name without redefining them:
- `app-shell`: `DenzScaffold`, `PinnedActionBar`, `DenzTopAppBar`, `StatusPill`/`StatusIcon`, `DetailPopup` (rich tooltip or sheet), `PillRow`, `DenzIcons` (D13), undo and one-shot prompts as UiState (D4), `DenzSemanticColors` with the personal-record gold that requires an icon and description by signature (D5), `DenzMotion` tokens ≤ 300 ms and the animator-scale rule (D10), `domain.format` and `RegionalSettings` (D14), Konsist (D18), `quickCheck` (D19), StrictMode (D21), Maestro (D22), benchmarks and baseline profile (D23).
- `local-user-settings`: Hilt and the application scope (D9), `domain.units` (D8), the user/device preference split (D5), the Settings screen composed in code (D10), the 600 dp content-width helper (D10).
- `exercise-master-data`: `domain.exercise` (`TrackingType`, `MetricSet`, `WeightConvention`, `LoadRules.betterDirection`, unknown codes preserved, D9), the effective PB threshold per option computed in `ExerciseRepository` (D9), the Settings Planning section with "PB minimum reps (default)" (D13).
- `workout-logging`:
  - `domain.workout` (`StatusRules`, `VolumeRules`, `WorkoutEdit` incl. `Finish`/`Unfinish`, `MinimalPb`, `HistorySummary`), D6, D7, D13;
  - `HistoryReader.observe(keys, excludeWorkoutId)` (D7), whose rows already carry the set id, `completed_at`, entry and set positions and the `tracking_type`/convention copies; `ActiveWorkoutStore` with `active` and `events` (`SetCompleted`, `SetUndone`, `Finished`) (D5, D15), `WorkoutWriter`;
  - `BodyweightSource` + `NoBodyweight` (D13), the untrusted-data rules (D16), routing `logDestination`, `afterFinishDestination(workoutId)` (the single post-finish destination, D14) and the root-`NavHost` routes `WorkoutRoute`/`LogDetailRoute` (D10, D14);
  - the progress strip (D10), the `set_done_haptics` device preference and `performHapticFeedback(CONFIRM)` (D10, D17);
  - the dependency note that `records-summary` replaces `MinimalPb`'s call sites.
- `body-metrics` (applied later): its D12 expects "the body-metrics card only if due slot in the summary's UiState" and fills it with `WeighInCard`, `BodyEntrySheetHost` and `WeighInReminderRepository.cardState`; it also binds `BodyweightSource`.
- `goals-achievements` (applied later): fills the hooks (D11) with `GoalSessionAchievementsSource` and `GoalSessionProgressSource`, and folds `HistoryReader` rows with `RecordTimeline.fold` for performance goals (D3, D4).
- `progress-views` (applied later): uses `RecordsRepository.observeTimelines`, `records.ui` and `domain.comparison`, and adds larger items to `ComparisonCatalogue` (D10).

See proposal.md (Why) and `specs/personal-records`, `specs/workout-summary` for the required behaviour.

Constraints that shape the approach:
- **Derived only.** Records are never facts. Every value must equal a full recalculation from current logs and thresholds, after edits, discards, sync arrivals and threshold changes.
- **SET DONE < 50 ms** (workout-logging). New-record detection must add < 5 ms and never run on the main thread.
- **Size.** Up to 100,000 completed set rows over 10 years, about 300 exercise/option keys (assumed). One key rarely exceeds 5,000 rows.
- **Earlier changes are applied first.** `workout-logging` code exists when this change is applied. Later consumers are not yet built, so hooks must cost nothing until filled.

## Goals / Non-Goals

**Goals:**
- One pure `domain.records` engine that every consumer uses: the workout screen, the summary, the log detail, and later `progress-views` and `goals-achievements`.
- One record "timeline" per exercise and option that answers current records, records as of any point, and the new records of any workout with the same fold.
- No new table, migration or sync entry. An in-memory memo is the only cache.
- A summary screen built only from existing shared components and the existing logs.

**Non-Goals:**
- No persisted records cache table (D6 explains why; it can be added later without behaviour change).
- No new settings, notification or background job.
- No records list or history screen and no charts (`progress-views`).
- No new dependency.

## Decisions

### D1. Dependencies and lean-architecture justification

No new dependency.

| Need | Provided by | Status |
|---|---|---|
| Log reads | Room through `workout-logging`'s `HistoryReader` | Platform, exists |
| Celebration animation | Compose `Animatable` / `animate*AsState` with `DenzMotion` tokens | Platform, exists |
| Haptics | `View.performHapticFeedback` (`CONFIRM`, `LONG_PRESS`), no permission | Platform |
| Announcements | Compose semantics `liveRegion` | Platform |
| Plural comparison names | Android `plurals` resources | Platform |

Deliberately not added: a confetti or Lottie animation library (flashy, a dependency, and against "fast, not flashy"), `Vibrator` patterns (would need the `VIBRATE` permission), and a records table (D6).

### D2. Package layout additions

```
dk.rohden.denz.domain.records     pure: RecordKey, RecordType, RecordValue, RecordSet (input row), RecordRules
                                  (types per tracking type + convention, qualification, comparison), Epley,
                                  Pace, RecordTimeline (fold, current, asOf, eventsOf), LiveRecords (overlay of
                                  the active workout), SessionRecords (new records of one workout)
dk.rohden.denz.domain.comparison  pure: ComparisonItem, ComparisonCatalogue, ComparisonChooser
dk.rohden.denz.data.records       RecordsRepository (memo, observeTimelines, observeSessionRecords,
                                  status), RecomputeStatus
dk.rohden.denz.data.summary       hook interfaces + empty bindings: SessionAchievementsSource,
                                  SessionGoalProgressSource, SummaryBodyCardSource
dk.rohden.denz.records.ui         shared record UI: RecordTexts (formatting to strings), ComparisonTexts
                                  (catalogue id -> plurals), PbBadge, RecordsTooltipContent,
                                  UpdatingRecordsPill, CelebrationModifier
dk.rohden.denz.summary.ui         WorkoutSummaryRoute/Screen/ViewModel, SummaryUiState, SummarySections
                                  (pure ordering + never-empty rule), VictoryList, StatsBlock, VolumeBlock
dk.rohden.denz.workout.ui         (exists) PB line, badge, celebration and tooltip use records
dk.rohden.denz.logdetail.ui       (exists) + Summary action
dk.rohden.denz.settings.ui        (exists) Planning row shows recompute progress
```

- `domain.records` is used by workout, summary and log detail now, and by `progress-views` and `goals-achievements` later. `domain.comparison` is used by summary now and `progress-views` later. Both meet the "shared by 2+ features" rule and import only `domain..` (exercise, workout, units), Kotlin and `java.time`.
- `records.ui` holds the record composables and texts shared by `workout.ui` and `summary.ui` (and later `progress-views`), so record wording is defined once.
- `domain.workout.MinimalPb` and the PB part of `HistorySummary` are deleted (D8).

### D3. Record model and rules (`domain.records`, pure)

- **Key**: `RecordKey(exerciseId, optionId)`. Input rows are `RecordSet(setId, workoutId, startedAt, completedAt?, entryPosition, setPosition, trackingType, convention, reps?, weightKg?, durationS?, distanceM?)`, already filtered to completed working sets with in-range values (D5).
- **Order**: `(startedAt, workoutId, completedAt ?: +∞, entryPosition, setPosition)` (spec "What counts as a new record").
- **Record types by tracking type and convention** (`RecordRules.typesFor`):

| Tracking type | Convention | Record types | Better | Qualifies when |
|---|---|---|---|---|
| Reps × Weight | total, per hand, single, stack | `HEAVIEST` (weight, with reps), `E1RM`, `REPS_AT_WEIGHT` | higher | `HEAVIEST`, `E1RM`: reps ≥ min reps; `E1RM` also 1 ≤ reps ≤ 12; `REPS_AT_WEIGHT`: any |
| Reps × Weight | weighted | `HEAVIEST` (added weight), `REPS_AT_WEIGHT` | higher | as above |
| Reps × Weight | assisted | `LEAST_ASSISTANCE` (with reps), `REPS_AT_WEIGHT` (same assistance) | lower weight, higher reps | reps ≥ min reps for `LEAST_ASSISTANCE` |
| Reps × Weight | bodyweight | `MOST_REPS` | higher | any |
| Reps | – | `MOST_REPS` | higher | any |
| Duration | – | `LONGEST_DURATION` | higher | duration > 0 |
| Distance | – | `LONGEST_DISTANCE` | higher | distance > 0 |
| Distance + Duration | – | `LONGEST_DISTANCE`, `FASTEST_PACE` | higher; pace lower | pace: distance ≥ min distance (or > 0) and duration > 0 |
| Weight + Distance | any weight convention | `HEAVIEST_AT_DISTANCE` (weight, with distance) | higher | distance ≥ min distance (or > 0) |
| unknown code | – | none | – | – |

- Direction for weights comes from `LoadRules.betterDirection` (assisted = lower), so the rule table has one source of truth with workout-logging.
- **Epley**: `e1rm = w × (1 + r / 30)`, `r = 1` gives `w`. Computed in the entry scale (per hand stays per hand). Choice recorded as assumed: Epley is the most widely used, monotonic in reps and weight, and simple to explain; the 1–12 rep window avoids the formula's known over-estimation at high reps.
- **Pace**: `durationS / distanceM` in seconds per metre, displayed per km or per mi (D9). Lower is better.
- **Comparison**: strictly better with an epsilon of 1e-6 in canonical units, so a tie is never new. `REPS_AT_WEIGHT` buckets weights to 0.001 kg (assumed) so 62.5 kg typed twice is one bucket.
- **Main record** shown on the PB line per tracking type: `HEAVIEST` / `LEAST_ASSISTANCE` / `MOST_REPS` / `LONGEST_DURATION` / `LONGEST_DISTANCE` / `HEAVIEST_AT_DISTANCE`. `REPS_AT_WEIGHT` is never the main record.

### D4. Timeline: one fold answers every question (`RecordTimeline`)

- `RecordTimeline.fold(key, rows, thresholds)` walks the ordered rows once and keeps the running best per type (plus a `weightBucket → maxReps` map). Every row that is strictly better than the running best emits a `RecordEvent(type, value, previous?, setId, workoutId, order)`. The first value per type emits an event with `previous = null` (baseline). Cost: O(n) time, O(events + weight buckets) memory.
- Questions it answers:
  - `current()`: the last event per type (and the reps-at-weight map) → the PB line, the tooltip, `progress-views`.
  - `asOf(order)`: the last event per type before a point → "was 80 kg × 5" on the summary.
  - `eventsOf(workoutId)` filtered to `previous != null` → the new records of a workout (`SessionRecords`), best per type per key (spec "Best new value per type").
- A tie, a baseline and a warm-up can therefore never produce a victory by construction, and a correction of any earlier log changes later workouts' victories after the next fold (spec "Summary follows log changes").
- Thresholds are an input of the fold, not a filter afterwards, so a threshold change is a refold of the affected keys with no query.

Alternative considered: storing a "was PB" flag per set at SET DONE time. Rejected: it is derived data that goes stale after any edit, discard, sync or threshold change, which the spec forbids.

### D5. Reading logs

- Finished history comes from `HistoryReader.observe(keys, excludeWorkoutId)` (workout-logging D7), used unchanged. That query already selects live completed working sets of live `completed`/`auto_finished` workouts, so active workouts on any install are excluded (spec "Another device's active workout"). Its rows already carry the set id, `completed_at`, entry and set positions and the `tracking_type`/convention copies, which map one-to-one to `RecordSet`.
- **Out-of-range values** are dropped with workout-logging D16's `PlanRules` ranges. Non-finite values and rows with unknown codes are dropped. Sets whose required metric is missing are dropped by `RecordRules`.
- **The active workout** (owned by this install) comes from `ActiveWorkoutStore.active` (in memory, includes uncommitted edits). `LiveRecords` (D7) overlays it.

### D6. `RecordsRepository`: memo, recompute and status

- Application singleton in `data.records`, all work on a `Dispatchers.Default.limitedParallelism(2)` slice (assumed).
- **Memo**: `Map<RecordKey, Memo(rows, thresholds, timeline)>` for the keys currently observed. On each emission for a key, if `rows` (immutable list, structural equality) and the effective thresholds are unchanged, the timeline is reused. Every SET DONE writes `workout_set`, which re-runs the observed history query (workout-logging behaviour). Finished rows are unchanged then, so there is no refold. An entry is released when no collector observes its key any more, so the memo holds only what screens show (a workout's ~15 keys, `progress-views`' ≤ 30 recent keys plus one trend).
- **API**:
  - `observeTimelines(keys): Flow<Map<RecordKey, RecordTimeline>>` combines `HistoryReader.observe` with the effective thresholds from `ExerciseRepository` and folds changed keys only;
  - `observeSessionRecords(workoutId): Flow<SessionRecords>` reads the workout's keys and maps `observeTimelines(keys)` to `eventsOf(workoutId)`;
  - `status: StateFlow<RecomputeStatus>` = `Idle` or `Running(done, total)`, counting the keys waiting to refold.
- **Threshold change**: the global default re-emits through `ExerciseRepository`; observed keys that follow it refold from their memoized rows (no query), one key at a time with `yield()` between keys. `collectLatest` restarts the refold when the inputs change again, so rapid stepper taps on the default do not queue work. `status` is `Running` only while refolds are pending.
- **No full-history recompute**: records of keys nobody observes are not computed; they are folded when a screen first observes them. A full-history API is added only when a consumer needs one (none of the known consumers does).
- **Visible progress**: `UpdatingRecordsPill` shows "Updating records 40%" when `status` stays `Running` for more than 300 ms (assumed debounce), on the workout PB line, the summary victories and the Settings Planning row ("PB minimum reps (default)" supporting text). Previous values stay on screen until the new fold emits (spec "Previous values stay visible").
- No persistence: after a process restart the memo is empty, and the workout screen refolds its ~15 keys in a few milliseconds.

Alternative considered: a non-synced Room table of record events rebuilt in the background. Rejected for now: it needs a schema, migration, an allowlist exception to the sync-ready convention and its own invalidation rules, for a gain only measurable at full-history scale. Folding all keys of 10 years in memory meets its 3 s target (Performance). If a later consumer measures otherwise, a cache table can be added behind `RecordsRepository` without changing any behaviour.

### D7. Live detection at SET DONE (`LiveRecords`)

- `WorkoutViewModel` already maps `ActiveWorkoutStore.active` to UiState on a single `Dispatchers.Default` slice (workout-logging D5). It now also collects `observeTimelines(workoutKeys)` (keys `distinctUntilChanged`) instead of the minimal PB.
- `LiveRecords.evaluate(timelines, workout)` (pure) folds, per key, the active workout's completed working sets in order onto a copy of the timeline's running bests. Output per set: `newTypes: Set<RecordType>` and, per key, the running main record for the PB line (spec "Earlier set in this workout counts"). Cost: at most 50 sets × ≤ 3 types per key, microseconds; only keys touched by the changed edit are re-evaluated (assumed optimisation, measured).
- The flow from tap to badge: tap → `CompleteSet` applied in memory on the main thread (workout-logging, unchanged) → state emission → mapping on Default including `LiveRecords` → new UiState with `newTypes` on the set → next frame. Detection stays inside the < 50 ms SET DONE budget and does not delay the completed-set frame (it is part of the same mapping pass).
- **Celebration trigger**: `events.SetCompleted(setId)` collected in the ViewModel marks the set as "fresh". When a fresh set has `newTypes`, UiState carries `pbCelebration = PbCelebration(id, setId, types)` (app-shell D4 one-shot state). The screen plays it and calls `onCelebrationShown(id)`. Rehydration after process death, edits of older sets and sync arrivals never set "fresh", so they show the badge without celebrating. `SetUndone` and edits re-evaluate and remove the badge.
- **Haptic**: the existing SET DONE `CONFIRM` stays immediate. A new record adds one `LONG_PRESS` haptic (heavier, assumed) when the celebration starts, gated by `set_done_haptics` (assumed reuse) and the system touch-feedback setting that `performHapticFeedback` respects.
- **Accessibility**: the badge carries "New personal record, heaviest, 82.5 kilograms times 5" as a polite live region announcement.

### D8. PB line and records tooltip (replacing `MinimalPb`)

- The set row's PB text is the running main record from `LiveRecords`, formatted by `RecordTexts`. Tapping it opens a `DetailPopup` rich tooltip with `RecordsTooltipContent`: every current record of the key (e.g. Heaviest 85 kg × 5 · Estimated 1RM 99.2 kg · Most reps at 60 kg: 10), each with its date.
- `MinimalPb` and its tests are removed. Its spec scenarios (minimum reps, assisted, warm-ups) are covered by the `personal-records` tests. `IncreaseSuggestion`, `LastResultRule` and `FirstTimeRule` are unchanged.
- The equipment chip switch changes the workout keys, so `observeTimelines` re-collects for the new key (spec "Switching equipment switches records").

### D9. Record texts (`records.ui.RecordTexts`)

| Type | Example (en-US, kg/km) | Notes |
|---|---|---|
| Heaviest | "85 kg × 5" | per hand: "40 kg per hand × 5"; weighted: "+15 kg × 5" |
| Least assistance | "20 kg assistance × 8" | |
| Estimated 1RM | "e1RM 99.2 kg" | 1 fraction digit max |
| Reps at weight | "60 kg × 10" | |
| Most reps | "25 reps" | |
| Longest duration | "2:10" / "1:02:10" | m:ss below 1 h |
| Longest distance | "4.2 km" / "850 m" | metres below 1 km in km mode (assumed); miles with 2 fraction digits |
| Fastest pace | "5:00 /km" / "8:03 /mi" | |
| Heaviest at distance | "32 kg per hand · 30 m" | |

All numbers go through `domain.format` and `domain.units`; all words are string resources; TalkBack variants spell units ("kilograms").

### D10. Comparison catalogue (`domain.comparison`)

- `ComparisonItem(id, kind: MASS | DISTANCE, amount: Double /* kg or m */)`. Names are `plurals` resources mapped from `id` by `records.ui.ComparisonTexts`, used by `summary.ui` now and `progress-views` later, so the domain stays pure and names are defined once.
- `ComparisonCatalogue.items` is a Kotlin list. **Content is drafted during implementation for owner review** (assumed): at least 8 mass items from about 10 kg to 150,000 kg (for example a small car 1,300 kg, an elephant 6,000 kg, a blue whale 150,000 kg) and at least 6 distance items from about 100 m to 40,000 km (for example a football pitch 105 m, a marathon 42,195 m). Each item's value cites a source in the test fixture that pins the catalogue. `progress-views` later adds larger items for all-time totals to the same list; the chooser rule stays unchanged.
- `ComparisonChooser.choose(amount, kind, seed)` (pure):
  1. candidates with count `amount / item.amount` in [2, 20];
  2. if any, pick `candidates[abs(seed.hashCode()) % size]` with `seed = workoutId`, so a reopened summary shows the same comparison while the volume is unchanged;
  3. otherwise the item with count ≥ 1 whose count is closest to that range;
  4. otherwise none.
- Count display: one fraction digit below 10, whole numbers from 10 (assumed), via `domain.format`. The count is computed from canonical kg/m, so units change only the volume text (spec "Units follow the setting").

### D11. Hooks for later changes (`data.summary`)

| Hook | Shape | Binding here | Filled by |
|---|---|---|---|
| `SessionAchievementsSource` | `observe(workoutId): Flow<List<SessionAchievement(id, title, iconCode)>>` | `NoSessionAchievements` (empty) | `goals-achievements` |
| `SessionGoalProgressSource` | `observe(workoutId): Flow<List<SessionGoalProgress(goalId, title, before: Float, after: Float, achieved, beforeText: String? = null, afterText: String? = null)>>` | `NoSessionGoalProgress` (empty) | `goals-achievements` |
| `SummaryBodyCardSource` | `observeDue(): Flow<Boolean>` | `NoBodyCard` (false) | `body-metrics` (`WeighInReminderRepository.cardState`) |

- `before`/`after` are the goal's progress fractions (0–1) for the progress bar. The optional `beforeText`/`afterText` are the provider's formatted values ("2/4" → "3/4", "60%" → "75%"); when both are present the entry reads "2/4 → 3/4", otherwise it shows percentages from the fractions. Texts are plain text.
- `WorkoutSummaryScreen` takes a `bodyCard: @Composable () -> Unit` slot, rendered only when `bodyCardDue` is true. The Route passes an empty slot here. `body-metrics` passes its `WeighInCard` with `BodyEntrySheetHost` (its D12 "slot exists" path).
- Interfaces with an empty binding follow the `BodyweightSource`/`NoBodyweight` precedent: each has a present, recorded consumer, and tests use fakes to prove the summary layout with achievements, goal progress and the card.

### D12. Summary screen

- **Route**: `WorkoutSummaryRoute(workoutId: String, fromFinish: Boolean)`, a root-`NavHost` destination like `WorkoutRoute` (no navigation bar, own `DenzScaffold`, app-shell transitions and predictive back).
- **Finish**: this change repoints workout-logging's `afterFinishDestination(workoutId)` (its D14, the single post-finish destination) from `LogDetailRoute(workoutId)` to `WorkoutSummaryRoute(workoutId, fromFinish = true)`; the workout screen already navigates there with `WorkoutRoute` popped. The finish undo prompt, which workout-logging shows on that destination, lives in the summary's UiState (app-shell D4). Undo applies the existing `Unfinish` edit through `ActiveWorkoutStore`/`WorkoutWriter` and replaces the summary with `WorkoutRoute(id)`.
- **Done / back**: pop the summary, which returns to the destination the workout was opened from (workout-logging D10), or Home after a deep start (assumed).
- **`WorkoutSummaryViewModel`** combines on `Dispatchers.Default`:
  - the workout's three tables (the same observation `LogDetailViewModel` uses, `workout_id` indexed);
  - `RecordsRepository.observeSessionRecords(workoutId)` and `status`;
  - `VolumeRules.volume` with `BodyweightSource`, total distance, `ComparisonChooser`;
  - the three hooks; units and `RegionalSettings`.

  It emits one immutable `SummaryUiState`.
- **Stats** (pure helpers): duration = `finished_at − started_at`, or for `auto_finished` the latest `completed_at` minus `started_at` (fallback `finished_at`, assumed); exercises done = entries with ≥ 1 completed working set; sets = completed working / all working sets; the strip reuses workout-focus's progress strip in a read-only mode (no tap, drag or sheet) with its merged TalkBack description.
- **Sections** (`SummarySections.order(state)`, pure, JVM-tested): review note → victories (PBs, achievements, goal progress) → stats → volume/distance with comparison → body card. Lead rule when there are no victories: goal progress, else volume, else "Workout done" with stats; no completed sets → "No sets logged". This function is the single place of the never-empty rule.
- **Layout**: `LazyColumn` inside the 600 dp content-width helper (centred on tablets, assumed), keyed items with stable `@Immutable` models. `PinnedActionBar` with Edit log (tonal) and Done (filled). PB entries use `PbBadge` (gold from `DenzSemanticColors`, trophy icon, text).
- **Discarded**: when the workout flow emits nothing (tombstoned), UiState becomes `Discarded` with the message and Done only.
- **Log detail**: `LogDetailScreen`'s top bar gains a Summary action (`DenzIcons` trophy-style icon with label and long-press tooltip) for `completed` and `auto_finished` workouts. It navigates to `WorkoutSummaryRoute(id, fromFinish = false)`. The review note's Review action on the summary navigates to `LogDetailRoute(id)` and follows workout-logging's review rule (opening clears `review_pending`).

### D13. Summary celebration

- Plays only when `fromFinish` is true, the state has PB or achievement victories, and the `celebrated` flag in `SavedStateHandle` is false. The condition is checked on every state emission while the summary is shown, so an achievement that a hook provides after the summary opened still celebrates once if nothing celebrated yet. The flag is set when it starts, so rotation and process death never replay it (spec "No celebration on rotation").
- Motion: the victory header and badges scale from 0.92 to 1 with an emphasised-decelerate `DenzMotion` token (300 ms), then the gold badge outline pulses once (300 ms) and settles (200 ms): 800 ms total, built from existing tokens, each ≤ 300 ms, so app-shell's motion rule holds. In-workout badges use the scale and pulse only (≤ 500 ms).
- "Remove animations": Compose follows the animator duration scale (app-shell D10), so the animation completes instantly. A test pins this.
- Haptic: one `CONFIRM` when the celebration starts, gated by `set_done_haptics` (assumed reuse) and the system setting.
- Victory entries merge their semantics ("New personal record, Bench press, Barbell, heaviest 85 kilograms times 5, was 80 kilograms times 5").

### D14. Untrusted data

- Rows are filtered as in D5 (workout-logging D16 ranges, finite values, known codes, live parents). Options or exercises with unknown codes get no records (spec "Unknown tracking type").
- Folding is linear in rows read, and rows are bounded by the workout limits (40 × 50 per workout), so hostile synced data cannot cause unbounded work. Weight buckets are bounded by distinct in-range weights per key.
- Nothing is written, so no input reaches storage.

### D15. Konsist and checks added

| Rule | Purpose |
|---|---|
| `domain.records`, `domain.comparison`, `data.records`, `data.summary`, `records.ui`, `summary.ui` are allowed packages. The two domain packages import only `domain..`, Kotlin and `java.time` | layout, pure domain |
| `domain.records` and `domain.comparison` never call `Instant.now`, `LocalDate.now` or `ZoneId.systemDefault` | deterministic |
| `summary.ui` and `records.ui` never import `*Dao`/`*Entity` | no Room in UI |
| No class in `data.records` or `domain.records` is a Room `@Entity`, and no record type is registered in `SyncRegistry` | records never stored or synced |
| `workout.ui` and `summary.ui` may import `records.ui` (shared record UI) | shared wording |
| No `Log.*`/`println` with record values (existing workout logging rule extended) | no workout content in logs |

### D16. Testing approach

| Area (spec requirement) | Test type | Runs in |
|---|---|---|
| `RecordRules` table (every tracking type × convention, thresholds, assisted direction, e1RM window, pace qualifier, weight buckets), `Epley`, `Pace`, ordering, ties, baselines | Pure JUnit with hand-built rows | quickCheck |
| `RecordTimeline` fold, `current`, `asOf`, `eventsOf`; `SessionRecords` best-per-type; `LiveRecords` incl. undo and earlier sets in the same workout | Pure JUnit + seeded property tests: the fold of all rows equals the fold of a prefix followed by the rest; `current()` equals a brute-force best over qualifying rows; no event for ties | quickCheck |
| `ComparisonChooser` (range preference, determinism per seed, fallback, none), catalogue pinned with sourced values | Pure JUnit | quickCheck |
| `RecordsRepository`: memo hit on unchanged rows, refold on edit, discard/restore, threshold change without query, `status` progress during refolds, restart on new input, memo released without collectors; `HistoryReader` rows mapped to `RecordSet` | Robolectric + in-memory Room + Turbine, fake `ExerciseRepository` thresholds, fake `Clock`/`IdGenerator` | quickCheck |
| `WorkoutViewModel` (PB line from records, badge, fresh-only celebration, undo, equipment switch, updating pill) and `WorkoutSummaryViewModel` (stats, auto-finished duration, volume and comparison, hooks with fakes incl. goal progress texts, discarded state, finish undo, `celebrated` saved state, late achievement) and `SummarySections` | JUnit + coroutines-test + Turbine with fakes; pure JUnit for sections | quickCheck |
| Screens: summary (victories, none, nothing completed, review note, body card slot with a fake card, tablet, light/dark, 200% portrait/landscape), PB badge and tooltip on the workout screen, log detail Summary action, Settings Planning progress; TalkBack descriptions and announcements; greyscale check that PB meaning is never colour alone | Compose UI on Robolectric + Roborazzi with ATF | quickCheck |
| Celebration: plays once, skipped on rotation, instant with animator scale 0, haptic gated by the setting | Compose tests with a controlled clock and animator scale; Robolectric view haptic assertion | quickCheck |
| Sync: two devices, the tablet receives a record-setting log and shows the same record; no record field in uploads | sync's two-device harness and registry check | quickCheck |
| Journey: offline → workout → PB set → badge → finish → summary → Edit log → correct the set → summary updates → Done; reopen the summary from the calendar's log detail | Maestro flow (smoke tag), StrictMode clean | CI `android-device` |
| Performance: detection timing, single-key fold over 5,000 rows, fold of all keys over 100,000 rows, summary open and celebration frames | JVM micro-timing tests (generous bounds) and macrobenchmark journeys | quickCheck / nightly |

## Performance

- **Main-thread impact**:
  - None from records. Folding, live evaluation, session records, comparison choice and summary mapping run on `Dispatchers.Default`. The main thread renders immutable UiState only.
  - SET DONE keeps workout-logging's path. `LiveRecords` adds microseconds to the existing background mapping pass, not to the tap.
  - The celebration animates `graphicsLayer` scale and an outline alpha only (no relayout), on at most the visible badges.
  - The summary list is lazy with stable keys. Its first frame needs no I/O: the transition starts at once, and content arrives from indexed reads within it.
- **Expected latency** (targets, S26 Ultra, release):
  - New-record detection: < 5 ms after the set is applied (spec), expected < 0.5 ms. The badge is on screen in the same frame as the completed set (< 50 ms SET DONE budget).
  - One key's fold over 5,000 rows: < 20 ms (expected about 2 ms).
  - Threshold change for observed keys: < 50 ms with no query.
  - Folding all keys over 100,000 rows and about 300 keys: < 3 s on a background thread (expected about 0.5 s of folding). This bounds any consumer that observes many keys; no consumer in this change does.
  - Summary first content < 300 ms after Finish (spec), expected < 100 ms: about 6 indexed queries for one workout and the workout's keys' history.
  - Frames during the celebration and summary scroll: the app-wide target (≥ 95% within deadline, P99 ≤ 50 ms).
- **Memory**: timelines hold events and weight buckets, not rows. The memo keeps the last row list per observed key only while observed (released when no collector remains); the observed keys' timelines stay well under 1 MB.
- **How measured**:
  - JVM micro-timing tests in `quickCheck`: `LiveRecords` per set with 5,000 history rows, fold over 5,000 rows, fold of all keys over 100,000 generated rows (generous bounds to avoid flakiness);
  - Macrobenchmark journeys: a trace section from SET DONE to the frame with the badge, finish → summary first content, and frame timing during the celebration and summary scroll, with the nightly 10% regression alert;
  - the baseline profile extended with the summary screen and the records tooltip;
  - StrictMode in the Maestro flow and the Compose stability check for `SummaryUiState`, the record models and the extended `WorkoutUiState`.

## Security

- **Secretless**: confirmed. No keys, tokens, endpoints, permissions or CI secrets are added. No exception is requested.
- **Assets**: derived record values and summaries of workout logs (training data, health-adjacent). They exist only in memory and are never stored, exported or synced.
- **Trust boundaries**: (1) logs read from Room, possibly written by sync from other versions or devices; (2) thresholds from master data; (3) hook data from later changes (in-process).
- **Untrusted inputs**: rows are re-validated before folding (D14); unknown codes yield no records; computation is bounded. Hook text is shown as plain text.
- **Privacy / logging**: no record value, exercise name or comparison is written to logcat or crash data (Konsist, D15). Haptics need no permission (`performHapticFeedback`, no `VIBRATE`).
- **Authn/authz**: unchanged. Nothing new crosses the device boundary.

## Cost

No cost impact. No Azure resource, paid service or new synced data is added. Records are computed on the device. Cheaper alternatives are not applicable.

## Risks / Trade-offs

- [The in-memory memo is lost on process death, so the first open after a restart refolds] → A workout's ~15 keys refold in milliseconds.
- [Every SET DONE re-runs the observed history query (workout-logging behaviour), so records see frequent emissions] → Structural equality on finished rows makes them memo hits with no refold. Measured by the detection benchmark.
- [Epley over 1–12 reps and "ties are not records" may differ from the owner's expectations] → Pure, isolated rules in `RecordRules`, listed as assumed in the PR for owner review. A change is a one-line rule plus tests.
- [Records within the same workout change the PB line between sets, unlike the minimal PB] → Intended (assumed): the next set shows the bar to beat. Listed for owner review.
- [A correction of an old log can remove a victory from a later summary] → Intended: records are derived and the summary always matches the current logs (spec).
- [Floating-point weights could split a reps-at-weight bucket] → 0.001 kg buckets and an epsilon comparison, covered by property tests with values entered in lb.
- [Comparison content may be inaccurate or unfunny] → Drafted with sources and reviewed by the owner in the PR. The chooser is independent of the content.
- [Reusing "Haptic feedback on set done" for celebrations surprises a user who wants one but not the other] → Assumed for owner review. A separate device preference can be added later without changing the approach.
- [`goals-achievements` and `body-metrics` need different hook shapes] → The hooks are small and owned by this change and already carry the known needs (goal progress texts for `goals-achievements`, the due flow and card slot for `body-metrics`); any further difference is adjusted through `/opsx-update` of the later change, and the summary layout tests use fakes.
- [The 3 s bound for folding all keys is only estimated] → Measured by the 100,000-row timing test. If a later consumer that observes many keys misses it, a persisted cache can be added behind `RecordsRepository` with no behaviour change.
- Trade-off: no stored records means every device folds its own logs. This costs milliseconds and guarantees correctness after any edit, sync or threshold change.

## Migration Plan

- **Database**: no change. No migration and no schema version bump.
- **Code replacement**: `MinimalPb` is removed and its call sites use `RecordsRepository`/`LiveRecords`. `afterFinishDestination` returns the summary route instead of the log detail. The log detail gains the Summary action.
- **Rollout**: existing required checks (`android-quick`, `android-assemble`, `android-device`). No backend or infrastructure change, no new required checks.
- **Rollback**: revert the PR. With no stored data, an older build works on the same database with no data loss; it shows the minimal PB and opens the log detail after finishing again.

## Open Questions

- Comparison catalogue content and its count display (one fraction digit below 10): drafted during implementation, owner review.
- Assumed tunable parameters that do not change the approach: the e1RM rep window 1–12, the 300 ms progress debounce, the 500 ms and 800 ms celebration lengths, the `LONG_PRESS` in-workout haptic, the [2, 20] comparison range, metres below 1 km.
- Whether the owner wants a separate "Haptics on records" device setting instead of reusing "Haptic feedback on set done".

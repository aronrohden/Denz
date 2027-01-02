# Design

## Context

This change builds on unarchived changes and reuses their decisions by name without redefining them:
- `app-shell`: `DenzScaffold`, `PinnedActionBar`, `DenzTopAppBar`, `StatusIcon`/`StatusPill`, `DetailPopup` (rich tooltip or sheet), `DenzIcons` (D13), `DenzSemanticColors` with the personal-record gold that requires an icon and description (D5), `DenzMotion` tokens and the animator-scale rule (D10), `domain.format` and `RegionalSettings` with `firstDayOfWeek` (D14), the Route/Screen split and UiState rules (D4), Konsist (D18), `quickCheck` (D19), CI jobs (D20), StrictMode (D21), Maestro (D22), benchmarks and baseline profile (D23).
- `local-user-settings`: Hilt and the application scope (D9), `domain.units` (D8), `DevicePreferencesRepository` (DataStore, D5), the 600 dp content-width helper (D10).
- `exercise-master-data`: `ExerciseRepository` (exercises incl. archived, options, the three tag columns and the tag compaction display mapping, effective PB thresholds, D3/D8/D9), `MuscleGroupRepository` (incl. archived, `default_key`), `EquipmentRepository` names, `domain.exercise` (`TrackingType`, `WeightConvention`, `LoadRules`, unknown codes preserved).
- `scheduling-calendar`: `ScheduleRepository.observeProjections(horizon)` (the shared flow, D7) with occurrence statuses `DONE`/`SKIPPED`/`MISSED`/`TODAY`/`PLANNED`/`REST` (D6), `DayTicker.today` (D10), `WorkoutLoggingBridge.observePerformedInRange` and `Performed` with its optional `OccurrenceKey` (D11).
- `workout-logging`: the four log tables and their indexes (D3, D22), `VolumeRules.volume(workout, bodyweightAt)` with `LoadRules.load(entered, bodyweight?)` (reps × load over `reps_weight` sets, assisted clamped at 0, warm-ups count, assumed there) and `BodyweightSource.observeLookup()`/`BodyweightLookup.asOf(instant, zone)`/`NoBodyweight` (D13), the untrusted-data rules (D16), `LogDetailRoute` in the root `NavHost` (D10, D14), the read-only DAO access rule (only `WorkoutWriter` writes, D21).
- `records-summary`: `domain.records` (`RecordKey`, `RecordType`, `RecordRules` incl. qualification and `E1RM` window, `Epley`, `Pace`, `RecordTimeline` with `current()`, `asOf`, `eventsOf(workoutId)` and `RecordEvent(previous?)`, D3/D4), `RecordsRepository.observeTimelines(keys)` and its memo, over `RecordDao`'s completed working sets of finished workouts (D5, D6), `records.ui` (`RecordTexts`, `PbBadge`) (D2, D9), `domain.comparison` (`ComparisonItem`, `ComparisonCatalogue`, `ComparisonChooser.choose(amount, kind, seed)`, item names as `plurals` resources mapped from `id` in `records.ui`'s `ComparisonTexts`) (D10).
- `home-current`: `ProgressHost(content)` slot replacing `ProgressPlaceholder` (D3), the `HorizontalPager` with nested scrolling where children that consume horizontal drags win (D3), one selected view at a time on every device, tablets included (D3), `domain.bodymap` (`BodyRegion`, `Emphasis`, `MuscleRegions`, `BodyMapLevels`) and `designsystem.bodymap.BodyMap` (D5, D6), `muscleGroupEditorDestination()` in the Home graph (D8).
- `body-metrics` and `goals-achievements` (written in parallel, applied later): consumers of the slot contract (D9), of `designsystem.chart` (D7) and, for `goals-achievements`, of `WorkoutAggregateStore`/`AggregateSnapshot` and `WeekWindow`/`PeriodWindow` (D3, D4). `body-metrics` D12 expects "a BODY section slot fed by its ViewModel" for its `observeBodySection(now): Flow<BodySectionModel>` and stateless `BodySection`, and adds Vico "only if `progress-views` has not already added it"; this change adds it.

**Adds to earlier changes** (small, additive, in owned code): `home-current` (`Emphasis.MEDIUM` and its `BodyMap` drawing, D5), `home.ui` (a `progressContent` parameter on `HomeRoute`, D8), `records-summary` (larger `ComparisonCatalogue` items with their names, D8; a read-only `RecordTimeline.events` accessor, D6).

See proposal.md (Why) and `specs/progress-insights` for the required behaviour.

Constraints that shape the approach:
- **Derived only.** Nothing computed here is a fact. Every value must equal a recalculation from current logs, plans, tags, thresholds and bodyweight, after edits, discards and sync.
- **Size.** 10 years ≈ 2,000 finished workouts, 100,000 set rows, about 300 exercise/option keys (records-summary sizing).
- **Second page of the launch screen.** Progress sits next to Current in Home's pager. It must not slow cold start and must have values by the time the user swipes.
- **Gestures.** Home swipes sideways between Current and Progress; charts must never fight it.
- **Layer rules** (app-shell D3): no feature imports another feature's `ui`; cross-feature UI wiring happens in the composition root (`navigation`).

## Goals / Non-Goals

**Goals:**
- One shared, incremental, in-memory aggregate of finished workouts that serves THIS WEEK, TRENDS, FUN and the trends list, loaded newest first so recent sections are ready early.
- Pure, tested rules for week windows, muscle attribution, levels, consistency, trend metrics, downsampling, highlights and milestones.
- One shared chart style and chart composable on Vico, reused by `body-metrics`.
- A small slot contract so `goals-achievements` and `body-metrics` add content without editing Progress' ordering rules.

**Non-Goals:**
- No new Room table, migration, synced entity or backend change. One device-local DataStore pair per milestone kind is the only stored state.
- No persisted aggregate cache (D4 explains why; it can be added behind the repository later).
- No zoom or free scrolling in charts, no chart export or sharing.
- No changes to record rules, the comparison chooser, the volume rule or schedule rules.

## Decisions

### D1. Dependencies and lean-architecture justification

| Need | Provided by | Status |
|---|---|---|
| Line charts with axes, point markers, press/drag inspection, theming | **Vico** (`compose-m3` artefact, Apache 2.0, latest stable 3.x pinned in the version catalog at apply time) | **Approved by the owner** (brief section 0); added here |
| Pager-safe gestures | Compose `pointerInput` / `detectHorizontalDragGestures` | Platform |
| Body map | `designsystem.bodymap.BodyMap` | Exists (home-current) |
| Accent-insensitive search | `java.text.Normalizer` | JDK |
| Milestone flags | DataStore through `DevicePreferencesRepository` | Exists |
| Tablet list-detail | Compose `Row` with the adaptive window info already used by app-shell D7 | Platform |

**Why Vico** (lean-architecture justification): the trend chart needs locale-formatted axes with adaptive label spacing, per-point markers (record shape), press-and-drag inspection, theming from Material 3, model updates off the main thread and diff animations. Building that on `Canvas` is several hundred lines of hit-testing, axis layout and label collision code that would need its own tests. Vico is Compose-native, actively maintained, Apache 2.0, already approved, and shared with `body-metrics`' history chart and mini trend, so it is used by two features. Alternatives considered: custom `Canvas` charts (most code, weakest accessibility and label handling), MPAndroidChart (View-based, needs `AndroidView` interop, no longer actively developed), and smaller Compose chart libraries (less mature APIs, fewer releases). No other new dependency.

### D2. Package layout additions

```
dk.rohden.denz.domain.progress   pure: WeekWindow, PeriodWindow (week, month, all), MuscleShares (P 1.0, S 0.5, T 0.25),
                                 MuscleVolume (attribute + set counts), VolumeLevels (thirds -> Emphasis),
                                 Consistency (occurrences + performed -> ratio, segments, extra), TrendMetric
                                 (per tracking type + convention table, record-type mapping), TrendSeries (rows ->
                                 per-workout points + markers), RangeFilter, Downsample, Highlights (events ->
                                 entries), Milestones (ladders, last/next, crossing), FunTotals, TrendSummary,
                                 ProgressLink (pure link targets)
dk.rohden.denz.domain.bodymap    (exists) Emphasis gains MEDIUM between LIGHT and STRONG
dk.rohden.denz.data.progress     ProgressSetReader (read-only DAO queries), WorkoutAggregateStore (memo, newest-first
                                 load, fingerprints), ProgressRepository (snapshot, week, periods, keys),
                                 TrendRepository (observeTrend(key)), MilestoneStore (DataStore keys),
                                 RecentAchievementsSource + NoRecentAchievements
dk.rohden.denz.designsystem      + chart/DenzChartPalette, chart/DenzChartModel (immutable input),
                                 chart/DenzLineChart (interactive), chart/DenzMiniChart (static),
                                 chart/ChartAxisFormatters, chart/ChartSemantics
dk.rohden.denz.progress.ui       ProgressRoute/ProgressView/ProgressViewModel/ProgressUiState, ProgressSlots,
                                 sections (Highlights, ThisWeek, ConsistencyStrip, Trends, Fun,
                                 MilestoneCard), HighlightsSheet, MuscleListSheet, TrendsRoute/Screen/ViewModel
                                 (list + list-detail), TrendDetailPane/ViewModel, TrendTexts
dk.rohden.denz.navigation        (exists) Home graph: trend destinations, ProgressSlots wiring (composition root)
```

- `domain.progress` and `data.progress` are used by Progress now and by `goals-achievements` later (volume goals per period, the achievement journey chart reads `TrendRepository`) (assumed consumer). Both meet the "shared by 2+ features" rule. `domain.progress` imports only `domain..` (records, exercise, workout, units, bodymap), Kotlin and `java.time`.
- `designsystem.chart` is used by `progress.ui` and `body-metrics`' history and `BodySection`, has no feature knowledge, and is the only package that imports Vico (Konsist, D12).
- `Emphasis.MEDIUM` is added as home-current D5 foresaw. Home's target map keeps using `LIGHT` and `STRONG` only.

### D3. Read model and incremental aggregation (`data.progress`)

**Lean reads** (`ProgressSetReader`, read-only Room queries on workout-logging's tables, `Dispatchers.IO` via Room):
1. `observeFingerprints(): Flow<List<WorkoutFingerprint>>`: one row per live finished workout (`state` in `completed`/`auto_finished`): `id`, `started_at`, `zone_id`, `fingerprint` = `SUM(local_revision)` plus the row count of each of the three log tables (the log, its exercises, its sets), tombstoned rows included (`GROUP BY workout_id` on the indexed column). Every local write, deletion and changing sync merge raises a row's `local_revision`, and an inserted row raises the count, so each change gives a new fingerprint. `updated_at` is not used: sync stores `MAX(updated_at, row.latestTime())`, so a merged edit older than the local row would leave it unchanged. About 2,000 rows for 10 years. Room invalidation re-runs it when any of the three tables changes.
2. `readSets(workoutIds)`: lean rows of live completed sets of those workouts (`workout_id`, `exercise_id`, `option_id`, `tracking_type`, `convention` copies, `kind`, `reps`, `weight_kg`, `duration_seconds`, `distance_m`), in batches of 200 workouts (assumed).
3. `observeKeyRows(key)`: the same lean rows plus `started_at`, `zone_id`, `set_id`, `completed_at` and positions for one `RecordKey`, for trends (D6).

These are read-only queries on workout-logging's tables and existing indexes (`workout_id`, `exercise_id`, `started_at`). `RecordDao` is not reused for them because it returns completed working sets only, while the volume rule also counts warm-ups; records and their timelines still come only from `RecordsRepository` (which reads `RecordDao`), so record values are never recomputed here.

**`WorkoutAggregateStore`** (application singleton, `Dispatchers.Default.limitedParallelism(1)`):
- Memo: `Map<workoutId, Pair<fingerprint, WorkoutAggregate>>`. On each fingerprint emission it diffs ids and fingerprints; only new or changed workouts are re-read; removed ids are dropped. A SET DONE in a live workout changes no finished workout, so it costs one fingerprint query and no re-read.
- `WorkoutAggregate(id, startedAt, zoneId, localDate, keys: Set<RecordKey>, perExercise: Map<exerciseId, ExerciseWork(sets, workingSets, fixedVolumeKg, distanceM)>, bodyweightSets: List<BodyweightSet(exerciseId, convention, reps, enteredKg)>, distanceM)`, built by pure `domain.progress` code from validated rows (D11). `sets` counts all completed sets, `workingSets` the completed non-warm-up sets, `distanceM` the summed distance of completed sets of distance tracking types; the workout's `distanceM` is the sum over its exercises. `fixedVolumeKg` uses `LoadRules.load` exactly as `VolumeRules.volume` does for sets whose load needs no bodyweight; sets that need bodyweight are kept as compact tuples so a bodyweight change recomputes without a query. One pure function resolves an aggregate's volume with a `BodyweightLookup` (`asOf(startedAt, zone)`, unresolved → bodyweight reps and `needsBodyweight`) and is used by THIS WEEK and FUN; a property test asserts it equals `VolumeRules.volume` for the same workout. The per-exercise `workingSets` and `distanceM` cost nothing extra (the `kind` and `distance_m` columns are already read) and serve `goals-achievements`' weekly counting and per-exercise distance goals (assumed consumer, its D6).
- **Newest first**: on the first load the missing ids are read in descending `started_at` order. After each batch the store publishes `AggregateSnapshot(aggregates, coveredFrom: LocalDate?, complete: Boolean)`. Sections that need only a window (week, month, 30 days, recent keys) are ready as soon as `coveredFrom` reaches the window start; all-time FUN and milestones wait for `complete`.
- The memo stays in memory for the process lifetime (≈ 2,000 small objects, < 2 MB, assumed bound). The fingerprint flow is shared with `WhileSubscribed(5 s)`, so nothing runs while Progress is not observed (for example during a workout); re-entering Progress re-runs only the fingerprint query.
- **Warm-up**: `DenzApplication` calls `warmUp()` in the application scope on `Dispatchers.Default` after `FirstFrame.await()`, as it does for `warmBodyMap()`, so the store is filled before the user is likely to swipe. It runs at the single-parallelism slice and yields between batches, so it never competes with the Current view's mapping.

**`ProgressRepository`** combines the snapshot with `BodyweightSource.observeLookup()`, `ExerciseRepository` tags/names (incl. archived), `MuscleGroupRepository.observe()` (archived groups included), `DayTicker.today` and the caller's first day of week into `ProgressData` (week window, per-period totals, muscle volume, recent keys, all keys with last-trained dates). All mapping is pure and on `Dispatchers.Default`. `RegionalSettings` is a `designsystem` type that `data` may not import, so `ProgressRoute` reads `LocalRegionalSettings`, passes it to the ViewModel, and the ViewModel passes only the `DayOfWeek` to the repository; a region change passes the new value.

Alternatives considered: SQL `GROUP BY` aggregates per section were rejected because load depends on convention and bodyweight-in-effect per workout and attribution depends on current tags, which would push domain rules into SQL. A persisted, non-synced aggregate table was rejected for now (needs a migration, a convention allowlist exception and its own invalidation); the in-memory store meets the targets in the Performance section, and a table can be added behind `WorkoutAggregateStore` with no behaviour change.

### D4. Week, periods and consistency (`domain.progress`)

- `WeekWindow.of(today, firstDayOfWeek)` → `[start, start + 7 days)`; `PeriodWindow` adds the calendar month of today and all time. A workout's local date is `started_at` in its own `zone_id` (invalid zone → UTC, workout-logging D16), so travel never moves a past workout (scheduling rule). Today and the first day come from `DayTicker` and `RegionalSettings`, so a midnight, zone or region change re-evaluates; past weeks are never rewritten because nothing is stored.
- Only finished workouts are in the aggregate, so an active workout counts once finished (spec, assumed).
- `Consistency.of(projections, weekWindow, performedInWeek)`:
  - occurrences = session occurrences of current runs dated in the week (statuses from scheduling); `REST` ignored;
  - `planned` = occurrences except `SKIPPED` (assumed); `done` = `DONE` occurrences;
  - segments in date then calendar order: `DONE`, `MISSED`, `TODAY`, `PLANNED`, and `SKIPPED` (shown, not counted);
  - `extra` = finished `Performed` in the week (`observePerformedInRange`) whose `OccurrenceKey` is null or matches no occurrence of a current run;
  - no active program → `WorkoutsOnly(count)`; nothing planned and no workouts → `Empty`.
- Segment icons and colours reuse scheduling's status icon mapping from `schedule.ui` (shared UI, allowed import per home-current D10), so a status looks the same in the calendar, on Home and here.

### D5. Muscle volume, levels and the body map

- `MuscleVolume.of(aggregatesInWeek, tags, groups, bodyweightLookup)`:
  - per exercise: volume = `fixedVolumeKg` + bodyweight sets resolved through the aggregate volume function (D3: `asOf(startedAt, zone)`, `LoadRules.load`, assisted clamped at 0); unresolved bodyweight sets add sets only and raise `needsBodyweight`;
  - attribution through the compacted tags (exercise-master-data D8: dangling and deleted groups skipped, duplicates removed, archived included): Primary × 1.0, Secondary × 0.5, Tertiary × 0.25 (`MuscleShares`, assumed); each set adds 1 to every tagged group's set count;
  - output ordered by volume descending, then set count, then name.
- `VolumeLevels.of(muscleVolumes)`: max = highest group volume; level `STRONG` when > ⅔ max, `MEDIUM` when > ⅓, `LIGHT` otherwise; groups with sets but no volume → `LIGHT` (spec, assumed). Mapped by `default_key` through `MuscleRegions` into `BodyMapLevels`; groups without a region appear only in the list.
- `BodyMap` draws `MEDIUM` as a `primaryContainer` fill with a diagonal `primary` hatch (1 dp lines, 6 dp spacing, assumed), between home-current's `LIGHT` (container fill + outline) and `STRONG` (solid `primary`). The three levels differ by fill pattern, not only colour; a contrast unit test covers the new pair, and a greyscale screenshot proves the distinction. The hatch is drawn with the cached region paths as clip, still well below 1 ms per map.
- The section's body map is larger than Home's mini map (about 180 dp tall, assumed), with the description built from levels ("This week's volume. High: Chest, Quads. Medium: …. Low: Triceps", plural-aware strings). The list shows the top 5 groups (assumed) with `domain.format` numbers in the user's unit; "+N" opens `MuscleListSheet` (`DetailPopup` sheet) with all groups. A list row taps through to `muscleGroupEditorDestination(groupId)` (existing Home graph entry).

### D6. Trend series and metrics (`TrendRepository`, `domain.progress`)

- `TrendRepository.observeTrend(key): Flow<TrendData>` combines `observeKeyRows(key)`, the key's effective thresholds (`ExerciseRepository`), `RecordsRepository.observeTimelines(setOf(key))` and `BodyweightSource` on `Dispatchers.Default`. One key is at most a few thousand rows, read in < 50 ms.
- `TrendMetric.forKey(trackingType, convention)` (pure table, first entry default):

| Tracking type / convention | Metrics (first = default) | Value per workout | Record type for markers |
|---|---|---|---|
| Reps × Weight: total, per hand, single, stack | Estimated 1RM, Top set, Volume | best `Epley` of qualifying working sets; heaviest qualifying working weight; volume rule sum | `E1RM`; `HEAVIEST`; none |
| Reps × Weight: weighted | Top set, Volume | heaviest added weight; volume rule sum | `HEAVIEST`; none |
| Reps × Weight: assisted | Least assistance, Total reps | least assistance among qualifying sets; reps sum | `LEAST_ASSISTANCE`; none |
| Reps × Weight: bodyweight; Reps | Most reps, Total reps | most reps in a set; reps sum | `MOST_REPS`; none |
| Duration | Longest, Total duration | longest set; sum | `LONGEST_DURATION`; none |
| Distance | Longest, Total distance | longest set; sum | `LONGEST_DISTANCE`; none |
| Distance + Duration | Longest distance, Fastest pace | longest; fastest qualifying pace | `LONGEST_DISTANCE`; `FASTEST_PACE` |
| Weight + Distance | Heaviest, Total distance | heaviest qualifying; sum | `HEAVIEST_AT_DISTANCE`; none |
| unknown code | none | – | – |

- Best-of values use `RecordRules` qualification (thresholds, the `E1RM` 1–12 window, pace minimum distance) and working sets only, so a marker and its point always agree. Totals use the volume rule over all completed sets (warm-ups included, following workout-logging's assumed rule) so Progress volume equals the summary's volume.
- **Markers**: events of the mapped type from `RecordTimeline.events` with `previous != null` (no baseline), keyed by `workoutId`; a point is a record point when its workout has such an event. `RecordTimeline` keeps its event list private today; this change exposes it as a read-only `events: List<RecordEvent>` in `domain.records`, used here and by highlights (D8). Calling `eventsOf(workoutId)` for every known workout was rejected: it scans the list once per workout.
- **Range** (`RangeFilter`): 1M, 3M, 6M, 1Y, All ending today; default 6M (assumed). Range and metric live in the trend ViewModel's `SavedStateHandle` (not persisted across launches, assumed).
- **Downsampling** (`Downsample`): when a range holds more than 300 points (assumed), points are bucketed per ISO week, or per month above 1,500 points or when weeks would still give more than 300 (and per several months if needed, so that a chart never draws more than 300 points, record points included), taking the max (min for pace and assistance) for best-of metrics and the sum for totals; a bucket containing a record point keeps the record point. Typical ranges are never downsampled.
- `TrendSummary` (pure): latest value, change over range, current record (`RecordTexts`), min, max, count, record count, and the TalkBack sentence arguments (D7).
- The value list below the chart shows the range's per-workout points newest first (not downsampled), lazily, each opening `LogDetailRoute(workoutId)`.
- Pace is shown with its natural axis (lower values lower) and the label "lower is faster" (assumed).

### D7. Charts on Vico (`designsystem.chart`)

- **`DenzChartPalette`**: series colours per scheme in branding.md order (light: Kelp, Fjord, Clay, `#5A6B52`, gold `#8A6A1F`; dark: Mist, Organza, Zucchini, `#C9B98A`, gold `#D9B45A`) with a dash pattern and point shape per index (solid/circle, dashed/square, dotted/triangle, …). Organza/Zucchini are never strokes on light backgrounds. Record points use `DenzSemanticColors` gold with a diamond shape and a 1.5 dp outline (assumed), never colour alone. A unit test asserts each series colour meets 3:1 against the chart background in both schemes.
- **Vico theme**: `ProvideVicoTheme` with colours from the Denz scheme; axis labels use the theme's `labelSmall` with tabular figures; grid lines `outlineVariant`.
- **Axis formatters** (`ChartAxisFormatters`): x values are epoch days; the bottom axis formats with `RegionalSettings` short date patterns (month-day, or month-year for ranges ≥ 1 year); the start axis formats canonical values converted with `domain.units` and `domain.format` (max fraction digits per metric). Label spacing is derived from the measured widest label at the current font scale, and the vertical axis shows 5 labels, or 3 at font scale ≥ 1.5 (assumed), so labels never overlap.
- **`DenzLineChart`** (interactive, trend detail): `CartesianChartHost` with one `LineCartesianLayer` taking a list of 1..n series (series n styled by palette index: colour plus dash and point shape; Progress' trend uses one series, `goals-achievements`' journey chart adds its target and pace lines as further series), a custom point provider (small circle, record diamond), scroll and zoom disabled with the content fitted to the range, and Vico's press-and-drag marker showing date and value plus a trophy `DenzIcons` icon and "Personal record" on record points. A `Modifier.pointerInput` wrapper with `detectHorizontalDragGestures` consumes horizontal drags after touch slop and leaves vertical drags unconsumed, so the parent list scrolls and no ancestor pager or back-navigation handler receives sideways drags. Height 220 dp, 280 dp at font scale ≥ 1.5 (assumed).
- **`DenzMiniChart`** (static, for Progress rows and `body-metrics`' `BodySection`): no marker, no pointer input, no semantics children; horizontal drags fall through to Home's pager (spec "Swipe over a static chart").
- **Models**: callers pass an immutable `DenzChartModel` (series points, record flags, axis kinds; no Vico types) from their UiState. The `CartesianChartModelProducer` is remembered inside `designsystem.chart` and fed from that model in a `LaunchedEffect`, so no Route or screen imports Vico (D12); its `runTransaction` builds the model off the main thread. Model diff animations use `DenzMotion`'s component duration and are instant when the animator scale is 0.
- **Semantics** (`ChartSemantics`): the host node is `clearAndSetSemantics` with the `TrendSummary` sentence (plural-aware strings, spelled units, "kilograms"); the value list remains the item-by-item alternative.

### D8. Progress view, sections and state

- `ProgressRoute` replaces `ProgressPlaceholder` in `ProgressHost` (both Home layouts). `home.ui` may not import `progress.ui`, so `HomeRoute` gains a `progressContent: @Composable (PaddingValues) -> Unit` parameter, forwarded to `HomeScreen`'s existing one, and the Home graph in `navigation` passes `ProgressRoute` through it. `ProgressViewModel` (Hilt, Home graph root entry) combines on `Dispatchers.Default.limitedParallelism(1)` with `distinctUntilChanged` and `conflate`: `ProgressRepository` data, `RecordsRepository.observeTimelines(keys trained in the last 30 days)` (typically ≤ 30 keys) for highlights and the 5 recent keys' current main records, `ScheduleRepository.observeProjections(defaultHorizon)` (shared flow, no extra recalculation) and `observePerformedInRange(week)`, `RecentAchievementsSource`, `MilestoneStore`, units and the `RegionalSettings` passed in by `ProgressRoute` (D3).
- `ProgressUiState(sections: List<SectionState>)` where every section is `Pending`, `Hidden` or `Ready(model)` with `@Immutable` models and precomputed strings. **Ordering rule** (pure, tested): the screen renders the longest prefix of sections that are not `Pending`, skipping `Hidden`. Sections are therefore only ever appended below shown content, which is the "no jump" guarantee; slot visibility (D9) resolves within the first emission.
- `ProgressView`: one `LazyColumn` with stable keys and content types per section; section headers are text headings for TalkBack navigation. First-use state (no finished workout ever and `complete`) shows the single message and THIS WEEK's strip if anything is planned.
- **Highlights** (`Highlights.select`, pure): `RecordTimeline.events` (D6) with `previous != null` whose workout's local date is within today − 29 … today (assumed 30 days), types except `REPS_AT_WEIGHT` (assumed), latest per (key, type), merged with achievements by instant, newest first; first 5 shown, "Show all (N)" opens `HighlightsSheet`. Record entries use `PbBadge` and `RecordTexts`. Tap → `ProgressLink.Trend(key, metricFor(type), focusWorkoutId)`.
- **Trends section**: the 5 most recently trained keys (last-trained date from aggregates), names from `ExerciseRepository` (archived included), main current record via `RecordTexts`, plus "All exercises".
- **Fun** (`FunTotals`, `ComparisonChooser`): volume and distance for week, month and all time; comparison seed = `"fun-<period>-<periodStart>-<kind>"` so a comparison stays stable while its total is unchanged; uncounted bodyweight reps noted ("+ 45 bodyweight reps not counted"). Distance rows hidden when all totals are 0.
- **Comparison catalogue (adds to `records-summary`, which owns it)**: items above 150 t and above 40,000 km are added to `ComparisonCatalogue` so all-time totals stay within the chooser's readable range (assumed; for example the International Space Station, a large ship, the Moon's distance), each with a source in the catalogue's pinned fixture, drafted for owner review in this PR. The chooser rule is unchanged. The item-id → `plurals` mapping already lives in `records.ui` (`ComparisonTexts`, shared UI), so Progress uses the summary's mapping without importing `summary.ui`; each new item adds its `plurals` resource, its map entry and its fixture row.

### D9. Slot contract for goals, body and achievements

| Slot | Shape | Binding here | Filled by |
|---|---|---|---|
| `ProgressSlots.goals` | `ProgressSlot(isShown: Flow<Boolean>, content: @Composable (onLink: (ProgressLink) -> Unit) -> Unit)?` | `null` (hidden) | `goals-achievements` |
| `ProgressSlots.body` | same | `null` (hidden) | `body-metrics`: a host composable with its own ViewModel collecting `observeBodySection(now): Flow<BodySectionModel>` and rendering the stateless `BodySection` (mini trend on `DenzMiniChart`) |
| `ProgressSlots.achievementsEntry` | same | `null` (hidden) | `goals-achievements` |
| `RecentAchievementsSource` (`data.progress`) | `observeSince(date): Flow<List<RecentAchievement(id, title, iconKey, achievedAt: Instant, link: ProgressLink)>>` | `NoRecentAchievements` (empty) | `goals-achievements` |

- `ProgressSlots` is built in the composition root (`navigation`'s Home graph), the only place allowed to reference several features' UI, and passed to `ProgressRoute`. A filling change adds its composable there and its own destinations to the Home graph; it never edits Progress' ordering.
- The filling content owns its section header and its own ViewModel. `isShown` lets `ProgressViewModel` resolve `Hidden`/`Ready` for the ordering rule; a slot whose flow has not emitted is `Pending`.
- `ProgressLink` is a pure sealed type in `domain.progress`, because `RecentAchievement` in `data.progress` holds one and `data` may not import `progress.ui`: `Trend(key, metric?, focusWorkoutId?)`, `LogDetail(workoutId)`, `Destination(route: Any)` (a type-safe route the filling change registers). The Route maps it to navigation.
- The empty bindings follow the `BodyweightSource`/`NoBodyweight` and records-summary D11 precedent: each slot has a present, recorded consumer, and tests use fake slots to prove ordering and layout.

### D10. Milestones (`Milestones`, `MilestoneStore`)

- Ladders (assumed, owner review): volume 1, 5, 10, 25, 50, 100, 250, 500, 1,000 t, then every 1,000 t; distance 10, 50, 100, 250, 500, 1,000 km, then every 1,000 km. Thresholds are canonical (kg, m); display converts units ("220,462 lb").
- `MilestoneStore` (DataStore, device-local, never synced): per kind `progress_milestone_<kind>_celebrated` and `_dismissed` (highest ladder index). Absent = not baselined.
- Evaluated only when the aggregate snapshot is `complete`, so a partial load can never trigger a celebration:
  - not baselined → store the current reached index as both celebrated and dismissed (silent baseline, spec "Existing history on first run");
  - reached index > celebrated → store it as celebrated; the card shows while celebrated > dismissed; Dismiss stores dismissed;
  - totals that drop never lower the stored indexes, so a milestone is celebrated once per device.
- `MilestoneCard` at the top of FUN: trophy icon, "You've lifted 100 t in total", Dismiss; entrance scale 0.92 → 1 and a single outline pulse with existing `DenzMotion` tokens (≤ 300 ms each, records-summary D13 style), instant with animator scale 0, a polite live-region announcement, no haptic (assumed), no notification (Konsist, D12).
- FUN always shows "Last reached" and "Next: 250 t, 38 t to go" with a progress bar (`primary` on `surfaceContainerHighest`, branding fitness semantics).

### D11. Error handling and untrusted data

- Rows are re-validated as in records-summary D14 and workout-logging D16: out-of-range or non-finite values dropped, unknown tracking type or convention codes excluded from volume and trends (an unknown-code key shows the spec's "not available" message), rows whose workout or entry is missing or tombstoned ignored, invalid zones → UTC.
- Work is linear in rows read and bounded by the workout limits, so hostile synced data cannot cause unbounded work. Chart inputs are finite by construction; a range with 0 points renders no chart composable, 1 point renders a single point.
- Each optional input of `ProgressViewModel` (achievements, slots, timelines, projections) catches its own flow errors and resolves its section to `Hidden` (or keeps the last state), logged without user content. A failure of the aggregate flow keeps the last snapshot.
- A missing exercise or option for a key (deleted master data with history cannot exist because logged exercises can only be archived; synced dangling ids can) shows "Unknown exercise" and keeps its trend.
- Milestone DataStore write failure: the card stays visible and is retried on the next dismiss.

### D12. Konsist and checks added

| Rule | Purpose |
|---|---|
| `domain.progress`, `data.progress`, `designsystem.chart`, `progress.ui` are allowed packages; `domain.progress` imports only `domain..`, Kotlin and `java.time` | layout, pure domain |
| Only `designsystem.chart` imports `com.patrykandpatrick.vico..` | one chart seam |
| `progress.ui` never imports `*Dao`/`*Entity` or another feature's `ui` (except `records.ui` and `schedule.ui`, shared UI); `progress.ui` is added to the existing rule's `usersOfRecordUi` list | layer rules |
| `data.progress` calls no DAO write method and declares no `@Entity`; nothing in it is registered in `SyncRegistry` | derived only, never synced |
| `domain.progress` never calls `Instant.now`, `LocalDate.now` or `ZoneId.systemDefault` | time is an input |
| `progress..` never references `NotificationManager`/`NotificationCompat` | milestones in-app only |
| No `Log.*`/`println` with progress model values (existing logging rule extended) | no training content in logs |

### D13. Testing approach

| Area (spec requirement) | Test type | Runs in |
|---|---|---|
| `WeekWindow` (da-DK Monday, en-US Sunday, override, zone of log, DST weeks), `PeriodWindow`, `MuscleShares`/`MuscleVolume` (roles, set counts, no-volume sets, bodyweight pending/resolved, archived/deleted/dangling tags), `VolumeLevels` thirds, `Consistency` (done/missed/skipped/today/planned, extra, no program, empty), `TrendMetric` table (every tracking type × convention, unknown), `TrendSeries` (one point per workout, warm-ups excluded from best-of, totals incl. warm-ups, qualification), markers (no baseline, ties), `RangeFilter`, `Downsample` (record kept), `Highlights` (30-day edge, latest per type, excluded type, merge with achievements, limit), `Milestones` (ladders, baseline, crossing, drop, re-cross), `FunTotals`, `TrendSummary` sentences under da-DK/en-US and kg/lb | Pure JUnit with fixed dates and zones; seeded property tests: incremental aggregate equals full rebuild after random edits/removals; aggregate volume equals `VolumeRules.volume` per workout; downsampled max equals raw max | quickCheck |
| `ProgressSetReader` queries, `WorkoutAggregateStore` (diff by fingerprint, newest-first batches and `coveredFrom`, live SET DONE causes no re-read, discard, sync-like inserts and merged edits older than the local row), `TrendRepository`, `MilestoneStore` | Robolectric + in-memory Room + Turbine, fake `Clock`/`DayTicker`/`BodyweightSource` | quickCheck |
| `ProgressViewModel` (section states and ordering prefix rule, slots shown/hidden/pending with fakes, highlights, live updates on edit/tag/threshold/plan/sync emissions, units change) and trends ViewModels (metric/range in `SavedStateHandle`, focus marker, list filter and accent-insensitive search) | JUnit + coroutines-test + Turbine with fakes | quickCheck |
| Screens: every section with data/empty/first use, fake goals/body/achievements slots, highlights sheet, muscle sheet, body map levels incl. greyscale, consistency strip, trends list with pinned search, list-detail at 840 dp, trend detail for each metric family, record markers, milestone card, light/dark, phone/tablet, 200% portrait/landscape, TalkBack descriptions | Compose UI on Robolectric + Roborazzi with ATF | quickCheck |
| Gestures: swipe over `DenzMiniChart` switches Home views; horizontal drag on `DenzLineChart` moves the marker and does not switch or navigate; vertical drag scrolls | Compose UI tests with injected input inside home-current's pager fixture | quickCheck |
| Chart style: palette contrast per scheme, dash/shape per series, axis formatters (da-DK/en-US, kg/lb, km/mi), label count at font scale ≥ 1.5 | JVM unit tests + Roborazzi of the chart component | quickCheck |
| Sync: a log arriving through sync's two-device harness updates Progress; no progress value appears in uploads (registry check) | sync harness | quickCheck |
| Journey: airplane mode → Home → swipe to Progress → highlights → tap record → trend → change range → drag marker → open log detail → edit set → back, trend updated → All exercises search → Progress FUN | Maestro flow in `android/maestro/flows/progress/`, StrictMode clean | Local emulator (`node android/ci/maestro-local.mjs`) |
| Performance: generated 10-year database; aggregate cold load, incremental update, trend open, frame timing | Timing tests and macrobenchmark journeys, written in `play-readiness` | at the release performance gate (`play-readiness` D15) |

## Performance

- **Main-thread impact**:
  - None from aggregation. Reads run on Room's executors; aggregation, attribution, consistency, trends and highlights on single-parallelism `Dispatchers.Default` slices. The main thread renders immutable section models only.
  - The warm-up starts after `FirstFrame.await()` and yields between batches; cold start and the Current view are unaffected (app-shell targets hold).
  - Progress' `LazyColumn` uses stable keys and content types; a new value recomposes only its section.
  - Chart models are built in Vico's background transaction; on screen a chart draws ≤ 300 points (downsampling) with cached paths, about 1–2 ms per frame (assumed, measured).
  - Nothing runs while Progress is not observed (`WhileSubscribed`), so logging a workout pays nothing.
- **Expected latency** (targets, S25 Ultra, release, 10-year database):
  - HIGHLIGHTS, THIS WEEK and TRENDS ready within 300 ms of opening Progress after a cold start (spec); the newest batch (≈ 200 workouts, ≈ 10,000 rows) is read and aggregated in about 50–100 ms.
  - FUN all-time totals within 1 s (spec): full load ≈ 10 batches, expected 400–700 ms, mostly I/O.
  - Re-entering Progress: one fingerprint query (expected < 30 ms) and no re-read.
  - After a finished or edited workout: one re-read of that workout (< 10 ms) plus mapping.
  - Trend first content within 300 ms (spec): one key's rows (≤ 5,000) and timeline, expected < 50 ms.
  - Frames: ≥ 95% within the deadline, P99 ≤ 50 ms while scrolling Progress, swiping views, changing range and dragging the marker.
- **Memory**: ≈ 2,000 workout aggregates (< 2 MB), one trend's points while open, the records memo owned by records-summary.
- **How measured**: at the release performance gate (`play-readiness` D15). This change adds no benchmarks, profile extensions or timing tests. StrictMode in the Maestro flow and the Compose stability check for `ProgressUiState`, section models and trend models stay on every PR.

## Security

- **Secretless**: confirmed. No keys, tokens, endpoints, permissions or CI secrets are added. No exception is requested.
- **Assets**: derived summaries of training logs (health-adjacent) held only in memory; two device-local milestone indexes in DataStore (not personal content). Auto-backup stays off.
- **Trust boundaries**: (1) logs, master data and schedule rows read from Room, possibly written by sync from other versions or devices; (2) slot content from later features (in-process). Inputs are re-validated (D11), bounded and read with Room parameters; slot text is shown as plain text.
- **Dependency**: Vico is an approved, Apache 2.0, pure-rendering library with no network or storage access; it is pinned in the version catalog and covered by the repository's dependency scanning.
- **Privacy / logging**: no exercise names, values or comparisons are logged (Konsist, D12). Nothing new crosses the device boundary; nothing is synced or exported.
- **Authn/authz**: unchanged.

## Cost

No cost impact. No Azure resource, paid service or new synced data is added; all computation is on the device. Vico is free (Apache 2.0). Cheaper alternatives are not applicable.

## Risks / Trade-offs

- [Volume attribution 100/50/25% and the thirds levels may not match the owner's intuition] → Pure constants in `MuscleShares`/`VolumeLevels`, listed as assumed in the PR; a change is a constant plus tests.
- [Warm-ups count in Progress volume (following workout-logging's assumed volume rule) while best-of trends exclude them] → Keeps Progress, summary and log detail volume identical. If the owner excludes warm-ups from volume, only `VolumeRules` changes and every view follows.
- [Muscle attribution uses current tags, not tags at the time of the workout] → Logs snapshot targets, not tags (workout-logging D3). Changing a tag re-attributes history; acceptable because values are derived (spec "Changed muscle tags").
- [Cold-start aggregation competes with other startup work] → It starts after `FirstFrame.await()`, yields per batch and is measured at the release performance gate (`play-readiness` D15); if it regresses, warm-up moves to the first Progress observation.
- [In-memory aggregate is rebuilt after process death] → Newest-first loading keeps recent sections within 300 ms; a persisted cache can be added behind `WorkoutAggregateStore` without behaviour change if the release performance gate (`play-readiness` D15) misses.
- [Vico's internal gesture handling changes between versions] → Gesture behaviour is pinned by Compose input tests inside the pager fixture; the version is pinned and upgraded only with green tests.
- [Slot contract does not fit `goals-achievements` or `body-metrics` exactly] → Small and owned here; those changes adjust it through `/opsx-update`, and ordering tests use fakes.
- [Comparison catalogue additions inaccurate or unfunny] → Sourced values in a pinned fixture and owner review in the PR.
- [Silent milestone baseline hides milestones reached before the feature] → FUN still shows the last reached milestone; only the celebration is skipped (assumed).
- Trade-off: no stored aggregates means each device folds its own logs; this costs at most a second in the background after a cold start and guarantees correctness after any edit or sync.

## Migration Plan

- **Database**: no change, no migration. New read-only queries only.
- **Preferences**: two DataStore keys per milestone kind, created on first evaluation; absent keys mean "not baselined".
- **Code replacement**: `ProgressPlaceholder` (home-current) is removed; `ProgressHost` receives `ProgressRoute` from `navigation` through `HomeRoute`. `domain.bodymap.Emphasis` gains `MEDIUM` (Home unaffected; existing Home screenshots must stay unchanged). Vico is added to the version catalog and the bundled licences index.
- **Rollout**: existing required checks (`android-quick`, `android-assemble`, `android-device`); no new required checks; no backend or infrastructure change.
- **Rollback**: revert the PR. Nothing was stored in a new shape except the milestone keys, which older builds ignore.

## Open Questions

- Owner confirmation of the assumed values: attribution 100/50/25%, level thirds, 30-day highlights, 5 highlight/recent/muscle rows, excluded "most reps at a weight" highlights, 6-month default range, milestone ladders, silent baseline, skipped sessions excluded from the ratio, quick workouts as "+N extra", pace axis orientation, 840 dp list-detail breakpoint.
- Comparison catalogue additions for large totals: drafted during implementation, owner review.
- Exact Vico 3.x version and its marker API names are fixed at apply time; the behaviour above is independent of them.

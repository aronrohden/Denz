# Design

## Context

This change builds on earlier changes, all merged and archived, and reuses their decisions by name without redefining them:
- `app-shell`: `DenzScaffold`, `PinnedActionBar`, `DenzTopAppBar`, `StatusPill`/`StatusIcon`, `DetailPopup`, `PillRow`, undo prompts as UiState (D4), the Route/Screen split (D4), `DenzIcons` (D13), `DenzSemanticColors` (D5), `domain.format` and `RegionalSettings` (D14), the navigation graphs and top-level navigation (D6/D7), insets (D8), hide-on-scroll (D9), `DenzMotion` (D10), the splash without keep-on-screen condition (D11), Konsist (D18), `quickCheck` (D19), CI jobs (D20), StrictMode (D21), Maestro (D22), benchmarks and baseline profile (D23). The Home pattern demo (D16) is removed here, as D16 planned.
- `local-user-settings`: Hilt, `HomeViewModel` with the welcome card and welcome sheet (D10; the card sits in Home's card region and is Home's first item only until this change sets the card order), `DevicePreferencesRepository` (D5), the application scope.
- `exercise-master-data`: `MuscleGroupRepository` (live and archived groups; `default_key` `muscle.<slug>` is stored but not yet in the `MuscleGroup` model, D4/D5), `ExerciseRepository` with the three tag columns and the tag compaction display mapping (D3/D8), `muscleGroupEditorDestination()` (D11), the 20 default muscle groups and their binding keys (D5).
- `program-editor`: `DurationEstimate` (D10), phase and day ordering and the "Phase N" / "Day N" fallbacks (D8), the Programs tab in `PlanRoute`.
- `recovery-validation`: `RecoveryExecutionCheck` (D9/D10) through scheduling's `ScheduleRecoveryAdapter`, and the shared `ExecutionRecoveryPillMapper` of `recovery.ui` for the pill.
- `scheduling-calendar`: `ScheduleRepository.observeProjections(horizon)` shared on the application scope with the default horizon (D7), `Projection` with statuses, pending missed sessions, the next planned session and a `SessionPosition` per occurrence (phase name, phase N of M among non-skipped phases, day N of M in the phase) (D6), `ProgramRepository.observeSession(sessionId)` (added by scheduling, D14), `DayTicker` (D10), `ScheduleActions` (intent → pending overlay → `ScheduleWriter` → undo prompt) (D8), `StartActions` (start rules → `StartAheadSheet` → bridge start) (D2/D14), the shared `schedule.ui` pieces (`MissedPrompt`, `PushScopeSheet`, `StartAheadSheet`, status icon mapping) (D2/D14), `ScheduleRecoveryAdapter` with its "starting now" check (D12), the calendar's day ordering (D14), `SessionPreview` (D14), and `WorkoutLoggingBridge` (D11).
- `workout-logging`: `ActiveWorkoutStore.active` (`ActiveWorkoutSnapshot`: workout id, name, `started_at`, current pointer, exercises in order with entry, exercise and option ids, status and sets with status) (D15), `ExerciseRepository.observeByIds(ids)` (added to exercise-master-data by workout-logging, D11; archived included) for exercise names and muscle tags, `WorkoutStarter.startQuick()` and the planned start through the bridge (D4), the start guard while this install owns a workout, `WorkoutRepository.observePendingReviews()` (newest first) and `WorkoutRepository.markReviewed(id)` on review or dismiss (D9), `logDestination` routing (D14), `WorkoutRoute`/`LogDetailRoute` in the root NavHost, the mini bar in the bottom accessory slot of `DenzNavigationScaffold` (D10), and the interim `WorkoutEntryCard` (D19), which this change replaces.
- `timers-notifications`: `RestTimerController.state` (`StateFlow<RestTimer?>`, D4) and `RestClock` in `domain.timer` (D3) for the rest countdown on the active workout card.
- `records-summary`: `designsystem/ProgressStrip` (moved there from `workout.ui`), `designsystem/AutoFinishNote`, and the workout summary that opens on Finish and returns with Done to where the workout was started.
- `progress-views` (next), `body-metrics` and `play-readiness` (later) place content into Home: the Progress view content, the weigh-in card (body-metrics D12, "after the workout cards") and the health notice (play-readiness D8, "first item of the Current view"). Their designs name only the seams below.

See proposal.md (Why) for motivation and `specs/home-dashboard` for the required behaviour.

Constraints that shape the approach:
- **Home is the launch screen.** Its first frame is part of cold start. The splash has no keep-on-screen condition (app-shell D11), so Home must draw immediately and fill in from Room without spinners, empty-state flashes or layout jumps.
- **Nothing derived is stored.** Today's cards, next up, statuses and target muscles all come from the shared projection and the current plan. No Home cache on disk.
- **Several sources update independently**: the in-memory active workout (every set), the projection (decisions, sync, midnight), the plan (edits, sync), muscle tags and the welcome card state.
- **Layer rules** (app-shell D3): `home.ui` may use `designsystem`, `domain`, shared `data` packages and the shared `schedule.ui` and `recovery.ui`. It must not import another feature's `ui` package.

## Goals / Non-Goals

**Goals:**
- One `HomeViewModel` that combines all sources off the main thread into one immutable `HomeUiState`, with a distinct "not loaded yet" state.
- A Home screen that is a two-page pager with a toggle at every window width.
- A body map component in `designsystem` driven by a pure, tested muscle-to-region mapping in `domain.bodymap`, cheap enough to draw on every card.
- Reuse of scheduling's and workout logging's actions and UI pieces, with no second start or decision path.

**Non-Goals:**
- No new tables, columns, synced entities or DataStore keys.
- No generic card registry or plug-in mechanism for the other-cards region. Later changes add their card type and position directly.
- No recovery overlay, volume levels or Progress content (progress-views and recovery-validation own those).
- No changes to scheduling rules, start rules or auto-finish rules.

## Decisions

### D1. Dependencies and lean-architecture justification

No new dependency needs owner approval.

| Need | Provided by | Status |
|---|---|---|
| Swipe between Current and Progress | Compose foundation `HorizontalPager` | Platform |
| Toggle | Material 3 `SingleChoiceSegmentedButtonRow` | Platform |
| Chips that wrap | Compose foundation `FlowRow` | Platform |
| Body map drawing | Compose `Canvas`/`drawWithCache`, `PathParser` from `androidx.compose.ui.graphics.vector` | Platform |
| Body artwork | Own stylised front/back paths authored in this change (assumed: agent-drawn, owner reviews in screenshots) | No asset licence |

Deliberately not added: any third-party body-map or anatomy library or SVG asset pack (licence review and owner approval needed, and the regions must match Denz's own muscle groups), an SVG rendering library (a few dozen paths need only `PathParser`), and a shimmer/skeleton library (spec forbids loading indicators).

### D2. Package layout additions

```
dk.rohden.denz.domain.bodymap   pure: BodyView (FRONT, BACK), BodyRegion (enum, each with its view),
                                Emphasis (NONE, LIGHT, STRONG), MuscleRegions (default_key -> regions),
                                BodyMapLevels (region -> emphasis, built from muscle levels)
dk.rohden.denz.designsystem     + bodymap/BodyMap (composable), bodymap/BodyMapPaths (path data per region)
dk.rohden.denz.home.ui          HomeRoute/HomeScreen/HomeViewModel/HomeUiState, HomeView (CURRENT, PROGRESS),
                                CurrentView, ProgressHost (+ placeholder), ActiveWorkoutCard, ElapsedText,
                                ReviewNote, WorkoutCard, TargetChips, EmptyCurrent, OtherCards,
                                HomeMapper (pure: projection + sessions + tags -> card models), TargetMuscles (pure)
dk.rohden.denz.navigation       + PlanTabRequests (one-shot "open Plan on tab X")
dk.rohden.denz.schedule.ui      + the missed-prompt model builder and the day order (moved here from calendar.ui)
```

- `domain.bodymap` is shared by Home (targets) and `progress-views` (volume), so it meets the "shared by 2+ features" rule. It imports only Kotlin.
- `BodyMap` lives in `designsystem` because two features draw it and it has no feature knowledge: it takes `BodyMapLevels` and a description string.
- `ProgressStrip` is already in `designsystem` and takes the exercise statuses (`ExerciseStatus`) and a description. `ActiveWorkoutSnapshot` carries the same statuses, so Home passes them on without a mapping or a change to the component.
- The calendar's `MissedPromptModel` builder and its day order (`calendarDayOrder`) are in `calendar.ui`, which Home may not import. Both move to `schedule.ui`, so the calendar and Home share one rule. The calendar's behaviour does not change.
- `TargetMuscles` and `HomeMapper` stay in `home.ui` because only Home uses them. They are pure functions with no Android types.

### D3. Home screen structure and the Current/Progress toggle

- `HomeRoute` collects `HomeViewModel.uiState` with lifecycle awareness. The layout is the same at every window width, so nothing reads the window size (owner decision).
- **Layout**: `DenzScaffold` with the Home top bar (title only, hide-on-scroll per app-shell D9), then a fixed header row with the segmented toggle that is outside the collapsing bar and outside the pager, so it never scrolls away. Below it, a `HorizontalPager` with two pages: `CurrentView` and `ProgressHost`. Each page is its own `LazyColumn` with its own saveable list state.
- **Selected view**: `HomeViewModel` keeps `selectedView` in its `SavedStateHandle` (key `home_view`, default `CURRENT`). The ViewModel lives in the Home graph's root entry, so the value survives destination switches (app-shell D6 saved back stacks), rotation, resizing and process recreation, but not a fresh launch (spec, assumed interpretation). The toggle writes it; the pager's settled page writes it; on change the pager animates to the page with `DenzMotion`'s component token. Nothing is written to DataStore or Room, so nothing syncs.
- **Gestures**: `HorizontalPager` uses nested scrolling, so a child that consumes horizontal drags (a Vico chart with scroll or zoom, a horizontally scrollable row) receives them first and the pager does not move. Vertical list scrolling never moves the pager. Hide-on-scroll is driven by the vertical lists through `DenzScaffold`'s observer.
- **TalkBack**: the toggle is a single-choice group with two options. The pager has `userScrollEnabled` for touch; accessibility users switch with the toggle. Each page's content is a normal traversal order.
- **Pinned action**: `PinnedActionBar` holds "Start empty workout" for both pages (assumed thumb-zone placement). It is hidden while `HomeUiState.workoutLive` is true, and while it is null: unknown until `ActiveWorkoutStore.ensureLoaded()` has returned. The bar keeps its height while unknown, so nothing moves when the button appears (owner decision). The mini workout bar (workout-logging D10) shows in `DenzNavigationScaffold`'s bottom accessory slot while a workout is live, so Home's bottom stack is never doubled with two primary actions.
- **Progress host**: `ProgressHost(content)` is a slot. This change passes `ProgressPlaceholder` (a labelled placeholder message from string resources). `progress-views` replaces the argument with its view and ViewModel.

Alternatives considered: two separate navigation destinations for Current and Progress were rejected because swipe and a shared pinned action would each need extra coordination; one screen with a pager is simpler. Showing both views side by side on tablets was built first and then rejected by the owner: Home behaves the same on every device. Persisting the choice in DataStore was rejected because the spec opens on Current after a fresh launch.

### D4. Data flow and `HomeUiState`

`HomeViewModel` (Hilt, Home graph root entry) combines on `Dispatchers.Default.limitedParallelism(1)` with `distinctUntilChanged` per input and `conflate`:

| Input | Source | Used for |
|---|---|---|
| Active workout | `ActiveWorkoutStore.active`, after `ensureLoaded()`; before that, null does not mean "no workout" | active card, `workoutLive` |
| Rest timer | `RestTimerController.state` | rest countdown on the active card |
| Pending reviews | `WorkoutRepository.observePendingReviews()` (workout-logging D9, newest first); `PendingReview` gains the workout name | review notes |
| Projections | `ScheduleRepository.observeProjections(defaultHorizon)` (the same shared flow the calendar and the completion watcher use) | today, next up, statuses, missed, `SessionPosition` |
| Today | `ScheduleSnapshot.today` of the projections above, which are calculated again when the day changes, so cards and date never disagree and Home needs no `DayTicker` of its own | "today" and "tomorrow", midnight |
| Card sessions | `ProgramRepository.observeSession(id)` for the distinct session ids on the cards (`flatMapLatest` on the id set, combined) | blocks, duration, exercise ids |
| Exercises | `ExerciseRepository.observeByIds(ids)` for the card sessions' exercise ids plus the active snapshot's exercise ids (one by-ids read, archived included) | exercise names on the active card, `Exercise.muscles` for targets |
| Muscle groups | `Exercise.muscles` of the exercises above: the resolved groups in role order, archived included (exercise-master-data D8). There is no separate muscle group observation; `MuscleGroup` gains `defaultKey` | names, `default_key` |
| Start warnings | `ScheduleRecoveryAdapter.warningsForStarting` (scheduling D12) for the cards that offer Start or Start early | recovery pills beside Start |
| Welcome card | the existing welcome-card inputs (local-user-settings D10) | other-cards region |
| Regional settings | `RegionalSettings` passed from the Route on change | date, time and number text |

- `HomeUiState` = `selectedView`, `workoutLive`, and `current: CurrentState`, which is `NotLoaded` until the active workout, projections, reviews and welcome inputs have each emitted once, then `Loaded(activeCard?, reviewNotes, todayCards, nextUpCard?, standaloneMissed, empty, otherCards)`. Card session details join in as they arrive: a card whose session has not emitted yet shows its name, date and position at once and adds duration, body map and chips in place (fixed-height body map area, so nothing moves).
- **Today cards** (`HomeMapper`): all occurrences of all active programs' current runs dated today, ordered by the calendar's rule (timed by time, then untimed by program order and plan order). The occurrence whose `Performed` is the live workout of this install is excluded. Status: `TODAY` → Start; `DONE` with performed state `COMPLETED`/`AUTO_FINISHED` → done; `STARTED` from another install → in progress; `SKIPPED` → skipped.
- **Next up**: the earliest `PLANNED` occurrence with a date after today across projections, same ordering, one card.
- **Next workout card** for missed prompts: the first today card with status `TODAY`, else the next-up card, else `standaloneMissed`. Each program in `Projection.pendingMissed` contributes one `MissedPrompt` model (scheduling's per-program model with the actions `ScheduleIntents` allows), in the calendar's order of prompts (by program name).
- **Position text**: from the occurrence's `SessionPosition` (scheduling D6), the same values the calendar agenda and the session preview show: program name; for programs with more than one non-skipped phase, the phase name (scheduling already applies the "Phase N" fallback) and "Phase N of M"; and "Day N of M" within the phase's days. Home computes no positions itself.
- **Duration**: `DurationEstimate` of the session's current blocks ("~45 min" from string resources); omitted when the session has no blocks ("No exercises yet").
- **Card models** are `@Immutable` with precomputed date and time text. Texts and spoken descriptions from string resources are built in the composables, so `HomeMapper` needs no Android resources. Cards are keyed by occurrence key (today/next) or workout id (active, reviews), with content types per card kind.

Alternative considered: a Home-specific projection call with a short horizon was rejected. The shared flow is already computed for the completion watcher and the calendar; a second horizon would duplicate work and could disagree.

### D5. Target muscles and the body map mapping

- `TargetMuscles.of(blocks, exercisesById) → List<TargetMuscle(groupId, name, defaultKey?, emphasis)>` (pure):
  - for every block (warm-up-only blocks included, assumed), take the exercise's compacted tags from `Exercise.muscles` (exercise-master-data D8 display mapping: dangling and deleted groups skipped, duplicates removed);
  - Primary → `STRONG`, Secondary or Tertiary → `LIGHT`; per group the strongest emphasis wins;
  - order: `STRONG` first, then `LIGHT`; within each, first appearance in the session's block order.
  - Archived groups are included. Deleted or missing groups are left out.
- `MuscleRegions` (pure, `domain.bodymap`) maps a default key to regions. A group with no `default_key`, or with an unknown key, has no region and shows as a chip only (assumed). Renamed defaults keep their key, so they keep their region. The table uses exactly the 20 binding starter keys of exercise-master-data D4/D5 (`muscle.<slug>`, lowercase snake case):

| Default key | Front view regions | Back view regions |
|---|---|---|
| `muscle.abs` | abs | – |
| `muscle.abductors` | outer hips | outer hips |
| `muscle.adductors` | inner thighs | – |
| `muscle.biceps` | biceps | – |
| `muscle.calves` | – | calves |
| `muscle.chest` | chest | – |
| `muscle.forearms` | forearms | forearms |
| `muscle.front_delts` | front delts | – |
| `muscle.glutes` | – | glutes |
| `muscle.hamstrings` | – | hamstrings |
| `muscle.lats` | – | lats |
| `muscle.lower_back` | – | lower back |
| `muscle.neck` | neck | neck |
| `muscle.obliques` | obliques | – |
| `muscle.quads` | quads | – |
| `muscle.rear_delts` | – | rear delts |
| `muscle.side_delts` | side delts | side delts |
| `muscle.traps` | – | traps |
| `muscle.triceps` | – | triceps |
| `muscle.upper_back` | – | upper back |

- Each region is drawn as a left and right path. A unit test asserts that every default muscle key (the D5 list, which portable-format's bundled defaults keep) maps to at least one region and that every `BodyRegion` belongs to at least one key.
- `BodyMapLevels.from(levels: Map<defaultKey, Emphasis>)` resolves to region → emphasis, taking the strongest emphasis when two keys share a region (none do today). `progress-views` builds its own levels from volume (it may extend `Emphasis` with more steps in its own change).

### D6. `BodyMap` component and drawing

- `BodyMap(levels, contentDescription, modifier)` draws the front and back views side by side in one `Canvas`. Mini size on cards: about 88 dp tall (assumed), fixed size so cards never reflow.
- **Paths**: `BodyMapPaths` holds SVG path strings per `BodyRegion` and side plus a silhouette per view, in one viewport per view. They are parsed once into Compose `Path`s by a process-wide lazy holder. The holder is warmed on `Dispatchers.Default` after the first frame (with `RunCompletionWatcher`'s start), so the first card does not parse on the main thread. Parsing a few dozen short paths takes well under 5 ms.
- **Drawing**: `Modifier.drawWithCache` scales the cached paths to the size once per size change; `onDrawBehind` fills each region by its emphasis and strokes target outlines. `BodyMapLevels` is immutable, so a card's map redraws only when its levels change. Cost per map is about 50 path draws, well below 1 ms.
- **Colours** (branding.md, both schemes): neutral = silhouette fill `surfaceContainerHighest` with a 1.5 dp `outline` edge (not `outlineVariant`, which is for dividers and too faint for a shape that must be seen) and thin `outlineVariant` lines between the regions; `LIGHT` = `primaryContainer` fill with a 1 dp `primary` outline (the outline is the shape difference that holds in greyscale, assumed); `STRONG` = `primary` fill. `primary` on `surfaceContainerHighest` exceeds 3:1 in both schemes (non-text rule); a contrast unit test covers each pair used.
- **Semantics**: the canvas is one node with the description it is given, which the workout card's composable builds ("Targets: Chest, Front delts. Also: Triceps", plural-aware string resources) and no child nodes. Regions are not individually focusable or tappable.
- **Chips** (`TargetChips`): a `FlowRow` of at most 6 chips then "+N" (assumed). `STRONG` chips are filled with a filled-circle icon; `LIGHT` chips are outlined with an open-circle icon, so the role is shown by icon and shape, not colour. Chip tap opens `muscleGroupEditorDestination(groupId)` in the Home graph. "+N" opens a `DetailPopup` sheet listing all targets with the same chips.

### D7. Cards and actions

- **Active workout card**: `primaryContainer` surface with a larger type scale and a higher elevation than the other cards (assumed "highest contrast"). Content: name, `ElapsedText`, the rest countdown while a rest timer of this workout runs (`RestTimerController.state` with `RestClock`, "Rest 0:58", assumed reading of the brief's "timer" as elapsed time plus the running rest), `ProgressStrip` (the snapshot's exercise statuses), current exercise "Cable Row · set 2 of 3" (full name with the entry's option from `ExerciseRepository.observeByIds`, set position from the snapshot's sets; or "All exercises done" when nothing is pending, or "No exercises yet" when the workout has no exercises), and Resume as the card's button. Card tap and Resume navigate to `WorkoutRoute(workoutId)`.
- **`ElapsedText`** and the rest countdown read their instants and the injected `Clock`. A `produceState` coroutine delays to the next whole second and updates only that text, so the rest of the card and the list do not recompose. Their semantics use a minute-granularity (elapsed) or coarse (rest) description and no live region, so TalkBack does not announce every second.
- **Review note**: a compact card with the review icon and the workout name above the shared `designsystem/AutoFinishNote` with `reviewButton = true`, as on the workout summary. It brings the text "Auto-finished: N exercises marked skipped – review" (plurals, N = the review count), Review and Dismiss. Both call `WorkoutRepository.markReviewed(id)`; Review then navigates to the log detail. Both hide the note at once through a pending overlay in the ViewModel until the write commits.
- **Workout card**: name, date text ("Today", "Tomorrow" or `RegionalSettings` weekday + date), time, duration, position, `BodyMap` + `TargetChips`, and the action:
  - today `TODAY`: Start; next up: Start early (calendar wording, assumed);
  - both hidden while `workoutLive`;
  - Start and Start early call scheduling's `StartActions` (the same path as `SessionPreview`: start rules and `StartAheadRule`, `StartAheadSheet` when needed, then `WorkoutLoggingBridge.start(occurrence)`), then navigate to the workout screen;
  - **start-time recovery warnings**: for each card that offers Start or Start early, the ViewModel asks `ScheduleRecoveryAdapter` for the "starting now" warnings the session preview shows (candidate: that session at the current instant; `RecoveryExecutionCheck` with mode and cross-program setting from `RecoveryInputsReader`). Warnings show as one pill beside the button, built by `ExecutionRecoveryPillMapper` as in the preview: it names the first muscle group and the number of further ones, and a tap shows the reasons in a `DetailPopup`. They never disable or delay Start. Mode Off gives no pill. The checks run on `Dispatchers.Default`, re-run when the projection, performed sessions or the minute changes (conflated), and a card shows without pills until its check returns. Warnings after a start-ahead choice come from `StartActions` itself;
  - done / in progress / skipped: an icon with text, no action button. Done and skipped use `ScheduleStatus` of `schedule.ui`; in progress is not in that mapping and uses the existing "In progress" text with an icon of its own.
- **Card tap**: done → `bridge.logDestination(logId)`; in progress elsewhere → log detail (where Continue here is offered); others → `SessionPreview` through `sessionPreviewRoute()` added to the Home graph, so Home stays selected and back returns to Home.
- **Missed sessions notification**: keeps opening Plan > Calendar (owner decision), so its route does not change.
- **Missed prompts**: `MissedPrompt` from `schedule.ui` placed at the top inside the next workout card (one per program), or in a standalone card at the start of the workout region. Its actions call scheduling's `ScheduleActions` (pending overlay → `ScheduleWriter` → undo prompt, including its recovery warnings in the undo message) and post the undo prompt into `HomeUiState`; `DenzScaffold`'s snackbar host shows it above the pinned action bar. Home shows the prompt of the shared `ScheduleActions`, so an undo still pending from the calendar or a session preview shows on Home too: one offer that always takes back the last schedule change, wherever it was made. `PushScopeSheet` appears when the day has two or more sessions of that program.
- **Start empty workout**: `WorkoutStarter.startQuick()` → navigate to `WorkoutRoute`. Navigation happens at once from the in-memory store (workout-logging D4/D5).
- **Empty state**: shown only in `Loaded` with no active program. "Go to Programs" calls `PlanTabRequests.request(PROGRAMS)` and navigates to the Plan top-level destination with the normal top-level navigation (state restored). `PlanRoute` collects the request once and hands it to `PlanScreen`, which owns the selected tab, then clears it. Starting from a default program happens on the Programs tab (program-editor's empty state and catalogue).
- **Other-cards region**: `otherCards: List<OtherCard>`; `OtherCard` is a sealed type with `Welcome` now. Order is the declaration order (assumed fixed order): `Welcome`, then the types later changes add (body-metrics adds `WeighIn` after it). This change sets the card order that local-user-settings left to it: the welcome card moves from Home's first item into this region, below the workout content. The welcome card composable, its sheet and its visibility rule (hidden until both stores have emitted, local-user-settings D10) move here unchanged. The health notice of play-readiness is placed by that change above the active workout card as the first item of the Current view (its D8); this change reserves nothing for it.
- **Removed**: the app-shell pattern demo rows and their ViewModel state, and workout-logging's interim `WorkoutEntryCard` and its ViewModel. Their tests and screenshots are replaced.

### D8. Navigation additions

| Entry | Graph | Notes |
|---|---|---|
| `sessionPreviewRoute()` | Home graph (already in the Plan graph) | existing extension in `navigation/PlanNavigation.kt`, same screen and ViewModel |
| `muscleGroupEditorDestination()` | Home graph | exercise-master-data D11 extension; missing group falls back to the list |
| `WorkoutRoute`, `LogDetailRoute` | root NavHost (existing) | opened from Home's actions |
| `PlanTabRequests` | activity-scoped holder in `navigation` | one-shot tab request for "Go to Programs" |

### D9. Error handling and untrusted data

- All inputs are local Room flows or in-memory state; no network. A flow error in one optional input (session details, tags) is caught per input and the card shows without that part (without logging, because `home.ui` may not log). A failure of the projection or active workout input keeps the last loaded state.
- Dangling references from sync (a session whose program or day is gone, a tag on a deleted group, an exercise that is missing) are handled by the owning repositories' display rules: the occurrence is not in the projection, and tags and exercises that do not resolve are skipped. Over-long names are cut with an ellipsis. Unknown `default_key` values have no region.
- Starting while another start is in flight: the Start buttons are disabled once tapped until the bridge reports the live workout (debounced double taps). The bridge's own guard refuses a second start.
- Missed-session writes and review dismissal use the owners' optimistic overlays and undo inverses; a write failure shows their error snackbar.
- A failed or slow recovery check leaves the card without pills; Start is never gated on it.

### D10. Konsist and checks added

| Rule | Purpose |
|---|---|
| `domain.bodymap` is an allowed package and imports only Kotlin | pure domain |
| `designsystem.bodymap` imports no feature package (the existing `designsystem` rule covers it) | shared component |
| `home.ui` never imports `*Dao`/`*Entity` or another feature's `ui` package (except `schedule.ui` and `recovery.ui`, which the existing rule allows) | layer rules |
| `TargetMuscles`, `HomeMapper` and `domain.bodymap` never call `Instant.now`, `LocalDate.now` or `ZoneId.systemDefault` | time is an input |

### D11. Testing approach

| Area (spec requirement) | Test type | Runs in |
|---|---|---|
| `TargetMuscles` (roles, strongest wins, order, archived, deleted, untagged, warm-up-only), `MuscleRegions` coverage of every starter key and region, `BodyMapLevels`, `HomeMapper` (today ordering, live exclusion, statuses, next up, next workout card choice, standalone prompts, position text single/multi-phase, duration, empty and not-loaded states, dates and times under da-DK/en-US) | Pure JUnit with fixed dates and zones | quickCheck |
| `HomeViewModel`: combination and `NotLoaded` → `Loaded`, selected view in `SavedStateHandle` (restore), live updates (set completed, rest timer start/end, decision overlay, sync emission, midnight via a schedule snapshot for the new day), review `MarkReviewed` overlay, start debounce, start-time recovery pills with a fake `ScheduleRecoveryAdapter` (warning, none with Off, Start not gated), undo prompts | JUnit + coroutines-test + Turbine with fakes for the store, rest controller, bridge, `StartActions`, `ScheduleActions`, and repositories | quickCheck |
| Screens: toggle and pager (tap, swipe, child consuming horizontal drag, vertical scroll), the same toggle and pager at tablet width, and the chosen view kept when a phone rotates to landscape and when the window is resized, every card kind, missed prompts on today / next up / standalone / two programs, empty state, other-cards region with welcome card, pinned action shown/hidden, 200% font portrait and landscape, TalkBack labels and the quiet elapsed time, greyscale body map and chips | Compose UI on Robolectric + Roborazzi (light/dark, phone/tablet, 200%) with ATF | quickCheck |
| Records (D12): the 10 m limit for pace, "assistance" said once, "Updating records" as pill or line | JUnit for `RecordRules`; Compose tests for the shown and spoken texts and for the gym row at 100%, at 200% and with a long gym name | quickCheck |
| Body map drawing: paths parse, every region draws, contrast pairs, size change re-caches once | JVM unit tests + Roborazzi of the component at several levels | quickCheck |
| Navigation: card → preview → back to Home, chip → muscle group editor → back, Resume, review → log detail, Go to Programs selects the Programs tab | Robolectric Compose navigation tests | quickCheck |
| Journey: airplane mode → Home with today's card → Start → set done → back to Home (active card, Resume) → finish → workout summary, Done → back on Home → missed prompt Skip + Undo on next up → swipe to Progress → Start empty workout → relaunch opens Current | Maestro flow in its own section `home` (D12), StrictMode clean | Local emulator (`maestro test`) |
| Cold start to cards, Current scroll, page swipe, live elapsed time | Macrobenchmark (startup with trace section `HomeCardsShown`, frame timing) and profile coverage, written in `play-readiness` | at the release performance gate (`play-readiness` D15) |

**Movable clock for the journey.** The missed-session step needs the next day, which a journey cannot wait for. The `Clock` binding is therefore chosen per build type: `ClockModule` in `src/msal` gives debug and release the system clock, and `FakeClockModule` in `src/e2e` gives the e2e, benchmark and profile builds a `FakeClock`, which runs ahead of the device by the launch argument `fakeClockOffset` for as long as the process lives. The fake is not compiled into debug or release builds.

### D12. Carried over from `records-summary`

Tasks section 6 holds the issues left over from `records-summary` (PR #110). They are here because this is the next change; none of them changes `home-dashboard`. Three change `personal-records`.

- **`goals-achievements` is updated before it is applied.** Records come from `RecordDao` rows folded into `RecordTimeline`, read through `RecordsRepository`. A celebration starts from the fresh mark that `WorkoutViewModel.setDone` sets before it applies the edit. Store events are not used for it: they arrive after the state and cannot tell a tap on the screen from one in the notification.
- **Slow rest-countdown taps have no known cause.** They were seen only on CI, and a local comparison did not reproduce them, so the S25 Ultra decides whether there is a problem to fix.
- **The Home journey is its own Maestro section**, because the `workout` section is close to its job limit and sections run in parallel.

Three changes to `personal-records`, approved by the owner:

- **Pace needs at least 10 m.** `RecordRules` gives `FASTEST_PACE` a lower limit of 10 m, on top of the option's minimum distance. Nothing else uses the limit: `isStoredDistance` still accepts any distance above zero, and longest distance and weight over distance keep their rules. Records are derived, so existing ones follow without a migration. Rejecting short distances on input was not chosen, because a short distance is a valid log.
- **"Assistance" is said once.** `RecordTexts` and `RecordAnnouncement` leave the word out of the value where the name "Least assistance" is in front, including the "was" value of the same line. The PB line and most reps at a weight have no such name, so they keep "20 kg assistance".
- **"Updating records" never takes room on the workout screen.** `GymAndProgress` measures the gym chip and the text pill on one line. If both fit, it shows the pill beside the chip. Otherwise it draws a thin progress line on the chip's bottom edge, inside the chip's bounds and clear of its text, with the spoken text "Updating records N%". The row is always as high as the chip. Laying the pill over the chip was rejected because it hides the gym name, and a second line because it pushes the content down. The summary keeps its pill.

## Performance

- **Main-thread impact**:
  - All combination and mapping run on a single-parallelism `Dispatchers.Default` slice. The main thread renders immutable card models only.
  - The projection is the shared flow; Home adds no schedule calculation. Session details are observed only for the cards on screen (today's count + 1, typically 1–3). Start-time recovery checks run on `Dispatchers.Default` only for cards that offer Start (typically 1–3), conflated, never on the main thread.
  - `LazyColumn` with stable keys and content types. A completed set changes only the active card's model; the elapsed time and the rest countdown each recompose one `Text` per second.
  - Body map paths are parsed once, warmed off the main thread after the first frame, and scaled once per size with `drawWithCache`.
  - The first frame composes the scaffold, the toggle, the pinned bar and an empty Current list (`NotLoaded`). No splash hold is added.
- **Expected latency** (assumed targets, S25 Ultra, release): cards within 300 ms of the first Home frame on a cold start with three active programs (projections ≤ 100 ms per scheduling, plus Room reads); a Start tap to the workout screen in the next frame (workout-logging D4); a missed-session action to updated cards within one recalculation (≤ 100 ms) through the overlay; scrolling and swiping ≥ 95% frames within the deadline, P99 ≤ 50 ms; body map ≤ 1 ms per frame per map. Cold start stays within app-shell's target.
- **Memory**: a handful of card models and one shared set of body paths (a few KB).
- **How measured**: at the release performance gate (`play-readiness` D15). This change adds no benchmarks, profile extensions or timing tests. StrictMode in the Maestro flow and the Compose stability check for `HomeUiState` and card models stay on every PR.

## Security

- **Secretless**: confirmed. No keys, tokens, permissions, endpoints or CI secrets. No exception is requested.
- **Assets**: none new. Home shows workout, schedule and master data that is already stored in the app-private database (owners' at-rest protections; auto-backup stays off).
- **Trust boundaries**: rows from disk or sync are read through the owning repositories' validated display rules (D9). No user input is accepted on Home beyond button taps; the welcome sheet keeps its own validation.
- **Logging**: `home.ui` logs nothing (existing Konsist logging rule), so no session, exercise or muscle names are logged.
- **Authn/authz**: unchanged.

## Cost

No cost impact. No Azure resource or paid service is added, and Home stores and syncs nothing new. Actions taken from Home write the same facts their owning changes already account for within the approved dev estimate (< $1/month, azure-foundation). Pricing source: https://azure.microsoft.com/pricing/details/storage/tables/. Cheaper alternatives are not applicable.

## Risks / Trade-offs

- [The welcome card moves from Home's first item (where local-user-settings places it until this change sets the card order) to the other-cards region below the workout cards] → Chosen so the brief's order (active workout first) holds. It is marked assumed for owner review. If the owner prefers it at the top, only the order of `CurrentView`'s sections changes.
- ["Remembers last choice" read as within the app session] → Marked assumed. Persisting it across launches would be one DataStore key in `DevicePreferencesRepository` with no other change.
- [Agent-drawn body artwork looks amateurish] → Paths live in one file and are reviewed in PR screenshots; a professional artwork can replace them by region id without code changes elsewhere.
- [Missed prompts inside a card that belongs to another program can confuse] → Each prompt names its program; the owner checkpoint covers it. Moving prompts to per-program cards later changes only `HomeMapper`'s placement rule.
- [Cards appear after the first frame on cold start] → The region starts empty (no spinner, no empty message), cards fade in with the small-component motion, and the 300 ms target is measured at the release performance gate (`play-readiness` D15). Card details that arrive later fill fixed-size slots, so text does not move.
- [Moving the missed-prompt builder and the day order could change the calendar] → Existing calendar tests and goldens must stay unchanged.
- [Recovery pills on Home cards could be read as blocking] → They sit beside Start, Start stays enabled, and the wording comes from `ExecutionRecoveryPillMapper` like the preview's.
- [A chart in Progress that does not consume horizontal drags lets the pager swipe] → `progress-views` configures its charts to consume them; a Compose test fixture here proves consuming children win.
- Trade-off: no Home snapshot on disk means the first cold-start frame has no cards. Accepted to keep "nothing derived is stored" and avoid stale cards after sync.

## Migration Plan

- **Database**: no change. No migration.
- **Home content**: the app-shell pattern demo and the interim `WorkoutEntryCard` are removed in the same PR that adds the new Home. The welcome card keeps its stored handled state (device preference unchanged).
- **Rollout**: existing required checks (`android-quick`, `android-assemble`, `android-device`). No new required checks. Owner hands-on checkpoint: daily use for a week on the S25 Ultra and the Tab S9 before `progress-views` starts.
- **Rollback**: revert the PR. No data was written in a new shape, so older builds keep working with the same database.

## Open Questions

- Final body artwork proportions (reviewed in screenshots at apply time; no spec change).
- Tunable assumed values: 88 dp mini map, 6 visible chips, 300 ms card target.

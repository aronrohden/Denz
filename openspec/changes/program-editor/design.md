# Design

## Context

This change builds on unarchived changes and reuses their decisions by name without redefining them:
- `app-shell`: `DenzScaffold`, `PinnedActionBar`, `DenzTopAppBar` with overflow, `StatusPill`/`StatusIcon`, `DetailPopup`, `PillRow`, undo prompts as UiState (its D4), `DenzIcons`, `domain.format` (regional formatting, strict decimal parser, region-neutral form) and `RegionalSettings`, the motion system and predictive back, the Konsist rules (D18), `quickCheck` (D19), StrictMode (D21), the Maestro smoke flow (D22) and benchmarks with the baseline profile (D23).
- `local-user-settings`: Hilt (D9), `DenzDatabase` and migrations (D4), the **sync-ready entity convention** (D3: meta columns, `<field>_changed_at`, tombstones, parent delete tombstones children, restore for undo, no foreign keys, child tables with a position field), `IdGenerator`/`Clock`, the application scope, the debounced-autosave editor pattern (D10) and the display name (D6).
- `sync`: `SyncRegistry` and `backend/contracts/sync-types.json` (D4: field kinds and limits, the schema ↔ registry ↔ contract checks, generic backend tests per registered type), per-field merge with delete wins (D7/D8), the pristine-row rule for change time 0 (D10), the undo hold for tombstones (D11: push holds a tombstone for app-shell's undo snackbar window, about 10 s and longer under the accessibility timeout), rejection retry on a server registry version change (D12) and the two-device harness (D18).
- `sign-in`: `LocalDataDetector` with per-table overrides (its D9).
- `exercise-master-data`: `data.masterdata` (exercises with `tracking_type` and `cooldown_seconds`, `exercise_equipment_option` with convention and position), `domain.exercise` (`TrackingType`, `MetricSet`, `WeightConvention`, `LoadRules`, the D8 validation style, unknown codes preserved and inert per D9), `ExerciseReferenceCheck` (D7, a Hilt multibinding set), `DefaultIds` in `data.sync` (D4), `PlanRoute` with the Programs placeholder tab (D11), `DurationStepper`/`IntStepper` (D12), `ExercisePickerSheet` (D12, returns the chosen or newly created exercise with its option) and the `ExerciseEditor` route.
- `portable-format`: envelope, reading pipeline, `PortableJson`, `Limits`, `PortableValidator`, version rules (D3/D4), the `UnitHandler` seam (D5: a Hilt multibinding map keyed by unit type code, run in dependency order), `ImportPlanner`/`ImportWriter`/`ImportReceipt` undo (D6/D7), export DTOs and `ShareFileStore` (D8), `ImportRoute` (D9, which has no target argument yet; see D17), the default content bundle and `DefaultContentImporter` (D10), the choosable-exercises query and `show_default_programs`/`show_default_exercises` (D10), and its `LocalDataDetector` override pattern (D11).
- `gyms`: `GymSupportReader.observe(required): Flow<List<GymSupport>>` over the `supportFor` rule (D8: per live gym, default first then by name, `Supported` or `Missing(equipment ids sorted by name)`).
- `gyms` also adds the gym section to the shared format before this change and, per portable-format D5, raises `schemaVersion` for it. This change therefore raises the version by one from whatever is current at apply time (D17).

See proposal.md (Why) for motivation and `specs/programs` and `specs/plan-editor` for the required behaviour.

Constraints that shape the approach:
- **Size.** The reference large program is 3 phases × 7 days × 3 sessions × 10 blocks × 6 sets: 3 + 21 + 63 + 630 + 3,780 ≈ 4,500 rows. It must open, scroll, drag and autosave without main-thread work.
- **Per-field merge.** Every synced value is one column. Collections are child tables with positions. Concurrent reorders and deletes on two devices must converge without custom merge code.
- **Downstream readers.** `recovery-validation`, `scheduling-calendar`, `workout-logging` and `home-current` read the plan. The plan model must be pure and shared, and plans are editable rows. History safety comes from `workout-logging`'s snapshot, not from versioned plan rows (owner decision).

## Goals / Non-Goals

**Goals:**
- One pure plan model (`domain.program`) that every layer of the editor and every later feature reads.
- Six tables that follow the sync-ready entity convention with no allowlist entry, registered with `sync`.
- An editor where every edit shows in the next frame (optimistic overlay) and is stored by a single background writer.
- Drag reorder at full frame rate without a new dependency.
- Plan units in the shared format (`schemaVersion` raised by one) through the existing seam, with files of every earlier version still importing.

**Non-Goals:**
- No plan versioning tables or copy-on-write plan history. Logs snapshot targets (`workout-logging`).
- No calendar dates, current-phase detection from dates or start-date selection (`scheduling-calendar`). The current phase is the first phase until then.
- No seam interfaces for scheduling or workout logging. Those changes edit the Start action and the current-phase rule directly when they arrive.
- No recalculation deferral mechanism here. Downstream consumers own when they recompute (see D13).
- No backend code beyond the `sync-types.json` entries (generic backend tests cover them).
- No moving sessions or blocks between programs. Cross-program reuse is copy or share.

## Decisions

### D1. Dependencies and lean-architecture justification

No new dependency needs owner approval.

| Need | Provided by | Status |
|---|---|---|
| Plan tables, reactive reads, migration | Room (local-user-settings) | Platform |
| Two- and three-pane layouts with predictive back | `androidx.compose.material3.adaptive` (`adaptive-layout`, `adaptive-navigation`): `ListDetailPaneScaffold`, `ThreePaneScaffoldNavigator` | Platform (Jetpack, Material 3 adaptive) |
| Drag reorder in lazy lists | Compose foundation (`pointerInput`, `detectDragGesturesAfterLongPress`, `LazyListState`, `Modifier.animateItem`, `graphicsLayer`) | Platform |
| Time of day input | Material 3 `TimePicker` in a dialog-free bottom sheet | Platform |
| Plan file sections | kotlinx.serialization through `PortableJson` (portable-format) | Approved |
| Deterministic ids for default programs | `DefaultIds` (exercise-master-data D4) | Exists |

Deliberately not added: third-party reorderable-list libraries (for example `sh.calvin.reorderable`). They would need owner approval, and the needed behaviour (vertical list, one handle, auto-scroll, accessible move actions) is small enough to build and test in `designsystem` (D9). Paging 3 is not added: the whole program fits in memory (D6) and the spec forbids pagination.

### D2. Package layout additions

```
dk.rohden.denz.domain.program     pure: PlanTree (Program, Phase, Day, Session, Block, PlanSet), PhaseLength, SetKind,
                                  Lifecycle, PlanTreeBuilder (rows -> tree, ordering, dangling filter), PlanEdit
                                  (sealed edits + apply + inverse), PlanInvariants, PlanRules (validation, limits),
                                  BlockSummary, DurationEstimate, RequiredEquipment, PlanCopier (subtree with new ids)
dk.rohden.denz.data.program       entities, DAOs, ProgramRepository (observe tree, lists, catalogue), PlanWriter
                                  (single writer), ProgramExerciseReferenceCheck, plan UnitHandlers + export builders,
                                  default program keys
dk.rohden.denz.programs.ui        Programs tab content + ViewModel, New program sheet, ProgramEditor graph:
                                  ProgramEditorViewModel, ProgramScreen, PhaseTimeline, SessionScreen, BlockEditor,
                                  phase settings sheet, time sheet, pane host
dk.rohden.denz.designsystem       (exists) + ReorderableLazyList support (D9), InlineNumberField
dk.rohden.denz.plan.ui            (exists) Programs tab hosts programs.ui instead of the placeholder
```

- `domain.program` is pure Kotlin and shared by this change, `recovery-validation`, `scheduling-calendar`, `workout-logging` and `home-current`, which meets the "shared by 2+ features" rule. It imports only other `domain` packages (for example `domain.exercise`, `domain.units` and `domain.format`), Kotlin and the JDK (enforced by D19).
- `data.program` is shared data like `data.masterdata`, because later features read plans.
- Konsist additions in D19.

### D3. Tables

All six tables **follow the sync-ready entity convention**. Only their own fields are listed. Every descendant row carries `program_id` (set at creation, never changed) next to its direct parent id, so a whole program is read and tombstoned with one indexed query per table.

| Table | Field | Type | Notes |
|---|---|---|---|
| `program` | `name` | TEXT NOT NULL | 1–60 code points (D11) |
| | `lifecycle` | TEXT NOT NULL | `draft` \| `active` \| `completed`, unknown preserved and inert |
| | `credit_name` | TEXT (nullable) | author credit from import or catalogue copy, ≤ 40 |
| | `default_key` | TEXT (nullable) | `program.<slug>` for catalogue programs only |
| `program_phase` | `program_id` | TEXT NOT NULL, indexed | |
| | `position` | INTEGER NOT NULL | ties broken by id |
| | `name` | TEXT (nullable) | ≤ 40. `NULL` shows "Phase N" |
| | `length_kind` | TEXT NOT NULL | `once` \| `repeat` \| `forever` |
| | `repeat_count` | INTEGER (nullable) | 2–99, used only with `repeat` |
| | `gap_days` | INTEGER NOT NULL | 0–90, default 0 |
| | `default_key` | TEXT (nullable) | path key (D4) |
| `program_day` | `program_id`, `phase_id` | TEXT NOT NULL, indexed | |
| | `position` | INTEGER NOT NULL | |
| | `rest` | INTEGER NOT NULL (0/1) | |
| | `default_key` | TEXT (nullable) | |
| `program_session` | `program_id`, `day_id` | TEXT NOT NULL, indexed | |
| | `position` | INTEGER NOT NULL | |
| | `name` | TEXT (nullable) | ≤ 40. `NULL` shows "Session N" |
| | `time_of_day_minutes` | INTEGER (nullable) | 0–1439, local wall-clock minutes |
| | `default_key` | TEXT (nullable) | |
| `program_block` | `program_id`, `session_id` | TEXT NOT NULL, indexed | |
| | `position` | INTEGER NOT NULL | |
| | `exercise_id` | TEXT NOT NULL, indexed | reference check (D15) |
| | `option_id` | TEXT (nullable) | planned equipment option. `NULL` or dangling → first live option |
| | `notes` | TEXT (nullable) | ≤ 1,000, line breaks allowed |
| | `customised` | INTEGER NOT NULL (0/1) | "Customise each set" mode |
| | `default_key` | TEXT (nullable) | |
| `program_set` | `program_id`, `block_id` | TEXT NOT NULL, indexed | |
| | `position` | INTEGER NOT NULL | |
| | `kind` | TEXT NOT NULL | `warmup` \| `working`, unknown preserved and read-only |
| | `reps` | INTEGER (nullable) | 1–1,000 |
| | `weight_kg` | REAL (nullable) | 0–1,000, canonical kg, value as entered per convention |
| | `duration_seconds` | REAL (nullable) | 1–86,400 |
| | `distance_m` | REAL (nullable) | > 0 and ≤ 1,000,000 |
| | `cooldown_seconds` | REAL (nullable) | 0–600 in 5 s steps. `NULL` = follow the exercise |
| | `default_key` | TEXT (nullable) | |

- **Set display order** is warm-ups first, then by position, then id, so a merge can never place a warm-up after a working set.
- **Same for all sets** is stored as equal rows plus `customised = 0`. An inline "3 × 8 → 4 × 10" writes the changed field on every working set and inserts one row. Storing rows always (instead of a block template plus overrides) keeps one shape for the editor, the file format (portable-format D3 already lists sets) and `workout-logging`'s snapshot, and keeps per-field merge per set.
- **Lifecycle** is a fact the user caused (Start, Restart) or that scheduling records once it detects the end (Completed). Derived statuses (current phase, done/missed) are never stored.
- **Stored values are untrusted on read** (D11): out-of-range targets are shown but excluded from estimates and summaries' ranges. An impossible time of day is hidden, and a gap, repeat count or cooldown outside its range is brought into range for display.

Alternatives considered: a `program_id`-free tree (parent ids only) was rejected because reading sets for a program would need a four-level join for every emission. One JSON column with the whole program was rejected by the convention (no per-field merge, 4,500-row conflicts). A block template with per-set override rows was rejected (two representations of the same targets, harder merges when switching modes).

### D4. Default programs (catalogue)

- Catalogue programs arrive in `portable-format`'s default bundle (`programs` section, D17) through `DefaultContentImporter`'s defaults plan: every row gets `default_key` and an id from `DefaultIds(<table>, key)`, change times 0, inserted only if no row with that id exists (tombstones included).
- Child keys are path keys derived from the program key and positions in the bundle: `program.demo/p1`, `program.demo/p1/d3`, `program.demo/p1/d3/s1`, `program.demo/p1/d3/s1/b2`, `program.demo/p1/d3/s1/b2/x4` (assumed form). They are stable because a bundle program is never edited on the device.
- **Read-only templates (assumed).** A program with `default_key` is shown only in the catalogue and its preview. No editor action writes to it, `PlanWriter` refuses edits to rows with a `default_key` program, and lifecycle stays `draft`. "Use this program" and "Start" copy it (D14) into a normal program with random ids, no `default_key`, and the template's `credit_name`. The copy is named "<name> (2)", or with the next free number (D14). The template's rows therefore stay pristine forever and are never uploaded (sync D10).
- The catalogue lists live templates while `show_default_programs = 1`. Hiding is only the preference (no per-template archive, assumed).
- `LocalDataDetector` overrides for the six tables use portable-format D11's rule (`default_key IS NULL OR local_revision > 1 OR deleted_at IS NOT NULL`), so untouched templates are not local data.

Alternative considered: starting a default program in place (edits on the default rows). Rejected: an edited template would sync and diverge from the bundle, and "hide default programs" would hide a program the user is running.

### D5. Lifecycle and Start

- `ProgramRepository` operations: `start(programId)` (draft → active), `restart(programId)` (completed → active), and `complete(programId)` (active → completed), all per-field writes of `lifecycle`.
- `complete` has no UI caller in this change. `scheduling-calendar` calls it when a program without a forever phase passes its end. Tests call it directly.
- Start on a template runs copy + `start` in one transaction (D14).
- `scheduling-calendar` will extend the Start and Restart actions with its date choice and own the anchor reset on Restart (dependency recorded for it). Until then the actions only change `lifecycle`.
- **Current phase** is a pure rule in `domain.program`: the first phase. `scheduling-calendar` replaces it with its projection (dependency recorded).

### D6. Read model: one program tree per editor

- `ProgramRepository.observePlan(programId)` listens to Room's invalidation of the six plan tables (conflated). Every plan write, and every other change to one of the tables, re-reads all six in one transaction and gives a `PlanSnapshot` of the tree and a **revision number**. `observeTree` is the same without the revision. This replaces the earlier plan of six `Flow`s that re-query only the changed table: a write that touches several tables could then show half-applied, and the overlay (D7) could not tell which writes an emission includes, so it could flicker.
- **Revision.** `DenzDatabase.planRevision` is an in-memory counter that `PlanWriter` raises inside each write transaction. The reader takes it inside its own `withTransaction`, which Room runs one at a time with the writes. Rows read with revision N therefore include every write up to N. Outside the transactions, or with a read that runs beside a write, the reader could pair a new number with old rows, and the overlay would drop an edit too early.
- **Cost.** A write that follows waits for the read to finish. The queries select by `program_id` only, so deleted rows are loaded too and filtered in Kotlin. Both run off the main thread, and the overlay hides the wait.
- The master-data `Flow`s needed for display (exercises referenced by the program and their options, with their generated names from `ExerciseRepository`) are combined in as well.
- `PlanTreeBuilder.build(rows)` (pure, on `Dispatchers.Default`) groups children by parent id with hash maps in O(n), orders by (position, id), drops items whose parent is missing or tombstoned, and resolves each block's exercise, effective option (D3) and effective cooldown. The output is an immutable tree with stable ids.
- `ProgramEditorViewModel` is scoped to the `ProgramEditor` nested navigation graph, so the program screen, session screen and block editor share one tree and one writer queue. It exposes one `StateFlow` per pane (`ProgramUiState`, `SessionUiState(sessionId)`, `BlockEditorUiState(blockId)`), each mapped on `Dispatchers.Default` with the current `RegionalSettings` and units into flat, immutable, `@Immutable` row models with precomputed strings (summaries, estimates, day labels). The main thread only renders.
- Programs tab: `ProgramsViewModel` (scoped to the Plan root entry) reads one summary query (programs with phase and day counts by SQL aggregates), not trees.

Alternative considered: per-screen queries (only the session's blocks and sets). Rejected because the program screen needs every session's estimate and summary anyway, and a shared tree makes the tablet panes consistent within one frame.

### D7. Write path: optimistic overlay and a single writer

- Every user action becomes a pure `PlanEdit` (for example `SetField(setIds, field, value)`, `AddSet`, `RemoveItems`, `Reorder(parentId, orderedIds)`, `Duplicate(itemId)`, `MakeRest(dayId)`, `SwapExercise`, `SetMode(blockId, customised)`, `SetPhaseLength`). `PlanEdit.apply(tree)` gives the new tree. `PlanInvariants.normalise` then enforces the structural rules from the spec (at least one phase/day/session/working set, forever only on the last phase, no gap on forever, warm-ups first, limits) and returns extra edits it implies (for example forever → once when a phase is added after it).
- The ViewModel applies the edit to its in-memory tree at once (next frame) and enqueues it with a sequence number to `PlanWriter`.
- `PlanWriter` (in `data.program`, application scope, one coroutine, `Mutex`) writes each edit in one Room transaction through the convention's per-field helpers (unchanged values are no-ops). Each edit is a small transaction (a few rows) except duplicate, copy, delete and import (D14, Performance).
- **Overlay reconciliation:** the ViewModel keeps the edits that the stored plan does not include yet and re-applies them on top of each emission. When a write finishes, its edit is marked with the current revision (D6) and leaves the overlay with the first snapshot of that revision or later, or at once if the stored plan already shows it. The UI therefore never flickers back to an older value. On a write failure (not expected) the overlay drops the edit, the stored state shows, and an error snackbar says the change could not be saved.
- **Text and number fields** keep their text in `SavedStateHandle`. Valid values are enqueued after a 300 ms debounce per field (local-user-settings D10) and flushed on leaving the screen, on pane change and in `onCleared`, on the application scope.
- **Undo:** before applying a structural edit, the ViewModel captures its inverse from the pre-edit tree (`PlanEdit.inverse(treeBefore)`): deletes → convention restore of the tombstoned ids (children included, same transaction), duplicates/adds → tombstones of the created ids, reorders → previous order, mode switches and swaps → previous field values for the affected rows. The undo prompt (app-shell D4) carries the inverse. A newer prompt replaces it, and the earlier edit stays. `sync` D11's undo hold, which equals app-shell's undo snackbar window (about 10 s, longer under the accessibility timeout), keeps undone deletes private.
- **Templates and lifecycle** are guarded in `PlanWriter` (no writes to template programs).

Alternatives considered: writing directly from the ViewModel per action without an overlay (UI waits for Room's emission, about one to three frames on large programs, and drag drops would flicker back). Rejected. Event-sourcing the edits into a log table was rejected (extra writes, and per-field merge already gives history-free sync).

### D8. Ordering and positions

- `position` is an integer. A reorder writes positions 0..n−1 for the siblings whose position changed, in one transaction. Duplicates insert after the source by shifting later siblings.
- After concurrent reorders on two devices, per-field merge may produce equal or interleaved positions. Every reader sorts by (position, id), so all devices show the same order (spec "Concurrent reorder"). The next local reorder renumbers cleanly.
- Day labels ("Day N"), "Phase N" and "Session N" fallbacks are derived from the sorted order and never stored.

### D9. Drag reorder (designsystem)

- A small `ReorderableLazyList` helper on top of `LazyColumn` with `LazyListState`: a drag handle per item starts the drag (immediately on the handle, after long-press elsewhere on the row). The dragged item follows the finger through `graphicsLayer { translationY }`, so a drag frame causes no recomposition. When the item's centre crosses a neighbour's centre, the local order list swaps (one small recomposition), and neighbours animate with `Modifier.animateItem()`. One movement can pass several places, because the item is compared with each next neighbour until none is passed. While the dragged item reaches past an edge of the list, the list auto-scrolls with a frame-driven `scrollBy` of up to 20 dp per frame. This also works for a tall day that fills much of the screen.
- A drag is constrained to its group (days inside their phase, blocks inside their session). The local order lives in the screen's UI state during the drag. On drop, one `Reorder` edit is enqueued (D7). A drop at the original index enqueues nothing.
- Haptic feedback on pick-up and drop (`HapticFeedbackType`), and TalkBack custom actions "Move up"/"Move down" on every reorderable item, which enqueue the same `Reorder` edit and announce the new position.
- Drag applies to days and blocks. Phases and sessions reorder through Move up/Move down (assumed: they are few, and folded phase headers make dragging across expanded content awkward).

### D10. Summary lines, inline editing and estimates (`domain.program`, pure)

- `BlockSummary` from the block's working sets and the exercise's `MetricSet`:
  - equal working sets → "N × reps @ weight" (or "N × 0:45", "N × 5 km", "N × 5 km in 25:00", "N × 20 kg · 40 m"), weight with the convention's suffix where it matters (per hand, assistance);
  - customised and different → "N sets · r1/r2/… @ min–max";
  - warm-ups → "+N warm-up";
  - missing targets are left out ("3 × 8").
  Numbers are formatted by `domain.format` with the user's unit (`domain.units`). The summary model keeps tappable segments (sets, reps, weight) for inline editing.
- **Inline editing** (same-for-all blocks only): an `InlineNumberField` (designsystem) replaces the tapped segment with a field plus `IntStepper`-style − / + buttons. Weight steps use the equipment's default increment (assumed: gym-specific increments are a logging concern). Values are parsed by app-shell's strict parser and validated by `PlanRules`.
- **DurationEstimate** (proposed default method, assumed): per set 40 s for reps-based tracking types, the time target for Duration and Distance + Duration (40 s when empty), distance at 10 min/km for Distance and Weight + Distance (40 s when empty), plus the effective cooldown after every set except the last set of the session. The total is rounded up to whole minutes. Out-of-range stored values count as empty.
- **RequiredEquipment**: the set of equipment ids of each live block's effective option across the program, passed to `GymSupportReader` (D16).

### D11. Validation rules (`PlanRules`, pure)

| Value | Rule | Error |
|---|---|---|
| Program name | trimmed, 1–60 code points, no control characters or line breaks | empty, too long, invalid characters |
| Phase / session name | trimmed, 0–40 code points, same characters rule | too long, invalid characters |
| Notes | ≤ 1,000 code points, line breaks allowed, other control characters refused | too long, invalid characters |
| Reps | whole 1–1,000 | out of range |
| Weight | 0–1,000 kg (or lb equivalent), at most 2 fraction digits in the display unit | parser rejection, out of range |
| Time | 1 s–24 h, entered as m:ss or h:mm:ss | out of range |
| Distance | > 0 and ≤ 1,000 km (or mi), at most 3 fraction digits | parser rejection, out of range |
| Cooldown | 0–600 s in 5 s steps | out of range |
| Repeat count | 2–99 | out of range |
| Gap | 0–90 days | out of range |
| Time of day | 00:00–23:59 | none (picker) |
| Limits | ≤ 20 phases, ≤ 60 days per phase, ≤ 5 sessions per day, ≤ 40 blocks per session, ≤ 50 sets per block, ≥ 1 working set | actions not offered |

- Messages are string resources chosen in the UI (app-shell D14 pattern). Invalid values are never enqueued.
- Readers re-validate stored and synced values: unknown codes are preserved and inert (exercise-master-data D9 pattern: a phase with an unknown length kind shows read-only settings, a set with an unknown kind is read-only, a program with an unknown lifecycle shows under Drafts without Start), over-long names are cut with an ellipsis for display, a time of day outside 0–1439 is hidden, a gap, repeat count or cooldown outside its range is brought into range for display without changing the stored value, and items over the limits are shown but the add actions stay hidden.

### D12. Navigation, screens and panes

- **Routes** (type-safe, in the Plan graph): a nested `ProgramEditorRoute(programId)` graph with one destination, `ProgramHomeRoute`, which hosts the program, session and block panes. There are no separate session or block editor routes: the pane navigator holds the open session and block, so the same state serves one, two and three panes and survives rotation. Read-only is not a route argument. It follows from the program having a `default_key`, so it cannot disagree with the data. "+ Exercise" and Swap exercise open exercise-master-data's `ExercisePickerSheet`, and its "New exercise" opens the `ExerciseEditor` route and returns the created exercise with its option, which this change adds as a block. **Adds to `exercise-master-data`'s `ExercisePickerSheet`** (small, in this change): its source is `ExerciseRepository`'s choosable-exercises query (portable-format D10; added here if `portable-format` has not already switched it), it shows the "default exercises are hidden" note with Show while the filter hides defaults, and "New exercise" passes the current search text as the initial movement (exercise-master-data D11/D12).
- **Programs tab** (`programs.ui` in `PlanRoute`): a `LazyColumn` with group headers (Active, Drafts, Completed), stable keys, `StatusPill` per row with `DetailPopup`, row overflow and long-press (Copy, Share, Delete). The empty state shows the catalogue rows with Start and "Start blank". Pinned "New program" opens a bottom sheet with the four ways (spec).
- **Program screen** (list pane): `DenzScaffold`, top bar with name and overflow (Share, Copy, Add phase, Delete), pinned Start/Restart or, read-only, "Use this program" and Start. One `LazyColumn` with flattened items and content types: the "Program name" field (own programs only, autosaved per D7 and validated per D11), credit line, gym support `PillRow`, `PhaseTimeline` (multi-phase only), then per phase a header item (fold toggle, length/gap summary, overflow) and, when open, one item per day containing its session rows (≤ 5) and an "Add day" item. Single-phase programs omit timeline and headers, and the phase settings move into the overflow ("Length and gap"). Fold state is kept in `SavedStateHandle` (initial: current phase open).
- **PhaseTimeline**: a `Canvas`-free row of weighted segments (`Modifier.weight` by days × repeats, a fixed weight for forever and for gaps), labelled, with a merged TalkBack description and tap targets ≥ 48 dp.
- **Session screen**: name, time chip, estimate, then the block rows (`ExerciseTitle` from exercise-master-data D18, summary line with inline fields, drag handle, overflow: Swap exercise, Duplicate, Share, Remove, Move up/down), "+ Exercise" and "Add from file" at the end, pinned "+ Exercise".
- **Block editor**: a full screen on phones, over the session with two panes, and the third pane on large windows (assumed: per-set rows need room). Sections: exercise with Swap, equipment option chips, notes, warm-ups (rows, "Add warm-up"), working sets (same-for-all row or per-set rows, mode switch), cooldown per row with `DurationStepper` and "Use exercise default".
- **Panes**: `ListDetailPaneScaffold` with structure as list pane, session as detail pane and block editor as extra pane. The directive allows 1 pane below 600 dp, 2 panes from 600 dp and 3 panes from 1,200 dp (assumed), driven by the window size class. `ThreePaneScaffoldNavigator` keeps the selected session and block ids (saveable) and handles back and predictive back, closing the rightmost detail first. With two panes the block editor opens over the session in the detail pane while the structure stays beside it, and Back returns to the session. On phones the same navigator shows one pane at a time with app-shell transitions.

### D13. Editing active programs and running workouts

- Plans are ordinary rows. Every edit is stored at once (D7), so "future updates as soon as possible" holds by construction for every reader that observes the plan.
- The past is safe because `workout-logging` copies the targets into the log at session start (owner decision). This change never stores anything a log depends on except ids, which logs must not need to resolve (dependency recorded for `workout-logging`).
- Jank avoidance: plan writes are short transactions on background threads, so they never touch the main thread of a running workout. Large writes (copy, duplicate phase, import, delete program) stay under the Performance targets. Recalculations that depend on the plan (calendar projection, Home cards, recovery checks) belong to their changes, which must run them off the main thread and may defer them while a workout is active (assumed; recorded as a dependency for `scheduling-calendar` and `workout-logging`).

### D14. Copy, duplicate, delete

- `PlanCopier` (pure) takes a subtree and returns new rows with fresh ids from `IdGenerator`, the same positions (the copied root gets the inserted position), `program_id` set to the target program, `default_key` dropped, and a new name for programs and phases. Copies of the user's own programs and phases get " (copy)" (assumed). A copy of a catalogue program, by "Use this program" or "Start", gets " (2)", or the next free number ("(3)", "(4)" and so on) when a live program of the user already has that name (ignoring case). It is the user's own version of the default and not a copy of something they made. The free number is found in the copy's transaction. In both cases a long name is shortened so the result stays within the limit (60 code points for programs). Duplicate inserts after the source and shifts later siblings. Copying a program keeps `credit_name` and sets `lifecycle = draft`.
- Writes run in one transaction in `PlanWriter`. Undo of a duplicate tombstones the created ids.
- **Delete** tombstones the item and its descendants in one transaction (convention parent rule) using `program_id` and parent ids. Undo restores exactly the ids tombstoned by that delete (the inverse carries them), so earlier deletions inside the subtree stay deleted.
- **Make rest day** tombstones the day's sessions with their blocks and sets and sets `rest = 1`. Undo restores both.

### D15. Exercise reference check

`ProgramExerciseReferenceCheck` is contributed to exercise-master-data's `ExerciseReferenceCheck` multibinding set. "Is exercise X referenced" is a Room `Flow<Boolean>`: an `EXISTS` over live `program_block` rows with `exercise_id = X` whose `program_id` is a live program (indexed). Catalogue templates count (assumed), so default exercises they use stay archive-only. "Is option Y referenced" returns false from this contribution (options are locked only by logs; a block whose option disappears falls back per D3).

### D16. Gym support display

The program screen's ViewModel derives `RequiredEquipment` from the tree, applies `distinctUntilChanged`, and `flatMapLatest`s into `GymSupportReader.observe(required)`. The result maps to a `PillRow` of `StatusPill`s ("Central" with an ok icon, "Home" with a warning icon and "missing Cable, Barbell"), each with a `DetailPopup` listing the missing equipment. On narrow screens the pills that do not fit fold into "+N", which opens a scrolling sheet that lists every gym with its missing equipment, so every gym stays reachable from there. Nothing is stored.

### D17. Portable format: plan units in a new schema version

- `schemaVersion` is raised by one from the version current at apply time (portable-format D3 version rules; `gyms` raises it first for its gym section, so this is expected to be 3). Below, "new version" means that number. The new DTOs add three sections and keep all earlier sections unchanged:

| Section | Fields | Rules |
|---|---|---|
| `programs` | `name`, `phases` (routine refs, in order) | 1–20 phases |
| `routines` | `name` (nullable), `length` (`once` \| `repeat` \| `forever`), `repeatCount` (nullable), `gapDays`, `days[]` of `{ rest, sessions (session refs) }` | 1–60 days; rest days have no sessions; training days 1–5 sessions; forever only on a program's last routine |
| `sessions` | `name` (nullable), `timeOfDayMinutes` (nullable), `blocks` (exercise block refs) | 0–40 blocks |
| `exerciseBlocks` (existing section, unchanged) | gains nothing; `customised` is not in the file (assumed: derived on import as "sets differ") | |

- **Single parent rule** (assumed): every routine, session and block is referenced exactly once (by a parent or as the root), and nothing unreachable is kept. This keeps imports as plain tree copies.
- `Migrations`: one step from the previous version to the new version copies the DTOs with empty new sections. Committed fixtures of every earlier version keep importing (portable-format D16), and new-version fixtures and export goldens are added.
- `Limits` gains the plan limits (D11). Total items stay ≤ 5,000 and the file ≤ 1 MiB. The reference large program exports at about 400–600 KB (assumed estimate, checked by a golden-size test).
- **Handlers** (`UnitHandler` multibinding map entries keyed by the unit type codes `exercise_block`, `session`, `routine` and `program`, all root-capable, ordered after the exercise handler): each plans Create rows (random ids, D14 copy rules) under an **import target**. **Adds to `portable-format`** (its D9 `ImportRoute` has no target): `ImportRoute` gains an optional target argument (`Program`, `Day` or `Session` id), `ImportPlanner` passes it to the root handler, `ImportWriter` re-checks it, and the `Done` state's Open navigates to the created or receiving program. Without a target, routine/session/block roots are wrapped in a new draft program (spec), named after the root's name or "Imported program" (assumed). With a target, the root's type must fit it (block → session, session → day, routine → program), otherwise `UnsupportedUnit` with the "cannot be added here" message. Preview counts: phases, days, sessions, exercise blocks, plus the existing exercise counts.
- `ImportWriter` re-checks that the target is still live in its transaction (`ContentChanged` otherwise). The receipt lists the created plan ids, so undo tombstones them.
- **Export** builders per unit with allowlist DTOs. Program credit: `credit_name`, else the user's display name, else none. No credit on other roots (portable-format rule).
- **Default bundle**: the `programs`, `routines` and `sessions` sections are allowed in `denz.defaults`. The defaults plan for them creates rows with path keys and `DefaultIds` (D4). The bundle lint gains: programs keyed, path keys consistent, every referenced exercise is a bundle default, and the bundle generates the "has default programs" constant used by Settings (portable-format D10). The demo program is added when the owner provides it (non-blocking).

### D18. Sync integration

- Six registry entries in `SyncRegistry` and `sync-types.json` with codes equal to table names (`program`, `program_phase`, `program_day`, `program_session`, `program_block`, `program_set`):

| Code | Fields (kind, limits) |
|---|---|
| `program` | `name` text ≤ 60, `lifecycle` code, `credit_name` text ≤ 40 nullable, `default_key` text ≤ 100 nullable |
| `program_phase` | `program_id` ref, `position` integer 0–9,999, `name` text ≤ 40 nullable, `length_kind` code, `repeat_count` integer 2–99 nullable, `gap_days` integer 0–90, `default_key` |
| `program_day` | `program_id`, `phase_id` refs, `position`, `rest` boolean, `default_key` |
| `program_session` | `program_id`, `day_id` refs, `position`, `name` text ≤ 40 nullable, `time_of_day_minutes` integer 0–1439 nullable, `default_key` |
| `program_block` | `program_id`, `session_id`, `exercise_id` refs, `option_id` ref nullable, `position`, `notes` text ≤ 1,000 nullable, `customised` boolean, `default_key` |
| `program_set` | `program_id`, `block_id` refs, `position`, `kind` code, `reps` integer 1–1,000, `weight_kg` real 0–1,000, `duration_seconds` real 1–86,400, `distance_m` real 0–1,000,000, `cooldown_seconds` real 0–600 (all nullable), `default_key` |

- The schema ↔ registry ↔ contract checks and the generic backend tests (sync D4) cover the new types without backend code.
- Partial arrival and deletes need no extra logic: readers hide children of missing or tombstoned parents (D6), delete wins on the server, and catalogue templates are pristine (never uploaded).
- Two-device harness tests cover the spec's sync scenarios (different sets, same field, delete vs edit, concurrent reorder convergence, children before parents, signed-out upload after sign-in).

### D19. Konsist and checks added

| Rule | Purpose |
|---|---|
| `programs.ui`, `data.program`, `domain.program` are allowed packages. `domain.program` imports only `domain..`, Kotlin and the JDK | layout, pure domain |
| `programs.ui` never imports `data.program` `*Dao`/`*Entity` | no Room in UI |
| Only `PlanWriter` calls the program DAOs' write methods | single writer |
| `DefaultIds` callers extended with `data.program` (default program keys only) | one identity rule |

### D20. Database migration

`DenzDatabase` version +1 from the version current at apply time: six tables with indexes on `program_id`, each parent id and `program_block.exercise_id`. Auto-migration where it applies, tested with `MigrationTestHelper` in `connectedCheck`. The schema convention test covers the tables with no allowlist entry.

### D21. Testing approach

| Area (spec requirement) | Test type | Runs in |
|---|---|---|
| `PlanTreeBuilder` (ordering, ties, dangling, effective option/cooldown), `PlanEdit.apply`/`inverse` for every edit (property: apply then inverse restores the tree), `PlanInvariants`, `PlanRules`, `BlockSummary` (da-DK/en-US, kg/lb, every tracking type), `DurationEstimate`, `RequiredEquipment`, `PlanCopier` | Pure JUnit with seeded generated trees | quickCheck |
| Tree build and summary mapping for the large program | JVM micro-timing test with generous bounds | quickCheck |
| Repository and `PlanWriter`: per-field writes, transactions, delete/undo restoring exactly the tombstoned ids, rest day, duplicate, copy (template → program, credit kept), lifecycle, template write refusal, reference check `Flow`, `LocalDataDetector` overrides | Robolectric + in-memory Room + Turbine, fake `Clock`/`IdGenerator` | quickCheck |
| `ProgramEditorViewModel`: optimistic overlay and reconciliation, debounced fields and flush, undo prompts and replacement, fold and pane selection restore after process death | JUnit + coroutines-test + Turbine with fake repositories | quickCheck |
| Screens: Programs tab (groups, empty state, catalogue, sheet), program screen (timeline, folding, single-phase), session (summaries, inline fields, estimate), block editor (modes, warm-ups, options, cooldowns), read-only preview, gym pills, phone/2-pane/3-pane, 200%, TalkBack incl. Move actions | Compose UI on Robolectric + Roborazzi (light/dark, phone/tablet/large, 200%) with ATF | quickCheck |
| Drag reorder: drag gestures, constraint to group, no-op drop, auto-scroll | Compose UI tests with injected pointer input | quickCheck |
| Portable format (new version): earlier-version fixtures unchanged, new-version fixtures, export goldens byte-identical across regions/units, privacy test, single-parent and limit refusals, target fit, wrapping in a draft program, undo, default program bundle import idempotence | JVM + Robolectric through portable-format's pipeline | quickCheck |
| Sync: mapping round trip per type, two-device scenarios | `sync`'s registry checks and two-device harness; backend generic tests over `sync-types.json` | quickCheck / `dotnet test backend` |
| Migration | `MigrationTestHelper` | `connectedCheck` |
| Journey: offline → Plan → Programs → Start blank → phases, days, sessions, blocks, warm-ups, customised sets → drag a day → duplicate → delete with undo → Start → share → import a program file | Maestro flow (smoke tag), StrictMode clean | CI `android-device` |
| Frame timing: scroll and drag in the large program, open program | Macrobenchmark journey with a seeded large program; baseline profile journey extended | nightly / reference device |

## Performance

- **Main-thread impact**:
  - Reads are Room `Flow`s. Tree building, summary and estimate mapping, and gym support run on `Dispatchers.Default`. The main thread only renders flat, stable row models.
  - Edits apply to the in-memory tree (pure, microseconds for field edits) and render in the next frame. Storage runs in `PlanWriter` on the application scope with Room's executors.
  - Drag frames move the item through `graphicsLayer` only. Recomposition happens only when the order changes, and neighbours animate with `animateItem`.
  - Lazy lists use stable keys and content types. A field edit changes one row model, so only that row recomposes.
- **Expected latency** (assumed targets, S25 Ultra, large program of about 4,500 rows):
  - Six table queries on a warm database < 40 ms in total, tree build < 20 ms, UiState mapping < 20 ms: program screen content within 300 ms of navigation without a spinner (the scaffold, top bar and timeline placeholder render in the first frame).
  - Field edit visible in the next frame. Write of a field edit < 20 ms.
  - Re-emission after an edit (all six tables re-read in one transaction, tree rebuilt) < 60 ms, invisible because of the overlay.
  - Duplicate of a 1,500-row phase < 300 ms, copy or delete of the whole program < 1 s, all in the background. The copy appears in the list when stored.
  - Frames while scrolling and dragging: ≥ 95% within the deadline, P99 ≤ 50 ms (app-wide target).
  - Startup unchanged. Nothing in this change runs on the startup path beyond `portable-format`'s existing default content import (a few hundred extra rows when a demo program exists).
- **Memory**: about 4,500 small immutable objects plus row models (well under 5 MB).
- **How measured**: JVM micro-timing tests for tree build, mapping and copy of the large program (generous bounds); a frame-timing macrobenchmark journey that opens, scrolls and drags in a seeded large program, with the nightly 10% regression alert (app-shell D20/D23); the baseline profile journey extended with the Programs tab, program screen, session and block editor; StrictMode in the Maestro flow; the Compose stability check covering the new UiState and row models.

## Security

- **Secretless**: confirmed. No keys, tokens, permissions, network endpoints or CI secrets. Plan data syncs through `sync`'s authenticated channel unchanged. No exception is requested.
- **Assets**: the user's training plans and program credit names. User data, not health data. Stored in the app-private Room database under the existing at-rest protections. Auto-backup stays off.
- **Trust boundaries**: (1) user input in names, notes and numbers; (2) imported plan files from anyone (most exposed input); (3) rows read from disk or received through sync from other app versions; (4) the bundled default programs (build-time trusted, still linted and passed through the same pipeline).
- **Untrusted inputs**:
  - Input is validated by `PlanRules` (D11) and the strict parser. Notes are plain text only, never rendered as links or markup.
  - Files: the existing bounded read, pre-scan, strict decode and validation (portable-format D4) cover the new sections, with the plan limits, the single-parent rule, reference target types, metric-set checks and the forever rule. A hostile file can therefore neither exceed limits nor create cycles or shared subtrees. Imports never write default ids or touch existing rows, and a target must be live and of the right type.
  - Stored and synced values are re-validated on read: unknown codes are inert, dangling items are hidden, out-of-range values do not feed estimates, names are cut for display. Tree building is linear and bounded by the limits, so malformed data cannot cause unbounded work.
  - All SQL uses Room parameterised queries.
- **Privacy**: exports use allowlist DTOs (no ids, times, logs, lifecycle or personal data). Credit is the only personal value, only on programs, and only the user's own display name or the credit already received.
- **Logging**: names, notes and values are never logged (existing Konsist rules for `portable..` and sync apply).
- **Authn/authz**: unchanged. Synced rows are partitioned by the signed-in user's object id (`sync`).

## Cost

No cost impact. No Azure resource or paid service is added. When signed in, a typical program adds a few hundred Table Storage entities (the large reference program about 4,500) and a few transactions per edit, within the approved dev estimate (< $1/month, azure-foundation, decisions brief section 0). Pricing source: https://azure.microsoft.com/pricing/details/storage/tables/. Untouched default programs are never uploaded. Cheaper alternatives are not applicable.

## Risks / Trade-offs

- [Custom drag reorder misbehaves on edge cases (fast flings, auto-scroll, nested fold changes)] → Constrained to one group per drag, gesture tests with injected input, frame-timing benchmark. Fallback: ask the owner to approve a maintained reorderable library (Open Questions). Move up/down always works.
- [Storing "same for all" as equal rows means "3 × 8 → 3 × 10" writes three rows, and concurrent edits on two devices can leave unequal sets in a non-customised block] → The summary shows the real values ("3 sets · 10/8/10"), and the next inline edit writes all rows again. Accepted for the rare case.
- [Concurrent reorders interleave positions] → Deterministic (position, id) order on every device. The result may not match either device's intent, which is accepted under per-field merge.
- [A child edited on one device while its ancestor is deleted on another stays stored but hidden] → Delete wins by design (sync D11). Hidden rows cost a few bytes.
- [The overlay and Room disagree after a failed write] → The overlay drops the failed edit and shows an error snackbar. Writes are local SQLite, so failures are not expected.
- [Templates count as exercise references, so default exercises used by the demo program cannot be deleted] → Consistent with "default items used by plans can only be hidden". Recorded as assumed.
- [A very large program file nears the 1 MiB cap] → The golden-size test tracks the reference program. The cap can be raised in a later format version.
- [`program_id` duplicated on every descendant] → It never changes after creation and makes whole-program reads and deletes single indexed queries. Accepted.
- [ListDetailPaneScaffold's three-pane behaviour on the Tab S9 may differ from the assumed 1,200 dp breakpoint] → The directive is computed by us from the window size class, verified by screenshots at 600, 840 and 1,280 dp and by the owner checkpoint.
- [Downstream changes might forget to keep recalculation off the main thread during workouts] → Recorded as a dependency for `scheduling-calendar` and `workout-logging` (D13).
- Trade-off: no plan history. Logs carry their own snapshot, so editing plans is simple and the past still never changes.

## Migration Plan

- **Database**: version +1 with the six tables and a tested migration (D20). Existing installs get empty plan tables. The default content importer adds catalogue programs when the bundle contains them.
- **Shared format**: `schemaVersion` raised by one with the migration step from the previous version. Files of every earlier version keep importing. Older app versions refuse new-version files with "update the app" (portable-format rule).
- **Plan tab**: the Programs placeholder is replaced. No user data existed there.
- **Rollout**: the existing required checks (`android-quick`, `android-assemble`, `android-device`, and backend checks for the `sync-types.json` entries). No new required checks. After merge, `deploy-dev` deploys the backend allowlist before devices upload plan rows. Until then, rows are kept with a rejection and retried automatically when the server's registry version changes (sync D12).
- **Owner checkpoint**: the owner builds a real program on the S25 Ultra and the Tab S9 (signed in on both for sync) before `recovery-validation` starts.
- **Rollback**: revert the PR. An older build refuses the newer database version, so test devices clear app data (owner test data only, before Play release). Synced plan rows stay in Table Storage and are ignored by older clients.

## Open Questions

- Whether the owner wants a maintained third-party reorderable list library instead of the small custom helper (only if the custom helper fails the frame or gesture tests).
- Assumed parameters that can be tuned without changing the approach: estimate method (40 s per set, 10 min/km), limits (20 phases, 60 days, 5 sessions, 40 blocks, 50 sets), repeat 2–99, gap 0–90 days, 3 default sets per new block, the 1,200 dp three-pane breakpoint, " (copy)" names for copies of own programs and phases.
- Whether an active program needs a "Stop" (back to draft) or "End program" action. Not in the brief; `scheduling-calendar` owns ending phases early.
- The demo program's content and when it arrives (owner, non-blocking).

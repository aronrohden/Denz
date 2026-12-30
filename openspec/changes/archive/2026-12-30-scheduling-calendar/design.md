# Design

## Context

This change builds on unarchived changes and reuses their decisions by name without redefining them:
- `app-shell`: `DenzScaffold`, `PinnedActionBar`, `DenzTopAppBar` with overflow, `StatusPill`/`StatusIcon`, `DetailPopup`, `PillRow`, undo prompts as UiState (its D4), `DenzIcons`, `domain.format` and `RegionalSettings` (locale, 24-hour setting, first day of week incl. the Android regional override, current zone, rebuilt on configuration change and resume), the motion system, the Konsist rules (D18), `quickCheck` (D19), StrictMode (D21), the Maestro smoke flow (D22) and benchmarks with the baseline profile (D23).
- `local-user-settings`: Hilt (D9), `DenzDatabase` and migrations (D4), the **sync-ready entity convention** (D3), `IdGenerator`/`Clock`, the application scope, the device-preferences DataStore (D5).
- `sync`: `SyncRegistry` and `backend/contracts/sync-types.json` (D4 field kinds and checks), per-field merge with delete wins (D7/D8), the undo hold for tombstones (D11: equal to app-shell's undo snackbar window, about 10 s, longer under the platform's accessibility timeout) and the two-device harness (D18).
- `exercise-master-data`: `PlanRoute` with the Calendar placeholder tab (D11), no pager between Plan tabs.
- `program-editor`: `domain.program` (`PlanTree`, `PhaseLength`, `BlockSummary`, `DurationEstimate`), `data.program` (`ProgramRepository` with `start`/`restart`/`complete`, `PlanWriter` with its delete transaction and undo inverse), the program screen (phase headers with overflow, `PhaseTimeline`, fold state "current phase open"), and its recorded dependencies on this change (D5: Start/Restart date choice, anchor reset, current-phase rule, completion; D13: recalculation off the main thread and deferred during workouts).
- `recovery-validation` (applied before this change): `RecoveryExecutionCheck.check(candidate, performed, planned, inputs, crossProgram): List<RecoveryWarning>` with `Moment` (D9/D10), `RecoveryInputsReader` (`Flow<RecoveryInputs>`, mode and cross-program preference, D3), `RecoveryPillMapper` string patterns (D6), and the optional `ProjectedSessionsSource` (`@BindsOptionalOf`, `observeUpcoming(from: LocalDate, days: Int): Flow<List<ProjectedSession>>` with `programId, programName, sessionId, date, timeOfDayMinutes?`, D9), which this change binds (D12).
- Downstream consumers whose designs name this change's outputs: `workout-logging` implements `WorkoutLoggingBridge` exactly as D11 defines it (its D15) and reuses `ProgramRepository.observeSession`, the start rules and `StartAheadSheet`. `home-current` reads `observeProjections` with `SessionPosition` (D6), uses `MissedPrompt`, `PushScopeSheet`, `StartAheadSheet`, the status mapping, `ScheduleActions` and `StartActions` (D2/D8/D14), and extracts `SessionPreview` into a shared destination in its own change.

See proposal.md (Why) for motivation and `specs/scheduling` and `specs/calendar` for the required behaviour.

Constraints that shape the approach:
- **Nothing derived is stored** (brief): dates, statuses, missed state, current phase and completion detection come from a pure calculation. Only start dates (runs) and decisions are stored and synced.
- **Plans are mutable rows** (program-editor D3/D13). The schedule must tolerate edits, deletions and partial sync arrivals at any time without corrupting the past.
- **Workout logging does not exist yet.** This change must define the contract it consumes, and work (and be testable) with no performed sessions.
- **Size.** The program editor's large program has 3 phases × 7 days. The worst plan within limits is 20 phases × 60 days × 99 repeats (about 118,800 day slots) and forever phases. Years of decisions and logs accumulate.

## Goals / Non-Goals

**Goals:**
- One pure, deterministic projection engine (`domain.schedule`) shared by the calendar, the program screen, Home (`home-current`), workout logging and reminders (`timers-notifications`).
- Decisions stored as small, mostly immutable facts whose merge under per-field LWW is trivially convergent.
- Every user action visible at once, written by a single background writer, and undoable through an exact inverse.
- Projection off the main thread, memoised, bounded by a horizon, and measured.

**Non-Goals:**
- No stored projections, schedule caches on disk or derived columns.
- No generic rule engine or plug-in decision types. Decision kinds are a closed set (D4).
- No editing of plan content from the calendar.
- No workout-log storage, log detail screen or start-of-workout logic (workout logging). Only the bridge (D11).
- No recovery rules (recovery-validation). Only the call and the display of its warnings.
- No backend code beyond the `sync-types.json` entries.

## Decisions

### D1. Dependencies and lean-architecture justification

No new dependency needs owner approval.

| Need | Provided by | Status |
|---|---|---|
| Dates, zones, DST arithmetic | `java.time` (`LocalDate`, `ZonedDateTime`, `ZoneId`, epoch days) | Platform (JDK, minSdk 31) |
| Month paging | Compose foundation `HorizontalPager` | Platform |
| Start date picker | Material 3 `DatePicker` in a bottom sheet with `selectableDates` | Platform |
| Time and zone change events | `BroadcastReceiver` for `ACTION_TIME_CHANGED`, `ACTION_TIMEZONE_CHANGED`, `ACTION_DATE_CHANGED` registered while collected | Platform |
| Calendar view preference | Preferences DataStore (local-user-settings D5) | Platform |
| Property-based tests | Hand-written seeded generators on `kotlin.random.Random` (D17) | No dependency |

Deliberately not added: `kotest-property` or `jqwik` (need owner approval; a small seeded generator with printed failing seeds covers the engine), any third-party calendar widget (for example `kizitonwose/Calendar`; needs approval, and a fixed 6 × 7 grid inside a pager is small), `kotlinx-datetime` (`java.time` covers it).

### D2. Package layout additions

```
dk.rohden.denz.domain.schedule   pure: ScheduleSkeleton, SlotKey/OccurrenceKey, Run, Decision (sealed), Performed,
                                 SequenceWalker (lazy slot sequence), ScheduleProjector (dating), Projection,
                                 SessionPosition, ScheduleIntents (intent -> decisions + inverse), StartAheadRule,
                                 CompletionRule, CurrentPhaseRule, ScheduleLimits
dk.rohden.denz.data.schedule     entities + DAOs (program_run, schedule_decision), ScheduleRepository (projections,
                                 pending overlay), ScheduleWriter (single writer), DayTicker, RunCompletionWatcher,
                                 RunBackfill, WorkoutLoggingBridge + NoWorkoutLogging, ScheduleRecoveryAdapter,
                                 ScheduleProjectedSessionsSource (binds recovery-validation's ProjectedSessionsSource)
dk.rohden.denz.schedule.ui       shared schedule UI: StartDateSheet, StartAheadSheet, PushScopeSheet, MissedPrompt,
                                 ScheduleActions (intent -> overlay -> writer -> undo prompt), StartActions (start
                                 rules -> StartAheadSheet -> bridge start), status icon mapping
dk.rohden.denz.calendar.ui       Calendar tab: CalendarViewModel, MonthView, AgendaView, DaySheet,
                                 SessionPreviewRoute + SessionPreviewViewModel
dk.rohden.denz.plan.ui           (exists) PlanRoute: Calendar content and default tab
dk.rohden.denz.programs.ui       (exists) Start/Restart use StartDateSheet; phase actions; current phase from projection
```

- `domain.schedule` is shared by calendar, programs, and later Home, workout logging and reminders, so it meets the "shared by 2+ features" rule. It imports only `domain.program` (types), Kotlin and `java.time`.
- `schedule.ui` holds the UI pieces reused by Calendar, the program screen and later Home (the missed prompt, the action and start helpers). It is a shared UI package like `designsystem`, but schedule-aware. `ScheduleActions` and `StartActions` are plain classes injected into any ViewModel (calendar, preview, program screen, Home), so there is one decision path and one start path.

### D3. Tables

Both tables **follow the sync-ready entity convention**. Only their own fields are listed.

| Table | Field | Type | Notes |
|---|---|---|---|
| `program_run` | `program_id` | TEXT NOT NULL, indexed | |
| | `start_day` | INTEGER NOT NULL | chosen start date as epoch day (region- and zone-neutral), never rewritten; the start date shown is derived (D6) |
| `schedule_decision` | `program_id`, `run_id` | TEXT NOT NULL, indexed | |
| | `kind` | TEXT NOT NULL | code (D4); unknown codes preserved and inert |
| | `phase_id` | TEXT (nullable) | target phase |
| | `iteration` | INTEGER (nullable) | phase run index, 0-based, counting planned and inserted repeats |
| | `day_id` | TEXT (nullable) | target day |
| | `session_id` | TEXT (nullable) | target session |
| | `target_day` | INTEGER (nullable) | epoch day a move places its target on; for `skip_session`, the date the occurrence showed when the user skipped it (null in older rows) |
| | `before_phase_id`, `before_iteration`, `before_day_id` | nullable | start-ahead: the slot the target is placed before |
| | `decided_day` | INTEGER NOT NULL | local epoch day when the decision was made ("never before today" rules) |

- **Current run** of a program = its live run with the greatest (`created_at`, `id`). Older runs are history: their performed sessions show as done, their decisions and missed state are ignored. Two devices starting the same draft offline create two runs. The later one wins deterministically.
- **Decisions are immutable** after creation. Undo tombstones them (convention restore is never needed for decisions). Per-field merge therefore never mixes two decisions, and concurrent decisions are simply both present.
- **Lifecycle** stays in `program.lifecycle` (program-editor). Start, Restart and completion write it in the same transaction as the run or decision.
- Alternatives considered: storing the start date on `program` (no history of runs, and Restart would overwrite the anchor that old logs refer to) was rejected. A JSON list of decisions on the run was rejected by the convention (no per-field merge). Relative shifts ("+N days") instead of absolute `target_day` were rejected because two devices pushing the same day offline would add up to +2 instead of converging on +1.

### D4. Decision kinds

| Kind | Target | Written by | Effect in the walk (D6) |
|---|---|---|---|
| `move_day` | slot (`phase_id`, `iteration`, `day_id`), `target_day` | Push whole day (date + 1), Pick up the slack (earliest missed slot → today) | slot date = max(cursor, `target_day`), unless newer skips overrule it (below) |
| `move_session` | occurrence (slot + `session_id`), `target_day` | Push this session | session date = max(slot date, `target_day`); following slots start after it |
| `skip_session` | occurrence, `target_day` | Skip (one row per session; missed prompt writes one per pending missed session), "Skip them" (one per skipped-over session) | session resolved as skipped and shown on `target_day`; no other session's date changes |
| `end_phase` | slot (first dropped), `decided_day` | End phase | the slot and all remaining slots of the phase (all iterations) are dropped; its gap stays; cursor = max(cursor, `decided_day`). Still applies when the first dropped day is deleted later (D5) |
| `skip_phase` | `phase_id`, `decided_day` | Skip phase | all slots and the gap of the phase are dropped; cursor = max(cursor, `decided_day`) |
| `repeat_phase` | `phase_id` | Repeat once more | each live row adds one iteration after the phase's last iteration |
| `start_ahead` | target slot, before slot (the next planned day), `target_day` (today) | both choices in the start-ahead sheet | the target slot, with the rest days directly after it in the same phase repeat, is taken out of the sequence and placed before the before slot; slot date = max(cursor, `target_day`) until a session of it is performed |

- **Start-ahead, both choices:** one `start_ahead` row moves the started day in front of the next planned day, together with the rest days directly after it in the same phase repeat. Phase gap days do not move with it. The started day's date comes from its performed record once the workout has started (D6). Starting the next planned session early passes no session, so it needs no decision.
- **"Move skipped-over sessions after it"** writes only the `start_ahead` row. The passed days follow in their original order and spacing: Pull, rest, Legs, rest, Next becomes Legs, rest, Pull, rest, Next. This is how the spec's "planned spacing" is read (assumed, for owner review).
- **"Skip them"** writes the `start_ahead` row plus one `skip_session` row per skipped-over session, each with the date that session showed before the choice as `target_day`. All rows of the choice have the same `created_at`, and the projector recognises the choice by a `skip_session` row with the same `created_at` as the `start_ahead` row. The passed stretch runs from the before slot to the target's original place:
  - A passed day whose sessions are all skipped takes no calendar day, and neither do the rest and gap days in the stretch. Its sessions stay shown as skipped on their stored dates. This includes a session in the stretch that was already skipped before the choice.
  - A passed day with an open or performed session takes a day as normal.
- A skip made later, after "Move skipped-over sessions after it", has a later `created_at`. It is an ordinary skip and changes no other date.
- Conflicts on the same target: the decision with the greater (`created_at`, `id`) wins between a move and a skip of the same occurrence (assumed rule, spec "later decision wins"). A winning skip shows the occurrence as skipped on its own `target_day`. A `move_session` that loses to it still holds the following slots back when its `target_day` equals the skip's, because the user then skipped the session on its pushed date: Upper pushed from 31 December to 1 January and then skipped is skipped on 1 January, and Lower keeps its date. A push the skipping device had not seen has another `target_day` and has no effect: when the phone pushes at 08:00 and the offline tablet skips at 09:00, the session is skipped on its original date. A `skip_session` without `target_day` (older row) shows the occurrence on the slot date, and the losing move has no effect. A `move_day` is ignored in the same way when every session of its day has a newer `skip_session` whose `target_day` is earlier than the move's, because the skipping device never saw it. An offline whole-day push and skip therefore converge on the skip on the original date, with later days unmoved. If any session of the day has no such skip, the `move_day` applies. The rule covers every `move_day`, so also an unseen Pick up the slack. Several moves of the same target: the latest wins. Duplicate `repeat_phase` rows from two devices both count (each was a user intent).
- Push offers: today/future → `target_day` = current date + 1; missed → only when the earliest pending missed slot is yesterday, `target_day` = today (assumed spec rule).

### D5. Schedule skeleton and identities

- `ProgramRepository.observeSkeleton(programId)` (added to program-editor's repository): one flow from Room's invalidation tracker on the program, phase, day and session tables. Each change (conflated) reads the program and its phases, days and sessions in one transaction, without blocks and sets, and builds an immutable `ScheduleSkeleton` on `Dispatchers.Default`; an unchanged skeleton is not emitted again (ordered by position, id; dangling children dropped, as `PlanTreeBuilder` does). Each day carries its `created_at` (local date in the current zone) for the "added to the past" rule (D6).
- **Slot key** = (`phase_id`, `iteration`, `day_id`). **Occurrence key** = (`run_id`, slot key, `session_id`). Gap days have keys (`phase_id`, `iteration`, `gap`, index) and cannot be targets.
- Keys survive day reorders and renames. When the user deletes a day or phase, decisions and performed records that reference it no longer match a slot: decisions become inert, performed records still show as done (D9). One exception: an `end_phase` whose first dropped day was deleted still ends the phase, as long as the phase and the iteration exist. Its cutoff is then the iteration: earlier iterations stay whole, in that iteration only sessions already performed or skipped remain, and everything after them is dropped. If the phase is deleted, or the repeat count is lowered so that the iteration no longer exists, the decision is inert. When a repeat count is lowered below an iteration that was performed, that performed record shows as done but outside the walk.

### D6. Projection algorithm (`ScheduleProjector`, pure)

Input: skeleton, current run, its live decisions (sorted by `created_at`, `id`), performed records of the run (D11), today (`LocalDate`), horizon (`LocalDate`). Output: `Projection`.

1. **Sequence.** `SequenceWalker` lazily yields slots: for each phase in order, skip it if a `skip_phase` exists; for iteration 0 until planned repeats + live `repeat_phase` count (infinite for forever), yield its day slots in order; then yield its gap slots (unless skipped). An `end_phase` drops the remaining slots of that phase from its first dropped slot on, or, when that day was deleted, everything from that iteration on except its performed and skipped sessions (D5). `start_ahead` rows reorder: the target slot and the rest days directly after it are yielded before the before slot and not again at their own place. With "Skip them" (D4), slots from the before slot to the target's original place are marked as passed over. Lookups by slot key are O(1) per slot. "Skip them" is the exception: each slot is also checked against every live "Skip them" row, so that part costs slots × "Skip them" rows. This is accepted, because a run has few such rows.
2. **Dating.** A cursor (the next free date) starts at the first slot's performed date if it has one, otherwise at `start_day`. For each slot:
   - A slot whose day was added after the cursor date is passed over without consuming a day (assumed spec rule "day added to the past"). The added date is the local date of the day's `created_at`, but never later than today, so a day dated in the future because this device's clock runs behind is still scheduled. A slot passed over in this way is not part of the run, so its sessions do not count against completion. The same day in a later repeat that the run has not passed is scheduled and counts as usual.
   - **All days of a forever phase replaced:** if every day of a forever phase was added after the cursor date, passing them over would never end. The cursor instead moves to the date the earliest of those days was added, and the phase continues from there. No session is dated, and so none is shown as missed, between the point the schedule had reached and that date. From that date on, sessions get their status as usual.
   - **All days of a fixed-length phase replaced:** if every day of a fixed-length phase was added after the cursor date, the cursor moves to the date the earliest of those days was added in the same way. The phase continues there with the repeat after the highest iteration performed on its replaced (deleted) days, or with the first repeat if none was performed. Records on the new days do not count for this, so performing a new session does not move the phase on to a later repeat. Earlier repeats are not rescheduled, are not part of the run and do not count against completion. These cases differ. The first two are told apart by the state when the new days were added: a later phase had already started if one of its sessions was performed (start instant) or skipped (`created_at` of the `skip_session`) before the earliest `created_at` of the new days. Sessions performed or skipped afterwards never change the case. Known limit: the rule compares the date the days were added with the cursor, not with the dates the phase was performed, so it misses a phase that was trained before its planned start (Risks, deferred).
     - **No repeat left, and no later phase had started when the new days were added:** the last repeat is scheduled once with the new days, from the date the earliest of them was added. Its sessions count against completion, so the edit does not complete the program. It stays scheduled when a later phase starts afterwards, so new sessions the user has not touched show as missed until they are resolved.
     - **Finished phase** (no repeat left, and a later phase had already started when the new days were added): the new days are not scheduled. The walk continues with the phase's gap from the day after the last session performed on the deleted days, not from the date the new days were added, so the edit moves no later session. Exception: deleted rest days (Risks).
     - **Phase ended before its days were replaced** (every current day has a later `created_at` than the `end_phase`): it stays ended (D5). The new days are not scheduled, and replacing the days moves nothing. Exception: deleted rest days (Risks).
     - **Phase ended after its days were replaced:** the rules above for a replaced phase still apply up to the first dropped day. Skipped sessions on the new days stay shown, and the next phase, after any gap, starts on the date the first dropped day had, but never before the `decided_day`.
   - **Anchor by performance:** if any session of the slot is performed, the slot date = the earliest performed local date (D11), and every later slot follows from the day after it, also when that is earlier than planned. This gives "first performed session sets the start date" and "start early".
   - **Limit of the pull:** a performed slot never pulls later slots back past an earlier slot in the sequence that is performed or still open (missed, today or planned). Later slots start no earlier than the day after the latest of those sessions, or the `decided_day` of an earlier `end_phase`/`skip_phase`. Skipped sessions do not limit the pull. Rest and gap days already placed on or after the new date are removed.
   - **Passed over by "Skip them":** a marked slot whose sessions are all skipped, a marked rest day and a marked gap day leave the cursor where it is. Skipped sessions are shown on their stored dates; the rest and gap days are not shown. A marked slot with an open or performed session is dated as normal.
   - **Sliding before the first performance:** while the run has no performed session, the first unresolved slot is placed no earlier than today. Skipped slots still take their days here, so the dates of sessions not yet performed can shift until the first performance sets them (Risks).
   - The latest `move_day` or `start_ahead` of the slot that is not overruled by newer skips (D4): slot date = max(cursor, `target_day`). Otherwise slot date = cursor.
   - `end_phase`/`skip_phase` resumption: cursor = max(cursor, `decided_day`).
   - Each session gets its performed date, else the date of its winning decision (`move_session`: max(slot date, `target_day`); `skip_session`: exactly its `target_day`), else the slot date. The next cursor = max(slot date, every session date in the slot) + 1 day, and after a performed slot no earlier than the limit of the pull. A skipped session's date counts here only when a live `move_session` of the same occurrence has the same `target_day` (D4). Otherwise the skipped date is display only, so starting a session early still pulls later sessions forward past it.
   - The walk stops at the horizon, at the end of a finite sequence or at the walk bounds (D7).
3. **Statuses** per session occurrence: `DONE` (performed), `SKIPPED` (`skip_session`), `MISSED` (date < today, unresolved, not before the first performance), `TODAY` (date = today, unresolved), `PLANNED` (date > today). Rest and gap slots are `REST`.
4. **Derived values** in `Projection`: slots by date (array indexed by epoch day offset), pending missed (ordered), next planned session, current phase (`CurrentPhaseRule`: phase of earliest pending missed, else of next planned, else during a gap the phase it follows, else the first non-skipped phase), start date (the earlier of the planned start, which is where the cursor starts, and the earliest performed date of the run), end date for finite sequences, `isComplete` (`CompletionRule`: finite and every session occurrence performed, skipped or dropped, with the same `end_phase` cutoff as the walk (D5); occurrences that are not part of the run (step 2) and trailing rest/gap ignored).
5. **Position** per occurrence (`SessionPosition`, spec "Scheduled sessions are available to other features"): program name, phase id and name (program-editor's "Phase N" fallback when unnamed), phase number among non-skipped phases and their count, iteration, day number within the phase's days and the day count. Computed in the same walk from the skeleton, so the calendar agenda, the preview and Home (`home-current` D4 position text) use the same values.
- Dates are `LocalDate` and arithmetic is in days (`plusDays`), so DST never moves a session to another date. Times of day are wall-clock minutes. Instants for recovery checks are made with `ZonedDateTime.of(date, time, currentZone)`, which shifts a time in a DST gap forward by the platform rule.
- Complexity is O(slots up to horizon + decisions + performed), plus slots × "Skip them" rows (step 1). Defensive rules: a performed session always shows on its own date, also when that is before an earlier slot in the sequence; later slots then follow the limit of the pull (step 2). Decisions with out-of-range days (before 1970 or after 9999, or more than 10 years from today, assumed) are ignored.

Alternatives considered: storing projected dates and patching them on each decision was rejected (contradicts "calculated, not stored", stale after plan edits and sync). An event-sourced replay of all decisions as date shifts over the whole history was rejected because relative shifts do not converge across devices (D3) and replay cost grows with history.

### D7. Read model, memoisation and recalculation

- `ScheduleRepository.observeProjections(horizon)` combines: active programs (with their current run), per program `observeSkeleton`, live decisions of current runs, performed records (`WorkoutLoggingBridge`), `DayTicker.today`, and the horizon. Each input applies `distinctUntilChanged` on immutable values. The combination is `conflate`d and mapped with `mapLatest` on a dedicated `Dispatchers.Default.limitedParallelism(1)`, so at most one recalculation runs and stale ones are cancelled.
- **Memoisation:** per program, the last (inputs, projection) pair is kept. An input change in one program recomputes only that program. Extending the horizon recomputes the program with the longer horizon (prefix property, tested in D17).
- **Deferral during a workout:** while `WorkoutLoggingBridge.activeWorkout` is true, new skeleton emissions (plan edits) are held and the latest one is applied when the workout ends. Decisions, performed records and today are not held, because they are small, user-caused and needed by the workout itself.
- The repository's flow is shared on the application scope (`WhileSubscribed(5 s)`). `RunCompletionWatcher` subscribes from application start (after the first frame) so completion is detected without the calendar being open.
- Default horizon = today + 400 days (assumed). The agenda extends it by 365 days when scrolled within 60 days of its end. It never goes beyond today + 37,000 days (just over 100 years, so every month the pager can reach is calculated), and never beyond today + 3,652 days for projected sessions (D12).
- **Walk bounds:** the schedule walk always terminates, also for plans that never move the cursor. It has two bounds besides the horizon:
  - **A phase without live days** (rest days count as days) is not iterated and yields no day slots. A phase of fixed length keeps its gap once, after its last repeat. A forever phase has no gap, so the walk goes straight on to the next phase. An `end_phase` on such a phase still applies while the iteration exists (D5): the phase, also a forever phase, is ended, the `decided_day` holds the next phase back, and the phase's gap follows once. A `skip_phase` works as usual.
  - **A forever phase that does not move the cursor**, for example rest days passed over by "Skip them", stops the walk after more than 10,000 iterations in a row in which no slot moved the cursor. One iteration is one repeat of the phase's days. The projection then counts as calculated to the horizon, with no end date. Phases of fixed length need no such bound, because their repeats are limited to 10,000.

### D8. Write path, optimistic updates and undo

- User intents (`Push(scope)`, `Skip(scope)`, `PickUp`, `EndPhase`, `SkipPhase`, `RepeatPhase`, `StartAhead(mode)`, `Start(date)`, `Restart(date)`) go through pure `ScheduleIntents.plan(projection, intent, today, ids)`, which returns the rows to insert (and lifecycle change) plus their inverse (ids to tombstone, lifecycle to restore). Availability rules (Push only when allowed, Skip phase only before the phase's first performance, no Repeat on forever) live here and drive which actions the UI offers.
- `ScheduleActions` (shared by every screen with schedule actions) adds the planned decisions to the pending overlay held by `ScheduleRepository`, which merges it into its decision input at once, so every screen sees the recalculated projection without waiting for Room (one recalculation, D7 latency). `ScheduleWriter` (application scope, single coroutine with a `Mutex`) writes each intent in one Room transaction: run + lifecycle for Start/Restart (`ProgramRepository` per-field helpers), decisions, and lifecycle `completed` when the projection with the new decisions is complete. The overlay entry disappears when the write commits.
- **Undo** (app-shell D4 prompt, shown for app-shell's undo snackbar window: about 10 s, longer under the platform's accessibility timeout) carries the inverse: tombstone the created decision or run ids and restore the previous lifecycle. A newer prompt replaces the older one and the older decision stays. Sync's undo hold (equal to that window) applies to tombstones only: it delays the upload of an undo's tombstone, but a new decision may already have been uploaded before the user taps Undo, so another device can briefly show a decision that is then undone (accepted; both converge). Undone program deletes stay private (the restore lands inside the hold).
- `RunCompletionWatcher` writes `completed` only (never back to active) for completions not caused by an undoable decision (for example the last session performed or plan edits removing the remaining days). Completed programs are reactivated only by an undo inverse or Restart.
- **Program delete:** program-editor's `PlanWriter` delete transaction also tombstones the program's `program_run` and `schedule_decision` rows (convention parent rule), and its undo inverse restores exactly those ids.
- **Backfill:** `RunBackfill` runs once per start in the background and creates a run for every active program without a live run, with `start_day` = the local date of `lifecycle_changed_at` (assumed). It covers programs started before this change. Two devices backfilling create two runs with the same start day, which is harmless (D3).

### D9. Performed sessions outside the walk and the "Other" row

Performed records that do not match an occurrence of a current run (quick workouts, completed or deleted programs, earlier runs, deleted days) are shown on their own local date: in the program's row if the program is active, otherwise in the "Other" row. Calendar history therefore depends only on logs, never on the current plan.

### D10. Today, time zones and the day ticker

- `DayTicker.today: Flow<ScheduleDay>` (date + zone) emits on collection, at the next local midnight (delay computed from the injected `Clock` and the current zone, re-armed after each emission), on time, date and zone change broadcasts, and when `RegionalSettings` changes zone on resume. Tests drive it with a fake clock and zone provider.
- Performed dates use the zone stored with the log (D11), so travel never changes them. Planned dates and "today" use the current zone. Week grids use `RegionalSettings.firstDayOfWeek`.
- Konsist already bans no-argument `LocalDate.now()`. The ticker is the source of "today" for every schedule calculation. Two places in `data.schedule` and `calendar.ui` read the date from the injected `Clock` directly: `CalendarViewModel` for the loading placeholder (today and the visible month until the first snapshot arrives), and `ScheduleProjectedSessionsSource` to work out how long a horizon to request. Neither decides a session's date or status.

### D11. Contract with workout logging (`WorkoutLoggingBridge`)

The single seam to `workout-logging`, justified because the brief asks this change to define the interface it consumes and workout logging comes later. Workout logging replaces the binding with `WorkoutLoggingBridgeImpl` (its D15, members exactly as below; its `workout_log` stores the occurrence key incl. `iteration` and the start zone). This change binds `NoWorkoutLogging` (no performed sessions, `canStart = false`, `activeWorkout = false`).

| Member | Meaning |
|---|---|
| `observePerformed(runIds): Flow<List<Performed>>` | performed records of the given runs |
| `observePerformedInRange(from, to): Flow<List<Performed>>` | all performed records (also quick workouts) whose local date is in the range, for history and the "Other" row |
| `activeWorkout: Flow<Boolean>` | a workout is in progress |
| `canStart: Boolean` | Start actions are shown |
| `start(occurrence)` | start the planned session (workout logging snapshots targets) |
| `logDestination(logId)` | navigation target of the log detail screen |

`Performed` = optional `OccurrenceKey` (null for quick workouts), `programId`, `logId`, `startedAt: Instant`, `zoneId`, `state` (`STARTED` | `COMPLETED` | `AUTO_FINISHED`), display name and program name from the log's snapshot, and `exerciseIds` (exercises of the log with at least one completed set; needed because `RecoveryExecutionCheck` takes performed sessions with the exercises actually done, recovery-validation D10). Workout logging must store the occurrence key and the zone with each log and fill `exerciseIds` (dependency recorded; workout-logging's D15 lists it among the bridge members). A discarded log simply disappears from the flow, and the schedule recalculates.

### D12. Recovery integration

- **Execution-time warnings** (`ScheduleRecoveryAdapter`, `data.schedule`): after Push, Pick up the slack and a start-ahead choice (candidates: the moved sessions), for the session preview before Start or Start early (candidate: that session now), and continuously for the window today − 7 to today + 14 days (assumed) while the Calendar or a preview is shown (candidates: planned sessions in the window), the adapter calls `RecoveryExecutionCheck.check(candidate, performed, planned, inputs, crossProgram)` on `Dispatchers.Default` with:
  - `candidate`: the session's exercise ids (from `ProgramRepository.observeSession`), program id and a `Moment`: the current instant for Start/Start early, otherwise its projected date at its time of day, or a date-only `Moment` when untimed (recovery-validation D10), so it counts by date exactly as in the editor's cross-program pills;
  - `performed`: `Performed` records of the last 7 days from `observePerformedInRange` with their `exerciseIds`, program id and `startedAt`;
  - `planned`: projected sessions of all active programs as `Moment(date, time?)` (untimed stays untimed, recovery-validation D9), excluding the candidate;
  - `inputs` and `crossProgram` from `RecoveryInputsReader`. Mode Off returns no warnings, and every mode (including Refuse) returns warnings only.
- Warnings appear as `StatusPill`s on affected sessions (aggregated per row with `PillRow`) with `DetailPopup` reasons using `RecoveryPillMapper`'s string pattern, next to Start/Start early in the preview, and the undo snackbar text names the first one ("Pushed · Chest 24 h/48 h"). They never block or undo anything.
- **Projected sessions for cross-program checks** (`ScheduleProjectedSessionsSource`): this change provides the binding for recovery-validation's optional `ProjectedSessionsSource`. `observeUpcoming(from, days)` maps the shared `observeProjections` flow (no second projection) to `ProjectedSession(programId, programName, sessionId, date, timeOfDayMinutes?)` for `PLANNED` and `TODAY` occurrences of active programs' current runs in the range, ordered by date, time and program order, with `distinctUntilChanged`. Requested ranges beyond the default horizon extend it, up to 3,652 days from today (D7). With the binding in place, recovery-validation's `CrossProgramFindings` turns on without changes on its side.

### D13. Start, Restart and phase actions in the program screen

- Program-editor's Start and Restart actions open `StartDateSheet` (Today preselected, Tomorrow, Pick a date with `DatePicker` limited to today or later). Confirm → `ScheduleWriter` writes run + lifecycle (catalogue Start: copy + run + lifecycle in one transaction, extending program-editor D14). Back closes without writing.
- Program-editor's current-phase rule is replaced by `Projection.currentPhase` (fold state and timeline marker). Draft and completed programs keep opening their first phase.
- Phase header overflow (and the top-bar overflow for single-phase programs) of an active program gains End phase, Skip phase and Repeat once more, offered per `ScheduleIntents` availability.

### D14. Calendar UI

- **PlanRoute:** initial tab becomes Calendar (assumed). The Calendar placeholder is replaced by `CalendarContent`. The view toggle (segmented Month | List) is at the top of the tab content, above the missed prompts, and the Today action is in the month view's controls beside the previous and next buttons. The top bar gains no calendar actions. The list opens at today. The calendar has no pinned primary action (assumed: nothing primary to add here).
- **CalendarViewModel** (Plan root entry scope) maps projections and performed-in-range records into `CalendarUiState` on `Dispatchers.Default`: view mode (DataStore key `calendar_view`, default month), the visible month model, agenda pages, missed prompts per program, recovery pills, empty state. Row models are flat and `@Immutable` with precomputed strings and content descriptions.
- **Month view:** `HorizontalPager` with a virtual page range of ±1,200 months around the current month (assumed) and `beyondViewportPageCount = 1`. A page is a fixed 6 × 7 grid of `Row`s (no lazy grid). Month models are computed for the visible page ± 1 and kept in an LRU of 5. Each cell shows its date, the today marker and up to N program rows (N from cell height: 3 on phones at 100% font, assumed), each a status icon (plus session name on ≥ 600 dp), then "+N". Each cell is one merged semantics node with the full description (spec). Tap opens `DaySheet` (modal bottom sheet listing that day's sessions of all programs, with status, time and row actions).
- **Agenda view:** `LazyColumn` with stable keys (epoch day / occurrence) and content types (week header, day header, session row, rest-run row). Initial position today. Earlier pages load back to the earliest run start or performed record, later pages up to the horizon. Ordering in a day: timed sessions by time, then untimed by program order (start date, name) and plan order.
- **Status mapping** (shared in `schedule.ui`): done = check (progress colour), missed = event busy (missed colour), skipped = skip (on-surface-variant), today = today ring (primary), planned = outlined circle (outline), rest = bedtime (on-surface-variant). Names and descriptions from string resources. Icons from `DenzIcons`.
- **Taps:** done → `WorkoutLoggingBridge.logDestination` (when absent, a `DetailPopup` with status and date); missed → missed actions in a sheet; skipped and rest → `DetailPopup`; today/future → `SessionPreview`.
- **SessionPreview** route (Plan graph, also reachable from Home later): `SessionPreviewViewModel` reads the occurrence from the projection and the session's blocks through `ProgramRepository.observeSession(sessionId)` (added: blocks + sets of one session) with `BlockSummary` and `DurationEstimate`. Pinned primary: Start (today) or Start early (future) when `canStart` and no workout is active, with the execution-time recovery pills for starting now beside it (D12). Top bar: Push, Skip and overflow "Open in program". The header shows the `SessionPosition` text. Start/Start early go through `StartActions` (start rules from D4 and `StartAheadRule`, `StartAheadSheet` when needed, then `WorkoutLoggingBridge.start(occurrence)`), the same path Home's cards use. The route is self-contained (arguments: occurrence key) so `home-current` can extract it into a shared destination.
- **MissedPrompt** (`schedule.ui`): a reusable stateless composable taking a per-program model (program, count, earliest date, which actions are available) and action callbacks wired to `ScheduleActions`, with no Calendar-specific layout. Calendar shows one per program above the month grid or agenda. `home-current` places the same component on its next-workout card (dependency recorded). `PushScopeSheet` asks "This session" or "Whole day" when the day has 2+ sessions of that program.
- **Empty state:** no active program and no performed record → message and "Go to Programs" that selects the Programs tab.

### D15. Sync integration

| Code | Fields (kind, limits) |
|---|---|
| `program_run` | `program_id` ref, `start_day` integer 0–2,932,896 |
| `schedule_decision` | `program_id`, `run_id` refs, `kind` code, `phase_id`, `day_id`, `session_id`, `before_phase_id`, `before_day_id` refs nullable, `iteration`, `before_iteration` integer 0–10,000 nullable, `target_day` integer 0–2,932,896 nullable, `decided_day` integer 0–2,932,896 |

- Entries added to `SyncRegistry` and `sync-types.json`. The schema ↔ registry ↔ contract checks and the generic backend tests cover them.
- Convergence: decisions are immutable and keyed by random ids, so merges only add rows or tombstones. All devices order them by (`created_at`, `id`) and run the same pure projection, so equal data gives equal schedules. Two-device harness tests cover the spec scenarios (push shown on the other device, offline push vs skip, start on the tablet, delete with undo).
- Partial arrival (decision before its run or program) is inert until the referenced rows arrive.

### D16. Konsist and checks added

| Rule | Purpose |
|---|---|
| `domain.schedule`, `data.schedule`, `schedule.ui`, `calendar.ui` are allowed packages. `domain.schedule` imports only `domain..`, Kotlin and `java.time` | layout, pure domain |
| `calendar.ui` and `schedule.ui` never import `*Dao`/`*Entity` | no Room in UI |
| Only `ScheduleWriter` (and program-editor's `PlanWriter` delete) call the schedule DAOs' write methods | single writer |
| `ScheduleProjector` and `domain.schedule` never call `LocalDate.now`/`ZoneId.systemDefault` | today and zone are inputs |

### D17. Testing approach

| Area (spec requirement) | Test type | Runs in |
|---|---|---|
| Every scheduling scenario (dates, repeats, gaps, forever, start/restart, first performance, sliding, later phase, missed, push scopes, skip, pick-up, end/skip/repeat phase, start early, start-ahead modes, multiple programs, times, current phase, completion, plan edits, contract states, DST, travel, midnight, untrusted data) | Pure JUnit example tests on `ScheduleProjector`/`ScheduleIntents` with fixed dates and zones (Europe/Copenhagen, America/New_York) | quickCheck |
| Engine properties | Property tests with hand-written generators (below) | quickCheck |
| Projection timing (one program and three programs one year ahead, worst-case plan with 500 decisions and 300 performed records) | JVM micro-timing with generous bounds | quickCheck |
| DAOs, `ScheduleWriter` transactions, undo inverses, completion writes, program delete cascade and undo, `RunBackfill`, `DayTicker` with fake clock and broadcasts, deferral while `activeWorkout` | Robolectric + in-memory Room + Turbine, fake `Clock`/`IdGenerator`/bridge | quickCheck |
| ViewModels: calendar state, optimistic overlay through `ScheduleActions`, prompts, preview actions through `StartActions`, start sheets, recovery pill mapping and the adapter's arguments with a fake `RecoveryExecutionCheck` | JUnit + coroutines-test + Turbine | quickCheck |
| `SessionPosition` (phase number among non-skipped phases, day number, unnamed-phase fallback) and `ScheduleProjectedSessionsSource` (range, only planned/today occurrences of active programs, same dates as the projection, recovery-validation's `CrossProgramFindings` lighting up with the binding) | Pure JUnit and Turbine with fakes | quickCheck |
| Screens: Plan default tab, month (da-DK Monday, en-US Sunday, today, "+N", tablet names), agenda (rows, rest runs, ordering), statuses in greyscale, sheets, preview, prompt, empty state, 200%, TalkBack descriptions | Compose UI on Robolectric + Roborazzi (light/dark, phone/tablet, 200%) with ATF | quickCheck |
| Sync: registry/contract checks, two-device scenarios | sync's checks and harness; backend generic tests | quickCheck / `dotnet test backend` |
| Migration | `MigrationTestHelper` | `connectedCheck` |
| Journey: offline → Programs → Start with Tomorrow → Calendar month → list → push with undo → skip → airplane-mode relaunch | Maestro flow (smoke tag), StrictMode clean | CI `android-device` |
| Month swipe and agenda scroll frame timing with three seeded programs | Macrobenchmark; baseline profile journey extended | nightly / reference device |

**Property generators (hand-written, seeded):** a `ScheduleGen` builds random skeletons (1–5 phases, 1–14 days, rest ratio, 1–3 sessions with optional times, repeats 1–5 or forever on the last phase, gaps 0–7), random start days, random sequences of user intents applied through `ScheduleIntents` at random advancing "today"s, and random performed records on projected or earlier dates. Each property runs over fixed seeds plus 500 random seeds per `quickCheck` run (assumed). A failure prints the seed and a shrunk case (drop decisions, phases and days one at a time while the property still fails). Properties:
1. Determinism: shuffling storage order of decisions and performed records gives the same projection.
2. Slot dates of slots with an open session never decrease along the walk, and every session has exactly one date. Performed and skipped sessions keep their own dates, which can be out of order, and rest and gap days can disappear (D6).
3. Conservation: every session occurrence of a finite sequence appears exactly once with a status, unless it was dropped by End or Skip phase or is not part of the run (days added to the passed part, and repeats that are not scheduled again after all days of a phase were replaced, D6).
4. Skip changes no other occurrence's date, also after a push or a start-ahead. The "Skip them" choice is a start-ahead, not a Skip.
5. Push moves its target exactly one day later and moves no occurrence earlier.
6. Pick up the slack leaves no pending missed session and keeps order and spacing after the target.
7. Performed occurrences are shown on their performed local date, independent of the current zone.
8. Intent then inverse gives the identical projection.
9. Prefix: the projection to horizon H1 is a prefix of the projection to H2 > H1, also for forever phases.
10. Memoised recalculation equals a fresh calculation.
11. `isComplete` holds exactly when every occurrence that is part of a finite run is resolved or dropped (D6).

## Performance

- **Main-thread impact**:
  - Projection, calendar mapping, recovery checks and month models run on `Dispatchers.Default` (projection on a single-parallelism view). The main thread only renders immutable models. One exception: until the first snapshot arrives, the loading placeholder works out the 42 dates of the visible month's grid on the main thread. This is trivial date arithmetic, not a schedule calculation.
  - Month pages are fixed grids with precomputed cell models. A page change recomposes one page, and neighbours are prepared off-screen.
  - The agenda is lazy with stable keys and content types.
  - Plan-edit recalculation is held while a workout runs (D7). The workout screen never waits on scheduling.
- **Expected latency** (assumed targets, S25 Ultra):
  - One program one year ahead: ≤ 30 ms; three programs: ≤ 100 ms (spec). The worst-case plan within limits stays linear in the horizon.
  - Calendar tab first content ≤ 300 ms after opening without a blank frame (the scaffold, tab row and an empty grid of the right month render in the first frame).
  - Decision to updated dates: one recalculation (≤ 100 ms) through the overlay, written in < 20 ms in the background.
  - Month swipe and agenda scroll: ≥ 95% frames within the deadline, P99 ≤ 50 ms (app-wide target).
  - Startup: `RunCompletionWatcher` and `RunBackfill` start after the first frame on background dispatchers. Cold start stays within app-shell targets.
- **Memory**: a one-year projection is about 400 slots per program plus date-indexed arrays (well under 1 MB for three programs). Month LRU holds 5 pages.
- **How measured**: JVM micro-timing tests in `quickCheck` (generous bounds against CI variance), the frame-timing macrobenchmark journey (month swipe through 12 months, agenda fling) with the nightly 10% regression alert, the baseline profile journey extended with Calendar, previews and sheets, StrictMode in the Maestro flow, and the Compose stability check covering the new UiState and row models.

## Security

- **Secretless**: confirmed. No keys, tokens, permissions, endpoints or CI secrets. Runs and decisions sync through `sync`'s authenticated channel unchanged. No exception is requested.
- **Assets**: training dates and schedule decisions. User data, not health data. Stored in the app-private Room database under the existing at-rest protections. Auto-backup stays off.
- **Trust boundaries**: (1) user input (dates from the picker, limited to today or later); (2) rows from disk or sync written by other app versions or devices; (3) performed records from workout logging (same process, still validated); (4) time and zone broadcasts from the platform (only trigger a recalculation).
- **Untrusted inputs**: unknown decision kinds are preserved and inert, dangling references are inert (except an `end_phase` whose day was deleted, which still ends its existing phase, D5), day numbers are range-checked, iterations are bounded, and the walk is bounded by the horizon, the plan limits and the walk bounds (D7), so hostile synced data cannot cause unbounded work. All SQL uses Room parameterised queries.
- **Broadcast receivers** are registered dynamically with `RECEIVER_NOT_EXPORTED` where applicable (system broadcasts), no new exported components.
- **Logging**: session names and dates are never logged.
- **Authn/authz**: unchanged. Synced rows are partitioned by the signed-in user's object id (`sync`).

## Cost

No cost impact. No Azure resource or paid service is added. When signed in, each Start adds one Table Storage entity and each decision one (a few per week in normal use), within the approved dev estimate (< $1/month, azure-foundation, decisions brief section 0). Pricing source: https://azure.microsoft.com/pricing/details/storage/tables/. Cheaper alternatives are not applicable.

## Risks / Trade-offs

- [The owner may read Push, Skip and Pick up the slack differently (for example Push of an older miss moving it to today)] → The owner's definitions are kept (Push = move forward, session or whole day; Skip = drop and continue as scheduled; Pick up the slack = re-anchor from today after longer breaks); only the split between short and long misses is assumed (Open Questions). Rules are isolated in `ScheduleIntents` and listed as assumed in the spec. A change of meaning is a small `/opsx-update` without changing the engine.
- [Absolute `target_day` means a pushed day does not follow a later pull-forward of earlier sessions] → Accepted: an explicit placement wins over spacing. It converges across devices, which relative shifts would not.
- [Plan edits during a run (reorder, delete, repeat count changes) can re-flow unresolved dates between performed sessions] → Anchoring by performed sessions limits re-flow to the stretch after the last performed session, days added to the passed part are passed over, and history comes only from logs (D9). Covered by property 3 and the plan-edit scenarios.
- [A missed or otherwise open earlier session limits how far a session performed early pulls later days back] → Accepted: later days never land before a session the user still has to resolve. Resolving it with Skip removes the limit.
- ["Skip them" is recognised by equal `created_at` values, so an unrelated skip at the same instant on another device would be read as part of it] → Accepted: both have to happen in the same millisecond in one run, all devices still converge, and no extra field is needed.
- [**Deferred, must be fixed before `workout-logging` ships:** when a phase was trained before its planned start and all its days are then replaced, the phase is scheduled again and later sessions move, because the rule for replaced days compares the edit date with the cursor (the planned start), not with when the phase was performed (D6)] → Cannot happen in this change, because no session is performed until `workout-logging` exists. Workaround: End phase. Tracked in Open Questions.
- [Deleting rest days in a finished or ended phase, also when all its days are replaced, can move a later session that is not yet performed earlier by that many days, because rest days leave no record of the days they took] → Accepted: performed sessions keep their dates, and Push moves the session back.
- [Before the first performance, skipped slots still take days while the start slides to today, so the dates of sessions not yet performed can shift] → Accepted: nothing is shown as missed in this period, and the first performed session sets the dates.
- [Clock skew between devices decides which of two conflicting decisions wins] → Same accepted model as all per-field LWW data. Both devices converge on the same result.
- [`workout-logging` needs a different contract] → Its design already implements D11 as written, including `Performed.exerciseIds` (its D15). The bridge is one interface with a no-op binding, so a later addition is local to the bridge.
- [Start is hidden until workout logging exists, so the owner cannot try start-early in this change] → Covered by tests with a fake bridge. The PR says so.
- [`DayTicker` misses a midnight while the process is frozen] → It also re-emits on resume and on platform date/time broadcasts.
- [Pager with ±1,200 virtual months] → Pages are created lazily, only the visible ± 1 are computed. 200 years either way is more than any history.
- [Long histories with many runs and decisions] → Only current runs are projected. Older runs contribute performed records only.
- Trade-off: no stored schedule means every device recalculates. Accepted for correctness under sync; the cost is milliseconds.

## Migration Plan

- **Database**: from version 7 to 9 with Room auto-migrations: version 8 adds `program_run` and version 9 adds `schedule_decision` (indexes on `program_id`, `run_id`), tested with `MigrationTestHelper`. The schema convention test covers both tables with no allowlist entry.
- **Existing active programs**: `RunBackfill` (D8) gives them a run, so their schedules appear without user action.
- **Plan tab**: the Calendar placeholder is replaced and Calendar becomes the default tab. No user data existed there.
- **Rollout**: the existing required checks (`android-quick`, `android-assemble`, `android-device`, and backend checks for the `sync-types.json` entries). No new required checks. After merge, `deploy-dev` deploys the backend allowlist before devices upload runs and decisions. Until then rows are kept with a rejection and retried automatically when the server's registry version changes (sync D12).
- **Rollback**: revert the PR. An older build refuses the newer database version, so test devices clear app data (owner test data only, before Play release). Synced runs and decisions stay in Table Storage and are ignored by older clients.

## Open Questions

- **Owner confirmation of the missed-session split (assumed)**: the owner's definitions are Push = move forward (this session or the whole day), Skip = drop and continue as scheduled, Pick up the slack = re-anchor from today after longer breaks. This design assumes the split: Push is offered for a missed session only when it is from yesterday; Skip on the prompt skips all pending missed sessions of the program; older misses are resolved with Skip or Pick up the slack; a later conflicting decision on the same session wins.
- **For `workout-logging`, before it ships (deferred fix):** a phase trained before its planned start whose days are then all replaced must not be scheduled again. The rule for replaced days (D6) has to take into account when the phase was performed, with a test for this case (Risks).
- **Owner review of "planned spacing" after a start-ahead (assumed)**: with "Move skipped-over sessions after it", the started day takes the rest days directly after it along, and the passed days follow in their original order and spacing (D4).
- Assumed parameters that can be tuned without changing the approach: horizon 400 days and 365-day extension, recovery window −7/+14 days, 3 rows per phone day cell, ±1,200 pager months, 500 property seeds per run, the 10-year sanity bound for decision days.
- Exact placement of the missed prompt on Home's next-workout card (owned by `home-current`).

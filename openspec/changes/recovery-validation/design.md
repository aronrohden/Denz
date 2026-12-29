# Design

## Context

This change builds on unarchived changes and reuses their decisions by name without redefining them:
- `app-shell`: `StatusPill`/`StatusIcon`, `PillRow` with "+N" aggregation, `DetailPopup` (rich tooltip or bottom sheet, long-press plain tooltip), undo prompts and one-shot prompts as UiState (its D4), `DenzIcons`, `domain.format` and `RegionalSettings`, the Konsist rules (D18), `quickCheck` (D19), StrictMode (D21), the Maestro smoke flow (D22) and benchmarks with the baseline profile (D23).
- `local-user-settings`: `DenzDatabase` and migrations (D4), the sync-ready entity convention (D3), `user_preferences` as a synced singleton and the rule for adding preferences (D5), `UserPreferencesRepository` with optimistic per-field writes, the shared single-choice component (D8), and `SettingsViewModel`/`SettingsUiState` with sections composed in code (D10).
- `sync`: `SyncRegistry` and `backend/contracts/sync-types.json` (D4), default-valued fields and pristine singletons (D10).
- `exercise-master-data`: `muscle_group.recovery_seconds` and `archived`, `exercise.primary_muscle_id`/`secondary_muscle_id`/`tertiary_muscle_id` (D3), the "muscles worked" answer (all roles count, archived included, deleted excluded), recovery bounds 0–168 h in `domain.exercise`, `muscleGroupEditorDestination()` for direct links (D11), and the Settings > Planning section (D14) that this change adds rows to.
- `program-editor`: `domain.program` (`PlanTree`, `PlanEdit` with `apply`/`inverse`, `PlanInvariants`, `PhaseLength`), `ProgramRepository.observeTree` and `PlanTreeBuilder` (D6), the optimistic overlay, single writer and undo inverses (D7), positions and derived day labels (D8), the drag reorder helper with local order in UI state (D9), validation rules and limits (D11), the `ProgramEditor` graph, screens and panes (D12), read-only templates (D4), lifecycle (D5) and the gym support `PillRow` in the program header (D16, unchanged here).

See proposal.md (Why) for motivation and `specs/recovery-validation` for the required behaviour.

Constraints that shape the approach:
- **Refuse must decide before an edit shows.** program-editor applies every edit to the in-memory tree in the next frame (D7). A refused edit must never appear and then vanish, so the check must run inside the edit pipeline, before the overlay, within one frame.
- **Two kinds of time.** Within a program, timing is the plan sequence (day offsets, optional wall-clock times, repetitions, gaps). Between programs and at execution time, only calendar dates or real instants exist. `scheduling-calendar` (written in parallel) owns those dates.
- **Downstream callers.** `scheduling-calendar` (cross-program projection, push, pick up, start early) and `workout-logging` (quick and extra workouts) call the check with their own times. It must therefore be pure and shared. `scheduling-calendar` is implemented after this change, so the projection reaches this change only through an explicit hook (`ProjectedSessionsSource`, D9) that stays empty until `scheduling-calendar` binds it. The execution-time check is named `RecoveryExecutionCheck`, the name `scheduling-calendar` and `workout-logging` use.

## Goals / Non-Goals

**Goals:**
- One pure recovery engine (`domain.recovery`) with two entry points: the plan-sequence check and the timed check.
- Incremental re-checks in well under one frame for typical programs, with memoised per-session and per-phase work.
- A Refuse gate inside the program editor's edit pipeline that compares conflict identities before and after an edit.
- Pills, reasons and actions built from app-shell's shared patterns with no new components beyond recovery-specific content.
- Two synced user preferences, added by the established rule.

**Non-Goals:**
- No stored recovery results, no new synced entity type, no new table.
- No calendar projection, no execution-time UI (`scheduling-calendar`, `workout-logging` show their own warnings).
- No changes to gym support (gyms D8, program-editor D16).
- No refusal outside the editor's own user edits (imports, copies, sync, master data, undo).
- No weighting by role, volume or effort.

## Decisions

### D1. Dependencies and lean-architecture justification

No new dependency needs owner approval.

| Need | Provided by | Status |
|---|---|---|
| Pure engine, bitsets, time arithmetic | Kotlin stdlib, `java.time` (`LocalDate`, `ZonedDateTime`, `Duration`) | JDK |
| Off-main-thread, serialised evaluation | kotlinx.coroutines (injected `Dispatchers.Default`, `Mutex`) | Exists |
| Optional projection provider (D9) | Hilt `@BindsOptionalOf` | Platform |
| Pills, tooltip, sheet | app-shell `StatusPill`, `PillRow`, `DetailPopup` (Material 3 rich tooltip and modal bottom sheet) | Exists |
| Settings rows | local-user-settings single-choice component, Material 3 `Switch` | Exists / Platform |

### D2. Package layout additions

```
dk.rohden.denz.domain.recovery    pure: RecoveryMode, RecoveryInputs (sanitised periods, exercise muscle sets),
                                  MuscleSet (bitset over interned muscle ids), SequenceCompiler (PlanTree -> phases of
                                  SessionSlots), PlanRecoveryChecker (in-phase, wrap-around, transition), Conflict +
                                  ConflictKey, RecoveryReport, RecoveryMemo (session/phase caches), NewConflicts
                                  (before/after diff), Moment + TimedRecoveryChecker (cross-program and execution),
                                  RecoveryExecutionCheck
dk.rohden.denz.data.recovery      RecoveryInputsReader (master data + preferences -> Flow<RecoveryInputs>),
                                  ProjectedSessionsSource (optional binding, D9), CrossProgramFindings
dk.rohden.denz.recovery.ui        RecoveryPillMapper (row pill models and strings), RecoveryDetailContent (tooltip and
                                  sheet content), ConflictListSheet, MoveDaySheet, RefusalSheet, string resources
dk.rohden.denz.programs.ui        (exists) ProgramEditorViewModel gains RecoveryEvaluator use, the Refuse gate and
                                  pill fields on row models
dk.rohden.denz.settings.ui        (exists) two rows in the Planning section
```

- `domain.recovery` is shared by `programs.ui` (this change), `scheduling-calendar` and `workout-logging`, which meets the "shared by 2+ features" rule. It imports only `domain.program`, `domain.exercise`, Kotlin and the JDK.
- `data.recovery` is shared data access for the same three consumers.

### D3. Inputs (`RecoveryInputsReader`)

- One `Flow<RecoveryInputs>` combining: live muscle groups (not tombstoned, archived included) with `recovery_seconds`; live exercises with their three muscle ids (ids of deleted groups dropped); `user_preferences.recovery_mode` and `cross_program_recovery`. Mapping runs on `Dispatchers.Default`, followed by `distinctUntilChanged`.
- Muscle ids are interned to small indexes, and each exercise gets a `MuscleSet` (a `LongArray` bitset). A union of a session's blocks is a few word-wise ORs.
- `RecoveryInputs` carries a monotonically increasing `version`, so memo entries (D5) know when master data or periods changed.
- **Sanitising** (spec "Stored and synced data cannot break the check"): a recovery period that is NaN, infinite or negative becomes 48 h. A period above 168 h becomes 168 h. A period of 0 h means "never conflicts", and its muscle is skipped. An unknown `recovery_mode` code reads as `Warn`, while the stored text stays as it is (exercise-master-data D9 pattern).

### D4. Plan-sequence model and check (`SequenceCompiler`, `PlanRecoveryChecker`)

**Compilation.** For each live phase in order, using the tree from program-editor D6 with the overlay applied:
- `length`: `once` → 1 repetition, `repeat` → `repeat_count` clamped to 2–99, `forever` → open (last phase only, program-editor invariant). An unknown length kind counts as `once`. Gap clamped to 0–90 days.
- `cycleDays` = number of live days. Each training day yields `SessionSlot(day, timeMinutes?, order, sessionId, muscles)`. `muscles` is the union of the block exercises' `MuscleSet`s. Blocks whose exercise is unresolved contribute nothing, and slots with empty muscles are dropped. A `time_of_day_minutes` outside 0–1439 counts as untimed.
- **Same-day order** (assumed): a stable sort of the day's sessions in day order, keyed by time. An untimed session takes the key of the previous session in day order, or −1 if it is first. Untimed sessions therefore stay where they are among their neighbours, and their elapsed time to a same-day neighbour is 0.

**Elapsed time** between slots a (earlier) and b, in minutes: `(b.absDay − a.absDay) × 1440 + (a and b both timed ? b.time − a.time : 0)`. Plan time uses nominal 24 h days and ignores DST, because no dates exist.

**Check**, per program, in one pass over phases with a per-muscle `lastSeen` map (absolute day, time, slot):
1. **In-phase**: walk the first repetition's slots in order. For each muscle m of a slot, compare with `lastSeen[m]` (from this phase or, for a phase's first occurrence of m, from an earlier phase). If `elapsed < recovery(m)`, add a `Conflict` on the later slot. The kind is `InPhase`, or `Transition` when the earlier slot is in another phase.
2. **Wrap-around** for `repeat` and `forever` phases: for each muscle m in the phase, with first occurrence f and last occurrence l in the cycle, `elapsed = (cycleDays − l.day + f.day) × 1440 + timeDiff(l, f)`. If `elapsed < recovery(m)`, add a `WrapAround` conflict on f with earlier = l (the previous repetition). A muscle that occurs once compares the slot with itself one cycle later.
3. **Transition carry**: after the phase, `lastSeen[m]` moves to l in the last repetition, at absolute day `phaseStart + (reps − 1) × cycleDays + l.day`. The next phase starts at `phaseStart + reps × cycleDays + gapDays`. Phases that do not work m leave `lastSeen[m]` untouched, so the spec's "phase in between" case falls out of the pass.

- `Conflict(key, muscleId, earlierSlotRef, laterSessionId, elapsedMinutes, requiredMinutes)` with `ConflictKey(muscleId, earlierSessionId, laterSessionId, kind)`. Repeated repetitions are identical, so checking one repetition plus wrap and carry covers every repetition.
- `RecoveryReport` indexes conflicts by later session id, and the count of distinct sessions with conflicts feeds the program pill.
- Cost is O(slots × muscles per slot + phases × muscles), linear in plan size (see Security, "Bounded work").

### D5. Memoisation and incremental evaluation (`RecoveryMemo`, `RecoveryEvaluator`)

- `RecoveryEvaluator` lives in the `ProgramEditorViewModel` and runs on the ViewModel's injected dispatcher (`Dispatchers.Default` in production). A lock (`Mutex`) runs one check at a time, so two checks never use the memo at once.
- **Session cache**: `sessionId → (blockExerciseIds, inputs.version) → MuscleSet`. A field edit on a set leaves the key unchanged, and nothing is recomputed.
- **Phase cache**: `phaseId → fingerprint → PhaseResult` (in-phase conflicts with carried entry state excluded, wrap conflicts, first and last occurrence per muscle, cycle length). The fingerprint covers ordered `(day id, rest, session ids, times, session MuscleSet identity)`, length, repeat count and inputs version. After an edit, only phases whose fingerprint changed are recompiled. The transition pass (step 3 of D4, plus first-occurrence comparisons against carried state) is always rerun, at O(phases × muscles).
- Results are plain immutable values, so a candidate evaluation (D8) uses the same caches without disturbing the current report.
- When the ViewModel is cleared, the caches go with it. Nothing is stored.

### D6. Editor integration in Warn and Refuse modes

- `ProgramEditorViewModel` (program-editor D6) combines the overlay tree, `RecoveryInputs` and `CrossProgramFindings` (D9). Whenever any of them emits, it asks the evaluator for a `RecoveryReport`, and the report goes into the same `Dispatchers.Default` mapping that builds the row models. A pill therefore appears and disappears in the same emission as the edit that caused it (spec "Pills follow edits at once").
- Row models gain `recoveryPill: RecoveryPillModel?` (session rows on the program screen, block rows on the session screen) and `ProgramUiState.recoveryCount`. `RecoveryPillMapper` picks the worst conflict (lowest elapsed/required ratio, ties by name in region collation), and builds "Chest 24h/48h", "+N", the TalkBack description and the warning icon. Elapsed hours are rounded down and required hours are whole hours. A block row is flagged when its exercise `MuscleSet` intersects the conflicting muscles of its session.
- The header `PillRow` gains a `StatusPill` "N recovery warnings". It comes first, before the gym support pills, so they do not push it behind "+N". Tapping it opens `ConflictListSheet`. If the pill itself does not fit (for example at 200% font), choosing it in the "+N" list opens the same sheet. Choosing a line uses the program screen's existing fold state and `LazyListState` to open the phase and scroll to the session item.
- A pill tap opens `DetailPopup` with `RecoveryDetailContent`: one conflict → rich tooltip, or the bottom sheet when the reason is longer than `DetailPopup` allows in a tooltip (120 characters); several → bottom sheet with one line per conflict and a Change recovery action per muscle group. Reasons use program-editor's derived day, phase and session labels (D8) and say "previous repetition" for `WrapAround`. A reason names the phase only when the program has more than one phase, as the editor hides phase headers for one-phase programs.
- Mode `Off`: the evaluator is not called, and the report is empty.
- The read-only template preview (program-editor D4) runs the same check. `RecoveryDetailContent` hides Move day and Swap exercise when `readOnly`.

### D7. Actions

- **Move day** (`MoveDaySheet`): offered for within-program conflicts when the phase has from 2 days up to the per-phase day limit (60, program-editor D11) and the program is editable. When the sheet opens, the evaluator computes, for every target position, the report after a candidate `Reorder(phaseId, order)`. Each position is marked "clears", "still conflicts" or, in Refuse mode, "unavailable" when `NewConflicts` (D8) is not empty. Up to 59 candidates, each a single-phase recompile plus the carry pass, fit well inside the budget. Positions show a placeholder until ready. Choosing a position enqueues the same `Reorder` edit as a drag (program-editor D7/D9), with its undo prompt.
- **Swap exercise**: from a block pill it opens program-editor's exercise swap for that block. From a session row pill it navigates to `SessionEditor(sessionId)`, where the block pills mark the blocks to change. A swap passes through the Refuse gate like any edit.
- **Change recovery**: navigates to `muscleGroupEditorDestination(muscleId)`, which the `ProgramEditor` graph includes (exercise-master-data D11). Back returns to the editor. A changed period flows through `RecoveryInputsReader` and updates every pill.
- Cross-program conflicts offer Swap exercise and Change recovery only.

### D8. Refuse gate

- **Where**: in `ProgramEditorViewModel`'s edit pipeline (program-editor D7), between `PlanInvariants.normalise` and applying the overlay or enqueueing to `PlanWriter`.
- **Which edits**: user plan edits from editor actions that can change the sequence's muscles or timing: add, duplicate, remove and reorder of phases, days, sessions and blocks; swap exercise; make rest day and back; session time; phase length, repeat count and gap. Field edits on sets, notes and names skip the gate. Undo inverses, imports, program copies, Start on a template, sync pulls and master-data edits never pass through the gate.
- **How**: if the mode is `Refuse`, the evaluator computes the candidate report for `edit.apply(tree)` and `NewConflicts = keys(after) − keys(before)`, using within-program keys only. If it is empty, the edit proceeds unchanged. If not, the edit is dropped. Nothing is applied, enqueued or stored, and no undo prompt appears. The ViewModel emits a one-shot `RefusalUiState` (app-shell D4 pattern) with the worst new conflict.
- **Conflict identity**: `ConflictKey(muscle, earlier session id, later session id, kind)`. Moving a day keeps existing keys, so a shorter existing conflict is not new (assumed). Duplicates create new ids and therefore new keys, so a duplicate that conflicts is refused.
- **Drag**: the drag's local order lives in UI state (program-editor D9). On refusal the local order resets to the tree's order, and `animateItem` moves the day back.
- **Explanation** (`RefusalSheet` through `DetailPopup` as a bottom sheet): "Not saved", the muscle group, elapsed and required time and the earlier session, a Change recovery action, and the Recovery check single-choice inline (the same preference). Changing it there does not retry the edit (assumed). The title is a polite live region, so TalkBack announces it.
- **Ordering**: edits are already serialised (sequence numbers). The check runs on the evaluator's dispatcher and never blocks the main thread. Editor state is changed only on the main thread.
  - While a check runs, later gated edits wait in a queue and are applied in order.
  - Typed edits made meanwhile are kept. If the plan changed during the check, the gate checks the edit again against the current plan.
  - Accepted edits are still saved if the editor closes during the check.

### D9. Cross-program checks

- `ProjectedSessionsSource` (in `data.recovery`): `observeUpcoming(from: LocalDate, days: Int): Flow<List<ProjectedSession>>` with `(programId, programName, sessionId, date, timeOfDayMinutes?)`. It is declared with `@BindsOptionalOf`. No binding exists in this change, so cross-program findings are empty and checks stay within each program. This is an explicit hook that **adds to `scheduling-calendar`**: that change binds it to `ScheduleRepository.observeProjections` (its D7), mapping each projected occurrence to a `ProjectedSession` and keeping an untimed session untimed (`timeOfDayMinutes = null`). `scheduling-calendar` names this binding as `ScheduleProjectedSessionsSource` (its D12). `workout-logging` reads the same source.
- `CrossProgramFindings`: when the mode is not `Off`, `cross_program_recovery` is on and a source is bound, it observes the next 28 days (assumed) from today in the phone's zone for programs whose lifecycle is `active`. It resolves each projected session's muscles from `ProgramRepository.observeTree` of the active programs (through the session cache), and runs `TimedRecoveryChecker`. It keeps only pairs from different programs (`kind = CrossProgram`, key includes the other program id), indexed by the later session id. The editor shows them on the session row of the program being viewed. They never enter `NewConflicts`.
- **Moments** (`Moment`): a projected session is `(date, time?)`. A performed session is an exact `Instant` converted to the phone's zone, so it is always timed. Elapsed between two timed moments is the real `Duration` between their zoned date-times (DST-correct). Otherwise it is `days between dates × 24 h`, and 0 on the same date, matching the plan rule.
- The app `Clock` uses the phone's zone, read at process start. A zone change while the app runs takes effect at the next process start.
- Recomputation is off the main thread, `distinctUntilChanged` on inputs, and only for active programs.

### D10. Execution-time check (`RecoveryExecutionCheck`, pure)

- `check(candidate, performed, planned, inputs, crossProgram): List<RecoveryWarning>`. The candidate is a session or quick workout with exercise ids, a program id (nullable for quick workouts) and a `Moment`: timed for a started or quick workout, date-only for a projected session without a time of day (for example a pushed session). `performed` holds exercise ids actually done, a program id and the actual instant. `planned` holds projected sessions with their muscles resolved, excluding the candidate itself. Elapsed time follows the `Moment` rules of D9, so an untimed planned session counts by date exactly as in cross-program checks.
- The check is window-agnostic: callers choose how much history and projection to pass (`scheduling-calendar`: today − 7 to today + 14 days; `workout-logging`: performed workouts of the last 7 days and projected sessions of the next 7 days). A window shorter than the longest recovery period (168 h) can miss an earlier session; the callers' windows cover it.
- For each muscle of the candidate: the nearest earlier occurrence among performed sessions (any program, assumed) and planned sessions projected before the candidate, and the nearest later planned occurrence. A warning is returned when the earlier gap is below the candidate muscle's recovery, or when the later gap is below the later session's need. Planned sessions of other programs count only when `crossProgram` is on. Mode `Off` returns an empty list. Every mode returns warnings only. There is no blocking result type.
- `RecoveryWarning(muscleId, otherRef (performed log id or projected session), direction (before | after), elapsed, required)`. Callers (`scheduling-calendar`, `workout-logging`) render it with app-shell patterns and their own strings, and supply performed sessions from their logs (dependency recorded).

### D11. Settings and sync

- `user_preferences` gains `recovery_mode TEXT NOT NULL DEFAULT 'warn'` (`off` | `warn` | `refuse`, unknown preserved) and `cross_program_recovery INTEGER NOT NULL DEFAULT 0`, each with `_changed_at` set to 0 for the existing row (local-user-settings D4/D5 rule). They are default-valued fields under sync D10, so a fresh device never overwrites an account's choice.
- `SyncRegistry` and `sync-types.json`: the `user_preferences` registration gains `recovery_mode` (code) and `cross_program_recovery` (boolean). The schema ↔ registry ↔ contract checks and generic backend tests cover them.
- `SettingsViewModel`/`SettingsUiState` gain both fields. Settings > Planning (exercise-master-data D14) gains, after "PB minimum reps (default)": the single-choice row "Recovery check" (Off / Warn / Refuse, with one-line supporting text each) and the switch "Programs affect each other" with supporting text ("Check recovery between active programs using their calendar dates"). Writes are optimistic through `UserPreferencesRepository`.
- `DenzDatabase` version +1 from the version current at apply time, with a tested migration.

### D12. Accessibility and strings

- Pills use `StatusPill` with the warning icon and text, so status never relies on colour alone. The content description reads "Recovery warning: Chest, 24 of 48 hours, and 1 more" (plural-aware string resources). Touch targets are at least 48 dp.
- `RefusalSheet`'s title is a polite live region. `MoveDaySheet` items expose their state ("clears conflict", "unavailable") in their descriptions.
- All text is in string resources. Hours use `domain.format` numbers.

### D13. Konsist additions

| Rule | Purpose |
|---|---|
| `domain.recovery`, `data.recovery`, `recovery.ui` are allowed packages. `domain.recovery` imports only `domain..`, Kotlin and the JDK | layout, pure domain |
| `recovery.ui` never imports DAOs or entities | no Room in UI |
| `RecoveryEvaluator` is used only from ViewModels and `data.recovery`, never from composables | no checks during composition |

### D14. Testing approach

| Area (spec requirement) | Test type | Runs in |
|---|---|---|
| `PlanRecoveryChecker`: thresholds, equal-is-enough, 0 h, previous-only, all tags, archived/deleted/untagged, timed/untimed/same-day order, rest days, wrap-around (N, forever, one-day), transitions, gaps, phases in between, sanitising | Pure JUnit with hand-built trees, plus seeded property tests comparing with a brute-force reference that unrolls repetitions explicitly | quickCheck |
| `RecoveryMemo`: cache hits on field edits, recompiles only changed phases, invalidation by inputs version; results identical to cold evaluation (property) | Pure JUnit | quickCheck |
| `NewConflicts` and gate policy: every gated edit type, exempt paths, shorter-is-not-new, duplicates | Pure JUnit + ViewModel tests | quickCheck |
| `TimedRecoveryChecker`, `RecoveryExecutionCheck`: moments, DST transitions in `Europe/Copenhagen` and `America/New_York`, cross-program filter, Off, before/after warnings | Pure JUnit with fixed zones | quickCheck |
| `RecoveryInputsReader`: archived vs deleted groups, preference mapping, unknown mode preserved | Robolectric + in-memory Room + Turbine | quickCheck |
| `ProgramEditorViewModel`: pills in the same emission as edits, Refuse drop with no write, drag reset, undo always applied, mode switch live, cross-program findings with a fake `ProjectedSessionsSource`, none without a binding | JUnit + coroutines-test + Turbine with fakes | quickCheck |
| Screens: session and block pills, "+N", header count and list sheet, tooltip vs sheet, Move day sheet states, refusal sheet, read-only preview, Settings rows, phone/tablet, light/dark, 200%, TalkBack | Compose UI on Robolectric + Roborazzi with ATF | quickCheck |
| Settings sync: mapping round trip for both fields, two-device harness (different settings both kept, same setting latest wins) | `sync`'s registry checks and harness; backend generic tests | quickCheck / `dotnet test backend` |
| Migration | `MigrationTestHelper` | `connectedCheck` |
| Journey: offline → program with Chest on Day 1 and Day 2 → pill → tooltip → Move day → undo → Settings Refuse → add conflicting exercise refused → Change recovery clears | Maestro flow (smoke tag), StrictMode clean | CI `android-device` |
| Timing: incremental check on the typical program, full check on the large reference program | JVM micro-timing tests with generous bounds, plus a macrobenchmark edit journey | quickCheck / nightly |

## Performance

- **Main-thread impact**: none. The check runs on the ViewModel's injected dispatcher (`Dispatchers.Default` in production), one at a time behind a lock. Pill strings are precomputed in row models. The Refuse gate suspends the edit coroutine and never blocks the main thread. Composables only render pill models.
- **Expected latency** (assumed targets, S25 Ultra):
  - Incremental check after one edit on a typical program (3 phases × 7 days × 2 sessions × 8 blocks): < 1 ms expected, budget 16 ms including the gate. An applied or refused edit therefore still shows in the next frame (program-editor D7).
  - Full cold check of the large reference program (~4,500 rows, 63 sessions, 630 blocks): < 5 ms expected, budget 50 ms, run when the editor opens and when inputs change.
  - Move day sheet: up to 59 candidate evaluations < 30 ms in total, with placeholders until ready.
  - Cross-program findings over 28 days for up to 5 active programs: < 10 ms, recomputed only when the projection or inputs change.
  - Memory: caches hold one `MuscleSet` per session and one result per phase (kilobytes).
- **Startup**: unchanged. Nothing runs before a program screen opens, except the preference fields read with the existing row.
- **How measured**: JVM micro-timing tests with generous bounds for incremental, full and Move day evaluation on the typical and large programs; property tests proving the memo gives cold results; the frame-timing macrobenchmark journey from program-editor extended with edits that trigger re-checks (nightly 10% regression alert); StrictMode in the Maestro flow; the Compose stability check covering the new pill models.

## Security

- **Secretless**: confirmed. No keys, tokens, permissions, network endpoints or CI secrets are added. The two preference fields sync through `sync`'s authenticated channel unchanged. No exception is requested.
- **Assets**: the user's plans, master data and two preferences. All are user data and stored in the app-private database. Recovery results are derived and never stored, logged or synced.
- **Trust boundaries**: plan and master data from files, sync or older and newer app versions are untrusted (program-editor and exercise-master-data already re-validate on read). This change adds its own sanitising of recovery periods, times, phase lengths, repeat counts, gaps and the mode code (D3, D4).
- **Bounded work**: evaluation is linear in plan size. The editor and import limits cap plan size, but synced rows can exceed them. Move day checks every position, so it is not offered above the per-phase day limit and can be cancelled. The conflict list is lazy. Checks run off the main thread.
- **Logging**: muscle names, session names and conflict details are never logged.
- **Authn/authz**: unchanged.

## Cost

No cost impact. No Azure resource or paid service is added. Two extra fields on the existing per-user preferences entity in Table Storage are a negligible change within the approved dev estimate (< $1/month, azure-foundation). Pricing source: https://azure.microsoft.com/pricing/details/storage/tables/. Cheaper alternatives are not applicable.

## Risks / Trade-offs

- [The gate adds a suspension to every gated edit, and a slow evaluation would delay the edit by a frame] → Incremental memo, measured budget of 16 ms with micro-timing tests and the macrobenchmark. Field edits skip the gate.
- [Conflict identity by session ids treats a duplicated day's conflicts as new, so Refuse refuses some duplicates] → Accepted. It matches "refuse new conflicts", and the explanation offers Change recovery or switching the mode.
- [Treating untimed same-day sessions as the same moment flags e.g. a morning run and an evening leg session as 0 h] → Matches the owner's assumption. Users can set session times to get exact gaps. Recorded as assumed.
- [Nominal 24 h days in the plan ignore DST] → Plan sequences have no dates. Real instants are DST-correct in the timed checker.
- [Cross-program checks depend on `scheduling-calendar`] → Optional binding. Until it exists, checks stay within each program, and the setting is stored and synced so it takes effect as soon as the projection is bound.
- [A recovery period change in Refuse mode creates conflicts that were never refused] → By design (spec "Existing conflicts stay usable"). They are flagged.
- [Undo can bring a conflict back in Refuse mode] → Assumed. Undo restores a state the user already had, and refusing it would break the undo model.
- [Performed sessions from other programs always count at execution time, even with "Programs affect each other" off] → Assumed (the body does not know programs). Open question for the owner.
- [Recovery is one period per muscle group, with all tags counting fully] → Owner decision. Weighting is FUTURE.

## Migration Plan

- **Database**: version +1 adding the two `user_preferences` columns with defaults and change time 0, with a tested migration. Existing users get Warn and "Programs affect each other" off.
- **Sync**: the backend allowlist (`sync-types.json`) gains the two fields. After merge, `deploy-dev` deploys it. Until then, the preference row is rejected and retried automatically when the registry version changes (sync D12).
- **Editor**: existing programs are only flagged, never changed. Switching to Refuse never rewrites or locks anything.
- **Rollout**: the existing required checks (`android-quick`, `android-assemble`, `android-device`, backend checks for the contract change). No new required checks.
- **Downstream**: `scheduling-calendar` binds `ProjectedSessionsSource` and calls `RecoveryExecutionCheck` from its recovery warning adapter (`data.schedule`) for push, pick up and start early. `workout-logging` calls it for quick workouts and for exercises added or swapped in during a workout. Both are recorded as dependencies; names and inputs are aligned with those changes (scheduling-calendar D12, workout-logging D12/D15).
- **Rollback**: revert the PR. An older build refuses the newer database version, so test devices clear app data (owner test data only, before Play release). The two synced fields are ignored by older clients.

## Open Questions

- Whether performed sessions of other programs should count at execution time when "Programs affect each other" is off (assumed: yes).
- Whether "Programs affect each other" should default to on (assumed: off).
- Assumed parameters that can be tuned without changing the approach: the 28-day cross-program horizon, elapsed hours rounded down, the worst-conflict rule for the pill, the clamping of out-of-range recovery periods to 48 h or 168 h.
- Whether Refuse should also refuse duplicates whose conflicts copy an existing conflict pattern (assumed: yes, they are new conflicts).

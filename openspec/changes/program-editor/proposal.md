# Proposal

## Why

Denz now knows exercises, equipment, gyms and how to share content, but a user still cannot plan training. Every later feature that matters day to day (recovery checks, the calendar, workout logging, Home cards, records) needs a plan to work from: a program with phases, days, sessions, exercise blocks and set targets. The editor must suit a novice who only wants to pick a ready program and press Start, and an experienced lifter who wants per-set targets, phase gaps and several timed sessions a day, without two different tools or data models. It must stay fast for large programs and must never lose an edit, offline or signed out. This is also the owner's hands-on checkpoint: building a real program on the phone and the tablet shows whether the planning model works before workout logging is built on it.

## What Changes

- **Programs tab** in Plan (replaces the placeholder): the user's programs grouped by lifecycle (Active, Drafts, Completed), several of which can be active at once, and the default programs catalogue (MVP: the owner's demo program when provided) offered only while "Show default programs" is on.
- **Program structure**: program > phases (routines) > days > sessions > exercise blocks > sets, all stored as ordinary user data. A program with a single phase hides the phase layer in the UI so it feels like just a routine.
- **Depth layers, one model**: layer 0 pick a default program and Start; layer 1 swap an exercise or change 3 × 8 to 4 × 10; layer 2 add days and sessions, reorder, rest days, warm-up sets, phase length; layer 3 per-set targets and cooldowns, phase gaps, several timed sessions per day, custom exercises. Every layer edits the same plan.
- **New program** from a default program (catalogue), a copy of one of the user's programs, an imported file, or blank.
- **Program screen**: a phase timeline for the big picture, phases folded and expandable (the current phase opens by itself), no pagination, long programs stay smooth. Gym support is shown as information only (for example "[ok] Central, [!] Home missing Cable, Barbell"), computed by `gyms`. The program's credit (author name) is shown when the program came from someone else.
- **Phase settings**: length runs once, repeats N times, or repeats forever, plus an optional gap (break) after the phase.
- **Days**: ordered list with drag reorder (and an accessible move action), rest days, one or more sessions per day (default one), each with an optional time of day. Duplicate works for phases, days, sessions and exercise blocks.
- **Session**: exercise blocks as one summary line each (for example "3 × 8 @ 60 kg"), numbers editable inline, an "+ Exercise" picker that respects "Show default exercises", and an estimated duration (sets × per-set time + cooldowns, proposed default method).
- **Exercise block**: sets are "same for all sets" by default, and "Customise each set" opens per-set rows. Optional warm-up sets are kept separate from working sets and are marked so later features never count them for records, progression or "completed in full". The block has a planned equipment option, and each set can override its cooldown (default from the exercise, 90 s).
- **Editing feel**: autosave, undo snackbar, no confirmation dialogs, no Save buttons. Tablets show two or three panes side by side (phase/day structure > session > block).
- **Lifecycle**: draft → active (Start) → completed (a fixed-length program that ended). A completed program keeps its history and can be restarted. Start hands over to scheduling for the start date when that change exists (assumed).
- **Plan versioning rule**: plans stay editable. The past is never changed: a started workout keeps the plan it started with (the snapshot itself is taken by `workout-logging`). Editing an active program changes future sessions as soon as possible, and any update that would cause stutter while a workout runs waits until that workout ends.
- **Sharing**: program, phase (routine), session and exercise block can be shared as files and imported. Program files carry the author credit, and no other unit does. Exercise block import is turned on here. The shared format gains a new version for these units, and older files stay importable.
- **Exercise references**: exercises used by a program can only be archived, not deleted, and their tracking type becomes locked (`exercise-master-data`'s reference check).
- **Sync**: all plan data syncs with the account like other facts.

### Non-goals

- Onboarding or program wizard, and AI or automatic program generation (FUTURE).
- Supersets, drop sets, RPE/RIR effort targets (FUTURE).
- Muscle recovery checks on plans and the "Programs affect each other" setting (`recovery-validation`).
- Start-date selection, the calendar, projected dates, push/skip/pick-up, ending a phase early and inserting phase repeats (`scheduling-calendar`). This change only offers Start and the lifecycle states.
- Logging workouts, taking the plan snapshot, swaps during a workout, rest timers (`workout-logging`, `timers-notifications`).
- Personal records, progression suggestions and "completed in full" rules (`workout-logging`, `records-summary`). This change only marks warm-ups so those features can exclude them.
- Home workout cards and body maps (`home-current`).
- Exercise instructions or media, a marketplace, share codes, QR or social sharing (FUTURE).
- Authoring the demo program's content. The owner writes it, and it never blocks this change.

## Capabilities

### New Capabilities
- `programs`: the plan data and its rules: program structure (phases, days, sessions, exercise blocks, set targets), phase length and gaps, warm-up versus working sets, planned equipment and cooldown overrides, program lifecycle (draft, active, completed, restart), creating programs (default catalogue, copy, import, blank), default programs and their visibility, program credit, sharing and importing program, phase, session and exercise block units, plan versioning towards workouts, exercise references, validation of plan data from input, files and sync, and plan sync.
- `plan-editor`: the editing experience in Plan > Programs: Programs tab, program screen with phase timeline and folded phases, single-phase presentation, day list with drag reorder, rest days and timed sessions, duplicate at every level, session screen with summary lines, inline editing, exercise picker and estimated duration, exercise block editor (same for all sets, customise each set, warm-ups, equipment, cooldowns), gym support display, depth layers, autosave and undo, tablet panes, accessibility and editor performance.

### Modified Capabilities
- None. Behaviour owned by other unarchived changes (exercise references in `exercise-master-data`, the shared format in `portable-format`, gym support in `gyms`, the sync registry in `sync`) is used through their defined extension points, and this change's own requirements describe what it adds. Two small additions to those changes' code are made here and recorded in the design: an optional import target for the import screen (`portable-format`), and the hidden-defaults note and prefilled name in the shared exercise picker (`exercise-master-data`).

## Impact

- **Code**: Android only. New plan storage and rules, the Programs tab and the editor screens in the Plan graph, contributions to existing extension points (exercise reference check, sync registry, portable-format unit handlers, default content bundle), and a database migration. No new backend code beyond registering the new synced types in the backend's type allowlist. No infrastructure change.
- **Dependencies on other changes**: requires `app-shell` (shared UI patterns, formatting, harness), `local-user-settings` (sync-ready entity convention, database, display name for credit), `sync` (entity registration and allowlist), `sign-in` (local-data check), `exercise-master-data` (exercises, equipment options, default cooldown, Plan tabs, reference check), `portable-format` (format, import preview, default content, "Show default programs" and "Show default exercises") and `gyms` (gym support computation). `recovery-validation`, `scheduling-calendar`, `workout-logging`, `timers-notifications`, `records-summary` and `home-current` build on this change's plan data.
- **Library dependencies**: no new third-party dependency is expected. Any need found during design is flagged for owner approval there.
- **Offline behaviour**: everything works offline and signed out: creating, editing, reordering, duplicating, sharing and importing programs. Nothing needs network.
- **Sync**: affected. Six new kinds of plan data sync with the account under the existing rules (per-field last write wins, delete wins, tombstones). Untouched default programs are never uploaded. Derived values (estimated duration, gym support, current phase) are never synced.
- **Performance**: affected. Large programs (for example 3 phases × 7 days × 3 sessions × 10 blocks × 6 sets) must open without a blocking spinner, scroll and drag-reorder at full frame rate, and autosave without touching the main thread. Measured by frame-timing benchmarks and timing tests.
- **Security**: affected (moderate). New user input fields and four new importable unit types from untrusted files, all checked strictly before saving, within the existing size limits. No new permissions, network endpoints or secrets.
- **Cost**: no Azure or paid-service cost. Plan rows add a small number of Table Storage entities per user within the approved dev estimate.
- **Owner hands-on checkpoint**: after this change is applied, the owner builds a real program on the S26 Ultra and the Tab S9 (phases, days, sessions, blocks, warm-ups, per-set targets, reorder, duplicate, undo, tablet panes) and judges the editing feel before `recovery-validation` starts. The owner may also provide the demo program for the default content at any time. It does not block this change.

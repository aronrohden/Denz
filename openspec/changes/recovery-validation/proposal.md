# Proposal

## Why

Users can now build programs with phases, days, sessions and exercises, and every muscle group has a recovery period. But nothing tells them when their plan trains a muscle again before it has recovered. Examples: chest on Day 1 and Day 2, a 7-day phase that repeats with legs on Day 7 and again on Day 1, or a short gap between two phases. Novices do not notice this, and experienced lifters miss it in long programs. Without a check, the plan can push users into overtraining, and later features (calendar, workout logging) cannot warn when a pushed or extra session comes too soon. This change adds one recovery check that the editor uses on the plan and that later features can call with real times. It is a validator only. Generating programs stays future work.

## What Changes

- **Recovery check on the plan sequence.** Every session in a program is checked against the recovery period of every muscle group its exercises work. All three muscle tags (Primary, Secondary, Tertiary) count fully. Archived muscle groups still count, deleted ones do not, and exercises without muscle tags are not checked. The check uses the plan's relative timing, not calendar dates:
  - days are one day apart, rest days included;
  - when two sessions both have a time of day, their times are used; otherwise sessions on the same day count as the same moment (assumed), and sessions on different days count whole days;
  - a phase that repeats (N times or forever) wraps around from its last day back to Day 1;
  - the move from one phase to the next is checked, with the gap after a phase counted as days.
- **Setting "Recovery check": Off | Warn (default) | Refuse** in Settings > Planning. It is a user preference that syncs with the account.
- **Warn** shows a warning pill on each affected row in the program editor, grouped per row (for example "Chest 24h/48h", with "+N" when more muscles are affected), and a program-level count. Tapping a pill shows a short reason ("Chest was trained in Day 1 · Push 24 h earlier and needs 48 h") with actions **Move day**, **Swap exercise** and **Change recovery**. Change recovery opens that muscle group's editor.
- **Refuse** stops plan edits that would add a new conflict. The edit is not applied or saved, the screen stays as it was (a dragged item goes back), and a short explanation appears with ways forward (assumed). Conflicts that already exist are flagged but never block. This covers programs made before the switch to Refuse, imported or shared programs, copies, default programs, edits from other devices and changes to recovery periods or muscle tags. Switching to Refuse never breaks or locks an existing program. Undo is always allowed (assumed).
- **Setting "Programs affect each other"** in Settings > Planning (default off, assumed). When it is on, sessions of different ACTIVE programs are checked against each other. Sequences, push and skip stay independent per program. Two programs have no shared relative timing, so these checks use the calendar dates that `scheduling-calendar` projects. Until those dates exist, checks stay within each program (assumed). Cross-program conflicts only ever warn (assumed).
- **Execution-time check.** A check that later features call with real or projected times (starting a session early or late, push, pick up the slack, extra and quick workouts). It returns warnings only and never blocks, in every mode, including Refuse.
- Everything works offline and signed out. Turning the check Off removes all recovery pills, refusals and execution-time warnings (assumed).

### Non-goals

- Generating or auto-fixing programs, AI suggestions or an onboarding wizard (FUTURE).
- Showing recovery on Home or on a body map. The owner decided that Home shows target muscles, not recovery (`home-current`).
- Weighting by role, volume, intensity or effort (RPE/RIR). Every tag counts fully, and recovery is one period per muscle group.
- Calendar dates, projection, push/skip/pick-up and where calendar or workout screens show execution-time warnings (`scheduling-calendar`, `workout-logging`). This change only provides the check they call.
- Refusing anything at execution time, refusing imports, copies or synced edits, and refusing cross-program conflicts.
- Gym support information on programs. `gyms` computes it and `program-editor` already shows it. This change does not duplicate it.
- Recovery notifications, and recovery pills on the Programs tab list (assumed).
- Editing muscle groups or recovery periods (`exercise-master-data` owns the editor. This change only links to it).

## Capabilities

### New Capabilities
- `recovery-validation`: the recovery check over a program's plan sequence (muscle tags, recovery periods, relative timing with session times, rest days, repeat wrap-around, phase transitions and gaps), the Recovery check setting (Off | Warn | Refuse) and the "Programs affect each other" setting in Settings > Planning, warning pills with reasons and actions in the program editor, refusal of edits that add new conflicts while existing conflicts stay usable, cross-program checks among active programs on calendar dates, the warn-only execution-time check for later features, and offline, signed-out and synced behaviour.

### Modified Capabilities
- None. The program editor screens (`plan-editor`), muscle groups (`muscle-groups`) and Settings (`app-settings`) belong to unarchived changes. This change adds its behaviour in its own capability and refers to them by name.

## Impact

- **Code**: Android only. A pure recovery check shared by the program editor, `scheduling-calendar` and `workout-logging`. Recovery pills, the reason popup, the Move day choice and the refusal explanation in the program editor screens. Two new rows in Settings > Planning. No backend code beyond the two new user-preference fields in the sync contract, and no infrastructure.
- **Dependencies on other changes**: requires `app-shell` (pills, rich tooltip/sheet pattern, undo, formatting), `local-user-settings` (Settings, synced user preferences), `sync` (preference field registration), `exercise-master-data` (muscle groups, recovery periods, muscle tags, "Manage muscle groups" editor link) and `program-editor` (plan model, editor screens, autosave and undo). `scheduling-calendar` comes later: it fills this change's projected-dates hook (empty until then, so checks stay within each program) and calls the execution-time check. `workout-logging` calls the execution-time check for quick workouts and for exercises added during a workout. Both dependencies are recorded for those changes.
- **New dependencies**: none.
- **Offline behaviour**: works fully offline and signed out. All inputs are local data.
- **Sync**: the two new settings are user preferences and sync with the account. Recovery results are derived and never stored or synced.
- **Performance**: the check runs on every plan edit. Incremental checks after an edit must stay within one frame (< 16 ms) for typical programs. Full checks run off the main thread, and results are reused when nothing relevant changed. The program editor must keep its existing frame and latency targets.
- **Security**: no new surface. No permissions, network, secrets or new stored personal data. Plan and master data from files or sync are already treated as untrusted, and the check must stay bounded on such data.
- **Cost**: no Azure or paid-service cost. Two extra preference fields per user in Table Storage.
- **Owner hands-on checkpoint**: none required. The owner can try the check on the real program built during the `program-editor` checkpoint.

# Proposal

## Why

After `scheduling-calendar` the user can build programs, see when each session is due and act on missed days, but nothing can be trained. Start is hidden, no session is ever performed, and the calendar, recovery checks and later PBs, goals and Home have no facts to work with. Logging a workout is the core of Denz. In the gym it has to be faster than paper: one tap per set, numbers that match the real weights of the gym, honest progression hints, and no lost data when the phone locks, the app is killed or the user simply walks out. This change delivers that, and it is the first change the owner can use for real, so it also opens the Google Play internal testing track.

## What Changes

- **Start a workout.**
  - Start a planned session from the Calendar or a session preview, including the start-early hand-off from `scheduling-calendar`. This change enables the Start action there.
  - Start a **quick workout**: an empty workout with no plan. It counts for PBs, goals and volume like any other workout. Afterwards the user can **save it as a session** for reuse.
  - At start the planned targets are **snapshot-copied** into the log. Later plan edits never change a started or past log, and log edits never change the plan.
  - Gym choice at start: "Training at: <default gym>", changeable. A planned equipment option missing at that gym shows a suggested swap to an allowed option that the gym has. The user can also pick another one, or log anyway.
- **Log sets fast.**
  - One tap **SET DONE** logs the prefilled values.
  - Steppers move by the gym's real weight steps, with the equipment's default increment as fallback. Tapping a value lets the user type it with the region's decimal separator.
  - Each set and exercise shows its status with icon and colour: completed, partial, skipped, current, pending.
  - Each set shows the plan target, the most recent result and the PB for that exercise and equipment.
  - A **weight-increase suggestion** appears only when last time was completed in full and no weight was dropped on later sets. The suggestion is the gym's next real weight step (fallback: the equipment's default increment). For assisted exercises it is one assistance step less. The user always enters the actual value.
  - A never-done exercise/equipment combination reached by a swap shows "First time" with empty inputs instead of a misleading target.
  - Warm-up sets never count for PBs, progression or "completed in full".
  - One-sided exercises record one value per set (the weaker side). There is no left/right logging.
- **Change the workout on the fly (log only, never the plan).**
  - Tap a pending exercise to do it now in place of the current one.
  - A quiet **Change** action for when the exercise cannot be done as planned: use other equipment the exercise allows, replace the exercise or skip it. The equipment itself is plain text in the exercise's name, not an invitation to swap. Denz suggests other equipment only when the gym lacks the planned one. Target, last result and PB follow the new choice.
  - Replace an exercise, add an exercise mid-workout, add a set, skip an exercise, skip sets and reopen skipped sets while the workout is active, and **undo the last set** from a briefly pinned undo with no confirmation.
- **Notes and gym helpers.** Notes per session, per exercise and per set. A machine-settings note per exercise and gym (for example "seat position 4") that comes back every time. A plate calculator for barbell-type equipment using the gym's plate set.
- **Never lose a workout.**
  - The workout survives process death and resumes exactly where it was.
  - Abandoned workouts **auto-finish** at the first of: an inactivity timeout (proposed default 3 h), local midnight, or another session starting. Each rule can be configured. Unfinished exercises become skipped, and a "review" note tells the user, who can correct the log later.
- **Focus mode and the mini workout bar.**
  - The workout screen hides the navigation bar and uses the full height, and the user can leave it at any time.
  - While a workout runs, a **mini workout bar** above the navigation on every other screen shows the current exercise and returns to the workout on tap.
  - A slim **session progress bar** shows every exercise with its status. It expands into the full list, where the user can jump, swap and drag to reorder (log only).
- **Past workouts.** A **log detail** screen, opened from the Calendar and after finishing, shows a performed workout. The user can edit actual values, statuses and notes or discard the workout with undo. Edits never change plans.
- **Settings > Workout**: the auto-finish rules and timeout, keep screen on during workouts, and haptics on SET DONE.
- **Hooks for later changes**:
  - a live workout state, "set done" events and loading the active workout on demand (for example from a notification action) for `timers-notifications` (cooldown timer, pinned card), plus a lookup of the workout's exercises;
  - the last result and a minimal PB lookup that `records-summary` replaces with its full PB engine (assumed), and a single post-finish destination it repoints to its summary;
  - start functions, the pending review notes and the mini bar state for `home-current`;
  - a slot in the app's navigation frame for the mini workout bar, added to `app-shell`'s navigation by this change, with an empty cooldown area for `timers-notifications`;
  - a bodyweight source for volume that falls back to reps until `body-metrics` provides bodyweight;
  - performed sessions for `scheduling-calendar` through the contract it defined.
- **Sync**: workout logs and machine-setting notes are facts and sync with the account. Statuses, last results, PBs, suggestions and volume are derived on each device.
- **Google Play internal testing track** starts here, with Play App Signing, an owner-held upload key and versioning as designed in `play-readiness` (adopted early). Use of the upload key still needs the owner's key-material approval (pending).

### Non-goals

- Cooldown (rest) timers, timer sounds and vibration, the pinned session notification and all other notifications (`timers-notifications`).
- The full PB engine (e1RM, rep-max tables, pace PBs, threshold recalculation), the workout summary screen with victories and celebrations (`records-summary`). Finishing a workout opens the log detail until then (assumed).
- The Home dashboard, its active-workout card, workout cards and the final quick-workout entry (`home-current`). Until then, this change puts a minimal interim start and resume entry on the Home placeholder (assumed).
- Bodyweight entries and the "log your weight" prompt (`body-metrics`). Goals and achievements (`goals-achievements`). Progress charts (`progress-views`).
- RPE/RIR effort ratings, supersets and drop sets, separate left/right logging, Galaxy Watch / Wear OS, Health Connect, exercise instructions or media, share-as-image (FUTURE or rejected).
- Editing plans from the workout. Every change made during or after a workout stays in the log, except "Save as session", which creates new plan content and leaves existing plans untouched.
- Closed or production Play tracks, the store listing, Data safety, the health disclaimer and the prod environment (`play-readiness`). CI signing.

## Capabilities

### New Capabilities
- `workout-logging`: performed workouts as facts. Covers:
  - starting planned sessions (with snapshot) and quick workouts, gym choice and missing-equipment swap suggestions;
  - set logging, prefill, gym-step steppers and typed regional input, set and exercise statuses;
  - plan target, last result and minimal PB display, the weight-increase rule and "First time";
  - in-workout changes (do now, reorder, Change with other equipment, replace or skip, add exercise or set, reopen, undo last set);
  - notes and machine-settings notes, the plate calculator, warm-up and one-sided rules, volume with the bodyweight fallback;
  - finishing, discarding, auto-finish and review, resume after process death;
  - the log detail screen and editing past logs, "Save as session";
  - Settings > Workout;
  - the performed-session contract for scheduling, hooks for timers, records and Home;
  - sync, offline and signed-out use;
  - the Play internal testing track build.
- `workout-focus`: how a running workout is presented. Covers:
  - focus mode (full-height workout screen without navigation, leave at any time);
  - the mini workout bar on every other screen;
  - the session progress bar and its expanded list with jump, swap and drag reorder;
  - keep screen on and haptics during workouts;
  - layout at 200% font and on tablets, TalkBack, and smooth 120 Hz rendering.

### Modified Capabilities
- None. Behaviour that touches `calendar` and `scheduling` (Start shown, log detail on tap, performed sessions), `exercise-library` (logs lock and archive-protect exercises and options), `gyms` (step and plate lookups), `programs` (Save as session creates a draft program), `app-navigation` (the mini workout bar above the navigation) and `app-settings` (a Workout section) belongs to unarchived changes. It is specified in `workout-logging` and `workout-focus` and refers to those capabilities by name.

## Impact

- **Code**: Android app (`android/`):
  - new synced log data types (workout, performed exercise, performed set with snapshot targets) and a machine-settings note type, with a tested database migration;
  - pure logging rules (statuses, prefill, suggestion, last result, minimal PB, volume, auto-finish);
  - the workout screen, mini bar, progress bar, log detail, Settings > Workout and the interim Home entry;
  - the real binding of `scheduling-calendar`'s workout-logging contract;
  - a fix deferred from `scheduling-calendar`: a phase trained before its planned start whose days are then all replaced is no longer scheduled again. The `scheduling` spec already requires this.

  Backend: only the sync contract entries for the new types. Infrastructure: the Play app signing and upload certificate fingerprints are added to the dev sign-in registration, so Play-installed builds can sign in (assumed). Build: release signing with the upload key, versioning and the keystore guards from `play-readiness` D2/D3.
- **Dependencies on other changes**:
  - `app-shell`: shared patterns (pinned action bar, pills with rich tooltip, undo snackbar and its undo window, regional decimal input), the navigation frame (this change adds the mini bar slot to it), benchmarks;
  - `local-user-settings`: entity convention, user and device preferences, Settings;
  - `sync`: type registration;
  - `exercise-master-data`: exercises, generated names and how they are shown, equipment options, weight-entry conventions incl. assisted, reference check, the exercise picker (this change adds a lookup of exercises by id);
  - `gyms`: step lookups, plate calculator, default gym;
  - `program-editor`: plan model and session content for the snapshot, draft programs for "Save as session";
  - `scheduling-calendar`: the contract this change implements, Start, start early, the log detail entry;
  - `recovery-validation`: execution-time warnings for quick workouts and added exercises;
  - `play-readiness` D2/D3, adopted early.

  Later consumers: `timers-notifications`, `records-summary`, `home-current`, `body-metrics`, `goals-achievements`, `progress-views`.
- **Offline behaviour**: logging works fully offline and signed out. The gym is the main offline place. Every action is stored locally at once, and nothing waits for the network.
- **Sync**: new synced fact types (logs, performed exercises and sets, machine-settings notes) merged per field with delete winning. Edits of a past log on two devices converge. Derived values never sync. Only the device that owns an active workout auto-finishes it, so two devices never race on it (assumed). The user can continue a workout on another device.
- **Performance**: the workout screen is the most performance-sensitive screen in the app. Targets: SET DONE visible in under 50 ms, smooth 120 Hz rendering on the S25 Ultra, and resume after process death in under 1 s. No logging action waits on storage. Scheduling recalculation stays deferred while a workout runs. Targets are measured at the release performance gate (`play-readiness` D15).
- **Security**: no new runtime permissions except keep-screen-on (a window flag, no permission). All typed values and notes are validated, notes stay plain text, and no workout content is ever written to system logs. The only new key material is the owner-held upload key, whose approval is **pending** per `play-readiness` D2. No secrets in the repository or CI.
- **Cost**: no Azure cost beyond small Table Storage growth (a few dozen entities per workout) within the approved dev estimate. The Google Play developer account ($25 one-time) is already approved.
- **Owner hands-on checkpoint**: the owner installs Denz from the Play internal testing track on the S25 Ultra and logs a real gym session. The checkpoint covers start, steppers, SET DONE, swaps, plate calculator, leaving and resuming, an app kill, finishing and editing the log, before `timers-notifications` starts.

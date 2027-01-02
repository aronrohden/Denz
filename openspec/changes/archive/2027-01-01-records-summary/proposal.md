# Proposal

## Why

After `workout-logging` and `timers-notifications` the user can train and log real sessions, but Denz barely tells them when they get better. During logging there is only a minimal PB lookup (best set per tracking type), with no estimated 1RM, rep bests, pace or recalculation when thresholds change. Finishing a workout just opens the log detail, a list of numbers with no sense of achievement. Progress is the main reason to keep logging. Users need to see a new personal record the moment they set it, and every finished workout should end with a short, honest "here is what you did" moment. This change also gives later features (`progress-views`, `goals-achievements`) one trusted source of records and one place to celebrate a session, so they do not each re-derive PBs differently.

## What Changes

- **Personal records engine, derived from logs.**
  - Records are always computed from the logged sets and never stored as truth. They may be cached on the device for speed, but every value can be rebuilt from the logs at any time.
  - Records are kept per exercise **and** equipment option (Barbell Chest Press and Dumbbell Chest Press are separate). Warm-up sets never count. Only completed working sets of finished workouts and of the workout in progress count. Discarded workouts and out-of-range values never count.
  - Record types per tracking type:
    - **Reps × Weight**: heaviest weight at or above the qualifying minimum reps (a rep-max, for example the 5RM when the minimum is 5); **estimated 1RM** using the Epley formula, weight × (1 + reps / 30), from sets of 1 to 12 reps (assumed); and **most reps at a weight**.
    - **Reps**: most reps in one set.
    - **Duration**: longest.
    - **Distance**: longest.
    - **Distance + Duration**: longest distance, and **fastest pace** among sets at or above the exercise's minimum distance.
    - **Weight + Distance**: heaviest weight at or above the minimum distance.
  - Weight-entry conventions are respected. **Assisted**: less assistance is better, and the rep-max becomes "least assistance". **Bodyweight**: only rep records apply. **Weighted**: the added weight counts. No estimated 1RM for bodyweight, weighted or assisted options (assumed).
  - The qualifying thresholds come from `exercise-master-data`: the per exercise-and-equipment minimum reps or minimum distance, or the global "PB minimum reps (default)". Changing any threshold recalculates the affected records.
  - Editing, adding, removing or discarding past logs recalculates records. Logs that arrive through sync do too.
  - A tie never counts as a new record (assumed). The whole first workout with an exercise and equipment option only sets a baseline, with no "new PB" badge or victory, also when a later set beats an earlier one.
  - Only sets logged with the option's current tracking type and weight-entry convention count. Exercises without equipment work like total weight, with the global default minimum reps and no minimum distance.
- **New PB detection at SET DONE.**
  - When a completed set beats a record, the workout screen marks the set with a gold "New PB" badge and icon, plays a short animation and gives a haptic tick. One badge names one record, also when several are beaten; its details list all. A record set completed from the pinned notification, or otherwise while the workout screen is not shown, gets the badge only.
  - When the screen has moved on from the set, as after an exercise's last set, a brief badge with the exercise name celebrates the record instead. It disappears by itself and never gets in the way of logging.
  - The PB shown for each set during logging now comes from this engine and replaces `workout-logging`'s minimal PB lookup. Records set earlier in the same workout count (assumed). Tapping the PB opens the records for that exercise and equipment (most reps for at most the 20 heaviest weights).
  - Undoing or editing the set removes the badge again.
- **Workout summary screen.**
  - Opens after the user finishes a workout, in place of the log detail.
  - Shows, in order: **victories first** (new PBs, counted per exercise and equipment, with the best value before the workout, achievements earned, goal progress); then duration, exercises done/total, sets, a status strip of the exercises, and volume with a **fun comparison** ("Volume 8,450 kg ≈ 6.5 small cars"). A body-metrics card ("Log this week's weight? [Log] [Later]") appears only when it is due.
  - Pinned **[Edit log]** and **[Done]** actions.
  - The screen is **never empty**. Without victories it leads with goal progress or volume. Without volume it leads with the session stats.
  - New PBs or achievements trigger a short, quiet celebration animation and one haptic. The animation is skipped when the system "Remove animations" setting is on, and the haptic follows the haptics setting.
  - An auto-finished workout's summary shows the review note ("Auto-finished: N exercises marked skipped – review").
  - Total distance includes warm-up sets, as volume does.
  - The summary can be opened again from the log detail of any finished workout (assumed). It then shows the current derived values and does not replay the celebration (assumed).
- **Fun comparisons catalogue.** A catalogue of everyday objects by weight (cars, elephants, whales …) and of known distances, plus the rule that picks a readable comparison for a value. The summary and later `progress-views` share it (assumed: this change owns it). The agent drafts the catalogue content during implementation, and the owner reviews it in the PR.
- **Hooks for later changes**: "achievements earned by this session" and "goal progress from this session" (with optional before/after texts such as "2/4 → 3/4"), both empty until `goals-achievements` fills them (assumed), and the body card slot that `body-metrics` fills with its weigh-in card.

### Non-goals

- Share-as-image of the summary, social sharing and leaderboards (FUTURE).
- The goals and achievements engine, goal pace and the achievements archive (`goals-achievements`). This change only shows what that change provides through the hooks.
- Progress charts, trends, PB markers on charts, the Highlights section, records history screens and comparisons outside the summary (`progress-views`).
- Bodyweight entries, the weigh-in rule and the body card itself (`body-metrics`). The summary only hosts the card.
- New settings. Records use the existing thresholds and the existing haptics setting (assumed).
- Syncing records, PB flags or summaries. They are derived on each device.
- Records that combine equipment options, separate left and right records, RPE-based estimates or a choice of 1RM formula.

## Capabilities

### New Capabilities
- `personal-records`: personal records derived from logs per exercise and equipment option. Covers:
  - record types per tracking type and weight-entry convention, estimated 1RM, pace, qualifying thresholds, ties and first-time baselines;
  - which sets count (working sets of finished and in-progress workouts, no warm-ups, no out-of-range values);
  - recalculation after log edits, discards, synced logs and threshold changes, with visible progress for long recalculations on the workout screen and summary;
  - new-PB detection per set at SET DONE, the in-workout celebration, and the PB shown during logging that replaces `workout-logging`'s minimal PB;
  - offline and signed-out use, and consistency across devices without syncing derived data;
  - performance targets for per-set detection and full-history recalculation.
- `workout-summary`: the screen after finishing a workout. Covers:
  - victories (new PBs, achievements earned, goal progress), duration, exercises and sets, status strip, volume with a fun comparison, and the body card slot;
  - the never-empty rule, celebration animation and haptic with reduced-motion handling, Edit log and Done;
  - the auto-finish review note, reopening the summary from the log detail, and undo of finish;
  - the fun comparisons catalogue and how a comparison is chosen;
  - the hooks for achievements and goal progress;
  - layout on phone and tablet, 200% font and TalkBack.

### Modified Capabilities
- `workout-logging`:
  - "Minimal PB during logging" is removed, as `personal-records` provides the PB;
  - "Finish a workout" opens the workout summary instead of the log detail;
  - "Log detail shows a performed workout" no longer opens after finishing, but from the summary's Edit log;
  - "Each set shows target, last result and PB" takes the PB from `personal-records`, and long details open as a sheet;
  - "Auto-finished workouts ask for review" shows the note on the summary too.

`workout-focus`, `exercise-library` and `app-settings` keep their requirements. The badge on the workout screen and the recalculation after a threshold change add to them and are specified in `personal-records`.

## Impact

- **Code**: Android app only (`android/`):
  - pure record rules (record types, Epley estimate, pace, qualification, new-PB detection, session records) and the comparisons catalogue with its chooser;
  - a records reader with its own live query over the existing workout logs and an in-memory cache per exercise and equipment option;
  - the workout summary screen, the PB badge and records detail on the workout screen, and a Summary entry in the log detail.

  No new tables, no database migration, no backend or infrastructure change.
- **Dependencies on other changes**:
  - `app-shell`: shared components (pinned action bar, pills with rich tooltip, undo prompt), motion tokens, regional number formatting, the brand's PR gold accent, benchmarks;
  - `local-user-settings`: units, device and user preferences;
  - `exercise-master-data`: tracking types, weight-entry conventions incl. assisted, PB thresholds per exercise and equipment and the global default;
  - `workout-logging`: logs, the active workout and its set events, volume and its bodyweight source, finish and undo finish, the log detail, the status strip, the haptics setting, and the minimal PB this change replaces;
  - `timers-notifications`: no direct dependency. The PB badge shares the workout screen with the cooldown timer.

  Later consumers: `progress-views` (records, PB markers, Highlights, comparisons), `goals-achievements` (fills the achievements and goal progress hooks; performance goals read records), `body-metrics` (fills the body card slot and provides bodyweight for volume), `home-current` (no direct use).
- **Offline behaviour**: everything works fully offline and signed out. Records and summaries are computed on the device from local logs only.
- **Sync**: no new synced data. Records, PB flags, comparisons and summaries are derived and never synced. When logs sync in from another device, records are recalculated here, so both devices show the same records for the same logs.
- **Performance**: detecting a new PB for a completed set takes under 5 ms and never delays SET DONE (under 50 ms, from `workout-logging`). Recalculating records runs in the background, within 3 s even for every exercise over 10 years of history, and a recalculation that takes noticeably long shows visible, non-blocking progress. Results are kept in memory per exercise and equipment option. The summary shows content with no spinner. Targets are measured at the release performance gate (`play-readiness` D15).
- **Security**: no impact. No new data stored, no permissions, no network, no secrets. Record values follow the existing rule that no workout content is written to system logs.
- **Cost**: no cost impact.
- **Owner review items**: the comparisons catalogue content and the assumed rules (Epley with 1–12 reps, ties, first-time baseline, records within the same workout, the reused haptics setting) are listed for the owner in the PR. There is no hands-on checkpoint for this change.

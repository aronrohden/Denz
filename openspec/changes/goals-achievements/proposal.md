# Proposal

## Why

After `records-summary` and `progress-views`, Denz shows what the user did and how records move, but the user cannot say what they are working towards. People train for targets: "bench 100 kg for 8", "run 5 km under 25 minutes", "4 sessions a week", "finish the Foundation phase", "get to 80 kg bodyweight", "lift 10,000 kg this month". Without goals, the app cannot tell them whether they are on track, and reaching a target goes by unnoticed and is forgotten. This change lets the user set global goals, see their progress and pace, celebrate reaching them in the app, and keep an archive of achievements they can look back on. It also fills the "achievements earned" and "goal progress" hooks that `records-summary` left on the workout summary, and the GOALS and ACHIEVEMENTS places on Home > Progress that `progress-views` reserves.

## What Changes

- **Global goals.** Goals belong to the user and are not attached to programs. The user creates, edits and abandons them. Four goal types:
  - **Performance**: an exercise with an equipment option, a record type and a target. Examples: "Barbell Chest Press 8RM ≥ 100 kg", "5 km in under 25 min", "20 pull-ups".
  - **Consistency**: "N sessions per week" (recurring), or "complete a phase" / "complete a program" (one-off).
  - **Body**: a bodyweight, body fat or body measurement target, for example "Bodyweight ≤ 80 kg" or "Waist 85 cm".
  - **Volume**: weight lifted or distance covered in a period, for example "10,000 kg this month" or "100 km running in March".
- **Confirmed defaults:**
  - The baseline is the value at creation, taken from history.
  - A goal that is already met at creation is not created. The user is told at once, with the value and date that already meet it.
  - The direction ("at least" or "at most") is inferred from baseline versus target.
  - An optional deadline gives a pace: "on track" or "behind". Pace compares the recent trend with a straight line from the baseline to the target by the deadline. It shows "not enough data yet" until there are enough data points.
  - When the deadline passes without the goal being met, the goal becomes **expired**. The user can extend or abandon it. It is kept in history and is not an achievement.
  - Recurring goals ("4 sessions per week") track **streaks** instead of producing many achievements.
  - Goal status is active, then achieved, expired or abandoned.
- **Achievements archive.** A goal that is reached becomes an achievement that the user can open later. It shows what was achieved, when, which set, session or phase achieved it, how long it took, and a journey chart from the baseline to the moment it was reached.
- **Celebration in the app only**: the achievement appears on the workout summary (through `records-summary`'s hooks), there is a short in-workout celebration when a set reaches a goal, and new achievements are highlighted on Home > Progress. There are never push notifications for goals.
- **Weeks** for consistency goals start on the region's first day of the week. Changing the region never rewrites past weeks.
- **Home > Progress content**: the GOALS section (active goals with progress and pace, and a way to create the first goal) and the ACHIEVEMENTS archive entry, plus recent achievements for HIGHLIGHTS, provided for `progress-views`' places.
- **Workout summary content**: achievements earned by the session and the progress the session made towards active goals, filling `records-summary`'s hooks.
- **Offline, signed-out and multi-device behaviour**: everything works offline and signed out. Goals and achievement archive entries are facts that sync. Progress, pace, status and streaks are derived on each device. When two devices detect the same achievement, the user sees a single achievement.

### Non-goals

- Goals attached to programs, phases or sessions. Goals are global. A consistency goal may *name* a phase or program as its target, but the goal does not belong to it.
- Shared, social or group goals, leaderboards and share-as-image (FUTURE).
- Push notifications, reminders or notification categories for goals or achievements. Celebration is in the app only.
- AI goal suggestions and "next goal" suggestions after an achievement. They were not requested.
- Goal templates, a goal wizard, sub-goals or milestones inside a goal.
- Recurring goals other than "N sessions per week" (assumed), for example monthly recurring volume.
- Removing or editing an achievement after it is earned, and deleting goals. Abandoned and expired goals stay in history (assumed).
- Body metric entry, body history and the weigh-in reminder (`body-metrics`). Progress charts and trends outside goals (`progress-views`).
- Exporting goals or achievements in shared files. They stay personal data. The personal full backup (`full-backup`) covers them later.

## Capabilities

### New Capabilities
- `goals`: global user goals. Covers:
  - the goal types (performance, consistency weekly and phase/program completion, body, volume) and their targets;
  - create, edit, extend and abandon;
  - baseline from history, the already-met rule, the inferred direction and deadlines;
  - progress, pace (on track, behind, not enough data yet) and the minimum data needed for pace;
  - statuses (active, achieved, expired, abandoned) and the history of past goals;
  - weekly boundaries on the region's first day of week, and streaks for recurring goals;
  - the GOALS section content for Home > Progress, and goal progress for the workout summary;
  - offline and signed-out use, sync of goals across devices, accessibility and performance targets.
- `achievements`: what happens when a goal is reached. Covers:
  - detecting that a goal is met, from new sets, body entries, finished sessions, schedule progress and synced data;
  - the achievement archive entry with its details (what, when, the source set, session or phase, time taken, journey chart);
  - in-app celebration in the workout and on the summary, and highlighting new achievements on Home > Progress, never as notifications;
  - the archive list and detail screens and the ACHIEVEMENTS entry on Home > Progress;
  - entries are stored facts once earned, sync, and show only once when two devices detect the same achievement.

### Modified Capabilities
- None. `personal-records` and `workout-summary` (`records-summary`), `workout-logging` and `workout-focus` (`workout-logging`), `scheduling` (`scheduling-calendar`), `body-metrics`, `progress-insights` (`progress-views`), `data-sync` (`sync`) and the convention in `local-user-settings` belong to unarchived changes and are not modified. This change specifies its behaviour in `goals` and `achievements`, refers to those capabilities by name, fills the hooks and places they provide, and registers its own entities with `sync`.

## Impact

- **Code**: Android app only (`android/`):
  - goal and achievement rules (baseline, direction, already met, progress, pace, expiry, weeks, streaks, detection);
  - two synced tables (goals and achievement archive entries) with a migration;
  - screens to create, edit and view goals and to browse achievements, the Home > Progress content and summary hooks, and the in-workout celebration.

  No backend code beyond the sync contract entries. No infrastructure change.
- **Dependencies on other changes**:
  - `app-shell`: shared components, regional formatting and decimal input, motion and the brand colours for "goal achieved" (secondary with a check icon) and "missed" (error);
  - `local-user-settings`: the sync-ready entity convention, the database, units, the user and device preference split;
  - `sync`: the entity type registry, the contract and the two-device test harness;
  - `exercise-master-data`: exercises, equipment options, tracking types and weight-entry conventions (assisted direction);
  - `program-editor` and `scheduling-calendar`: programs, phases and their completion, and projected dates for phase and program goals;
  - `workout-logging`: logs, the active workout and its set events, volume, finish;
  - `records-summary`: the record engine used for performance goals, the summary hooks and the celebration pattern;
  - `progress-views`: the GOALS and ACHIEVEMENTS places on Home > Progress and the HIGHLIGHTS section (written in parallel, applied earlier), and the approved charting library.
  - `body-metrics` is applied **after** this change. This change reads body data only through its own body data hook, which stays empty until `body-metrics` fills it. While it is empty, the Body goal type is hidden and no body goal can be created or achieved (assumed). `body-metrics` must connect its history to the hook when applied (coordination recorded in the design; `body-metrics` needs an update for it).
- **Offline behaviour**: everything works fully offline and signed out. Baselines, progress, pace, expiry and detection are computed on the device from local data.
- **Sync**: two new synced entity types: goals and achievement archive entries. Status, progress, pace and streaks are derived and never synced. Achievement entries are stored facts once earned. Two devices that detect the same achievement converge on one entry.
- **Performance**: goals are re-evaluated incrementally after each logged set, body entry, finished session or synced change, always off the main thread. A set that reaches a goal is celebrated without slowing SET DONE (under 50 ms, from `workout-logging`). Goal screens and the Progress sections show content without spinners. Targets are measured at the release performance gate (`play-readiness` D15).
- **Security**: no new permissions, secrets, network endpoints or exported components. Goals and achievements are personal fitness data. Body goals and their achievements are health data and get the same handling as body metrics: never in shared files or system logs, synced only to the user's own account.
- **Cost**: no cost impact. A few Table Storage rows per user per month within the approved dev estimate.
- **Owner review items**: the assumed rules (minimum data points for pace, the recent-trend window, which sessions count for weekly goals, phase completion, week start fixed at goal creation, body goals waiting for `body-metrics`, no achievement removal) are listed in the PR. There is no hands-on checkpoint for this change.

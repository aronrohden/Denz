# Proposal

## Why

Denz tracks what a user lifts, but not the body doing the lifting. Users want to see how their bodyweight, body fat and measurements change alongside their training, and several features already planned depend on it: the volume of bodyweight exercises (pull-ups, dips, push-ups) is meaningless without a bodyweight, body goals ("bodyweight <= 80 kg", "waist 85 cm") need history to measure against, the workout summary and Home need to know when a weekly weigh-in is due, and Progress has a BODY section to fill. Body data is also the most sensitive personal data the app will hold, so how it is stored, synced and kept out of shared files has to be decided once, before any of it is collected.

## What Changes

- **Manual body metric entries** for a fixed list of metrics: bodyweight, body fat %, and the measurements waist, chest, hips, arm, thigh and neck. The list is fixed for now and can be extended later. Each entry is one value for one metric at a date the user chooses (today by default, never in the future). Several metrics can be logged together. Arm and thigh are one value each, with no left/right split (assumed, consistent with the rejected separate left/right logging).
- **Entry sheet** ("Log body metrics"): bodyweight first, the other metrics one tap further, the previous value shown as a hint, values saved automatically as they become valid (no Save button), regional decimal input, and plausibility ranges with inline errors. The sheet is opened from the hosts other changes provide (the Home > Progress BODY section, the workout summary card, the Home card) and from the history screen.
- **History screen** per metric: a trend chart and the list of entries newest first, with edit (value and date) and delete with undo instead of confirmation dialogs.
- **Units** follow the user's settings: weight in kg or lb, measurements in cm when the distance unit is km and in inches when it is mi (assumed). Body fat is always %. Values are stored in canonical units, so changing a unit never rewrites history.
- **Bodyweight in effect at a moment**: a rule other features use to look up the bodyweight that applies to a workout. For a session it is the latest bodyweight entry measured at or before the end of the session's local day (assumed, so weighing in right after a workout counts for it). If there is none, there is no bodyweight.
- **Bodyweight-exercise volume**: sets with the bodyweight, weighted (+ added) and assisted (− assistance) conventions count bodyweight in their volume when a bodyweight is in effect. Without one, their volume falls back to reps and the workout summary's volume shows "Log your weight for volume" with a Log action (assumed: the summary is the one place with the prompt).
- **Weekly weigh-in reminder**: a weigh-in is due when no bodyweight entry was measured in the last 7 days (assumed). When due, an in-app card "Log this week's weight?" with [Log] [Later] shows on the workout summary after a completed workout and on Home. Later hides the card for 7 days on that device (assumed). Cards never notify by themselves.
- **Weigh-in notification**: only when the Body metrics notification category (owned by `timers-notifications`) is enabled, a weigh-in is due and a week passes with no workout logged. At most one such notification per 7 days (assumed). Tapping it opens the entry sheet.
- **Reminder setting**: Settings gains a Body metrics section with "Weekly weigh-in reminder" (On by default) that turns the card and the notification off for users who do not want to be prompted about their weight (assumed, conservative for a sensitive topic).
- **Progress BODY section content**: the latest value of each metric that has entries, a mini bodyweight trend and a [Log] action. Tapping opens the history.
- **Sensitive health data handling**: body entries are never part of shared (portable) files, sync only to the user's own account, are never logged, and stay out of Android cloud backups. Protection in transit and at rest is TLS, Azure Storage encryption at rest and the per-user partition, with no extra field-level encryption now (assumed conservative position), flagged for the step-0 security review.
- Body entries work fully offline and signed out and sync with the account when signed in.

### Non-goals

- Health Connect, smart scales and any other automatic import or export of body data (FUTURE).
- Custom or user-defined measurement types, left/right measurements, height, BMI or other calculated body indices.
- Progress photos.
- Body goals and their UI (creating, pace, achievements). These belong to `goals-achievements`, which uses this change's history and latest-value rules.
- The hosts themselves: the Home Current layout and its card region (`home-current`), the Progress view and its section order (`progress-views`), the workout summary screen (`records-summary`), notification channels, category toggles and permission handling (`timers-notifications`), and the volume calculation and its display (`workout-logging`, `records-summary`). This change provides the content, rules and data they show.
- Including body data in the personal full backup. That is `full-backup`'s job; this change only keeps body data out of shared files.
- Field-level or database encryption of body data. Deferred to the security review (see Impact).
- Play Store Data safety form, health apps declaration and the health disclaimer. These belong to `play-readiness`; this change records what they must declare.
- Medical interpretation of values (healthy ranges, warnings, advice).

## Capabilities

### New Capabilities
- `body-metrics`: the fixed metric list and its units, logging, editing and deleting body metric entries with undo, the entry sheet and history screen, input validation, the bodyweight-in-effect rule and its use for bodyweight-exercise volume with the reps fallback, the weekly weigh-in due rule, the reminder card content and snooze, the weigh-in notification rule, the reminder setting, the Progress BODY section content, sensitive-data handling (excluded from shared files, own-account sync only, never logged), offline use and sync of entries.

### Modified Capabilities
- None. `portable-format` (`portable-format`), `data-sync` (`sync`), `app-settings` (`local-user-settings`) and the capabilities of `workout-logging`, `records-summary`, `home-current`, `progress-views`, `timers-notifications` and `goals-achievements` belong to unarchived changes and are not modified. This change registers its entity with `sync`, adds its section to the Settings screen, and fills the hooks those changes leave for body data with behaviour defined in `body-metrics`. It reuses the shared UI patterns by name: `DenzScaffold`, `PinnedActionBar`, `DenzTopAppBar` with overflow, `StatusIcon`/`DetailPopup` with long-press tooltips, the undo snackbar, `DenzIcons`, and the regional formatting and decimal input helpers. All new data follows the sync-ready entity convention.

## Impact

- **Code**: Android app (`android/`): a body metrics table in the local database with a tested migration, the entry sheet, the history screen, the reminder card, the BODY section content, the Settings section, pure rules for metrics, units, bodyweight in effect and the reminder, and a small background check for the weigh-in notification. Backend: the new entity type is added to the sync type contract so the server accepts it. No infrastructure change.
- **Dependencies**: no new libraries. Charts reuse the shared Vico-based charts that `progress-views` adds (Vico approved).
- **Dependencies on other changes**: requires `app-shell` (shared UI patterns, formatting and input helpers, test harness), `local-user-settings` (sync-ready entity convention, database, Settings screen, units, user and device preference split), `sync` (entity type registry and contract, two-device harness) and `portable-format` (shared files never carry body data). Integrates with `workout-logging` (bodyweight source for volume, last workout time), `records-summary` (summary body card), `home-current` (Home other-cards region), `progress-views` (BODY section slot, shared charts), `timers-notifications` (Body metrics category and its single posting path) and `goals-achievements` (body goal source and the shared metric list and units). Those changes are applied earlier and leave named hooks with empty bindings; this change binds them. It adds three small pieces to them: the "Log your weight for volume" prompt on the summary, the weigh-in card type in Home's other-cards region, and the notification tap route.
- **Offline behaviour**: everything works offline and signed out: logging, editing, deleting, history, the reminder and the volume rule need no network.
- **Sync**: body entries are facts and sync with the user's own account only. They merge per field, a delete wins over an edit, and tombstones sync. Derived values (latest values, trends, changes between entries, due state, volume) are never synced. The reminder setting syncs as a user preference. The Later snooze and the last notification time stay on the device.
- **Performance**: all reads are reactive and off the main thread, writes are optimistic, and the bodyweight-in-effect lookup is cheap enough to run for every set in a volume calculation. The history screen and entry sheet join the frame-timing and baseline profile journeys. The notification check is a short daily background job.
- **Security**: secretless, with no new permissions, network endpoints or secrets. Body data is sensitive health data: app-private storage with Android file-based encryption, Android backup off, TLS in transit, Azure Storage encryption at rest, per-user partition from the token, never in shared files or logs. No field-level encryption now (assumed), flagged for the step-0 security review. Play Data safety implications (health info collected, encrypted in transit, deletable, not shared) are recorded for `play-readiness`.
- **Cost**: no Azure or paid-service cost. A few body entries per user per week add negligible Table Storage rows within the approved dev estimate.
- **Owner hands-on checkpoint**: none required. The owner reviews screenshots of the entry sheet, history screen, reminder card and BODY section, and the assumed defaults (ranges, reminder timing, measurement units) in the PR.

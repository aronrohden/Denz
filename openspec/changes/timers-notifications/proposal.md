# Proposal

## Why

After `workout-logging` the owner can log a real gym session, but Denz does nothing between sets and nothing outside the app. The lifter has to count rest in their head or use another timer app, and has to unlock the phone and open Denz to see where they are in the session. Denz also never reminds anyone that a session is planned today, that one was missed, or (for `body-metrics`) that a weigh-in is due. Workout logging, scheduling and body metrics are all specified to rely on this change for rest timing, the mini bar's cooldown slot, notification channels and the permission flow. This change closes that gap with a rest timer that is always right and with notifications that are useful and never spammy.

## What Changes

- **Rest (cooldown) timer after each completed set.** The duration is the set's cooldown (its per-set override from the plan, otherwise the exercise's default). When neither is known, the duration is 90 s. A cooldown of 0 s means no timer.
  - **Between exercises** the timer runs only when the next exercise shares at least one muscle group with the one just finished. Primary, secondary and tertiary tags all count. Otherwise no timer runs.
  - No timer after the last set of the workout. Undoing the set cancels its timer.
- **Rest countdown on the workout screen**: a big ring with the remaining time and a "Next: …" preview of the coming set, with **Skip** and **+30 s**. Logging the next set during rest is always possible and ends the rest.
- **End of rest**: vibration and/or sound, as set in two new device settings under Settings > Workout ("Vibrate when rest ends" on, "Sound when rest ends" off, both assumed defaults). Then the screen auto-advances to the next set, ready for SET DONE.
- **Always correct**: the timer is based on the wall-clock instant when rest ends. It stays right when the app is in the background, the screen is off or the process is killed and restored. The mini workout bar's cooldown slot (from `workout-logging`) shows the countdown.
- **Notification categories**, each with its own Android notification channel and an on/off switch in a new **Settings > Notifications** section. Each one also links to its system settings. The categories are:
  - **Workout reminders**;
  - **Pinned session**;
  - **Pin before start**;
  - **Cooldown finished**;
  - **Missed sessions**;
  - **Body metrics**: the category and posting path that `body-metrics` uses. That change owns the weigh-in rule and its daily check.
- **Reminder style**: Off | **Gentle** (default) | On schedule.
  - **Gentle**: at most one nudge a day, at a reminder time the user can change (17:00 assumed), and only when a session is planned today and no workout has been started today.
  - **On schedule**: a reminder at each session's planned time of day, only for sessions that have a time.
- **No spam**: duplicates are suppressed, daily caps apply, no reminders while a workout is running, and a reminder is withdrawn once its session starts or is resolved.
- **Missed sessions**: when the category is on, at most one notification a day about sessions that have newly become missed. It points to the push, skip or pick-up prompt from `scheduling-calendar`.
- **Pinned session card ("boarding pass")**: always shown while a workout is active on this device, when the category is on and notifications are allowed.
  - On **Android 16 and later** it is a **Live Update**: a promoted ongoing notification with one progress segment per exercise (neighbours merged above the 10 that Android can draw), coloured by status, a marker at the current exercise and a chronometer. The chronometer shows elapsed workout time, or the rest countdown during rest.
  - It has **Set done** and **Skip** actions ("Skip rest" during rest, "Skip set" otherwise) that change the log directly, without opening the app.
  - Older Android versions get a standard ongoing notification with the same content and actions.
  - There is **no foreground service**. When the user swipes the card away, it stays away until the next interaction with the session.
  - Samsung Now Bar behaviour is checked by the owner on the S25 Ultra during implementation.
- **Pin before start** (optional, off by default): a standard pinned notification for today's next planned session, shown shortly before it starts.
- **Cooldown finished**: when rest ends while Denz is not on screen, a notification alerts the user.
- **Permission**: the Android 13+ notification permission is never requested on first launch. It is requested only when something that needs it is turned on or first used. In that case it is asked once, at the first workout start (assumed). Denz never asks for the exact-alarm permission. All timing uses inexact system scheduling.
- **Privacy on the lock screen**: notifications have a minimal public version ("Workout in progress", "Rest over") with no exercise names or values (assumed). Pinned card actions need the device to be unlocked (assumed, conservative).
- **In-app cards never notify by themselves**: Home and summary cards stay in the app. Only the categories above post notifications.

### Non-goals

- Drop sets, supersets, circuits or any rest rule other than the per-set cooldown and the shared-muscle rule between exercises (brief FUTURE).
- A foreground service, exact alarms (`SCHEDULE_EXACT_ALARM` / `USE_EXACT_ALARM`) or full-screen alarm intents.
- Push notifications from the server, or notifications sent from one device to another. All notifications are produced locally on the device.
- Galaxy Watch / Wear OS surfaces or companion apps, home screen widgets and Quick Settings tiles. Any bridging the system does on its own is not designed or tested.
- Milestone, PB or achievement notifications (celebrated in-app only), and notifications for sync status.
- Syncing notification settings or the rest timer state between devices. Both are device preferences or device state.
- A global "default cooldown for new exercises" user preference (not requested. Exercises keep their own default).
- The weigh-in due rule, its daily check and its text (`body-metrics`), and the Home placement of the missed-sessions prompt (`home-current`).
- Everything else in the brief's FUTURE list.

## Capabilities

### New Capabilities
- `rest-timers`: the rest timer after completed sets: duration rule (set override, exercise default, 90 s fallback, 0 = none), the shared-muscle rule between exercises, cancellation on undo and finish, the ring countdown with the next-set preview, Skip and +30 s, logging during rest, the end-of-rest vibration and sound with their Settings > Workout device settings, auto-advance, correctness across background, screen off, process death and clock changes, the mini bar countdown, accessibility, offline use and performance.
- `notifications`: the notification categories and their channels, the Settings > Notifications section with system-setting links, the permission flow (never on first launch, never exact alarms), reminder styles (Off, Gentle with reminder time, On schedule) and their anti-spam rules, missed-session notifications, the pinned session card (Live Update on Android 16+, standard ongoing fallback, Set done and Skip actions on the log, dismissal behaviour without a foreground service), pin before start, cooldown finished, the Body metrics category used by `body-metrics`, lock-screen privacy, notification taps, "in-app cards never notify", offline use and battery/performance limits.

### Modified Capabilities
- None. `workout-logging` and `workout-focus` (`workout-logging`), `scheduling` and `calendar` (`scheduling-calendar`), `exercise-library` and `muscle-groups` (`exercise-master-data`), `programs` (`program-editor`), `app-settings` (`local-user-settings`) and `body-metrics` belong to unarchived changes and are not modified. This change consumes their published hooks and fills the seams they left: the mini bar cooldown slot, the active workout observation and set events, today's planned sessions with times and the pending-missed state, the exercise cooldown and muscle tags, and the expected Body metrics category. It adds its own Settings > Notifications section and two rows to Settings > Workout. All of these behaviours are specified in its own capabilities.

## Impact

- **Code**: Android app only (`android/`). Adds:
  - a small pure rule set for rest timing and reminders;
  - the rest timer state and controller;
  - the notification channels, settings, posting gate and pinned-card renderer;
  - the notification action receivers and the reminder background job;
  - the rest panel on the workout screen and the filled mini bar slot;
  - the Settings > Notifications section and the Settings > Workout rows;
  - manifest permissions for posting notifications, promoted notifications and vibration.

  No database migration (settings and timer state are device-local), no backend code and no infrastructure.
- **Dependencies**: first-party only. `androidx.core` (a version that provides the promoted-notification and progress-style helpers), WorkManager with Hilt (already present from `sync`), lifecycle-process (present from `workout-logging`), and AndroidX test libraries for the instrumented notification check. Nothing needs owner approval. design.md confirms versions.
- **Dependencies on other changes**:
  - requires `app-shell` (shared UI patterns, formatting, harness);
  - requires `local-user-settings` (Settings screen and its sections, the device-preference store, Hilt, clock);
  - requires `exercise-master-data` (exercise cooldown, primary/secondary/tertiary muscle tags) and adds a small lookup of exercises by ids to it;
  - requires `program-editor` (per-set cooldown override, carried in the workout snapshot);
  - requires `scheduling-calendar` (today's planned sessions and their times, pending missed sessions, the day ticker, session preview and missed prompt destinations);
  - requires `workout-logging` (active workout state, set completed/undone/finished events, logging actions, owner device, mini bar slot, Settings > Workout section, workout screen) and adds to it a way to load the active workout on demand, for card actions in a cold process;
  - `body-metrics` (applied later) posts its weigh-in notification only through the Body metrics category and the shared posting path provided here. Until then the category exists and posts nothing;
  - `home-current` may later move the missed-session tap target to Home.
- **Offline behaviour**: everything works without network and without sign-in. Timers, reminders and notifications are computed and posted on the device from local data only.
- **Sync**: no new synced data. Notification settings (the reminder style and time included, assumed), the rest end alerts and the running timer stay on the device, following the device-preference split from `local-user-settings`. Only the device that owns the active workout runs its rest timer and pinned card. Pinned card actions change the log through the normal logging path, so those changes sync as usual.
- **Performance**:
  - The rest countdown redraws only its own ring and text and never stalls logging.
  - Notification updates are event-driven, coalesced and rate-limited, and never posted from the main thread. Chronometers count on the system side, so no per-second updates are posted.
  - Background work is limited to one inexact wake-up at the end of each rest and a few reminder jobs per day.
  - Targets are measured at the release performance gate (`play-readiness` D15).
- **Security**:
  - New surface: notification content on the lock screen (minimal public versions) and notification actions that change the log (non-exported receivers, immutable explicit pending intents, validated extras, unlock required). The exported launcher activity also reads a route extra that any app can send: it is validated and only navigates.
  - New permissions: posting notifications (runtime, requested in context), promoted notifications and vibration (install-time).
  - No secrets, accounts or network.
- **Cost**: no Azure or paid-service cost.
- **Owner hands-on check**: during implementation the owner verifies on the S25 Ultra how the pinned card appears in Samsung's Now Bar and on the lock screen, that the actions work, and how the end-of-rest alert behaves with the screen off. The findings are recorded in the PR.

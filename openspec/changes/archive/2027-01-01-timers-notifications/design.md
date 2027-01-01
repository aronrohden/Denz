# Design

## Context

This change builds on unarchived changes and reuses their decisions by name without redefining them:
- `app-shell`: `DenzScaffold`, `PinnedActionBar`, `DetailPopup`, `StatusIcon`, `DenzIcons`, the motion system, `RegionalSettings` and time formatting, Konsist (D18), `quickCheck` (D19), CI jobs (D20), StrictMode (D21), Maestro (D22), benchmarks and baseline profile (D23).
- `local-user-settings`: Hilt (D9), the injected `Clock`, the application scope, `DevicePreferencesRepository` on the `device_preferences` DataStore (D5), Settings sections composed in code (D10).
- `sync`: WorkManager with `HiltWorkerFactory` (D1).
- `exercise-master-data`: `exercise.cooldown_seconds` (default 90) and `primary_muscle_id`/`secondary_muscle_id`/`tertiary_muscle_id` (D3), read through `ExerciseRepository`.
- `program-editor`: per-set `cooldown_seconds` override resolved to the effective cooldown by `PlanTreeBuilder` (D6).
- `scheduling-calendar`: `ScheduleRepository.observeProjections(horizon)` with today's occurrences, times of day and pending missed sessions (D6/D7), `DayTicker.today` (D10), `WorkoutLoggingBridge` (`observePerformedInRange`, `activeWorkout`, D11), `SessionPreviewRoute` and the Calendar with `MissedPrompt` (D14).
- `workout-logging`:
  - `ActiveWorkoutStore` with `active: StateFlow<ActiveWorkoutSnapshot?>` and `events: SharedFlow<WorkoutEvent>` (`SetCompleted(setId, exerciseId, cooldownSeconds, at)`, `SetUndone`, `Finished`) (D15);
  - the edits `CompleteSet`, `EditValues`, `SkipSet` applied through the store, with `WorkoutWriter` (D5);
  - `PrefillRules`, `RequiredValues` and `HistoryReader` (D6/D7);
  - the snapshot `workout_set.cooldown_seconds` (D3/D4);
  - the owner install and Continue here (D9);
  - `WorkoutRoute`, the mini bar's empty cooldown slot (D10), `WorkoutSettingsSection` (D17).
- `body-metrics` (applied later): its D10/D12 expect the Body metrics channel id, a category flag `Flow` and the permission state from this change, and plan to post with `NotificationManagerCompat` and their own `PendingIntent`. This change routes every notification through one posting path, so the hook `body-metrics` must use is the Body metrics category with `NotificationPoster` and `DenzPendingIntents` (D6, D10). The category, channel and switch exist from this change on. Nothing posts in it until `body-metrics` is applied.

Additions this change makes to earlier changes (small, inside their packages, named in the PR):
- **adds to `exercise-master-data`**: `ExerciseRepository.observeByIds(ids): Flow<List<Exercise>>`, one indexed `exercise_id IN (…)` query. That change defines no by-ids observer.
- **adds to `workout-logging`**: a suspend `ActiveWorkoutStore.ensureLoaded()` that exposes the store's existing process-start rehydration (its D5), so a broadcast in a cold process can wait for the owned active workout. That change rehydrates only from the startup initializer.

Set-level details the hooks' `ActiveWorkoutSnapshot` does not name (current set id, set position and count per exercise, option id) are read from the store's full `Workout` state (workout-logging D5). No snapshot field is added.

See proposal.md (Why) and `specs/rest-timers`, `specs/notifications` for the required behaviour.

Constraints that shape the approach:
- **No foreground service and no exact alarms** (brief). Once the app is in the background, Android freezes cached processes, so an in-process `delay` cannot be relied on. Only system scheduling (inexact `AlarmManager`, WorkManager) and system-side chronometers keep working.
- **SET DONE < 50 ms at 120 Hz** (`workout-logging`). Starting a timer and updating the card must add no I/O and no measurable work to that path.
- **Android 16 Live Update rules** (developer.android.com, Live Updates). A Live Update must:
  - be standard or `ProgressStyle`;
  - declare `POST_PROMOTED_NOTIFICATIONS` and request promotion;
  - be ongoing with a content title;
  - have no custom views, not be colorized and not be a group summary;
  - use a channel above `IMPORTANCE_MIN`.

  The user can turn promotion off (`canPostPromotedNotifications`). Dismissed Live Updates should not be reposted unprompted. Upcoming events are not appropriate Live Updates.
- **Android 13+ notification permission** (`POST_NOTIFICATIONS`, runtime). On Android 12 notifications are allowed by default unless the user turns them off. On Android 14 and later, users can dismiss ongoing notifications.

## Goals / Non-Goals

**Goals:**
- One pure rule set for rest timing (`domain.timer`) and one for reminders (`notifications`, pure files), both driven by an injected `Clock`.
- A rest timer whose single source of truth is an end instant held in memory and persisted on the device, so every surface (rest panel, mini bar, pinned card, end alert) derives the same remaining time.
- One posting gate that every notification goes through (categories, channels, permission, public versions, ids). `body-metrics` uses the same gate.
- An event-driven pinned card whose rate is limited, rendered off the main thread, with actions that reuse the workout's own edit path.

**Non-Goals:**
- No Room table or migration. All state is device-local DataStore.
- No changes to scheduling projections, logging rules or the plan.
- No `BOOT_COMPLETED` receiver of our own (WorkManager reschedules its own work; a rest timer does not outlive a reboot meaningfully).
- No Glance, widget, Wear or Quick Settings tile.
- No notification history screen.

## Decisions

### D1. Dependencies and lean-architecture justification

No new dependency needs owner approval.

| Need | Provided by | Status |
|---|---|---|
| Notifications, channels, actions, public versions | `androidx.core` `NotificationManagerCompat`/`NotificationCompat`, platform `Notification.Builder` | Platform. Version raised to the first release with `canPostPromotedNotifications` and the promoted-ongoing helpers (≥ 1.17, confirmed at apply) |
| Live Update progress | platform `Notification.ProgressStyle` (API 36), or `NotificationCompat.ProgressStyle` where the pinned core version has it | Platform |
| Rest end wake-up | `AlarmManager.setAndAllowWhileIdle` (inexact, no permission) | Platform |
| Reminders, daily checks | WorkManager + `hilt-work` | Exists (`sync`) |
| Foreground signal | `ProcessLifecycleOwner` (lifecycle-process) | Exists (`workout-logging`) |
| Vibration, sound | `VibratorManager`/`VibrationEffect`, `RingtoneManager`/`Ringtone`, `AudioManager` ringer mode | Platform |
| Device state and preferences | Preferences DataStore | Exists |
| Ledger and timer serialisation | kotlinx.serialization | Approved (brief) |
| Ring | Material 3 `CircularProgressIndicator` (determinate) | Exists |
| Time picker | Material 3 `TimePicker` in a dialog | Exists |
| Instrumented notification checks | `androidx.test.uiautomator` | First-party test library (platform) |

Deliberately not added: a timer or notification library, a foreground service, `SCHEDULE_EXACT_ALARM`/`USE_EXACT_ALARM`, `USE_FULL_SCREEN_INTENT`, and Glance.

### D2. Package layout additions

```
dk.rohden.denz.domain.timer      pure: RestTimer (value), RestRules (duration, sharesMuscle, decide), RestClock
                                 (remaining, fraction, extend, isOver), RestLimits (max 600 s, +30 s step)
dk.rohden.denz.data.timer        RestTimerController (application singleton), RestTimerStore (device_state DataStore),
                                 RestEndAlarm (AlarmManager wrapper), RestEndReceiver, RestAlerter (vibration/sound),
                                 RestInfoSource (cooldown + muscle tags of the active workout's exercises)
dk.rohden.denz.notifications     NotificationCategory, NotificationChannels, NotificationIds, NotificationPrefs
                                 (repository over device_preferences), NotificationGate, NotificationPoster,
                                 DenzPendingIntents, PermissionState;
                                 pinned: PinnedCardRules (pure), PinnedCardModel, PinnedSessionPublisher,
                                 PinnedCardRenderer, PinnedActionReceiver, PinnedActionHandler, PinnedDismissReceiver,
                                 SessionInteractions;
                                 reminders: ReminderRules (pure), ReminderInputs, ReminderLedger, ReminderScheduler,
                                 ReminderWorker, RemindersRenderer;
                                 CooldownFinishedRenderer
dk.rohden.denz.notifications.ui  NotificationPermissionRequester (composable launcher helper)
dk.rohden.denz.settings.ui       (exists) + NotificationsSettingsSection, + two rows in WorkoutSettingsSection
dk.rohden.denz.workout.ui        (exists) + RestPanel, RestSlot (fills MiniWorkoutBar's cooldown slot)
```

- `domain.timer` is used by the workout screen, the mini bar, the pinned card, the end-of-rest alert, and later `home-current`'s active card. That meets the "shared by 2+ features" rule. It imports only Kotlin, `java.time` and `domain.workout` types.
- `ReminderRules` and `PinnedCardRules` are pure Kotlin files inside `notifications`. Only notifications use them, so no `domain` package is created for them.
- Konsist adds the packages and rules in D16.

### D3. Rest timer model and rules (`domain.timer`, pure)

- `RestTimer(id, workoutId, setId, startedAt: Instant, endsAt: Instant, lengthSeconds: Int, alerted: Boolean)`. `id` = `setId` + `startedAt` epoch millis, so a re-completed set gets a new timer.
- `RestRules.duration(setCooldown: Double?, exerciseCooldown: Double?)` returns the first non-null value of the set's snapshot cooldown and the exercise's current default, otherwise 90 s. The result is rounded to whole seconds and clamped to 0–600 (exercise-master-data and program-editor bounds). 0 means no timer.
- `RestRules.sharesMuscle(a, b)`: the non-null `{primary, secondary, tertiary}` id sets of the two exercises intersect. Empty sets never share.
- `RestRules.decide(event, snapshotAfter, info)`. Inputs: `SetCompleted`, the `ActiveWorkoutSnapshot` emitted after the edit, and the exercise info map. It returns `Start(duration)` or `None`:
  - **Within the exercise**: the snapshot's current exercise is still the completed set's exercise. Start.
  - **Between exercises**: the current exercise is a different one. Start only if `sharesMuscle(completedExercise, currentExercise)`.
  - **No current exercise** (all sets resolved): None.
  - Duration 0: None.
- `RestClock`:
  - `remaining(timer, now)` = clamp(`endsAt − now`, 0, `lengthSeconds`). The clamp covers a clock moved back (spec).
  - `fraction` = remaining / length.
  - `extend(timer, now)` sets the new remaining to min(remaining + 30 s, 600 s), with `endsAt = now + newRemaining` and `lengthSeconds = max(lengthSeconds, newRemaining)`, so the ring never overflows.
  - `isOver(timer, now)`.
- **Within-exercise "next"** comes from the snapshot's current pointer, read live. A jump during rest changes the preview, not the timer (spec).

### D4. Rest timer controller, persistence and end of rest (`data.timer`)

- **`RestInfoSource`** observes `ActiveWorkoutStore.active`. For the distinct exercise ids of the active workout, it collects `ExerciseRepository.observeByIds` (added to `exercise-master-data`, see Context) for cooldown and the three muscle ids. It keeps an immutable map in memory, built on `Dispatchers.Default`. Every decision at SET DONE is therefore a map lookup with no I/O.
- **`RestTimerController`** is an application singleton started from the existing background startup initializer:
  - `state: StateFlow<RestTimer?>` is the single source for all surfaces.
  - It collects `events` on `Dispatchers.Main.immediate`, so the state changes in the same frame as the logging edit:
    - `SetCompleted` → `RestRules.decide` → set state (replacing any running timer) or leave it;
    - `SetUndone(setId)` for the timer's set → clear;
    - `Finished` → clear.
  - It clears the state when `active` becomes null or its workout id changes (discard, auto-finish, Continue here elsewhere).
  - Skip set and skip exercise produce no event, so they leave the timer unchanged (spec).
  - Commands: `skip()` (clear, no alert), `extendBy30()`, `skipIfId(timerId)` (from the card).
  - Persistence and alarm work run on an IO coroutine after the state change: `RestTimerStore.save(timer?)` (one JSON value in the `device_state` DataStore) and `RestEndAlarm.set(endsAt, timerId)` or `cancel()`.
- **Rehydration**: on process start (and before handling a broadcast, D8), `RestTimerStore.load()`:
  - if the timer's workout is still the owned active one and the timer is not over, it is restored;
  - the stored rest is kept until 5 min past its end, so that the alarm can still post "Rest over" from a cold process;
  - if it is over when Denz is on screen, it is dropped silently (spec "ended while closed").
- **End of rest while the process lives and the app is foreground**: a coroutine `delay`s until `endsAt`, re-armed on every state change. At the end, if `ProcessLifecycleOwner` is at least `STARTED`, `RestAlerter.alert(prefs)` runs: vibration when on, sound when on and `ringerMode == NORMAL`. The state clears (auto-advance), and only the path that cleared it alerts. A rest that ended while Denz was away is cleared without an alert on return. If the app is not started, the alarm path handles it.
- **End of rest in the background** (`RestEndAlarm`): `AlarmManager.setAndAllowWhileIdle(RTC_WAKEUP, endsAt)` to the non-exported `RestEndReceiver` through an immutable explicit `PendingIntent` that carries the timer id. It is inexact and never early. The receiver uses `goAsync`, loads the store, and takes the timer: it clears it atomically, only when the timer id matches, the rest is over and the app is not started. A skipped or already signalled rest is no longer there to take. Then:
  - when it took the timer and now − `endsAt` ≤ 5 min (assumed), it posts Cooldown finished through `NotificationPoster`;
  - it lets the pinned card refresh in every case.

  The pinned card's countdown chronometer shows the exact end on the system side even when the alarm runs late.
- **Dedupe**: the timer id and atomic clearing (compare-and-set on `state`) guarantee one alert per rest across both paths: whichever path clears the timer signals it (spec "One alert per rest"). Nothing sets `alerted`. The field stays in the stored format, and a stored rest that has it set is ignored.
- **`RestAlerter`**:
  - vibration is a short two-pulse `VibrationEffect` with notification usage attributes, so the system vibration intensity applies (assumed);
  - sound is the default notification `Ringtone` with `USAGE_NOTIFICATION_EVENT`, played once;
  - both run off the main thread, need the install-time `VIBRATE` permission only, and never run when the app is not started.
- **Settings** (device preferences in `device_preferences`): `rest_end_vibrate` (default true) and `rest_end_sound` (default false), added to `WorkoutSettingsSection` as two switch rows after the haptics row, with optimistic writes through `DevicePreferencesRepository`.
- **Owner device only**: the store only holds the workout owned by this install (workout-logging D9), so other devices never start timers (spec).

### D5. Rest UI: rest panel and mini bar slot

- **`RestPanel`**, the first item of the workout screen's `LazyColumn` (phone), or the top of the current exercise pane (tablet), while `state != null`:
  - the ring is an M3 determinate `CircularProgressIndicator`. Its size is min(240 dp, 50% of the available width) and it shrinks at large font scales through `BoxWithConstraints`;
  - inside the ring, the remaining time in m:ss (tabular figures);
  - below it, the "Next:" line built from the workout UiState's current set (prefilled values formatted with `RegionalSettings`), plus two 48 dp buttons, Skip and +30 s.
  - SET DONE stays in `PinnedActionBar`.
- **Rendering cost**:
  - the progress lambda reads a frame-driven fraction in the draw phase only (`withFrameMillis` loop while the panel is composed and the lifecycle is `RESUMED`), so the ring animates without recomposition;
  - the rest panel recomposes once per second from a `produceState` ticker aligned to whole seconds of `endsAt`, because it reads the seconds for the time text and for its screen-reader description. Nothing outside the panel recomposes;
  - the panel's model is `@Immutable`.
- **Auto-advance**: when the state clears, the panel leaves with the app-shell small-component motion and the list `animateScrollToItem`s the current set.
- **Accessibility**:
  - one merged semantics node "Rest, 1 minute 12 seconds left. Next: Barbell Chest Press, set 2 of 3";
  - a polite `LiveRegion` announcement only on start and end (not per second);
  - the buttons have labels.
- **`RestSlot`** fills `MiniWorkoutBar`'s cooldown slot with "Rest 0:58" and the same per-second ticker. It is empty when no timer runs.

### D6. Categories, channels, ids and the posting gate

| Category | Channel id | Importance | Default in Denz | Notification id |
|---|---|---|---|---|
| Workout reminders | `workout_reminders` | DEFAULT | Gentle (style) | 3 |
| Pinned session | `pinned_session` | LOW, no sound (assumed) | On | 1 |
| Pin before start | `pin_before_start` | LOW | Off | 4 |
| Cooldown finished | `cooldown_finished` | HIGH, vibration on, no sound (assumed) | On | 2 |
| Missed sessions | `missed_sessions` | DEFAULT | Off (assumed) | 5 |
| Body metrics | `body_metrics` | DEFAULT | Off (assumed) | 6 (used by `body-metrics`) |

- `NotificationChannels.ensure()` creates all six, with names and descriptions from resources and lock-screen visibility private. It runs from the background startup initializer and lazily before each post (idempotent). Changing an importance later requires a new channel id. That is accepted and none is planned.
- **`NotificationPrefs`** (`device_preferences` keys): `notif_reminder_style` (`off` | `gentle` | `on_schedule`, unknown → `gentle`), `notif_reminder_minutes` (default 1020 = 17:00), and one boolean per other category. It exposes `Flow<NotificationSettings>`.
- **`NotificationGate`**:
  - `permitted()`: `areNotificationsEnabled`;
  - `channelOn(category)`: importance ≠ NONE;
  - `observeEnabled(category): Flow<Boolean>` combines the preference with a `systemState` flow refreshed on `ProcessLifecycleOwner` `ON_START` and after each permission result. Binder calls run on IO.
  - `canPromote()`: `NotificationManagerCompat.canPostPromotedNotifications()` on API 36+.
- **`NotificationPoster.post(category, build)`**: checks the gate at post time, applies the channel, the category's fixed id, `VISIBILITY_PRIVATE` and a mandatory public version (D11), and posts on a single-parallelism IO dispatcher. It returns whether it posted. `cancel(category)` and `cancelAll(category)` are also provided. When a category's preference turns off, the poster cancels that category's notification (spec "Turning off removes").
- **Hook for `body-metrics`** (replaces the direct posting its D10 plans). The Body metrics category is the only way `body-metrics` posts:
  - `NotificationCategory.BODY_METRICS` (channel `body_metrics`, fixed id 6);
  - `NotificationGate.observeEnabled(BODY_METRICS): Flow<Boolean>` for its scheduler (Denz switch, channel and permission combined);
  - `NotificationGate.permitted()` and `channelOn(BODY_METRICS)` if it needs them separately;
  - `NotificationPoster.post(BODY_METRICS) { title, text, publicVersion, contentIntent }`: `body-metrics` supplies only its fixed texts and a content intent from `DenzPendingIntents.content(route)` (D10). The poster applies channel, id, visibility and the gate;
  - `NotificationPoster.cancel(BODY_METRICS)` for "saving a bodyweight entry cancels the notification".

  `body-metrics` does not reference `NotificationManager(Compat)` or create a `PendingIntent` itself (Konsist D16). Until it is applied, nothing calls `post(BODY_METRICS)`. The contract is covered by a test in this change.
- **"In-app cards never notify"** is structural: only the rule owners in `notifications`, `data.timer`'s receiver and `data.body`'s worker may call `NotificationPoster`, and nothing else may touch `NotificationManager(Compat)` (Konsist D16).

### D7. Permission flow

- `PermissionState`: `granted` | `requestable` | `blocked` (after Android's two-denial rule, or on Android 12 with notifications off). It is derived from `permitted()`, the activity's `shouldShowRequestPermissionRationale`, and the `notif_permission_requested` flag in `device_state`.
- `NotificationPermissionRequester` (composable, `rememberLauncherForActivityResult(RequestPermission)`) is used in two places only:
  1. **Settings > Notifications**: turning on a category or choosing Gentle/On schedule while not `granted` stores the preference optimistically, then requests if `requestable`, otherwise opens `Settings.ACTION_APP_NOTIFICATION_SETTINGS`. The "Notifications are off for Denz" row with Turn on uses the same logic.
  2. **First workout start**: `WorkoutRoute`'s first composition on this install, when Pinned session or Cooldown finished is on and `notif_permission_requested` is false. It requests once after the first frame, never blocks the workout and sets the flag whatever the result (assumed).
- Nothing else requests. There is no launch-time request, and no request from Home or from background code (spec).
- On API 31–32 there is no runtime dialog. `blocked` leads to the system settings link.

### D8. Pinned session card

- **`PinnedSessionPublisher`** (application scope, started from the background initializer) combines:
  - `ActiveWorkoutStore.active`, plus the store's full `Workout` state for the current set id, set positions and counts (Context);
  - `RestTimerController.state`;
  - `NotificationGate.observeEnabled(PINNED)`;
  - the dismissed flag;
  - `setDoneReady`: whether the current set's required values can be prefilled. This comes from `HistoryReader.observe` for the current key, `PrefillRules` and `RequiredValues`, computed on `Dispatchers.Default` with `distinctUntilChanged` on the key.

  The pure `PinnedCardRules.model(...)` turns these into `PinnedCardModel?` (null = remove the card).
- **`PinnedCardModel`**:
  - title (workout name);
  - text (full name, exercise-master-data D18): "Barbell Chest Press · Set 2 of 3", or "Rest · Next: Barbell Chest Press · Set 2 of 3";
  - summary: "2 of 6 exercises done, 1 skipped";
  - segments: one per exercise in order, length = set count (min 1), status, merged to at most 10 (see "Segment cap");
  - progress = resolved sets; the current exercise index for the point;
  - chronometer: `startedAt` counting up, or `endsAt` counting down during rest;
  - actions: `setDone` (only when `setDoneReady` and a current set exists), `skip` (rest or set);
  - the ids the actions target (workout, set, timer).
- **Rate limiting**: `distinctUntilChanged` on the model, then a throttle that posts the first change at once and later changes at most once per second with the latest value. A card action and the end-of-rest alarm refresh the card at once, outside the throttle, because their process may end right after. Both paths share one lock and the last posted model, so identical content is never posted again. Rendering and `notify` run on the poster's single-parallelism IO dispatcher. Chronometers tick on the system side, so there are no time-only updates.
- **`PinnedCardRenderer`**:
  - **API 36+**: `NotificationCompat.Builder` on `pinned_session`. `ProgressStyle` has `setStyledByProgress(false)`, one `Point` at the start of the current exercise in the current colour, and the `DenzIcons` dumbbell as tracker icon, tinted `onSurface`. Segment colours are night-qualified colour resources with the values of these theme roles: completed = `primary`, partial = `primaryContainer`, skipped = `outline`, current = `tertiary`, pending = `surfaceVariant`. The builder also sets:
    - `setRequestPromotedOngoing(true)`, `setOngoing(true)`, `setOnlyAlertOnce(true)`, a content title, no custom views, not colorized;
    - no short critical text (such as "2/6"): it would replace the chronometer in the status bar chip, which the spec requires;
    - `setWhen` + `setUsesChronometer` + `setChronometerCountDown(rest)`;
    - category progress, a content intent to `WorkoutRoute`, a delete intent, actions, and the public version.

    **Segment cap**: Android 16's `ProgressStyle` draws at most 10 segments; with more it draws one bar without statuses. Evidence: read by the implementer in the Android 16 platform source, not tried on a device. One segment per exercise is therefore infeasible above 10 exercises. `PinnedCardRules` merges neighbours until 10 are left: the last two pending ones first, then the first two of equal status, then the first two that are not current. Merged exercises of different status count as partial. The current exercise is never merged, and the text summary states the exact progress.
  - **API 31–35**: `NotificationCompat.Builder` with the same fields, `setProgress(totalSets, resolvedSets, false)` and the same chronometer and actions.
- **Actions**: `PendingIntent.getBroadcast` to the non-exported `PinnedActionReceiver`, built by `DenzPendingIntents` (always `FLAG_IMMUTABLE`, explicit component, request code per action). Extras are the action code, workout id, set id and timer id. `Notification.Action.Builder.setAuthenticationRequired(true)` (assumed, spec).
- **`PinnedActionHandler`** (from the receiver with `goAsync`, on the application scope, 8 s timeout):
  1. validate the extras: known action code, ids ≤ 36 characters in UUID form;
  2. `ActiveWorkoutStore.ensureLoaded()` (added to `workout-logging`, see Context);
  3. `RestTimerController` rehydrates;
  4. check that the owned active workout id matches. For Set done and Skip set, the current set id must equal the extra. For Skip rest, the timer id must match instead, and the set is not checked. Anything stale changes nothing;
  5. Set done: recompute the prefill with `HistoryReader.observe(key).first()`, `PrefillRules` and `RequiredValues`. When values are missing, do nothing. Otherwise apply `CompleteSet` alone, which carries the prefilled values, through the store on `Main.immediate`, as the UI does. That emits `SetCompleted` and starts the timer. Skip set applies `SkipSet`. Skip rest calls `skipIfId`;
  6. the publisher refreshes the card from the new state.
- **Undo after Set done**: `SessionInteractions` holds the inverse edit in memory until the workout screen of that workout is shown, which takes it and offers the usual Undo. If the process ends first, the offer is lost; the logged set is not.
- **Dismissal**: the delete intent goes to the non-exported `PinnedDismissReceiver`, which stores `pinned_dismissed_workout = workoutId` in `device_state` and memory. The publisher's model is null while the flag matches the active workout. `SessionInteractions.signal()` clears the flag. It is called by `WorkoutViewModel` on screen open and on every user-dispatched edit (spec). Background changes (timer, sync) never clear it. On API 31–33 the system does not let users swipe ongoing notifications away, which is acceptable.
- **Removal**: model null when there is no owned active workout (finish, discard, auto-finish, takeover), when the category is off, or when posting is not allowed. The poster cancels id 1.

### D9. Reminders, missed sessions and pin before start

- **Inputs** (`ReminderInputs`, assembled off the main thread):
  - from `ScheduleRepository.observeProjections` (default horizon, D7 there): today's session occurrences with status `TODAY`, time of day, program and session names and occurrence keys; tomorrow's not needed. Also the pending missed occurrences per program;
  - `WorkoutLoggingBridge.observePerformedInRange(today, today)` (started today on any device);
  - `activeWorkout`;
  - `DayTicker.today` (date and zone), `NotificationSettings`, the `ReminderLedger` and `now`.
- **`ReminderLedger`** (JSON in `device_state`, entries kept 14 days, at most 200 keys): reminder posts per date, occurrence keys reminded per date, missed occurrence keys ever notified, the last missed post date, and pin-before-start dismissed keys per date.
- **`ReminderRules.evaluate(inputs) → ReminderPlan`** (pure): `post` and `withdraw` actions for now, plus `nextWakeAt: Instant?`.
  - Gentle: due at `reminderTime` today if not posted today, the daily cap (3) is not reached, a `TODAY` session exists, nothing was started today, no workout is active, no pin-before-start for that session is visible, and now − due ≤ 60 min.
  - On schedule: for each timed `TODAY` occurrence not started and not reminded, due at its time, grouped by equal time, with the cap, the active check and the 60 min lateness rule.
  - Missed: from `reminderTime` until the end of the day when the category is on, not posted today, and some pending missed key is not in the ledger. It has no 60 min lateness drop, because it is as useful later the same day.
  - Pin before start: active window [time − 60 min, midnight) for the earliest unstarted timed `TODAY` occurrence, or [`reminderTime`, midnight) for an untimed one, unless dismissed today.
  - Withdraw: a reminder whose occurrence is started, skipped or moved; missed when none of its keys is still pending; pin before start at start or resolution.
  - Times are local wall-clock in the current zone (`ZonedDateTime.of(today, time, zone)`), so travel and DST follow scheduling D10. A zone change is seen while the process lives, and otherwise at the next start or wake-up (see Risks).
- **`ReminderScheduler`** (application scope, started from the background initializer) observes the inputs with `conflate` and `mapLatest` on `Dispatchers.Default`. It applies the immediate actions through the renderers and `NotificationPoster`, writes the ledger, and enqueues unique one-time work `reminders` (`REPLACE`) with `initialDelay = nextWakeAt − now`. It runs whenever the process runs (UI, sync worker, broadcasts), so withdrawals after synced changes happen promptly.
- **`ReminderWorker`** (`@HiltWorker`) reads each input once (`first()`), runs the same `evaluate`, applies it, and enqueues the next wake-up. It has no constraints (no network). WorkManager persists the work across reboots and process death.
- **Expiry without wake-ups**: reminder, missed and pin-before-start notifications are posted with `setTimeoutAfter(untilLocalMidnight)`, so day-end removal needs no job.
- **`RemindersRenderer`**: standard notifications.
  - Workout reminders and Missed sessions are auto-cancel, with text naming the sessions and the public version (D11).
  - Pin before start is ongoing but not promoted, with "Next: Push · 18:00 · 6 exercises" and a delete intent that records its dismissal.
  - Content intents (D10) open the session preview (one session) or Plan > Calendar (several or missed).
  - One id per category, so a newer reminder replaces the visible one.

### D10. Notification taps and navigation

- Content intents are explicit activity intents to `MainActivity` with an internal route extra (`workout/{id}`, `session/{occurrence}`, `calendar/today`, `calendar/missed/{programId}`), built by `DenzPendingIntents` with `FLAG_IMMUTABLE`.
- `MainActivity` maps the extra to the type-safe routes through a small `NotificationRouteParser` that validates the ids.
- No intent filters are added. `MainActivity` is the exported launcher, so any app can start it with this extra. The route is therefore untrusted: it is validated, and it only navigates. It never changes data. An unknown route, or a workout route without a valid id, is ignored; a malformed session route opens Plan > Calendar on today.
- The program id in `calendar/missed/{programId}` is written but ignored by the parser: every `calendar/…` route opens Plan > Calendar on today, which shows the missed-sessions prompts of all programs, that program's included.
- An unknown or deleted target falls back to Plan > Calendar on today (spec "Target gone").
- `DenzPendingIntents.content(route)` is the one builder for content intents. `body-metrics` adds its `body/entry` route to `NotificationRouteParser` (mapped to its entry destination). Until then the route does not exist.

### D11. Lock-screen privacy

- Every notification has `VISIBILITY_PRIVATE` and a `publicVersion` with only fixed strings: "Workout in progress" with the same chronometer, "Rest over", "Workout reminder", "Missed session", "Next workout today". Body metrics supplies its own (body-metrics D10).
- The poster refuses to post without a public version, enforced by a unit test over all builders.
- No notification text contains values (weights, reps, body data). Names of sessions and exercises appear only in the private content.

### D12. Settings > Notifications

- `NotificationsSettingsSection` sits after `WorkoutSettingsSection` and before body-metrics' section (body-metrics D11 expects that order). `SettingsUiState` gains `NotificationsUi` (style, time, category switches, channel-off flags, `PermissionState`, Live Updates allowed). Rows:
  1. a "Notifications are off for Denz" banner row with Turn on, when not `granted`;
  2. a "Live Updates are off for Denz" row on API 36+ when `canPromote()` is false, opening `ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS` with `EXTRA_APP_PACKAGE` (`ActivityNotFoundException` → app notification settings);
  3. Workout reminders: the shared `PreferenceChoice` with Off | Gentle | On schedule. It is a radio list with a supporting text per style where the three segments do not fit the row, as on phones, and a segmented choice where they do;
  4. Reminder time: an M3 `TimePicker` dialog with `RegionalSettings.is24Hour`, shown when Gentle, Missed sessions or Pin before start is on;
  5. switch rows for Pinned session, Pin before start, Cooldown finished, Missed sessions and Body metrics, each with a trailing icon button "System settings" (`ACTION_CHANNEL_NOTIFICATION_SETTINGS`) and a `StatusIcon` + "Off in system settings" when the channel is blocked.
- System state is re-read on `ON_RESUME` off the main thread. Writes are optimistic through `NotificationPrefs`.

### D13. Startup and lifecycle wiring

- The existing background startup initializer (after the first frame) starts: `NotificationChannels.ensure()`, `RestTimerController` rehydration, `RestInfoSource`, `PinnedSessionPublisher` and `ReminderScheduler`.
- Broadcast entry points (`RestEndReceiver`, `PinnedActionReceiver`, `PinnedDismissReceiver`) and `ReminderWorker` call the same singletons through Hilt (`@AndroidEntryPoint` receivers). They never wait for UI.
- Manifest:
  - permissions `POST_NOTIFICATIONS`, `POST_PROMOTED_NOTIFICATIONS` and `VIBRATE`;
  - three receivers with `android:exported="false"`;
  - no services of our own.

  WorkManager's merged components and `RECEIVE_BOOT_COMPLETED` come from the library (it reschedules its own work).

### D14. Data and sync

- No Room changes.
- `device_preferences` gains the notification settings and the two rest end settings. Placement follows local-user-settings D5: notification categories are listed there as device preferences (brief proposed default). The reminder style and Reminder time are placed with them (assumed), because they control what this device posts. The rest end vibration and sound sit with haptics (assumed). None of them goes into `user_preferences`.
- A new `device_state` Preferences DataStore file holds the rest timer, the permission-requested flag, the pinned-dismissed workout and the reminder ledger. This is device state, not preferences, and never syncs. Keeping it in its own file avoids rewriting preferences on every timer change.
- Nothing is added to `SyncRegistry`. Actions from the card change the log only through `ActiveWorkoutStore`/`WorkoutWriter`, so they sync like in-app logging.
- Data stored is ids, instants and booleans, with no names or values.

### D15. Untrusted inputs

- Intent extras (actions, alarms, dismissals, content routes) are validated (D8, D10). Unknown values do nothing.
- DataStore JSON (timer, ledger) is parsed strictly. A parse failure resets it to empty, and a timer longer than 600 s, ending more than 600 s in the future or ended more than 5 min ago is dropped.
- Synced data (names in notification text) is cut to 60 characters and has control characters, formatting characters and line or paragraph separators stripped before it goes into notification text.

### D16. Konsist and checks added

| Rule | Purpose |
|---|---|
| `domain.timer`, `data.timer`, `notifications`, `notifications.ui` are allowed packages. `domain.timer` imports only Kotlin, `java.time` and `domain..` | layout, pure domain |
| `domain.timer`, `ReminderRules` and `PinnedCardRules` never call `Instant.now`, `LocalDate.now`, `ZoneId.systemDefault` or Android APIs | time and zone are inputs |
| Only `notifications` and `data.timer` reference `NotificationManager`/`NotificationManagerCompat`/`AlarmManager`. Only `notifications`, `data.timer` and `data.body` call `NotificationPoster` | one gate; in-app cards never notify |
| `PendingIntent` is created only in `DenzPendingIntents` (plus Lint `UnspecifiedImmutableFlag` as error) | immutability |
| No `Log.*`/`println` with workout or notification model arguments | privacy |

A merged-manifest unit test asserts:
- every Denz receiver has `exported=false`;
- none of `SCHEDULE_EXACT_ALARM`, `USE_EXACT_ALARM`, `USE_FULL_SCREEN_INTENT` or `FOREGROUND_SERVICE*` is present;
- no Denz `<service>` exists.

### D17. Testing approach

| Area (spec requirement) | Test type | Runs in |
|---|---|---|
| `RestRules` (duration sources, 90 s fallback, 0 s, clamp, within/between exercises, P/S/T combinations, no tags, last set), `RestClock` (remaining, clamp after clock change, extend and cap, fraction), `ReminderRules` (gentle, on schedule, grouping, caps, lateness, active workout, started on another device, withdrawals, missed once per key, pin-before-start windows, DST and zone change in Europe/Copenhagen and America/New_York), `PinnedCardRules` (segments, statuses, text, actions availability, rest vs set) | Pure JUnit with a fake `Clock`; da-DK/en-US where text is formatted | quickCheck |
| `RestTimerController`: events → state on the same dispatcher turn, undo/finish/active change clearing, skip-set no-op, persistence and rehydration, alarm set/cancel (Robolectric `ShadowAlarmManager`), foreground alert vs background path, one alert per rest, `RestEndReceiver` lateness rule | Robolectric + temp DataStore + Turbine, fake `ActiveWorkoutStore` events and lifecycle | quickCheck |
| `NotificationChannels`, `NotificationGate`, `NotificationPoster` (gate checks, public version required, cancel on category off), `body-metrics` API contract | Robolectric `ShadowNotificationManager` | quickCheck |
| `PinnedSessionPublisher`: throttle (5 changes in 3 s → ≤ 4 posts), removal cases, dismissal and re-show by `SessionInteractions`, takeover; renderer on API 31–35 (compat progress, actions, chronometer, public version) and on API 36 (`ProgressStyle` segments/points, promotion request) | Robolectric notification shadows at SDK 33 and 36 (where Robolectric supports 36; otherwise covered by the instrumented row) | quickCheck |
| `PinnedActionHandler`: Set done with prefill, missing values, stale set, Skip rest/Skip set, invalid extras, cold-process path | Robolectric + in-memory Room + real store, fake `Clock` | quickCheck |
| `ReminderScheduler` + `ReminderWorker`: next wake-up enqueued, `REPLACE`, posting on run, withdrawal on start/skip/push, timeout until midnight, offline | `work-testing` `TestDriver` (`setInitialDelayMet`) + Robolectric shadows + fake schedule and bridge | quickCheck |
| Permission flow: no request on launch, Settings toggles, first workout start once, blocked → settings intent, Android 12 | Robolectric with `ShadowApplication` permission grants and intent assertions; Compose tests | quickCheck |
| UI: rest panel (phone, tablet pane, light/dark, 200% portrait/landscape), mini bar slot, Settings > Notifications (all states incl. banner, Live Updates row, channel off), Settings > Workout rows, TalkBack descriptions and announcements | Compose UI on Robolectric + Roborazzi with ATF | quickCheck |
| Live Update on API 36+: posted card has `hasPromotableCharacteristics()`, `FLAG_PROMOTED_ONGOING` when allowed, actions from the shade via UiAutomator log a set, content intent opens the workout | Instrumented test on an API 36+ emulator image | `connectedCheck` (`android-device`) |
| Journey: start workout → permission dialog once → SET DONE → rest panel → +30 s → background → card countdown → Set done from shade → reopen → finish → card gone; airplane mode | Maestro flow (smoke tag), StrictMode clean | Local emulator (`maestro test`) |
| Performance: SET DONE latency with timer, rest panel frame timing, card update counts | Macrobenchmark journey written in `play-readiness`; the card update count test | journey at the release performance gate (`play-readiness` D15); count test on PRs |
| Owner device check: Samsung Now Bar, lock screen redaction and unlock-to-act, screen-off rest end latency (10 rests, recorded), Samsung battery settings | Manual on S25 Ultra, findings in the PR | owner |

## Performance

- **Main-thread impact**:
  - At SET DONE: one `RestRules.decide` over in-memory maps (microseconds) and a `StateFlow` update in the same dispatcher turn. DataStore writes and the `AlarmManager` call run on IO after it.
  - Rest panel: draw-phase-only ring animation, one recomposition of the panel per second and none outside it, `@Immutable` models. The mini bar slot recomposes one text per second.
  - Notifications: the model is built on `Dispatchers.Default`, rendering and `notify` on a single IO lane, throttled to ≤ 1 post/s except for an immediate update after a card action or the end of a rest. Chronometers count on the system side.
  - Reminders: evaluated off the main thread with `conflate`/`mapLatest`. Projection reads reuse scheduling's memoised flow.
- **Battery**: one inexact alarm per rest (cancelled on skip or undo), one WorkManager wake-up per planned reminder or daily check (typically 1–4 a day), no polling, no services. Expiry uses `setTimeoutAfter` instead of jobs.
- **Expected latency** (targets, S25 Ultra, release):
  - rest panel visible within 2 frames of SET DONE (spec);
  - SET DONE latency unchanged (< 50 ms);
  - card update ≤ 1 s after an in-app action;
  - card action applied within 1 s warm and 3 s cold (spec, assumed);
  - in-app rest end alert within 100 ms of `endsAt`;
  - background rest end alert best effort (inexact; never early; dropped after 5 min).
- **How measured**: latency and frames at the release performance gate (`play-readiness` D15). This change adds no benchmarks, profile extensions or timing tests. The throttle count test, StrictMode in the Maestro flow and the owner's screen-off latency record on the S25 Ultra stay.

## Security

- **Secretless**: confirmed. No network, tokens, keys or CI secrets are added, and no exception is requested.
- **Assets**: workout progress shown in notifications (session and exercise names), device state (ids and instants), notification settings.
- **Trust boundaries**:
  - (1) intents delivered to Denz's receivers and activity from notifications and alarms;
  - (2) the lock screen and notification surfaces (including OEM surfaces like Samsung's Now Bar);
  - (3) DataStore content read back;
  - (4) synced names placed into notification text.
- **Attack surface and mitigations**:
  - all receivers are `exported=false` and every `PendingIntent` is explicit and `FLAG_IMMUTABLE` (Konsist, Lint and a manifest test);
  - extras are validated and actions are checked against the current owned workout and set, so stale or forged values change nothing;
  - no intent filters or deep-link schemes are added. `MainActivity` is the exported launcher, so other apps can send it the route extra: it is validated and only navigates, never changing data (D10);
  - card actions require unlock (`setAuthenticationRequired`, assumed);
  - names are cut and sanitised (D15).
- **Privacy**:
  - public versions carry fixed text only (D11), and no values appear in any notification;
  - no notification or workout content goes to logcat (Konsist);
  - body data stays with `body-metrics`, which uses the gate with its own value-free text.
- **Permissions**: `POST_NOTIFICATIONS` (runtime, requested only in context), `POST_PROMOTED_NOTIFICATIONS` and `VIBRATE` (install-time, normal). No exact alarm, full-screen intent or foreground service permissions.
- **Authn/authz**: unchanged. Log changes from card actions go through the existing writer and sync under the signed-in user.

## Cost

No cost impact. No Azure resource or paid service is added. All behaviour runs on the device. Cheaper alternatives are not applicable.

## Risks / Trade-offs

- [Inexact alarms can deliver the background "Rest over" late, by tens of seconds when the device is idle or batching] → The pinned card's system-side countdown is always exact. The in-app alert is exact while Denz is on screen. Late alerts beyond 5 min are dropped. The owner measures screen-off latency on the S25 Ultra. If it is unacceptable, a later change may propose exact alarms or a short-lived service for owner approval (outside this change's scope).
- [Samsung battery optimisation ("sleeping apps") delays WorkManager reminders or alarms] → Reminders tolerate up to 60 min of lateness and are then dropped, never posted out of context. The owner check records the behaviour. Settings is not changed to ask for battery exemptions.
- [The platform caps `ProgressStyle` at 10 segments (read in the platform source, not tried on a device), or Samsung's Now Bar renders the card differently] → Merging neighbouring segments (D8), the instrumented API 36 check, and the owner Now Bar check. The text summary always carries the progress.
- [Live Update promotion refused for a `LOW` importance channel on some builds] → The instrumented test asserts promotion. If it fails, the channel moves to `DEFAULT` with `setSilent`, using a new channel id, recorded in the PR.
- [Robolectric may not fully support API 36 notification styles] → API 36 rendering is also covered by the instrumented test in `connectedCheck`.
- [Unlock-required actions reduce the value of the lock-screen card in the gym] → A conservative default (assumed). A one-line change if the owner prefers actions without unlock (Open Questions).
- [Card actions in a cold process must rehydrate the workout and history within the broadcast window] → An 8 s timeout inside `goAsync`'s window, measured at < 3 s. On timeout nothing is applied and the card refreshes on the next start.
- [Two sources of "end of rest" (in-process delay and alarm)] → One timer id and atomic clearing dedupe them, with tests for both orders.
- [Flying east while Denz's process is dead: the planned wake-up keeps its old instant, which is later than the same wall-clock time in the new zone] → Known limitation. An On schedule or Gentle reminder can then be late, and is dropped when more than 60 min late; Missed sessions is posted late. Opening Denz or any other process start plans again in the new zone. There is no manifest receiver for time zone changes. Flying west only wakes Denz early, and it then plans again.
- [Default Gentle reminders and the first-start permission prompt may feel intrusive] → One prompt per install, at a moment where the benefit is visible. Gentle posts at most once a day, and everything can be turned off in one place.
- [Defaults Off for Missed sessions and Body metrics mean fewer prompts than some users want] → Conservative (assumed, owner can flip the defaults).
- Trade-off: notification settings and timer state do not sync. Each device asks and remembers on its own. That fits the device-preference rule and keeps the sync contract unchanged.

## Migration Plan

- **Database**: no change.
- **DataStore**: new keys with defaults and a new `device_state` file. Existing installs get the defaults (Gentle, Pinned session and Cooldown finished on, others off). Gentle posts only when permission is granted, which existing Android 13+ installs do not have until asked.
- **Channels**: created on first start after the update.
- **Workout screen and mini bar**: the rest panel and slot appear. Nothing else in logging changes.
- **Rollout**: existing required checks (`android-quick`, `android-assemble`, `android-device` with the new instrumented test and Maestro flow). The `android-device` emulator image must be API 36 or later for the Live Update test. If the current image is older, a second API 36+ image is added to the job, recorded in testing.md. No new required check name.
- **Owner check**: S25 Ultra Now Bar, lock screen and rest end latency before merge, recorded in the PR.
- **Rollback**: revert the PR. Channels stay listed in system settings until the app removes them. A follow-up build deletes unknown channels on start (assumed, only if a rollback happens). DataStore keys are ignored by older builds.

## Open Questions

- Whether pinned card actions should work without unlocking (currently unlock required, assumed).
- Whether the owner wants Missed sessions and Body metrics on by default (currently off, assumed).
- Whether the one-time permission request at the first workout start is acceptable. The brief says "requested only when a non-Off option is chosen". Pinned session and Cooldown finished are on by default, so this change treats the first workout start as the first use of a chosen option (assumed).
- Whether reminder style and Reminder time should follow the account instead of staying on the device (currently device-local, assumed).
- Assumed parameters that can be tuned without changing the approach:
  - Reminder time 17:00;
  - 3 reminders a day;
  - 60 min lateness drop for reminders, 5 min for Rest over;
  - 60 min pin-before-start lead;
  - +30 s cap at 10:00;
  - "Sound when rest ends" off and "Vibrate when rest ends" on;
  - channel importances.
- The screen-off "Rest over" latency on the S25 Ultra. If it is unacceptable, an exact-alarm or service approach needs a separate owner decision.

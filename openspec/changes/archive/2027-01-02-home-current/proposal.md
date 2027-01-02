# Proposal

## Why

Home is the screen Denz opens on, but until now it is a placeholder: the shared-pattern demo from `app-shell`, the welcome card from `local-user-settings` and the interim workout entry card from `workout-logging`. A user who opens the app at the gym or in the morning cannot see what to train today, what comes next, whether a workout is still running or whether sessions were missed, without digging into Plan > Calendar. Everything this needs now exists (schedule projection, missed sessions, live workout state, muscle tags), so this change turns Home into the daily starting point: one glance shows what is live, what is planned today and what is next, with one tap to start or resume. It also gives Home the Current/Progress structure that `progress-views` fills next.

## What Changes

- **Home has two views, Current and Progress.** A segmented toggle [Current][Progress] is pinned at the top of Home and never scrolls away. The user can also swipe horizontally between the two views. Content inside a view that handles its own horizontal gestures (for example a chart) keeps them, so swiping on it does not switch views.
- **Opens on Current; remembers the last choice (assumed: within the app session).** Home opens on Current by default. While the app runs, including after rotation, switching destinations and the system recreating the app, Home keeps the view the user last chose. A fresh app launch opens on Current again (assumed interpretation of "remembers last choice, opens on Current by default"). The choice stays on the device and is never synced.
- **Every device and window width works the same way** (owner decision): one view at a time with the toggle and swipe, also on the Tab S9. Rotating the device or resizing the window keeps the chosen view.
- **Progress view is a host only.** This change provides the Progress view container with a clearly labelled placeholder. `progress-views` fills it.
- **Current view, in this order:**
  1. **Active workout card**, only while a workout is live on this device: big and highest contrast, with elapsed time, the remaining rest time while a rest timer runs (assumed reading of the brief's "timer"), a progress strip of the exercises with their statuses, the current exercise and Resume.
  2. **Auto-finish review note** when a workout was auto-finished: "Auto-finished: N exercises marked skipped – review" with Review (opens the log) and dismiss.
  3. **Today's planned workouts**: every session planned today across all active programs, including several sessions on one day, in the calendar's order.
  4. **One "next up" card** for the next planned workout after today.
  5. **A region for cards from other features** (assumed): it hosts the welcome card from `local-user-settings` now, and later cards that other changes place on Home (for example the weekly weigh-in card from `body-metrics`), in a fixed simple order. Nothing else is specified for this region.
- **Workout cards** (today's and next up) show the session name, day and date (and time of day if set), estimated duration, program and phase position, a **mini body map** with the session's target muscles (primary muscles strong, secondary and tertiary muscles light) with muscle chips, and Start. Start is hidden while a workout is active. The card opens the session preview, and a muscle chip opens that muscle group.
- **Recovery warnings beside Start**: a card that offers Start or Start early shows the same recovery warnings for starting now that the session preview shows. They only warn and never block Start, and none show when recovery checks are Off.
- **Missed sessions**: the shared missed-sessions prompt from `scheduling-calendar` sits on the next workout card (the first workout card in the Current view), with Push, Skip and Pick up the slack, never blocking anything. When no workout card exists, the prompt stands on its own in the same place.
- **Quick workout**: "Start empty workout" is a pinned primary action at the bottom of Home (thumb zone, assumed), hidden while a workout is active.
- **Empty states**: with no active program, Current says nothing is planned and offers a button to Plan > Programs, where a default program can be started (assumed target).
- **Body map component**: a front and back vector body with regions for the default muscle groups. The same component is reused by `progress-views` to show volume per muscle. Default muscle groups map to body regions; muscle groups that have no region (user-created ones) show as chips only (assumed).
- Home's interim content is replaced: the `app-shell` pattern demo and the `workout-logging` interim workout entry card are removed. The welcome card keeps working in its new place.
- **Three record fixes carried over from `records-summary`** (approved by the owner):
  - Sets under 10 m no longer count for the pace record, so a near-zero distance cannot show an absurd pace. The set itself and the longest-distance record are unaffected.
  - Least-assistance records say "assistance" once: "Least assistance 20 kg × 8", also when spoken.
  - The "Updating records" indication on the workout screen never moves or hides other content: where its text does not fit beside the gym, a thin progress line on the gym chip's edge takes its place.

### Non-goals

- The Progress view's content (highlights, goals, this week's volume body map, trends, body, fun comparisons, achievements). `progress-views` builds it.
- Recovery state on the body map (which muscles are still recovering). The Home body map shows the targets of a planned session only.
- The rest of the Home space that the owner parked: week strip, program progress, body reminder layout beyond hosting an existing card, sync status card, and any other new Home card. Only the region for existing cards is provided.
- The health notice (`play-readiness`), tips (`play-readiness`) and the weigh-in card content (`body-metrics`). Their changes add them to Home in the places they define.
- Home screen widgets, Wear OS and everything else on the brief's FUTURE list.
- Any change to how sessions are scheduled, started, logged or auto-finished. Home uses the rules of `scheduling-calendar` and `workout-logging` unchanged.
- Changing where notifications lead: the Missed sessions notification keeps opening Plan > Calendar as `timers-notifications` defines.
- Remembering the Current/Progress choice across fresh app launches, and syncing it.

## Capabilities

### New Capabilities
- `home-dashboard`: the Home screen's structure and the Current view: the Current/Progress toggle, swipe and remembered choice on every window width, the Progress view host, the active workout card, the auto-finish review note, today's workout cards and the next-up card with their content and Start, the start-time recovery warnings beside Start, the missed-sessions prompt on the next workout card, the pinned "Start empty workout" action, empty states, the region for cards from other features, the reusable body map with its muscle-to-region mapping, accessibility, offline and signed-out use, and Home's first-frame performance.

### Modified Capabilities
- `workout-logging`: the interim Home entry is removed, and the auto-finish review note shows on Home as `home-dashboard` defines.
- `ui-foundation`: the Home placeholder that demonstrated the shared patterns is removed.
- `app-navigation`: launch and the top-level destinations no longer describe placeholder content.
- `local-user`: the welcome card takes its position from `home-dashboard` instead of being Home's first item.
- `calendar`: Home now shows the shared missed-sessions prompt; its placement is owned by `home-dashboard`.
- `notifications`: the Missed sessions notification keeps opening Plan > Calendar now that Home shows the prompt too.
- `personal-records`: a shortest distance of 10 m for the pace record, "assistance" said once in least-assistance records, and an "Updating records" indication that takes no room from the workout screen.

## Impact

- **Code**: Android app only (`android/`). Replaces Home's content with the Current/Progress structure, adds the Current view cards, the body map component and its muscle-to-region mapping, and the Progress placeholder. Small changes to the record rules and texts. No backend or infrastructure code. No new stored data.
- **Dependencies on other changes**: requires `app-shell` (scaffold, pinned actions, motion, formatting, harness), `local-user-settings` (welcome card, device preferences), `exercise-master-data` (muscle groups with stable default identities, Primary/Secondary/Tertiary tags, opening a muscle group directly), `program-editor` (session content, estimated duration, phase structure, Programs tab), `recovery-validation` (the execution-time recovery check, used through scheduling), `scheduling-calendar` (today's sessions, next planned session, each session's phase and day position, pending missed sessions, the missed-sessions prompt, the shared schedule actions and start actions with their recovery warnings, session preview), `workout-logging` (live workout state, Start and Resume, quick workout start, auto-finish review state and marking it reviewed, exercise lookup by ids, the mini workout bar, log detail) and `timers-notifications` (the running rest timer). `progress-views` (next) fills the Progress view and reuses the body map. `body-metrics` and `play-readiness` (later) add their cards to Home.
- **Offline behaviour**: everything on Home works without network or sign-in. All content comes from data on the device.
- **Sync**: no new synced data. The Current/Progress choice stays on the device. Actions taken from Home (start, missed-session decisions, review dismissal) are the existing facts of their owning changes and sync as those changes define.
- **Performance**: affected. Home is the first screen after launch, so it must render its first frame without waiting for data and without spinners, and fill its cards from local data quickly without layout jumps. Several body maps are drawn on one screen and must not cost frames. The live elapsed time must not make the whole screen redraw. Targets are measured at the release performance gate (`play-readiness` D15).
- **Security**: no impact. No new data, permissions, network access or secrets. Home only shows data already on the device.
- **Cost**: no cost impact.
- **Owner hands-on checkpoint**: after this change is applied, the owner uses Home daily for a week on the S25 Ultra (and the Tab S9): starting today's sessions, resuming a live workout, resolving missed sessions from Home and starting empty workouts, and gives feedback before `progress-views` starts.

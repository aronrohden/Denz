# Proposal

## Why

After `program-editor` the user can build and start a program, but nothing yet says *when* each session happens. Start only makes a program active, the current phase is always the first phase, and a fixed-length program never completes. Real training does not follow a fixed grid either. People miss days, train a day early, take breaks, run more than one program and travel across time zones. A calendar of stored dates would go stale with every edit or missed day. Denz needs one scheduling model that turns a program's ordered sequence into dates, reacts to what the user actually did and decided, and never rewrites the past. Home (`home-current`), workout logging (`workout-logging`), recovery warnings (`recovery-validation`) and the program screen all depend on that answer, so it has to come before them.

## What Changes

- **Sequence-based scheduling.** Every active program is an ordered sequence of phases, phase repeats, days (training or rest), sessions and phase gaps. Dates are always *calculated* from the program's start date (anchor), the sequence, the user's performed sessions and the stored schedule decisions. Projected dates are never stored. Programs with a "repeat forever" phase project without end.
- **Start with a date.** Start (and Restart) on a program asks for a start date (today by default). If the first session is actually done on a different date, that date becomes the program's start date. To begin at a later phase, the user starts the program and then skips the phases before it.
- **Missed sessions stay put until resolved.** A session whose date has passed without being done or skipped is shown as missed and keeps its date. A non-blocking prompt offers three ways to resolve it:
  - **Push** (scope chosen by the user: this session or the whole day): move it one day later. Everything after it moves too.
  - **Skip**: drop the missed sessions and continue with the plan as scheduled.
  - **Pick up the slack**: after a longer break, continue from the first missed session today. Everything after it moves by the same amount.
  These follow the owner's definitions (Push = move forward, session or whole day; Skip = drop and continue as scheduled; Pick up the slack = re-anchor from today after longer breaks). How they are split between short and long misses is assumed and listed for owner confirmation: Push is offered for a missed session only when it is from yesterday, Skip on the prompt skips all pending missed sessions of the program, and older misses are resolved with Skip or Pick up the slack (assumed).
  This change provides the pending-missed state, the actions and the prompt component. Home's next-workout card shows the prompt once `home-current` exists. Until then the Calendar shows it.
- **Phase operations on the go**: end a phase early, skip a phase, and insert one more repeat of a phase. Phase gaps, pushes and phase operations move the start dates of later phases.
- **Acting on a future day**: start early, push or skip ahead. Starting the *next* session early simply makes it today's workout. Starting a session further ahead asks, without blocking, what happens to the sessions it jumps over: "Move skipped-over sessions after it" (preselected) or "Skip them". After a push, a pick-up or a start-ahead, and on the session preview before Start or Start early, possible recovery problems are shown as warnings from `recovery-validation`. They never block.
- **Several active programs** run side by side, each with its own sequence, start date and decisions. A day can hold several sessions, with optional times of day.
- **Current phase and completion.** The current phase of an active program comes from the schedule (replacing the "first phase" rule from `program-editor`). A program without a forever phase becomes completed when all its sessions are resolved.
- **Dates and time zones.** Days and weeks follow the phone's current time zone and the region's first day of week. Daylight-saving changes never move a session to another day, and travelling never changes the date of a past workout.
- **Plan > Calendar tab**, now the first tab Plan opens on (assumed):
  - a month view and a list (agenda) view with a toggle;
  - one row per active program;
  - status per session, always shown with an icon as well as a colour: done, missed, skipped, today, planned and rest;
  - tapping a past session opens its workout log, tapping today's session opens a preview with Start, and tapping a future session opens a preview with start early, push and skip.
- **Sync.** Start dates and schedule decisions are facts and sync with the account. Projected dates, statuses, the current phase and pending-missed state are derived on each device.
- **Schedule outputs for other features.** Each planned session is available with its program, date, time of day, status and position (phase name, phase number and count, day number and count in the phase), for Home's cards (`home-current`), reminders (`timers-notifications`) and the calendar. Upcoming projected sessions are also provided to `recovery-validation` for its checks between active programs, filling the projected-sessions slot it leaves empty.
- **Defined hand-over to `workout-logging`.** This change defines what scheduling reads from workout logging: that a planned session occurrence was started, completed or auto-finished at a given instant. Performed sessions then drive the sequence. The Start action itself appears once workout logging exists (assumed).

### Non-goals

- Reminders and notifications of any kind (`timers-notifications`).
- Logging a workout, the workout screen, the log detail screen and editing actuals (`workout-logging`). The calendar only opens the log detail.
- The Home dashboard layout and its workout cards (`home-current`). This change provides the actions and the prompt component that Home places on its next-workout card.
- The recovery rules themselves and the Off/Warn/Refuse setting (`recovery-validation`). This change only shows the warnings it returns.
- AI or automatic rescheduling, a schedule generator and any onboarding wizard (FUTURE).
- Moving a single session to an arbitrary date by dragging, reordering the plan from the calendar, or editing plan content from the calendar. The plan is edited in Programs.
- Changing the start date after Start, other than through the first actual session (assumed).
- A home screen widget, Wear OS, Health Connect or calendar export (FUTURE).

## Capabilities

### New Capabilities
- `scheduling`: the sequence-based schedule of active programs: start date and Restart, projection of dates from anchor, sequence, performed sessions and decisions, infinite repeats, missed-session state and its resolution (push with scope, skip, pick up the slack), phase operations (end early, skip, insert repeat, gaps), start early and start-ahead, several active programs and several timed sessions per day, current phase and completion, time zone and daylight-saving rules, the hand-over contract with workout logging, schedule outputs for Home, reminders and recovery checks (sessions with positions, projected upcoming sessions), recovery warnings after schedule actions, sync of decisions and anchors, offline and signed-out use, and recalculation that never makes the UI stutter.
- `calendar`: the Plan > Calendar tab and Plan's default tab: month and list views, rows per active program, session statuses with icon and colour, week layout by region, tapping past, today and future sessions, the session preview, the missed-sessions prompt component that Home reuses, accessibility and smooth rendering.

### Modified Capabilities
- None. Behaviour that refines `programs` (Start date, current phase, completion), `plan-editor` (current phase opening, phase actions) and `exercise-library` (Plan's default tab) belongs to unarchived changes. It is specified in `scheduling` and `calendar` and refers to those capabilities by name.

## Impact

- **Code**: Android app only (`android/`). Adds a pure scheduling engine shared by the calendar, Home, the program screen and workout logging, two new synced data types (program runs with their start date, and schedule decisions) with a tested database migration, the Calendar tab, the session preview and the missed-sessions prompt. It extends `program-editor`'s Start and Restart actions, its current-phase rule, the phase actions on the program screen and program deletion. No backend code beyond the sync contract entries for the two new types, and no infrastructure.
- **Dependencies on other changes**: requires `app-shell` (shared UI patterns, regional date and first-day-of-week helpers, test harness), `local-user-settings` (sync-ready entity convention, database, device preferences), `sync` (type registration), `exercise-master-data` (Plan tab host with the Calendar placeholder) and `program-editor` (plan model, lifecycle, Start/Restart). It uses `recovery-validation`'s execution-time check for warnings and provides the projected sessions that `recovery-validation` uses between programs. `workout-logging` must supply performed sessions through the contract defined here and provide the Start action and log detail. `home-current` hosts the prompt and reads today's and the next sessions with their phase and day positions, using the shared schedule actions and start rules from this change. `timers-notifications` reads planned sessions for reminders.
- **Offline behaviour**: everything works offline and signed out. Start, all schedule decisions and the calendar are local-first and immediate.
- **Sync**: two new synced types (runs and decisions). They are facts, merged per field with delete winning like all other data. Two devices that decide on the same session converge on the same result. Nothing derived (dates, statuses, current phase, missed state) syncs.
- **Performance**: recalculation runs off the main thread, is memoised and never makes the calendar, Home or a running workout stutter. Targets for projecting a year ahead and for month-view rendering are set in the design and measured by tests and benchmarks.
- **Security**: no new permissions, secrets, endpoints or personal data beyond training dates. Synced decisions use `sync`'s authenticated channel unchanged.
- **Cost**: no Azure or paid-service cost. Decisions add a few small Table Storage entities per week within the approved dev estimate.
- **Owner hands-on checkpoint**: none required by the brief. The PR shows calendar screenshots (phone and tablet, light and dark) and a recorded journey of missing a day and resolving it.

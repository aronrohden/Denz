# calendar Specification

## Purpose

Shows the schedule of all active programs as a calendar in Plan > Calendar, in a month view and a list view, with clear session statuses and direct ways to look back at performed workouts, preview and start today's session, and act on missed and future sessions.

## Requirements

### Requirement: Plan opens on the Calendar tab
Plan SHALL show its sub-tabs in the order Calendar, Programs, Exercises, Gyms, and SHALL first open on Calendar (assumed). The tab the user last chose SHALL be kept while the app runs, as before.

#### Scenario: First visit to Plan
- **GIVEN** the user has not opened Plan since the app started
- **WHEN** the user opens Plan
- **THEN** the Calendar tab is selected and shows the calendar instead of a placeholder

#### Scenario: Last tab kept
- **GIVEN** the user selected the Programs tab
- **WHEN** the user goes to Home and back to Plan
- **THEN** the Programs tab is still selected

### Requirement: Calendar offers a month view and a list view
The Calendar tab SHALL offer a Month view and a List view with a toggle that stays reachable while scrolling. The choice SHALL be remembered on the device across restarts (assumed). The calendar SHALL open on the period that contains today.

#### Scenario: Switch to list
- **GIVEN** the Calendar tab shows the month view
- **WHEN** the user selects List
- **THEN** the list view is shown, starting at today

#### Scenario: Choice remembered
- **GIVEN** the user selected List
- **WHEN** the app is restarted and the user opens the Calendar tab
- **THEN** the list view is shown

### Requirement: The month view follows the region's week
The month view SHALL show one month as a grid of weeks, with the first column on the region's first day of week, weekday names and dates in the region's format, and today marked. The user SHALL move to the previous and next month with buttons and by swiping sideways, and SHALL return to today with one action.

#### Scenario: Danish week
- **GIVEN** the region is da-DK
- **WHEN** the month view is shown
- **THEN** the first column is Monday

#### Scenario: US week
- **GIVEN** the region is en-US
- **WHEN** the month view is shown
- **THEN** the first column is Sunday

#### Scenario: Back to today
- **GIVEN** the user moved three months ahead
- **WHEN** the user taps Today
- **THEN** the month containing today is shown with today marked

### Requirement: Each active program has its own row
Each day of the calendar SHALL show one row per active program, in a fixed order of the programs (assumed: by start date, then name). Performed workouts that belong to no active program SHALL be shown in one "Other" row (assumed). When the rows do not fit a day cell, the cell SHALL show the rows that fit and "+N".

#### Scenario: Two active programs
- **GIVEN** "Strength" and "Running" are active and both plan a session on Monday
- **WHEN** the month view shows that Monday
- **THEN** the day cell shows a row for "Strength" and a row for "Running"

#### Scenario: Workout of a completed program
- **GIVEN** "Base plan" was completed and a session of it was performed on 4 January 2027
- **WHEN** the calendar shows 4 January 2027
- **THEN** that session is shown as done in the "Other" row

#### Scenario: Too many rows
- **GIVEN** five programs are active and the phone's day cell fits three rows
- **WHEN** the month view is shown
- **THEN** each cell shows three rows and "+2"

### Requirement: Session statuses are shown with icon and colour
Each session SHALL show one status: done, missed, skipped, today, planned, or rest for rest and gap days. Each status SHALL have its own icon and colour, a name shown on long-press, and a spoken description. Status SHALL never be shown by colour alone.

#### Scenario: Statuses distinguishable without colour
- **GIVEN** a week with a done, a missed, a skipped, a rest, today's and a planned session
- **WHEN** the calendar is shown in greyscale
- **THEN** each status can be told apart by its icon

#### Scenario: Long-press names a status
- **GIVEN** a missed session in the month view
- **WHEN** the user long-presses its status icon
- **THEN** a tooltip shows "Missed"

### Requirement: The list view shows the schedule as an agenda
The list view SHALL list days in date order with their date and weekday. Each session SHALL show its program, session name, time of day if set, phase position (phase name and day position in the phase, as provided by scheduling) and status. Runs of rest days SHALL be shown as one compact row. Sessions SHALL be ordered with timed sessions first by time, then untimed sessions in program and plan order (assumed). Scrolling SHALL load earlier history and later dates without a blocking spinner.

#### Scenario: Agenda row content
- **GIVEN** "Run" of "Running" is planned tomorrow at 07:00 as day 3 of 7 in "Base"
- **WHEN** the list view is shown
- **THEN** tomorrow's entry shows "Running", "Run", the time 07:00, "Base · Day 3 of 7" and the planned status

#### Scenario: Rest days grouped
- **GIVEN** Wednesday to Friday are rest days for every active program
- **WHEN** the list view is shown
- **THEN** one compact rest row covers Wednesday to Friday

#### Scenario: Scroll far ahead
- **GIVEN** "Running" repeats forever
- **WHEN** the user scrolls the list view more than a year ahead
- **THEN** later dates keep appearing without a blocking spinner

### Requirement: Tapping a past session opens its workout
Tapping a done session SHALL open its workout log, where the user can view and edit what was done (assumed: the log detail screen belongs to workout logging). Tapping a missed session SHALL show its resolution actions. Tapping a skipped session or a past rest day SHALL show its status and date only.

#### Scenario: Done session
- **GIVEN** "Push" was done on 4 January 2027
- **WHEN** the user taps it in the calendar
- **THEN** the workout log of that session opens

#### Scenario: Missed session
- **GIVEN** "Pull" is missed
- **WHEN** the user taps it in the calendar
- **THEN** its missed actions are shown: Push when allowed, Skip and Pick up the slack

### Requirement: Tapping today's session opens its preview with Start
Tapping a session planned today SHALL open the session preview with Start as the primary pinned action. Start SHALL be shown once workout logging exists (assumed). When a workout is already in progress, Start SHALL be hidden.

#### Scenario: Today's session
- **GIVEN** "Push" is planned today
- **WHEN** the user taps it
- **THEN** the preview of "Push" opens with Start pinned at the bottom

#### Scenario: Workout in progress
- **GIVEN** a workout is in progress
- **WHEN** the user opens the preview of today's "Pull"
- **THEN** Start is not shown

### Requirement: Tapping a future session opens its preview with early-start, push and skip
Tapping a future session SHALL open its preview with Start early, Push and Skip. Start early follows the scheduling rules for the next session and for starting further ahead. Push and Skip follow the scheduling rules for scope.

#### Scenario: Future session actions
- **GIVEN** "Legs" is planned on Saturday and today is Wednesday
- **WHEN** the user taps "Legs"
- **THEN** its preview offers Start early, Push and Skip

#### Scenario: Push from the preview
- **GIVEN** the preview of "Legs" on Saturday is open
- **WHEN** the user taps Push
- **THEN** "Legs" is planned on Sunday and the preview shows Sunday
- **AND** an undo snackbar is shown

### Requirement: The session preview shows the planned session read-only
The session preview SHALL show the session name, program, phase position, date, time of day if set, estimated duration and one summary line per exercise block, and SHALL NOT allow editing. It SHALL offer opening the session in the program editor (assumed). It SHALL show the session's current plan.

#### Scenario: Preview content
- **GIVEN** "Push" holds Barbell Chest Press 3 × 8 @ 60 kg and Barbell Overhead Press 3 × 10 @ 30 kg
- **WHEN** the preview of "Push" is shown
- **THEN** it shows "Barbell Chest Press 3 × 8 @ 60 kg" and "Barbell Overhead Press 3 × 10 @ 30 kg" with the estimated duration

#### Scenario: Plan edited after opening
- **GIVEN** the preview of tomorrow's "Push" is open
- **WHEN** the plan of "Push" is changed on another device and syncs
- **THEN** the preview shows the changed plan

### Requirement: A day with several sessions lists them all
Tapping a day cell in the month view SHALL open a sheet that lists that day's sessions of all programs with their status and time. Tapping a session in the sheet SHALL act as tapping that session. Push and Skip on a day with two or more sessions of one program SHALL offer the scope choice.

#### Scenario: Morning and evening sessions
- **GIVEN** Monday holds "Run" at 07:00 and "Lift" at 18:30
- **WHEN** the user taps Monday in the month view
- **THEN** a sheet lists "Run 07:00" and "Lift 18:30" with their statuses

### Requirement: The missed-sessions prompt resolves missed sessions without blocking
A prompt component SHALL show, per program with pending missed sessions, how many sessions were missed and offer Push (when allowed, with scope), Skip and Pick up the slack. It SHALL never block other actions. The Calendar tab SHALL show it above the calendar, and Home SHALL be able to show the same prompt on its next-workout card (assumed placement owned by `home-current`).

#### Scenario: Prompt shown on the calendar
- **GIVEN** "Strength" has two pending missed sessions
- **WHEN** the Calendar tab is shown
- **THEN** a prompt above the calendar says two "Strength" sessions were missed and offers Skip and Pick up the slack

#### Scenario: Prompt disappears when resolved
- **GIVEN** the prompt is shown for "Strength"
- **WHEN** the user chooses Skip
- **THEN** the prompt for "Strength" is gone and an undo snackbar is shown

#### Scenario: Prompt does not block
- **GIVEN** the prompt is shown
- **WHEN** the user taps a future session instead
- **THEN** its preview opens and the prompt stays until resolved

### Requirement: The calendar shows a helpful empty state
When no program is active and no workout was performed, the Calendar tab SHALL say that there is nothing scheduled yet and offer to go to Programs.

#### Scenario: No active program
- **GIVEN** the user has only draft programs
- **WHEN** the Calendar tab is shown
- **THEN** it says nothing is scheduled yet and offers a button that opens the Programs tab

### Requirement: The calendar adapts to tablets
On windows at least 600 dp wide, the month view SHALL show session names in the day cells where they fit, and the list view SHALL keep a readable content width (assumed).

#### Scenario: Tablet month view
- **GIVEN** the app runs on a tablet
- **WHEN** the month view is shown
- **THEN** day cells show the session names of each program row

### Requirement: The calendar is accessible
Every day cell SHALL be announced with its date, weekday, whether it is today, and the program, session and status of each row. Month navigation, the view toggle and every action SHALL have labels and touch targets of at least 48 dp. The calendar SHALL stay usable at 200% font scale.

#### Scenario: TalkBack on a day cell
- **GIVEN** Monday 4 January 2027 holds "Push" of "Strength", done
- **WHEN** TalkBack focuses that cell
- **THEN** it announces "Monday 4 January 2027, Strength, Push, done"

#### Scenario: Large font
- **GIVEN** the font scale is 200%
- **WHEN** the month view is shown on a phone
- **THEN** every day can still be opened and each row shows its status icon, with "+N" where rows do not fit

### Requirement: The calendar works offline and signed out
The calendar, previews, prompts and every action on them SHALL work without network and without sign-in and SHALL show stored data at once, with no blocking spinner.

#### Scenario: Offline calendar
- **GIVEN** the phone has no network and the user is signed out
- **WHEN** the user opens the Calendar tab and pushes a session
- **THEN** the calendar shows at once and the pushed date is shown at once, without a spinner

### Requirement: The calendar renders without jank
The Calendar tab SHALL show its first content within 300 ms of being opened, without a blank frame. Swiping between months and scrolling the list view SHALL keep at least 95% of frames within the frame deadline and the 99th percentile frame time at most 50 ms on the reference device (assumed). No calculation of dates SHALL run on the main thread.

#### Scenario: Swipe through a year
- **GIVEN** three active programs, one of them repeating forever
- **WHEN** the user swipes through twelve months
- **THEN** each month shows its sessions without a blocking spinner

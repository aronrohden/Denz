# scheduling Specification

## Purpose

Turns each active program's ordered sequence of phases, days and sessions into dates, calculated from its start date, what the user actually performed and the schedule decisions they made. Missed sessions, pushes, skips, phase changes and early starts are handled without ever rewriting the past.

## Requirements

### Requirement: Session dates are calculated, never stored
The date of every planned session SHALL be calculated from the program's start date, its ordered sequence, the sessions the user performed and the stored schedule decisions. Projected dates SHALL NOT be stored. Any change to one of these inputs SHALL be reflected in the dates shown everywhere.

#### Scenario: Dates follow the start date
- **GIVEN** "Strength" has one phase "Base" with Day 1 "Push", Day 2 rest and Day 3 "Pull"
- **WHEN** the user starts "Strength" on Monday 4 January 2027
- **THEN** "Push" is planned on Monday 4 January, Tuesday 5 January is a rest day and "Pull" is planned on Wednesday 6 January

#### Scenario: Plan edit moves later dates
- **GIVEN** "Strength" is active and Day 3 "Pull" is planned on Wednesday 6 January
- **WHEN** the user adds a rest day between Day 2 and Day 3 in the program editor
- **THEN** "Pull" is planned on Thursday 7 January
- **AND** no date was stored for "Pull" at any point

### Requirement: The sequence walks phases, repeats, days and gaps in order
Each day of a phase SHALL take one calendar day, whether it is a training day or a rest day. All sessions of a day SHALL share its date. A phase that repeats N times SHALL run its days N times in a row. A phase gap SHALL take its number of rest days after the phase, before the next phase starts.

#### Scenario: Repeat and gap
- **GIVEN** "Base" has 3 days and repeats 2 times, has a gap of 2 days after it, and "Peak" follows
- **WHEN** the program starts on Monday 4 January 2027
- **THEN** "Base" runs from 4 to 9 January, 10 and 11 January are gap days, and "Peak" starts on Tuesday 12 January

#### Scenario: Rest days take a day
- **GIVEN** a phase whose Day 2 is a rest day
- **WHEN** the schedule is shown
- **THEN** Day 2 has its own date and is shown as rest
- **AND** Day 3 is on the day after Day 2

### Requirement: Forever phases are scheduled without end
A phase that repeats forever SHALL keep producing planned sessions for as long as the user looks ahead, until the user ends it. Any range of future dates SHALL be available, at least one year ahead of today.

#### Scenario: One year ahead
- **GIVEN** "Running" has one 7-day phase that repeats forever and started today
- **WHEN** the user looks at the date one year from today
- **THEN** that date shows the day of the "Running" week that falls on it

#### Scenario: Forever program has no last date
- **GIVEN** the last phase of "Running" repeats forever
- **WHEN** the user looks for the program's end date
- **THEN** no end date is shown

### Requirement: Start asks for a start date
Start on a draft program SHALL ask for a start date in a non-blocking sheet, with Today preselected, Tomorrow, and a date picker for later dates. Dates before today SHALL NOT be offered (assumed). Choosing a date SHALL make the program active with that start date. Closing the sheet SHALL leave the program unchanged.

#### Scenario: Start today
- **GIVEN** the draft "Strength"
- **WHEN** the user taps Start and confirms Today
- **THEN** "Strength" is active and its Day 1 is planned today

#### Scenario: Start next Monday
- **GIVEN** today is Wednesday 30 December 2026
- **WHEN** the user starts "Strength" and picks Monday 4 January 2027
- **THEN** "Strength" is active and its Day 1 is planned on Monday 4 January
- **AND** no session of "Strength" is shown before that date

#### Scenario: Start sheet dismissed
- **GIVEN** the start sheet for the draft "Strength" is open
- **WHEN** the user closes it with back
- **THEN** "Strength" is still a draft

#### Scenario: Past dates not offered
- **GIVEN** the start sheet is open
- **WHEN** the user opens the date picker
- **THEN** dates before today cannot be chosen

#### Scenario: Default program started from the catalogue
- **GIVEN** the catalogue shows the demo program
- **WHEN** the user taps Start and confirms Today
- **THEN** a copy of the demo program is created and active with today as its start date

### Requirement: Restart begins a new run
Restart on a completed program SHALL ask for a start date like Start and SHALL begin a new run from the first phase. Sessions performed and decisions made in earlier runs SHALL stay in the history unchanged and SHALL NOT affect the new run.

#### Scenario: Restart keeps the earlier run
- **GIVEN** "Strength" was completed after a run in which "Push" was done on 4 January 2027
- **WHEN** the user restarts "Strength" with today as the start date
- **THEN** Day 1 of "Strength" is planned today
- **AND** the calendar still shows "Push" done on 4 January 2027

### Requirement: The first performed session sets the start date
When the first session of a run is performed on a date different from the chosen start date, that date SHALL become the run's start date and the rest of the run SHALL follow from it. Before the first session of a run is performed, no session SHALL be shown as missed: if the start date passes unused, the run SHALL begin today instead (assumed).

#### Scenario: First session done a day late
- **GIVEN** "Strength" was started for Monday 4 January 2027 and nothing was performed that day
- **WHEN** the user performs "Push" on Tuesday 5 January
- **THEN** the start date of "Strength" is 5 January
- **AND** "Pull" is planned on Thursday 7 January

#### Scenario: Start date passes unused
- **GIVEN** "Strength" was started for Monday 4 January 2027 and nothing has been performed
- **WHEN** the user opens the calendar on Wednesday 6 January
- **THEN** "Push" is planned on 6 January
- **AND** no session of "Strength" is shown as missed

#### Scenario: First session done early
- **GIVEN** "Strength" was started for Monday 4 January 2027
- **WHEN** the user performs "Push" on Saturday 2 January
- **THEN** the start date of "Strength" is 2 January
- **AND** "Pull" is planned on Monday 4 January

### Requirement: A program can begin at a later phase
To begin at a later phase, the user SHALL start the program and then skip the phases before it. The first phase that is not skipped SHALL start on the run's start date.

#### Scenario: Begin at Peak
- **GIVEN** "Strength" has phases "Base" and "Peak" and was started today
- **WHEN** the user skips "Base" before performing any session
- **THEN** Day 1 of "Peak" is planned today
- **AND** "Peak" is the current phase

### Requirement: Missed sessions stay put until resolved
A session whose date is before today and that was neither performed nor skipped SHALL be shown as missed on its own date. It SHALL stay missed until the user resolves it with Push, Skip or Pick up the slack, even when later sessions are performed. Later sessions SHALL keep their dates while missed sessions are pending. The pending missed sessions of each program SHALL be available to Home and the calendar.

#### Scenario: Missed session stays on its date
- **GIVEN** "Push" was planned on Monday 4 January 2027 after the run's first session and was not performed
- **WHEN** the user opens the calendar on Tuesday 5 January
- **THEN** "Push" is shown as missed on 4 January
- **AND** the sessions after it keep their dates

#### Scenario: Performing a later session does not resolve it
- **GIVEN** "Push" on 4 January is missed
- **WHEN** the user performs "Pull" as planned on 6 January
- **THEN** "Push" is still shown as missed and still pending

#### Scenario: Pending missed state per program
- **GIVEN** "Strength" has two missed sessions and "Running" has none
- **WHEN** Home asks for pending missed sessions
- **THEN** "Strength" reports two pending missed sessions, earliest first
- **AND** "Running" reports none

### Requirement: Push moves a session one day later
Push SHALL move the chosen session one day later, and every later day of the program's sequence SHALL move one day later with it. When the day holds two or more sessions, the user SHALL choose the scope: this session (the day's other sessions keep their date) or the whole day. Push SHALL be offered for today's and future sessions, and for missed sessions only when they are from yesterday (assumed split for owner confirmation: older misses are resolved with Skip or Pick up the slack).

#### Scenario: Push today's session
- **GIVEN** "Push" is planned today, Tuesday 5 January 2027, and "Pull" on Thursday 7 January
- **WHEN** the user pushes "Push"
- **THEN** "Push" is planned on Wednesday 6 January and "Pull" on Friday 8 January

#### Scenario: Push only one session of the day
- **GIVEN** today holds "Run" and "Lift" and tomorrow holds "Swim"
- **WHEN** the user pushes "Run" with the scope "This session"
- **THEN** "Lift" stays today, "Run" is planned tomorrow and "Swim" the day after tomorrow

#### Scenario: Push the whole day
- **GIVEN** today holds "Run" and "Lift" and tomorrow holds "Swim"
- **WHEN** the user pushes with the scope "Whole day"
- **THEN** "Run" and "Lift" are planned tomorrow and "Swim" the day after tomorrow

#### Scenario: No scope choice for a single session
- **GIVEN** today holds only "Push"
- **WHEN** the user pushes it
- **THEN** no scope is asked for and the day moves one day later

#### Scenario: Push yesterday's missed session
- **GIVEN** "Push" was missed yesterday
- **WHEN** the user pushes it
- **THEN** "Push" is planned today and no longer missed
- **AND** every later day of the program moves one day later

#### Scenario: Push not offered for older misses
- **GIVEN** the earliest pending missed session of "Strength" is from three days ago
- **WHEN** the missed-sessions prompt is shown
- **THEN** it offers Skip and Pick up the slack
- **BUT** it does not offer Push

#### Scenario: Push past the end of a phase
- **GIVEN** "Push" is the last session of "Base" and "Peak" starts on Monday 11 January 2027
- **WHEN** the user pushes "Push"
- **THEN** "Peak" starts on Tuesday 12 January

### Requirement: Skip drops sessions and keeps the rest of the schedule
Skip SHALL mark sessions as skipped without moving any other session. On a missed-sessions prompt, Skip SHALL skip all pending missed sessions of that program (assumed split for owner confirmation). On a today or future session, Skip SHALL skip that session, or the whole day when the user chooses that scope.

#### Scenario: Skip missed sessions
- **GIVEN** "Push" on Monday and "Pull" on Wednesday are missed and "Legs" is planned today, Friday
- **WHEN** the user chooses Skip on the prompt
- **THEN** "Push" and "Pull" are shown as skipped on their dates
- **AND** "Legs" stays planned today

#### Scenario: Skip ahead
- **GIVEN** "Pull" is planned on Thursday and "Legs" on Saturday
- **WHEN** the user skips "Pull" from the calendar
- **THEN** "Pull" is shown as skipped on Thursday
- **AND** "Legs" stays on Saturday

#### Scenario: Skip a pushed session
- **GIVEN** the user pushed "Upper" from Thursday 31 December 2026 to Friday 1 January 2027, and "Lower" is now planned on Saturday 2 January
- **WHEN** the user skips "Upper"
- **THEN** "Upper" is shown as skipped on 1 January
- **AND** "Lower" stays on 2 January

### Requirement: Pick up the slack continues from the first missed session today
Pick up the slack SHALL place the earliest pending missed session of the program on today, keep every later session in its planned order and spacing, and move all of them by the same number of days. No session SHALL be dropped. All pending missed sessions of that program SHALL be resolved by it.

#### Scenario: Back after a break
- **GIVEN** today is Friday 15 January 2027, the earliest missed session of "Strength" is "Push" on Monday 11 January, followed by a rest day and "Pull"
- **WHEN** the user chooses Pick up the slack
- **THEN** "Push" is planned today, 16 January is a rest day and "Pull" is planned on 17 January
- **AND** "Strength" has no pending missed sessions

#### Scenario: Later phases move as well
- **GIVEN** "Peak" was planned to start on 25 January 2027
- **WHEN** the user picks up the slack from a session missed 4 days ago
- **THEN** "Peak" starts on 29 January

### Requirement: A phase can be ended early
An active program's current phase SHALL offer "End phase". Ending it SHALL drop the phase's remaining sessions, including remaining repeats and its pending missed sessions, without marking them as skipped. Its gap SHALL still apply. The next phase SHALL start on the date the first dropped day had, but never before today. Ending the last phase SHALL complete the program.

#### Scenario: End Base early
- **GIVEN** "Base" repeats 4 times and the user is in its second repeat, "Base" has no gap, and today's session is not performed
- **WHEN** the user ends "Base"
- **THEN** Day 1 of "Peak" is planned today
- **AND** the remaining "Base" sessions are no longer shown

#### Scenario: End phase keeps its gap
- **GIVEN** "Base" has a 7-day gap after it
- **WHEN** the user ends "Base" today
- **THEN** the 7 gap days start today and "Peak" starts after them

#### Scenario: End a forever phase
- **GIVEN** "Running" has one phase that repeats forever
- **WHEN** the user ends that phase
- **THEN** "Running" is completed and no later sessions are planned

#### Scenario: Ended phase stays ended when its day is deleted
- **GIVEN** "Base" has the days "Push", "Pull" and "Legs" and repeats 4 times, "Peak" follows without a gap, and the user performed "Push" in the second repeat and then ended "Base" before "Pull"
- **WHEN** the user deletes the "Pull" day from "Base"
- **THEN** "Base" stays ended and "Push" in the second repeat is still shown as done
- **AND** no later "Base" session is planned and "Peak" keeps its dates

### Requirement: A phase can be skipped
Each phase of an active program that has not started yet, and the current phase before any of its sessions is performed, SHALL offer "Skip phase". Skipping it SHALL drop all its sessions and its gap, and the next phase SHALL start on the date the skipped phase would have started, but never before today.

#### Scenario: Skip a future phase
- **GIVEN** "Strength" has phases "Base", "Build" and "Peak", and "Build" would start on 1 February 2027
- **WHEN** the user skips "Build"
- **THEN** "Peak" starts on 1 February 2027

#### Scenario: Skip phase not offered after sessions were done
- **GIVEN** the user performed a session of the current phase "Base"
- **WHEN** the user opens the actions of "Base"
- **THEN** "End phase" is offered
- **BUT** "Skip phase" is not offered

### Requirement: A phase can be repeated once more
The current phase and each later phase of an active program SHALL offer "Repeat once more". It SHALL add one more run of that phase's days right after its last planned repeat, before its gap. Later phases SHALL move later by the phase's length. It SHALL NOT be offered on a phase that repeats forever.

#### Scenario: Extra repeat of Base
- **GIVEN** "Base" has 7 days, repeats 2 times and "Peak" would start on 18 January 2027
- **WHEN** the user chooses Repeat once more on "Base"
- **THEN** "Base" runs a third time and "Peak" starts on 25 January 2027
- **AND** the program's plan in the editor still says "Repeat 2 times"

#### Scenario: Not offered on a forever phase
- **GIVEN** the last phase of "Running" repeats forever
- **WHEN** the user opens its actions
- **THEN** "Repeat once more" is not offered

### Requirement: Starting the next session early makes it today's workout
The next planned session is the program's first session dated today or later that is neither performed nor skipped. When the user starts it before its planned date, it SHALL become today's session, and the rest of the program SHALL follow from today in its planned order and spacing.

#### Scenario: Train a day early
- **GIVEN** the next session of "Strength" is "Pull" on Thursday, followed by a rest day and "Legs" on Saturday, and today is Wednesday
- **WHEN** the user starts "Pull" today
- **THEN** "Pull" is shown on Wednesday
- **AND** "Legs" is planned on Friday

### Requirement: Starting a session further ahead asks about the sessions in between
When the user starts a session that comes after the next planned session of the same program, a non-blocking sheet SHALL ask what happens to them: "Move skipped-over sessions after it" (preselected) or "Skip them" (proposed default). The started session SHALL be today's, and the rest of the program SHALL follow from today. Closing the sheet SHALL start nothing.

#### Scenario: Move skipped-over sessions after it
- **GIVEN** the next sessions of "Strength" are "Pull" on Thursday and "Legs" on Saturday, and today is Wednesday
- **WHEN** the user starts "Legs" today and keeps "Move skipped-over sessions after it"
- **THEN** "Legs" is today's session
- **AND** "Pull" is planned after "Legs" in its planned spacing, and the sessions after it follow

#### Scenario: Skip them
- **GIVEN** the same schedule
- **WHEN** the user starts "Legs" today and chooses "Skip them"
- **THEN** "Pull" is shown as skipped
- **AND** the session after "Legs" follows from today in its planned spacing

#### Scenario: Sheet dismissed
- **GIVEN** the sheet is shown after tapping Start on "Legs"
- **WHEN** the user closes it with back
- **THEN** no workout is started and no date changes

#### Scenario: Missed sessions are not in between
- **GIVEN** "Push" is missed and "Pull" is planned today
- **WHEN** the user starts "Pull"
- **THEN** no sheet is shown and "Push" stays missed

### Requirement: Schedule decisions can be undone
Push, Skip, Pick up the slack, End phase, Skip phase, Repeat once more and the choice in the start-ahead sheet SHALL each show an undo snackbar. Undo SHALL restore the schedule exactly as it was before the decision. No confirmation dialog SHALL be shown.

#### Scenario: Undo a pick-up
- **GIVEN** the user chose Pick up the slack
- **WHEN** the user taps Undo on the snackbar
- **THEN** the missed sessions are pending again on their original dates
- **AND** every later session is back on its earlier date

#### Scenario: Newer decision replaces the undo
- **GIVEN** an undo snackbar is shown for a push
- **WHEN** the user skips another session
- **THEN** the snackbar offers undo for the skip
- **AND** the push stays

### Requirement: Several active programs keep their own schedules
Each active program SHALL have its own start date, sequence and decisions. A decision on one program SHALL NOT move sessions of another program.

#### Scenario: Push in one program only
- **GIVEN** "Strength" and "Running" both plan a session today
- **WHEN** the user pushes today's "Strength" session
- **THEN** "Strength" moves one day later
- **AND** "Running" keeps today's session and its later dates

### Requirement: Several sessions on one day keep their order and times
Sessions of a day SHALL be scheduled on the same date in their plan order. A session with a time of day SHALL be planned at that local wall-clock time. A session without a time SHALL have a date only.

#### Scenario: Morning and evening
- **GIVEN** Day 1 holds "Run" at 07:00 and "Lift" at 18:30
- **WHEN** Day 1 is planned on 4 January 2027
- **THEN** "Run" is planned on 4 January at 07:00 and "Lift" on 4 January at 18:30

#### Scenario: Pushed session keeps its time
- **GIVEN** "Run" at 07:00 is planned today
- **WHEN** the user pushes "Run"
- **THEN** "Run" is planned tomorrow at 07:00

### Requirement: The current phase comes from the schedule
The current phase of an active program SHALL be the phase of its next unresolved session, or of the earliest pending missed session when there is one. Before any session of a run is performed, it SHALL be the first phase that was not skipped. During a gap, the current phase SHALL be the phase the gap follows (assumed). The program screen SHALL use it to open the current phase and mark it on the timeline.

#### Scenario: Second phase reached
- **GIVEN** every "Base" session was performed or skipped and the next session belongs to "Peak"
- **WHEN** the user opens "Strength"
- **THEN** "Peak" is the current phase and opens by itself

#### Scenario: Current phase during a gap
- **GIVEN** "Base" is finished and today is a gap day before "Peak"
- **WHEN** the user opens "Strength"
- **THEN** "Base" is shown as the current phase

### Requirement: A fixed-length program completes when all its sessions are resolved
An active program without a forever phase SHALL become completed once every session of its current run was performed or skipped, or was dropped by a phase operation. Trailing rest days and gaps SHALL NOT delay completion. Pending missed sessions SHALL prevent completion. Undoing the decision that completed it SHALL make it active again.

#### Scenario: Last session performed
- **GIVEN** "Strength" has no forever phase and its only unresolved session is "Legs" today
- **WHEN** the user performs "Legs"
- **THEN** "Strength" is completed and listed under Completed

#### Scenario: Missed session blocks completion
- **GIVEN** the last session of "Strength" was performed but "Pull" before it is still missed
- **WHEN** the calendar is shown
- **THEN** "Strength" stays active with "Pull" pending

#### Scenario: Day added to the past does not block completion
- **GIVEN** "Strength" has one phase that runs once, its only unresolved session is "Legs" today, and the user has added a day with "Arms" between two days the run has already passed
- **WHEN** the user performs "Legs"
- **THEN** "Strength" is completed and "Arms" is not shown as missed

#### Scenario: Undo the completing skip
- **GIVEN** skipping the last session completed "Strength"
- **WHEN** the user taps Undo
- **THEN** "Strength" is active again and the session is planned again

### Requirement: Plan edits change the future and never the past
Edits to an active program SHALL change the dates of sessions that are not yet performed. Performed sessions SHALL keep their actual dates, and skipped sessions their dates. A day added in a place the run has already passed SHALL NOT become missed and SHALL NOT move any other session (assumed).

#### Scenario: Performed session keeps its date after an edit
- **GIVEN** "Push" was performed on 4 January 2027
- **WHEN** the user deletes Day 1 from the program
- **THEN** the calendar still shows "Push" done on 4 January

#### Scenario: Day added to the past
- **GIVEN** the run is in Day 5 of "Base"
- **WHEN** the user adds a new day between Day 2 and Day 3
- **THEN** the new day is not shown as missed
- **AND** no session after Day 5 changes its date

#### Scenario: Day added to the future
- **GIVEN** the run is in Day 2 of "Base" and Day 3 is planned tomorrow
- **WHEN** the user adds a new day between Day 2 and Day 3
- **THEN** the new day is planned tomorrow and Day 3 the day after

#### Scenario: All days of a phase replaced
- **GIVEN** "Base" has the days "Push" and "Pull", repeats 4 times and started on Monday 4 January 2027, and the user performed its first 2 repeats from 4 to 7 January
- **WHEN** the user replaces both days with the new days "Upper" and "Lower" on Sunday 10 January
- **THEN** "Base" continues with repeat 3: "Upper" is planned on 10 January and "Lower" on 11 January
- **AND** repeat 4 is planned on 12 and 13 January
- **AND** repeats 1 and 2 are not planned again, and no session is shown as missed

#### Scenario: All days of a phase replaced during its only run
- **GIVEN** "Strength" has one phase with the days "Push" and "Pull" that runs once, and "Push" was performed on 4 January 2027
- **WHEN** the user replaces both days with the new days "Upper" and "Lower" on 5 January
- **THEN** "Upper" is planned on 5 January and "Lower" on 6 January
- **AND** "Strength" is not completed

### Requirement: Performed sessions come from workout logging
Scheduling SHALL take performed sessions from workout logging: for a planned session of a run, that it was started, completed or auto-finished at a given instant in a given time zone. A started, completed or auto-finished session SHALL count as performed on the local date of its start instant in the time zone it was logged in. Until workout logging exists, no session is performed (assumed).

#### Scenario: Auto-finished session counts
- **GIVEN** "Push" was started at 22:30 on 4 January 2027 and auto-finished after midnight
- **WHEN** the calendar is shown
- **THEN** "Push" is done on 4 January

#### Scenario: Session in progress
- **GIVEN** "Push" was started today and is still in progress
- **WHEN** the schedule is calculated
- **THEN** "Push" counts as performed today and is not shown as missed

#### Scenario: Log removed
- **GIVEN** the user started "Pull" a day early, which moved later sessions earlier
- **WHEN** that workout is discarded in workout logging
- **THEN** "Pull" and the later sessions return to their earlier dates

### Requirement: Dates follow the phone's current time zone
Today, the planned dates and the week layout SHALL follow the phone's current time zone. Moving between days SHALL count calendar days, so a daylight-saving change SHALL never move a session to another date. A performed session SHALL keep the date it had where it was performed. Today SHALL change at local midnight without a restart.

#### Scenario: Daylight-saving change
- **GIVEN** "Run" at 07:00 is planned on the day clocks move forward one hour
- **WHEN** that day is shown
- **THEN** "Run" is on that date at 07:00 local time

#### Scenario: Travel keeps history
- **GIVEN** "Push" was performed at 23:30 on 4 January 2027 in Copenhagen
- **WHEN** the user opens the calendar in New York
- **THEN** "Push" is still shown done on 4 January

#### Scenario: Travel moves today
- **GIVEN** a planned session for tomorrow in the user's home time zone
- **WHEN** the phone's time zone changes so that the local date is already tomorrow
- **THEN** that session is shown as today's

#### Scenario: Midnight passes while the app is open
- **GIVEN** the calendar is open at 23:59 and today's session was not performed
- **WHEN** the local time passes midnight
- **THEN** the session is shown as missed and the next day is marked as today, without restarting the app

### Requirement: Schedule changes show recovery warnings without blocking
After Push, Pick up the slack and a start-ahead choice, the moved sessions SHALL be checked with recovery validation's execution-time check. Any problem SHALL be shown as a warning on the affected sessions and in the undo snackbar's message. Before Start or Start early, the session preview SHALL show the warnings for starting that session now. The action SHALL never be blocked, also when the recovery setting is Refuse. With the setting Off, no warning SHALL be shown.

#### Scenario: Start early shows a recovery warning
- **GIVEN** recovery is set to Warn, Chest has 48 h recovery and a Chest session was performed yesterday at 18:00
- **WHEN** the user opens the preview of tomorrow's Chest session at 10:00 today
- **THEN** the preview shows a Chest warning with 16 h of 48 h next to Start early
- **AND** Start early can still be used

#### Scenario: Push causes a recovery warning
- **GIVEN** recovery is set to Warn and pushing "Push" puts it one day before "Bench day" with the same chest muscles
- **WHEN** the user pushes "Push"
- **THEN** "Push" moves one day later
- **AND** the affected sessions show a chest recovery warning

#### Scenario: Refuse still allows the action
- **GIVEN** recovery is set to Refuse
- **WHEN** a pick-up creates a recovery conflict
- **THEN** the pick-up is applied and the conflict is shown as a warning

#### Scenario: Recovery off
- **GIVEN** recovery is set to Off
- **WHEN** the user pushes a session
- **THEN** no recovery warning is shown

### Requirement: Scheduled sessions are available to other features
The schedule SHALL provide, for every active program, each session with its program, date, time of day if set, status and position (phase name, phase number among phases that are not skipped and their count, day number and day count in the phase). It SHALL provide the pending missed sessions and the next planned session per program, and the upcoming planned sessions of all active programs for a range of days to recovery validation. Every feature SHALL receive the same dates as the calendar.

#### Scenario: Position of a session
- **GIVEN** "Strength" has phases "Base", "Hypertrophy" and "Peak", and "Push" is day 3 of 7 in "Hypertrophy"
- **WHEN** Home asks for tomorrow's sessions
- **THEN** "Push" is reported with "Hypertrophy", phase 2 of 3 and day 3 of 7

#### Scenario: Skipped phases are not counted
- **GIVEN** "Strength" has phases "Base", "Hypertrophy" and "Peak" and "Base" was skipped
- **WHEN** the position of a "Hypertrophy" session is asked for
- **THEN** it is reported as phase 1 of 2

#### Scenario: Upcoming sessions for recovery checks
- **GIVEN** "Strength" plans "Legs" on Tuesday at 18:00 and "Run plan" plans "Intervals" on Tuesday at 07:00
- **WHEN** recovery validation asks for the next 28 days of planned sessions
- **THEN** both sessions are reported with their program, date and time
- **AND** performed and skipped sessions are not reported as planned

#### Scenario: Same dates everywhere
- **GIVEN** the user pushed today's "Push" from the calendar
- **WHEN** Home and recovery validation ask for the schedule
- **THEN** they report "Push" tomorrow, as the calendar shows

#### Scenario: Available offline and signed out
- **GIVEN** the phone has no network and the user is signed out
- **WHEN** Home asks for today's sessions
- **THEN** they are reported from the data on the device without waiting

### Requirement: Start dates and decisions sync, projected dates do not
When signed in, each run's start date and every schedule decision and its undo SHALL sync with the account in the background. Projected dates, statuses, missed state and the current phase SHALL NOT sync. Each device SHALL calculate them, and two devices with the same data SHALL show the same schedule. When two devices decide on the same session, the later decision SHALL win (assumed).

#### Scenario: Push on the phone shows on the tablet
- **GIVEN** the user is signed in on a phone and a tablet
- **WHEN** the user pushes today's "Push" on the phone and both sync
- **THEN** the tablet shows "Push" tomorrow and the later sessions moved

#### Scenario: Two devices decide offline
- **GIVEN** both devices are offline and "Push" is missed from yesterday
- **WHEN** the phone pushes it at 08:00, the tablet skips it at 09:00, and both sync later
- **THEN** both devices show "Push" as skipped on yesterday's date

#### Scenario: Start on the tablet
- **GIVEN** the user started "Strength" on the tablet
- **WHEN** the phone syncs
- **THEN** the phone shows "Strength" as active with the same start date and dates

### Requirement: Scheduling works offline and signed out
Start, Restart, every schedule decision, undo and every calculated date SHALL work without network and without sign-in, show at once, and survive app restarts. Decisions made offline while signed in SHALL upload when the network returns.

#### Scenario: Offline pick-up
- **GIVEN** the phone has no network and the user is signed out
- **WHEN** the user picks up the slack and restarts the app
- **THEN** the moved dates are shown at once after the restart

#### Scenario: Offline decisions upload later
- **GIVEN** the user is signed in and offline
- **WHEN** the user skips a session and the network returns
- **THEN** the skip is uploaded in the background and appears on the user's other device

### Requirement: Deleting a program removes its schedule
Deleting a program SHALL remove its runs and decisions with it. Undo of the deletion SHALL bring them back unchanged. Workouts performed in it SHALL stay in the history.

#### Scenario: Delete and undo
- **GIVEN** "Strength" is active with a pushed session
- **WHEN** the user deletes "Strength" and taps Undo
- **THEN** "Strength" is active with the same start date and the pushed session on its pushed date

### Requirement: Stored and synced schedule data is treated as untrusted
Schedule data read from storage or received through sync SHALL be checked before use. A decision of an unknown kind, or one that refers to a phase, day or session that no longer exists, SHALL be kept but have no effect, except that a phase the user ended SHALL stay ended when only the day it was ended at was deleted. Out-of-range dates SHALL be ignored. Malformed data SHALL never stop the calendar from showing.

#### Scenario: Decision for a deleted day
- **GIVEN** a day was pushed and later deleted from the plan
- **WHEN** the schedule is calculated
- **THEN** the push has no effect and every other session is shown normally

#### Scenario: Unknown decision from a newer app version
- **GIVEN** a decision of a kind this app version does not know arrives through sync
- **WHEN** the schedule is calculated
- **THEN** the decision is ignored and kept unchanged

### Requirement: Recalculation never makes the app stutter
Calculating the schedule SHALL never run on the main thread or block any screen. Calculating one active program one year ahead SHALL take at most 30 ms, and three active programs together at most 100 ms, on the reference device (assumed). After any input change, updated dates SHALL show within 300 ms. Recalculation caused by plan edits SHALL wait while a workout is in progress (assumed).

#### Scenario: Recalculation during a workout
- **GIVEN** a workout is in progress
- **WHEN** the user edits the active program on another device and it syncs
- **THEN** the workout screen keeps its frame rate
- **AND** the schedule is updated when the workout ends

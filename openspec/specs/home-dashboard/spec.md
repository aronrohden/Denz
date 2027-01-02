# home-dashboard Specification

## Purpose

Makes Home the daily starting point of Denz: a Current view that shows at a glance what workout is live, what is planned today and what comes next, with one tap to start or resume, and a Progress view host, plus a reusable body map that shows which muscles a session targets.

## Requirements

### Requirement: Home has a Current view and a Progress view
On every device and at every window width, Home SHALL show one of two views at a time, Current or Progress, with a segmented toggle [Current][Progress] at the top of Home. The toggle SHALL stay visible while the view's content scrolls. Selecting a segment SHALL show that view. The toggle SHALL show which view is selected.

#### Scenario: Switch with the toggle
- **GIVEN** Home shows the Current view on a phone
- **WHEN** the user taps Progress in the toggle
- **THEN** the Progress view is shown
- **AND** the toggle shows Progress as selected

#### Scenario: Tablet in landscape
- **GIVEN** the Tab S9 is in landscape
- **WHEN** Home is opened after a fresh launch
- **THEN** the toggle is shown with Current selected
- **AND** only the Current view is shown

#### Scenario: Toggle stays reachable
- **GIVEN** the Current view holds more cards than fit on the screen
- **WHEN** the user scrolls the Current view down
- **THEN** the toggle stays visible at the top of Home

#### Scenario: TalkBack on the toggle
- **GIVEN** TalkBack is on and Home shows the Current view
- **WHEN** focus moves to the toggle
- **THEN** TalkBack announces "Current", selected, and "Progress", not selected, as a choice of two

### Requirement: Swiping sideways switches between Current and Progress
At every window width, a horizontal swipe on Home SHALL switch between the Current and Progress views, and the toggle SHALL follow. Content inside a view that handles horizontal gestures itself (for example a chart) SHALL keep those gestures, so a horizontal drag on it SHALL NOT switch views.

#### Scenario: Swipe to Progress
- **GIVEN** Home shows the Current view on a phone
- **WHEN** the user swipes from right to left on the Current view
- **THEN** the Progress view is shown and the toggle shows Progress as selected

#### Scenario: Swipe back to Current
- **GIVEN** Home shows the Progress view on a phone
- **WHEN** the user swipes from left to right
- **THEN** the Current view is shown

#### Scenario: Swipe on a tablet
- **GIVEN** Home shows the Current view on the Tab S9 in landscape
- **WHEN** the user swipes from right to left on the Current view
- **THEN** the Progress view is shown and the toggle shows Progress as selected

#### Scenario: Chart keeps its own gesture
- **GIVEN** the Progress view shows content that scrolls sideways when dragged
- **WHEN** the user drags sideways on that content
- **THEN** the content moves
- **BUT** Home stays on the Progress view

#### Scenario: Vertical scroll does not switch
- **GIVEN** Home shows the Current view
- **WHEN** the user scrolls the cards up and down
- **THEN** Home stays on the Current view

### Requirement: Home opens on Current and keeps the last choice while the app runs
Home SHALL open on the Current view when the app is launched fresh. While the app keeps running, including rotation, resizing the window, switching to Plan or Profile and back, and the system recreating the app after it was stopped in the background, Home SHALL keep showing the view the user last chose (assumed: within the app session). The choice SHALL stay on the device and SHALL NOT sync.

#### Scenario: Fresh launch opens Current
- **GIVEN** the user left Home on the Progress view and closed the app from recent apps
- **WHEN** the user launches Denz again
- **THEN** Home shows the Current view

#### Scenario: Choice kept across destinations
- **GIVEN** Home shows the Progress view
- **WHEN** the user goes to Plan and then back to Home
- **THEN** Home shows the Progress view

#### Scenario: Phone rotated to landscape
- **GIVEN** Home shows the Progress view on a phone in portrait
- **WHEN** the user rotates the phone to landscape
- **THEN** the toggle is shown with Progress selected
- **AND** only the Progress view is shown

#### Scenario: Window resized
- **GIVEN** Home shows the Progress view on the Tab S9 in a full-screen window
- **WHEN** the window is made as narrow as a phone and then wide again
- **THEN** Home shows the toggle with Progress selected at each width

#### Scenario: Choice kept across process recreation
- **GIVEN** Home shows the Progress view
- **WHEN** the system stops Denz in the background and the user returns to it
- **THEN** Home shows the Progress view

#### Scenario: Choice is not shared with other devices
- **GIVEN** the user is signed in on two phones, both showing the Current view
- **WHEN** the user selects Progress on the first phone and sync runs
- **THEN** the second phone still shows the Current view

### Requirement: The Progress view is a host for progress content
This change SHALL provide the Progress view as a container that later progress content fills. Until then it SHALL show a short message, from string resources, that says progress views are coming, clearly marked as a placeholder. It SHALL never be blank.

#### Scenario: Placeholder Progress view
- **GIVEN** no progress content exists yet
- **WHEN** the user opens the Progress view
- **THEN** a placeholder message about upcoming progress views is shown

### Requirement: The Current view shows its content in a fixed order
The Current view SHALL show, from top to bottom and only when each applies: the active workout card; the auto-finish review notes; the workout cards for today; the next-up card; the region for cards from other features. A missed-sessions prompt SHALL appear on the next workout card as specified below.

#### Scenario: Full order
- **GIVEN** a workout is live, one workout was auto-finished with skipped exercises, "Pull" is planned today, "Legs" is planned tomorrow and the welcome card applies
- **WHEN** the Current view is shown
- **THEN** it shows, in this order, the active workout card, the review note, the "Pull" card, the "Legs" next-up card and the welcome card

#### Scenario: Nothing live
- **GIVEN** no workout is live and no review note applies
- **WHEN** the Current view is shown
- **THEN** today's workout cards are the first workout content

### Requirement: The active workout card shows the live workout
While a workout is live on this device, the Current view SHALL show an active workout card at the top, larger and with higher contrast than the other cards. It SHALL show the workout name, the elapsed time updating every second, the remaining rest while a rest timer runs (assumed), a progress strip with each exercise's status by icon and colour, the current exercise's full name with its set position, and Resume. Tapping the card or Resume SHALL open the workout screen.

#### Scenario: Live workout on Home
- **GIVEN** the workout "Push" started 32 minutes ago, Chest Press is completed and Cable Row is current at set 2 of 3
- **WHEN** the Current view is shown
- **THEN** the active workout card shows "Push", an elapsed time of 32 minutes that keeps counting, a progress strip with Chest Press completed and Cable Row current, "Cable Row · set 2 of 3" and Resume

#### Scenario: Rest countdown on the card
- **GIVEN** the user completed set 1 of Cable Row and a 90-second rest is running
- **WHEN** the user goes to Home 30 seconds later
- **THEN** the active workout card shows about 60 seconds of rest remaining, counting down
- **AND** when the rest ends the card no longer shows a rest time

#### Scenario: No rest running
- **GIVEN** a workout is live and no rest timer runs
- **WHEN** the Current view is shown
- **THEN** the active workout card shows no rest time

#### Scenario: Resume
- **GIVEN** the active workout card is shown
- **WHEN** the user taps Resume
- **THEN** the workout screen opens at the current set

#### Scenario: No live workout
- **GIVEN** no workout is live on this device
- **WHEN** the Current view is shown
- **THEN** no active workout card is shown

#### Scenario: Workout live on another device only
- **GIVEN** the user is signed in and a workout is in progress on the tablet
- **WHEN** the Current view is shown on the phone
- **THEN** no active workout card is shown on the phone

#### Scenario: Workout finished
- **GIVEN** the active workout card is shown
- **WHEN** the user finishes the workout
- **THEN** the active workout card is gone when the user returns to Home

### Requirement: The active workout card tells done from empty
When no set of the live workout is pending, the active workout card SHALL say that all exercises are done instead of naming one. When the workout has no exercises, the card SHALL say "No exercises yet" instead and show no progress strip. Both SHALL still offer Resume.

#### Scenario: All exercises done
- **GIVEN** the live workout has no pending sets left
- **WHEN** the Current view is shown
- **THEN** the active workout card says all exercises are done and still offers Resume

#### Scenario: Workout without exercises
- **GIVEN** the user started an empty workout and added no exercise
- **WHEN** the Current view is shown
- **THEN** the active workout card says "No exercises yet" and offers Resume
- **BUT** it does not say that all exercises are done

### Requirement: Home shows a review note for auto-finished workouts
For each workout that was auto-finished with exercises marked skipped and whose review is still pending, the Current view SHALL show a note "Auto-finished: N exercises marked skipped – review" naming the workout, with Review and a dismiss action. Review SHALL open the workout's log. Review and dismiss SHALL both end the pending review, so the note does not come back. Several notes SHALL be shown newest first (assumed).

#### Scenario: Note after auto-finish
- **GIVEN** "Push" was auto-finished overnight and 2 exercises were marked skipped
- **WHEN** the Current view is shown
- **THEN** a note says "Push" was auto-finished with 2 exercises marked skipped and offers Review and dismiss

#### Scenario: Review opens the log
- **GIVEN** the review note for "Push" is shown
- **WHEN** the user taps Review
- **THEN** the log of "Push" opens
- **AND** the note is not shown when the user returns to Home

#### Scenario: Dismiss
- **GIVEN** the review note for "Push" is shown
- **WHEN** the user dismisses it
- **THEN** the note disappears and does not come back after a restart

#### Scenario: Auto-finish with nothing skipped
- **GIVEN** a workout was auto-finished with every exercise already done
- **WHEN** the Current view is shown
- **THEN** no review note is shown

### Requirement: Home shows every workout planned today
The Current view SHALL show one workout card for each session dated today in the schedules of all active programs, including several sessions of one program on one day, ordered like the calendar: sessions with a time of day by time, then untimed sessions by program order and plan order. A session that is the live workout SHALL be shown only as the active workout card. Done, skipped and in-progress sessions SHALL stay listed with their status and without Start (assumed).

#### Scenario: Sessions from two programs
- **GIVEN** today "Run" of "Endurance" is at 07:00, and "Upper" of "Strength" has no time
- **WHEN** the Current view is shown
- **THEN** it shows the "Run" card first and the "Upper" card second

#### Scenario: Two sessions of one program on one day
- **GIVEN** "Strength" plans "Lift" at 18:30 and "Mobility" at 07:00 today
- **WHEN** the Current view is shown
- **THEN** the "Mobility" card is shown before the "Lift" card

#### Scenario: Live session is not duplicated
- **GIVEN** today's "Pull" is the live workout
- **WHEN** the Current view is shown
- **THEN** "Pull" is shown as the active workout card and not as a today card

#### Scenario: Session done today
- **GIVEN** today's "Pull" was finished this morning
- **WHEN** the Current view is shown
- **THEN** the "Pull" card shows a done status with icon and text and no Start
- **AND** tapping it opens the log of "Pull"

#### Scenario: Session skipped today
- **GIVEN** today's "Pull" was skipped
- **WHEN** the Current view is shown
- **THEN** the "Pull" card shows a skipped status with icon and text and no Start

#### Scenario: Rest day
- **GIVEN** every active program has a rest day today
- **WHEN** the Current view is shown
- **THEN** no today card is shown and the next-up card is shown

#### Scenario: Day changes at midnight
- **GIVEN** Home is open at 23:59 with today's "Pull" not started
- **WHEN** the local time passes midnight
- **THEN** the "Pull" card is no longer shown as today's
- **AND** the cards for the new day are shown without the user leaving Home

### Requirement: Home shows one next-up card
The Current view SHALL show exactly one next-up card for the first session planned after today across all active programs, using the same ordering on that date as today's cards. It SHALL show no next-up card when no session is planned after today.

#### Scenario: Next session tomorrow
- **GIVEN** "Legs" of "Strength" is planned tomorrow and "Run" of "Endurance" the day after
- **WHEN** the Current view is shown
- **THEN** one next-up card for "Legs" is shown and no card for "Run"

#### Scenario: Two sessions on the next date
- **GIVEN** the next date with sessions holds "Run" at 07:00 and "Lift" at 18:30
- **WHEN** the Current view is shown
- **THEN** the next-up card is "Run"

#### Scenario: Next-up updates after a push
- **GIVEN** the next-up card shows "Legs" tomorrow
- **WHEN** the user pushes "Legs" to the day after tomorrow and another program has "Run" tomorrow
- **THEN** the next-up card shows "Run"

#### Scenario: Nothing planned after today
- **GIVEN** the only active program ends today
- **WHEN** the Current view is shown
- **THEN** no next-up card is shown

### Requirement: Workout cards show the session at a glance
Each today and next-up card SHALL show the session name; "Today", "Tomorrow" or the weekday and date in the region's format; the time of day if set; the estimated duration from the session's current plan; the program name with the phase name and position for programs with more than one phase, and the day position in the phase (assumed format "Phase 2 of 3 · Day 3 of 7"); and the target muscles as a mini body map with chips.

#### Scenario: Card content
- **GIVEN** "Push" of "Strength" is planned tomorrow at 18:00 with an estimated duration of 45 minutes, as day 3 of 7 in "Hypertrophy", phase 2 of 3
- **WHEN** the next-up card for "Push" is shown on an en-US device
- **THEN** it shows "Push", "Tomorrow", the time in the region's format, "~45 min", "Strength", "Hypertrophy", "Phase 2 of 3 · Day 3 of 7" and its target muscles

#### Scenario: Single-phase program
- **GIVEN** "Full body" has one phase and "A" is its day 1 of 3, planned on Thursday next week
- **WHEN** the next-up card for "A" is shown
- **THEN** it shows the weekday and date in the region's format, "Full body" and "Day 1 of 3" and no phase name or phase position

#### Scenario: Plan edited
- **GIVEN** today's "Push" card shows "~45 min"
- **WHEN** the user adds an exercise to "Push" in the program editor and returns to Home
- **THEN** the card shows the new estimated duration and target muscles

#### Scenario: Session without exercises
- **GIVEN** today's "Push" has no exercise blocks
- **WHEN** the Current view is shown
- **THEN** the "Push" card says it has no exercises yet and shows no body map, chips or duration

#### Scenario: Danish date
- **GIVEN** the region is da-DK and "Legs" is planned in four days
- **WHEN** the next-up card is shown
- **THEN** its weekday and date are in Danish format

### Requirement: Workout cards offer Start unless a workout is active
A today card whose session is not yet done, skipped or in progress SHALL offer Start. The next-up card SHALL offer Start early (assumed wording, as in the calendar). Both SHALL follow the scheduling rules for starting sessions, including the prompt about sessions in between. Start and Start early SHALL be hidden while a workout is live on this device.

#### Scenario: Start today's session
- **GIVEN** "Pull" is planned today and no workout is live
- **WHEN** the user taps Start on the "Pull" card
- **THEN** the workout screen opens with "Pull"

#### Scenario: Start the next session early
- **GIVEN** today has no unresolved sessions and "Legs" is next up tomorrow
- **WHEN** the user taps Start early on the "Legs" card
- **THEN** the workout screen opens with "Legs" and "Legs" becomes today's session

#### Scenario: Start further ahead
- **GIVEN** "Pull" of "Strength" is planned today and not started, and "Legs" of "Strength" is next up
- **WHEN** the user taps Start early on the "Legs" card
- **THEN** the scheduling prompt asks whether to move the skipped-over sessions after it or skip them

#### Scenario: Start hidden during a workout
- **GIVEN** a workout is live on this device
- **WHEN** the Current view is shown
- **THEN** no today or next-up card offers Start or Start early

### Requirement: Start on Home shows recovery warnings without blocking
A card that offers Start or Start early SHALL show beside the button the recovery warnings for starting that session now, the same as the session preview, as icon pills; tapping a pill SHALL show its reason. Warnings SHALL never disable, delay or block the start, also with the setting Refuse. With the setting Off, no warning SHALL be shown.

#### Scenario: Warning beside Start
- **GIVEN** the recovery setting is Warn, Chest was trained 24 hours ago with a 48-hour recovery period and today's "Push" targets Chest
- **WHEN** the Current view is shown
- **THEN** the "Push" card shows a chest recovery pill beside Start
- **AND** tapping the pill shows that Chest has had 24 of 48 hours of recovery

#### Scenario: Warning never blocks
- **GIVEN** the recovery setting is Refuse and the "Push" card shows a chest recovery pill
- **WHEN** the user taps Start
- **THEN** the workout screen opens with "Push"

#### Scenario: Recovery checks off
- **GIVEN** the recovery setting is Off and Chest was trained yesterday
- **WHEN** the "Push" card is shown
- **THEN** no recovery pill is shown

#### Scenario: Same warning as the preview
- **GIVEN** the next-up card "Legs" shows a quads recovery pill
- **WHEN** the user opens the preview of "Legs"
- **THEN** the preview shows the same quads warning beside Start early

#### Scenario: Done session has no warning
- **GIVEN** today's "Pull" was finished this morning
- **WHEN** the Current view is shown
- **THEN** the "Pull" card shows no recovery pill

### Requirement: Cards open the session preview and chips open the muscle group
Tapping a today card that is not done, or the next-up card, SHALL open the preview of that session. Tapping a muscle chip SHALL open that muscle group's editor, and back SHALL return to Home. When the muscle group no longer exists, the muscle group list SHALL open instead.

#### Scenario: Open preview
- **GIVEN** the next-up card shows "Legs"
- **WHEN** the user taps the card outside its buttons and chips
- **THEN** the preview of "Legs" opens
- **AND** back returns to Home

#### Scenario: Open a muscle group
- **GIVEN** the "Push" card shows the chip "Chest"
- **WHEN** the user taps "Chest"
- **THEN** the editor of the muscle group "Chest" opens
- **AND** back returns to Home with Home still selected

### Requirement: The missed-sessions prompt sits on the next workout card
When programs have pending missed sessions, the shared missed-sessions prompt SHALL be shown, one per program, inside the next workout card: the first today card that is not done, skipped or in progress, otherwise the next-up card (assumed). When no such card exists, the prompts SHALL be shown on their own at that position. They SHALL offer Push when allowed, Skip and Pick up the slack, and SHALL never block other actions.

#### Scenario: Prompt on the next-up card
- **GIVEN** "Strength" has two pending missed sessions, nothing is planned today and "Legs" is next up
- **WHEN** the Current view is shown
- **THEN** the "Legs" card shows that two "Strength" sessions were missed with Skip and Pick up the slack

#### Scenario: Prompt on today's card
- **GIVEN** "Strength" missed "Pull" yesterday and "Run" of "Endurance" is planned today
- **WHEN** the Current view is shown
- **THEN** the "Run" card shows the "Strength" prompt with Push, Skip and Pick up the slack
- **AND** the next-up card shows no prompt

#### Scenario: Resolve from Home
- **GIVEN** the prompt for "Strength" is shown on the next workout card
- **WHEN** the user taps Skip
- **THEN** the prompt for "Strength" disappears and an undo snackbar is shown
- **AND** the workout cards show the schedule after the skip

#### Scenario: Undo a resolution
- **GIVEN** the user skipped the missed "Strength" sessions from Home
- **WHEN** the user taps Undo in the snackbar
- **THEN** the prompt for "Strength" is shown again

#### Scenario: Prompt does not block
- **GIVEN** the prompt is shown on the "Legs" card
- **WHEN** the user taps Start early on the "Legs" card
- **THEN** the start proceeds by the scheduling rules and the prompt stays until resolved

#### Scenario: No workout card to sit on
- **GIVEN** "Strength" has a pending missed session and no session is planned today or later
- **WHEN** the Current view is shown
- **THEN** the "Strength" prompt is shown on its own where the workout cards would be

#### Scenario: Two programs with missed sessions
- **GIVEN** "Strength" and "Endurance" both have pending missed sessions
- **WHEN** the Current view is shown
- **THEN** the next workout card shows one prompt for "Strength" and one for "Endurance", each naming its program

### Requirement: Home offers the undo of the last schedule change
While the undo offer of the last schedule change still stands, Home SHALL show it, also when the change was made on the calendar or in a session preview.

#### Scenario: Undo of a change made on the calendar
- **GIVEN** the user skipped "Legs" on the calendar and its undo offer still stands
- **WHEN** the user goes to Home and taps Undo in the snackbar
- **THEN** "Legs" is planned again and Home's cards show it

### Requirement: Start empty workout is pinned at the bottom of Home
Home SHALL offer "Start empty workout" as its primary action, pinned in the bottom thumb zone (assumed) so that it never scrolls away, on both views and at every window width. It SHALL start a quick workout and open the workout screen. It SHALL be hidden while a workout is live on this device, and until it is known whether one is; its place SHALL stay empty meanwhile.

#### Scenario: Start a quick workout
- **GIVEN** no workout is live
- **WHEN** the user taps "Start empty workout"
- **THEN** the workout screen opens with an empty quick workout

#### Scenario: Pinned while scrolling
- **GIVEN** the Current view holds more cards than fit on the screen
- **WHEN** the user scrolls to the end
- **THEN** "Start empty workout" stays visible and the last card can scroll fully clear of it

#### Scenario: Hidden during a workout
- **GIVEN** a workout is live on this device
- **WHEN** Home is shown
- **THEN** "Start empty workout" is not shown

#### Scenario: Cold start during a live workout
- **GIVEN** a workout is live on this device and the system ended the app
- **WHEN** Denz is cold-started and Home is shown
- **THEN** the bottom of Home stays empty until the workout is known, and "Start empty workout" is never shown

#### Scenario: Cold start without a live workout
- **GIVEN** no workout is live on this device
- **WHEN** Denz is cold-started and Home is shown
- **THEN** the bottom of Home is empty at first
- **AND** "Start empty workout" appears once it is known that no workout is live, without moving the content above it

#### Scenario: Available on the Progress view
- **GIVEN** Home shows the Progress view and no workout is live
- **WHEN** the user looks at the bottom of Home
- **THEN** "Start empty workout" is shown

### Requirement: Current shows a way to a first program when nothing is active
When no program is active, the Current view SHALL say that nothing is planned yet and offer a button that opens Plan with the Programs tab selected, where a default program can be started (assumed target). "Start empty workout" and the other Current content that applies SHALL stay available. While Home's data is still loading, this message SHALL NOT be shown.

#### Scenario: New user
- **GIVEN** the user has no programs
- **WHEN** the Current view is shown
- **THEN** it says nothing is planned yet and offers "Go to Programs"
- **AND** "Start empty workout" is shown

#### Scenario: Go to Programs
- **GIVEN** the empty Current view is shown
- **WHEN** the user taps "Go to Programs"
- **THEN** Plan opens with the Programs tab selected

#### Scenario: Only drafts or completed programs
- **GIVEN** the user has a draft program and a completed program and no active program
- **WHEN** the Current view is shown
- **THEN** it says nothing is planned yet and offers "Go to Programs"

#### Scenario: No empty message flash
- **GIVEN** the user has an active program with a session today
- **WHEN** Denz is launched
- **THEN** the "nothing is planned yet" message is never shown before the today card appears

### Requirement: Cards from other features have their own region
Below the next-up card, the Current view SHALL provide one region for cards that other features place on Home, in a fixed order (assumed): the welcome card first, then cards other features add in the order they define. The welcome card SHALL keep its behaviour (Set and Later). Nothing else SHALL be shown in this region by this change.

#### Scenario: Welcome card on the new Home
- **GIVEN** a new user with no display name who has not handled the welcome card
- **WHEN** the Current view is shown
- **THEN** the welcome card "Set your name and units" with Set and Later is shown below the workout content

#### Scenario: Welcome card handled
- **GIVEN** the welcome card is shown
- **WHEN** the user taps Later
- **THEN** the welcome card disappears and the rest of the Current view stays as it was

#### Scenario: Region empty
- **GIVEN** no card from another feature applies
- **WHEN** the Current view is shown
- **THEN** nothing is shown below the next-up card

### Requirement: The body map shows a session's target muscles
A workout card's body map SHALL show a front and a back view of a body. A muscle group that is the Primary tag of any exercise in the session SHALL be shown strong; a muscle group that is only a Secondary or Tertiary tag SHALL be shown light. All other regions SHALL be shown neutral. The body map SHALL NOT show recovery state. Chips SHALL list the target muscles, strong ones first.

#### Scenario: Primary and secondary
- **GIVEN** "Push" holds Chest Press (Primary Chest, Secondary Triceps, Tertiary Front delts) and Overhead Press (Primary Front delts, Secondary Triceps)
- **WHEN** the "Push" card is shown
- **THEN** Chest and Front delts are shown strong and Triceps is shown light
- **AND** the chips list Chest and Front delts before Triceps

#### Scenario: Strongest role wins
- **GIVEN** a session where Triceps is Tertiary in one exercise and Primary in another
- **WHEN** its card is shown
- **THEN** Triceps is shown strong and listed once

#### Scenario: Recovery is not shown
- **GIVEN** Chest was trained yesterday and has a 48-hour recovery period
- **WHEN** a card for a session targeting Biceps is shown
- **THEN** Chest is shown neutral on that card's body map

#### Scenario: Many target muscles
- **GIVEN** a session targets nine muscle groups
- **WHEN** its card is shown
- **THEN** six chips are shown followed by "+3" (assumed limit), and tapping "+3" lists all nine target muscles

#### Scenario: Exercises without tags
- **GIVEN** every exercise in "Cardio" has no muscle tags
- **WHEN** the "Cardio" card is shown
- **THEN** the card shows no body map and no chips

### Requirement: Body map regions follow the muscle groups
Every default muscle group SHALL have at least one region on the front or back view (for example Chest on the front, Lats on the back, Side delts on both). A renamed default muscle group SHALL keep its region. A user-created muscle group SHALL have no region and SHALL appear as a chip only (assumed). An archived muscle group SHALL still show; a deleted or missing one SHALL be left out.

#### Scenario: Default group on both views
- **GIVEN** a session whose only target is Side delts as Primary
- **WHEN** its card is shown
- **THEN** the side delts are shown strong on both the front and the back view

#### Scenario: Renamed default group
- **GIVEN** the user renamed the default group "Quads" to "Quadriceps"
- **WHEN** a card for a session targeting it is shown
- **THEN** the quads region is shown and the chip says "Quadriceps"

#### Scenario: User-created group
- **GIVEN** the user created the muscle group "Serratus" and tagged an exercise in "Push" with it as Primary
- **WHEN** the "Push" card is shown
- **THEN** a chip "Serratus" is shown as strong
- **BUT** no body region is shown for it

#### Scenario: Deleted group
- **GIVEN** an exercise in "Push" is tagged with a muscle group that was deleted on another device
- **WHEN** the "Push" card is shown
- **THEN** that group appears neither on the body map nor as a chip

### Requirement: The body map is accessible and never relies on colour alone
Each body map SHALL have one TalkBack description that names the strong and the light target muscles, and SHALL be ignored by TalkBack as separate regions. Strong and light SHALL also differ by shape (light regions have an outline, assumed) and the chips SHALL carry the role in text or icon, so the meaning holds in greyscale. Fills and outlines SHALL meet the non-text contrast rule of the brand.

#### Scenario: TalkBack description
- **GIVEN** the "Push" card targets Chest and Front delts strong and Triceps light
- **WHEN** TalkBack focuses the body map
- **THEN** it announces "Targets: Chest, Front delts. Also: Triceps"

#### Scenario: Greyscale
- **GIVEN** the "Push" card is rendered in greyscale
- **WHEN** the body map and chips are compared
- **THEN** strong and light muscles can still be told apart

### Requirement: The body map is reusable for other measures
The same body map SHALL be usable by other Home views to show other per-muscle measures (for example weekly volume in the Progress view) with the same regions, views, accessibility rules and drawing behaviour, without depending on workout cards.

#### Scenario: Reuse with another measure
- **GIVEN** a screen supplies a level per muscle group for a measure other than session targets
- **WHEN** it shows the body map
- **THEN** the regions of those muscle groups are shown at the supplied levels with the same front and back views

### Requirement: Home stays current while it is open
Home SHALL update its cards without the user leaving Home when the data behind them changes: a workout starts, advances or finishes, a schedule decision is made here or arrives from another device, the plan or muscle tags change, or the date changes. Updates SHALL NOT reset the scroll position or the selected view.

#### Scenario: Change from another device
- **GIVEN** the user is signed in and Home shows "Legs" next up on the phone
- **WHEN** "Legs" is pushed on the tablet and the change syncs
- **THEN** the phone's Home shows the updated next-up card without user action

#### Scenario: Live set progress
- **GIVEN** the active workout card shows "Cable Row · set 2 of 3"
- **WHEN** the user completes set 2 on the workout screen and returns to Home
- **THEN** the card shows "Cable Row · set 3 of 3"

#### Scenario: Scroll position kept
- **GIVEN** the user scrolled the Current view to the next-up card
- **WHEN** a sync updates today's cards
- **THEN** the Current view keeps its scroll position and view

### Requirement: Home works offline and signed out
Everything on Home SHALL work without network and without sign-in, using only data on the device: the views, all cards, Start, Resume, Start empty workout, the start-time recovery warnings, the missed-sessions actions with undo and the review note. Nothing on Home SHALL wait for network or show a network error.

#### Scenario: Airplane mode
- **GIVEN** the device is in airplane mode and the user has an active program with "Pull" today
- **WHEN** the user opens Denz
- **THEN** Home shows the "Pull" card and Start opens the workout screen

#### Scenario: Signed out
- **GIVEN** the user never signed in
- **WHEN** the user skips a missed session from Home and starts an empty workout
- **THEN** both work and nothing asks the user to sign in

### Requirement: Home is accessible at large font sizes and with TalkBack
Every Home card, action, chip and status SHALL have a TalkBack label, statuses SHALL show an icon and text, touch targets SHALL be at least 48 dp, and Home SHALL stay usable at 200% font scale in portrait and landscape with no clipped text and with Start, Resume and "Start empty workout" reachable. The elapsed time SHALL NOT be announced every second.

#### Scenario: 200% font on a phone
- **GIVEN** the font scale is 200% on a phone in portrait
- **WHEN** the Current view with an active workout card, two today cards and a next-up card is shown
- **THEN** no text is clipped and Resume, Start and "Start empty workout" can be reached

#### Scenario: TalkBack on a workout card
- **GIVEN** TalkBack is on
- **WHEN** focus moves to the "Push" card
- **THEN** TalkBack announces its name, date, time, estimated duration, program and position, and its target muscles, followed by its Start action

#### Scenario: Elapsed time is quiet
- **GIVEN** TalkBack is on and the active workout card is shown
- **WHEN** a minute passes
- **THEN** TalkBack does not announce each change of the elapsed time

### Requirement: Home's first frame never waits for data
Home SHALL render its first frame, including the toggle and the pinned action area, without waiting for stored data, and SHALL never show a spinner for local data. Until its data has loaded, the Current view SHALL show no cards and no empty-state message; cards SHALL then appear without moving content the user is touching.

#### Scenario: Cold start
- **GIVEN** the user has an active program with a session today
- **WHEN** Denz is cold-started
- **THEN** the first Home frame shows the toggle and the brand surface without a spinner
- **AND** the today card appears without any empty-state message shown first

### Requirement: Home meets its performance targets
Home SHALL meet these targets on the S25 Ultra release build (assumed): today and next-up cards visible within 300 ms of the first Home frame on a cold start with three active programs; at least 95% of frames within the frame deadline and P99 at most 50 ms while scrolling the Current view and swiping between views; the elapsed time redraws only its own text; drawing a body map adds no more than 1 ms per frame. Cold start SHALL stay within the app-wide target.

#### Scenario: Measured targets
- **GIVEN** the startup and frame-timing benchmarks run against Home with three active programs, a live workout and five workout cards
- **WHEN** the results are compared to the targets
- **THEN** every target above is met

# programs Specification

## Purpose

Defines the user's training plans: programs made of phases, days, sessions, exercise blocks and set targets, their lifecycle, how programs are created, shared, imported and synced, and the rules that keep plans valid and keep workout history unchanged when plans are edited.

## Requirements

### Requirement: A program is made of phases, days, sessions, exercise blocks and sets
A program SHALL contain an ordered list of one or more phases. A phase SHALL contain an ordered list of one or more days. A day SHALL be a rest day or hold an ordered list of one or more sessions. A session SHALL hold an ordered list of exercise blocks, and a block an ordered list of one or more sets. Phases inside one program SHALL run one after another.

#### Scenario: Structure is kept in order
- **GIVEN** a program "Strength" with phases "Base" and "Peak", where "Base" has Day 1 (session "Push"), Day 2 (rest) and Day 3 (session "Pull")
- **WHEN** the user reopens "Strength"
- **THEN** the phases, days, sessions, blocks and sets are shown in the order the user left them

#### Scenario: Last phase or day cannot be removed
- **GIVEN** a program with one phase that has one day
- **WHEN** the user tries to delete that phase or that day
- **THEN** the delete action is not offered
- **AND** the program keeps one phase with one day

#### Scenario: Empty session is allowed
- **GIVEN** a day with a session that has no exercise blocks
- **WHEN** the user leaves the editor
- **THEN** the empty session is kept and shown as having no exercises

### Requirement: A phase runs once, repeats a number of times or repeats forever
Each phase SHALL have a length setting: "Once" (its days run one time), "Repeat N times" with N from 2 to 99 (assumed), or "Repeat forever" (until the user moves on, which is handled by scheduling). A new phase SHALL start as "Once" (assumed). Only the last phase of a program MAY repeat forever (assumed).

#### Scenario: Repeat a 7-day phase four times
- **GIVEN** a phase "Base" with 7 days
- **WHEN** the user sets its length to "Repeat 4 times"
- **THEN** the phase is stored as repeating 4 times
- **AND** the program shows "Base" as 28 days long

#### Scenario: Forever only on the last phase
- **GIVEN** a program with phases "Base" and "Peak"
- **WHEN** the user opens the length setting of "Base"
- **THEN** "Repeat forever" is not offered for "Base"
- **BUT** it is offered for "Peak"

#### Scenario: Moving a forever phase away from the end
- **GIVEN** "Peak" repeats forever and is the last phase
- **WHEN** the user adds a phase after "Peak" or moves "Peak" before another phase
- **THEN** "Peak" changes to "Once"
- **AND** an undo snackbar is shown

### Requirement: A phase can have a gap after it
Each phase SHALL have an optional gap (break) after it of 0 to 90 days (assumed), default 0. Gap days SHALL be treated as planned rest between phases and SHALL NOT be days of the phase.

#### Scenario: Gap of one week
- **GIVEN** a program with phases "Base" and "Peak"
- **WHEN** the user sets a gap of 7 days after "Base"
- **THEN** the program shows a 7-day break between "Base" and "Peak"
- **AND** "Base" keeps its own days unchanged

#### Scenario: Gap after a forever phase
- **GIVEN** the last phase repeats forever
- **WHEN** the user opens its phase settings
- **THEN** no gap setting is offered for that phase

### Requirement: A day is a rest day or holds one or more sessions
A new day SHALL hold one empty session (assumed). A day SHALL hold at most 5 sessions (assumed). Making a day a rest day SHALL remove its sessions with undo. Turning a rest day into a training day SHALL give it one empty session.

#### Scenario: Make a day a rest day
- **GIVEN** Day 2 has the session "Legs" with 6 exercise blocks
- **WHEN** the user makes Day 2 a rest day
- **THEN** Day 2 is shown as "Rest"
- **AND** an undo snackbar is shown, and Undo brings "Legs" back with all its blocks

#### Scenario: Add a second session
- **GIVEN** Day 1 has the session "Run"
- **WHEN** the user adds a session to Day 1
- **THEN** Day 1 has two sessions, "Run" first

#### Scenario: Session limit
- **GIVEN** Day 1 has 5 sessions
- **WHEN** the user looks for the add-session action on Day 1
- **THEN** it is not offered

### Requirement: A session can have a time of day
Each session SHALL have an optional time of day, shown in the region's time format (for example "07.00" for da-DK and "7:00 AM" for en-US). Sessions without a time SHALL be shown in their list order. Setting a time SHALL NOT reorder sessions by itself (assumed).

#### Scenario: Morning run and evening lift
- **GIVEN** Day 1 has the sessions "Run" and "Lift"
- **WHEN** the user sets "Run" to seven in the morning and "Lift" to half past six in the evening on a da-DK device
- **THEN** Day 1 shows "Run" with "07.00" and "Lift" with "18.30"
- **AND** on an en-US device the times show as "7:00 AM" and "6:30 PM"

#### Scenario: Clear a time
- **GIVEN** "Run" has a time of day
- **WHEN** the user clears the time
- **THEN** "Run" is shown without a time

### Requirement: An exercise block plans one exercise with an equipment option
An exercise block SHALL refer to one exercise and one of that exercise's equipment options (the planned equipment) and MAY have notes of up to 1,000 characters (assumed). A new block SHALL use the equipment option chosen with the exercise. Changing the exercise SHALL keep the number of sets and keep each set's targets that the new exercise also records.

#### Scenario: Add Chest Press
- **GIVEN** Chest Press has the options Barbell and Dumbbell
- **WHEN** the user adds Dumbbell Chest Press to a session
- **THEN** the new block plans Chest Press with Dumbbell
- **AND** it has 3 working sets (assumed default)

#### Scenario: Swap to an exercise with another tracking type
- **GIVEN** a block plans Chest Press with 3 sets of 8 × 60 kg
- **WHEN** the user swaps the exercise to Plank (Duration)
- **THEN** the block plans Plank with 3 sets with no reps or weight and an empty time target

#### Scenario: Planned option removed later
- **GIVEN** a block plans Chest Press with Dumbbell
- **WHEN** the Dumbbell option is archived or deleted on Chest Press
- **THEN** the block shows Chest Press with its first live option instead
- **BUT** nothing in the stored block changes until the user edits it

### Requirement: Set targets follow the exercise's tracking type
Each set SHALL carry only the targets its exercise's tracking type records: Reps × Weight (reps, weight), Reps (reps), Duration (time), Distance (distance), Distance + Duration (distance, time), Weight + Distance (weight, distance). Every target SHALL be optional, so a set can be planned as "8 reps" without a weight. Weight SHALL follow the planned option's weight-entry convention.

#### Scenario: Reps without a weight
- **GIVEN** a block plans Chest Press
- **WHEN** the user sets 8 reps and leaves the weight empty
- **THEN** the set is stored as 8 reps with no weight target

#### Scenario: Assisted pull-up
- **GIVEN** a block plans Pull-Up with the Machine (assisted) option
- **WHEN** the user enters 20 kg as the weight target
- **THEN** the target is stored as 20 kg of assistance

#### Scenario: Running targets
- **GIVEN** a block plans Running (Distance + Duration)
- **WHEN** the user plans 5 km in 25:00
- **THEN** the set is stored with a distance of 5,000 m and a time of 1,500 s

### Requirement: Warm-up sets are kept apart from working sets
A block SHALL have zero or more warm-up sets and one or more working sets (assumed: at least one working set). Warm-up sets SHALL come before working sets and SHALL be marked as warm-up in the plan, so later features never count them for records, progression or "completed in full". A block SHALL have at most 50 sets in total.

#### Scenario: Add a warm-up
- **GIVEN** a block with 3 working sets of 8 × 60 kg
- **WHEN** the user adds a warm-up set of 10 × 40 kg
- **THEN** the block has 1 warm-up set followed by 3 working sets
- **AND** the warm-up set is marked as warm-up

#### Scenario: Last working set cannot be removed
- **GIVEN** a block with 1 warm-up set and 1 working set
- **WHEN** the user looks for the remove action on the working set
- **THEN** it is not offered

### Requirement: A set can override its cooldown
Each set SHALL follow its exercise's cooldown by default (90 s unless the exercise says otherwise) and MAY override it with 0 s to 10 min in 5 s steps. Changing the exercise's cooldown later SHALL change every set that follows it and SHALL NOT change overridden sets.

#### Scenario: Longer rest after the heaviest set
- **GIVEN** Chest Press has a cooldown of 90 s and a block has 3 working sets
- **WHEN** the user overrides the cooldown of set 3 to 3:00
- **THEN** sets 1 and 2 rest 90 s and set 3 rests 3:00

#### Scenario: Exercise cooldown changes
- **GIVEN** set 3 overrides its cooldown to 3:00 and sets 1 and 2 follow the exercise
- **WHEN** the user changes Chest Press's cooldown to 2:00
- **THEN** sets 1 and 2 rest 2:00 and set 3 still rests 3:00

#### Scenario: Back to the default
- **GIVEN** set 3 overrides its cooldown
- **WHEN** the user chooses "Use exercise default"
- **THEN** set 3 follows the exercise's cooldown again

### Requirement: Plan values are validated
Input SHALL be accepted only within these rules (assumed): program name 1–60 characters; phase and session names 0–40 characters (empty shows "Phase N" or "Session N"); reps 1–1,000; weight 0–1,000 kg; time 1 s–24 h; distance above 0 up to 1,000 km; at most 20 phases, 60 days per phase, 40 blocks per session. Names SHALL be free of line breaks and control characters. Invalid input SHALL show an inline error and SHALL NOT be stored.

#### Scenario: Out-of-range reps
- **WHEN** the user enters 0 or 1,001 as reps
- **THEN** an inline error is shown
- **BUT** the stored reps target is unchanged

#### Scenario: Decimal weight in the region's format
- **GIVEN** the device region is da-DK and the weight unit is kg
- **WHEN** the user enters "62,5" as a weight target
- **THEN** 62.5 kg is stored

#### Scenario: Weight in pounds
- **GIVEN** the weight unit is lb
- **WHEN** the user enters 135 as a weight target
- **THEN** the target is stored as the kilogram equivalent and shown as 135 lb

#### Scenario: Name with a line break
- **WHEN** the user enters a program name containing a line break or only spaces
- **THEN** an inline error is shown and the name is not stored

### Requirement: A blank program can be created
"Start blank" SHALL ask for a program name and create a draft program with that name and one phase ("Once") with one day holding one empty session (assumed). Leaving before a valid name is confirmed SHALL store nothing.

#### Scenario: Create a blank program offline
- **GIVEN** the device is offline and the user is signed out
- **WHEN** the user chooses New program, Start blank, enters "My split" and confirms
- **THEN** a draft program "My split" with one phase, one day and one empty session is stored
- **AND** its editor opens

#### Scenario: Leave without a name
- **GIVEN** the user chose Start blank
- **WHEN** the user leaves without confirming a valid name
- **THEN** no program is stored

### Requirement: A program can be copied from one of the user's programs
"Copy one of mine" SHALL create a new draft program that is an independent deep copy of the chosen program, named "<name> (copy)" (assumed), keeping its credit. Later edits to either program SHALL NOT affect the other.

#### Scenario: Copy and edit
- **GIVEN** the user has the program "Strength"
- **WHEN** the user copies it and changes the copy's Day 1 to a rest day
- **THEN** a draft "Strength (copy)" exists with Day 1 as a rest day
- **BUT** "Strength" still has its original Day 1

### Requirement: Default programs are offered as a catalogue
Default programs from the default content SHALL be offered as a catalogue only while "Show default programs" is on. A default program SHALL be viewable but not editable, startable or deletable itself (assumed). Choosing it SHALL create the user's own draft copy, keeping its credit.

#### Scenario: Use the demo program
- **GIVEN** the default content has the demo program and "Show default programs" is on
- **WHEN** the user opens the catalogue, views the demo program and chooses "Use this program"
- **THEN** the user has a draft copy of the demo program with the same structure and credit
- **AND** the demo program in the catalogue is unchanged

#### Scenario: Default programs hidden
- **GIVEN** "Show default programs" is off
- **WHEN** the user opens New program
- **THEN** "From catalogue" is not offered
- **BUT** copies the user made earlier from the demo program are listed and work as before

#### Scenario: No default programs yet
- **GIVEN** the default content has no program
- **WHEN** the user opens New program
- **THEN** "From catalogue" is not offered

### Requirement: A copy of a default program gets a numbered name
The copy made from a default program by "Use this program" or "Start" SHALL be named "<name> (2)". If a live program of the user already has that name, the next free number SHALL be used ("(3)", "(4)" and so on). A long name SHALL be shortened so that the result stays within 60 characters.

#### Scenario: Name of the copy
- **GIVEN** the catalogue has the default program "Demo" and the user has no program "Demo (2)"
- **WHEN** the user chooses "Use this program" or "Start" on "Demo"
- **THEN** the copy is named "Demo (2)"

#### Scenario: Name already taken
- **GIVEN** the user has the live programs "Demo (2)" and "Demo (3)"
- **WHEN** the user chooses "Use this program" or "Start" on "Demo"
- **THEN** the copy is named "Demo (4)"

#### Scenario: Long name
- **GIVEN** a default program whose name has 60 characters
- **WHEN** the user chooses "Use this program"
- **THEN** the copy's name is the shortened name followed by " (2)" and has at most 60 characters

### Requirement: Programs have a lifecycle of draft, active and completed
A new, copied or imported program SHALL be a draft. Start SHALL make a draft active. A program that runs for a fixed length SHALL become completed when it ends (detected by scheduling, assumed). A completed program SHALL keep its plan and history and stay editable. Several programs SHALL be allowed to be active at the same time.

#### Scenario: Start a draft
- **GIVEN** the draft program "Strength"
- **WHEN** the user taps Start
- **THEN** "Strength" is active
- **AND** it is listed under Active

#### Scenario: Two active programs
- **GIVEN** "Strength" is active
- **WHEN** the user starts the draft "Running"
- **THEN** both "Strength" and "Running" are active

#### Scenario: Program ends
- **GIVEN** "Strength" is active and has no phase that repeats forever
- **WHEN** its end is reached
- **THEN** "Strength" is completed and listed under Completed

#### Scenario: Forever program never completes on its own
- **GIVEN** the last phase of "Running" repeats forever
- **WHEN** time passes
- **THEN** "Running" stays active

### Requirement: Start hands over to scheduling
Starting a program SHALL hand over to scheduling to choose the start date once `scheduling-calendar` exists (assumed). Until then, Start SHALL only make the program active.

#### Scenario: Start before scheduling exists
- **GIVEN** the calendar is not built yet
- **WHEN** the user taps Start on a draft
- **THEN** the program becomes active without asking for a date

#### Scenario: Default program started in one step
- **GIVEN** the catalogue shows the demo program
- **WHEN** the user taps Start on it
- **THEN** a copy of the demo program is created and started

### Requirement: A completed program can be restarted
A completed program SHALL offer Restart, which SHALL make it active again from its first phase (start date per scheduling, assumed). Workout history from earlier runs SHALL be kept unchanged.

#### Scenario: Restart
- **GIVEN** "Strength" is completed
- **WHEN** the user taps Restart
- **THEN** "Strength" is active again
- **AND** workouts logged in the earlier run are unchanged

### Requirement: Plan edits never change the past
Plans SHALL stay editable at all times, including active and completed programs. Editing or deleting any part of a plan SHALL NOT change any workout already logged or a workout in progress: a started workout keeps the plan it started with (the copy is taken by workout logging).

#### Scenario: Edit after a logged workout
- **GIVEN** the user logged "Push" with 3 × 8 @ 60 kg last week
- **WHEN** the user changes "Push" to 4 × 10 @ 55 kg
- **THEN** last week's workout still shows 3 × 8 @ 60 kg as its plan

#### Scenario: Edit while a workout runs
- **GIVEN** a workout of "Push" is in progress
- **WHEN** the user changes "Push" in the editor on the same or another device
- **THEN** the running workout keeps the targets it started with

### Requirement: Edits to an active program reach future sessions
Edits to an active program SHALL apply to its future sessions as soon as possible. Work caused by an edit SHALL never make a running workout stutter; any update that could SHALL wait until the workout ends (assumed: scheduling and workout logging defer their recalculation).

#### Scenario: Next session uses the edit
- **GIVEN** "Strength" is active and its next session is "Pull" tomorrow
- **WHEN** the user adds Lat Pulldown to "Pull" today
- **THEN** tomorrow's "Pull" plans Lat Pulldown

### Requirement: A program can be deleted with undo
A program SHALL be deletable in any state, with all its phases, days, sessions, blocks and sets, using an undo snackbar instead of a confirmation dialog. Undo SHALL bring the whole program back unchanged. Logged workouts SHALL stay.

#### Scenario: Delete and undo
- **GIVEN** the program "Strength" with 3 phases
- **WHEN** the user deletes "Strength" and taps Undo
- **THEN** "Strength" is back with all its phases, days, sessions, blocks and sets

#### Scenario: Delete an active program
- **GIVEN** "Strength" is active and has logged workouts
- **WHEN** the user deletes "Strength" and does not undo
- **THEN** "Strength" is gone from Programs
- **BUT** its logged workouts remain in history

### Requirement: Exercises used by a program are protected
An exercise that a block of any live program plans (catalogue programs included, assumed) SHALL count as referenced: it SHALL only be archivable, not deletable, and its tracking type SHALL be locked. When no live program plans it any more, the protection from programs SHALL end.

#### Scenario: Used exercise can only be archived
- **GIVEN** the custom exercise "Landmine Press" is planned in "Strength"
- **WHEN** the user opens its row actions in the Exercises tab
- **THEN** Archive is offered and Delete is not
- **AND** its tracking type is shown as locked

#### Scenario: Protection ends with the last block
- **GIVEN** "Landmine Press" is planned only in one block of "Strength" and has no logs
- **WHEN** the user removes that block
- **THEN** "Landmine Press" can be deleted again

### Requirement: Programs carry author credit
A program SHALL keep the author credit it was imported or copied with. A program the user created blank SHALL have no stored credit. The credit SHALL be shown on the program as "By <name>". It SHALL stay when the user edits the program (assumed).

#### Scenario: Imported program shows its credit
- **GIVEN** the user imports a program file credited to "Alice"
- **WHEN** the user opens the program
- **THEN** "By Alice" is shown

#### Scenario: Own program has no credit line
- **GIVEN** the user created "My split" blank
- **WHEN** the user opens it
- **THEN** no credit line is shown

### Requirement: Programs, phases, sessions and exercise blocks can be shared as files
The user SHALL be able to share a program, a phase, a session or an exercise block as a Denz file through the share sheet, offline. Only a program file SHALL carry a credit: its stored credit, or else the user's display name if set (assumed). Files SHALL contain no logs, ids, times or other personal data, and SHALL carry exercises, equipment, variations and muscle groups they use.

#### Scenario: Share a program offline
- **GIVEN** the device is offline, the user's display name is "Aron" and "My split" has no stored credit
- **WHEN** the user shares "My split"
- **THEN** the share sheet opens with a file containing "My split", its structure, the exercises it uses and the credit "Aron"
- **BUT** the file contains no workout logs

#### Scenario: Share a session
- **WHEN** the user shares the session "Push"
- **THEN** the file contains "Push" with its blocks and sets
- **AND** it carries no credit

#### Scenario: No display name
- **GIVEN** the user has no display name and "My split" has no stored credit
- **WHEN** the user shares "My split"
- **THEN** the file carries no credit

### Requirement: Shared plan files can be imported
Opening a valid program, phase, session or exercise block file SHALL show the import preview with counts, for example "adds 3 phases, 24 sessions, 2 new exercises", and the credit for programs. Saving SHALL add an independent copy, reuse the user's default exercises, and never change existing items. Imported programs SHALL be drafts.

#### Scenario: Import a program offline
- **GIVEN** the device is offline and signed out
- **WHEN** the user opens a program file "Hypertrophy" with 3 phases and 24 sessions using the default Chest Press and 2 custom exercises
- **THEN** the preview says it adds 3 phases, 24 sessions and 2 new exercises and shows the credit
- **AND** after Import a draft "Hypertrophy" exists whose Chest Press blocks use the user's existing Chest Press

#### Scenario: Import into a chosen place
- **GIVEN** the user is editing the session "Push"
- **WHEN** the user chooses "Add from file" and imports an exercise block file
- **THEN** the block is added at the end of "Push"

#### Scenario: Undo an import
- **GIVEN** the user just imported "Hypertrophy"
- **WHEN** the user taps Undo
- **THEN** "Hypertrophy" and the exercises the import created are removed

### Requirement: Plan files opened without a target become a new draft program
A phase, session or exercise block file opened from another app or from Profile's import SHALL be saved as a new draft program that holds it (assumed): a phase becomes a single-phase program; a session becomes a program with one day; a block becomes a program with one session. Inside the editor, "Add from file" SHALL place the unit where the user chose.

#### Scenario: Session file opened from Files
- **WHEN** the user opens a session file "Push" from another app and taps Import
- **THEN** a draft program "Push" with one phase and one day holding the session "Push" is added

#### Scenario: Wrong kind for the chosen place
- **GIVEN** the user chose "Add from file" on a session
- **WHEN** the user picks a program file
- **THEN** the import is refused with a message that this file cannot be added here
- **BUT** nothing is saved

### Requirement: Plan files are checked strictly
Plan files SHALL pass every check of the shared format before anything is saved. Each item SHALL belong to exactly one parent, each block's sets SHALL fit its exercise's tracking type, and the plan limits and value rules SHALL hold. Any violation SHALL refuse the whole file with a reason, and nothing SHALL be saved.

#### Scenario: Session used twice
- **WHEN** the user opens a program file in which two days refer to the same session item
- **THEN** the import is refused as invalid

#### Scenario: Too many phases
- **WHEN** the user opens a program file with 21 phases
- **THEN** the import is refused with a reason that the file has too much content

#### Scenario: Targets that do not fit
- **WHEN** the user opens a session file whose Plank block has a set with reps and weight
- **THEN** the import is refused as invalid

### Requirement: Files from earlier format versions still import
Adding plan units SHALL raise the shared format's version. Files written in any earlier version SHALL still import as before, and an app that only knows an earlier version SHALL refuse new files with the "update the app" message.

#### Scenario: Earlier exercise file
- **GIVEN** an exercise file written by the earlier format version
- **WHEN** the user imports it
- **THEN** it imports with the same result as before this change

#### Scenario: Earlier exercise block file
- **GIVEN** an exercise block file written by the earlier format version
- **WHEN** the user imports it
- **THEN** it is imported as a new draft program holding the block

#### Scenario: Older app opens a new program file
- **GIVEN** a device with an app version from before this change
- **WHEN** the user opens a program file written by this version
- **THEN** the import is refused with the "update the app" message
- **BUT** nothing is saved

### Requirement: The demo program joins the default content when provided
The owner's demo program SHALL be added to the default content when the owner provides it, like other default items: added once, never duplicated, and never brought back after the user hides default programs. Until it exists, the app SHALL ship without default programs and SHALL work without them.

#### Scenario: App update adds the demo program
- **GIVEN** an app version without default programs is installed
- **WHEN** the user updates to a version whose default content has the demo program
- **THEN** the demo program appears in the catalogue once

#### Scenario: Restarting does not duplicate it
- **GIVEN** the demo program is in the catalogue
- **WHEN** the app is restarted or a second signed-in device syncs
- **THEN** the catalogue shows it once

### Requirement: Plan data syncs with the account
When signed in, programs and all their phases, days, sessions, blocks, sets, lifecycle states and deletions SHALL sync between the user's devices in the background. Edits to different fields SHALL both be kept, the later edit of one field SHALL win, and a deletion SHALL win over a concurrent edit. Untouched default programs SHALL NOT be uploaded. Estimated durations, gym support and the current phase SHALL NOT sync.

#### Scenario: Built on the tablet, used on the phone
- **GIVEN** the user is signed in on a phone and a tablet
- **WHEN** the user builds "Strength" on the tablet and both devices sync
- **THEN** the phone shows "Strength" with the same structure and targets

#### Scenario: Different sets edited offline on two devices
- **GIVEN** both devices are offline
- **WHEN** the phone changes set 1 of a block to 10 reps and the tablet changes set 3 to 70 kg, and both sync
- **THEN** both devices show set 1 with 10 reps and set 3 with 70 kg

#### Scenario: Phase deleted while edited elsewhere
- **GIVEN** both devices are offline
- **WHEN** the phone deletes the phase "Peak" and the tablet changes a set inside "Peak", and both sync
- **THEN** "Peak" is deleted on both devices

#### Scenario: Concurrent reorder
- **GIVEN** both devices are offline
- **WHEN** each device moves a different day of the same phase, and both sync
- **THEN** both devices show the same day order

#### Scenario: Signed out stays local
- **GIVEN** the user is signed out
- **WHEN** the user creates, edits and deletes programs
- **THEN** all changes stay on the device and are uploaded after a later sign-in

### Requirement: Plan data from storage, files or sync is treated as untrusted
Plan data that breaks the rules SHALL NOT crash the app or change meaning. Items whose parent is missing or deleted SHALL be hidden. A block whose exercise is missing SHALL show "Missing exercise" with a swap action. Unknown codes SHALL be kept and shown read-only. Target values out of range SHALL be shown as stored but not used for estimates, and over-long names SHALL be cut with an ellipsis.

#### Scenario: Set arrives before its block
- **GIVEN** a sync brings in a set whose block has not arrived yet
- **WHEN** the user opens the session
- **THEN** the set is not shown until its block arrives

#### Scenario: Unknown set kind from a newer app
- **GIVEN** a sync brings in a set with a kind this app version does not know
- **WHEN** the user opens its block
- **THEN** the set is shown read-only
- **AND** editing other sets never changes that set's kind

### Requirement: Stored plan settings outside their ranges are shown safely
A stored time of day that is impossible SHALL be hidden. A stored gap, repeat count or cooldown outside its range SHALL be brought into range for display. The stored value SHALL stay unchanged until the user edits it.

#### Scenario: Impossible time of day
- **GIVEN** a stored session "Run" has a time of day of 1,500 minutes after midnight
- **WHEN** the user opens the program
- **THEN** "Run" is shown without a time

#### Scenario: Phase settings and cooldown outside their ranges
- **GIVEN** a stored phase has a gap of 500 days and repeats 500 times, and a stored set has a cooldown of 900 s
- **WHEN** the user opens the phase's settings and the set's block
- **THEN** the gap shows 90 days, the repeat count 99 and the cooldown 10:00
- **BUT** the stored values are unchanged

### Requirement: Plans work offline and signed out
Creating, editing, reordering, duplicating, deleting, starting, sharing and importing programs SHALL work with no network and without sign-in, and SHALL never show a network message.

#### Scenario: Full editing in airplane mode
- **GIVEN** the device is in airplane mode and the user is signed out
- **WHEN** the user creates a program, adds phases, days, sessions and blocks, reorders days and starts the program
- **THEN** every change is stored and shown at once
- **AND** no network message is shown

# plan-editor Specification

## Purpose

Defines how users build and change programs in Plan > Programs on phones and tablets: the Programs tab, the program screen with its phase timeline, days, sessions, exercise blocks and sets, with depth layers from "pick and start" to per-set detail, autosave and undo, and smooth performance for large programs.

## Requirements

### Requirement: The Programs tab lists the user's programs by lifecycle
The Plan > Programs tab SHALL replace the Programs placeholder. It SHALL list the user's programs in the groups Active, Drafts and Completed (empty groups hidden), each sorted by name (assumed). Each row SHALL show the name, a lifecycle pill and a short summary (phases, or days for a single-phase program). "New program" SHALL be pinned in the thumb zone. Tapping a row SHALL open the program.

#### Scenario: Programs grouped
- **GIVEN** the user has the active "Strength", the draft "Running" and the completed "Base 2025"
- **WHEN** the user opens the Programs tab
- **THEN** "Strength" is under Active, "Running" under Drafts and "Base 2025" under Completed
- **AND** "New program" is pinned at the bottom

#### Scenario: Pill explains itself
- **WHEN** the user taps the Active pill on "Strength"
- **THEN** a short explanation of what active means is shown
- **BUT** a long-press shows only the pill's name

#### Scenario: Tab state is kept
- **GIVEN** the user scrolled the Programs list
- **WHEN** the user switches to the Exercises tab and back
- **THEN** the Programs list is at the same scroll position

### Requirement: The empty Programs tab leads to a first program
When the user has no programs, the Programs tab SHALL show the catalogue's default programs (if any are shown) with a one-tap Start on each, and a "Start blank" action, so a novice can start training in two taps.

#### Scenario: Novice starts the demo program
- **GIVEN** the user has no programs and the catalogue shows the demo program
- **WHEN** the user taps Start on the demo program
- **THEN** an active copy of the demo program is listed under Active

#### Scenario: Nothing in the catalogue
- **GIVEN** the user has no programs and no default program is shown
- **WHEN** the user opens the Programs tab
- **THEN** a short empty-state text and "Start blank" are shown

### Requirement: New program offers four ways to start
"New program" SHALL offer: From catalogue (only while a default program is shown), Copy one of mine (only when the user has a program), Import file (opens the system file picker), and Start blank.

#### Scenario: All four ways
- **GIVEN** the catalogue shows the demo program and the user has the program "Strength"
- **WHEN** the user taps New program
- **THEN** From catalogue, Copy one of mine, Import file and Start blank are offered

#### Scenario: Import file
- **WHEN** the user chooses Import file and picks a program file
- **THEN** the import preview for that file is shown

### Requirement: A program can be renamed
The program screen SHALL show a "Program name" field at the top for the user's own programs. A valid name SHALL be stored automatically without a Save action, under the same rules as every other program name (1–60 characters, no line breaks or control characters). An invalid name SHALL show an inline error and SHALL NOT be stored. The read-only preview of a default program SHALL NOT show the field.

#### Scenario: Rename a program
- **GIVEN** the user opened the own program "Strength"
- **WHEN** the user changes the "Program name" field to "Strength 2027"
- **THEN** the program is stored as "Strength 2027" without a Save action
- **AND** the top bar and the Programs tab show "Strength 2027"

#### Scenario: Invalid name
- **GIVEN** the user opened the own program "Strength"
- **WHEN** the user clears the "Program name" field or enters more than 60 characters
- **THEN** an inline error is shown
- **BUT** the stored name is unchanged

#### Scenario: Default program preview
- **WHEN** the user opens a default program from the catalogue
- **THEN** its name is shown in the top bar
- **BUT** no "Program name" field is shown

### Requirement: The program screen shows a phase timeline
A program with two or more phases SHALL show a timeline at the top: one segment per phase in order, sized by its length, with gaps shown as breaks, a "repeats forever" phase shown open-ended, and the current phase marked. Tapping a segment SHALL scroll to and open that phase.

#### Scenario: Timeline of three phases
- **GIVEN** "Strength" has "Base" (7 days × 4), a 7-day gap, "Build" (7 days × 3) and "Peak" (forever)
- **WHEN** the user opens "Strength"
- **THEN** the timeline shows "Base", a break, "Build" and an open-ended "Peak"

#### Scenario: Tap a segment
- **WHEN** the user taps "Build" in the timeline
- **THEN** the list scrolls to "Build" and opens it

#### Scenario: Timeline described for TalkBack
- **WHEN** TalkBack focuses the timeline
- **THEN** it reads each phase with its length, the gaps and which phase is current

### Requirement: Phases are folded and the current phase opens by itself
Phases SHALL be shown as folded sections that the user can open and close. When a program opens, the current phase SHALL be open and the others folded. Until scheduling exists, the current phase of an active program SHALL be its first phase (assumed), and a draft or completed program SHALL open its first phase. The open and closed state SHALL be kept while the user stays in the program.

#### Scenario: Open on the current phase
- **GIVEN** "Strength" has three phases and its current phase is "Base"
- **WHEN** the user opens "Strength"
- **THEN** "Base" is open and "Build" and "Peak" are folded

#### Scenario: Folded phase summary
- **WHEN** "Build" is folded
- **THEN** its header shows its name, length, number of training days and gap

### Requirement: Long programs scroll as one list without pagination
The program screen SHALL show the whole program as one continuous scrolling list with no pages or "load more", and SHALL stay smooth for large programs.

#### Scenario: Large program
- **GIVEN** a program with 3 phases × 7 days × 3 sessions × 10 blocks × 6 sets, all phases open
- **WHEN** the user scrolls from the first day to the last
- **THEN** every day is reachable in one list without a page control or loading indicator

### Requirement: A single-phase program hides the phase layer
A program with exactly one phase SHALL be shown without a timeline or phase header: its days are listed directly, and the phase's length and gap settings appear as program settings. Adding a second phase SHALL show the phase layer.

#### Scenario: Feels like a routine
- **GIVEN** "My split" has one phase with 4 days
- **WHEN** the user opens "My split"
- **THEN** the 4 days are listed directly with no timeline and no phase header

#### Scenario: Add a phase
- **GIVEN** "My split" has one phase
- **WHEN** the user chooses Add phase
- **THEN** the timeline and both phase headers appear
- **AND** the existing days are in the first phase

### Requirement: Phase settings are edited in place
A phase's settings SHALL offer its name, length (Once, Repeat N times, Repeat forever where allowed) and gap after it, saved as the user changes them.

#### Scenario: Change length
- **WHEN** the user opens the settings of "Base" and chooses Repeat 4 times
- **THEN** the phase header and timeline show "Base" repeating 4 times at once

### Requirement: Phases can be added, reordered, duplicated and deleted
The user SHALL be able to add a phase at the end, reorder phases, duplicate a phase (inserted after it, with all its days, sessions, blocks and sets) and delete a phase (with undo) except the last remaining one.

#### Scenario: Duplicate a phase
- **GIVEN** the phase "Base" with 7 days
- **WHEN** the user duplicates "Base"
- **THEN** a copy "Base (copy)" (assumed name) with the same 7 days follows "Base"

#### Scenario: Delete with undo
- **WHEN** the user deletes "Build" and taps Undo
- **THEN** "Build" is back in its place with all its content

### Requirement: Days can be added, reordered by drag, duplicated and deleted
Within a phase the user SHALL be able to add a day at the end, drag a day to a new position, duplicate a day (inserted after it) and delete a day (with undo) except the last day of the phase. Days SHALL be labelled by position ("Day 1", "Day 2"), and the labels SHALL follow the new order.

#### Scenario: Drag a day
- **GIVEN** "Base" has Day 1 "Push", Day 2 "Pull" and Day 3 "Legs"
- **WHEN** the user drags "Legs" to the top
- **THEN** the days are Day 1 "Legs", Day 2 "Push", Day 3 "Pull"

#### Scenario: Duplicate a day
- **WHEN** the user duplicates Day 1 "Push"
- **THEN** a new Day 2 with a copy of "Push" follows it and the later days move down

#### Scenario: Drag cancelled
- **WHEN** the user starts dragging a day and releases it at its starting position
- **THEN** the order is unchanged and nothing is stored

### Requirement: Reordering works without dragging
Every reorderable item (phase, day, session, exercise block) SHALL also offer Move up and Move down actions in its item actions and as TalkBack actions, so reordering never requires a drag gesture.

#### Scenario: Move with TalkBack
- **GIVEN** TalkBack is on and focuses Day 3
- **WHEN** the user picks the "Move up" action
- **THEN** it becomes Day 2 and TalkBack announces its new position

### Requirement: Days can be made rest days in the editor
Each day SHALL offer "Rest day" and "Training day" actions. A rest day SHALL be shown as a compact "Rest" row.

#### Scenario: Toggle rest
- **WHEN** the user makes Day 4 a rest day
- **THEN** Day 4 shows as "Rest" and an undo snackbar is shown

### Requirement: Sessions are managed inside days
Each training day SHALL list its sessions with name, optional time, block count and estimated duration. The user SHALL be able to add a session, set or clear its time with the system time picker, rename, reorder, duplicate and delete it (with undo), keeping at least one session on a training day.

#### Scenario: Second session with a time
- **GIVEN** the device region is da-DK
- **WHEN** the user adds a session "Run" to Day 1 and sets its time to seven in the morning
- **THEN** Day 1 lists "Run" with the time "07.00", its block count and estimated duration

#### Scenario: Delete the only session
- **GIVEN** Day 1 has one session
- **WHEN** the user looks for its delete action
- **THEN** it is not offered, and "Rest day" is offered instead

### Requirement: The session screen shows each block as one summary line
Opening a session SHALL show its blocks in order, each with the exercise's full name with its planned equipment and a set summary such as "3 × 8 @ 60 kg", "+1 warm-up", "4 sets · 10/8/8/6 @ 60–70 kg" for customised sets, or "3 × 0:45" for a timed exercise. Weights SHALL be shown in the user's unit and region format.

#### Scenario: Same for all sets
- **GIVEN** a block plans Chest Press with Barbell, 1 warm-up and 3 working sets of 8 × 60 kg
- **WHEN** the user opens the session
- **THEN** the block reads "Barbell Chest Press" with "3 × 8 @ 60 kg · +1 warm-up"

#### Scenario: Pounds on a da-DK device
- **GIVEN** the weight unit is lb, the region is da-DK and a block has 3 × 5 @ 102.5 lb
- **WHEN** the user opens the session
- **THEN** the line reads "3 × 5 @ 102,5 lb"

### Requirement: Numbers are edited inline on the summary line
Tapping the sets, reps or weight in a "same for all sets" summary SHALL edit that number in place, with steppers and typed input in the region's decimal format, applying to all working sets. Valid values SHALL be saved without a Save action. Invalid values SHALL show an inline error and SHALL NOT be stored.

#### Scenario: 3 × 8 to 4 × 10
- **GIVEN** a block with 3 × 8 @ 60 kg
- **WHEN** the user taps "3" and sets 4, then taps "8" and sets 10
- **THEN** the block has 4 working sets of 10 × 60 kg

#### Scenario: Customised block
- **GIVEN** a block whose sets are customised
- **WHEN** the user taps its summary
- **THEN** the block editor opens instead of inline editing

### Requirement: Exercises are added with a picker that respects default visibility
"+ Exercise" on a session SHALL open the searchable exercise picker of `exercise-library`, which lists exercises with their equipment, leaving default exercises out while "Show default exercises" is off. Choosing one SHALL add a block with that exercise and equipment at the end of the session. The picker SHALL offer creating a new custom exercise.

#### Scenario: Pick Chest Press
- **WHEN** the user taps + Exercise, searches "bench" and picks Dumbbell Chest Press
- **THEN** a block that plans Chest Press with Dumbbell is added at the end of the session

#### Scenario: Default exercises hidden
- **GIVEN** "Show default exercises" is off
- **WHEN** the user opens the picker
- **THEN** only the user's own exercises are listed
- **AND** a note with a "Show" action explains that defaults are hidden

#### Scenario: Create from the picker
- **WHEN** the user searches "Landmine Press", finds nothing and chooses to create it
- **THEN** the exercise editor opens with that movement, and after the user adds Barbell and closes it, Barbell Landmine Press is added as a block

### Requirement: A block's exercise can be swapped
Each block SHALL offer Swap exercise, which opens the same picker and replaces the block's exercise and planned equipment in the plan, with undo.

#### Scenario: Swap and undo
- **GIVEN** a block plans Chest Press
- **WHEN** the user swaps it to Overhead Press and taps Undo
- **THEN** the block plans Chest Press again with its previous sets

### Requirement: Sessions show an estimated duration
Each session SHALL show an estimated duration, rounded up to whole minutes ("~45 min"), computed from its sets (proposed default, assumed): 40 s per set for reps-based targets, the time target for timed sets, 10 min per km for distance-only sets, plus each set's cooldown except after the session's last set. The estimate SHALL update as the session changes.

#### Scenario: Estimate for a simple session
- **GIVEN** a session with one block of 3 sets × 8 reps and a 90 s cooldown
- **WHEN** the user opens the day
- **THEN** the session shows "~5 min" (3 × 40 s + 2 × 90 s = 300 s)

#### Scenario: Remainder rounds up
- **GIVEN** a session with one block of 3 sets × 8 reps and a 100 s cooldown
- **WHEN** the user opens the day
- **THEN** the session shows "~6 min" (3 × 40 s + 2 × 100 s = 320 s)

#### Scenario: Estimate updates
- **WHEN** the user adds a working set to a block
- **THEN** the session's estimated duration updates at once

### Requirement: The block editor edits all sets the same way by default
The block editor SHALL show the exercise, planned equipment, notes, warm-up sets and a "same for all sets" working section with number of sets and one row of targets applied to every working set, plus "Customise each set".

#### Scenario: Same for all
- **GIVEN** a block with 3 × 8 @ 60 kg
- **WHEN** the user sets the weight to 62.5 kg in the block editor
- **THEN** all 3 working sets plan 62.5 kg

### Requirement: Each set can be customised
"Customise each set" SHALL show one row per working set with its own targets and cooldown. Adding a set SHALL copy the last set's values. "Same for all sets" SHALL turn customised sets back into equal sets using the first working set's values, with undo.

#### Scenario: Pyramid
- **WHEN** the user chooses Customise each set and sets reps 10, 8, 8, 6 with weights 60, 65, 65, 70 kg
- **THEN** the summary reads "4 sets · 10/8/8/6 @ 60–70 kg"

#### Scenario: Back to same for all
- **GIVEN** the pyramid above
- **WHEN** the user chooses Same for all sets
- **THEN** all 4 working sets plan 10 × 60 kg
- **AND** an undo snackbar is shown, and Undo restores the pyramid

### Requirement: Warm-up sets are edited separately
The block editor SHALL show warm-up sets in their own section above working sets, each set with its own targets, with "Add warm-up" and a remove action per warm-up. The summary line SHALL show warm-ups only as a count.

#### Scenario: Two warm-ups
- **WHEN** the user adds warm-ups of 10 × 20 kg and 5 × 40 kg to a 3 × 8 @ 60 kg block
- **THEN** the editor shows both warm-ups above the working sets
- **AND** the summary reads "3 × 8 @ 60 kg · +2 warm-up"

### Requirement: The planned equipment is chosen per block
The block editor SHALL show the exercise's live equipment options as one-tap choices, with the planned one selected. Changing it SHALL keep the targets and update the name and the weight convention shown.

#### Scenario: Barbell to Dumbbell
- **GIVEN** a Chest Press block plans Barbell with 60 kg
- **WHEN** the user picks Dumbbell
- **THEN** the block is shown as Dumbbell Chest Press with 60 kg per hand

### Requirement: Cooldowns can be overridden per set in the editor
Each working and warm-up set row SHALL show its cooldown, marked when it follows the exercise default, and offer a duration stepper (5 s steps) and "Use exercise default". In "same for all sets" mode one cooldown SHALL apply to all working sets.

#### Scenario: Override in same-for-all mode
- **GIVEN** a same-for-all block whose exercise cooldown is 90 s
- **WHEN** the user sets the cooldown to 2:00
- **THEN** all working sets rest 2:00 and are marked as overridden

### Requirement: Blocks can be reordered, duplicated and removed
Within a session the user SHALL be able to drag blocks into a new order, duplicate a block (inserted after it) and remove a block with undo.

#### Scenario: Remove with undo
- **WHEN** the user removes the Chest Press block and taps Undo
- **THEN** the block is back in its place with its sets

### Requirement: The program shows which gyms support it
The program screen SHALL show, for every gym, whether all equipment the program plans is available, for example "[ok] Central" and "[!] Home missing Cable, Barbell". It SHALL be information only, never block anything, and update when the plan or gyms change. Tapping a gym's pill SHALL explain what is missing.

#### Scenario: Missing equipment at home
- **GIVEN** "Strength" plans Barbell, Dumbbell and Cable, "Central" has everything and "Home" lacks Cable and Barbell
- **WHEN** the user opens "Strength"
- **THEN** it shows "Central" as supported and "Home" missing Cable and Barbell, each with icon and text

#### Scenario: Plan change updates support
- **WHEN** the user swaps the only Cable exercise to a Dumbbell exercise
- **THEN** "Home" now shows only Barbell as missing

### Requirement: Default programs open as a read-only preview
A catalogue program SHALL open in the same program screen without edit actions, with its credit, "Use this program" and "Start" in the thumb zone.

#### Scenario: Preview
- **WHEN** the user opens the demo program from the catalogue
- **THEN** its phases, days and sessions are shown without edit, drag or delete actions
- **AND** "Use this program" and "Start" are pinned at the bottom

### Requirement: Program actions follow the lifecycle
The program screen's pinned primary action SHALL be Start for a draft and Restart for a completed program; an active program SHALL show no Start action (assumed). Share, Copy, Add phase and Delete SHALL be in the top bar's overflow.

#### Scenario: Draft
- **WHEN** the user opens the draft "Running"
- **THEN** Start is pinned at the bottom and Share, Copy, Add phase and Delete are in the overflow

#### Scenario: Completed
- **WHEN** the user opens the completed "Base 2025"
- **THEN** Restart is pinned at the bottom

### Requirement: Every edit saves automatically
Every valid change in the program editor SHALL be stored without a Save action and SHALL appear at once. Typed values SHALL be kept when the user leaves, rotates the device or the app is stopped by the system.

#### Scenario: Leave right after typing
- **WHEN** the user types 70 as a weight and immediately goes back
- **THEN** 70 kg is stored

#### Scenario: Process death
- **GIVEN** the user is editing a weight field
- **WHEN** the system stops the app in the background and the user returns
- **THEN** the editor shows the same session with the typed value

### Requirement: Structural changes can be undone
Deleting, removing, duplicating, reordering, making a rest day, swapping an exercise, switching set modes and changing a phase's length SHALL show an undo snackbar. Undo SHALL restore exactly the previous state. A newer change SHALL replace the snackbar and keep the earlier change. No confirmation dialog SHALL be shown for any editor action.

#### Scenario: Undo a reorder
- **WHEN** the user drags Day 3 to the top and taps Undo
- **THEN** the days are in their previous order

#### Scenario: Newer change replaces the snackbar
- **GIVEN** the undo snackbar for deleting Day 2 is shown
- **WHEN** the user removes a block
- **THEN** the snackbar offers undo for the block removal
- **AND** Day 2 stays deleted

#### Scenario: No dialogs
- **WHEN** the user deletes a whole program
- **THEN** no confirmation dialog is shown, only an undo snackbar

### Requirement: Tablets show the plan in panes
On windows at least 600 dp wide the editor SHALL show two panes: program structure and the selected session. On windows at least 1,200 dp wide (assumed) it SHALL show three panes: structure, session and the selected block's editor. Back SHALL close the rightmost detail first.

#### Scenario: Tab S9 landscape
- **GIVEN** the app runs on the Tab S9 in landscape
- **WHEN** the user opens "Strength", taps the session "Push" and taps its Chest Press block
- **THEN** the structure, "Push" and the Chest Press editor are shown side by side

#### Scenario: Rotate keeps the selection
- **GIVEN** the Tab S9 shows the Chest Press editor in the third pane
- **WHEN** the user rotates to portrait
- **THEN** "Push" is shown in the second pane and the Chest Press editor opens over it

### Requirement: Simple edits come first and detail is one step deeper
The editor SHALL show the simple layers first: lists of phases, days and sessions with summary lines and inline numbers. Per-set rows, cooldowns, phase gaps and session times SHALL be one tap deeper (block editor, phase settings, session actions). All layers SHALL edit the same plan.

#### Scenario: Detail edit visible in the simple view
- **GIVEN** the user set per-set weights in the block editor
- **WHEN** the user returns to the session screen
- **THEN** the summary line shows the customised sets

### Requirement: The editor is accessible
Every icon, pill, timeline segment, drag handle and stepper in the editor SHALL have a TalkBack description and touch targets of at least 48 dp. Screens SHALL work at 200% font scale without clipped or unreachable actions, and status SHALL never be shown by colour alone.

#### Scenario: 200% font scale
- **GIVEN** the font scale is 200%
- **WHEN** the user opens a session and its block editor on a phone
- **THEN** every summary line, value and pinned action can be read and reached

### Requirement: The editor stays fast for large programs
For a program of 3 phases × 7 days × 3 sessions × 10 blocks × 6 sets on the S25 Ultra (assumed targets): the program screen SHALL show content without a blocking spinner within 300 ms of opening; an edit SHALL show in the next frame; scrolling and dragging SHALL keep at least 95% of frames within the deadline with P99 at most 50 ms; storing an edit SHALL never run on the main thread.

#### Scenario: Open a large program
- **GIVEN** the large program above
- **WHEN** the user opens it
- **THEN** the program is shown without a loading spinner

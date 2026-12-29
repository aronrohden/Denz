# recovery-validation Specification

## Purpose

Checks training plans against each muscle group's recovery period, so users see when a plan, or a session moved at workout time, trains a muscle again before it has recovered. Users choose whether the app warns, refuses new conflicts, or stays silent.

## Requirements

### Requirement: Sessions are checked against muscle group recovery periods
The app SHALL check each session of a program against the recovery period of every muscle group its exercises work. A conflict SHALL exist when a session works a muscle group sooner after the previous session that worked the same group than the group's recovery period. Elapsed time equal to the recovery period SHALL be enough. A group with a 0 h recovery period SHALL never conflict. Each session SHALL be compared only with the previous session that worked the group.

#### Scenario: Chest on two days in a row
- **GIVEN** Chest has a 48 h recovery period
- **AND** a phase has Day 1 with Chest Press (Primary: Chest) and Day 2 with Push-Up (Primary: Chest)
- **WHEN** the recovery check runs
- **THEN** Day 2's session has a Chest conflict of 24 h out of 48 h
- **BUT** Day 1's session has no conflict

#### Scenario: Exactly enough recovery
- **GIVEN** Chest has a 48 h recovery period
- **AND** Chest is trained on Day 1 and Day 3 of a phase that runs once
- **WHEN** the recovery check runs
- **THEN** no Chest conflict is found

#### Scenario: Zero recovery period
- **GIVEN** Calves has a 0 h recovery period
- **AND** Calves is trained in two sessions on the same day
- **WHEN** the recovery check runs
- **THEN** no Calves conflict is found

#### Scenario: Only the previous session counts
- **GIVEN** Chest has a 48 h recovery period
- **AND** Chest is trained on Day 1, Day 2 and Day 3
- **WHEN** the recovery check runs
- **THEN** Day 2 has a Chest conflict of 24 h out of 48 h measured from Day 1
- **AND** Day 3 has a Chest conflict of 24 h out of 48 h measured from Day 2

### Requirement: Every muscle tag counts for recovery
Every muscle tag of an exercise SHALL count fully for the recovery check, whether Primary, Secondary or Tertiary. Tags on archived muscle groups SHALL count. Tags on deleted muscle groups SHALL NOT count. Exercises without muscle tags, and blocks whose exercise cannot be found, SHALL NOT be checked. Different muscle groups SHALL never conflict with each other.

#### Scenario: Tertiary tag counts fully
- **GIVEN** Triceps has a 48 h recovery period
- **AND** Day 1 has Chest Press with Triceps as its Tertiary tag and Day 2 has Triceps Pushdown (Primary: Triceps)
- **WHEN** the recovery check runs
- **THEN** Day 2 has a Triceps conflict of 24 h out of 48 h

#### Scenario: Biceps and triceps do not block each other
- **GIVEN** Day 1 trains only Biceps and Day 2 trains only Triceps, both with 48 h recovery
- **WHEN** the recovery check runs
- **THEN** no conflict is found

#### Scenario: Archived muscle group still counts
- **GIVEN** the muscle group Neck is archived and is the Primary tag of Neck curl
- **AND** Neck curl is planned on Day 1 and Day 2, and Neck has 48 h recovery
- **WHEN** the recovery check runs
- **THEN** Day 2 has a Neck conflict

#### Scenario: Exercise without muscle tags
- **GIVEN** the custom exercise "Mobility flow" has no muscle tags
- **AND** it is planned on every day of a phase
- **WHEN** the recovery check runs
- **THEN** no conflict is found for "Mobility flow"

### Requirement: Elapsed time follows the plan sequence
Within a program, elapsed time SHALL be measured on the plan's sequence, not calendar dates. Days SHALL be 24 h apart and rest days SHALL count as days. When both sessions have a time of day, both times SHALL be used. Otherwise, sessions on the same day SHALL count as the same moment, and sessions on different days SHALL be whole days apart (assumed). On one day, timed sessions SHALL be ordered by time, and untimed sessions by their order in the day.

#### Scenario: Rest day between sessions
- **GIVEN** Chest has a 48 h recovery period
- **AND** Day 1 trains Chest, Day 2 is a rest day and Day 3 trains Chest
- **WHEN** the recovery check runs
- **THEN** no Chest conflict is found

#### Scenario: Session times are used when both are set
- **GIVEN** Chest has a 24 h recovery period
- **AND** Day 1 has a Chest session at 18:00 and Day 2 has a Chest session at 07:00
- **WHEN** the recovery check runs
- **THEN** Day 2's session has a Chest conflict of 13 h out of 24 h

#### Scenario: Two timed sessions on the same day
- **GIVEN** Quads has a 24 h recovery period
- **AND** Day 1 has session "Run" at 07:00 and session "Legs" at 18:00, both training Quads
- **WHEN** the recovery check runs
- **THEN** "Legs" has a Quads conflict of 11 h out of 24 h
- **BUT** "Run" has no conflict from "Legs"

#### Scenario: Untimed sessions on the same day count as the same moment
- **GIVEN** Quads has a 24 h recovery period
- **AND** Day 1 has two untimed sessions, "Run" then "Legs", both training Quads
- **WHEN** the recovery check runs
- **THEN** "Legs" has a Quads conflict of 0 h out of 24 h

#### Scenario: One session without a time on different days
- **GIVEN** Chest has a 24 h recovery period
- **AND** Day 1 has an untimed Chest session and Day 2 has a Chest session at 07:00
- **WHEN** the recovery check runs
- **THEN** the elapsed time between them is 24 h
- **AND** no Chest conflict is found

### Requirement: Repeating phases wrap around to Day 1
For a phase that repeats a number of times or forever, the check SHALL also compare the end of the phase with its Day 1, because the next repetition follows straight after. A phase that runs once SHALL NOT wrap around.

#### Scenario: Legs on Day 7 and Day 1 of a repeating phase
- **GIVEN** Quads has a 48 h recovery period
- **AND** a 7-day phase that repeats 4 times trains Quads on Day 1 and Day 7 only
- **WHEN** the recovery check runs
- **THEN** Day 1 has a Quads conflict of 24 h out of 48 h measured from Day 7 of the previous repetition

#### Scenario: Phase that runs once does not wrap
- **GIVEN** the same 7-day phase runs once and is the program's only phase
- **WHEN** the recovery check runs
- **THEN** no Quads conflict is found

#### Scenario: One-day phase repeating forever
- **GIVEN** Chest has a 48 h recovery period
- **AND** the last phase has one day with a Chest session and repeats forever
- **WHEN** the recovery check runs
- **THEN** that session has a Chest conflict of 24 h out of 48 h measured from the previous repetition

### Requirement: Phase transitions and gaps are checked
The check SHALL continue from the last day of a phase, in its last repetition, into the next phase, and SHALL count the gap after a phase as days. A session SHALL be compared with the last session that worked the same muscle group, even when that session is in an earlier phase and the phases between do not work the group.

#### Scenario: Conflict at the move to the next phase
- **GIVEN** Chest has a 48 h recovery period
- **AND** phase "Base" ends with a Chest session on its last day, has no gap, and phase "Peak" starts with a Chest session on Day 1
- **WHEN** the recovery check runs
- **THEN** "Peak" Day 1 has a Chest conflict of 24 h out of 48 h measured from the last day of "Base"

#### Scenario: A gap gives enough recovery
- **GIVEN** the same program with a 2-day gap after "Base"
- **WHEN** the recovery check runs
- **THEN** no Chest conflict is found between "Base" and "Peak"

#### Scenario: A phase in between does not train the muscle
- **GIVEN** Chest has a 168 h recovery period
- **AND** "Base" ends with Chest, "Deload" has 3 days without Chest, and "Peak" starts with Chest
- **WHEN** the recovery check runs
- **THEN** "Peak" Day 1 has a Chest conflict of 96 h out of 168 h measured from the last day of "Base"

### Requirement: Recovery check setting
Settings > Planning SHALL offer "Recovery check" with the choices Off, Warn and Refuse, with Warn as the default. The row SHALL show the current choice. A change SHALL take effect at once, including on screens that are open. Off SHALL show no recovery pills, refuse no edits and give no execution-time warnings (assumed).

#### Scenario: Default is Warn
- **GIVEN** a new user who never changed the setting
- **WHEN** the user opens Settings
- **THEN** Settings > Planning shows "Recovery check" set to Warn

#### Scenario: Turning the check off
- **GIVEN** a program with a Chest conflict shows a recovery pill
- **WHEN** the user sets Recovery check to Off and returns to the program
- **THEN** no recovery pill or warning count is shown

#### Scenario: Turning the check back on
- **GIVEN** Recovery check is Off
- **WHEN** the user sets it to Warn
- **THEN** the program shows its Chest conflict pill again without being edited

### Requirement: Recovery settings are synced user preferences
"Recovery check" and "Programs affect each other" SHALL be user preferences. They SHALL work offline and signed out, and SHALL sync with the account when the user is signed in. Changes to different settings on two devices SHALL both be kept, and for the same setting the later change SHALL win.

#### Scenario: Change while offline
- **GIVEN** the device has no network
- **WHEN** the user sets Recovery check to Refuse
- **THEN** the setting is stored and applies at once

#### Scenario: Setting reaches the other device
- **GIVEN** the user is signed in on a phone and a tablet
- **WHEN** the user sets Recovery check to Refuse on the phone and both devices sync
- **THEN** the tablet uses Refuse

#### Scenario: Different settings changed on two devices
- **GIVEN** the user is signed in on a phone and a tablet
- **WHEN** the phone sets Recovery check to Off and the tablet turns on "Programs affect each other", and both sync later
- **THEN** both devices have Recovery check Off and "Programs affect each other" on

#### Scenario: Signed out
- **GIVEN** the user is not signed in
- **WHEN** the user changes either recovery setting
- **THEN** the change is kept on the device only and applies at once

### Requirement: Conflicts show as pills grouped per row
With Recovery check set to Warn or Refuse, the program editor SHALL show a recovery pill on each session row with a conflict, and on each block row whose exercise works a conflicting group, for the session that comes too soon. A pill SHALL show the group with the largest shortfall and elapsed/required whole hours (elapsed rounded down, assumed), plus "+N" for more groups. The program SHALL show the number of sessions that have a conflict.

#### Scenario: Session row pill
- **GIVEN** Recovery check is Warn and Day 2's session "Push" has a Chest conflict of 24 h out of 48 h
- **WHEN** the user opens the program
- **THEN** the "Push" row shows one recovery pill "Chest 24h/48h" with a warning icon

#### Scenario: Several muscle groups on one row
- **GIVEN** "Push" has conflicts for Chest (24 h of 48 h) and Triceps (24 h of 36 h)
- **WHEN** the user opens the program
- **THEN** the "Push" row shows one pill "Chest 24h/48h +1"

#### Scenario: Block row pill on the session screen
- **GIVEN** "Push" has a Chest conflict and its blocks are Chest Press (Chest) and Lateral Raise (Side delts)
- **WHEN** the user opens the session "Push"
- **THEN** the Chest Press row shows a recovery pill "Chest 24h/48h"
- **BUT** the Lateral Raise row shows no recovery pill

#### Scenario: The earlier session is not flagged
- **GIVEN** Day 1 "Upper" and Day 2 "Push" both train Chest with 48 h recovery
- **WHEN** the user opens the program
- **THEN** only "Push" shows a recovery pill

#### Scenario: Program conflict count
- **GIVEN** a program has conflicts on two sessions, one of them for both Chest and Triceps
- **WHEN** the user opens the program
- **THEN** the program header shows a pill "2 recovery warnings"

#### Scenario: No conflicts
- **GIVEN** a program without conflicts
- **WHEN** the user opens the program
- **THEN** no recovery pill and no warning count is shown

#### Scenario: Pills follow edits at once
- **GIVEN** Recovery check is Warn and "Push" shows a Chest pill
- **WHEN** the user removes Chest Press and Push-Up from "Push"
- **THEN** the Chest pill disappears from "Push" in the same moment the blocks disappear

### Requirement: A pill explains the conflict and offers fixes
Tapping a recovery pill SHALL show, per conflict, the group, the earlier session with its day, its phase if the program has more than one (and whether it is the previous repetition or phase), and elapsed and required time, with Move day, Swap exercise and Change recovery. One conflict SHALL use a rich tooltip, or a bottom sheet when its reason is too long for the shared tooltip; several a bottom sheet. Long-press SHALL show the pill's name. Dismissing SHALL change nothing.

#### Scenario: One conflict in a rich tooltip
- **GIVEN** "Push" on Day 2 has a Chest conflict from "Upper" on Day 1
- **WHEN** the user taps the pill
- **THEN** a rich tooltip says Chest was trained in Day 1 · Upper 24 h earlier and needs 48 h
- **AND** it offers Move day, Swap exercise and Change recovery

#### Scenario: One conflict with a long reason
- **GIVEN** "Push" has one conflict whose reason is too long for the shared tooltip
- **WHEN** the user taps the pill
- **THEN** a bottom sheet shows the full reason and the same actions

#### Scenario: Several conflicts in a bottom sheet
- **GIVEN** "Push" has conflicts for Chest and Triceps
- **WHEN** the user taps the pill
- **THEN** a bottom sheet lists the Chest and Triceps conflicts with their reasons
- **AND** each muscle group has its own Change recovery action, and Move day and Swap exercise are offered once

#### Scenario: Wrap-around reason
- **GIVEN** Day 1 has a Quads conflict from Day 7 of the previous repetition
- **WHEN** the user taps the pill
- **THEN** the reason says Quads was trained in Day 7 of the previous repetition

#### Scenario: Long-press shows the name
- **WHEN** the user long-presses a recovery pill
- **THEN** a plain tooltip "Recovery warning" is shown and no action runs

#### Scenario: Dismiss without action
- **GIVEN** a recovery tooltip is open
- **WHEN** the user taps outside it
- **THEN** it closes and the program is unchanged

#### Scenario: Program count opens the list of conflicts
- **GIVEN** the program header shows "2 recovery warnings"
- **WHEN** the user taps it and chooses the conflict on "Push"
- **THEN** the program shows the "Push" row with its phase opened

### Requirement: Move day offers positions that clear the conflict
Move day SHALL let the user pick a new position for the flagged day within its phase, and each position SHALL show whether the conflict would be cleared. Choosing a position SHALL move the day like a reorder in the editor, save it automatically and offer undo. Move day SHALL NOT be offered when the phase has one day, in a read-only preview, or for conflicts with other programs.

#### Scenario: Move a day to clear the conflict
- **GIVEN** Day 2 "Push" has a Chest conflict from Day 1 and Day 3 is a rest day
- **WHEN** the user chooses Move day and picks the position after the rest day, marked as clearing the conflict
- **THEN** "Push" becomes Day 3 and the rest day becomes Day 2
- **AND** the Chest pill disappears and an undo snackbar is shown

#### Scenario: Undo a move
- **GIVEN** the user just moved "Push" with Move day
- **WHEN** the user taps Undo
- **THEN** "Push" is Day 2 again and its Chest pill is back

#### Scenario: One-day phase
- **GIVEN** a phase with a single day that has a conflict
- **WHEN** the user taps its recovery pill
- **THEN** Move day is not offered

#### Scenario: Positions that add conflicts in Refuse mode
- **GIVEN** Recovery check is Refuse
- **WHEN** the user opens Move day for a flagged day
- **THEN** positions that would add a new conflict are shown as unavailable with the reason

### Requirement: Swap exercise leads to the block to change
From a block's recovery pill, Swap exercise SHALL open the editor's exercise swap for that block. From a session row's pill, it SHALL open the session with its conflicting blocks flagged. After a swap, the check SHALL run again at once.

#### Scenario: Swap a block to a different muscle group
- **GIVEN** the Chest Press block in "Push" has a Chest conflict
- **WHEN** the user chooses Swap exercise on its pill and picks Overhead Press (Front delts)
- **THEN** the block plans Overhead Press and the Chest pill disappears from the block and the session row

#### Scenario: Swap from a session row
- **GIVEN** the "Push" row shows a Chest pill
- **WHEN** the user chooses Swap exercise on it
- **THEN** the session "Push" opens with the Chest Press and Push-Up rows flagged

### Requirement: Change recovery opens the muscle group editor
Change recovery SHALL open the muscle group editor for the group in the conflict. Back SHALL return to the screen that opened it. A changed recovery period SHALL update every recovery pill at once.

#### Scenario: Shorter recovery clears the conflict
- **GIVEN** "Push" has a Chest conflict of 24 h out of 48 h
- **WHEN** the user chooses Change recovery, sets Chest to 24 h and goes back
- **THEN** the program is shown again and the Chest pill on "Push" is gone

#### Scenario: Longer recovery adds a conflict elsewhere
- **GIVEN** Chest is trained on Day 1 and Day 3 with 48 h recovery and no conflict
- **WHEN** the user sets Chest to 72 h
- **THEN** Day 3 shows a Chest pill "Chest 48h/72h"

### Requirement: Refuse stops edits that add a new conflict
In Refuse mode, a plan edit in the editor that would add a conflict that did not exist before (a new pair of sessions for a muscle group, assumed) SHALL NOT be applied or saved. The plan SHALL stay as it was and an explanation SHALL name the group with elapsed and required time, offering Change recovery and the Recovery check setting (assumed). Other edits, including ones that shorten an existing conflict (assumed), SHALL save normally.

#### Scenario: Adding an exercise is refused
- **GIVEN** Recovery check is Refuse and Day 1 trains Chest with 48 h recovery
- **WHEN** the user adds Chest Press to the session on Day 2
- **THEN** Chest Press is not added and nothing is saved
- **AND** an explanation says Chest would get 24 h of its 48 h recovery and offers Change recovery and the Recovery check setting

#### Scenario: A drag that would add a conflict
- **GIVEN** Recovery check is Refuse and moving Day 3 before Day 2 would put two Chest days next to each other
- **WHEN** the user drops Day 3 before Day 2
- **THEN** the day goes back to its place and the order is not saved
- **AND** the explanation is shown

#### Scenario: Session time or phase length that would add a conflict
- **GIVEN** Recovery check is Refuse
- **WHEN** the user sets a session time or changes a phase from Once to Repeat 4 times, and the change would add a Chest conflict
- **THEN** the change is not saved and the explanation is shown

#### Scenario: Edits in a program that already has conflicts
- **GIVEN** Recovery check is Refuse and "Push" already has a Chest conflict
- **WHEN** the user changes the reps of Chest Press in "Push" from 8 to 10
- **THEN** the change is saved
- **AND** the Chest pill stays

#### Scenario: An existing conflict gets shorter
- **GIVEN** Recovery check is Refuse and Day 3 "Push" has a Chest conflict of 48 h out of 72 h from Day 1
- **WHEN** the user moves "Push" to Day 2
- **THEN** the move is saved and the pill shows "Chest 24h/72h"

#### Scenario: Edit that removes a conflict
- **GIVEN** Recovery check is Refuse and "Push" has a Chest conflict
- **WHEN** the user removes Chest Press from "Push"
- **THEN** the change is saved and the conflict disappears

#### Scenario: Warn mode saves the same edit
- **GIVEN** Recovery check is Warn and Day 1 trains Chest
- **WHEN** the user adds Chest Press to Day 2
- **THEN** Chest Press is added and saved
- **AND** Day 2 shows a Chest pill

### Requirement: Existing conflicts stay usable
Conflicts that already exist SHALL be flagged but SHALL never block use or editing, in any mode. This SHALL hold for programs made before Refuse was chosen and for imported, shared, copied and default programs. Edits from other devices and conflicts caused by recovery period or muscle tag changes SHALL be kept and flagged. Undo SHALL always be applied, even if it brings a conflict back (assumed).

#### Scenario: Switching to Refuse keeps programs working
- **GIVEN** an active program with two conflicts was made in Warn mode
- **WHEN** the user switches Recovery check to Refuse
- **THEN** the program is unchanged, shows its two recovery pills, and can still be opened, edited and started

#### Scenario: Imported program with conflicts
- **GIVEN** Recovery check is Refuse
- **WHEN** the user imports a shared program file whose sessions have Chest conflicts
- **THEN** the program is imported in full and its conflicts are flagged

#### Scenario: Copying a program with conflicts
- **GIVEN** Recovery check is Refuse and a program has a conflict
- **WHEN** the user copies the program or starts a default program with a conflict
- **THEN** the copy is created with the same flagged conflict

#### Scenario: Recovery change in Refuse mode
- **GIVEN** Recovery check is Refuse and Chest is trained on Day 1 and Day 3
- **WHEN** the user sets Chest's recovery period to 72 h
- **THEN** the recovery period is saved
- **AND** Day 3 is flagged with a Chest conflict

#### Scenario: Edit from another device
- **GIVEN** Recovery check is Refuse on the phone
- **WHEN** an edit made on the tablet that adds a conflict arrives by sync
- **THEN** the phone keeps the edit and flags the conflict

#### Scenario: Undo brings a conflict back
- **GIVEN** Recovery check is Refuse and the user removed Chest Press from "Push", which cleared a Chest conflict
- **WHEN** the user taps Undo
- **THEN** Chest Press is back and "Push" is flagged with the Chest conflict again

### Requirement: Default program previews show recovery conflicts
The read-only preview of a default program SHALL show its recovery pills, count and reasons. Move day and Swap exercise SHALL NOT be offered there (assumed). Change recovery SHALL be offered, because it edits the user's muscle group, not the program.

#### Scenario: Preview with a conflict
- **GIVEN** a default program whose Day 2 has a Chest conflict
- **WHEN** the user opens its preview and taps the Chest pill
- **THEN** the reason is shown with Change recovery only

### Requirement: Programs affect each other setting
Settings > Planning SHALL offer the switch "Programs affect each other", off by default (assumed). When on, sessions of all active programs SHALL be checked against each other in addition to the checks within each program. Draft and completed programs SHALL NOT take part. The setting SHALL NOT change any program's sequence, push or skip.

#### Scenario: Off by default
- **GIVEN** a new user
- **WHEN** the user opens Settings > Planning
- **THEN** "Programs affect each other" is off

#### Scenario: Only within each program when off
- **GIVEN** two active programs "Strength" and "Run plan" whose calendar sessions give Quads less than its recovery
- **AND** "Programs affect each other" is off
- **WHEN** the user opens either program
- **THEN** no conflict between the two programs is shown

#### Scenario: Draft programs do not take part
- **GIVEN** "Programs affect each other" is on, "Strength" is active and "Run plan" is a draft
- **WHEN** the user opens "Strength"
- **THEN** no conflict with "Run plan" is shown

### Requirement: Checks between programs use calendar dates
Programs have no shared plan sequence, so checks between active programs SHALL use the projected calendar dates of their upcoming sessions (next 28 days, assumed), with session times as within a program. Without projected dates, only checks within each program SHALL run (assumed). Conflicts between programs SHALL only warn, even in Refuse mode, offer Swap exercise and Change recovery, and name the other program and date.

#### Scenario: No calendar dates yet
- **GIVEN** "Programs affect each other" is on and no calendar dates are available for the active programs
- **WHEN** the user opens an active program
- **THEN** only conflicts within that program are shown

#### Scenario: Conflict between two active programs
- **GIVEN** "Programs affect each other" is on, Quads has 48 h recovery, and the calendar puts "Run plan" Intervals on Tuesday 07:00 and "Strength" Legs on Tuesday 18:00
- **WHEN** the user opens "Strength"
- **THEN** the Legs row shows a pill "Quads 11h/48h"
- **AND** its reason names "Run plan", Intervals and Tuesday 07:00, and offers Swap exercise and Change recovery

#### Scenario: Refuse does not refuse conflicts with other programs
- **GIVEN** Recovery check is Refuse and "Programs affect each other" is on
- **WHEN** the user adds Squat to "Strength" Legs, which conflicts only with a "Run plan" session
- **THEN** Squat is added and saved
- **AND** the conflict with "Run plan" is flagged

### Requirement: Execution-time checks only warn
For features that call it, the app SHALL check a session at a real time (start early, push, pick up, extra or quick workout) against performed sessions at actual times and planned sessions at projected times. Performed sessions SHALL count whatever their program (assumed). Other programs' planned sessions SHALL count only when "Programs affect each other" is on. Untimed planned sessions SHALL count by date. Results SHALL only warn. Off SHALL give none.

#### Scenario: Starting a session too early
- **GIVEN** Recovery check is Warn and the user performed a Chest session yesterday at 18:00, Chest has 48 h recovery
- **WHEN** a feature checks starting today's planned Chest session now at 10:00
- **THEN** a warning says Chest has had 16 h of its 48 h recovery and names yesterday's session
- **AND** the session can still be started

#### Scenario: Refuse mode never blocks at execution time
- **GIVEN** Recovery check is Refuse
- **WHEN** a feature checks pushing a session to a day that gives Chest 24 h of 48 h
- **THEN** a warning is returned
- **AND** the push is still allowed

#### Scenario: An upcoming planned session comes too soon
- **GIVEN** Recovery check is Warn and the next planned Chest session is projected for tomorrow at 08:00
- **WHEN** a feature checks a quick workout with Chest Press starting now at 20:00
- **THEN** a warning says the planned session tomorrow at 08:00 would get 12 h of Chest's 48 h recovery

#### Scenario: An untimed planned session counts by its date
- **GIVEN** Recovery check is Warn, Chest has 48 h recovery, and the next planned Chest session is tomorrow without a time
- **WHEN** a feature checks a quick workout with Chest Press starting now at 20:00
- **THEN** a warning says the planned session tomorrow would get 24 h of Chest's 48 h recovery

#### Scenario: Performed sessions from other programs count
- **GIVEN** "Programs affect each other" is off and the user performed a "Run plan" session with Quads 10 h ago
- **WHEN** a feature checks starting a "Strength" Legs session now
- **THEN** a Quads warning names the performed "Run plan" session

#### Scenario: Check is off
- **GIVEN** Recovery check is Off
- **WHEN** a feature checks any session at any time
- **THEN** no warning is returned

### Requirement: Recovery checks work offline and signed out
The recovery check, its pills, refusals and execution-time warnings SHALL work without network and without sign-in, using the data on the device.

#### Scenario: Airplane mode
- **GIVEN** the device is in airplane mode and the user is signed out
- **WHEN** the user opens a program with a conflict and adds an exercise in Refuse mode that would add a conflict
- **THEN** the existing conflict is flagged and the new one is refused, with no network message

### Requirement: Stored and synced data cannot break the check
Values from storage, files or sync SHALL be checked before use: recovery periods below 0 h or invalid SHALL count as 48 h, above 168 h as 168 h (assumed); unknown phase lengths SHALL run once; invalid session times SHALL count as no time; an unknown Recovery check value SHALL act as Warn and be kept unchanged (assumed). A malformed plan SHALL never stop the editor from opening.

#### Scenario: Recovery period out of range
- **GIVEN** a synced muscle group has a recovery period of 500 h
- **WHEN** the recovery check runs
- **THEN** that group is checked with 168 h

#### Scenario: Unknown Recovery check value
- **GIVEN** a newer app version synced an unknown Recovery check value
- **WHEN** this app version reads it
- **THEN** the check behaves as Warn and Settings shows Warn
- **BUT** the stored value is not overwritten until the user changes the setting

#### Scenario: Unknown phase length
- **GIVEN** a phase has a length kind this app version does not know
- **WHEN** the recovery check runs
- **THEN** the phase is checked as running once and the editor opens normally

### Requirement: Recovery pills and messages are accessible
Recovery pills SHALL show an icon and text, never colour alone, and SHALL have touch targets of at least 48 dp. TalkBack SHALL read a pill as a recovery warning with group, elapsed and required hours, and count of further groups. A refused edit SHALL be announced. Pills, tooltips and sheets SHALL stay usable at 200% font scale. All text SHALL come from string resources.

#### Scenario: TalkBack reads a pill
- **GIVEN** TalkBack is on and "Push" shows "Chest 24h/48h +1"
- **WHEN** focus reaches the pill
- **THEN** TalkBack says "Recovery warning: Chest, 24 of 48 hours, and 1 more"

#### Scenario: Refusal is announced
- **GIVEN** TalkBack is on and Recovery check is Refuse
- **WHEN** an edit is refused
- **THEN** TalkBack announces that the change was not saved and why

#### Scenario: Large font
- **GIVEN** font scale is 200%
- **WHEN** the user opens a session with recovery pills and taps one
- **THEN** the pill text and the tooltip actions are fully readable and reachable

### Requirement: Recovery checks keep the editor fast
Checks SHALL never run on the main thread or delay a frame. On the reference device, the check after one edit SHALL finish within 16 ms for a typical program (up to 3 phases, 7 days, 2 sessions a day, 8 blocks a session, assumed), so a refused or applied edit shows in the next frame. A full check of the large reference program (about 4,500 plan rows) SHALL finish within 50 ms (assumed). The editor's frame targets SHALL still be met.

#### Scenario: Edit in a typical program
- **GIVEN** a typical program open in the editor on the reference device
- **WHEN** the user adds an exercise block
- **THEN** the recovery result for the edit is ready within 16 ms and no frame is dropped

#### Scenario: Opening the large reference program
- **GIVEN** the large reference program
- **WHEN** the user opens it
- **THEN** its full recovery check finishes within 50 ms off the main thread and the editor meets its frame targets

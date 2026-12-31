# workout-focus Specification

## Purpose

Defines how a running workout is presented so it stays fast and distraction-free in the gym: a full-height focus mode, a mini workout bar on every other screen, a session progress bar with jump, swap and reorder, keep-screen-on and haptics, accessibility and smooth rendering.

## Requirements

### Requirement: Focus mode uses the full height
The workout screen SHALL hide the navigation bar (phones) and the navigation rail (tablets) and use the full height between the system bars. It SHALL never draw under the system bars. The primary action (SET DONE, or Finish workout) SHALL be pinned in the bottom thumb zone. Finish and an overflow with rare actions (Discard workout) SHALL be in the top bar. The gym chip SHALL be directly below the top bar.

#### Scenario: Navigation hidden
- **GIVEN** a workout is active
- **WHEN** the workout screen is shown on a phone
- **THEN** no bottom navigation bar is shown and the content uses the full height above the system navigation bar

#### Scenario: Tablet
- **GIVEN** a workout is active on the Tab S9
- **WHEN** the workout screen is shown
- **THEN** no navigation rail is shown

#### Scenario: Primary action reachable
- **GIVEN** the current exercise has 8 sets and the list is scrolled
- **WHEN** the user scrolls the workout screen
- **THEN** SET DONE stays visible in the bottom thumb zone

### Requirement: Leave the workout screen at any time
The user SHALL be able to leave the workout screen at any time with system back, predictive back or a minimise action, without finishing or pausing the workout. Leaving SHALL return to the screen the workout was opened from (Home if none, assumed). The workout SHALL stay active.

#### Scenario: Back to the calendar
- **GIVEN** the user started "Push" from the calendar's session preview
- **WHEN** the user presses back on the workout screen
- **THEN** the calendar is shown and the workout is still active

#### Scenario: Predictive back preview
- **GIVEN** the workout screen is shown
- **WHEN** the user starts a back gesture
- **THEN** the previous screen is previewed and cancelling keeps the workout screen unchanged

### Requirement: Mini workout bar on every other screen
While a workout is active, every screen other than the workout screen SHALL show a mini workout bar directly above the navigation bar (phones) or at the bottom of the content beside the rail (tablets). It SHALL show the workout name, the current exercise's full name and its progress, and the elapsed time. A slot for a cooldown countdown SHALL be filled when `timers-notifications` exists. Tapping the bar SHALL open the workout screen.

#### Scenario: Bar on Plan
- **GIVEN** "Push" is active with Cable Row current, set 2 of 3
- **WHEN** the user opens Plan
- **THEN** a mini workout bar above the navigation bar shows "Push", "Cable Row 2/3" and the elapsed time

#### Scenario: Return to the workout
- **GIVEN** the mini workout bar is shown on Settings
- **WHEN** the user taps it
- **THEN** the workout screen opens at the current set

#### Scenario: Bar removed after finish
- **GIVEN** the mini workout bar is shown
- **WHEN** the workout is finished, discarded or auto-finished
- **THEN** the bar disappears from every screen

#### Scenario: No workout
- **GIVEN** no workout is active
- **WHEN** any screen is shown
- **THEN** no mini workout bar is shown

#### Scenario: Content not hidden by the bar
- **GIVEN** the mini workout bar is shown on a scrolling list
- **WHEN** the user scrolls to the end
- **THEN** the last item can scroll fully above the bar

### Requirement: Session progress bar
The workout screen SHALL show a slim, always-visible strip with one segment per exercise in workout order. Each segment shows its exercise's status (completed, partial, skipped, current, pending) by shape and icon as well as colour, and the current exercise is marked. The strip SHALL update in the same frame as the action that changed a status.

#### Scenario: Progress after a set
- **GIVEN** the workout has Chest Press, Rows and Curls with Chest Press current
- **WHEN** the user completes the last Chest Press set
- **THEN** the first segment shows completed and the second segment is marked current

#### Scenario: Many exercises
- **GIVEN** a workout with 25 exercises on a phone
- **WHEN** the strip is shown
- **THEN** every exercise has a segment and the strip fits the width without scrolling (assumed)

#### Scenario: TalkBack summary
- **GIVEN** TalkBack is on
- **WHEN** the strip receives focus
- **THEN** it reads the number of exercises completed, partial, skipped and pending and the current exercise's name

### Requirement: Expanded exercise list with jump, swap and reorder
Tapping or swiping up on the strip SHALL expand it into the full list of exercises with status, option and set progress. In the list, the user SHALL be able to:
- jump: tap an exercise with pending sets to make it current, keeping the order;
- tap any other exercise to only show its sets;
- Do now on a pending exercise (swap with the current one);
- drag to reorder, with Move up and Move down for TalkBack.

All of these change only this workout. Swiping down or back SHALL collapse the list.

#### Scenario: Jump to an exercise
- **GIVEN** the list is expanded, Chest Press is current and Curls has pending sets
- **WHEN** the user taps Curls
- **THEN** Curls becomes current, the order is unchanged and the list collapses

#### Scenario: Show the sets of a finished exercise
- **GIVEN** the list is expanded, Rows is current and every set of Chest Press is completed or skipped
- **WHEN** the user taps Chest Press
- **THEN** the sets of Chest Press are shown in the list, where they can be corrected, reopened or added to
- **AND** Rows is still current and the list stays expanded

#### Scenario: Drag to reorder
- **GIVEN** the order is Chest Press, Rows, Curls
- **WHEN** the user drags Curls above Rows
- **THEN** the order is Chest Press, Curls, Rows in this workout
- **AND** the plan's order is unchanged

#### Scenario: Move with TalkBack
- **GIVEN** TalkBack is on and the list is expanded
- **WHEN** the user uses Move up on Curls
- **THEN** Curls moves one place up and its new position is announced

#### Scenario: Collapse
- **GIVEN** the list is expanded
- **WHEN** the user presses back
- **THEN** the list collapses and the workout screen stays open

### Requirement: Tablet shows the list beside the current exercise
On windows at least 840 dp wide (assumed), the workout screen SHALL show the exercise list as a side pane next to the current exercise instead of an expandable strip. Jump, Do now and reorder SHALL work the same.

#### Scenario: Tab S9 landscape
- **GIVEN** a workout is active on the Tab S9 in landscape
- **WHEN** the workout screen is shown
- **THEN** the exercise list and the current exercise are shown side by side

### Requirement: Keep the screen on during workouts
When "Keep screen on during workouts" is on, the screen SHALL not turn off by timeout while the workout screen is visible. Other screens and the time after the workout SHALL follow the system timeout.

#### Scenario: Setting on
- **GIVEN** the setting is on and the system screen timeout is 30 s
- **WHEN** the workout screen is shown for 5 minutes without a touch
- **THEN** the screen stays on

#### Scenario: Setting off
- **GIVEN** the setting is off
- **WHEN** the workout screen is shown without a touch for longer than the system timeout
- **THEN** the screen turns off as usual

#### Scenario: Leaving the workout screen
- **GIVEN** the setting is on
- **WHEN** the user leaves the workout screen for Plan
- **THEN** the system timeout applies again

### Requirement: Haptic feedback on set done
When "Haptic feedback on set done" is on, SET DONE SHALL give a short haptic confirmation. Undo SHALL give none. When the setting is off, or the system has touch feedback disabled, SET DONE SHALL give none.

#### Scenario: Haptic on
- **GIVEN** the setting is on
- **WHEN** the user taps SET DONE
- **THEN** one short confirmation haptic is played

#### Scenario: Haptic off
- **GIVEN** the setting is off
- **WHEN** the user taps SET DONE
- **THEN** no haptic is played

### Requirement: The workout screen is accessible
The workout screen, mini bar and list SHALL:
- give every control, value, status and pill a TalkBack description;
- keep touch targets of at least 48 dp, and make SET DONE and the steppers at least 56 dp tall (assumed);
- never show status by colour alone;
- stay usable at 200% font scale in portrait and landscape, with SET DONE, the current set's values and the steppers visible without scrolling on a phone.

#### Scenario: 200 percent font
- **GIVEN** the font scale is 200% on a phone in portrait
- **WHEN** the workout screen shows the current set
- **THEN** SET DONE, the set's values and their steppers are fully visible and not clipped

#### Scenario: TalkBack set
- **GIVEN** TalkBack is on
- **WHEN** focus reaches the current set
- **THEN** it reads the set number, status, values, target, last result and PB

#### Scenario: Value change announced
- **GIVEN** TalkBack is on
- **WHEN** the user taps + on the weight
- **THEN** the new weight is announced

### Requirement: Workout screen performance
The workout screen SHALL meet these targets on the S25 Ultra (release build), measured by benchmarks:
- SET DONE visible on screen within 50 ms of the tap, never waiting for storage;
- stepper, jump, Do now and reorder visible in the next frame;
- at least 95% of frames within the 120 Hz deadline while logging, scrolling, expanding the list and dragging, with P99 at most 50 ms;
- after process death, the workout screen interactive within 1 s of launch;
- no main-thread disk or network access.

#### Scenario: Rapid sets
- **GIVEN** a workout with 6 exercises and 24 sets
- **WHEN** the benchmark taps SET DONE for every set as fast as the screen allows
- **THEN** every tap is reflected within 50 ms and the frame targets hold

#### Scenario: Restore after process death
- **GIVEN** the benchmark ends the app process during a workout
- **WHEN** the app is launched again
- **THEN** the workout screen is interactive at the current set within 1 s

### Requirement: Focus mode works offline and signed out
Focus mode, the mini bar, the progress bar and their settings SHALL work without network and without sign-in.

#### Scenario: Offline workout presentation
- **GIVEN** the phone is in airplane mode and the user is signed out
- **WHEN** the user starts a workout, leaves it, returns through the mini bar and reorders exercises
- **THEN** everything works and the order is kept after an app restart

# rest-timers Specification

## Purpose

Gives the lifter an always-correct rest (cooldown) timer between sets: when it runs and for how long, how it is shown and controlled on the workout screen and mini bar, how the end of rest is signalled, and how it survives the background and process death.

## Requirements

### Requirement: A rest timer starts after each completed set
When a set of the active workout is completed, a rest timer SHALL start at the completion time. Its duration SHALL be the set's cooldown from the workout (the plan's per-set override, otherwise the exercise's default at start). When the set has none, the exercise's current default SHALL be used, otherwise 90 s. A duration of 0 s SHALL start no timer. Warm-up and working sets SHALL be treated alike.

#### Scenario: Exercise default
- **GIVEN** Chest Press has a cooldown of 90 s and set 1 of 3 is current
- **WHEN** the user completes set 1
- **THEN** a rest timer of 1:30 starts

#### Scenario: Per-set override
- **GIVEN** the plan overrides set 2 of Chest Press with a cooldown of 3:00
- **WHEN** the user completes set 2
- **THEN** a rest timer of 3:00 starts

#### Scenario: Quick workout uses the exercise default
- **GIVEN** a quick workout with Rows added during the workout and Rows' cooldown is 2:00
- **WHEN** the user completes a set of Rows
- **THEN** a rest timer of 2:00 starts

#### Scenario: Fallback when no cooldown is known
- **GIVEN** a set has no cooldown and its exercise can no longer be found
- **WHEN** the user completes the set
- **THEN** a rest timer of 1:30 starts

#### Scenario: Zero cooldown
- **GIVEN** a set's cooldown is 0:00
- **WHEN** the user completes it
- **THEN** no rest timer starts

#### Scenario: Warm-up set
- **GIVEN** a warm-up set with a cooldown of 0:45
- **WHEN** the user completes it
- **THEN** a rest timer of 0:45 starts

### Requirement: Between exercises rest applies only when muscles are shared
When the completed set leaves its exercise with no pending sets, a rest timer SHALL start only if the exercise that becomes current shares at least one muscle group with the finished exercise. Primary, secondary and tertiary tags SHALL all count, in any combination. An exercise without muscle tags SHALL share nothing. When no exercise becomes current, no timer SHALL start.

#### Scenario: Shared primary muscle
- **GIVEN** Chest Press (primary Chest, secondary Triceps) has its last set pending and Incline Dumbbell Chest Press (primary Chest) is next
- **WHEN** the user completes the last set of Chest Press
- **THEN** a rest timer with Chest Press's last set's cooldown starts

#### Scenario: Shared through a tertiary tag
- **GIVEN** the finished exercise has tertiary Triceps and the next exercise has primary Triceps
- **WHEN** the user completes the finished exercise's last set
- **THEN** a rest timer starts

#### Scenario: No shared muscle
- **GIVEN** Chest Press (Chest, Triceps, Front delts) is finishing and Squat (Quads, Glutes, Hamstrings) is next
- **WHEN** the user completes the last set of Chest Press
- **THEN** no rest timer starts and the first set of Squat is ready

#### Scenario: Next exercise without tags
- **GIVEN** the next exercise has no muscle tags
- **WHEN** the user completes the previous exercise's last set
- **THEN** no rest timer starts

#### Scenario: Last set of the workout
- **GIVEN** only one pending set is left in the whole workout
- **WHEN** the user completes it
- **THEN** no rest timer starts and Finish workout is offered

### Requirement: Rest timers end with the action that made them pointless
A running rest timer SHALL stop without an end alert when the set that started it is undone, or when the workout is finished, discarded or auto-finished. Completing another set SHALL replace the running timer with the new set's timer. Skipping a set or an exercise SHALL leave a running timer unchanged and SHALL start no timer (assumed).

#### Scenario: Undo cancels
- **GIVEN** a rest timer started by set 2 of Rows is running
- **WHEN** the user undoes set 2
- **THEN** the rest timer disappears and no end alert follows

#### Scenario: Finish cancels
- **GIVEN** a rest timer is running
- **WHEN** the user finishes the workout
- **THEN** the rest timer disappears and no end alert follows

#### Scenario: Skip set keeps the timer
- **GIVEN** a rest timer with 0:50 left is running
- **WHEN** the user skips the current set
- **THEN** the rest timer keeps counting from 0:50

### Requirement: The rest countdown shows a big ring with what comes next
While a rest timer runs, the workout screen SHALL show a rest panel with a large ring that empties as time passes, the remaining time as minutes and seconds, and a "Next:" line with the coming exercise and set position. Where values are already prefilled, the line SHALL show them. The current set's SET DONE SHALL stay pinned and usable.

#### Scenario: Ring and next preview
- **GIVEN** set 1 of Chest Press was completed and set 2 is prefilled with 8 × 60 kg
- **WHEN** the rest timer is running with 1:12 left
- **THEN** the rest panel shows a ring about one fifth empty, "1:12" and "Next: Barbell Chest Press · Set 2 of 3 · 8 × 60 kg"

#### Scenario: Next preview follows a jump
- **GIVEN** a rest timer is running and "Next:" shows Chest Press set 2
- **WHEN** the user jumps to Rows
- **THEN** the "Next:" line shows Rows' current set and the timer keeps counting

#### Scenario: Tablet layout
- **GIVEN** a workout on the Tab S9 in the two-pane layout
- **WHEN** a rest timer runs
- **THEN** the rest panel is shown in the current exercise pane and the exercise list stays usable

### Requirement: Rest can be skipped or extended by 30 seconds
The rest panel SHALL offer Skip and +30 s. Skip SHALL end the rest at once without an end alert. +30 s SHALL add 30 s to the remaining time and may be used repeatedly, up to 10:00 remaining (assumed).

#### Scenario: Skip
- **GIVEN** a rest timer with 0:40 left
- **WHEN** the user taps Skip
- **THEN** the rest panel closes, no alert is given and the next set is ready

#### Scenario: Extend
- **GIVEN** a rest timer with 0:20 left
- **WHEN** the user taps +30 s twice
- **THEN** the remaining time is 1:20

#### Scenario: Extension cap
- **GIVEN** a rest timer with 9:45 left
- **WHEN** the user taps +30 s
- **THEN** the remaining time becomes 10:00

### Requirement: Logging during rest ends the rest
Completing the current set while a rest timer runs SHALL be allowed. It SHALL end the running rest without an end alert and start the timer that the new set calls for.

#### Scenario: SET DONE before the end
- **GIVEN** a rest timer with 0:30 left and the next set prefilled
- **WHEN** the user taps SET DONE
- **THEN** the set is logged, no end alert is given, and a new rest timer for the logged set starts

### Requirement: The end of rest is signalled and the screen advances
When a rest timer reaches 0 while Denz is on screen, Denz SHALL vibrate when "Vibrate when rest ends" is on and play a short sound when "Sound when rest ends" is on. The sound SHALL be silent when the device ringer is silent or on vibrate. The rest panel SHALL then close by itself and the next set SHALL be shown ready for SET DONE.

#### Scenario: Default alert
- **GIVEN** the default settings and the workout screen is shown
- **WHEN** the rest timer reaches 0
- **THEN** one vibration is given, no sound is played, the rest panel closes and the next set is in view

#### Scenario: Sound on
- **GIVEN** "Sound when rest ends" is on and the ringer is in normal mode
- **WHEN** the rest timer reaches 0
- **THEN** a short sound is played once

#### Scenario: Silent ringer
- **GIVEN** "Sound when rest ends" is on and the ringer is silent
- **WHEN** the rest timer reaches 0
- **THEN** no sound is played

#### Scenario: Both off
- **GIVEN** both rest end settings are off
- **WHEN** the rest timer reaches 0
- **THEN** no vibration or sound is given and the rest panel still closes

#### Scenario: On another screen
- **GIVEN** the user is on Plan with the mini workout bar shown
- **WHEN** the rest timer reaches 0
- **THEN** the same vibration and sound rules apply and the mini bar stops showing the countdown

#### Scenario: One alert per rest
- **GIVEN** a rest timer reached 0 and the alert was given
- **WHEN** the user leaves and reopens the workout screen
- **THEN** no further alert is given for that rest

### Requirement: Rest end settings in Settings > Workout
Settings > Workout SHALL show "Vibrate when rest ends" (on by default, assumed) and "Sound when rest ends" (off by default, assumed). Both SHALL be device preferences: they apply at once, persist, stay on this device and do not sync.

#### Scenario: Turn sound on
- **WHEN** the user turns on "Sound when rest ends"
- **THEN** the next rest end plays a sound without restarting the app

#### Scenario: Not synced
- **GIVEN** the user is signed in on a phone and a tablet
- **WHEN** the user turns off "Vibrate when rest ends" on the phone
- **THEN** the tablet's setting is unchanged

### Requirement: The rest timer stays correct in the background and after process death
The remaining time SHALL always be the time left until the instant the rest ends, measured on the device clock. It SHALL be correct after the app was in the background, the screen was off, the device was rotated or the process was ended and restored. It SHALL never show more than its full length, even after a clock change. A rest that ended while Denz was closed SHALL not be shown again.

#### Scenario: Screen off
- **GIVEN** a rest timer of 1:30 started and the user turned the screen off
- **WHEN** the user turns the screen on and returns to Denz 60 s later
- **THEN** the rest panel shows 0:30

#### Scenario: Process death during rest
- **GIVEN** a rest timer of 2:00 is running
- **WHEN** the system ends Denz's process and the user reopens Denz 45 s after the rest started
- **THEN** the mini workout bar shows "Rest 1:15", and the workout screen, when opened, shows the rest panel with the same remaining time

#### Scenario: Ended while closed
- **GIVEN** a rest timer of 1:30 started and the process was ended
- **WHEN** the user reopens Denz 5 minutes later
- **THEN** no rest panel is shown and the next set is ready

#### Scenario: Clock moved back
- **GIVEN** a rest timer of 1:30 is running
- **WHEN** the device clock is moved back by one hour
- **THEN** the remaining time shown is at most 1:30

### Requirement: The mini workout bar shows the rest countdown
While a rest timer runs and the user is on any screen other than the workout screen, the mini workout bar's cooldown slot SHALL show "Rest" and the remaining time. It SHALL show nothing when no rest timer runs.

#### Scenario: Countdown on Plan
- **GIVEN** a rest timer with 0:58 left
- **WHEN** the user opens Plan
- **THEN** the mini workout bar shows "Rest 0:58" and counts down

#### Scenario: No rest
- **GIVEN** no rest timer is running
- **WHEN** the mini workout bar is shown
- **THEN** its cooldown slot is empty

### Requirement: Rest timers run only on the device that owns the workout
Only the device that owns the active workout SHALL run its rest timers, show the rest panel and give end alerts. Another device showing the same workout as in progress SHALL show no rest timer. Taking the workout over with Continue here SHALL start no timer until the next set is completed there.

#### Scenario: Other device
- **GIVEN** the phone owns an active workout with a running rest timer and the tablet is signed in to the same account
- **WHEN** the tablet shows the workout's log detail
- **THEN** no rest timer is shown on the tablet

### Requirement: Rest timers work offline and signed out
Rest timers, their controls, alerts and settings SHALL work without network and without sign-in.

#### Scenario: Airplane mode
- **GIVEN** the device is in airplane mode and the user is signed out
- **WHEN** the user completes a set during a workout
- **THEN** the rest timer runs, can be skipped and extended, and alerts at 0 as configured

### Requirement: The rest timer is accessible
The rest panel SHALL have a TalkBack description with the remaining time and the next set. It SHALL announce the start and the end of rest politely, without announcing every second. Skip and +30 s SHALL be labelled buttons of at least 48 dp. The panel SHALL stay readable and its buttons reachable at 200% font scale, in portrait and landscape. Remaining time SHALL be shown as text, not by the ring alone.

#### Scenario: TalkBack
- **GIVEN** TalkBack is on
- **WHEN** a rest timer starts
- **THEN** "Rest, 1 minute 30 seconds. Next: Barbell Chest Press, set 2 of 3" is announced once

#### Scenario: Large font
- **GIVEN** font scale is 200% on a phone in landscape
- **WHEN** a rest timer runs
- **THEN** the remaining time, Skip, +30 s and SET DONE are all visible without clipping

### Requirement: The rest timer never slows down logging
Rest timers SHALL NOT delay logging. On the reference device (release build): the rest panel SHALL be visible within 2 frames of the SET DONE frame; at least 95% of frames SHALL meet the 120 Hz deadline while it shows; the remaining time SHALL update once per second, redrawing only the rest panel and mini bar slot; timer state SHALL never be stored on the main thread; SET DONE SHALL stay within 50 ms.

#### Scenario: Rapid sets with timers
- **GIVEN** the frame-timing journey logs 10 sets in a row, each starting a rest timer
- **WHEN** the journey is measured on the reference device
- **THEN** the frame and SET DONE latency criteria above are met

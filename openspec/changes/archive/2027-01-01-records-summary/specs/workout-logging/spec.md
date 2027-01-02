# Spec Delta

## MODIFIED Requirements

### Requirement: Each set shows target, last result and PB
For the current exercise, each working set SHALL show its plan target (when the workout has one for the current option), the last result for the same set position, and the exercise's PB for the current exercise and equipment option. Missing values SHALL be omitted, never shown as zero. The PB SHALL be the main record of `personal-records`. Details SHALL open on tap as a rich tooltip, or as a sheet when they are long.

#### Scenario: All three shown
- **GIVEN** Barbell Chest Press has the target 8 @ 60 kg, last time 8 @ 60 kg and a PB of 70 kg × 5
- **WHEN** set 1 is current
- **THEN** the set shows the target 8 @ 60 kg, last 8 @ 60 kg and PB 70 kg × 5

#### Scenario: No history
- **GIVEN** the user has never done Barbell Chest Press and the plan has a target
- **WHEN** set 1 is current
- **THEN** only the target is shown, with a "First time" pill and no last result or PB

### Requirement: Finish a workout
The user SHALL be able to finish the active workout at any time. When no pending set remains, the primary action SHALL become Finish workout (assumed). On finish, pending sets SHALL become skipped, the workout SHALL be completed with its finish instant, and the workout summary of `workout-summary` SHALL open. An undo prompt SHALL be offered.

#### Scenario: Finish with everything done
- **GIVEN** every set of the active workout is completed or skipped
- **WHEN** the user taps Finish workout
- **THEN** the workout is completed and its summary opens

#### Scenario: Finish early
- **GIVEN** Curls still has 3 pending sets
- **WHEN** the user finishes the workout
- **THEN** the 3 Curls sets are skipped and Curls shows skipped

#### Scenario: Undo finish
- **GIVEN** the user just finished the workout
- **WHEN** the user taps Undo
- **THEN** the workout is active again with the same sets pending as before

### Requirement: Auto-finished workouts ask for review
An auto-finished workout SHALL show "Auto-finished: N exercises marked skipped – review", where N counts exercises that had a set skipped by the auto-finish. The note SHALL show on its log detail, on its summary and on the interim Home entry until the user reviews or dismisses it. That state SHALL sync. Correcting the log SHALL follow the past-workout edit rules.

#### Scenario: Review note
- **GIVEN** a workout auto-finished with pending sets in 2 exercises
- **WHEN** the user opens Home
- **THEN** Home shows "Auto-finished: 2 exercises marked skipped – review"
- **AND** tapping it opens that workout's log detail

#### Scenario: Dismissed on one device
- **GIVEN** the user dismissed the review note on the phone
- **WHEN** the tablet syncs
- **THEN** the tablet no longer shows the note

#### Scenario: Nothing skipped
- **GIVEN** a workout auto-finished with no pending sets left
- **WHEN** Home is shown
- **THEN** no review note is shown

### Requirement: Log detail shows a performed workout
The log detail SHALL show the workout's name, program and session copy, date and time in its start time zone, duration, gym, state (completed or auto-finished), review note, notes, volume, and every exercise in order with option, status, sets with values, statuses, warm-up marks, targets and notes. It SHALL open from a done session in the calendar and from Edit log on the workout summary. An active workout SHALL open its workout screen instead (assumed).

#### Scenario: Open from the calendar
- **GIVEN** "Push" was performed on Monday
- **WHEN** the user taps it in the calendar
- **THEN** the log detail of that workout opens

#### Scenario: Active workout from the calendar
- **GIVEN** today's "Push" is active
- **WHEN** the user taps it in the calendar
- **THEN** the workout screen opens

## REMOVED Requirements

### Requirement: Minimal PB during logging
**Reason**: The records engine of `personal-records` replaces the minimal PB. It also counts sets completed earlier in the workout in progress, which the minimal PB excluded.
**Migration**: None for data, as the PB was never stored. "PB shown during logging" in `personal-records` defines the shown PB, and its scenarios for minimum reps, assisted weight and warm-ups replace the removed ones.

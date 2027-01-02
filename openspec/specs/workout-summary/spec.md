# workout-summary Specification

## Purpose

Ends every finished workout with a short, never-empty summary that leads with the session's victories, shows what was done and how much was lifted with a fun comparison, celebrates quietly, and lets the user correct the log or move on.

## Requirements

### Requirement: Summary opens after finishing a workout
When the user finishes a workout, the workout summary SHALL open in place of the log detail that `workout-logging` opens until this capability exists. The finish undo prompt SHALL be shown on the summary. Undo SHALL reopen the workout screen with the workout active again. An auto-finished workout SHALL NOT open its summary by itself.

#### Scenario: Finish opens the summary
- **GIVEN** a workout "Push" is active
- **WHEN** the user taps Finish workout
- **THEN** the workout summary of "Push" opens

#### Scenario: Undo finish from the summary
- **GIVEN** the user just finished "Push" and the summary shows the undo prompt
- **WHEN** the user taps Undo
- **THEN** the workout screen opens with "Push" active and its sets unchanged

#### Scenario: Finish again after undo
- **GIVEN** the user undid the finish of "Push" from its summary
- **WHEN** the user finishes "Push" again and then taps Done
- **THEN** one summary opened, and Done returns to the screen the workout was started from

### Requirement: Victories come first
The summary SHALL show its sections in this order: auto-finish review note when present, victories, session stats, volume with comparison, the body card when due. Victories SHALL list, in order, new personal records, achievements earned by this session, and goal progress from this session.

#### Scenario: Order with victories
- **GIVEN** a finished workout with two new PBs and a volume of 8,450 kg
- **WHEN** its summary opens
- **THEN** the new PBs are shown first, followed by the stats and then the volume

### Requirement: New personal records in the summary
The summary SHALL list each exercise and equipment option with a new record in this workout by its full name, with the best new value per record type and the best value before this workout ("Heaviest 85 kg × 5, was 80 kg × 5"), using the record rules of `personal-records`. The number of these entries SHALL head the list ("3 new PBs"). Each entry SHALL carry the personal-record accent with a trophy icon and text.

#### Scenario: Best new value per type
- **GIVEN** the heaviest Barbell Chest Press record before the workout was 80 kg × 5 and the workout had 82.5 kg × 5 and 85 kg × 5
- **WHEN** the summary is shown
- **THEN** Barbell Chest Press lists "Heaviest 85 kg × 5, was 80 kg × 5" once

#### Scenario: Count is per exercise and equipment
- **GIVEN** the only new records are heaviest and estimated 1RM of Barbell Chest Press
- **WHEN** the summary is shown
- **THEN** the victories show "1 new PB"

#### Scenario: Several exercises
- **GIVEN** the workout set new records for Barbell Chest Press and Assisted Machine Pull-Up
- **WHEN** the summary is shown
- **THEN** the victories show "2 new PBs" and one entry per exercise and equipment in workout order

#### Scenario: First-time exercise
- **GIVEN** Kettlebell Goblet Squat was done for the first time in this workout, with 12 × 16 kg and then 12 × 20 kg
- **WHEN** the summary is shown
- **THEN** Kettlebell Goblet Squat is not listed as a new PB

### Requirement: Rep records in the summary
For most reps at a weight, the summary SHALL list only the new record at the heaviest weight (least assistance for assisted options), and SHALL leave it out when that same set is already listed as the heaviest record.

#### Scenario: Rep records at several weights
- **GIVEN** the workout set new most-reps records for Barbell Chest Press at 60 kg × 12 (was 10) and 70 kg × 9 (was 8), and no new heaviest record
- **WHEN** the summary is shown
- **THEN** Barbell Chest Press lists "70 kg × 9, was 70 kg × 8" and not the record at 60 kg

#### Scenario: Rep record of the heaviest set
- **GIVEN** PB minimum reps is 5, the heaviest record before the workout was 80 kg × 5, and 85 kg was done before with at most 3 reps
- **WHEN** the workout had 85 kg × 5 and the summary is shown
- **THEN** Barbell Chest Press lists "Heaviest 85 kg × 5, was 80 kg × 5" and no most-reps record for 85 kg

### Requirement: Achievements and goal progress from this session
The summary SHALL show achievements earned by this session and progress made by this session towards active goals, as provided by `goals-achievements`. Until that capability exists, both SHALL be empty and take no space (assumed).

#### Scenario: Nothing before goals exist
- **GIVEN** `goals-achievements` is not yet available
- **WHEN** a summary is shown
- **THEN** no achievements or goal progress area is shown

#### Scenario: Achievement provided
- **GIVEN** goals report that this session earned the achievement "Barbell Chest Press 8RM ≥ 100 kg"
- **WHEN** the summary is shown
- **THEN** the achievement is listed under victories after the new PBs

#### Scenario: Goal progress provided
- **GIVEN** goals report that this session moved "4 sessions/week" from 2/4 to 3/4
- **WHEN** the summary is shown
- **THEN** the goal is listed under victories after the achievements as "4 sessions/week 2/4 → 3/4"

### Requirement: Session stats
The summary SHALL show the duration, exercises done of total, completed working sets of total working sets, and a read-only strip with each exercise's status (icon and colour). An exercise is done when it has at least one completed working set (assumed). An exercise added twice SHALL count as two. For an auto-finished workout the duration SHALL end at its last completed set (assumed).

#### Scenario: Stats of a partial workout
- **GIVEN** a workout of 6 exercises started 17:00 and finished 18:05, where 5 exercises had completed working sets and 18 of 20 working sets were completed
- **WHEN** the summary is shown
- **THEN** it shows duration 1:05, exercises 5/6, sets 18/20 and the strip with each exercise's status

#### Scenario: Auto-finished duration
- **GIVEN** a workout started 17:00, its last set was completed 18:00 and it auto-finished at 21:00 after 3 h of inactivity
- **WHEN** the summary is shown
- **THEN** the duration is 1:00

#### Scenario: Warm-ups not counted in sets
- **GIVEN** a workout with 4 completed warm-up sets and 12 of 12 working sets completed
- **WHEN** the summary is shown
- **THEN** sets shows 12/12

#### Scenario: Exercise added twice
- **GIVEN** a workout with Barbell Chest Press added twice and Plank, all completed
- **WHEN** the summary is shown
- **THEN** exercises shows 3/3

### Requirement: Volume with a fun comparison
The summary SHALL show the workout's volume as `workout-logging` defines it, in the user's weight unit, with bodyweight reps when bodyweight is unknown. When a fitting comparison exists it SHALL be shown next to it ("≈ 6 small cars"). Workouts with distance SHALL also show total distance with a distance comparison (assumed). Total distance SHALL include completed warm-up sets, as volume does.

#### Scenario: Volume with comparison
- **GIVEN** a finished workout with a volume of 8,450 kg
- **WHEN** the summary is shown
- **THEN** it shows "Volume 8,450 kg" with a comparison from the catalogue

#### Scenario: Bodyweight reps
- **GIVEN** a workout with 1,440 kg of weighted volume and 45 push-up reps while no bodyweight is known
- **WHEN** the summary is shown
- **THEN** it shows "Volume 1,440 kg + 45 bodyweight reps"

#### Scenario: Distance comparison
- **GIVEN** a workout with only a 5 km run
- **WHEN** the summary is shown
- **THEN** it shows "Distance 5 km" with a distance comparison and no volume line

#### Scenario: Warm-up distance counts
- **GIVEN** a workout with a completed 1 km warm-up run and a completed 5 km run
- **WHEN** the summary is shown
- **THEN** it shows "Distance 6 km"

#### Scenario: Too small for a comparison
- **GIVEN** a workout volume below the lightest catalogue object
- **WHEN** the summary is shown
- **THEN** the volume is shown without a comparison

### Requirement: Comparison catalogue and choice
Comparisons SHALL come from one catalogue of everyday objects with a weight and of known distances, shared with `progress-views` (assumed). The chosen comparison SHALL give a count of at least 1, preferring counts from 2 to 20 (assumed), and SHALL be the same each time the same workout's summary is shown with the same volume. Counts below 10 SHALL show at most one fraction digit, and a whole count SHALL show none.

#### Scenario: Readable count preferred
- **GIVEN** a catalogue with a small car of 1,300 kg and an elephant of 6,000 kg
- **WHEN** a volume of 8,450 kg is compared
- **THEN** the comparison is "≈ 6.5 small cars"

#### Scenario: Whole count
- **GIVEN** a catalogue with a small car of 1,300 kg and an elephant of 6,000 kg
- **WHEN** a volume of 7,800 kg is compared
- **THEN** the comparison is "≈ 6 small cars"

#### Scenario: Same comparison on reopen
- **GIVEN** a summary showed "≈ 6.5 small cars"
- **WHEN** the user opens the same summary again without log changes
- **THEN** the same comparison is shown

#### Scenario: Units follow the setting
- **GIVEN** the weight unit is lb and the volume is 8,450 kg
- **WHEN** the summary is shown
- **THEN** the volume reads 18,629 lb and the comparison count is unchanged

### Requirement: Body card when due
The summary SHALL show the weekly body-metrics card ("Log this week's weight? [Log] [Later]") after the volume only when `body-metrics` reports it as due. Until that capability exists, no card SHALL be shown (assumed).

#### Scenario: Card due
- **GIVEN** `body-metrics` reports the weekly weigh-in card as due
- **WHEN** the summary is shown
- **THEN** the card is shown after the volume

#### Scenario: Card not due
- **GIVEN** `body-metrics` reports the card as not due
- **WHEN** the summary is shown
- **THEN** no body card is shown

### Requirement: The summary is never empty
The summary SHALL always lead with content. Without victories it SHALL lead with goal progress when there is any, else with the volume, else with the session stats under a "Workout done" headline. A workout with no completed sets SHALL show "No sets logged" with its stats and Edit log.

#### Scenario: No victories
- **GIVEN** a finished workout with no new records, achievements or goal progress and a volume of 5,000 kg
- **WHEN** the summary is shown
- **THEN** it leads with the volume and its comparison

#### Scenario: Only duration exercises
- **GIVEN** a finished workout with only Plank sets and no victories
- **WHEN** the summary is shown
- **THEN** it leads with "Workout done" and the session stats

#### Scenario: Nothing completed
- **GIVEN** a workout finished with every set skipped
- **WHEN** the summary is shown
- **THEN** it shows "No sets logged", exercises 0/N, sets 0/M and Edit log

### Requirement: Summary celebration
When the summary opens after finishing and has new records or achievements, it SHALL play one short celebration on the victories, at most 800 ms (assumed), and one haptic when the "Haptic feedback on set done" setting in Settings > Workout is on (assumed). With "Remove animations" on, victories SHALL appear without animation. Without victories there SHALL be no celebration.

#### Scenario: Celebration once
- **GIVEN** the user finished a workout with a new PB and animations and "Haptic feedback on set done" are on
- **WHEN** the summary opens
- **THEN** the victories animate once for at most 800 ms and one haptic is given

#### Scenario: Reduced motion
- **GIVEN** the system "Remove animations" setting is on
- **WHEN** a summary with victories opens after finishing
- **THEN** the victories appear without animation

#### Scenario: No celebration on rotation
- **GIVEN** the summary celebrated after finishing
- **WHEN** the device is rotated
- **THEN** the celebration does not play again

#### Scenario: No victories, no celebration
- **GIVEN** a finished workout without victories
- **WHEN** the summary opens
- **THEN** no celebration and no haptic happen

### Requirement: Pinned Edit log and Done
The summary SHALL pin Edit log and Done in the bottom action area so they never scroll away. Edit log SHALL open the workout's log detail. Done and system back SHALL close the summary and return to the screen the workout was started from, or Home (assumed); a summary opened from the log detail SHALL return there.

#### Scenario: Edit log
- **GIVEN** the summary is shown
- **WHEN** the user taps Edit log
- **THEN** the log detail of that workout opens

#### Scenario: Done
- **GIVEN** the workout was started from the Calendar
- **WHEN** the user taps Done on its summary
- **THEN** the Calendar is shown

#### Scenario: Actions stay reachable
- **GIVEN** a summary with many victories at 200% font scale
- **WHEN** the user scrolls the summary
- **THEN** Edit log and Done stay visible

### Requirement: Auto-finished workouts show the review note
An auto-finished workout whose review is still pending SHALL show the note "Auto-finished: N exercises marked skipped – review" at the top of its summary, with a Review action that marks the workout as reviewed and opens its log detail, and a dismiss action. Edit log SHALL NOT mark it as reviewed.

#### Scenario: Review note on summary
- **GIVEN** a workout auto-finished with pending sets in 2 exercises and its review is pending
- **WHEN** its summary is shown
- **THEN** it shows "Auto-finished: 2 exercises marked skipped – review" at the top

#### Scenario: Review from the summary
- **GIVEN** the summary shows the review note
- **WHEN** the user taps Review
- **THEN** the log detail opens and the review is no longer pending

#### Scenario: Reviewed workout
- **GIVEN** the review of an auto-finished workout was already dismissed
- **WHEN** its summary is shown
- **THEN** no review note is shown

### Requirement: Summary reachable from the log detail
The log detail of every finished workout SHALL offer a Summary action that opens its summary (assumed). A reopened summary SHALL show the current derived values and SHALL not play the celebration (assumed). When the log detail was opened with Edit log from a summary, its Summary action SHALL return to that summary instead of opening a second one.

#### Scenario: Open a past summary
- **GIVEN** the user opens the log detail of last week's workout from the Calendar
- **WHEN** the user taps Summary
- **THEN** the summary of that workout opens without a celebration

#### Scenario: Back to the same summary
- **GIVEN** the user finished a workout started from the Calendar and tapped Edit log on its summary
- **WHEN** the user taps Summary in the log detail and then Done
- **THEN** the same summary was shown without a celebration, and Done shows the Calendar

#### Scenario: No summary for an active workout
- **GIVEN** another device shows a workout still in progress
- **WHEN** its log detail is opened
- **THEN** no Summary action is shown

### Requirement: Summary follows log changes
The summary SHALL update while shown when its workout, earlier logs or thresholds change, so victories, stats and volume always match the current logs. A new record from this workout SHALL stop being listed when an earlier log is corrected to beat it.

#### Scenario: Correction after the summary
- **GIVEN** the summary lists "Heaviest 85 kg × 5" for Barbell Chest Press
- **WHEN** the user corrects that set to 75 kg × 5 in the log detail and returns
- **THEN** the summary no longer lists that record and the volume is updated

#### Scenario: Workout discarded elsewhere
- **GIVEN** the summary is open and the workout is discarded on another device
- **WHEN** the discard arrives through sync
- **THEN** the summary shows "This workout was discarded" with Done (assumed)

### Requirement: Summary layout and accessibility
The summary SHALL fit phones and tablets with content capped at a readable width on tablets (assumed), hold at 200% font scale in portrait and landscape, and give every icon, strip and victory a TalkBack description. Status and record meaning SHALL never rely on colour alone.

#### Scenario: Strip description
- **GIVEN** TalkBack is on
- **WHEN** focus reaches the status strip
- **THEN** it reads "5 of 6 exercises done, 1 skipped"

#### Scenario: Tablet
- **GIVEN** the summary is shown on the Tab S9 in landscape
- **WHEN** it is rendered
- **THEN** the content is centred at a readable width and the pinned actions are in reach

### Requirement: Summary works offline and signed out
The summary SHALL be built entirely on the device from local logs, with no network or account.

#### Scenario: Offline finish
- **GIVEN** the device is offline and the user is signed out
- **WHEN** the user finishes a workout
- **THEN** the full summary with victories, stats and volume is shown

### Requirement: Summary performance
Measured on the S25 Ultra with a release build: the summary SHALL show its first content within the screen transition, under 300 ms after Finish, with no spinner and with at least 95% of frames on time during its celebration and scrolling.

#### Scenario: Fast first content
- **GIVEN** a finished workout of 15 exercises and 90 sets with 10 years of earlier logs
- **WHEN** the summary opens
- **THEN** its content is shown within 300 ms without a spinner

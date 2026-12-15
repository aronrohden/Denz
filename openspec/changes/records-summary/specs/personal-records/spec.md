# Spec Delta

## Purpose

Derives personal records from the workout logs per exercise and equipment option, detects new records the moment a set is completed, and keeps every record correct after log edits, synced logs and threshold changes, offline and without syncing derived data.

## ADDED Requirements

### Requirement: Records are derived per exercise and equipment option
Records SHALL be computed from logged sets for each exercise and equipment option separately, and SHALL never be stored or entered as facts. Every shown record SHALL be the value a full recalculation from the current logs and thresholds gives. No record SHALL combine different equipment options of an exercise.

#### Scenario: Separate records per equipment
- **GIVEN** the user logged Bench press (Barbell) 5 × 100 kg and Bench press (Dumbbell) 5 × 40 kg per hand
- **WHEN** the records of Bench press are shown
- **THEN** Bench press (Barbell) shows heaviest 100 kg × 5
- **AND** Bench press (Dumbbell) shows heaviest 40 kg × 5 per hand

#### Scenario: No history gives no record
- **GIVEN** Lat pulldown (Cable) has never been logged
- **WHEN** its records are requested
- **THEN** no record is shown and nothing is shown as zero

### Requirement: Only completed working sets count
A record SHALL use only completed working sets of finished workouts (completed or auto-finished) and of the workout in progress on this device. Warm-up sets, skipped and pending sets, sets of discarded workouts, sets missing a value their tracking type needs, and out-of-range values SHALL never count. Another device's workout in progress SHALL count once it is finished (assumed).

#### Scenario: Warm-ups never count
- **GIVEN** the heaviest Squat (Barbell) set was a warm-up of 5 × 120 kg and the heaviest working set 5 × 100 kg
- **WHEN** the records of Squat (Barbell) are shown
- **THEN** the heaviest is 100 kg × 5

#### Scenario: Skipped sets never count
- **GIVEN** an auto-finished workout has a skipped Deadlift (Barbell) set holding the typed value 200 kg × 5
- **WHEN** the records of Deadlift (Barbell) are shown
- **THEN** the skipped set is not used

#### Scenario: Discarded workout never counts
- **GIVEN** the only Bench press (Barbell) set of 5 × 110 kg was in a workout that the user discarded
- **WHEN** the records are shown
- **THEN** 110 kg is not a record

#### Scenario: Out-of-range value never counts
- **GIVEN** a synced Bench press (Barbell) set holds a weight outside the allowed range
- **WHEN** the records are shown
- **THEN** that set is not used and the other sets' records are shown

#### Scenario: Another device's active workout
- **GIVEN** a workout is in progress on the tablet with a Bench press (Barbell) set of 5 × 105 kg, and it has synced to the phone
- **WHEN** the phone shows Bench press (Barbell) records
- **THEN** 105 kg is not used until that workout is finished

### Requirement: Heaviest weight at the qualifying reps
For Reps × Weight options with an entered weight, the heaviest record SHALL be the highest weight among sets with reps at or above the option's effective PB minimum reps, shown with that set's reps. With minimum reps 1 every set qualifies. Weight SHALL be compared in the option's entry scale (for example per hand).

#### Scenario: Minimum reps respected
- **GIVEN** the effective PB minimum reps for Bench press (Barbell) is 5, with past sets 3 × 90 kg and 5 × 80 kg
- **WHEN** the heaviest record is shown
- **THEN** it is 80 kg × 5

#### Scenario: Any set counts at minimum 1
- **GIVEN** the effective PB minimum reps for Bench press (Barbell) is 1, with past sets 3 × 90 kg and 5 × 80 kg
- **WHEN** the heaviest record is shown
- **THEN** it is 90 kg × 3

#### Scenario: More reps at the same top weight
- **GIVEN** the heaviest Bench press (Barbell) record is 80 kg × 5 and minimum reps is 5
- **WHEN** the user completes 80 kg × 7
- **THEN** the heaviest record stays 80 kg × 5 because the weight is not higher
- **AND** 80 kg × 7 is reported as a most-reps-at-a-weight record

### Requirement: Estimated one-rep max
For Reps × Weight options with the conventions total, per hand, single or stack, the estimated 1RM SHALL be the highest value of weight × (1 + reps / 30) (Epley, assumed) over sets with 1 to 12 reps (assumed) that also meet the effective PB minimum reps. A 1-rep set SHALL estimate its own weight. Bodyweight, weighted and assisted options SHALL have no estimated 1RM (assumed).

#### Scenario: Epley estimate
- **GIVEN** Bench press (Barbell) has the sets 5 × 80 kg and 3 × 85 kg and minimum reps 1
- **WHEN** the estimated 1RM is shown
- **THEN** it is 93.5 kg from 85 kg × 3

#### Scenario: High-rep sets are not estimated
- **GIVEN** Biceps curl (Dumbbell) has only sets of 15 reps
- **WHEN** its records are shown
- **THEN** no estimated 1RM is shown

#### Scenario: No estimate for assisted
- **GIVEN** Pull-up (Machine, assisted) was logged with 20 kg assistance × 8
- **WHEN** its records are shown
- **THEN** no estimated 1RM is shown

### Requirement: Most reps at a weight
For Reps × Weight options with an entered weight, the user SHALL have a most-reps record for each exact weight they have completed. A set SHALL be a new most-reps record only when an earlier counted set used the same weight with fewer reps. This record SHALL ignore the minimum reps threshold.

#### Scenario: More reps at a known weight
- **GIVEN** Bench press (Barbell) was done before with 8 × 60 kg at most
- **WHEN** the user completes 10 × 60 kg
- **THEN** a new most-reps record "60 kg × 10" is detected

#### Scenario: New weight is not a rep record
- **GIVEN** Bench press (Barbell) was never done with 62.5 kg
- **WHEN** the user completes 8 × 62.5 kg
- **THEN** no most-reps record is reported for 62.5 kg
- **BUT** a heaviest record is reported when 62.5 kg beats the heaviest record

### Requirement: Weight-entry conventions decide record direction
Records SHALL respect each option's weight-entry convention. Bodyweight options SHALL have only a most-reps-in-a-set record. Weighted options SHALL compare the added weight. Assisted options SHALL treat less assistance as better: the heaviest record becomes least assistance at the qualifying reps, and most reps at a weight compares sets with the same assistance.

#### Scenario: Assisted least assistance
- **GIVEN** Pull-up (Machine, assisted) was done with 30 kg assistance × 8 and with 20 kg assistance × 8, minimum reps 5
- **WHEN** the records are shown
- **THEN** the record is "20 kg assistance × 8"

#### Scenario: Assisted below the qualifying reps
- **GIVEN** the minimum reps is 5 and Pull-up (Machine, assisted) was done with 10 kg assistance × 3 and 20 kg assistance × 6
- **WHEN** the records are shown
- **THEN** the record is "20 kg assistance × 6"

#### Scenario: Bodyweight option
- **GIVEN** Push-up (Bodyweight) was done with 20, 25 and 18 reps
- **WHEN** the records are shown
- **THEN** the only record is most reps 25

#### Scenario: Weighted option
- **GIVEN** Pull-up (Bodyweight, weighted) was done with +10 kg × 5 and +15 kg × 5, minimum reps 5
- **WHEN** the records are shown
- **THEN** the heaviest record is "+15 kg × 5"

### Requirement: Reps, duration and distance records
Reps options SHALL have most reps in one set. Duration options SHALL have the longest duration. Distance options SHALL have the longest distance.

#### Scenario: Reps record
- **GIVEN** Crunch was done with 20, 30 and 25 reps
- **WHEN** the records are shown
- **THEN** most reps is 30

#### Scenario: Duration record
- **GIVEN** Plank was held for 1:30, 2:10 and 1:45
- **WHEN** the records are shown
- **THEN** the longest is 2:10

#### Scenario: Distance record
- **GIVEN** Walking (Treadmill) covered 3.0 km and 4.2 km
- **WHEN** the records are shown
- **THEN** the longest is 4.2 km

### Requirement: Distance and duration records with minimum distance for pace
Distance + Duration options SHALL have the longest distance over all counted sets, and the fastest pace (duration per distance) over sets whose distance is at or above the option's minimum distance. Without a minimum distance, every set with distance and duration above zero SHALL qualify for pace.

#### Scenario: Short sprint does not set the pace record
- **GIVEN** Running (Bodyweight) has a minimum distance of 5 km, with runs of 1 km in 4:00 and 5 km in 25:00
- **WHEN** the records are shown
- **THEN** the fastest pace is 5:00 /km from the 5 km run
- **AND** the longest distance is 5 km

#### Scenario: No qualifying run
- **GIVEN** Running (Bodyweight) has a minimum distance of 5 km and only 3 km runs
- **WHEN** the records are shown
- **THEN** the longest distance is 3 km and no pace record is shown

#### Scenario: Pace in miles
- **GIVEN** the distance unit is miles and the fastest qualifying run is 5 km in 25:00
- **WHEN** the pace record is shown
- **THEN** it is shown as 8:03 /mi

### Requirement: Weight and distance record with minimum distance
Weight + Distance options SHALL have the heaviest weight among sets whose distance is at or above the option's minimum distance, shown with that set's distance. Without a minimum distance, every set with a distance above zero SHALL qualify.

#### Scenario: Carry below the minimum distance
- **GIVEN** Farmer's carry (Dumbbell) has a minimum distance of 20 m, with 40 kg per hand for 10 m and 32 kg per hand for 30 m
- **WHEN** the records are shown
- **THEN** the record is 32 kg per hand for 30 m

### Requirement: What counts as a new record
A counted set SHALL be a new record of a type when it is strictly better than the best value of that type among all earlier counted sets of the same option. Equal values SHALL not be new records (assumed). A set SHALL never be new for a type with no earlier counted set of that type (first-time baseline, assumed). Order SHALL be by workout start, then completion time, then position (assumed).

#### Scenario: Tie is not a new record
- **GIVEN** the heaviest Bench press (Barbell) record is 80 kg × 5
- **WHEN** the user completes 80 kg × 5 again
- **THEN** no new record is detected

#### Scenario: First time sets a baseline
- **GIVEN** Goblet squat (Kettlebell) was never logged
- **WHEN** the user completes its first set of 12 × 16 kg
- **THEN** 16 kg × 12 becomes the record
- **BUT** it is not reported as a new record

#### Scenario: Two records in one workout
- **GIVEN** the heaviest Bench press (Barbell) record before today is 80 kg × 5
- **WHEN** the user completes 82.5 kg × 5 and then 85 kg × 5 in today's workout
- **THEN** both sets are detected as new heaviest records at the time they were completed

### Requirement: Records follow log changes
Records SHALL be recalculated when a set in any log is edited, added, removed, switched between completed and skipped, when a workout is discarded or restored, and when logs arrive through sync. Screens showing records SHALL update without being reopened.

#### Scenario: Correcting a typo
- **GIVEN** a past Bench press (Barbell) set was logged as 600 kg × 5 by mistake
- **WHEN** the user corrects it to 60 kg in the log detail
- **THEN** the records no longer use 600 kg

#### Scenario: Undo a discard
- **GIVEN** the user discarded a workout holding the Squat (Barbell) record and then tapped Undo
- **WHEN** the records are shown
- **THEN** the record from that workout is back

#### Scenario: Records update while shown
- **GIVEN** the workout screen shows the Bench press (Barbell) PB 80 kg × 5
- **WHEN** a synced log from another device with 85 kg × 5 arrives
- **THEN** the shown PB changes to 85 kg × 5 without leaving the screen

### Requirement: Records follow threshold changes
Changing an option's PB minimum reps or minimum distance, or the global "PB minimum reps (default)", SHALL recalculate the affected records. Options with their own threshold SHALL not be affected by the global default.

#### Scenario: Raising the global default
- **GIVEN** Bench press (Barbell) follows the global default and has sets 3 × 90 kg and 5 × 80 kg
- **WHEN** the user changes "PB minimum reps (default)" from 1 to 5
- **THEN** the Bench press (Barbell) heaviest record changes from 90 kg × 3 to 80 kg × 5

#### Scenario: Own threshold not affected
- **GIVEN** Deadlift (Barbell) has its own minimum reps of 3
- **WHEN** the user changes the global default from 1 to 5
- **THEN** the Deadlift (Barbell) records still use minimum reps 3

#### Scenario: Minimum distance change
- **GIVEN** Running (Bodyweight) has no minimum distance and its fastest pace comes from a 1 km run
- **WHEN** the user sets its minimum distance to 5 km
- **THEN** the fastest pace comes from runs of at least 5 km

### Requirement: Long recalculations show non-blocking progress
When a recalculation of many records takes longer than 300 ms (assumed), the screens that show the affected records SHALL keep showing the previous values with an "Updating records" indication with progress. Settings > Planning SHALL show the same progress while a threshold change is applied. No interaction SHALL be blocked.

#### Scenario: Default change on a long history
- **GIVEN** records are shown for many exercises and recalculating them after a default change takes longer than 300 ms
- **WHEN** the user changes "PB minimum reps (default)"
- **THEN** the Settings row shows "Updating records" with progress until the recalculation finishes
- **AND** the user can keep using Settings and leave it

#### Scenario: Previous values stay visible
- **GIVEN** a recalculation is running
- **WHEN** the user opens a screen that shows records
- **THEN** the previous records are shown with the "Updating records" indication and never a blank or a spinner in their place

### Requirement: New record detected when a set is completed
When the user completes a set in a workout and it is a new record, the set SHALL show a "New PB" badge with a trophy icon and the record type ("New PB · Heaviest"). The badge SHALL use the personal-record accent and never colour alone. Undoing or editing the set so it is no longer a record SHALL remove the badge.

#### Scenario: Badge on a new heaviest set
- **GIVEN** the heaviest Bench press (Barbell) record before today is 80 kg × 5
- **WHEN** the user taps SET DONE on 82.5 kg × 5
- **THEN** the set shows "New PB · Heaviest" with the trophy icon

#### Scenario: Several record types at once
- **GIVEN** the records before today are heaviest 80 kg × 5 and estimated 1RM 93.3 kg
- **WHEN** the user completes 85 kg × 5
- **THEN** one badge shows "New PB" and its detail lists Heaviest and Estimated 1RM

#### Scenario: Undo removes the badge
- **GIVEN** the last completed set shows "New PB · Heaviest"
- **WHEN** the user taps Undo last set
- **THEN** the badge disappears and the PB shown for the next set is the previous record

#### Scenario: Warm-up never celebrated
- **GIVEN** the heaviest Bench press (Barbell) record is 80 kg × 5
- **WHEN** the user completes a warm-up set of 85 kg × 5
- **THEN** no badge is shown

### Requirement: In-workout celebration
A new record at SET DONE SHALL play one short celebration on the badge, at most 500 ms (assumed), and one haptic tick when the "Haptic feedback on set done" setting in Settings > Workout is on (assumed: no separate setting). With the system "Remove animations" setting on, the badge SHALL appear without animation. TalkBack SHALL announce "New personal record" with the record.

#### Scenario: Celebration with animations on
- **GIVEN** system animations are on and "Haptic feedback on set done" is on
- **WHEN** a set becomes a new record
- **THEN** the badge animates once for at most 500 ms and one haptic tick is given

#### Scenario: Remove animations
- **GIVEN** the system "Remove animations" setting is on
- **WHEN** a set becomes a new record
- **THEN** the badge appears at once with no animation

#### Scenario: Haptics off
- **GIVEN** "Haptic feedback on set done" in Settings > Workout is off
- **WHEN** a set becomes a new record
- **THEN** no haptic is given

#### Scenario: TalkBack announcement
- **GIVEN** TalkBack is on
- **WHEN** a set becomes a new heaviest record of 82.5 kg × 5
- **THEN** TalkBack announces "New personal record, heaviest, 82.5 kilograms times 5"

### Requirement: PB shown during logging
The PB shown for each working set during a workout SHALL come from these records and replace the minimal PB of `workout-logging`. It SHALL include sets completed earlier in the same workout (assumed). The shown PB is the main record of the tracking type; tapping it SHALL open a rich tooltip listing every record of the exercise and equipment option.

#### Scenario: Main record shown per tracking type
- **GIVEN** Running (Bodyweight) has the records longest 10 km and fastest pace 5:00 /km
- **WHEN** a Running set is shown during a workout
- **THEN** its PB shows longest 10 km
- **AND** the tooltip lists longest 10 km and fastest pace 5:00 /km

#### Scenario: Earlier set in this workout counts
- **GIVEN** the heaviest Bench press (Barbell) record before today was 80 kg × 5 and the user completed 85 kg × 5 in set 1
- **WHEN** set 2 is shown
- **THEN** its PB shows 85 kg × 5

#### Scenario: Switching equipment switches records
- **GIVEN** Bench press is logged with Barbell and has Dumbbell records
- **WHEN** the user switches the equipment chip to Dumbbell
- **THEN** the PB shows the Bench press (Dumbbell) record

### Requirement: Records are shown in the user's units and region format
Weights SHALL show in kg or lb, distances in km or mi (metres below 1 km, assumed), durations as m:ss or h:mm:ss, pace per km or per mi, and numbers in the region's format. Changing a unit SHALL change only the display, never which set holds a record.

#### Scenario: Pounds
- **GIVEN** the weight unit is lb and the heaviest record is 100 kg × 5
- **WHEN** the record is shown
- **THEN** it reads 220.5 lb × 5

#### Scenario: Danish format
- **GIVEN** the region is da-DK and the estimated 1RM is 93.5 kg
- **WHEN** the record is shown
- **THEN** it reads 93,5 kg

### Requirement: Records work offline and signed out
Records SHALL be computed on the device from local logs only, with no network or account. All record behaviour SHALL be the same signed out, signed in and offline.

#### Scenario: Offline in the gym
- **GIVEN** the device is offline and the user is signed out
- **WHEN** the user completes a set that beats a record
- **THEN** the new record is detected and shown at once

### Requirement: Records are never synced
Records, new-record flags and recalculation state SHALL never be uploaded. Two devices with the same logs and thresholds SHALL show the same records.

#### Scenario: Devices agree after sync
- **GIVEN** the user is signed in on the phone and the tablet
- **WHEN** the phone logs a new Squat (Barbell) record and both devices have synced
- **THEN** the tablet shows the same Squat (Barbell) record
- **AND** no record data was part of the upload

### Requirement: Unreadable data never breaks records
Options with an unknown tracking type or weight-entry convention SHALL have no records and show none. Sets whose workout or exercise entry is missing SHALL not count. Nothing SHALL crash.

#### Scenario: Unknown tracking type
- **GIVEN** a synced exercise has a tracking type this app version does not know
- **WHEN** its sets are logged or viewed
- **THEN** no record is shown for it and other records are unaffected

### Requirement: Records performance
Measured on the S26 Ultra with a release build:
- Detecting whether a completed set is a new record SHALL take under 5 ms after the set is applied, off the main thread, and SHALL not delay SET DONE beyond its 50 ms target.
- Recalculating one option's records over 5,000 sets SHALL take under 20 ms (assumed).
- Recalculating the records of every option over 10 years of logs (100,000 sets) SHALL take under 3 s (assumed), off the main thread.

#### Scenario: Detection within budget
- **GIVEN** an option with 5,000 earlier sets
- **WHEN** a set is completed
- **THEN** new-record detection finishes within 5 ms

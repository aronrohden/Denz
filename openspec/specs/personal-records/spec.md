# personal-records Specification

## Purpose

Derives personal records from the workout logs per exercise and equipment option, detects new records the moment a set is completed, and keeps every record correct after log edits, synced logs and threshold changes, offline and without syncing derived data.

## Requirements

### Requirement: Records are derived per exercise and equipment option
Records SHALL be computed from logged sets for each exercise and equipment option separately, and SHALL never be stored or entered as facts. Every shown record SHALL be the value a full recalculation from the current logs and thresholds gives. No record SHALL combine different equipment options of an exercise.

#### Scenario: Separate records per equipment
- **GIVEN** the user logged Barbell Chest Press 5 × 100 kg and Dumbbell Chest Press 5 × 40 kg per hand
- **WHEN** the records of Chest Press are shown
- **THEN** Barbell Chest Press shows heaviest 100 kg × 5
- **AND** Dumbbell Chest Press shows heaviest 40 kg × 5 per hand

#### Scenario: No history gives no record
- **GIVEN** Cable Lat Pulldown has never been logged
- **WHEN** its records are requested
- **THEN** no record is shown and nothing is shown as zero

### Requirement: Only completed working sets count
A record SHALL use only completed working sets of finished workouts (completed or auto-finished) and of the workout in progress on this device. Warm-up sets, skipped and pending sets, sets of discarded workouts, sets missing a value their tracking type needs, and out-of-range values SHALL never count. Another device's workout in progress SHALL count once it is finished (assumed).

#### Scenario: Warm-ups never count
- **GIVEN** the heaviest Barbell Squat set was a warm-up of 5 × 120 kg and the heaviest working set 5 × 100 kg
- **WHEN** the records of Barbell Squat are shown
- **THEN** the heaviest is 100 kg × 5

#### Scenario: Skipped sets never count
- **GIVEN** an auto-finished workout has a skipped Barbell Deadlift set holding the typed value 200 kg × 5
- **WHEN** the records of Barbell Deadlift are shown
- **THEN** the skipped set is not used

#### Scenario: Discarded workout never counts
- **GIVEN** the only Barbell Chest Press set of 5 × 110 kg was in a workout that the user discarded
- **WHEN** the records are shown
- **THEN** 110 kg is not a record

#### Scenario: Out-of-range value never counts
- **GIVEN** a synced Barbell Chest Press set holds a weight outside the allowed range
- **WHEN** the records are shown
- **THEN** that set is not used and the other sets' records are shown

#### Scenario: Another device's active workout
- **GIVEN** a workout is in progress on the tablet with a Barbell Chest Press set of 5 × 105 kg, and it has synced to the phone
- **WHEN** the phone shows Barbell Chest Press records
- **THEN** 105 kg is not used until that workout is finished

### Requirement: Only sets of the current exercise setup count
A set SHALL count only while the tracking type and weight-entry convention it was logged with equal the current ones of its exercise and equipment option. Changing either SHALL recalculate the affected records.

#### Scenario: Changed exercise setup
- **GIVEN** Dumbbell Chest Press was logged with 5 × 40 kg per hand, and its weight entry was then changed to a single weight and logged with 5 × 30 kg
- **WHEN** its records are shown
- **THEN** the heaviest is 30 kg × 5 and the sets logged per hand are not used

#### Scenario: Exercise setup changed back
- **GIVEN** the sets logged per hand do not count because the weight entry was changed to a single weight
- **WHEN** the user changes the weight entry back to per hand
- **THEN** the heaviest is 40 kg × 5 per hand again

### Requirement: Heaviest weight at the qualifying reps
For Reps × Weight options with an entered weight, the heaviest record SHALL be the highest weight among sets with reps at or above the option's effective PB minimum reps, shown with that set's reps. With minimum reps 1 every set qualifies. Weight SHALL be compared in the option's entry scale (for example per hand).

#### Scenario: Minimum reps respected
- **GIVEN** the effective PB minimum reps for Barbell Chest Press is 5, with past sets 3 × 90 kg and 5 × 80 kg
- **WHEN** the heaviest record is shown
- **THEN** it is 80 kg × 5

#### Scenario: Any set counts at minimum 1
- **GIVEN** the effective PB minimum reps for Barbell Chest Press is 1, with past sets 3 × 90 kg and 5 × 80 kg
- **WHEN** the heaviest record is shown
- **THEN** it is 90 kg × 3

#### Scenario: More reps at the same top weight
- **GIVEN** the heaviest Barbell Chest Press record is 80 kg × 5 and minimum reps is 5
- **WHEN** the user completes 80 kg × 7
- **THEN** the heaviest record stays 80 kg × 5 because the weight is not higher
- **AND** 80 kg × 7 is reported as a most-reps-at-a-weight record

### Requirement: Estimated one-rep max
For Reps × Weight options with the conventions total, per hand, single or stack, the estimated 1RM SHALL be the highest value of weight × (1 + reps / 30) (Epley, assumed) over sets with 1 to 12 reps (assumed) that also meet the effective PB minimum reps. A 1-rep set SHALL estimate its own weight. Bodyweight, weighted and assisted options SHALL have no estimated 1RM (assumed).

#### Scenario: Epley estimate
- **GIVEN** Barbell Chest Press has the sets 5 × 80 kg and 3 × 85 kg and minimum reps 1
- **WHEN** the estimated 1RM is shown
- **THEN** it is 93.5 kg from 85 kg × 3

#### Scenario: High-rep sets are not estimated
- **GIVEN** Dumbbell Biceps Curl has only sets of 15 reps
- **WHEN** its records are shown
- **THEN** no estimated 1RM is shown

#### Scenario: No estimate for assisted
- **GIVEN** Assisted Machine Pull-Up was logged with 20 kg assistance × 8
- **WHEN** its records are shown
- **THEN** no estimated 1RM is shown

### Requirement: Most reps at a weight
For Reps × Weight options with an entered weight, the user SHALL have a most-reps record for each exact weight they have completed. A set SHALL be a new most-reps record only when an earlier workout has a counted set at the same weight and every earlier counted set at that weight has fewer reps; the first workout with a weight is the baseline for that weight. This record SHALL ignore the minimum reps threshold.

#### Scenario: More reps at a known weight
- **GIVEN** Barbell Chest Press was done before with 8 × 60 kg at most
- **WHEN** the user completes 10 × 60 kg
- **THEN** a new most-reps record "60 kg × 10" is detected

#### Scenario: New weight is not a rep record
- **GIVEN** Barbell Chest Press was never done with 62.5 kg
- **WHEN** the user completes 8 × 62.5 kg
- **THEN** no most-reps record is reported for 62.5 kg
- **BUT** a heaviest record is reported when 62.5 kg beats the heaviest record

#### Scenario: New weight done twice in one workout
- **GIVEN** Barbell Chest Press was done before, but never with 62.5 kg
- **WHEN** the user completes 8 × 62.5 kg and then 10 × 62.5 kg in the same workout
- **THEN** no most-reps record is reported for 62.5 kg
- **AND** the most reps at 62.5 kg is 10

### Requirement: Weight-entry conventions decide record direction
Records SHALL respect each option's weight-entry convention. Bodyweight options SHALL have only a most-reps-in-a-set record. Weighted options SHALL compare the added weight. Assisted options SHALL treat less assistance as better: the heaviest record becomes least assistance at the qualifying reps, and most reps at a weight compares sets with the same assistance.

#### Scenario: Assisted least assistance
- **GIVEN** Assisted Machine Pull-Up was done with 30 kg assistance × 8 and with 20 kg assistance × 8, minimum reps 5
- **WHEN** the records are shown
- **THEN** the record is "20 kg assistance × 8"

#### Scenario: Assisted below the qualifying reps
- **GIVEN** the minimum reps is 5 and Assisted Machine Pull-Up was done with 10 kg assistance × 3 and 20 kg assistance × 6
- **WHEN** the records are shown
- **THEN** the record is "20 kg assistance × 6"

#### Scenario: Bodyweight option
- **GIVEN** Push-Up was done with 20, 25 and 18 reps
- **WHEN** the records are shown
- **THEN** the only record is most reps 25

#### Scenario: Weighted option
- **GIVEN** Weighted Pull-Up was done with +10 kg × 5 and +15 kg × 5, minimum reps 5
- **WHEN** the records are shown
- **THEN** the heaviest record is "+15 kg × 5"

### Requirement: Exercises without equipment have records
Exercises without equipment SHALL have records of their tracking type like an option with the convention total, with the global "PB minimum reps (default)" and no minimum distance.

#### Scenario: Exercise without equipment
- **GIVEN** a Reps × Weight exercise without equipment has the sets 3 × 30 kg and 5 × 25 kg, and "PB minimum reps (default)" is 5
- **WHEN** the records are shown
- **THEN** the heaviest record is 25 kg × 5 and an estimated 1RM is shown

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
- **GIVEN** Treadmill Walking covered 3.0 km and 4.2 km
- **WHEN** the records are shown
- **THEN** the longest is 4.2 km

### Requirement: Distance and duration records with minimum distance for pace
Distance + Duration options SHALL have the longest distance over all counted sets, and the fastest pace (duration per distance) over sets whose distance is at least 10 m and at or above the option's minimum distance. Without a minimum distance, every set of at least 10 m with a duration above zero SHALL qualify for pace. The 10 m limit SHALL apply only to the pace record: a shorter set SHALL keep its values and SHALL still count for the longest distance.

#### Scenario: Short sprint does not set the pace record
- **GIVEN** Running has a minimum distance of 5 km, with runs of 1 km in 4:00 and 5 km in 25:00
- **WHEN** the records are shown
- **THEN** the fastest pace is 5:00 /km from the 5 km run
- **AND** the longest distance is 5 km

#### Scenario: No qualifying run
- **GIVEN** Running has a minimum distance of 5 km and only 3 km runs
- **WHEN** the records are shown
- **THEN** the longest distance is 3 km and no pace record is shown

#### Scenario: Pace in miles
- **GIVEN** the distance unit is miles and the fastest qualifying run is 5 km in 25:00
- **WHEN** the pace record is shown
- **THEN** it is shown as 8:03 /mi

#### Scenario: Near-zero distance has no pace
- **GIVEN** Running has no minimum distance and its only set is 0.05 m in 10:00, synced from another device
- **WHEN** the records are shown
- **THEN** no pace record is shown
- **AND** the set keeps its distance and is the longest-distance record

#### Scenario: Exactly the shortest distance
- **GIVEN** Running has no minimum distance, with sets of 9.9 m in 0:01 and 10 m in 0:02
- **WHEN** the records are shown
- **THEN** the fastest pace is that of the 10 m set

#### Scenario: Minimum distance below 10 m
- **GIVEN** an option has a minimum distance of 5 m and its only set is 8 m in 0:02
- **WHEN** the records are shown
- **THEN** no pace record is shown

### Requirement: Weight and distance record with minimum distance
Weight + Distance options SHALL have the heaviest weight among sets whose distance is at or above the option's minimum distance, shown with that set's distance. Without a minimum distance, every set with a distance above zero SHALL qualify. For assisted options less assistance SHALL be better, so the record is the least assistance.

#### Scenario: Carry below the minimum distance
- **GIVEN** Dumbbell Farmer's Carry has a minimum distance of 20 m, with 40 kg per hand for 10 m and 32 kg per hand for 30 m
- **WHEN** the records are shown
- **THEN** the record is 32 kg per hand for 30 m

#### Scenario: Assisted carry
- **GIVEN** an assisted Weight + Distance option without a minimum distance was done with 30 kg assistance for 20 m and then with 20 kg assistance for 20 m
- **WHEN** the records are shown
- **THEN** the record is the least assistance, 20 kg for 20 m

### Requirement: What counts as a new record
A counted set SHALL be a new record of a type when it is strictly better than the best value of that type among all earlier counted sets of the same option. Equal values SHALL not be new records (assumed). A set SHALL never be new for a type that has no value from an earlier workout: the whole first workout with a value of that type is its baseline, including a later set that beats an earlier one. Order SHALL be by workout start, then completion time, then position (assumed).

#### Scenario: Tie is not a new record
- **GIVEN** the heaviest Barbell Chest Press record is 80 kg × 5
- **WHEN** the user completes 80 kg × 5 again
- **THEN** no new record is detected

#### Scenario: First time sets a baseline
- **GIVEN** Kettlebell Goblet Squat was never logged
- **WHEN** the user completes its first set of 12 × 16 kg
- **THEN** 16 kg × 12 becomes the record
- **BUT** it is not reported as a new record

#### Scenario: The whole first workout is the baseline
- **GIVEN** Kettlebell Goblet Squat was never logged before today
- **WHEN** the user completes 12 × 16 kg and then 12 × 20 kg in today's workout
- **THEN** 20 kg × 12 becomes the record
- **BUT** neither set is reported as a new record

#### Scenario: Two records in one workout
- **GIVEN** the heaviest Barbell Chest Press record before today is 80 kg × 5
- **WHEN** the user completes 82.5 kg × 5 and then 85 kg × 5 in today's workout
- **THEN** both sets are detected as new heaviest records at the time they were completed

### Requirement: Records follow log changes
Records SHALL be recalculated when a set in any log is edited, added, removed, switched between completed and skipped, when a workout is discarded or restored, and when logs arrive through sync. Screens showing records SHALL update without being reopened.

#### Scenario: Correcting a typo
- **GIVEN** a past Barbell Chest Press set was logged as 600 kg × 5 by mistake
- **WHEN** the user corrects it to 60 kg in the log detail
- **THEN** the records no longer use 600 kg

#### Scenario: Undo a discard
- **GIVEN** the user discarded a workout holding the Barbell Squat record and then tapped Undo
- **WHEN** the records are shown
- **THEN** the record from that workout is back

#### Scenario: Records update while shown
- **GIVEN** the workout screen shows the Barbell Chest Press PB 80 kg × 5
- **WHEN** a synced log from another device with 85 kg × 5 arrives
- **THEN** the shown PB changes to 85 kg × 5 without leaving the screen

### Requirement: Records follow threshold changes
Changing an option's PB minimum reps or minimum distance, or the global "PB minimum reps (default)", SHALL recalculate the affected records. Options with their own threshold SHALL not be affected by the global default.

#### Scenario: Raising the global default
- **GIVEN** Barbell Chest Press follows the global default and has sets 3 × 90 kg and 5 × 80 kg
- **WHEN** the user changes "PB minimum reps (default)" from 1 to 5
- **THEN** the Barbell Chest Press heaviest record changes from 90 kg × 3 to 80 kg × 5

#### Scenario: Own threshold not affected
- **GIVEN** Barbell Deadlift has its own minimum reps of 3
- **WHEN** the user changes the global default from 1 to 5
- **THEN** the Barbell Deadlift records still use minimum reps 3

#### Scenario: Minimum distance change
- **GIVEN** Running has no minimum distance and its fastest pace comes from a 1 km run
- **WHEN** the user sets its minimum distance to 5 km
- **THEN** the fastest pace comes from runs of at least 5 km

### Requirement: Long recalculations show non-blocking progress
When a recalculation of many records takes longer than 300 ms (assumed), the screens that show the affected records SHALL keep showing the previous values with an "Updating records" indication with progress. The workout screen SHALL show it once, for the current exercise, also when its current set shows no PB. The workout summary SHALL show it also while it lists no new PB. No interaction SHALL be blocked.

#### Scenario: Default change on a long history
- **GIVEN** the workout screen shows records and recalculating them after a change of "PB minimum reps (default)" takes longer than 300 ms
- **WHEN** the recalculation runs
- **THEN** the workout screen shows "Updating records" with progress until it finishes
- **AND** the user can keep logging

#### Scenario: Previous values stay visible
- **GIVEN** the workout screen or a summary shows records
- **WHEN** a recalculation of them takes longer than 300 ms
- **THEN** the previous records are shown with the "Updating records" indication and never a blank or a spinner in their place

#### Scenario: Current set without a PB
- **GIVEN** the current set of the current exercise shows no PB
- **WHEN** a recalculation takes longer than 300 ms
- **THEN** the workout screen shows "Updating records" once, for the current exercise

#### Scenario: Summary without a PB
- **GIVEN** a summary is shown that lists no new PB
- **WHEN** a recalculation of its records takes longer than 300 ms
- **THEN** the summary shows "Updating records" until it finishes

### Requirement: New record detected when a set is completed
When the user completes a set in a workout and it is a new record, the set SHALL show one "New PB" badge with a trophy icon and one record type ("New PB · Heaviest"). The badge SHALL use the personal-record accent and never colour alone. Undoing or editing the set so it is no longer a record SHALL remove the badge.

#### Scenario: Badge on a new heaviest set
- **GIVEN** the Barbell Chest Press records before today are heaviest 80 kg × 5 and estimated 1RM 93.3 kg
- **WHEN** the user taps SET DONE on 82.5 kg × 5
- **THEN** the set shows one badge "New PB · Heaviest" with the trophy icon, although the estimated 1RM is beaten too

#### Scenario: Undo removes the badge
- **GIVEN** the last completed set shows "New PB · Heaviest"
- **WHEN** the user taps Undo last set
- **THEN** the badge disappears and the PB shown for the next set is the previous record

#### Scenario: Warm-up never celebrated
- **GIVEN** the heaviest Barbell Chest Press record is 80 kg × 5
- **WHEN** the user completes a warm-up set of 85 kg × 5
- **THEN** no badge is shown

### Requirement: The badge names one record
A set that beats several record types SHALL show one badge. It SHALL name the main record of the tracking type when the set beats it, otherwise the first beaten type in this order: heaviest (or least assistance), estimated 1RM, most reps at a weight; longest distance, fastest pace. Tapping the badge SHALL open the set's details, which list every record type the set beat.

#### Scenario: Several record types at once
- **GIVEN** the records before today are heaviest 80 kg × 5 and estimated 1RM 93.3 kg
- **WHEN** the user completes 85 kg × 5
- **THEN** one badge shows "New PB · Heaviest"
- **AND** tapping it lists Heaviest 85 kg × 5 and Estimated 1RM 99.2 kg

#### Scenario: Main record not beaten
- **GIVEN** the Barbell Chest Press records before today are heaviest 80 kg × 5 and estimated 1RM 93.3 kg
- **WHEN** the user completes 80 kg × 7
- **THEN** one badge shows "New PB · Estimated 1RM"
- **AND** tapping it lists Estimated 1RM 98.7 kg and most reps 80 kg × 7

### Requirement: In-workout celebration
A new record at SET DONE SHALL play one short celebration on the badge, at most 500 ms (assumed), and one haptic tick when the "Haptic feedback on set done" setting in Settings > Workout is on (assumed: no separate setting). With the system "Remove animations" setting on, the badge SHALL appear without animation. TalkBack SHALL announce "New personal record" with the one record the badge names.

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

#### Scenario: Several record types announced once
- **GIVEN** TalkBack is on
- **WHEN** a completed set of 85 kg × 5 beats both the heaviest and the estimated 1RM record
- **THEN** TalkBack announces only "New personal record, heaviest, 85 kilograms times 5"

### Requirement: Celebration only for sets completed on the workout screen
The celebration, its haptic and its announcement SHALL happen only for a set completed on the visible workout screen. A record set completed from the pinned notification, or otherwise while the workout screen is not shown, SHALL get the badge only, also when the screen is opened later.

#### Scenario: Record set completed from the notification
- **GIVEN** the workout screen is not shown and the next set beats the heaviest record
- **WHEN** the user completes that set from the pinned notification and then opens the workout screen
- **THEN** the set shows "New PB · Heaviest"
- **AND** no animation, haptic or announcement happens for it

### Requirement: Brief badge when the set is out of view
When a set that is to be celebrated has its badge out of view, for example because SET DONE moved on to the next exercise, the workout screen SHALL celebrate it on a brief badge instead. It SHALL show the set badge's content with the exercise's full name, and disappear by itself after about 2 s (assumed). The limits, haptic and announcement of the in-workout celebration SHALL apply once in total. It SHALL never take touches, or cover or delay SET DONE.

#### Scenario: Record on the last set of an exercise
- **GIVEN** the last set of Barbell Chest Press is current and the heaviest record is 80 kg × 5
- **WHEN** the user taps SET DONE on 82.5 kg × 5 and the next exercise becomes current
- **THEN** a brief badge shows the trophy, "New PB · Heaviest" and "Barbell Chest Press" in the personal-record accent
- **AND** it animates in once within 500 ms and disappears by itself after about 2 s

#### Scenario: Set badge in view
- **GIVEN** the completed set stays in view on the workout screen
- **WHEN** it becomes a new record
- **THEN** only the set's own badge is celebrated and no brief badge is shown

#### Scenario: Logging goes on under the brief badge
- **GIVEN** the brief badge is shown
- **WHEN** the user taps SET DONE, or anything beneath the badge
- **THEN** the tap works as if the badge were not there

#### Scenario: One haptic and one announcement
- **GIVEN** TalkBack and "Haptic feedback on set done" are on
- **WHEN** a new record is celebrated on the brief badge
- **THEN** one celebration haptic and one "New personal record" announcement are given, and the badge itself gets no TalkBack focus

#### Scenario: Brief badge with Remove animations
- **GIVEN** the system "Remove animations" setting is on
- **WHEN** a new record is celebrated on the brief badge
- **THEN** the badge appears without animation and disappears after about 2 s

#### Scenario: Record undone while the brief badge is shown
- **GIVEN** the brief badge is shown
- **WHEN** the user taps Undo last set
- **THEN** the brief badge disappears at once

#### Scenario: No brief badge for a set from the notification
- **GIVEN** a record set was completed from the pinned notification
- **WHEN** the workout screen is opened
- **THEN** no brief badge is shown

### Requirement: PB shown during logging
The PB shown for each working set during a workout SHALL come from these records and replace the minimal PB of `workout-logging`. It SHALL include sets completed earlier in the same workout (assumed). The shown PB is the main record of the tracking type; tapping it SHALL open the set's details (a rich tooltip, or a sheet when they are long), which list the records of the exercise and equipment option next to the target and last result.

#### Scenario: Main record shown per tracking type
- **GIVEN** Running has the records longest 10 km and fastest pace 5:00 /km
- **WHEN** a Running set is shown during a workout
- **THEN** its PB shows longest 10 km
- **AND** the details list longest 10 km and fastest pace 5:00 /km

#### Scenario: Earlier set in this workout counts
- **GIVEN** the heaviest Barbell Chest Press record before today was 80 kg × 5 and the user completed 85 kg × 5 in set 1
- **WHEN** set 2 is shown
- **THEN** its PB shows 85 kg × 5

#### Scenario: Switching equipment switches records
- **GIVEN** Chest Press is logged with Barbell and has Dumbbell records
- **WHEN** the user changes the equipment to Dumbbell
- **THEN** the PB shows the Dumbbell Chest Press record

### Requirement: Records listed in the set details
The set details SHALL list every record of the exercise and equipment option, except that most reps at a weight SHALL be listed for at most the 20 heaviest weights (least assistance for assisted options) (assumed). The records the set itself beat SHALL always be listed.

#### Scenario: Many weights
- **GIVEN** Barbell Chest Press was done with 25 different weights
- **WHEN** the user opens the set details
- **THEN** they list the heaviest, the estimated 1RM and most reps for the 20 heaviest weights

#### Scenario: Beaten record below the listed weights
- **GIVEN** Barbell Chest Press was done with 25 different weights and a set beat the most reps at the lightest one
- **WHEN** the user opens that set's details
- **THEN** the beaten record is listed among the records this set beat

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
- **WHEN** the phone logs a new Barbell Squat record and both devices have synced
- **THEN** the tablet shows the same Barbell Squat record
- **AND** no record data was part of the upload

### Requirement: Unreadable data never breaks records
Options with an unknown tracking type or weight-entry convention SHALL have no records and show none. Sets whose workout or exercise entry is missing SHALL not count. Nothing SHALL crash.

#### Scenario: Unknown tracking type
- **GIVEN** a synced exercise has a tracking type this app version does not know
- **WHEN** its sets are logged or viewed
- **THEN** no record is shown for it and other records are unaffected

### Requirement: Records performance
Measured on the S25 Ultra with a release build:
- Detecting whether a completed set is a new record SHALL take under 5 ms after the set is applied, off the main thread, and SHALL not delay SET DONE beyond its 50 ms target.
- Recalculating one option's records over 5,000 sets SHALL take under 20 ms (assumed).
- Recalculating the records of every option over 10 years of logs (100,000 sets) SHALL take under 3 s (assumed), off the main thread.

#### Scenario: Detection within budget
- **GIVEN** an option with 5,000 earlier sets
- **WHEN** a set is completed
- **THEN** new-record detection finishes within 5 ms

### Requirement: Least-assistance records say assistance once
Where the record name "Least assistance" stands in front of a value, shown or spoken, the value SHALL leave out the word "assistance", also in the value it beat on the same line. Where a value stands without that name, it SHALL keep the word, as in "20 kg assistance × 8".

#### Scenario: Set details
- **GIVEN** the least-assistance record of Assisted Machine Pull-Up is 20 kg × 8
- **WHEN** the set details list the records
- **THEN** they show "Least assistance 20 kg × 8" with its date

#### Scenario: Workout summary
- **GIVEN** the record of Assisted Machine Pull-Up before the workout was 30 kg assistance × 8 and the workout had 20 kg assistance × 8
- **WHEN** the summary is shown
- **THEN** it lists "Least assistance 20 kg × 8, was 30 kg × 8"
- **AND** TalkBack reads "least assistance 20 kilograms times 8, was 30 kilograms times 8"

#### Scenario: Spoken celebration
- **GIVEN** TalkBack is on and the least-assistance record is 30 kg × 8
- **WHEN** the user completes a set with 20 kg assistance × 8
- **THEN** TalkBack announces "New personal record, least assistance, 20 kilograms times 8"

#### Scenario: Assisted carry
- **GIVEN** an assisted Weight + Distance option has the record 20 kg assistance for 20 m
- **WHEN** the set details list the records
- **THEN** the record line names "Least assistance" and shows 20 kg and 20 m without a second "assistance"

#### Scenario: Value without the name
- **GIVEN** the least-assistance record of Assisted Machine Pull-Up is 20 kg × 8
- **WHEN** the PB of a set is shown during a workout
- **THEN** it still reads "20 kg assistance × 8"

### Requirement: Updating records takes no room on the workout screen
On the workout screen, the "Updating records" indication SHALL NOT move other content or cover any text. It SHALL be a text pill beside the gym when that fits, otherwise a thin progress line on the edge of the gym chip. TalkBack SHALL read both as "Updating records" with the percentage.

#### Scenario: Pill fits beside the gym
- **GIVEN** the font scale is 100% and the gym is "Home"
- **WHEN** a recalculation takes longer than 300 ms during a workout
- **THEN** the pill "Updating records" with its progress is shown beside the gym chip
- **AND** the workout content below keeps its position

#### Scenario: No room at a large font size
- **GIVEN** the font scale is 200% on a phone and the pill does not fit beside the gym chip
- **WHEN** a recalculation takes longer than 300 ms during a workout
- **THEN** a thin progress line on the gym chip's edge shows the progress, and no pill is shown
- **AND** the gym name stays fully readable and the content below keeps its position

#### Scenario: No room beside a long gym name
- **GIVEN** the gym's name leaves too little room for the pill
- **WHEN** a recalculation is 40% done on the workout screen
- **THEN** the progress line on the gym chip's edge is 40% filled and covers no part of the name
- **AND** TalkBack reads it as "Updating records 40%"

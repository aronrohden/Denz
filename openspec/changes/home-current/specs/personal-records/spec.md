# Spec Delta

## ADDED Requirements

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

## MODIFIED Requirements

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

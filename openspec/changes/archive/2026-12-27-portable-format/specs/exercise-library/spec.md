# Spec Delta

## ADDED Requirements

### Requirement: Default exercises are available on first launch
On first launch the app SHALL offer, without network or sign-in, the full library of default exercises (`default-content`). It SHALL cover every tracking type and every convention. Default items SHALL be added once, keep one identity on every device, and never be changed back or brought back after the user edits or deletes them.

#### Scenario: Coverage
- **GIVEN** the app is launched for the first time offline and signed out
- **WHEN** the Exercises tab is shown
- **THEN** at least one exercise exists for each of the six tracking types
- **AND** at least one equipment option exists for each of the seven conventions

#### Scenario: Not duplicated
- **GIVEN** the default exercises exist
- **WHEN** the app is restarted or updated, or a second signed-in device with its own default exercises syncs
- **THEN** each default exercise exists exactly once

#### Scenario: Deleted default exercise stays deleted
- **GIVEN** the user deleted the unused default exercise Crunch
- **WHEN** the app is restarted or updated
- **THEN** Crunch is not shown again

#### Scenario: Edited default exercise is kept
- **GIVEN** the user changed Chest Press's cooldown to 3:00
- **WHEN** the app is restarted or updated
- **THEN** Chest Press's cooldown is still 3:00

### Requirement: Untouched default items are not the user's local data
Default muscle groups, equipment types, variations, exercises and options the user never changed, archived or deleted SHALL NOT count as the user's own data when sign-in checks for local data. After the device's local data is wiped, the default items SHALL be offered again.

#### Scenario: Untouched default items are not local data
- **GIVEN** a fresh install where the user changed nothing, and an account that already has cloud data
- **WHEN** the user signs in
- **THEN** sign-in treats the device as having no local data and uses the cloud data without the "local data will be lost" prompt

#### Scenario: Edited default item is local data
- **GIVEN** the user changed Chest Press's cooldown while signed out
- **WHEN** the user signs in to an account that already has cloud data
- **THEN** sign-in treats the device as having local data

#### Scenario: Default items come back after a wipe
- **GIVEN** the user chose to wipe local data, on sign-out or with "Use my cloud data"
- **WHEN** the wipe has finished
- **THEN** the default muscle groups, equipment types, variations and exercises are offered again
- **BUT** a default item that the account had deleted stays deleted after the next sync

## MODIFIED Requirements

### Requirement: Exercises tab lists the library
The Exercises tab SHALL list each live, non-archived exercise once, sorted by movement and then by variations in the region's alphabetical order, without a variation first. Each row SHALL show the icon, the variations above the more prominent movement, the muscle tags in role order and all equipment option names as clearly readable text. Incomplete exercises SHALL carry an "Incomplete" pill. Stored data SHALL show at once, with no blocking spinner.

#### Scenario: Rows
- **GIVEN** the default exercises exist
- **WHEN** the Exercises tab is shown
- **THEN** each exercise is shown once with its icon, variations, movement, muscles and equipment

#### Scenario: Variations of a movement stay together
- **GIVEN** the exercises Incline Chest Press, Crunch, Chest Press and Decline Chest Press
- **WHEN** the list is shown
- **THEN** the order is Chest Press, Decline Chest Press, Incline Chest Press, Crunch

#### Scenario: Incomplete exercise
- **GIVEN** an exercise has a movement but no equipment option
- **WHEN** the list is shown
- **THEN** its row carries an "Incomplete" pill with an icon
- **AND** tapping the pill explains that the exercise needs at least one equipment option

#### Scenario: Many exercises
- **GIVEN** the library holds 1,000 exercises
- **WHEN** the user scrolls from the top to the bottom of the list
- **THEN** every row is shown in the list's order and scrolling stays smooth

### Requirement: Each exercise has a default cooldown
Each exercise SHALL have a default cooldown (rest after a set), 90 s for a new exercise and for every default exercise. It SHALL be set with a duration picker from 0 s to 10 min in 5-second steps (assumed) and shown as minutes and seconds, for example "1:30".

#### Scenario: Default
- **WHEN** a new exercise is created
- **THEN** its cooldown is 1:30

#### Scenario: Change cooldown
- **WHEN** the user sets an exercise's cooldown to 2:00
- **THEN** 120 s is stored and "2:00" is shown

#### Scenario: Limits
- **WHEN** the user tries to go below 0:00 or above 10:00
- **THEN** the picker stops at 0:00 and at 10:00

### Requirement: Default exercises are named consistently
Default movements, variations and equipment types SHALL be written in title case, so that generated names read as one name. Exercises that would still differ with the same equipment and variation SHALL be separate exercises. Another word for the same movement SHALL be an alternate name.

#### Scenario: Chest Press and its variation
- **GIVEN** the app is launched for the first time
- **WHEN** the Exercises tab is shown
- **THEN** Chest Press and Incline Chest Press are separate exercises, both also known as "Bench Press"
- **BUT** no exercise has the movement "Bench Press"

#### Scenario: Names read as one
- **WHEN** the full names of all default exercises and options are built
- **THEN** every word that is not a short linking word starts with a capital letter, for example "Barbell Back Squat" and "Trap Bar Deadlift"

## RENAMED Requirements

- FROM: `### Requirement: Starter exercises are named consistently`
- TO: `### Requirement: Default exercises are named consistently`

## REMOVED Requirements

### Requirement: A starter set of exercises is available on first launch
**Reason**: The full default library replaces the small starter set.
**Migration**: "Default exercises are available on first launch" carries the same rules. Starter items keep their identity and the user's edits.

### Requirement: Untouched starter items are not the user's local data
**Reason**: The rule now covers all default items.
**Migration**: "Untouched default items are not the user's local data" carries the same rules.

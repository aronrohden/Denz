# Spec Delta

## Purpose

Keeps the user's library of exercises: how each one is tracked, which muscles it works, which equipment it can be done with and how a weight is read for each option, its default rest and its personal-record threshold. The Plan > Exercises tab lets the user browse, search, create and adapt the library.

## ADDED Requirements

### Requirement: Plan shows its sub-tabs
The Plan destination SHALL show the sub-tabs Calendar, Programs, Exercises and Gyms, in that order, below its top app bar. In this change only Exercises has content. The other three SHALL show a placeholder saying their content arrives in a later version (assumed). Plan SHALL first open on Exercises (assumed until `scheduling-calendar` sets the final default).

#### Scenario: Tabs shown
- **WHEN** the user selects Plan
- **THEN** the tabs Calendar, Programs, Exercises and Gyms are shown in that order
- **AND** Exercises is selected and shows the exercise list

#### Scenario: Placeholder tab
- **GIVEN** Plan is shown
- **WHEN** the user taps Gyms
- **THEN** a placeholder says gyms arrive in a later version
- **BUT** no error and no empty white screen is shown

#### Scenario: Tab and list state kept
- **GIVEN** the user selected Programs after scrolling the Exercises list
- **WHEN** the user switches to Home and back to Plan, rotates the device, or the process is restored after being killed in the background
- **THEN** Programs is still selected
- **AND** returning to Exercises shows the earlier scroll position, search text and filters

#### Scenario: Tabs at large font
- **GIVEN** the font scale is 200% on a phone
- **WHEN** Plan is shown
- **THEN** every tab label is readable and every tab can be reached, by scrolling the tab row if needed

#### Scenario: TalkBack on tabs
- **GIVEN** TalkBack is on
- **WHEN** focus moves to the Exercises tab
- **THEN** TalkBack announces "Exercises", that it is a tab, its position and its selected state

### Requirement: Exercises tab lists the library
The Exercises tab SHALL list the user's live, non-archived exercises sorted by name in the region's alphabetical order. Each row SHALL show the exercise's icon, name, its muscle tags in role order and its equipment option names. Incomplete exercises SHALL carry an "Incomplete" pill. The list SHALL show stored data at once, with no blocking spinner.

#### Scenario: Rows
- **GIVEN** the starter set exists
- **WHEN** the Exercises tab is shown
- **THEN** each exercise is shown once, sorted by name, with its icon, name, muscles and equipment

#### Scenario: Incomplete exercise
- **GIVEN** an exercise has a name but no equipment option
- **WHEN** the list is shown
- **THEN** its row carries an "Incomplete" pill with an icon
- **AND** tapping the pill explains that the exercise needs at least one equipment option

#### Scenario: Many exercises
- **GIVEN** the library holds 1,000 exercises
- **WHEN** the user scrolls from the top to the bottom of the list
- **THEN** every row is shown in name order and scrolling stays smooth

### Requirement: Search finds exercises as the user types
A search field SHALL stay pinned above the list and SHALL NOT scroll away. The list SHALL update on every keystroke to exercises whose name contains the typed text, ignoring case, accents and surrounding spaces (assumed). Search text SHALL be capped at 100 characters (assumed). Clearing the search SHALL show the full list again.

#### Scenario: Type to search
- **GIVEN** the library contains "Bench press" and "Incline bench press"
- **WHEN** the user types "BENCH"
- **THEN** both exercises are listed
- **AND** no other exercise is listed

#### Scenario: Accents ignored
- **GIVEN** an exercise named "Développé couché"
- **WHEN** the user types "developpe"
- **THEN** that exercise is listed

#### Scenario: Search stays reachable
- **GIVEN** the user scrolled far down the list
- **WHEN** the user looks for the search field
- **THEN** it is still visible above the list

#### Scenario: No results
- **WHEN** the search and filters match no exercise
- **THEN** a message says no exercises match, with an action to clear search and filters

### Requirement: Filters narrow the list
The Exercises tab SHALL offer filters by muscle group and by equipment type, each allowing several choices, and a "Show archived" filter. An exercise SHALL match a muscle group filter when any of its tags, in any role, is selected, and an equipment filter when any of its options uses a selected type. Filters SHALL combine with each other and with search (assumed).

#### Scenario: Muscle filter matches any role
- **GIVEN** Bench press has Triceps as Secondary and Triceps pushdown has Triceps as Primary
- **WHEN** the user filters by Triceps
- **THEN** both exercises are listed

#### Scenario: Combined filters
- **WHEN** the user filters by Chest and by Dumbbell and types "press"
- **THEN** only exercises tagged with Chest, with a Dumbbell option and with "press" in the name are listed

#### Scenario: Show archived
- **GIVEN** an exercise is archived
- **WHEN** the user turns on Show archived
- **THEN** the archived exercise is listed with an archived icon and label

### Requirement: User can create exercises
A pinned "New exercise" action SHALL open the exercise editor. The exercise SHALL be stored as soon as its name is valid, with tracking type Reps × Weight (assumed), no muscle tags, no equipment options and a 90 s cooldown. Leaving before a valid name is entered SHALL store nothing. Changes SHALL save automatically, with no Save button.

#### Scenario: Create an exercise
- **GIVEN** the Exercises tab is shown
- **WHEN** the user taps New exercise and types "Landmine press"
- **THEN** "Landmine press" is stored and listed with an "Incomplete" pill until an equipment option is added

#### Scenario: Leave without a name
- **GIVEN** the user tapped New exercise
- **WHEN** the user leaves the editor without typing a name
- **THEN** no exercise is stored

#### Scenario: Process death while editing
- **GIVEN** the user typed "Landmine press" in a new exercise
- **WHEN** the system kills the app in the background and the user returns
- **THEN** the exercise "Landmine press" exists with the values entered

### Requirement: Exercise names are validated
An exercise name SHALL be trimmed, 1 to 60 characters (assumed, counted as Unicode code points) and free of line breaks and other control characters. An invalid name SHALL show an inline error and SHALL NOT be stored. A name already used by another exercise SHALL be allowed but SHALL show a hint that another exercise has this name (assumed).

#### Scenario: Invalid names
- **WHEN** the user enters only spaces, 61 characters, or a name with a line break
- **THEN** an inline error is shown and the name is not stored

#### Scenario: Same name as another exercise
- **GIVEN** an exercise "Curl" exists
- **WHEN** the user names a new exercise "curl"
- **THEN** the name is stored
- **AND** a hint says another exercise has this name

### Requirement: Each exercise has an icon
Each exercise SHALL show an icon chosen from a fixed set of app icons (assumed). A new exercise SHALL get the icon of its tracking type until the user picks another. Every icon SHALL have a TalkBack description and a long-press name.

#### Scenario: Default icon follows tracking type
- **GIVEN** a new exercise whose icon was never picked
- **WHEN** the user changes its tracking type to Distance + Duration
- **THEN** its icon changes to the Distance + Duration icon

#### Scenario: Picked icon is kept
- **GIVEN** the user picked an icon for an exercise
- **WHEN** the user changes its tracking type
- **THEN** the picked icon stays

### Requirement: Each exercise has a tracking type
Each exercise SHALL have exactly one tracking type that defines the values a set records: Reps × Weight (reps and weight), Reps (reps), Duration (time), Distance (distance), Distance + Duration (distance and time) or Weight + Distance (weight and distance).

#### Scenario: Values per tracking type
- **WHEN** the values a set records are asked for each tracking type
- **THEN** Reps × Weight gives reps and weight, Reps gives reps, Duration gives time, Distance gives distance, Distance + Duration gives distance and time, and Weight + Distance gives weight and distance

#### Scenario: Change tracking type
- **GIVEN** an exercise with tracking type Reps × Weight that no plan or log refers to
- **WHEN** the user changes it to Duration
- **THEN** the exercise's tracking type is stored as Duration

### Requirement: Tracking types can be extended without losing data
More tracking types SHALL be addable in later versions without changing stored exercises. If the app reads an exercise with a tracking type it does not know, for example synced from a newer version, it SHALL keep the stored type unchanged, list the exercise with an "Unsupported" pill and not let its tracking type or options be edited (assumed).

#### Scenario: Unknown tracking type from a newer version
- **GIVEN** a synced exercise uses a tracking type this app version does not know
- **WHEN** the Exercises tab is shown
- **THEN** the exercise is listed with an "Unsupported" pill that says to update the app
- **AND** its stored tracking type is unchanged after the user renames it

### Requirement: Exercises have up to three muscle tags
An exercise SHALL have at most three muscle tags with the roles Primary, Secondary and Tertiary, each a different muscle group. Secondary needs a Primary and Tertiary needs a Secondary. Tags SHALL be picked from live, non-archived groups, and a new group can be added from the picker (assumed). An exercise without tags SHALL show a hint that it is not checked for recovery.

#### Scenario: Tag three muscles
- **WHEN** the user tags Bench press with Chest as Primary, Triceps as Secondary and Front delts as Tertiary
- **THEN** the exercise shows the three tags in that order

#### Scenario: No fourth tag and no repeats
- **GIVEN** an exercise has three tags
- **WHEN** the user opens the muscle picker
- **THEN** no fourth tag can be added
- **AND** a group already tagged cannot be picked for another role

#### Scenario: Removing the Primary
- **GIVEN** an exercise tagged Chest (Primary), Triceps (Secondary), Front delts (Tertiary)
- **WHEN** the user removes Chest
- **THEN** Triceps becomes Primary and Front delts becomes Secondary (assumed)

#### Scenario: Add a group from the picker
- **WHEN** the user types "Serratus" in the muscle picker and chooses to add it
- **THEN** the muscle group "Serratus" is created with 48 h recovery and tagged on the exercise

### Requirement: Every muscle tag counts fully
All of an exercise's muscle tags SHALL count fully whenever the muscles an exercise works are asked for, such as for recovery and rest timing. The roles SHALL only decide how strongly a muscle is shown. Tags on muscle groups that are archived SHALL still count, and tags on deleted muscle groups SHALL NOT.

#### Scenario: All roles count
- **GIVEN** Bench press is tagged Chest (Primary), Triceps (Secondary), Front delts (Tertiary)
- **WHEN** the muscles Bench press works are asked for
- **THEN** Chest, Triceps and Front delts are all included with equal weight

#### Scenario: Archived group still counts
- **GIVEN** Neck is archived and tagged on Shrug
- **WHEN** the muscles Shrug works are asked for
- **THEN** Neck is included

### Requirement: Exercises have equipment options
An exercise SHALL have one or more equipment options to be complete. Each option names one equipment type and one weight-entry convention. The same type MAY appear twice with different conventions, such as Dumbbell per hand and Dumbbell single implement, but SHALL NOT appear twice with the same one. Options keep the user's order (assumed).

#### Scenario: Add an option
- **GIVEN** an incomplete exercise "Landmine press"
- **WHEN** the user adds Barbell
- **THEN** a Barbell option with Barbell's default convention is added
- **AND** the exercise is no longer incomplete

#### Scenario: Same equipment with two conventions
- **GIVEN** an exercise has the option Dumbbell per hand
- **WHEN** the user adds Dumbbell again and sets it to single implement
- **THEN** the exercise has both options, labelled so the user can tell them apart, for example "Dumbbell (pair)" and "Dumbbell (single)"

#### Scenario: Duplicate option refused
- **GIVEN** an exercise has the option Dumbbell per hand
- **WHEN** the user sets a second Dumbbell option to per hand
- **THEN** an inline message says this option already exists and the change is not stored

#### Scenario: Only live types offered
- **GIVEN** Smith machine is archived
- **WHEN** the user adds equipment to an exercise
- **THEN** Smith machine is not offered

### Requirement: Weight-entry conventions define how a weight is read
Each convention SHALL define what the entered weight means, the load it gives and which direction is better. Per hand and single implement SHALL be distinct, so pair and single loads never mix. Assisted SHALL be the only convention where less is better, and its "go heavier" step SHALL be one step less assistance.

#### Scenario: Meaning of each convention
- **WHEN** a weight W is entered with bodyweight B
- **THEN** total incl. bar means a load of W including the bar
- **AND** per hand means W in each hand, a load of 2 × W
- **AND** single implement means one implement of W, and stack means the machine setting W
- **AND** bodyweight means no weight is entered and the load is B
- **AND** weighted means W is added, a load of B + W
- **AND** assisted means W of help, a load of B − W

#### Scenario: Assisted reverses the better direction
- **GIVEN** an assisted pull-up option and the Machine increment of 5 kg
- **WHEN** a better result and the next harder step are asked for
- **THEN** 20 kg assistance is better than 25 kg
- **AND** the next harder step from 25 kg is 20 kg

#### Scenario: Other conventions prefer more weight
- **GIVEN** a Barbell total incl. bar option with a 2.5 kg increment
- **WHEN** a better result and the next harder step are asked for
- **THEN** 100 kg is better than 97.5 kg and the next harder step from 100 kg is 102.5 kg

### Requirement: Conventions apply only to tracking types with weight
The weight-entry convention SHALL be shown and editable only when the tracking type records weight (Reps × Weight, Weight + Distance). For other tracking types the convention SHALL be hidden and SHALL NOT affect anything. A stored convention SHALL be kept and shown again if the type is changed back (assumed).

#### Scenario: Hidden for Duration
- **GIVEN** Plank has tracking type Duration and a Bodyweight option
- **WHEN** the editor is shown
- **THEN** no weight-entry convention is shown for its option

#### Scenario: Kept across a type change
- **GIVEN** an exercise has a Dumbbell per hand option and tracking type Reps × Weight
- **WHEN** the user changes the tracking type to Reps and back to Reps × Weight
- **THEN** the option is still per hand

### Requirement: Each exercise has a default cooldown
Each exercise SHALL have a default cooldown (rest after a set), 90 s for a new exercise and for every starter exercise. It SHALL be set with a duration picker from 0 s to 10 min in 5-second steps (assumed) and shown as minutes and seconds, for example "1:30".

#### Scenario: Default
- **WHEN** a new exercise is created
- **THEN** its cooldown is 1:30

#### Scenario: Change cooldown
- **WHEN** the user sets an exercise's cooldown to 2:00
- **THEN** 120 s is stored and "2:00" is shown

#### Scenario: Limits
- **WHEN** the user tries to go below 0:00 or above 10:00
- **THEN** the picker stops at 0:00 and at 10:00

### Requirement: Each equipment option has a PB qualifying threshold
Each option SHALL have a PB qualifying threshold that follows a default unless set. For Reps × Weight it is the minimum reps (1 to 50, assumed), defaulting to the global default. For Distance + Duration and Weight + Distance it is a minimum distance in the user's distance unit, defaulting to any distance (assumed). Other tracking types have none.

#### Scenario: Follows the global default
- **GIVEN** the global PB minimum reps default is 1 and Bench press's Barbell option has no own threshold
- **WHEN** the option's threshold is shown
- **THEN** it shows "1 rep (default)"

#### Scenario: Own threshold per option
- **WHEN** the user sets Bench press's Barbell option to 8 reps
- **THEN** that option's threshold is 8 reps
- **BUT** Bench press's Dumbbell option still follows the default

#### Scenario: Back to the default
- **GIVEN** an option has its own threshold of 8 reps
- **WHEN** the user chooses "Use default"
- **THEN** the option follows the global default again

#### Scenario: Minimum distance in the user's unit
- **GIVEN** the distance unit is km and the region is da-DK
- **WHEN** the user sets Running's Treadmill option to a minimum distance of "5"
- **THEN** 5 km is stored and shown as "5 km"

#### Scenario: Invalid threshold
- **WHEN** the user enters 0 or 51 reps, or a negative distance
- **THEN** an inline error states the allowed range
- **BUT** no value is stored

#### Scenario: Not offered for Duration
- **GIVEN** Plank has tracking type Duration
- **WHEN** its editor is shown
- **THEN** no PB threshold is shown

### Requirement: Settings Planning holds the PB minimum reps default
Settings SHALL show a Planning section between General and About with "PB minimum reps (default)", a whole number from 1 to 50 (assumed), starting at 1, meaning any set counts. Options without their own threshold SHALL follow it at once. It SHALL be a user preference that syncs with the account.

#### Scenario: Planning section
- **WHEN** the user opens Settings
- **THEN** a Planning section is shown between General and About with "PB minimum reps (default)" set to 1

#### Scenario: Change the default
- **GIVEN** Bench press's Barbell option follows the default and its Dumbbell option has its own threshold of 8
- **WHEN** the user sets the default to 5
- **THEN** the Barbell option shows "5 reps (default)"
- **BUT** the Dumbbell option still shows 8 reps

#### Scenario: Invalid value
- **WHEN** the user enters 0 or 51
- **THEN** an inline error states the range 1 to 50 and the value is not stored

#### Scenario: Offline and signed out
- **GIVEN** the device is offline and the user is signed out
- **WHEN** the user changes the default
- **THEN** it applies at once and is kept for upload after a later sign-in

#### Scenario: Synced to another device
- **GIVEN** the user is signed in on a phone and a tablet
- **WHEN** the user sets the default to 5 on the phone and both sync
- **THEN** the tablet shows 5

### Requirement: Exercise editor shows essentials first
The editor SHALL show the name, tracking type, Primary muscle and equipment options first. Secondary and Tertiary muscles, icon, cooldown, conventions and PB thresholds SHALL be one step deeper, for example in an expandable "More" section or per option (assumed). Every value SHALL save automatically, and removals SHALL use an undo snackbar.

#### Scenario: Essentials first
- **WHEN** the user opens an exercise
- **THEN** name, tracking type, Primary muscle and equipment options are visible without expanding anything

#### Scenario: Remove an option with undo
- **GIVEN** an exercise has two equipment options
- **WHEN** the user removes one and taps Undo
- **THEN** the option is back with its convention, threshold and position

#### Scenario: Large text and TalkBack
- **GIVEN** the font scale is 200% and TalkBack is on
- **WHEN** the user edits every field of an exercise
- **THEN** every field is readable, reachable and announced with its name and value

#### Scenario: Tablet
- **GIVEN** a tablet window at least 600 dp wide
- **WHEN** the Exercises tab or the editor is shown
- **THEN** the content is shown in a readable column next to the navigation rail (assumed: content width is capped)

### Requirement: Meaning-changing edits are locked once used
Once an exercise is referenced by a program or a workout log (from later changes), its tracking type SHALL NOT be changeable, and the convention of an option referenced by a log SHALL NOT be changeable (assumed). The editor SHALL show why, for example in a rich tooltip on a lock icon. Name, icon, muscles, cooldown and thresholds stay editable.

#### Scenario: Tracking type locked
- **GIVEN** an exercise is referenced by a program
- **WHEN** the user opens its editor
- **THEN** the tracking type shows a lock icon and cannot be changed
- **AND** tapping the lock explains that the exercise is in use

#### Scenario: Unused exercise is free to change
- **GIVEN** no program or log refers to an exercise
- **WHEN** the user changes its tracking type
- **THEN** the change is stored

### Requirement: An exercise in use can only be archived
An exercise referenced by a program or a workout log, and an option referenced by a log, SHALL offer only Archive, not Delete (assumed). Unreferenced exercises and options SHALL offer Delete too, kept as a deletion record so it can sync. Archive and Delete SHALL take effect at once with an undo snackbar.

#### Scenario: Delete an unused exercise
- **GIVEN** "Landmine press" is not referenced by any program or log
- **WHEN** the user deletes it from its row actions
- **THEN** it disappears from the list and an undo snackbar is shown

#### Scenario: Archive a used exercise
- **GIVEN** Bench press is referenced by a program
- **WHEN** the user opens its row actions
- **THEN** Archive is offered but Delete is not, with a hint that it is in use

#### Scenario: Archived exercise keeps its references
- **GIVEN** Bench press is referenced by a program
- **WHEN** the user archives it
- **THEN** it disappears from the list and from new choices
- **BUT** the program still shows Bench press

#### Scenario: Restore an archived exercise
- **GIVEN** Bench press is archived
- **WHEN** the user turns on Show archived and restores it
- **THEN** it is listed and offered again

### Requirement: A starter set of exercises is available on first launch
On first launch the app SHALL offer, without network or sign-in, a small starter set of exercises (assumed; the full default library arrives with default content in `portable-format`). It SHALL cover every tracking type and every convention. Starter items SHALL be added once, keep one identity on every device, and never be changed back or brought back after the user edits or deletes them.

#### Scenario: Coverage
- **GIVEN** the app is launched for the first time offline and signed out
- **WHEN** the Exercises tab is shown
- **THEN** at least one exercise exists for each of the six tracking types
- **AND** at least one equipment option exists for each of the seven conventions

#### Scenario: Not duplicated
- **GIVEN** the starter set exists
- **WHEN** the app is restarted or updated, or a second signed-in device with its own starter set syncs
- **THEN** each starter exercise exists exactly once

#### Scenario: Deleted starter exercise stays deleted
- **GIVEN** the user deleted the unused starter exercise Crunch
- **WHEN** the app is restarted or updated
- **THEN** Crunch is not shown again

#### Scenario: Edited starter exercise is kept
- **GIVEN** the user changed Bench press's cooldown to 3:00
- **WHEN** the app is restarted or updated
- **THEN** Bench press's cooldown is still 3:00

### Requirement: Untouched starter items are not the user's local data
Starter muscle groups, equipment types, exercises and options the user never changed, archived or deleted SHALL NOT count as the user's own data when sign-in checks for local data. After the device's local data is wiped, the starter items SHALL be offered again.

#### Scenario: Untouched starter items are not local data
- **GIVEN** a fresh install where the user changed nothing, and an account that already has cloud data
- **WHEN** the user signs in
- **THEN** sign-in treats the device as having no local data and uses the cloud data without the "local data will be lost" prompt

#### Scenario: Edited starter item is local data
- **GIVEN** the user changed Bench press's cooldown while signed out
- **WHEN** the user signs in to an account that already has cloud data
- **THEN** sign-in treats the device as having local data

#### Scenario: Starter items come back after a wipe
- **GIVEN** the user chose to wipe local data, on sign-out or with "Use my cloud data"
- **WHEN** the wipe has finished
- **THEN** the starter muscle groups, equipment types and exercises are offered again
- **BUT** a starter item that the account had deleted stays deleted after the next sync

### Requirement: Other screens can pick an exercise
The app SHALL provide one exercise picker that later screens (for example plans, workouts and goals) open to choose an exercise. It SHALL list the same live, non-archived exercises as the Exercises tab with the same search and filters, SHALL offer creating a new exercise, and SHALL return the chosen or newly created exercise to the screen that opened it. It SHALL work offline and signed out.

#### Scenario: Pick an exercise
- **GIVEN** a screen opens the exercise picker
- **WHEN** the user types "bench" and chooses Bench press
- **THEN** the picker closes and the opening screen receives Bench press

#### Scenario: Archived exercises are not offered
- **GIVEN** Bench press is archived
- **WHEN** a screen opens the exercise picker
- **THEN** Bench press is not listed

#### Scenario: Create from the picker
- **GIVEN** a screen opens the exercise picker
- **WHEN** the user chooses New exercise and names it "Landmine press"
- **THEN** "Landmine press" is stored and the opening screen receives it

#### Scenario: Leave without choosing
- **GIVEN** a screen opens the exercise picker
- **WHEN** the user dismisses it
- **THEN** the opening screen receives no exercise and nothing is stored

#### Scenario: Picker offline and signed out
- **GIVEN** the device is offline and the user is signed out
- **WHEN** a screen opens the exercise picker
- **THEN** the exercises are listed at once and can be searched and chosen

### Requirement: The exercise library works offline and signed out
Browsing, searching, filtering, creating, editing, archiving and deleting exercises SHALL work with no network and when signed out, exactly as with network. Changes SHALL appear in the same frame they are made and SHALL be kept on the device for upload after a later sign-in.

#### Scenario: Airplane mode
- **GIVEN** the device is in airplane mode and the user is signed out
- **WHEN** the user creates an exercise, tags muscles, adds options and searches for it
- **THEN** every step works without delay and without a network message

#### Scenario: Kept for later upload
- **GIVEN** the user created and edited exercises while signed out
- **WHEN** the app is restarted over several days
- **THEN** all changes are still marked for upload after a later sign-in

### Requirement: Exercises and their options sync with the account
When signed in, exercises and their options, including tags, archive state and deletions, SHALL sync between devices in the background. Edits to different fields on two devices SHALL both be kept, and a deletion SHALL win over a concurrent edit. Options or tags whose target is missing SHALL stay hidden until it arrives (assumed).

#### Scenario: New exercise reaches the other device
- **GIVEN** the user is signed in on a phone and a tablet
- **WHEN** the user creates "Landmine press" with a Barbell option on the phone and both sync
- **THEN** the tablet lists "Landmine press" with its Barbell option

#### Scenario: Different fields edited on two devices
- **GIVEN** both devices are offline
- **WHEN** the phone changes Bench press's cooldown to 2:00 and the tablet sets its Barbell option threshold to 8 reps, and both sync later
- **THEN** both devices show a 2:00 cooldown and an 8-rep threshold

#### Scenario: Delete wins
- **GIVEN** both devices are offline
- **WHEN** the phone deletes an unused exercise and the tablet renames it, and both sync later
- **THEN** the exercise is deleted on both devices

#### Scenario: Option arrives before its exercise
- **GIVEN** a sync delivers an equipment option before the exercise it belongs to
- **WHEN** the Exercises tab is shown in between
- **THEN** nothing about that exercise is shown until the exercise arrives
- **AND** after it arrives, the exercise is shown with that option

#### Scenario: Signed out stays local
- **GIVEN** the user is signed out
- **WHEN** the user changes the library
- **THEN** no data leaves the device

### Requirement: Exercises tab stays fast
Search and filter results SHALL appear within one frame (16 ms on the reference device, assumed) of each keystroke for a library of 1,000 exercises. Opening Plan SHALL show the list with no blank frame. Scrolling the list SHALL meet the app-wide frame-timing target. No master-data storage work SHALL run on the main thread.

#### Scenario: Search speed
- **GIVEN** a library of 1,000 exercises
- **WHEN** the user types a character in the search field
- **THEN** the filtered list is shown within 16 ms on the reference device

#### Scenario: Scrolling frame timing
- **WHEN** the frame-timing benchmark scrolls the Exercises list and types in search
- **THEN** at least 95% of frames finish within the frame deadline and the 99th-percentile frame takes at most 50 ms

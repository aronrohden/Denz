# exercise-library Specification

## Purpose

Keeps the user's library of exercises: how each one is named from its movement, variations and equipment, how it is tracked, which muscles it works, which equipment it can be done with and how a weight is read for each option, its default rest and its personal-record threshold. The Plan > Exercises tab lets the user browse, search, create and adapt the library.

## Requirements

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

### Requirement: An exercise is named from its parts
An exercise SHALL be made of a movement (for example Chest Press), up to two variations in the order the user picked them, and its equipment options. The app SHALL generate its name from these parts, and the user SHALL never type the whole name. The exercise name SHALL be the variations followed by the movement. With an equipment option chosen, the full name SHALL be the variations, the equipment and the movement, in that order. A part that is not set SHALL leave no gap.

#### Scenario: Full name
- **GIVEN** an exercise with the variation Incline, the movement Chest Press and a Dumbbell option
- **WHEN** it is shown with the Dumbbell option chosen
- **THEN** its full name is "Incline Dumbbell Chest Press"

#### Scenario: No equipment chosen
- **GIVEN** the same exercise has Barbell and Dumbbell options
- **WHEN** it is named without a chosen option
- **THEN** its name is "Incline Chest Press"

#### Scenario: No variation
- **GIVEN** an exercise with the movement Chest Press, no variation and a Barbell option
- **WHEN** it is shown with the Barbell option chosen
- **THEN** its full name is "Barbell Chest Press"

#### Scenario: Two variations
- **GIVEN** an exercise with the movement Row, the variations Seated and then Single-Arm, and a Cable option
- **WHEN** it is shown with the Cable option chosen
- **THEN** its full name is "Seated Single-Arm Cable Row"

#### Scenario: A part is renamed
- **GIVEN** the full name "Incline Dumbbell Chest Press" is shown in a list
- **WHEN** the user renames the equipment type Dumbbell to "DB"
- **THEN** the list shows "Incline DB Chest Press"

### Requirement: Full names leave out equipment that adds nothing
A full name SHALL leave out equipment types that are set not to be part of exercise names (see `equipment`). When the tracking type records weight, a weighted option SHALL add "Weighted" and an assisted option SHALL add "Assisted" before the equipment. When two live options of an exercise would get the same full name, each SHALL add its weight-entry convention in brackets at the end.

#### Scenario: Bodyweight left out
- **WHEN** Pull-Up is named with its Bodyweight option
- **THEN** its full name is "Pull-Up"

#### Scenario: Weighted and assisted
- **WHEN** Pull-Up is named with its weighted Bodyweight option and with its assisted Machine option
- **THEN** the full names are "Weighted Pull-Up" and "Assisted Machine Pull-Up"

#### Scenario: Equipment that repeats the movement
- **WHEN** Rowing is named with its Rowing Machine option
- **THEN** its full name is "Rowing"

#### Scenario: Same equipment, two conventions
- **GIVEN** the exercise Row has the options Dumbbell per hand and Dumbbell single implement
- **WHEN** both options are named
- **THEN** the full names are "Dumbbell Row (pair)" and "Dumbbell Row (single)"

#### Scenario: No qualifier without weight
- **GIVEN** Crunch has tracking type Reps and one option whose hidden convention is weighted
- **WHEN** it is named with that option
- **THEN** its full name does not contain "Weighted"

### Requirement: Equipment is clearly visible wherever an exercise is shown
Wherever a card, header or list row shows an exercise with a chosen equipment option, it SHALL show the variations and equipment on a line above the movement, reading as the full name, with the movement most prominent. The equipment SHALL be plain text in the normal text colour, at least body text size, SHALL wrap instead of being cut off, and SHALL NOT look like a control. A line that would name no equipment, "Weighted" or "Assisted" SHALL show the equipment anyway.

#### Scenario: Card with equipment
- **WHEN** a card shows Incline Chest Press with Dumbbell
- **THEN** "Incline Dumbbell" is shown above a more prominent "Chest Press"
- **BUT** the equipment does not look like a button or a chip

#### Scenario: Equipment that is not in the name
- **WHEN** a card shows Pull-Up with its Bodyweight option
- **THEN** "Bodyweight" is shown above "Pull-Up"

#### Scenario: Long names at large font
- **GIVEN** the font scale is 200% on a phone
- **WHEN** a card shows Seated Single-Arm Row with Resistance Band
- **THEN** the variations, the equipment and the movement are all readable without being cut off

### Requirement: One-line places use the full name
Where only one line fits, such as a notification, the mini bar or a goal title, the app SHALL use the full name and SHALL only shorten it at its end. TalkBack SHALL read the full name as one text everywhere.

#### Scenario: Not enough room
- **WHEN** a one-line place is too narrow for "Incline Dumbbell Chest Press"
- **THEN** the text is shortened at its end and still starts with "Incline Dumbbell"

#### Scenario: TalkBack reads one name
- **GIVEN** TalkBack is on
- **WHEN** focus moves to a card with Incline Chest Press and Dumbbell
- **THEN** it reads "Incline Dumbbell Chest Press" as one text

### Requirement: Exercises have up to two variations
An exercise SHALL have at most two different variations, picked from the user's live, non-archived variations (see `variations`). A new variation can be added from the picker. Removing the first SHALL make the second the first. The user SHALL be able to change the variations of an exercise that plans or logs use, and its history SHALL stay with the exercise (assumed).

#### Scenario: Pick a variation
- **GIVEN** an exercise with the movement Chest Press
- **WHEN** the user picks Incline
- **THEN** the exercise is named "Incline Chest Press"

#### Scenario: Add a variation while building an exercise
- **WHEN** the user types "Deficit" in the variation picker and chooses to add it
- **THEN** the variation "Deficit" is created, picked for this exercise and offered on other exercises

#### Scenario: No third variation and no repeats
- **GIVEN** an exercise has the variations Seated and Single-Arm
- **WHEN** the user opens the variation picker
- **THEN** no third variation can be picked
- **AND** neither of the two can be picked again

#### Scenario: Removing the first variation
- **GIVEN** an exercise named "Seated Single-Arm Row"
- **WHEN** the user removes Seated
- **THEN** it is named "Single-Arm Row"

#### Scenario: Correct an exercise that has history
- **GIVEN** Chest Press has logged sets and the user forgot to set its variation
- **WHEN** the user adds Incline
- **THEN** the exercise and its past sets are shown as Incline Chest Press

### Requirement: Exercises can have alternate names
An exercise SHALL have an optional "Also known as" field with other names for its movement, separated by commas: at most 5 names of 1 to 60 characters and 200 characters in total (assumed), with the character rules of movement names. Empty and repeated names SHALL be dropped. Alternate names SHALL be found by search but SHALL never be part of the generated name.

#### Scenario: Alternate name found by search
- **GIVEN** Chest Press is also known as "Bench Press"
- **WHEN** the user types "bench"
- **THEN** Chest Press is listed with the text "Also known as Bench Press"
- **BUT** its name is still "Chest Press"

#### Scenario: Several names
- **WHEN** the user enters "Bench Press, , Flat Press, bench press"
- **THEN** the alternate names "Bench Press" and "Flat Press" are stored

#### Scenario: Invalid alternate names
- **WHEN** the user enters a sixth name, a name of 61 characters or more than 200 characters in total
- **THEN** an inline error states the limit and the field is not stored

### Requirement: Exercises tab lists the library
The Exercises tab SHALL list each live, non-archived exercise once, sorted by movement and then by variations in the region's alphabetical order, without a variation first. Each row SHALL show the icon, the variations above the more prominent movement, the muscle tags in role order and all equipment option names as clearly readable text. Incomplete exercises SHALL carry an "Incomplete" pill. Stored data SHALL show at once, with no blocking spinner.

#### Scenario: Rows
- **GIVEN** the starter set exists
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

### Requirement: Search finds exercises as the user types
A search field SHALL stay pinned above the list and SHALL NOT scroll away. On every keystroke the list SHALL show the exercises where every typed word is found, in any order, in the variations, equipment option names, movement or alternate names. Search text SHALL be capped at 100 characters (assumed). Clearing the search SHALL show the full list again.

#### Scenario: Type to search
- **GIVEN** the library contains Chest Press and Incline Chest Press
- **WHEN** the user types "CHEST"
- **THEN** both exercises are listed
- **AND** no exercise without "chest" in its parts or alternate names is listed

#### Scenario: Words from different parts in any order
- **GIVEN** Incline Chest Press has a Dumbbell option
- **WHEN** the user types "dumb incline"
- **THEN** Incline Chest Press is listed
- **BUT** an exercise without a Dumbbell option is not listed

#### Scenario: Search stays reachable
- **GIVEN** the user scrolled far down the list
- **WHEN** the user looks for the search field
- **THEN** it is still visible above the list

#### Scenario: No results
- **WHEN** the search and filters match no exercise
- **THEN** a message says no exercises match, with an action to clear search and filters

### Requirement: Search words match loosely
A search word SHALL match when it is contained in a name part or an alternate name, ignoring case, accents, hyphens and apostrophes (assumed). When a word is found only in an alternate name, the row SHALL show that name.

#### Scenario: Found by an alternate name
- **GIVEN** Incline Chest Press is also known as "Bench Press"
- **WHEN** the user types "incline bench"
- **THEN** Incline Chest Press is listed with the text "Also known as Bench Press"

#### Scenario: Hyphens do not matter
- **WHEN** the user types "pullup", "pull up" or "pull-up"
- **THEN** Pull-Up is listed each time

#### Scenario: Accents ignored
- **GIVEN** an exercise with the movement "Développé couché"
- **WHEN** the user types "developpe"
- **THEN** that exercise is listed

### Requirement: Filters narrow the list
The Exercises tab SHALL offer filters by muscle group, by equipment type and by variation, each allowing several choices, and a "Show archived" filter. An exercise SHALL match a muscle group filter when any of its tags, in any role, is selected, an equipment filter when any of its options uses a selected type, and a variation filter when it has a selected variation. Filters SHALL combine with each other and with search (assumed).

#### Scenario: Muscle filter matches any role
- **GIVEN** Chest Press has Triceps as Secondary and Triceps Pushdown has Triceps as Primary
- **WHEN** the user filters by Triceps
- **THEN** both exercises are listed

#### Scenario: Combined filters
- **WHEN** the user filters by Chest and by Dumbbell and types "press"
- **THEN** only exercises tagged with Chest, with a Dumbbell option and with "press" in their parts or alternate names are listed

#### Scenario: Variation filter
- **GIVEN** the library contains Chest Press and Incline Chest Press
- **WHEN** the user filters by Incline
- **THEN** Incline Chest Press is listed but Chest Press is not

#### Scenario: Show archived
- **GIVEN** an exercise is archived
- **WHEN** the user turns on Show archived
- **THEN** the archived exercise is listed with an archived icon and label

### Requirement: User can create exercises
A pinned "New exercise" action SHALL open the exercise editor. The exercise SHALL be stored as soon as its movement is valid, with tracking type Reps × Weight (assumed), no variations, no muscle tags, no equipment options and a 90 s cooldown. Leaving before a valid movement is entered SHALL store nothing. Changes SHALL save automatically, with no Save button. The editor SHALL show the generated name as the user builds it.

#### Scenario: Create an exercise
- **GIVEN** the Exercises tab is shown
- **WHEN** the user taps New exercise and types "Landmine Press" as the movement
- **THEN** "Landmine Press" is stored and listed with an "Incomplete" pill until an equipment option is added

#### Scenario: Name builds up
- **GIVEN** a new exercise with the movement Chest Press
- **WHEN** the user picks Incline and adds Barbell and Dumbbell
- **THEN** the editor shows the name "Incline Chest Press"
- **AND** its options are shown as "Incline Barbell Chest Press" and "Incline Dumbbell Chest Press"

#### Scenario: Leave without a movement
- **GIVEN** the user tapped New exercise
- **WHEN** the user leaves the editor without typing a movement
- **THEN** no exercise is stored

#### Scenario: Process death while editing
- **GIVEN** the user typed "Landmine Press" in a new exercise
- **WHEN** the system kills the app in the background and the user returns
- **THEN** the exercise "Landmine Press" exists with the values entered

### Requirement: Movements are validated
A movement SHALL be trimmed, 1 to 60 characters (assumed, counted as Unicode code points) and free of line breaks and other control characters. An invalid movement SHALL show an inline error and SHALL NOT be stored.

#### Scenario: Invalid movements
- **WHEN** the user enters only spaces, 61 characters, or a movement with a line break
- **THEN** an inline error is shown and the movement is not stored

### Requirement: Likely naming mistakes show a hint
The editor SHALL store the movement but show a hint (assumed) when another exercise has the same movement and the same variations in any order, when another exercise with the same variations has the movement as an alternate name, or when the movement starts with the name of a live variation or equipment type, which belongs in its own field.

#### Scenario: Same name as another exercise
- **GIVEN** an exercise "Curl" without variations exists
- **WHEN** the user names the movement of a new exercise "curl"
- **THEN** the movement is stored
- **AND** a hint says another exercise has this name

#### Scenario: Same movement with another variation
- **GIVEN** Chest Press exists
- **WHEN** the user creates the movement Chest Press with the variation Decline
- **THEN** no duplicate hint is shown

#### Scenario: Movement known under another name
- **GIVEN** Chest Press is also known as "Bench Press"
- **WHEN** the user names the movement of a new exercise "Bench Press"
- **THEN** the movement is stored
- **AND** a hint says Chest Press is also known as Bench Press

#### Scenario: Whole name typed as the movement
- **WHEN** the user types "Incline Dumbbell Chest Press" as the movement
- **THEN** the movement is stored
- **AND** a hint says Incline is a variation and can be picked under Variations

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
- **AND** its stored tracking type is unchanged after the user changes its movement

### Requirement: Exercises have up to three muscle tags
An exercise SHALL have at most three muscle tags with the roles Primary, Secondary and Tertiary, each a different muscle group. Secondary needs a Primary and Tertiary needs a Secondary. Tags SHALL be picked from live, non-archived groups, and a new group can be added from the picker (assumed). An exercise without tags SHALL show a hint that it is not checked for recovery.

#### Scenario: Tag three muscles
- **WHEN** the user tags Chest Press with Chest as Primary, Triceps as Secondary and Front delts as Tertiary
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
- **GIVEN** Chest Press is tagged Chest (Primary), Triceps (Secondary), Front delts (Tertiary)
- **WHEN** the muscles Chest Press works are asked for
- **THEN** Chest, Triceps and Front delts are all included with equal weight

#### Scenario: Archived group still counts
- **GIVEN** Neck is archived and tagged on Shrug
- **WHEN** the muscles Shrug works are asked for
- **THEN** Neck is included

### Requirement: Exercises have equipment options
An exercise SHALL have one or more equipment options to be complete. Each option names one equipment type and one weight-entry convention. The same type MAY appear twice with different conventions, such as Dumbbell per hand and Dumbbell single implement, but SHALL NOT appear twice with the same one. Options keep the user's order (assumed).

#### Scenario: Add an option
- **GIVEN** an incomplete exercise "Landmine Press"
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
- **GIVEN** Smith Machine is archived
- **WHEN** the user adds equipment to an exercise
- **THEN** Smith Machine is not offered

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
- **GIVEN** the global PB minimum reps default is 1 and Chest Press's Barbell option has no own threshold
- **WHEN** the option's threshold is shown
- **THEN** it shows "1 rep (default)"

#### Scenario: Own threshold per option
- **WHEN** the user sets Chest Press's Barbell option to 8 reps
- **THEN** that option's threshold is 8 reps
- **BUT** Chest Press's Dumbbell option still follows the default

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
- **GIVEN** Chest Press's Barbell option follows the default and its Dumbbell option has its own threshold of 8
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
The editor SHALL show the generated name, the movement, variations, equipment options, tracking type and Primary muscle first. Alternate names, Secondary and Tertiary muscles, icon, cooldown, conventions and PB thresholds SHALL be one step deeper, for example in an expandable "More" section or per option (assumed). Every value SHALL save automatically, and removals SHALL use an undo snackbar.

#### Scenario: Essentials first
- **WHEN** the user opens an exercise
- **THEN** the generated name, movement, variations, equipment options, tracking type and Primary muscle are visible without expanding anything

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
Once an exercise is referenced by a program or a workout log (from later changes), its tracking type SHALL NOT be changeable, and the convention of an option referenced by a log SHALL NOT be changeable (assumed). The editor SHALL show why, for example in a rich tooltip on a lock icon. Movement, variations, alternate names, icon, muscles, cooldown and thresholds stay editable, and past sets stay with the exercise.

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
An exercise referenced by a program or a workout log, and an option referenced by a log, SHALL offer only Archive, not Delete (assumed). Unreferenced exercises and options SHALL offer Delete too, kept as a deletion record so it can sync. Archive and Delete SHALL take effect at once with an undo snackbar. Adding an archived option's equipment and convention again SHALL restore that option with its PB threshold. Another option SHALL NOT be changed to that pair.

#### Scenario: Delete an unused exercise
- **GIVEN** "Landmine Press" is not referenced by any program or log
- **WHEN** the user deletes it from its row actions
- **THEN** it disappears from the list and an undo snackbar is shown

#### Scenario: Archive a used exercise
- **GIVEN** Chest Press is referenced by a program
- **WHEN** the user opens its row actions
- **THEN** Archive is offered but Delete is not, with a hint that it is in use

#### Scenario: Archived exercise keeps its references
- **GIVEN** Chest Press is referenced by a program
- **WHEN** the user archives it
- **THEN** it disappears from the list and from new choices
- **BUT** the program still shows Chest Press

#### Scenario: Restore an archived exercise
- **GIVEN** Chest Press is archived
- **WHEN** the user turns on Show archived and restores it
- **THEN** it is listed and offered again

#### Scenario: Add an archived option again
- **GIVEN** an exercise has an archived Dumbbell per hand option with its own threshold of 8 reps
- **WHEN** the user adds Dumbbell per hand to the exercise
- **THEN** the archived option is restored with its threshold of 8 reps
- **BUT** no new option is created

#### Scenario: Change an option to an archived pair
- **GIVEN** an exercise has a Dumbbell per hand option and an archived Dumbbell single implement option
- **WHEN** the user sets the per hand option to single implement
- **THEN** an inline message says an archived option has this and that adding the equipment again brings it back
- **AND** the option is still per hand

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
- **GIVEN** the user changed Chest Press's cooldown to 3:00
- **WHEN** the app is restarted or updated
- **THEN** Chest Press's cooldown is still 3:00

### Requirement: Starter exercises are named consistently
Starter movements, variations and equipment types SHALL be written in title case, so that generated names read as one name. Exercises that would still differ with the same equipment and variation SHALL be separate exercises. Another word for the same movement SHALL be an alternate name.

#### Scenario: Chest Press and its variation
- **GIVEN** the app is launched for the first time
- **WHEN** the Exercises tab is shown
- **THEN** Chest Press and Incline Chest Press are separate exercises, both also known as "Bench Press"
- **BUT** no exercise has the movement "Bench Press"

#### Scenario: Names read as one
- **WHEN** the full names of all starter exercises and options are built
- **THEN** every word that is not a short linking word starts with a capital letter, for example "Barbell Back Squat" and "Trap Bar Deadlift"

### Requirement: Untouched starter items are not the user's local data
Starter muscle groups, equipment types, variations, exercises and options the user never changed, archived or deleted SHALL NOT count as the user's own data when sign-in checks for local data. After the device's local data is wiped, the starter items SHALL be offered again.

#### Scenario: Untouched starter items are not local data
- **GIVEN** a fresh install where the user changed nothing, and an account that already has cloud data
- **WHEN** the user signs in
- **THEN** sign-in treats the device as having no local data and uses the cloud data without the "local data will be lost" prompt

#### Scenario: Edited starter item is local data
- **GIVEN** the user changed Chest Press's cooldown while signed out
- **WHEN** the user signs in to an account that already has cloud data
- **THEN** sign-in treats the device as having local data

#### Scenario: Starter items come back after a wipe
- **GIVEN** the user chose to wipe local data, on sign-out or with "Use my cloud data"
- **WHEN** the wipe has finished
- **THEN** the starter muscle groups, equipment types, variations and exercises are offered again
- **BUT** a starter item that the account had deleted stays deleted after the next sync

### Requirement: Other screens can pick an exercise
The app SHALL provide one exercise picker that later screens (for example plans, workouts and goals) open to choose an exercise together with its equipment. It SHALL return the chosen exercise and equipment option to the screen that opened it, and that screen SHALL NOT ask for the equipment again. It SHALL offer creating a new exercise, with the search text as its movement. It SHALL work offline and signed out.

#### Scenario: Pick an exercise
- **GIVEN** a screen opens the exercise picker
- **WHEN** the user types "bench" and chooses Dumbbell Chest Press
- **THEN** the picker closes and the opening screen receives Chest Press with its Dumbbell option

#### Scenario: Archived exercises are not offered
- **GIVEN** Chest Press is archived
- **WHEN** a screen opens the exercise picker
- **THEN** Chest Press is not listed with any equipment

#### Scenario: Create from the picker
- **GIVEN** a screen opens the exercise picker
- **WHEN** the user types "Landmine Press" and chooses New exercise
- **AND** the user adds Barbell and closes the editor
- **THEN** the opening screen receives Landmine Press with its Barbell option

#### Scenario: New exercise with several equipment options
- **GIVEN** the user creates "Landmine Press" from the picker with Barbell and Trap Bar
- **WHEN** the user closes the editor
- **THEN** the picker lists Barbell Landmine Press and Trap Bar Landmine Press to choose from

#### Scenario: New exercise without equipment
- **GIVEN** the user creates "Landmine Press" from the picker and adds no equipment
- **WHEN** the user closes the editor
- **THEN** the picker is shown again and the opening screen receives nothing
- **BUT** "Landmine Press" is in the Exercises tab as incomplete

#### Scenario: Leave without choosing
- **GIVEN** a screen opens the exercise picker
- **WHEN** the user dismisses it
- **THEN** the opening screen receives no exercise and nothing is stored

#### Scenario: Picker offline and signed out
- **GIVEN** the device is offline and the user is signed out
- **WHEN** a screen opens the exercise picker
- **THEN** the exercises are listed at once and can be searched and chosen

### Requirement: The picker lists exercises with their equipment
The exercise picker SHALL list every live, non-archived exercise once for each of its live equipment options, by its full name, sorted like the Exercises tab and then in the option order. It SHALL have the Exercises tab's search and filters, applied to the listed equipment only. Exercises without an equipment option SHALL NOT be listed.

#### Scenario: One row per equipment
- **GIVEN** Chest Press has the options Barbell and Dumbbell
- **WHEN** a screen opens the exercise picker
- **THEN** Barbell Chest Press and Dumbbell Chest Press are listed separately

#### Scenario: Search narrows to the equipment
- **GIVEN** Incline Chest Press has the options Barbell and Dumbbell
- **WHEN** the user types "dumb incline"
- **THEN** Incline Dumbbell Chest Press is listed but Incline Barbell Chest Press is not

#### Scenario: Incomplete exercise
- **GIVEN** the exercise "Landmine Press" has no equipment option
- **WHEN** a screen opens the exercise picker
- **THEN** it is not listed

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
When signed in, exercises and their options, including variations, alternate names, tags, archive state and deletions, SHALL sync between devices in the background. Edits to different fields on two devices SHALL both be kept, and a deletion SHALL win over a concurrent edit. Options, variations or tags whose target is missing SHALL stay hidden until it arrives (assumed).

#### Scenario: New exercise reaches the other device
- **GIVEN** the user is signed in on a phone and a tablet
- **WHEN** the user creates "Landmine Press" with a Barbell option on the phone and both sync
- **THEN** the tablet lists "Landmine Press" with its Barbell option

#### Scenario: Different fields edited on two devices
- **GIVEN** both devices are offline
- **WHEN** the phone changes Chest Press's cooldown to 2:00 and the tablet sets its Barbell option threshold to 8 reps, and both sync later
- **THEN** both devices show a 2:00 cooldown and an 8-rep threshold

#### Scenario: Delete wins
- **GIVEN** both devices are offline
- **WHEN** the phone deletes an unused exercise and the tablet changes its movement, and both sync later
- **THEN** the exercise is deleted on both devices

#### Scenario: Option arrives before its exercise
- **GIVEN** a sync delivers an equipment option before the exercise it belongs to
- **WHEN** the Exercises tab is shown in between
- **THEN** nothing about that exercise is shown until the exercise arrives
- **AND** after it arrives, the exercise is shown with that option

#### Scenario: Variation arrives after its exercise
- **GIVEN** a sync delivers Incline Chest Press before the custom variation it uses
- **WHEN** the Exercises tab is shown in between
- **THEN** the exercise is shown as "Chest Press"
- **AND** after the variation arrives it is shown with it

#### Scenario: Variations changed on two devices
- **GIVEN** both devices are offline and an exercise has no variation
- **WHEN** the phone and the tablet both pick Seated, and the tablet also picks Single-Arm, and both sync later
- **THEN** both devices show Seated once, followed by Single-Arm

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

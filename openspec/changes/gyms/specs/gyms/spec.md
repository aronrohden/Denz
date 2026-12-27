# Spec Delta

## Purpose

Lets a user describe the gyms they train at (which equipment each has, its weight ranges and steps, bar weights and plates) with a zero-configuration default gym, and gives other features the rules for available weights, next weight steps, plates per side and which gyms support a program's equipment.

## ADDED Requirements

### Requirement: A default gym with everything available exists from the first launch
On first launch, without network or sign-in, the user SHALL have one gym named "My gym" (assumed) that is the default gym and has everything available: every equipment type, default increments and unlimited plates. No configuration SHALL be needed before logging a workout. An install updated from a version without gyms SHALL get it once. A default gym the user edited or deleted SHALL never be brought back or reset.

#### Scenario: First launch offline and signed out
- **GIVEN** the app is launched for the first time with no network and the user is signed out
- **WHEN** the user opens Plan and taps the Gyms tab
- **THEN** one gym "My gym" is listed, marked as the default
- **AND** its summary says "Everything available"

#### Scenario: Restart, update and a second device do not duplicate it
- **GIVEN** the default gym exists
- **WHEN** the app is restarted or updated, or a second signed-in device syncs
- **THEN** the default gym exists exactly once

#### Scenario: Update from a version without gyms
- **GIVEN** the app was installed in a version without gyms and is offline
- **WHEN** it is updated to this version and started
- **THEN** "My gym" is added once, with everything available, and is the default gym

#### Scenario: Edited or deleted default gym stays as the user left it
- **GIVEN** the user renamed "My gym" to "Central", created a gym "Home", made "Home" the default and deleted "Central"
- **WHEN** the app is restarted or updated, or the user chooses Restore defaults in Settings
- **THEN** "Central" is not shown again
- **AND** "Home" is still the default gym

### Requirement: The Gyms tab lists the user's gyms
The Plan > Gyms tab SHALL replace the Gyms placeholder. It SHALL list the user's live gyms, the default gym first and the rest sorted by name (assumed). Each row SHALL show the gym's name, a "Default" pill on the default gym and an inventory summary ("Everything available" or "N equipment types"). A "New gym" action SHALL be pinned in the thumb zone. Tapping a row SHALL open the gym editor.

#### Scenario: List with two gyms
- **GIVEN** the gyms "Home" (default, 8 equipment types available) and "Central" (everything available) exist
- **WHEN** the user opens the Gyms tab
- **THEN** "Home" is listed first with the "Default" pill and "8 equipment types"
- **AND** "Central" follows with "Everything available"
- **AND** "New gym" is pinned at the bottom

#### Scenario: Pill explains itself
- **GIVEN** the Gyms tab is shown
- **WHEN** the user taps the "Default" pill
- **THEN** a short explanation says this gym is used when a workout starts unless another gym is chosen
- **BUT** a long-press shows only the pill's name

#### Scenario: Tab state is kept
- **GIVEN** the user scrolled the Gyms list
- **WHEN** the user switches to the Exercises tab and back
- **THEN** the Gyms list is shown at the same scroll position

### Requirement: User can create gyms
The user SHALL be able to create a gym from "New gym". A new gym SHALL start with everything available and unlimited plates (assumed) and SHALL NOT become the default. It SHALL be stored as soon as its name is valid, with no Save button. Leaving before a valid name is entered SHALL store nothing.

#### Scenario: Create a gym
- **GIVEN** the Gyms tab is shown
- **WHEN** the user taps New gym and types "Home"
- **THEN** "Home" is stored with everything available
- **AND** it is listed in the Gyms tab without the "Default" pill

#### Scenario: Leave without a name
- **GIVEN** the user tapped New gym
- **WHEN** the user leaves the editor without typing a name
- **THEN** no gym is stored

#### Scenario: Create offline and signed out
- **GIVEN** the device is offline and the user is signed out
- **WHEN** the user creates a gym
- **THEN** it is stored and usable at once

### Requirement: Gym names are validated
A gym name SHALL be trimmed, 1 to 40 characters counted as Unicode code points (assumed), free of line breaks and other control characters, and unique among the user's live gyms ignoring case (assumed). An invalid name SHALL show an inline error and SHALL NOT be stored.

#### Scenario: Duplicate name
- **GIVEN** a gym "Home" exists
- **WHEN** the user names another gym "HOME"
- **THEN** an inline error says the name is already used
- **BUT** the name is not stored

#### Scenario: Empty, too long or control characters
- **WHEN** the user enters only spaces, 41 characters, or a name with a line break
- **THEN** an inline error is shown and the name is not stored

### Requirement: Exactly one gym is the default
Exactly one live gym SHALL be the default gym at any time while at least one gym exists. The user SHALL be able to make any gym the default from its row actions or its editor, which takes effect at once and removes the default from the previous gym. The default gym SHALL NOT be switched off directly; another gym has to be made the default instead.

#### Scenario: Make another gym the default
- **GIVEN** "My gym" is the default and "Home" exists
- **WHEN** the user chooses "Set as default" on "Home"
- **THEN** "Home" shows the "Default" pill and is listed first
- **AND** "My gym" no longer shows the pill

#### Scenario: Default cannot be switched off
- **GIVEN** "Home" is the default gym
- **WHEN** the user opens the editor for "Home"
- **THEN** the default setting is shown as on and cannot be switched off
- **AND** a hint says to make another gym the default instead

### Requirement: The default gym is resolved when it disappears
When the default gym no longer exists (for example deleted on another device), the oldest remaining gym SHALL become the default (assumed). When no gym exists at all, the Gyms tab SHALL show an empty state with "New gym", and every weight lookup and support result SHALL behave as if a gym with everything available were the default.

#### Scenario: Default deleted on another device
- **GIVEN** "Home" is the default and "My gym" is the oldest other gym
- **WHEN** a sync brings in the deletion of "Home" from another device
- **THEN** "My gym" is shown as the default gym

#### Scenario: No gyms left
- **GIVEN** every gym was deleted through sync
- **WHEN** the user opens the Gyms tab
- **THEN** an empty state invites the user to create a gym, with "New gym" pinned
- **AND** weight lookups use the equipment default increments and unlimited plates

### Requirement: A gym can switch between everything available and a configured inventory
The gym editor SHALL offer an "Everything available" switch. When on, every equipment type SHALL be available with default steps and unlimited plates, and the inventory SHALL be hidden. Switching it off the first time SHALL show the inventory with every current non-archived equipment type available and no weight details (assumed). Switching it on again SHALL keep the configured inventory for a later switch-off (assumed).

#### Scenario: Switch off everything available
- **GIVEN** the gym "Home" has everything available
- **WHEN** the user switches off "Everything available"
- **THEN** the inventory lists every non-archived equipment type as available
- **AND** the plates setting is shown as unlimited

#### Scenario: Switch back on keeps the inventory
- **GIVEN** "Home" has a configured inventory without Cable
- **WHEN** the user switches "Everything available" on and later off again
- **THEN** the inventory again shows Cable as not available

### Requirement: Equipment availability is set per gym
In a configured inventory the user SHALL be able to mark each equipment type as available or not available, each change taking effect at once. Bodyweight SHALL always count as available and SHALL NOT be listed (assumed). Equipment types created later SHALL start as not available in configured gyms (assumed). Archived types SHALL be listed only while available (assumed). Deleted types SHALL disappear.

#### Scenario: Mark cable as not available
- **GIVEN** "Home" has a configured inventory with Cable available
- **WHEN** the user marks Cable as not available
- **THEN** Cable is shown under not available and the gym's summary count drops by one

#### Scenario: New equipment type
- **GIVEN** "Home" has a configured inventory
- **WHEN** the user creates the equipment type "Safety squat bar"
- **THEN** "Home" lists "Safety squat bar" as not available
- **BUT** a gym with everything available counts it as available

#### Scenario: Bodyweight is always available
- **GIVEN** "Home" has a configured inventory
- **WHEN** the user views its inventory
- **THEN** Bodyweight is not listed
- **AND** exercises with the Bodyweight option count as supported at "Home"

### Requirement: Range equipment can have a weight range with a step
For an available equipment type whose default convention is per hand, single implement or stack, the user SHALL be able to set a weight range: From, To and Step. From SHALL default to the Step when left empty (assumed). Without a range the equipment type's default increment SHALL apply. Clearing the range SHALL return to the default. The row SHALL summarise the range, for example "2–40 kg, step 2".

#### Scenario: Dumbbells 2 to 40 kg in 2 kg steps
- **GIVEN** Dumbbell is available at "Home"
- **WHEN** the user sets From 2, To 40 and Step 2 in kg
- **THEN** the Dumbbell row shows "2–40 kg, step 2"

#### Scenario: Machine stack up to 100 kg in 5 kg steps
- **GIVEN** Machine is available at "Home"
- **WHEN** the user sets To 100 and Step 5 and leaves From empty
- **THEN** the Machine row shows "5–100 kg, step 5"

#### Scenario: No range uses the default increment
- **GIVEN** Kettlebell is available at "Home" without a range
- **WHEN** the user views the Kettlebell row
- **THEN** it shows the default step from the equipment type, for example "Default step +4 kg"

### Requirement: Weight ranges are validated
From, To and Step SHALL be entered in the user's weight unit with the region's decimal input. From and To SHALL be more than 0 and at most 500 kg or the same in lb (assumed), Step more than 0 and at most 50 kg or the same in lb, From at most To, all with at most 2 fraction digits (assumed). An invalid range SHALL show an inline error and SHALL NOT be stored.

#### Scenario: From above To
- **WHEN** the user enters From 40 and To 20
- **THEN** an inline error says From must not be above To
- **BUT** the range is not stored

#### Scenario: Invalid values
- **WHEN** the user enters a Step of "0", "-2", "60" in kg or "abc"
- **THEN** an inline error states the allowed range or format
- **BUT** no value is stored

### Requirement: Bar equipment has a bar weight
For an available equipment type whose default convention is total incl. bar, the user SHALL be able to set the bar weight, from 0 to 50 kg or the same in lb with at most 2 fraction digits (assumed). Without a set value the default SHALL apply: Barbell 20 kg, EZ Bar 10 kg, Trap Bar 25 kg, Smith Machine 15 kg, other bar types 20 kg (all assumed). The row SHALL show, for example, "Bar 20 kg".

#### Scenario: Default bar weight
- **GIVEN** Barbell is available at "Home" without a bar weight
- **WHEN** the user views the Barbell row
- **THEN** it shows "Bar 20 kg"

#### Scenario: Change the bar weight
- **GIVEN** Barbell is available at "Home"
- **WHEN** the user sets the bar weight to 15 kg
- **THEN** the Barbell row shows "Bar 15 kg"
- **AND** plate breakdowns for barbell weights at "Home" use 15 kg

### Requirement: A gym has a plate set or unlimited plates
A configured gym SHALL have either unlimited plates (default, assumed) or a plate set of up to 20 plate weights (assumed), each with a number of pairs from 1 to 20 (assumed). Plate weights SHALL be more than 0 and at most 50 kg or the same in lb, with at most 2 fraction digits, and unique within the gym. Unlimited plates SHALL mean 25, 20, 15, 10, 5, 2.5 and 1.25 kg for kg users and 45, 35, 25, 10, 5 and 2.5 lb for lb users (assumed).

#### Scenario: Configure a home plate set
- **GIVEN** "Home" has unlimited plates
- **WHEN** the user switches off "Unlimited plates" and adds 20 kg × 2 pairs, 10 kg × 1 pair, 5 kg × 1 pair and 2.5 kg × 1 pair
- **THEN** the plates section lists the four plate weights with their pairs, heaviest first

#### Scenario: Duplicate or invalid plate
- **GIVEN** "Home" has a 20 kg plate
- **WHEN** the user adds another 20 kg plate, or a plate of "0" kg, or 0 pairs
- **THEN** an inline error is shown
- **BUT** nothing is stored

#### Scenario: Remove a plate with undo
- **GIVEN** "Home" has a 2.5 kg plate
- **WHEN** the user removes it and taps Undo
- **THEN** the 2.5 kg plate is back with its pairs

#### Scenario: Add a removed plate weight again
- **GIVEN** the user removed the 2.5 kg plate from "Home" and the undo prompt has closed
- **WHEN** the user later adds a 2.5 kg plate with 2 pairs
- **THEN** the plates section lists 2.5 kg × 2 pairs once

### Requirement: Gym weights are shown and entered in the user's weight unit
Every gym weight (ranges, steps, bar weights, plates) SHALL be shown and entered in the user's weight unit with the region's number format and decimal input, and stored in kilograms, so changing the unit never changes the stored values. A gym SHALL NOT mix units (mixed-unit gyms are future).

#### Scenario: Danish input in kg
- **GIVEN** the region is da-DK and the weight unit is kg
- **WHEN** the user adds a plate of "1,25"
- **THEN** a 1.25 kg plate is stored and shown as "1,25 kg"

#### Scenario: lb user sets a dumbbell range
- **GIVEN** the region is en-US and the weight unit is lb
- **WHEN** the user sets Dumbbell From 5, To 100 and Step 5
- **THEN** the row shows "5–100 lb, step 5"
- **AND** after switching the unit to kg the row shows the same range converted to kg
- **BUT** the stored values do not change

### Requirement: A gym can be deleted with undo
Any gym except the default gym SHALL offer Delete in its row actions and its editor. Delete SHALL remove the gym at once from every list with an undo snackbar and keep a deletion record so it can sync. If another live gym has taken the deleted gym's name (ignoring case) before Undo, the undo SHALL be refused: the deleted gym SHALL stay deleted and a message SHALL say the name is already used. For the default gym, Delete SHALL NOT be offered and a hint SHALL say to make another gym the default first.

#### Scenario: Delete and undo
- **GIVEN** "Central" is not the default gym
- **WHEN** the user deletes "Central" and taps Undo
- **THEN** "Central" disappears, and after Undo it is back with its inventory and plates

#### Scenario: Undo after the name was taken
- **GIVEN** the user deleted "Central" and its undo is still offered
- **AND** another live gym has since been named "CENTRAL"
- **WHEN** the user taps Undo
- **THEN** a message says the name is already used
- **AND** the deleted "Central" stays deleted
- **AND** the gym "CENTRAL" is unchanged

#### Scenario: Default gym cannot be deleted
- **GIVEN** "Home" is the default gym
- **WHEN** the user opens the actions for "Home"
- **THEN** Delete is not offered, and a hint says to make another gym the default first

#### Scenario: Delete offline and signed out
- **GIVEN** the device is offline and the user is signed out
- **WHEN** the user deletes a gym that is not the default
- **THEN** it disappears at once and its deletion is kept for a later upload

### Requirement: Available weights can be looked up per gym and equipment
For a gym and an equipment type the app SHALL provide the available weights: for a range, From and every Step above it up to To; for bar equipment, the bar weight plus two of every combination of the gym's plates up to 250 kg of plates per side (assumed), for limited and unlimited plates alike; without gym detail, multiples of the equipment's default increment (assumed). It SHALL also report whether the equipment is available at the gym. Weights SHALL be in the user's weight unit when shown.

#### Scenario: Dumbbell weights at a configured gym
- **GIVEN** "Home" has Dumbbell 2–40 kg step 2
- **WHEN** the available Dumbbell weights at "Home" are requested
- **THEN** they are 2, 4, 6 … 40 kg and Dumbbell is reported as available

#### Scenario: Barbell weights with a limited plate set
- **GIVEN** "Home" has a 20 kg bar and plates 20 kg × 2 pairs, 10 kg × 1 pair, 5 kg × 1 pair and 2.5 kg × 1 pair
- **WHEN** the available Barbell weights at "Home" are requested
- **THEN** the lowest is 20 kg, the highest is 135 kg, and 25 kg and 130 kg are included

#### Scenario: Plate set heavier than the bound
- **GIVEN** "Home" has a 20 kg bar and plates 50 kg × 6 pairs
- **WHEN** the available Barbell weights at "Home" are requested
- **THEN** the highest is 520 kg, with 250 kg of plates per side

#### Scenario: Equipment not available
- **GIVEN** Cable is not available at "Home"
- **WHEN** the available Cable weights at "Home" are requested
- **THEN** Cable is reported as not available
- **AND** weights from the equipment default increment are still given

### Requirement: The next weight step up or down can be looked up
For a gym, an equipment type and a current weight, the app SHALL give the next available weight above and below it. A weight between two available weights SHALL step to the nearest available one in that direction. Above the highest or below the lowest available weight there SHALL be no step in that direction. Without gym detail the step SHALL be the default increment, not below 0. Without a default increment there SHALL be no step.

#### Scenario: Step up and down within a range
- **GIVEN** "Home" has Dumbbell 2–40 kg step 2
- **WHEN** the steps from 20 kg are requested
- **THEN** the next weight up is 22 kg and down is 18 kg

#### Scenario: Off-grid weight
- **GIVEN** "Home" has Dumbbell 2–40 kg step 2
- **WHEN** the steps from 23 kg are requested
- **THEN** the next weight up is 24 kg and down is 22 kg

#### Scenario: At the heaviest weight
- **GIVEN** "Home" has Machine 5–100 kg step 5
- **WHEN** the steps from 100 kg are requested
- **THEN** there is no step up, and the next weight down is 95 kg

#### Scenario: Fallback to the default increment
- **GIVEN** the default gym has everything available and Dumbbell's default increment is 2 kg
- **WHEN** the steps for Dumbbell from 20 kg are requested
- **THEN** the next weight up is 22 kg and down is 18 kg

#### Scenario: No increment at all
- **GIVEN** Resistance Band has no default increment and no gym detail
- **WHEN** the steps are requested
- **THEN** there is no step in either direction

#### Scenario: Barbell with unlimited plates
- **GIVEN** a gym with unlimited kg plates and a 20 kg bar
- **WHEN** the steps for Barbell from 60 kg are requested
- **THEN** the next weight up is 62.5 kg and down is 57.5 kg

### Requirement: Plates per side can be looked up for a bar weight
For a gym, a bar equipment type and a target total weight, the app SHALL give the plates to load on each side, heaviest first, using the fewest plates and preferring heavier plates on ties (assumed). When the target cannot be loaded exactly, it SHALL give the nearest lower and nearest higher loadable totals with their plates, if any. A target below the bar weight SHALL give the bar alone as the nearest higher total.

#### Scenario: Exact load with unlimited plates
- **GIVEN** a gym with unlimited kg plates and a 20 kg bar
- **WHEN** the plates for 100 kg are requested
- **THEN** each side gets 25 kg and 15 kg

#### Scenario: Not loadable exactly
- **GIVEN** a gym with unlimited kg plates and a 20 kg bar
- **WHEN** the plates for 101 kg are requested
- **THEN** the nearest lower total is 100 kg (25 kg, 15 kg per side)
- **AND** the nearest higher total is 102.5 kg (25 kg, 15 kg, 1.25 kg per side)

#### Scenario: Beyond the plate set
- **GIVEN** "Home" has a 20 kg bar and plates allowing at most 135 kg
- **WHEN** the plates for 140 kg are requested
- **THEN** the nearest lower total is 135 kg with its plates
- **BUT** there is no higher total

#### Scenario: Below the bar
- **GIVEN** a 20 kg bar
- **WHEN** the plates for 15 kg are requested
- **THEN** the nearest higher total is 20 kg with no plates

### Requirement: Gym support can be computed for required equipment
For a set of required equipment types (for example those a program plans to use), the app SHALL give, for every live gym, default first then by name, either "supported" or the missing equipment types sorted by name. It SHALL be information only and never block anything. Bodyweight and gyms with everything available SHALL always count as available. When no live gym exists, the result SHALL be a single supported entry without an id or a name, standing in for the gym with everything available. The result SHALL update when gyms or inventories change.

#### Scenario: One gym misses equipment
- **GIVEN** "Central" has everything available and "Home" has only Dumbbell available
- **WHEN** support for Barbell, Dumbbell and Cable is requested
- **THEN** "Central" is supported
- **AND** "Home" is missing Barbell and Cable

#### Scenario: Inventory change updates the result
- **GIVEN** support for Barbell at "Home" shows Barbell missing
- **WHEN** the user marks Barbell as available at "Home"
- **THEN** the result shows "Home" as supported

#### Scenario: Nothing required
- **WHEN** support for an empty set of equipment, or only Bodyweight, is requested
- **THEN** every gym is supported

#### Scenario: No gyms exist
- **GIVEN** the user has no live gym
- **WHEN** support for Barbell and Cable is requested
- **THEN** the result is one supported entry
- **AND** the entry has no id and no name

### Requirement: A gym can be exported as a file
A gym's row actions SHALL offer Export, which shares the gym as a portable-format file through the Android share sheet, offline. The file SHALL contain the gym's name, everything-available state, inventory with ranges and bar weights, and plates or unlimited, with weights in kilograms and custom equipment types as dependencies. It SHALL NOT contain the default-gym choice, workout logs or other personal data.

#### Scenario: Export offline
- **GIVEN** the device is offline and "Home" has a configured inventory
- **WHEN** the user chooses Export on "Home"
- **THEN** the share sheet opens with a file containing "Home" and its inventory and plates
- **BUT** the file does not say whether "Home" is the default gym

### Requirement: A gym can be imported from a file
Opening a portable-format file with a gym SHALL show a preview, for example "adds gym 'Home' with 8 equipment types", before anything is saved. Saving SHALL add the gym as a new copy that is not the default, even when the file was exported from someone's default gym. A name already used SHALL get a number suffix, for example "Home (2)" (assumed). Invalid gym content SHALL be rejected with a reason and nothing saved.

#### Scenario: Import offline with preview
- **GIVEN** the device is offline and the user opens a file containing the gym "Home" with 8 equipment types
- **WHEN** the preview is shown and the user confirms
- **THEN** a gym "Home" with the same inventory and plates is added
- **AND** it is not the default gym

#### Scenario: Name already used
- **GIVEN** a gym "Home" exists
- **WHEN** the user imports a file with a gym "Home"
- **THEN** the imported gym is named "Home (2)"

#### Scenario: Another user's default gym
- **GIVEN** the user has the default gym "My gym"
- **WHEN** the user imports a file that a friend exported from their own "My gym"
- **THEN** a separate gym "My gym (2)" is added with the friend's inventory
- **BUT** the user's own "My gym" is unchanged and stays the default

#### Scenario: Invalid gym content
- **WHEN** the user opens a file whose gym has a range with From above To, a Step of 0, or more than 20 plate weights
- **THEN** the import is refused with a reason
- **BUT** nothing is saved

### Requirement: Gyms sync with the account
When the user is signed in, gyms, their inventories, plates, deletions and the default-gym choice SHALL sync between the user's devices in the background. Edits to different fields SHALL both be kept, a deletion SHALL win over a concurrent edit, the same equipment or plate weight set on two devices SHALL end up once, and removed equipment or plates SHALL be addable again on any device. Signed out, gyms SHALL stay on the device only.

#### Scenario: Inventory edited on one device
- **GIVEN** the user is signed in on a phone and a tablet
- **WHEN** the user sets Dumbbell 2–40 kg step 2 at "Home" on the phone and both devices sync
- **THEN** the tablet shows the same Dumbbell range at "Home"

#### Scenario: Default chosen on two devices
- **GIVEN** both devices are offline
- **WHEN** the phone makes "Home" the default and later the tablet makes "Central" the default, and both sync
- **THEN** both devices show "Central" as the only default gym

#### Scenario: Same equipment marked on two devices
- **GIVEN** both devices are offline and Cable is not available at "Home"
- **WHEN** both devices mark Cable as available at "Home" and both sync
- **THEN** "Home" lists Cable once, as available

#### Scenario: Plate removed on one device and added again on the other
- **GIVEN** the phone removed the 2.5 kg plate from "Home" and both devices synced
- **WHEN** the tablet adds a 2.5 kg plate with 1 pair at "Home" and both devices sync again
- **THEN** both devices list the 2.5 kg plate once, with 1 pair

#### Scenario: Delete wins
- **GIVEN** both devices are offline
- **WHEN** the phone deletes "Central" and the tablet changes its name, and both sync later
- **THEN** "Central" is deleted on both devices

#### Scenario: Signed out stays local
- **GIVEN** the user is signed out
- **WHEN** the user creates, edits and deletes gyms
- **THEN** all changes stay on the device and are kept for upload after a later sign-in

### Requirement: Gym data read from storage, files or sync is treated as untrusted
Gym values that come from storage, imported files or sync and break the validation rules SHALL NOT crash the app or produce wrong steps. An invalid range SHALL be treated as no range (default increment applies), an invalid bar weight as the default bar weight and invalid plates as absent. Over-long names SHALL be shown cut with an ellipsis. Inventory entries for missing or deleted equipment types SHALL be ignored.

#### Scenario: Broken range from sync
- **GIVEN** a sync brings in a Dumbbell range at "Home" with a Step of 0
- **WHEN** the steps for Dumbbell at "Home" are requested
- **THEN** the default Dumbbell increment is used
- **AND** the Dumbbell row shows the default step

### Requirement: Gyms stay fast
Opening the Gyms tab or a gym editor SHALL show local data without a blocking spinner. Next-step and plates-per-side lookups SHALL each answer within 1 ms on the S26 Ultra once the gym's data is loaded (assumed), and support results for 20 gyms (assumed) SHALL be ready within one frame of an inventory change.

#### Scenario: Gyms tab opens without waiting
- **GIVEN** the user has 20 gyms
- **WHEN** the user opens the Gyms tab
- **THEN** the list is shown without a loading spinner

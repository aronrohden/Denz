# equipment Specification

## Purpose

Keeps the list of equipment types that exercises can be done with, and for each type the default way a weight is entered, the default weight step and whether it is part of exercise names, so that exercises, gyms and workout logging name exercises and read and step weights the same way.

## Requirements

### Requirement: Default equipment types
On first launch the app SHALL offer, without network or sign-in, the default equipment types Barbell, Dumbbell, Kettlebell, Machine, Cable, Smith Machine, EZ Bar, Trap Bar, Bodyweight, Resistance Band, Treadmill, Exercise Bike and Rowing Machine (assumed list). Bodyweight stands for "no external equipment".

#### Scenario: Default list on first launch offline
- **GIVEN** the app is launched for the first time with no network and the user is signed out
- **WHEN** the user opens Manage equipment
- **THEN** the 13 default equipment types are listed, sorted by name

#### Scenario: Restart does not duplicate
- **GIVEN** the default equipment types exist
- **WHEN** the app is restarted or updated, or a second signed-in device syncs
- **THEN** each default equipment type exists exactly once

#### Scenario: Deleted or edited default stays as the user left it
- **GIVEN** the user deleted the unused default type Rowing Machine and changed Dumbbell's increment to 2.5 kg
- **WHEN** the app is restarted or updated
- **THEN** Rowing Machine is not shown again
- **AND** Dumbbell's increment is still 2.5 kg

### Requirement: Each equipment type has a default weight-entry convention
Each equipment type SHALL have a default weight-entry convention, one of: total incl. bar, per hand (pair), single implement, stack, bodyweight, weighted or assisted. It SHALL be used to pre-fill the convention when the type is added to an exercise. Changing it SHALL NOT change exercises that already use the type.

#### Scenario: Default conventions
- **WHEN** the default equipment types are shown
- **THEN** Barbell, Smith Machine, EZ Bar and Trap Bar default to total incl. bar
- **AND** Dumbbell defaults to per hand, Kettlebell to single implement (assumed), Machine and Cable to stack
- **AND** Bodyweight, Treadmill, Exercise Bike and Rowing Machine default to bodyweight (assumed), and Resistance Band to assisted (assumed)

#### Scenario: Pre-fill on an exercise
- **GIVEN** Dumbbell's default convention is per hand
- **WHEN** the user adds Dumbbell to an exercise
- **THEN** the new equipment option's convention is per hand

#### Scenario: Changing the default leaves exercises alone
- **GIVEN** an exercise uses Kettlebell with single implement
- **WHEN** the user changes Kettlebell's default convention to per hand
- **THEN** the exercise's Kettlebell option is still single implement
- **BUT** Kettlebell added to another exercise afterwards starts as per hand

### Requirement: Each equipment type has an optional default increment
Each equipment type SHALL have an optional default weight increment, the step used when no gym defines a real one. Defaults: Barbell 2.5 kg, Dumbbell 2 kg, Machine 5 kg (brief). Assumed: Cable 5 kg, Kettlebell 4 kg, Smith Machine, EZ Bar, Trap Bar and Bodyweight 2.5 kg; Resistance Band, Treadmill, Exercise Bike and Rowing Machine none.

#### Scenario: Default increments
- **WHEN** the default equipment types are shown in kg
- **THEN** Barbell shows +2.5 kg, Dumbbell +2 kg and Machine +5 kg
- **AND** Treadmill shows no increment

#### Scenario: Remove the increment
- **GIVEN** Cable has an increment of 5 kg
- **WHEN** the user clears the increment
- **THEN** Cable shows no increment

### Requirement: Each equipment type states if it is part of exercise names
Each equipment type SHALL have a "Show in exercise names" setting, on for every type except the defaults Bodyweight and Rowing Machine (assumed). It SHALL only decide whether the type's name is part of generated exercise names (see `exercise-library`). It SHALL NOT hide the equipment on cards, lists or choices. Changing it SHALL change every generated name at once.

#### Scenario: Defaults
- **WHEN** the default equipment types are shown in their editors
- **THEN** "Show in exercise names" is off for Bodyweight and Rowing Machine and on for the other 11 types

#### Scenario: New type
- **WHEN** the user adds the type "Safety squat bar"
- **THEN** "Show in exercise names" is on

#### Scenario: Turn it off
- **GIVEN** an exercise is shown as "Treadmill Running"
- **WHEN** the user turns off "Show in exercise names" for Treadmill
- **THEN** its full name is "Running"
- **BUT** a card showing it still shows Treadmill as its equipment

### Requirement: Increments are entered and shown in the user's weight unit
The increment SHALL be shown and entered in the user's weight unit, using the region's number format and decimal input. It SHALL be stored in kilograms, so changing the unit never changes the stored step. A valid increment SHALL be more than 0 and at most 50 kg, or the same in lb, with at most 2 fraction digits (assumed).

#### Scenario: Danish input in kg
- **GIVEN** the region is da-DK and the weight unit is kg
- **WHEN** the user enters "1,25" as Barbell's increment
- **THEN** 1.25 kg is stored and shown as "1,25 kg"

#### Scenario: Shown in lb
- **GIVEN** Barbell's increment is 2.5 kg and the region is en-US
- **WHEN** the user switches the weight unit to lb
- **THEN** the increment is shown as "5.51 lb"
- **BUT** the stored value is still 2.5 kg

#### Scenario: Invalid increment
- **WHEN** the user enters "0", "-2", "60" in kg or "abc"
- **THEN** an inline error states the allowed range or format
- **BUT** no value is stored

### Requirement: Equipment types are managed from the Exercises tab
The Exercises tab's top-bar overflow SHALL offer "Manage equipment" (assumed). It opens a list of live, non-archived equipment types sorted by name, each showing its name, default convention and increment, with a pinned action to add a type. Tapping a type SHALL open its editor.

#### Scenario: Open the management screen
- **GIVEN** the Exercises tab is shown
- **WHEN** the user chooses Manage equipment in the overflow menu
- **THEN** the equipment list is shown with each type's name, default convention and increment
- **AND** an "Add equipment" action is pinned at the bottom

#### Scenario: Back returns to Exercises
- **GIVEN** Manage equipment was opened from the Exercises tab
- **WHEN** the user presses back
- **THEN** the Exercises tab is shown as the user left it

### Requirement: User can add equipment types
The user SHALL be able to add an equipment type with a name, a default convention (pre-set to total incl. bar, assumed), an optional increment and "Show in exercise names" (on). It SHALL be stored as soon as its name is valid, with no Save button. Leaving before a valid name is entered SHALL store nothing.

#### Scenario: Add a type
- **GIVEN** Manage equipment is shown
- **WHEN** the user taps Add equipment, types "Safety squat bar" and enters an increment of 2.5 kg
- **THEN** "Safety squat bar" is stored with total incl. bar and +2.5 kg
- **AND** it is offered when adding equipment to an exercise

#### Scenario: Leave without a name
- **GIVEN** the user tapped Add equipment
- **WHEN** the user leaves without typing a name
- **THEN** no equipment type is stored

#### Scenario: Add offline and signed out
- **GIVEN** the device is offline and the user is signed out
- **WHEN** the user adds an equipment type
- **THEN** it is stored and usable at once

### Requirement: Equipment names are validated
An equipment name SHALL be trimmed, 1 to 40 characters (assumed, counted as Unicode code points), free of line breaks and other control characters, and unique among the user's equipment types ignoring case, including archived ones (assumed). An invalid name SHALL show an inline error and SHALL NOT be stored.

#### Scenario: Duplicate name
- **GIVEN** an equipment type "Cable" exists
- **WHEN** the user names another type "CABLE"
- **THEN** an inline error says the name is already used
- **BUT** the name is not stored

#### Scenario: Empty, too long or control characters
- **WHEN** the user enters only spaces, 41 characters, or a name with a line break
- **THEN** an inline error is shown and the name is not stored

### Requirement: Editing an equipment type shows its use
The equipment editor SHALL show how many of the user's non-deleted exercises have an equipment option with this type, as "Used by N exercises" (assumed, consistent with muscle groups). The count SHALL update while the editor is open.

#### Scenario: Used type
- **GIVEN** 4 exercises have a Dumbbell option, one of them two Dumbbell options
- **WHEN** the user opens the editor for Dumbbell
- **THEN** it shows "Used by 4 exercises"

#### Scenario: Unused type
- **GIVEN** no exercise uses Rowing Machine
- **WHEN** the user opens its editor
- **THEN** it shows "Not used by any exercise"

### Requirement: An equipment type in use can only be archived
An equipment type used by any non-deleted exercise's equipment option SHALL offer only Archive, not Delete. An archived type SHALL disappear from the list and from new choices, but SHALL stay on the exercises that use it. Archive SHALL take effect at once with an undo snackbar. "Show archived" SHALL list archived types and allow restoring them.

#### Scenario: Archive a used type
- **GIVEN** Smith Machine is used by an exercise
- **WHEN** the user archives Smith Machine
- **THEN** it is no longer offered when adding equipment to an exercise
- **AND** an undo snackbar is shown
- **BUT** the exercise still shows its Smith Machine option

#### Scenario: Delete not offered while in use
- **GIVEN** Barbell is used by an exercise
- **WHEN** the user opens Barbell's actions
- **THEN** Archive is offered but Delete is not, and a hint says the type is in use

#### Scenario: Restore
- **GIVEN** Smith Machine is archived
- **WHEN** the user turns on Show archived and restores it
- **THEN** Smith Machine is listed and offered again

### Requirement: An unused equipment type can be deleted
An equipment type not used by any non-deleted exercise SHALL offer Delete as well as Archive. Delete SHALL remove it at once from every list and choice with an undo snackbar, and SHALL keep a deletion record so the deletion can sync.

#### Scenario: Delete and undo
- **GIVEN** "Safety squat bar" is not used by any exercise
- **WHEN** the user deletes it and then taps Undo
- **THEN** it disappears, and after Undo it is back with its name, convention and increment

#### Scenario: Delete offline and signed out
- **GIVEN** the device is offline and the user is signed out
- **WHEN** the user deletes an unused equipment type
- **THEN** it disappears at once and its deletion is kept for a later upload

### Requirement: Equipment types sync with the account
When the user is signed in, equipment types with their names, default conventions, increments, "Show in exercise names", archive state and deletions SHALL sync between the user's devices in the background. Edits to different fields on two devices SHALL both be kept, and a deletion SHALL win over a concurrent edit. Signed out, they SHALL stay on the device only.

#### Scenario: Increment edited on one device
- **GIVEN** the user is signed in on a phone and a tablet
- **WHEN** the user changes Dumbbell's increment to 2.5 kg on the phone and both devices sync
- **THEN** the tablet shows Dumbbell with +2.5 kg

#### Scenario: Different fields edited on two devices
- **GIVEN** both devices are offline
- **WHEN** the phone renames a custom type and the tablet changes its increment, and both sync later
- **THEN** both devices show the new name and the new increment

#### Scenario: Delete wins
- **GIVEN** both devices are offline
- **WHEN** the phone deletes an unused custom type and the tablet changes its increment, and both sync later
- **THEN** the type is deleted on both devices

#### Scenario: Signed out stays local
- **GIVEN** the user is signed out
- **WHEN** the user adds, edits and deletes equipment types
- **THEN** all changes stay on the device and are kept for upload after a later sign-in

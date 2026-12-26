# variations Specification

## Purpose

Keeps the list of variations, such as Incline, Close-Grip or Single-Arm, that the user can reuse across exercises, so that the same change to a movement is always named the same way and becomes part of the generated exercise name.

## Requirements

### Requirement: Default variations
On first launch the app SHALL offer, without network or sign-in, the default variations Close-Grip, Decline, Eccentric, Incline, Neutral-Grip, Paused, Reverse-Grip, Seated, Single-Arm, Single-Leg, Standing and Wide-Grip (assumed list). There SHALL be no variation for the standard version of a movement: an exercise without a variation is the standard version. Defaults SHALL be added once and never changed back or brought back after the user edits or deletes them.

#### Scenario: Default list on first launch offline
- **GIVEN** the app is launched for the first time with no network and the user is signed out
- **WHEN** the user opens Manage variations
- **THEN** the 12 default variations are listed, sorted by name
- **BUT** no "Flat" or "Standard" variation is listed

#### Scenario: Restart does not duplicate
- **GIVEN** the default variations exist
- **WHEN** the app is restarted or updated, or a second signed-in device syncs
- **THEN** each default variation exists exactly once

#### Scenario: Deleted or renamed default stays as the user left it
- **GIVEN** the user deleted the unused default Paused and renamed Eccentric to "Negative"
- **WHEN** the app is restarted or updated
- **THEN** Paused is not shown again
- **AND** the other variation is still named "Negative"

### Requirement: Variations are managed from the Exercises tab
The Exercises tab's top-bar overflow SHALL offer "Manage variations". It opens a list of live, non-archived variations sorted by name, with a pinned action to add one. Tapping a variation SHALL open its editor, which holds its name and its use.

#### Scenario: Open the management screen
- **GIVEN** the Exercises tab is shown
- **WHEN** the user chooses Manage variations in the overflow menu
- **THEN** the variation list is shown
- **AND** an "Add variation" action is pinned at the bottom

#### Scenario: Back returns to Exercises
- **GIVEN** Manage variations was opened from the Exercises tab
- **WHEN** the user presses back
- **THEN** the Exercises tab is shown as the user left it

#### Scenario: Large text and TalkBack
- **GIVEN** the font scale is 200% and TalkBack is on
- **WHEN** the variation list and the editor are shown
- **THEN** every row, field and action is readable, reachable and announced

### Requirement: User can add variations
The user SHALL be able to add a variation with a name. It SHALL be stored as soon as its name is valid, with no Save button, and SHALL be offered on every exercise at once. Leaving before a valid name is entered SHALL store nothing.

#### Scenario: Add a variation
- **GIVEN** Manage variations is shown
- **WHEN** the user taps Add variation and types "Deficit"
- **THEN** "Deficit" is stored and offered when picking variations for any exercise

#### Scenario: Leave without a name
- **GIVEN** the user tapped Add variation
- **WHEN** the user leaves without typing a name
- **THEN** no variation is stored

#### Scenario: Add offline and signed out
- **GIVEN** the device is offline and the user is signed out
- **WHEN** the user adds a variation
- **THEN** it is stored and usable at once

### Requirement: Variation names are validated
A variation name SHALL be trimmed, 1 to 40 characters (assumed, counted as Unicode code points), free of line breaks and other control characters, and unique among the user's variations ignoring case, including archived ones (assumed). An invalid name SHALL show an inline error and SHALL NOT be stored.

#### Scenario: Duplicate name
- **GIVEN** a variation "Incline" exists
- **WHEN** the user names another variation "incline "
- **THEN** an inline error says the name is already used
- **BUT** the name is not stored

#### Scenario: Name of an archived variation
- **GIVEN** an archived variation "Paused"
- **WHEN** the user names a new variation "Paused"
- **THEN** an inline error says the name is used by an archived variation

#### Scenario: Empty, too long or control characters
- **WHEN** the user enters only spaces, 41 characters, or a name with a line break
- **THEN** an inline error is shown and the name is not stored

### Requirement: Renaming a variation renames its exercises
A changed variation name SHALL be shown at once in the generated name of every exercise that uses it, including in plans and past workouts. No exercise SHALL need to be edited.

#### Scenario: Rename once
- **GIVEN** 3 exercises use the variation Eccentric
- **WHEN** the user renames it to "Negative"
- **THEN** all 3 exercises show "Negative" in their names

### Requirement: Editing a variation shows its use
The variation editor SHALL show how many of the user's non-deleted exercises use it, as "Used by N exercises", archived exercises included. The count SHALL update while the editor is open.

#### Scenario: Used variation
- **GIVEN** 4 exercises use Incline, one of them as its second variation
- **WHEN** the user opens the editor for Incline
- **THEN** it shows "Used by 4 exercises"

#### Scenario: Unused variation
- **GIVEN** no exercise uses Paused
- **WHEN** the user opens its editor
- **THEN** it shows "Not used by any exercise"

### Requirement: A variation in use can only be archived
A variation used by any non-deleted exercise SHALL offer only Archive, not Delete. An archived variation SHALL disappear from the list and from new choices, but SHALL stay in the names of the exercises that use it. Archive SHALL take effect at once with an undo snackbar. "Show archived" SHALL list archived variations and allow restoring them.

#### Scenario: Archive a used variation
- **GIVEN** Incline is used by Incline Chest Press
- **WHEN** the user archives Incline
- **THEN** it is no longer offered when picking variations and an undo snackbar is shown
- **BUT** the exercise is still named "Incline Chest Press"

#### Scenario: Delete not offered while in use
- **GIVEN** Incline is used by an exercise
- **WHEN** the user opens Incline's actions
- **THEN** Archive is offered but Delete is not, and a hint says the variation is in use

#### Scenario: Restore
- **GIVEN** Incline is archived
- **WHEN** the user turns on Show archived and restores it
- **THEN** Incline is listed and offered again

### Requirement: An unused variation can be deleted
A variation not used by any non-deleted exercise SHALL offer Delete as well as Archive. Delete SHALL remove it at once from every list and choice with an undo snackbar, and SHALL keep a deletion record so the deletion can sync.

#### Scenario: Delete and undo
- **GIVEN** "Deficit" is not used by any exercise
- **WHEN** the user deletes it and then taps Undo
- **THEN** it disappears, and after Undo it is back with its name

### Requirement: Variations sync with the account
When the user is signed in, variations with their names, archive state and deletions SHALL sync between the user's devices in the background. A deletion SHALL win over a concurrent edit. Signed out, they SHALL stay on the device only.

#### Scenario: New variation reaches the other device
- **GIVEN** the user is signed in on a phone and a tablet
- **WHEN** the user adds "Deficit" on the phone and both sync
- **THEN** the tablet offers "Deficit" when picking variations

#### Scenario: Variation deleted elsewhere while in use
- **GIVEN** the phone deleted the unused variation "Deficit" while the tablet, offline, added it to Deadlift
- **WHEN** both devices sync
- **THEN** "Deficit" is deleted on both devices
- **AND** the exercise is named "Deadlift" on both

#### Scenario: Signed out stays local
- **GIVEN** the user is signed out
- **WHEN** the user adds, renames and deletes variations
- **THEN** all changes stay on the device and are kept for upload after a later sign-in

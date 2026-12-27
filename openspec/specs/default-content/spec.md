# default-content Specification

## Purpose

Gives every user a full default library from the first launch and again after a local-data wipe, offline, and keeps it under the user's control: new defaults arrive with app updates, but nothing the user deleted, hid or edited is ever brought back or overwritten, and Settings lets the user show, hide and restore default content.

## Requirements

### Requirement: Default content is added on first launch
On first launch the app SHALL add the bundled default content in the background, offline and signed out. The UI SHALL never wait for it: screens show what is stored and fill in as default items arrive, with no blocking spinner and no empty-state message before the first default content import has finished once.

#### Scenario: First launch offline
- **GIVEN** a fresh install in airplane mode, signed out
- **WHEN** the user opens Plan > Exercises shortly after launch
- **THEN** the default exercises are listed
- **AND** no network message and no blocking spinner were shown

#### Scenario: No false empty state
- **GIVEN** a fresh install
- **WHEN** Plan > Exercises is shown before the default content import has finished
- **THEN** no "no exercises" message is shown

#### Scenario: Startup not slowed
- **WHEN** the startup benchmark runs a cold first launch
- **THEN** startup stays within the app-wide startup target

### Requirement: Default content covers the library
The default content SHALL contain the full default muscle group, equipment and variation lists and about 50 to 100 exercises (drafted by the agent, reviewed by the owner). It SHALL cover every tracking type and every weight-entry convention, include every starter item of `exercise-master-data` with the same identity, and pass the same checks as any shared file.

#### Scenario: Coverage
- **WHEN** the default content is inspected
- **THEN** it has between 50 and 100 exercises
- **AND** at least one exercise for each of the six tracking types and one option for each of the seven conventions

#### Scenario: Starter items kept
- **GIVEN** a device that already has the starter set from an earlier version
- **WHEN** the version with the full default content starts
- **THEN** each starter item exists exactly once with its existing values
- **AND** the default items that were missing are added

#### Scenario: Broken bundle caught before release
- **WHEN** the bundled default content fails a check, such as a missing reference or a value out of range
- **THEN** the build's automated checks fail

### Requirement: Default exercises are proper exercises of their own
Default exercises that would still differ with the same equipment and variation SHALL be separate exercises, named by the movement people use in the gym. A default variation SHALL be used only for a change that makes sense for several movements. An alternate name SHALL be only another word for the same movement.

#### Scenario: Presses
- **WHEN** the default content is inspected
- **THEN** Overhead Press, Shoulder Press and Military Press are three exercises
- **BUT** none of them is an alternate name of another

#### Scenario: Curls
- **WHEN** the default content is inspected
- **THEN** Biceps Curl, Hammer Curl and Concentration Curl are three exercises
- **AND** Concentration Curl with Dumbbell is named "Dumbbell Concentration Curl"

#### Scenario: One word for the same lift
- **WHEN** the default content is inspected
- **THEN** Chest Press is also known as "Bench Press" and no exercise has the movement "Bench Press"

#### Scenario: Equipment or variation inside a movement
- **WHEN** a default movement starts with the name of a default variation or equipment type, such as "Cable Crossover"
- **THEN** the build's automated checks fail

### Requirement: Default content later includes a gym and a demo program
The default content SHALL include the default gym "everything available" once `gyms` enables gym units and the owner's demo program once `program-editor` enables program units and the owner has provided it (assumed). Each SHALL be added like any other default item, and the default content SHALL ship with whatever items exist.

#### Scenario: Gym added by a later version
- **GIVEN** a device with the default exercises and no default gym
- **WHEN** a version whose default content includes the default gym starts
- **THEN** the default gym "everything available" is added once

### Requirement: App updates add new defaults only
When a newer app version ships default content with new items, the app SHALL add the new items in the background on its next start. It SHALL NOT change any existing item, SHALL NOT bring back a default item the user deleted, and SHALL NOT un-hide a default item the user hid.

#### Scenario: New default exercise in an update
- **GIVEN** a device with the default content of the previous version
- **WHEN** an update that adds the default exercise "Box Jump" starts
- **THEN** "Box Jump" is added once

#### Scenario: Deleted default stays deleted
- **GIVEN** the user deleted the unused default exercise Crunch
- **WHEN** the app is restarted or updated
- **THEN** Crunch is not shown again

#### Scenario: Hidden default stays hidden
- **GIVEN** the user hid the default exercise Rowing
- **WHEN** the app is updated
- **THEN** Rowing stays hidden

#### Scenario: Edited default kept
- **GIVEN** the user changed the default Chest Press's cooldown to 3:00
- **WHEN** the app is updated
- **THEN** Chest Press's cooldown is still 3:00

### Requirement: Default items in use can only be hidden
A default item SHALL follow the same rules as any item: when plans or logs use it, it SHALL offer only Archive, which hides it (in this spec "hidden" means archived), and when nothing uses it, it SHALL also offer Delete, with an undo snackbar for both. Hidden default items SHALL keep working wherever they are used.

#### Scenario: Used default
- **GIVEN** the default Chest Press is used by a program
- **WHEN** the user opens its row actions
- **THEN** Archive is offered but Delete is not, with a hint that it is in use

#### Scenario: Unused default
- **GIVEN** the default Crunch is not used by any plan or log
- **WHEN** the user deletes it and does not tap Undo
- **THEN** Crunch is deleted

### Requirement: Settings has a Default content section
Settings SHALL show a Default content section (assumed placement: after Planning, before About) with "Show default exercises", "Show default programs" and "Restore defaults". "Show default programs" SHALL be shown only when the default content contains at least one program (assumed). The show choices SHALL be user preferences that sync with the account (assumed).

#### Scenario: Section shown
- **WHEN** the user opens Settings
- **THEN** a Default content section with "Show default exercises" turned on and "Restore defaults" is shown

#### Scenario: No default programs yet
- **GIVEN** the default content contains no program
- **WHEN** the user opens Settings
- **THEN** "Show default programs" is not shown

#### Scenario: Large text and TalkBack
- **GIVEN** the font scale is 200% and TalkBack is on
- **WHEN** the Default content section is shown
- **THEN** every row is readable, reachable and announced with its name and state

### Requirement: Default exercises can be hidden all at once
When "Show default exercises" is off, default exercises SHALL be left out of the Exercises list, its search and every exercise picker, and the Exercises tab SHALL show a short note that default exercises are hidden with an action to show them (assumed). Default exercises SHALL keep working wherever plans or logs use them. Turning the setting on SHALL show them again.

#### Scenario: Hide default exercises
- **GIVEN** the user has the default exercises and one custom exercise "Landmine Press"
- **WHEN** the user turns off "Show default exercises"
- **THEN** the Exercises tab lists only "Landmine Press" and a note that default exercises are hidden

#### Scenario: Used exercise still shown in its plan
- **GIVEN** a program uses the default Chest Press and default exercises are hidden
- **WHEN** the user opens that program
- **THEN** Chest Press is shown in it

#### Scenario: Synced to another device
- **GIVEN** the user is signed in on a phone and a tablet
- **WHEN** the user turns off "Show default exercises" on the phone and both sync
- **THEN** the tablet also hides default exercises

### Requirement: Default programs can be hidden all at once
When "Show default programs" is off, default programs SHALL be left out of the places that offer programs to choose from (assumed: the program catalogue built by `program-editor`). A default program the user already started SHALL keep working.

#### Scenario: Hide default programs
- **GIVEN** the default content contains the demo program
- **WHEN** the user turns off "Show default programs"
- **THEN** the demo program is no longer offered as a choice

### Requirement: Restore defaults brings default content back
"Restore defaults" SHALL un-hide every hidden default muscle group, equipment type, variation and exercise, add every default item that was never added, and turn on both show settings, with an undo snackbar. Undo SHALL hide again what it un-hid and return the show settings to their earlier values. Restore SHALL NOT duplicate items or overwrite edits, and SHALL NEVER bring back a default the user deleted on any device of the account.

#### Scenario: Restore
- **GIVEN** the user hid the default Rowing, turned off "Show default exercises" and changed the movement of the default Plank to "Front Plank"
- **WHEN** the user taps "Restore defaults"
- **THEN** Rowing and all default exercises are shown again
- **AND** "Front Plank" keeps its name and exists once

#### Scenario: Deleted default not restored
- **GIVEN** the user deleted the default Crunch
- **WHEN** the user taps "Restore defaults"
- **THEN** Crunch is not brought back

#### Scenario: Default deleted on another device not restored
- **GIVEN** the user is signed in on a phone and a tablet, deleted the default Crunch on the phone and it synced
- **AND** the tablet is offline and has not received the deletion yet
- **WHEN** the user taps "Restore defaults" on the tablet and the tablet syncs later
- **THEN** Crunch is deleted on both devices

#### Scenario: Undo restore
- **GIVEN** the user hid Rowing and then tapped "Restore defaults"
- **WHEN** the user taps Undo
- **THEN** Rowing is hidden again and the show settings return to their earlier values

#### Scenario: Restore offline
- **GIVEN** the device is offline and the user is signed out
- **WHEN** the user taps "Restore defaults"
- **THEN** the defaults are restored at once without a network message

### Requirement: Default content keeps one identity on every device
Each default item SHALL exist once per account. When two signed-in devices each added the default content, including while offline, the user SHALL see each default item once after sync. Default items the user never changed SHALL NOT be uploaded to the cloud. An edit to a default item on one device SHALL win over the untouched default on another, and a deletion of a default item on one device SHALL remove it on every other device.

#### Scenario: Two devices
- **GIVEN** a phone and a tablet each added the default content offline
- **WHEN** the user signs in on both and they sync
- **THEN** each default exercise is listed once on both devices

#### Scenario: Untouched defaults stay on the device
- **GIVEN** a signed-in fresh install where the user changed no default item
- **WHEN** sync runs
- **THEN** no default item is uploaded to the cloud

#### Scenario: Edit wins over untouched default
- **GIVEN** the user changed the default Chest Press's cooldown to 3:00 on the phone
- **WHEN** a freshly installed tablet adds the default content and both sync
- **THEN** both devices show a 3:00 cooldown for Chest Press

#### Scenario: Delete reaches an untouched copy
- **GIVEN** the user deleted the default Crunch on the phone and the tablet has the untouched default Crunch
- **WHEN** both sync
- **THEN** Crunch is gone on the tablet too

### Requirement: Untouched default content is not local data
When the sign-in flow checks whether the device has local data, default items the app added and the user never changed, hid or deleted SHALL NOT count. A default item the user changed, hid or deleted, and every item the user created or imported, SHALL count.

#### Scenario: Fresh install
- **GIVEN** a fresh install where the default content was added and the user changed nothing
- **WHEN** the user signs in to an account that has cloud data
- **THEN** the app treats the device as having no local data

#### Scenario: Edited default
- **GIVEN** the user changed the default Chest Press's cooldown
- **WHEN** the user signs in to an account that has cloud data
- **THEN** the app treats the device as having local data

#### Scenario: Imported item
- **GIVEN** a fresh install where the user imported one exercise from a file and changed no default item
- **WHEN** the user signs in to an account that has cloud data
- **THEN** the app treats the device as having local data

### Requirement: Default content comes back after a local-data wipe
After the device's local data is wiped (on sign-out with "wipe local data", or with "Use my cloud data" at sign-in), the app SHALL add the default content again in the background, offline as well, without the UI waiting. Default items the account has edited or deleted SHALL end up as the account has them once sync has run: a deleted default SHALL NOT come back.

#### Scenario: Wipe on sign-out
- **GIVEN** the user signs out and chooses to wipe local data, offline
- **WHEN** the wipe has finished and the user opens Plan > Exercises
- **THEN** the default exercises are listed

#### Scenario: Use my cloud data
- **GIVEN** the account has the default Chest Press with a 3:00 cooldown and the default Crunch deleted
- **WHEN** the user chooses "Use my cloud data" at sign-in and sync has run
- **THEN** Chest Press shows a 3:00 cooldown
- **AND** Crunch is not shown

# muscle-groups Specification

## Purpose

Keeps the list of muscle groups that exercises are tagged with, and the recovery period of each group, so that later planning, recovery checks, rest timers and the body map all agree on which muscles an exercise works and how long each one needs to recover.

## Requirements

### Requirement: Default muscle groups are fine-grained
On first launch the app SHALL offer a default list of muscle groups without network or sign-in. The list SHALL be fine-grained enough that muscles commonly trained separately are separate groups, such as biceps and triceps, and front, side and rear delts. Groups SHALL be independent: no group contains another (assumed). Each default group SHALL start with a 48-hour recovery period.

#### Scenario: Default list on first launch offline
- **GIVEN** the app is launched for the first time with no network and the user is signed out
- **WHEN** the user opens Manage muscle groups
- **THEN** the default muscle groups are listed, sorted by name
- **AND** Biceps and Triceps are separate entries
- **AND** Front delts, Side delts and Rear delts are separate entries

#### Scenario: Default recovery period
- **WHEN** any default muscle group is opened for the first time
- **THEN** its recovery period is 48 h

#### Scenario: Groups never contain each other
- **GIVEN** an exercise tagged only with Biceps
- **WHEN** the muscle groups the exercise works are asked for
- **THEN** the answer is Biceps only
- **BUT** Triceps or any other group is never included

### Requirement: Default muscle groups are added once and never duplicated
The default muscle groups SHALL be added once per user. Starting the app again, updating it or using a second device SHALL NOT add a second copy of a default group. A default group the user renamed, changed or deleted SHALL NOT be changed back or brought back by the app.

#### Scenario: Restart does not duplicate
- **GIVEN** the default muscle groups exist
- **WHEN** the app is restarted several times
- **THEN** each default muscle group exists exactly once

#### Scenario: Deleted default stays deleted
- **GIVEN** the user deleted the unused default group Neck
- **WHEN** the app is restarted or updated
- **THEN** Neck is not shown again

#### Scenario: User edit of a default is kept
- **GIVEN** the user renamed the default group Quads to "Quadriceps" and set its recovery to 72 h
- **WHEN** the app is restarted or updated
- **THEN** the group is still named "Quadriceps" with 72 h recovery

### Requirement: Muscle groups are managed from the Exercises tab
The Exercises tab's top-bar overflow SHALL offer "Manage muscle groups". It opens a screen listing all live, non-archived muscle groups sorted by name, each showing its name and recovery period, with a pinned primary action to add a muscle group. Tapping a group SHALL open its editor.

#### Scenario: Open the management screen
- **GIVEN** the Exercises tab is shown
- **WHEN** the user opens the overflow menu and chooses Manage muscle groups
- **THEN** the muscle group list is shown with each group's name and recovery period
- **AND** an "Add muscle group" action is pinned at the bottom

#### Scenario: Back returns to Exercises
- **GIVEN** Manage muscle groups was opened from the Exercises tab
- **WHEN** the user presses back
- **THEN** the Exercises tab is shown with its search text, filters and scroll position kept

#### Scenario: TalkBack on a muscle group row
- **GIVEN** TalkBack is on
- **WHEN** focus moves to the Biceps row
- **THEN** TalkBack announces the name and its recovery period, for example "Biceps, recovery 48 hours"

### Requirement: A muscle group can be opened directly
The app SHALL allow other screens to open the editor of one given muscle group directly (for later recovery pills and the body map). Back SHALL return to the screen that opened it. If the group no longer exists, the muscle group list SHALL be shown instead, with no error dialog.

#### Scenario: Open one group directly
- **GIVEN** a screen links to the muscle group Chest
- **WHEN** the link is followed
- **THEN** the editor for Chest is shown
- **AND** back returns to the linking screen

#### Scenario: Linked group was deleted
- **GIVEN** a link to a muscle group that has since been deleted
- **WHEN** the link is followed
- **THEN** the muscle group list is shown
- **BUT** no error dialog appears

### Requirement: User can add muscle groups
The user SHALL be able to add a muscle group with a name and a recovery period that starts at 48 h. The group SHALL be stored as soon as its name is valid, with no Save button. Leaving the editor before a valid name is entered SHALL store nothing.

#### Scenario: Add a group
- **GIVEN** Manage muscle groups is shown
- **WHEN** the user taps Add muscle group and types "Serratus"
- **THEN** a muscle group "Serratus" with a 48 h recovery period is stored
- **AND** it appears in the list and in muscle tag choices

#### Scenario: Leave without a name
- **GIVEN** the user tapped Add muscle group
- **WHEN** the user leaves the editor without typing a name
- **THEN** no muscle group is stored

#### Scenario: Add offline and signed out
- **GIVEN** the device is offline and the user is signed out
- **WHEN** the user adds the muscle group "Serratus"
- **THEN** it is stored and usable at once

### Requirement: Muscle group names are validated
A muscle group name SHALL be trimmed. It SHALL be 1 to 40 characters (assumed, counted as Unicode code points), SHALL NOT contain line breaks or other control characters, and SHALL be unique among the user's muscle groups ignoring case, including archived ones (assumed). An invalid name SHALL show an inline error and SHALL NOT be stored.

#### Scenario: Duplicate name
- **GIVEN** a muscle group "Biceps" exists
- **WHEN** the user names another group "biceps "
- **THEN** an inline error says the name is already used
- **BUT** the name is not stored

#### Scenario: Empty or too long name
- **WHEN** the user enters only spaces, or 41 characters
- **THEN** an inline error is shown and the name is not stored

#### Scenario: Control characters
- **WHEN** the user pastes a name containing a line break
- **THEN** an inline error is shown and the name is not stored

#### Scenario: Name of an archived group
- **GIVEN** an archived muscle group "Neck"
- **WHEN** the user names a new group "Neck"
- **THEN** an inline error says the name is used by an archived group

### Requirement: Recovery period is set with a duration picker
Each muscle group SHALL have a recovery period, chosen with a duration picker in whole hours from 0 h to 168 h (assumed range and step). 0 h means the group needs no recovery time. The period SHALL be shown in hours, and in days and hours from 24 h upwards (assumed). Changes SHALL be stored at once.

#### Scenario: Change recovery period
- **GIVEN** the editor for Chest shows 48 h
- **WHEN** the user picks 72 h
- **THEN** Chest's recovery period is stored as 72 h
- **AND** the list shows "3 d" for Chest

#### Scenario: Limits
- **WHEN** the user tries to pick a value below 0 h or above 168 h
- **THEN** the picker stops at 0 h and at 168 h

#### Scenario: Picker with TalkBack and large text
- **GIVEN** TalkBack is on and the font scale is 200%
- **WHEN** the user changes the recovery period
- **THEN** the current value is announced and readable, and it can be raised or lowered by one hour

### Requirement: Editing a muscle group shows its use
The muscle group editor SHALL show how many of the user's exercises are tagged with the group in any role, as "Used by N exercises". Archived exercises SHALL be counted, deleted ones SHALL NOT. The count SHALL update while the editor is open.

#### Scenario: Shared group
- **GIVEN** 5 exercises are tagged with Triceps, as Primary, Secondary or Tertiary
- **WHEN** the user opens the editor for Triceps
- **THEN** it shows "Used by 5 exercises"

#### Scenario: Unused group
- **GIVEN** no exercise is tagged with Serratus
- **WHEN** the user opens the editor for Serratus
- **THEN** it shows "Not used by any exercise"

#### Scenario: Deleted exercises are not counted
- **GIVEN** 2 exercises are tagged with Calves and one of them is deleted
- **WHEN** the editor for Calves is shown
- **THEN** it shows "Used by 1 exercise"

### Requirement: A muscle group in use can only be archived
A muscle group tagged on any non-deleted exercise SHALL offer only Archive, never Delete. An archived group SHALL disappear from the list and from new choices, but SHALL stay on the exercises that use it and keep counting for them. Archive SHALL take effect at once with an undo snackbar.

#### Scenario: Archive a used group
- **GIVEN** Neck is tagged on one exercise
- **WHEN** the user archives Neck
- **THEN** Neck disappears from the muscle group list and from muscle tag choices
- **AND** an undo snackbar is shown
- **BUT** the exercise still shows Neck as its tag

#### Scenario: Delete is not offered
- **GIVEN** Chest is tagged on an exercise
- **WHEN** the user opens Chest's actions
- **THEN** Archive is offered
- **BUT** Delete is not offered, and a hint says the group is in use

#### Scenario: Undo archive
- **GIVEN** the user just archived Neck
- **WHEN** the user taps Undo
- **THEN** Neck is shown in the list again as before

### Requirement: Archived muscle groups can be shown and restored
Manage muscle groups SHALL offer a "Show archived" option that lists archived groups marked as archived. An archived group SHALL be restorable, which returns it to the list and to choices.

#### Scenario: Restore an archived group
- **GIVEN** Neck is archived
- **WHEN** the user turns on Show archived and restores Neck
- **THEN** Neck is listed again and offered as a muscle tag

#### Scenario: Archived marker is not colour only
- **WHEN** archived groups are shown
- **THEN** each carries an archived icon and label, not only a different colour

### Requirement: An unused muscle group can be deleted
A muscle group not tagged on any non-deleted exercise SHALL offer Delete as well as Archive. Delete SHALL remove it at once from every list and choice, with an undo snackbar, and SHALL keep a deletion record so the deletion can sync.

#### Scenario: Delete an unused group
- **GIVEN** Serratus is not used by any exercise
- **WHEN** the user deletes Serratus
- **THEN** it disappears from the list and from muscle tag choices
- **AND** an undo snackbar is shown

#### Scenario: Undo delete
- **GIVEN** the user just deleted Serratus
- **WHEN** the user taps Undo
- **THEN** Serratus is back with its name and recovery period

#### Scenario: Delete offline and signed out
- **GIVEN** the device is offline and the user is signed out
- **WHEN** the user deletes an unused muscle group
- **THEN** it disappears at once
- **AND** its deletion is kept for a later upload

### Requirement: Muscle groups sync with the account
When the user is signed in, muscle groups, their names, recovery periods, archive state and deletions SHALL sync between the user's devices in the background. Edits to different fields of the same group on two devices SHALL both be kept. A deletion SHALL win over a concurrent edit. Signed out, muscle groups SHALL stay on the device only.

#### Scenario: Edit on one device appears on the other
- **GIVEN** the user is signed in on a phone and a tablet
- **WHEN** the user sets Chest's recovery to 72 h on the phone and both devices sync
- **THEN** the tablet shows Chest with 72 h recovery

#### Scenario: Different fields edited on two devices
- **GIVEN** both devices are offline
- **WHEN** the phone renames a custom group to "Serratus anterior" and the tablet sets its recovery to 24 h, and both sync later
- **THEN** both devices show "Serratus anterior" with 24 h recovery

#### Scenario: Delete wins
- **GIVEN** both devices are offline
- **WHEN** the phone deletes an unused custom group and the tablet renames it, and both sync later
- **THEN** the group is deleted on both devices

#### Scenario: Default groups are not duplicated across devices
- **GIVEN** the user used Denz signed out on two devices, each with the default muscle groups
- **WHEN** the user signs in on both and they sync
- **THEN** each default muscle group exists exactly once on both devices

#### Scenario: Tag on a group deleted elsewhere
- **GIVEN** the phone deleted an unused custom group while the tablet, offline, tagged an exercise with it
- **WHEN** both devices sync
- **THEN** the group is deleted on both devices
- **AND** the exercise no longer shows that tag and it no longer counts for the exercise (assumed)

#### Scenario: Signed out stays local
- **GIVEN** the user is signed out
- **WHEN** the user adds, edits and deletes muscle groups
- **THEN** all changes stay on the device and are kept for upload after a later sign-in

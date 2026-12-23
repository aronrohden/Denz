# Spec Delta

## MODIFIED Requirements

### Requirement: A local user is created silently on first launch
On the first launch after install (or after app data is cleared), the app SHALL create exactly one local user on the device without any prompt, wizard, sign-in or network. Home SHALL be shown and usable without waiting for the local user to be created. The local user SHALL own all user data on the device. When the user chooses to remove or replace all of it, a new local user SHALL silently take its place, and no new user data SHALL be stored before the old data is gone.

#### Scenario: First launch
- **GIVEN** the app has just been installed
- **WHEN** the user launches it
- **THEN** Home is shown with no prompt, wizard or sign-in step in between
- **AND** a local user exists on the device

#### Scenario: First launch offline and signed out
- **GIVEN** the app has just been installed
- **AND** the device is in airplane mode
- **WHEN** the user launches the app
- **THEN** Home is shown just as on a launch with network
- **AND** a local user exists on the device

#### Scenario: Later launches keep the same user
- **GIVEN** a local user was created on an earlier launch
- **WHEN** the app is closed, its process is killed, and it is launched again
- **THEN** the same local user is used
- **AND** no second local user exists

#### Scenario: Many screens ask for the user at once on first launch
- **GIVEN** the app has just been installed
- **WHEN** Home, Profile and Settings all read the local user during the first seconds after launch
- **THEN** exactly one local user exists
- **AND** every screen shows the same user

#### Scenario: Profile opened before the user is stored
- **GIVEN** the app has just been installed and the local user is still being created
- **WHEN** the user opens Profile
- **THEN** Profile is shown at once with the no-name state
- **BUT** no loading spinner blocks the screen

#### Scenario: App update keeps the user and preferences
- **GIVEN** a local user with the display name "Aron" and units lb and mi exists
- **WHEN** the app is updated to a newer version
- **THEN** the same local user with the display name "Aron" is used after the update
- **AND** the user's units remain lb and mi

#### Scenario: Fresh local user after removing all data
- **GIVEN** the user signed out and chose to remove the data from this device
- **WHEN** the removal is done
- **THEN** exactly one local user exists, with a new id, no display name and the default units
- **AND** no prompt or wizard was shown

#### Scenario: New data waits for a delayed removal
- **GIVEN** the user chose to remove all data and the device refuses the removal for now
- **WHEN** the user sets a display name and the removal succeeds later while the app is still open
- **THEN** the name is stored only after the removal, for the new local user
- **AND** it is not erased by a later launch

### Requirement: Deleted records become hidden tombstones
Deleting a user-owned record SHALL mark it deleted with the deletion instant and keep its id (a tombstone) instead of erasing it, so that the deletion can later sync. Clearing the device at sign-in or sign-out SHALL erase tombstones too. A deleted record SHALL never appear in any list, count, choice or summary shown to the user. Undoing a deletion within the undo window SHALL restore the record with its field values, id and per-field change times unchanged, while advancing its updated time.

#### Scenario: Deleted record disappears everywhere
- **GIVEN** two records of the same type exist and one of them is deleted
- **WHEN** any screen lists, counts or offers records of that type
- **THEN** only the other record is shown or counted

#### Scenario: Tombstone is kept
- **GIVEN** the app clock reads 2026-12-15T10:00:00Z
- **WHEN** a record is deleted
- **THEN** a tombstone with the record's id and the deletion time 2026-12-15T10:00:00Z is kept on the device
- **AND** the record's updated time is 2026-12-15T10:00:00Z

#### Scenario: Undo a deletion
- **GIVEN** a record was just deleted and the undo snackbar is shown
- **WHEN** the user taps Undo
- **THEN** the record is shown again with all its values and its id
- **AND** its per-field change times are unchanged
- **AND** its updated time is later than its deletion time

#### Scenario: Deleting offline and signed out
- **GIVEN** the device is offline and the user is signed out
- **WHEN** a record is deleted
- **THEN** it disappears at once and its tombstone is kept for a later upload

#### Scenario: Removing all data leaves no tombstones
- **GIVEN** the device holds records and tombstones
- **WHEN** the user chooses to remove the data from this device at sign-out
- **THEN** none of those records or tombstones is left on the device
- **AND** nothing marks them as deleted for a later upload

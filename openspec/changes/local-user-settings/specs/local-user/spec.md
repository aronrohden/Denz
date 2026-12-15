# Spec Delta

## Purpose

Gives every installation a local user that owns all user data from the first launch, with an optional display name and a gentle welcome prompt, and defines the sync-ready rules (device ids, change times per field, deletion tombstones, change tracking) that every kind of user-owned data follows.

## ADDED Requirements

### Requirement: A local user is created silently on first launch
On the first launch after install (or after app data is cleared), the app SHALL create exactly one local user on the device without any prompt, wizard, sign-in or network. Home SHALL be shown and usable without waiting for the local user to be created. The local user SHALL own all user data until sign-in exists.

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

#### Scenario: App update keeps the user
- **GIVEN** a local user with the display name "Aron" exists
- **WHEN** the app is updated to a newer version
- **THEN** the same local user with the display name "Aron" is used after the update

### Requirement: Display name is optional and validated
The local user SHALL have an optional display name. A name SHALL be stored with surrounding whitespace trimmed, SHALL be at most 40 characters (assumed limit), and SHALL NOT contain line breaks or other control characters. An empty or whitespace-only name SHALL mean "no name". Invalid input SHALL be refused inline with a message from string resources and SHALL NOT replace the stored name.

#### Scenario: Set a name
- **GIVEN** the local user has no display name
- **WHEN** the user enters "Aron"
- **THEN** the display name "Aron" is stored

#### Scenario: Whitespace is trimmed
- **WHEN** the user enters "  Aron  "
- **THEN** the display name "Aron" is stored

#### Scenario: Clear the name
- **GIVEN** the display name is "Aron"
- **WHEN** the user deletes all text or enters only spaces
- **THEN** the local user has no display name

#### Scenario: Too long
- **GIVEN** the display name is "Aron"
- **WHEN** the user tries to enter a 41st character
- **THEN** the extra character is not accepted
- **AND** a message says the name can have at most 40 characters

#### Scenario: Line break or control character
- **WHEN** the user pastes a text that contains a line break or a control character
- **THEN** the input is refused with an inline message
- **AND** the stored name stays unchanged

#### Scenario: Name with non-Latin letters and emoji
- **WHEN** the user enters "Søren 💪"
- **THEN** the display name "Søren 💪" is stored and shown unchanged

### Requirement: Home welcome card invites setting name and units
While the welcome card has not been handled on this device and the local user has no display name, Home SHALL show a welcome card, "Set your name and units", with Set and Later, in Home's card region. It SHALL be Home's first item until `home-current` defines Home's card order, which then owns its exact position. The card SHALL NOT block or cover other Home content and SHALL have TalkBack labels.

#### Scenario: Card shown to a new user
- **GIVEN** the app was just installed
- **WHEN** Home is shown
- **THEN** the welcome card is shown in Home's content with Set and Later
- **AND** the rest of Home stays visible and usable

#### Scenario: Later dismisses the card for good
- **GIVEN** the welcome card is shown
- **WHEN** the user taps Later
- **THEN** the card disappears
- **AND** it is not shown again on this device, also after restarting the app

#### Scenario: Set opens the welcome sheet
- **GIVEN** the welcome card is shown
- **WHEN** the user taps Set
- **THEN** a sheet opens with the display name field, the weight unit choice and the distance unit choice, showing the current values

#### Scenario: Changes in the welcome sheet are saved as they are made
- **GIVEN** the welcome sheet is open
- **WHEN** the user enters "Aron", chooses lb and closes the sheet
- **THEN** the display name is "Aron" and the weight unit is lb, with no Save button involved
- **AND** the welcome card is no longer shown on this device

#### Scenario: Sheet closed without changes
- **GIVEN** the welcome sheet is open
- **WHEN** the user closes it without changing anything
- **THEN** nothing changes
- **AND** the welcome card is no longer shown on this device

#### Scenario: Name already set elsewhere
- **GIVEN** the welcome card was never handled on this device
- **AND** the user already set a display name from Profile
- **WHEN** Home is shown
- **THEN** the welcome card is not shown

#### Scenario: Card offline
- **GIVEN** the device is in airplane mode
- **WHEN** the user uses Set or Later on the welcome card
- **THEN** both work exactly as with network

### Requirement: User-owned records get device-generated ids
Every user-owned record SHALL get its id on the device at creation, without network or sign-in. Ids SHALL be unique (UUID form), SHALL never change and SHALL never be shown to the user. Ids of records the user creates SHALL be random and never reused after deletion. Default content and rows identified by a key MAY use deterministic ids, documented by the change that owns them.

#### Scenario: Record created offline
- **GIVEN** the device is offline and the user is signed out
- **WHEN** a user-owned record is created
- **THEN** it has a unique id at once

#### Scenario: Ids never collide across devices
- **GIVEN** two devices each create many records of the same type while offline
- **WHEN** all their ids are compared
- **THEN** no id appears twice

#### Scenario: Id is stable through edits and deletion
- **GIVEN** a user-owned record that the user created exists
- **WHEN** it is edited several times and then deleted
- **THEN** its id never changes
- **AND** a record created afterwards never gets that id

### Requirement: Records keep created and updated times
Every user-owned record SHALL keep the instant it was created and the instant of its latest change, both as exact UTC instants. The created time SHALL never change. The updated time SHALL equal the latest change time of any of its fields, including deletion.

#### Scenario: New record
- **GIVEN** the app clock reads 2026-12-15T08:00:00Z
- **WHEN** a user-owned record is created
- **THEN** its created and updated times are both 2026-12-15T08:00:00Z

#### Scenario: Edited record
- **GIVEN** a record created at 2026-12-15T08:00:00Z
- **AND** the app clock now reads 2026-12-15T09:30:00Z
- **WHEN** one of its fields is changed
- **THEN** its updated time is 2026-12-15T09:30:00Z
- **BUT** its created time stays 2026-12-15T08:00:00Z

### Requirement: Each field keeps its own change time
Every user-editable field of a user-owned record SHALL keep the instant it last changed, so that edits to different fields on two devices can later both be kept. Writing a value equal to the stored value SHALL NOT count as a change. On one device, a field's new change time SHALL always be later than its previous one, even if the clock moved backwards. Seeded default content MAY start with field change times at the epoch, documented by its owning change.

#### Scenario: Only the changed field gets a new time
- **GIVEN** a record whose weight unit and distance unit both changed at 08:00
- **AND** the app clock now reads 09:00
- **WHEN** only the weight unit is changed
- **THEN** the weight unit's change time is 09:00
- **BUT** the distance unit's change time stays 08:00

#### Scenario: Writing the same value is not a change
- **GIVEN** the weight unit is kg with change time 08:00
- **WHEN** kg is chosen again at 09:00
- **THEN** the weight unit's change time stays 08:00
- **AND** the record's updated time is unchanged

#### Scenario: Device clock moved backwards
- **GIVEN** the display name changed at 10:00:00.000
- **AND** the device clock was then set back to 09:00
- **WHEN** the display name is changed again
- **THEN** its new change time is later than 10:00:00.000

#### Scenario: New record fields
- **WHEN** a record is created at 08:00
- **THEN** every field's change time is 08:00

### Requirement: Deleted records become hidden tombstones
Deleting a user-owned record SHALL mark it deleted with the deletion instant and keep its id (a tombstone) instead of erasing it, so that the deletion can later sync. A deleted record SHALL never appear in any list, count, choice or summary shown to the user. Undoing a deletion within the undo window SHALL restore the record unchanged.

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

#### Scenario: Deleting offline and signed out
- **GIVEN** the device is offline and the user is signed out
- **WHEN** a record is deleted
- **THEN** it disappears at once and its tombstone is kept for a later upload

### Requirement: Local changes are tracked for later upload
Every create, effective field change and deletion of a user-owned record SHALL mark that record as changed since its last upload. Writes that change nothing SHALL NOT mark it. While no sync exists, and while signed out, marked records SHALL stay marked, so that all local data can be uploaded after a later sign-in.

#### Scenario: Created record is pending
- **WHEN** a user-owned record is created
- **THEN** it is marked as changed since its last upload

#### Scenario: Signed-out changes stay pending
- **GIVEN** the user is signed out
- **WHEN** the user changes the display name and both units over several days with app restarts in between
- **THEN** the local user and the user preferences are still marked as changed since their last upload

#### Scenario: No-op write leaves no mark
- **GIVEN** a record is not marked as changed
- **WHEN** a value equal to the stored value is written
- **THEN** the record is still not marked

### Requirement: All stored times come from one replaceable app clock
Every time the app stores (created, updated, field change and deletion times) SHALL come from one app clock that tests can replace with a fixed or stepped clock. Stored times SHALL be exact UTC instants with at least millisecond precision.

#### Scenario: Fixed clock in tests
- **GIVEN** the app clock is replaced by a clock fixed at 2026-01-01T00:00:00Z
- **WHEN** a record is created and then changed
- **THEN** every stored time is derived from that clock and never from the real time

#### Scenario: Time zone change does not alter stored times
- **GIVEN** a record created at 2026-12-15T08:00:00Z while the device was in Europe/Copenhagen
- **WHEN** the device time zone changes to America/New_York
- **THEN** the record's stored created time is still 2026-12-15T08:00:00Z

### Requirement: User data survives restarts and process death
The local user, its display name and its preferences SHALL be stored on the device as soon as they change and SHALL survive app restarts, process death, device restarts and app updates. A change SHALL appear on screen immediately, before storage completes, and SHALL NOT wait on network.

#### Scenario: Process death right after a change
- **GIVEN** the user changed the display name to "Aron"
- **WHEN** the system kills the app process within a second and the user returns to the app
- **THEN** the display name is "Aron"

#### Scenario: Change shows immediately
- **WHEN** the user changes a setting or the display name
- **THEN** the new value is shown in the same frame the change is made
- **BUT** no spinner or blocking indicator is shown

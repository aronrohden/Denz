# data-sync Specification

## Purpose

Keeps a signed-in Denz user's facts the same on all of their devices and in their cloud account, in the background and without ever blocking the app, while signed-out use stays fully local. It defines how concurrent changes merge, how deletions travel, how sync reports its status, and how every synced data type takes part.

## Requirements

### Requirement: Signed-in data syncs in the background
While the user is signed in, changes to synced data SHALL be sent to the user's cloud account and changes from the account SHALL be brought to the device, without any user action. Synced data in this version SHALL be the profile (display name) and the user preferences (weight unit, distance unit). Device preferences (theme, welcome card state and later device preferences) SHALL never sync.

#### Scenario: Name reaches the other device
- **GIVEN** the user is signed in with the same account on the phone and the tablet, both online
- **WHEN** the user changes the display name to "Aron R" on the phone
- **THEN** the tablet shows "Aron R" after its next sync, without the user doing anything on either device

#### Scenario: Unit reaches the other device
- **GIVEN** the user is signed in on two online devices
- **WHEN** the user sets the weight unit to lb on the tablet
- **THEN** the phone shows weights in lb after its next sync

#### Scenario: Theme stays on its device
- **GIVEN** the user is signed in on two devices
- **WHEN** the user sets the theme to Dark on the phone and both devices sync
- **THEN** the tablet keeps its own theme setting

### Requirement: Signed-out use stays local
While signed out, the app SHALL make no data sync calls, and all data SHALL stay on the device only. Changes made while signed out SHALL be kept and SHALL sync when the user later signs in with an account that uses this device's data.

#### Scenario: Signed out
- **GIVEN** the user is signed out
- **WHEN** the user changes the name and the units
- **THEN** the changes are saved on the device
- **AND** no data is sent to the cloud

#### Scenario: Changes made while signed out sync after signing back in
- **GIVEN** the user signed out of account A, kept the data, and changed the name while signed out
- **WHEN** the user signs in with account A again
- **THEN** the changed name is synced to account A

### Requirement: Offline changes sync when the network returns
While signed in and offline, changes SHALL be saved on the device at once and SHALL wait there. When the network returns, the waiting changes SHALL sync without user action, in the order-independent way the merge rules define.

#### Scenario: Edit in airplane mode
- **GIVEN** the user is signed in and the phone is in airplane mode
- **WHEN** the user changes the distance unit to mi
- **THEN** the app shows mi at once
- **AND** Profile shows that 1 change is waiting

#### Scenario: Network returns
- **GIVEN** a change is waiting because the phone was offline
- **WHEN** the phone goes back online
- **THEN** the change syncs without user action
- **AND** Profile shows that the data is synced

#### Scenario: Create, edit and delete offline
- **GIVEN** the user is signed in and offline
- **WHEN** the user creates, edits and deletes synced items before going back online
- **THEN** after reconnecting, the other devices show the final state only

### Requirement: Sync never blocks the app
Sync SHALL never block, delay or freeze the UI. Saving a change SHALL never wait for the network or for sync. Screens SHALL keep responding while a sync of any size runs.

#### Scenario: Editing during a large first upload
- **GIVEN** the first upload after sign-in is running with many changes
- **WHEN** the user edits the display name and moves between Home, Plan and Profile
- **THEN** every screen responds at once and the edit is saved at once

#### Scenario: Slow or unreachable cloud
- **GIVEN** the user is signed in and the cloud does not respond
- **WHEN** the user makes changes
- **THEN** the changes are saved at once and no screen waits

### Requirement: Edits to different fields on two devices are both kept
When two devices change different fields of the same item before syncing, the result on every device SHALL contain both changes.

#### Scenario: Name on the phone, unit on the tablet
- **GIVEN** both devices are offline and in sync
- **WHEN** the phone changes the display name to "Aron" and the tablet changes the weight unit to lb
- **AND** both devices go online and sync, in either order
- **THEN** both devices show the name "Aron" and weights in lb

### Requirement: The later edit of the same field wins
When two devices change the same field before syncing, every device SHALL end with the value of the later change. An edit that a device makes after it has received another device's change to that field SHALL always win over that change, even if the device's clock is behind (assumed approach: change times move forward past any time already seen for the field).

#### Scenario: Later edit wins
- **GIVEN** both devices are offline
- **WHEN** the phone sets the weight unit to lb at 10:00 and the tablet sets it to kg at 10:05
- **AND** both sync, in either order
- **THEN** both devices show kg

#### Scenario: Edit after seeing the other device wins despite a slow clock
- **GIVEN** the tablet's clock is 10 minutes behind
- **AND** the tablet has synced the phone's change of the name to "Aron"
- **WHEN** the user then changes the name to "Aron R" on the tablet and both sync
- **THEN** both devices show "Aron R"

#### Scenario: Exactly the same change time
- **GIVEN** two devices changed the same field with exactly the same change time
- **WHEN** both sync
- **THEN** both devices end with the same value

### Requirement: A device clock far in the future cannot win forever
The cloud SHALL NOT accept change times that are later than its own time by more than a small tolerance (assumed: 60 seconds). Such changes SHALL be kept, but they SHALL count as made at the cloud's current time, so later edits on other devices can still win.

#### Scenario: Clock a year ahead
- **GIVEN** the phone's clock is set one year ahead
- **WHEN** the phone sets the weight unit to lb and syncs
- **AND** a minute later the tablet sets it to kg and syncs
- **THEN** both devices show kg after syncing

### Requirement: A delete wins over a concurrent edit
When one device deletes an item and another device edits the same item before seeing the delete, the item SHALL end deleted on every device. A deletion SHALL reach every device of the account.

#### Scenario: Delete on one device, edit on the other
- **GIVEN** both devices are offline and show the same item
- **WHEN** the phone deletes the item and the tablet edits it
- **AND** both sync, in either order
- **THEN** the item is gone on both devices

#### Scenario: Deletion reaches a device that was offline for a long time
- **GIVEN** the tablet was offline for weeks
- **WHEN** an item was deleted on the phone in the meantime and the tablet syncs
- **THEN** the item is gone on the tablet

### Requirement: Undo of a delete stays private, and an uploaded deletion is final
A delete SHALL NOT be sent to the cloud before its undo window has ended (assumed: the undo snackbar's window, about 10 seconds, including any extension the device's accessibility timeout gives it). Undo within the window SHALL restore the item as if it was never deleted, and no other device SHALL ever see the deletion. A deletion that has reached the cloud SHALL be final: no device SHALL bring the item back.

#### Scenario: Undo right after delete
- **GIVEN** the user is signed in and online
- **WHEN** the user deletes an item and taps Undo within the undo window
- **THEN** the item stays on this device and on every other device

#### Scenario: Undo within a longer accessibility timeout
- **GIVEN** the device's accessibility timeout keeps the undo snackbar longer than 10 seconds
- **WHEN** the user deletes an item and taps Undo after 15 seconds while the snackbar is still shown
- **THEN** the item stays on this device and on every other device

#### Scenario: Deletion after the window
- **GIVEN** the user deleted an item and did not undo it
- **WHEN** the undo window ends and the device syncs
- **THEN** the item is gone on every device

#### Scenario: Restored copy from an old device
- **GIVEN** a deletion has reached the cloud
- **WHEN** a device that still has an unsynced edit of that item syncs
- **THEN** the item stays deleted on all devices

### Requirement: Deleted content is removed from the cloud
When a deletion reaches the cloud, the item's content SHALL be removed from the cloud. Only a marker that the item was deleted, with its identity and deletion time, SHALL remain, so other devices learn of the deletion (assumed: markers are kept and not purged in this version).

#### Scenario: Deleted name is not kept
- **GIVEN** a synced item with user-entered text
- **WHEN** the item is deleted and the deletion reaches the cloud
- **THEN** the cloud no longer holds the item's text
- **BUT** it still records that the item was deleted

### Requirement: Retries never duplicate or double-apply changes
Sending the same change more than once, for example after a timeout, a lost response or the app being killed mid-sync, SHALL have the same result as sending it once. Items SHALL be identified by identities created on the device, so a retried new item is never created twice.

Only a change from a device whose clock is ahead by more than the tolerance MAY, when resent, replace another device's later change (accepted exception).

#### Scenario: Response lost
- **GIVEN** the cloud stored a batch of changes but the response never reached the device
- **WHEN** the device sends the same batch again
- **THEN** the cloud's data is the same as after the first send
- **AND** the device marks the changes as synced

#### Scenario: Response lost while the device's clock is far ahead
- **GIVEN** the phone's clock is ahead of the cloud's time by more than the tolerance
- **AND** the cloud stored the phone's change of a field but the response never reached the phone
- **AND** the tablet then changed the same field and synced
- **WHEN** the phone sends its change again and both devices sync
- **THEN** both devices show the same value, which may be the phone's

#### Scenario: App killed mid-sync
- **GIVEN** a sync is running
- **WHEN** the app process is killed and sync runs again later
- **THEN** no change is lost and no item appears twice

### Requirement: Partial sync failures keep what succeeded
When only part of the changes sync, the changes the cloud accepted SHALL stay synced and the rest SHALL be retried automatically. A change the cloud refuses as invalid SHALL stay on the device unchanged, SHALL be reported as a sync error, and SHALL be retried after the app or the cloud is updated or the item changes again. It SHALL NOT block other changes.

#### Scenario: Connection drops halfway
- **GIVEN** a sync of many changes is running
- **WHEN** the connection drops after some changes were accepted
- **THEN** the accepted changes stay synced
- **AND** the remaining changes are sent on a later attempt

#### Scenario: One change refused
- **GIVEN** a batch contains one change the cloud refuses as invalid
- **WHEN** the batch is sent
- **THEN** all other changes in the batch are synced
- **AND** the refused change stays on the device and Profile shows a sync error

#### Scenario: Temporary cloud failure
- **GIVEN** the cloud is temporarily unavailable
- **WHEN** sync runs
- **THEN** it retries later with growing delays
- **AND** the waiting changes stay on the device

### Requirement: First sign-in without cloud data uploads local data
When the user signs in and the device's local data is kept for the account, all of the device's synced data SHALL be uploaded to the account in the background, including data created while signed out.

#### Scenario: Upload after first sign-in
- **GIVEN** the device has the display name "Aron" and the unit lb
- **AND** the account has no cloud data
- **WHEN** sign-in completes
- **THEN** the name and unit are uploaded to the account in the background
- **AND** a second device that then signs in with the account gets them

### Requirement: Choosing cloud data downloads it
When sign-in uses the account's cloud data (the device had no local data, or the user chose "Use my cloud data"), the account's synced data SHALL be downloaded in the background. Until it arrives, the app SHALL stay usable with default values. Untouched automatic defaults on the device SHALL never override downloaded values. While the removal of local data is unfinished, sync SHALL send and fetch nothing.

#### Scenario: New device gets the account's data
- **GIVEN** the account's cloud data has the name "Aron" and the unit lb
- **AND** the tablet has no local data
- **WHEN** the user signs in on the tablet
- **THEN** the tablet shows "Aron" and lb after the download
- **AND** the app stays usable while the download runs

#### Scenario: Use my cloud data
- **GIVEN** the device had local data and the user chose "Use my cloud data (local data will be lost)"
- **WHEN** sign-in completes
- **THEN** the device shows the account's cloud data after the download
- **BUT** none of the removed local data reaches the account

#### Scenario: Removal of local data is delayed
- **GIVEN** the user chose "Use my cloud data (local data will be lost)" and the device has not finished removing the local data
- **WHEN** a sync is due, also after the app was closed and started again
- **THEN** nothing is sent to or fetched from the account
- **AND** after the removal has finished, the account's cloud data is downloaded without user action
- **BUT** none of the removed local data reaches the account

### Requirement: The cloud reports whether the account has data
The "who am I" answer SHALL report that the account has cloud data when it holds at least one item that a user created or changed and that is not deleted. Untouched automatic defaults SHALL never be uploaded and SHALL NOT count. An account with only deletion markers SHALL count as having no cloud data (assumed).

#### Scenario: Account with a synced name
- **GIVEN** a device uploaded the display name "Aron" to the account
- **WHEN** another device asks "who am I"
- **THEN** the answer says that cloud data exists

#### Scenario: Account that only signed in
- **GIVEN** a device signed in with an untouched fresh install and synced
- **WHEN** another device asks "who am I"
- **THEN** the answer says that no cloud data exists

### Requirement: A second device's profile and preferences merge per field
When two devices link their own local users to the same account, the account SHALL keep one profile and one set of user preferences. Each field SHALL merge by the later change, and a field left at its automatic default on a device SHALL never override a value chosen on another device.

#### Scenario: Two local users join one account
- **GIVEN** the phone set the name "Aron" and left the units untouched
- **AND** the tablet set the weight unit to lb and left the name empty
- **AND** both signed in to the same account before either had synced
- **WHEN** both devices sync
- **THEN** both show one profile with the name "Aron" and weights in lb

#### Scenario: Region default does not override a choice
- **GIVEN** the phone chose km explicitly and synced
- **AND** the tablet's region gave it the default mi, untouched
- **WHEN** the tablet links its local user to the account and syncs
- **THEN** both devices show km

### Requirement: Shared items keep one identity across devices
Items that every device creates with the same identity, such as default content, SHALL never be duplicated by sync. Such an item that the user never changed SHALL NOT be uploaded. A change or deletion of such an item SHALL sync like any other change, and a deleted one SHALL stay deleted on every device.

#### Scenario: Two devices with the same default item
- **GIVEN** the phone and the tablet both have the same untouched default item
- **WHEN** both sign in to the same account and sync
- **THEN** each device shows the item once

#### Scenario: Default item deleted on one device
- **GIVEN** the user deleted a default item on the phone and it synced
- **WHEN** the tablet, which still has the untouched item, syncs
- **THEN** the item is gone on the tablet

### Requirement: Data used with a new account is uploaded in full
When the device's local data was synced with one account and the user then uses it with a different account, all of the device's synced data SHALL be uploaded to the new account, and the new account's data SHALL be downloaded. Nothing SHALL be uploaded to the previous account after it was signed out.

#### Scenario: Shared device switches account
- **GIVEN** the device's data was synced with account A and the user signed out keeping the data
- **WHEN** the user signs in with account B, chooses "Use it with this account" and sync runs
- **THEN** account B holds all of the device's synced data
- **AND** account A receives no further changes

### Requirement: Sync runs at the right moments
While signed in, sync SHALL run shortly after the user changes synced data (assumed: within 5 seconds after the last of a burst of changes), when the app starts, right after sign-in, when the network returns with changes waiting, and periodically in the background (assumed: about every 6 hours, only when online and the battery is not low). Only one sync SHALL run at a time. Sign-out SHALL stop sync.

#### Scenario: Burst of edits
- **GIVEN** the user is signed in and online
- **WHEN** the user changes three settings within a few seconds
- **THEN** one sync runs shortly after the last change

#### Scenario: After sign-in
- **WHEN** sign-in completes
- **THEN** a sync starts at once

#### Scenario: App not opened for a day
- **GIVEN** the user is signed in and does not open the app
- **WHEN** another device makes changes
- **THEN** this device picks them up in a background sync while online

#### Scenario: Sign-out stops sync
- **GIVEN** a sync is scheduled or running
- **WHEN** the user signs out
- **THEN** no further sync runs until the user signs in again

### Requirement: Profile header shows the sync status
While signed in, the Profile header SHALL show one sync status line with an icon and text, updated while Profile is shown (assumed wordings): "Synced just now" or "Synced N min ago" (also hours and days), "Syncing, N changes left", "Offline, N changes waiting" ("Offline, synced N min ago" with none waiting), "Not synced yet", or "Sync error". While signed out, no sync status SHALL be shown.

#### Scenario: Recently synced
- **GIVEN** the last sync finished 5 minutes ago and nothing is waiting
- **WHEN** Profile is shown
- **THEN** the header shows "Synced 5 min ago"

#### Scenario: Offline with waiting changes
- **GIVEN** the device is offline with 3 unsynced changes
- **WHEN** Profile is shown
- **THEN** the header shows "Offline, 3 changes waiting"

#### Scenario: Large upload in progress
- **GIVEN** the first upload after sign-in is running with 120 changes left
- **WHEN** Profile is shown
- **THEN** the header shows "Syncing, 120 changes left" and keeps the screen usable

#### Scenario: Signed out
- **GIVEN** the user is signed out
- **WHEN** Profile is shown
- **THEN** no sync status is shown

#### Scenario: TalkBack and large text
- **GIVEN** TalkBack is on and the font scale is 200%
- **WHEN** focus moves to the sync status
- **THEN** TalkBack announces the full status text
- **AND** the text is fully readable without clipping

### Requirement: Sync errors explain themselves on tap
The "Sync error" status SHALL be shown when sync needs the user or cannot recover by itself: the session needs signing in again, the cloud refused one or more changes, or the last 3 attempts failed while online (assumed). Tapping it SHALL show a short reason and the action that fixes it. Temporary failures that are still being retried SHALL NOT show an error.

#### Scenario: Session ended
- **GIVEN** the account's session needs signing in again
- **WHEN** the user taps "Sync error"
- **THEN** a short explanation and a Sign in again action are shown

#### Scenario: Refused changes
- **GIVEN** the cloud refused 2 changes
- **WHEN** the user taps "Sync error"
- **THEN** the explanation says that 2 changes could not be saved to the cloud and offers Try again

#### Scenario: Try again succeeds
- **GIVEN** the error explanation offers Try again after repeated failures
- **WHEN** the user taps Try again and the cloud is reachable
- **THEN** sync runs at once and the status changes to "Synced just now"

#### Scenario: Single temporary failure
- **GIVEN** one sync attempt timed out and a retry is scheduled
- **WHEN** Profile is shown
- **THEN** no sync error is shown

### Requirement: Profile navigation item shows a dot when sync needs attention
While signed in, the Profile navigation item SHALL show a small dot only when sync has an error or the last successful sync is more than 24 hours old (or no sync has succeeded within 24 hours of signing in). The dot SHALL have a TalkBack description. It SHALL NOT be shown while signed out or while everything is synced.

#### Scenario: Error
- **GIVEN** the user is signed in and sync has an error
- **WHEN** any top-level destination is shown
- **THEN** the Profile navigation item shows the dot
- **AND** TalkBack announces that sync needs attention

#### Scenario: Not synced for more than a day
- **GIVEN** the user is signed in and the last successful sync was 25 hours ago
- **WHEN** the navigation is shown
- **THEN** the Profile navigation item shows the dot

#### Scenario: Normal state
- **GIVEN** the user is signed in and the last sync was 2 hours ago without error
- **WHEN** the navigation is shown
- **THEN** no dot is shown

#### Scenario: Signed out
- **GIVEN** the user is signed out
- **WHEN** the navigation is shown
- **THEN** no dot is shown

### Requirement: Each account sees only its own data
The cloud SHALL store and return synced data only for the account identified by the validated sign-in token. It SHALL ignore any account identifier sent in the request. Requests without a valid token SHALL be refused without touching any data.

#### Scenario: Two accounts
- **GIVEN** accounts A and B both have synced data
- **WHEN** a device signed in as A syncs
- **THEN** it receives only A's data
- **AND** none of its changes reach B's data

#### Scenario: Request names another account
- **GIVEN** a valid token for account A
- **WHEN** a request sends changes that name account B anywhere in the request
- **THEN** the changes are stored for A only, or refused

#### Scenario: No token
- **WHEN** a request to send or fetch changes has no valid token
- **THEN** it is refused with 401 and no data is read or written

### Requirement: The cloud accepts only valid synced data
The cloud SHALL accept only registered data types and their known fields, with values of the declared kind and within the declared limits (text length, number range, item size, batch size, request size). It SHALL refuse anything else without storing it. A refused item SHALL NOT affect other items in the same request.

#### Scenario: Unknown data type
- **WHEN** a request sends an item of a data type the cloud does not know
- **THEN** that item is refused and the other items are stored

#### Scenario: Text too long
- **WHEN** a request sends a display name longer than its limit
- **THEN** that item is refused

#### Scenario: Oversized request
- **WHEN** a request is larger than the allowed request size or holds more items than allowed
- **THEN** the whole request is refused and nothing is stored

#### Scenario: Malformed request
- **WHEN** a request is not valid according to the API contract
- **THEN** it is refused with 400 and nothing is stored

### Requirement: Data from a newer app version is not erased by an older one
A device running an older app version SHALL NOT erase or overwrite synced fields or data types it does not know. After the device is updated, it SHALL receive the data it previously skipped.

#### Scenario: Older tablet edits an item
- **GIVEN** the phone runs a newer version that syncs an extra field of an item
- **WHEN** the tablet with the older version edits another field of that item and syncs
- **THEN** the extra field keeps the phone's value

#### Scenario: Older device is updated
- **GIVEN** a device skipped a data type it did not know
- **WHEN** the device is updated to a version that knows the type and syncs
- **THEN** it receives that type's existing data

### Requirement: Every synced data type is registered
Every stored fact type SHALL be registered for sync, with all its fields and the limits the cloud accepts, and SHALL be covered by sync tests. A data type or field that is stored but not registered SHALL fail the automated checks. Device-only bookkeeping that is never synced SHALL be explicitly listed as such.

#### Scenario: Unregistered type is caught
- **GIVEN** a later change adds a stored fact type without registering it for sync
- **WHEN** the automated checks run
- **THEN** they fail and name the unregistered type

#### Scenario: Unregistered field is caught
- **GIVEN** a later change adds a field to a registered type without registering the field
- **WHEN** the automated checks run
- **THEN** they fail and name the field

### Requirement: Performance criteria
Sync SHALL do no disk or network work on the main thread and SHALL add no work before the first frame. App startup SHALL stay within app-shell's targets while signed in. A local write SHALL never wait for sync longer than one sync batch (assumed: at most 100 ms on the reference device). A sync with no changes SHALL use at most one request (assumed). Background sync SHALL run only with a network connection.

#### Scenario: Startup while signed in with changes waiting
- **GIVEN** the user is signed in with unsynced changes
- **WHEN** the startup benchmark runs
- **THEN** the cold start stays within app-shell's startup targets

#### Scenario: No main-thread work during sync journeys
- **GIVEN** the debug build reports main-thread disk and network access
- **WHEN** the sync journeys run, including airplane mode and a large first upload
- **THEN** no main-thread disk or network access is reported

#### Scenario: Nothing to sync
- **GIVEN** the device and the cloud are in sync
- **WHEN** a sync runs
- **THEN** it sends at most one request and changes nothing

# Spec Delta

## Purpose

Lets a person keep a complete copy of all their Denz data in a file they control, and restore it on the same or another device, with no account and no network needed.

## ADDED Requirements

### Requirement: A backup contains all of the user's own data
A backup SHALL contain every item the user owns that the app stores: workout logs, programs and plans, schedule decisions, gyms, exercises, muscle groups, equipment and variations (default and custom, with hidden and archived states), body metric entries, goals, earned achievements, the user profile and the synced user preferences. Data types added by later versions SHALL be included without being listed one by one.

#### Scenario: Everything is in the backup
- **GIVEN** the user has logged workouts, programs, a gym, custom exercises, body metric entries, a goal and an earned achievement
- **WHEN** the user makes a backup
- **THEN** the backup file contains all of these items with all their stored values

#### Scenario: Hidden and archived items keep their state
- **GIVEN** the user has hidden a default exercise and archived a custom exercise
- **WHEN** the user makes a backup
- **THEN** both exercises are in the backup marked as hidden and archived

#### Scenario: Synced preferences are included
- **GIVEN** the user chose lb and mi as units
- **WHEN** the user makes a backup
- **THEN** the backup contains the lb and mi choices

#### Scenario: New data type is covered
- **GIVEN** an app version stores a kind of item that no earlier version stored
- **WHEN** the user makes a backup with that version
- **THEN** the backup contains those items

### Requirement: A backup leaves out device, account and calculated data
A backup SHALL NOT contain device-local preferences (assumed: theme, notification categories, keep screen on, haptics, tips shown), sign-in or account details, sync status, values the app calculates (PBs, statuses, calendar dates, volume, pace) or deleted items. It SHALL contain only the identity of default items the user deleted, with no other values for them (assumed).

#### Scenario: Device preferences stay out
- **GIVEN** the theme is Dark and the workout haptics are off on this device
- **WHEN** the user makes a backup
- **THEN** the backup contains neither the theme nor the haptics setting

#### Scenario: Account details stay out
- **GIVEN** the user is signed in
- **WHEN** the user makes a backup
- **THEN** the backup contains no email address, account identifier or sync status

#### Scenario: Deleted items stay out
- **GIVEN** the user deleted a custom exercise and a body metric entry
- **WHEN** the user makes a backup
- **THEN** neither item is in the backup

#### Scenario: Deleted default items are only remembered
- **GIVEN** the user deleted an unused default exercise
- **WHEN** the user makes a backup
- **THEN** the backup records that this default exercise was deleted
- **BUT** it contains none of the exercise's values

#### Scenario: Calculated values stay out
- **GIVEN** the user has personal records and a planned calendar
- **WHEN** the user makes a backup
- **THEN** the backup contains no PBs, statuses or calendar dates

### Requirement: The backup file is versioned and region-neutral
A backup SHALL be a single JSON file marked as a Denz backup with a format version, distinct from shareable Denz files. Numbers SHALL use a dot decimal separator without grouping, and dates and times SHALL use ISO-8601 in UTC, regardless of the device region. The file SHALL record when it was made and by which app version. The suggested file name SHALL include the backup date in ISO form (assumed).

#### Scenario: Same data on Danish and US devices
- **GIVEN** the same data on a da-DK device and on an en-US device
- **WHEN** each makes a backup
- **THEN** both files write 82.5 kg as 82.5 and dates in ISO-8601
- **AND** both files have the same content apart from the backup time and app version

#### Scenario: Backup identifies itself
- **WHEN** the user makes a backup
- **THEN** the file states that it is a Denz backup, its format version, its creation time and the app version

#### Scenario: Suggested name
- **GIVEN** today is 15 December 2026
- **WHEN** the save dialog opens
- **THEN** the suggested file name is "denz-backup-2026-12-15.json"

### Requirement: The user saves or shares the backup
Profile's Data section SHALL offer "Back up data". The backup screen SHALL let the user save the file through the system save dialog to a location the user picks, or send it through the share sheet. Denz SHALL NOT store the backup anywhere else beyond app-private temporary files, and SHALL NOT upload it.

#### Scenario: Save to a folder
- **WHEN** the user chooses Save and picks a folder in the system save dialog
- **THEN** the backup file is written to that folder
- **AND** the screen shows that the backup was saved

#### Scenario: Share
- **WHEN** the user chooses Share
- **THEN** the share sheet opens with the backup file attached

#### Scenario: Save dialog cancelled
- **WHEN** the user cancels the system save dialog
- **THEN** no backup is made and the backup screen is shown unchanged

### Requirement: Export warns that the file holds sensitive data
The backup screen SHALL state, before the user saves or shares, that the file contains health and training data, that it is not encrypted, and that the user is responsible for where it is stored. The warning SHALL be shown as text on the screen, not as a dialog, and SHALL be read by TalkBack before the actions.

#### Scenario: Warning shown
- **WHEN** the user opens the backup screen
- **THEN** the sensitive-data warning is visible above the Save and Share actions

#### Scenario: Warning with TalkBack
- **GIVEN** TalkBack is on
- **WHEN** the user moves through the backup screen
- **THEN** the warning is announced before the Save and Share actions

### Requirement: Backup and restore work offline and signed out
Making a backup and restoring one SHALL work without a network connection and without being signed in.

#### Scenario: Backup in airplane mode, signed out
- **GIVEN** the device is in airplane mode and the user is not signed in
- **WHEN** the user makes and saves a backup
- **THEN** the backup is saved with all data

#### Scenario: Restore in airplane mode, signed out
- **GIVEN** the device is in airplane mode and the user is not signed in
- **WHEN** the user restores a valid backup
- **THEN** the data on the device is replaced with the backup's data

#### Scenario: Restore offline while signed in
- **GIVEN** the user is signed in and the device is offline
- **WHEN** the user restores a valid backup
- **THEN** the data on the device is replaced with the backup's data
- **AND** the restored data syncs once the network returns

### Requirement: Export runs in the background with progress
Making a backup SHALL NOT block the app. The backup screen SHALL show non-blocking progress after a short delay and SHALL let the user cancel. Leaving the screen SHALL NOT stop the export (assumed). The user SHALL be able to use the rest of the app while the export runs.

#### Scenario: Large history
- **GIVEN** ten years of logged workouts
- **WHEN** the user makes a backup
- **THEN** the backup screen shows progress
- **AND** the user can scroll and navigate the app without delay while it runs

#### Scenario: Cancel
- **GIVEN** an export is in progress
- **WHEN** the user cancels it
- **THEN** the export stops and no backup file is left at the chosen location

#### Scenario: Leave the screen
- **GIVEN** an export is in progress
- **WHEN** the user navigates to Home
- **THEN** the export finishes
- **AND** opening the backup screen again shows the result

### Requirement: A failed export leaves no partial backup
A backup file SHALL only be handed to the user when it is complete and can be restored by this app version. If writing fails, is cancelled or the app is closed, the app SHALL remove what it wrote where possible and SHALL tell the user that no backup was made.

#### Scenario: Storage full
- **GIVEN** the chosen location runs out of space during the export
- **WHEN** the export fails
- **THEN** the app says that the backup could not be saved
- **AND** no partial backup file remains at the chosen location

#### Scenario: App closed during export
- **GIVEN** an export is in progress
- **WHEN** the app process is killed
- **THEN** no partial backup file remains at the chosen location after the next start
- **AND** the backup screen offers to make a new backup

#### Scenario: Data edited during export
- **GIVEN** an export is in progress
- **WHEN** the user logs a set at the same time
- **THEN** the backup contains the data as it was when the export started, consistently
- **AND** the logged set is kept on the device

### Requirement: Restore starts only from the user's choice in the app
Profile's Data section SHALL offer "Restore from backup", which opens the system file picker. Restore SHALL NOT start from opening a file in another app or sharing a file to Denz.

#### Scenario: Restore from Profile
- **WHEN** the user chooses "Restore from backup" and picks a backup file
- **THEN** the app checks the file and shows its preview

#### Scenario: Backup opened from another app
- **GIVEN** a backup file in a file manager
- **WHEN** the user opens it with Denz or shares it to Denz
- **THEN** the app says that this is a Denz backup that can be restored from Profile > Restore from backup
- **AND** nothing is imported or restored

#### Scenario: Picker cancelled
- **WHEN** the user cancels the file picker
- **THEN** nothing changes and Profile is shown

### Requirement: Untrusted backup files are refused safely
Every chosen file SHALL be fully checked before anything changes. A file that is not a Denz backup, is damaged, is larger than the backup limit, contains invalid values, or was made by a newer app version with data this version does not know SHALL be refused with a message naming the reason, without echoing file content, and SHALL change nothing.

#### Scenario: Not a backup
- **WHEN** the user picks a shareable Denz exercise file or any other JSON file
- **THEN** the app says that the file is not a Denz backup and nothing changes

#### Scenario: Damaged file
- **WHEN** the user picks a backup file that was cut off
- **THEN** the app says that the file is damaged and nothing changes

#### Scenario: Too large
- **WHEN** the user picks a file above the backup size limit
- **THEN** the app says that the file is too large and stops reading it
- **AND** nothing changes

#### Scenario: Invalid value
- **GIVEN** a backup file in which one body metric entry has a value outside the allowed range
- **WHEN** the user picks it
- **THEN** the app says that the file contains invalid data and nothing changes

#### Scenario: Newer app version
- **GIVEN** a backup made by a newer app version that stores a kind of item this version does not know
- **WHEN** the user picks it
- **THEN** the app asks the user to update Denz to restore this backup and nothing changes

#### Scenario: Older backup
- **GIVEN** a backup made by an older app version
- **WHEN** the user picks it
- **THEN** the preview is shown
- **AND** values the older version did not have take their defaults when restored

#### Scenario: Hostile file
- **GIVEN** a file with extremely deep nesting, a huge text value or duplicate entries
- **WHEN** the user picks it
- **THEN** the app refuses it without freezing or crashing and nothing changes

### Requirement: Restore shows a preview before anything changes
After the checks, the restore screen SHALL show when the backup was made, by which app version, how many items of the main kinds it contains (workouts, programs, custom exercises, gyms, body metric entries, goals) plus a count of other items, and that all current data on this device will be replaced. Nothing SHALL change until the user confirms.

#### Scenario: Preview contents
- **GIVEN** a backup from 1 March 2026 with 1,200 workouts and 3 programs
- **WHEN** the check finishes
- **THEN** the preview shows the backup date in the device's regional format, the app version, 1,200 workouts and 3 programs
- **AND** it states that all current data on this device will be replaced

#### Scenario: Leave the preview
- **GIVEN** the preview is shown
- **WHEN** the user goes back or closes it
- **THEN** nothing changes

#### Scenario: Preview survives rotation and process death
- **GIVEN** the preview is shown
- **WHEN** the device is rotated or the app process is recreated
- **THEN** the same preview is shown again without picking the file again

### Requirement: Restore needs an explicit acknowledgement
The Restore action SHALL stay disabled until the user checks an acknowledgement that restoring replaces all data on this device and cannot be undone. When signed in, the acknowledgement SHALL also state that the account's data on all devices is replaced. No confirmation dialog SHALL be shown and no undo SHALL be offered. The acknowledgement SHALL be kept when the device is rotated and cleared each time the preview opens.

#### Scenario: Not acknowledged
- **GIVEN** the preview is shown
- **WHEN** the acknowledgement is not checked
- **THEN** the Restore action is disabled and announced as disabled

#### Scenario: Acknowledged and restored
- **GIVEN** the user checked the acknowledgement
- **WHEN** the user taps Restore
- **THEN** the restore starts without any further dialog

#### Scenario: Signed in wording
- **GIVEN** the user is signed in
- **WHEN** the preview is shown
- **THEN** the acknowledgement states that the data in the account and on the user's other devices is also replaced

### Requirement: The user can back up current data before restoring
The preview SHALL offer "Back up current data first", which makes a backup of the current data through the same save flow and then returns to the same preview (assumed).

#### Scenario: Back up first
- **GIVEN** the preview is shown
- **WHEN** the user chooses "Back up current data first" and saves the file
- **THEN** a backup of the current data is saved
- **AND** the same preview is shown again with the acknowledgement unchecked

### Requirement: Restore replaces all local data
Restore SHALL make the device's data equal to the backup's data: items in the backup are restored with their backup values, and items the user owns that are not in the backup are deleted, except as stated in "Gym inventory, machine setting notes and achievements follow the restore" and "Default items follow the backup". Merging a backup with existing data SHALL NOT be offered (assumed).

#### Scenario: Replace
- **GIVEN** the device has workouts A and B and the backup contains workouts B and C
- **WHEN** the user restores the backup
- **THEN** the device has workouts B and C with the backup's values
- **AND** workout A is gone

#### Scenario: Restore onto a fresh install
- **GIVEN** a fresh install with no user data
- **WHEN** the user restores a backup
- **THEN** all the backup's items are on the device with their values, including the display name and synced preferences

#### Scenario: Device preferences kept
- **GIVEN** the theme on this device is Light
- **WHEN** the user restores a backup made on a device with theme Dark
- **THEN** the theme on this device stays Light

#### Scenario: Backup made during a workout
- **GIVEN** a backup made on this device while a workout was in progress, and no workout is in progress now
- **WHEN** the user restores it on this device
- **THEN** that workout is in progress on this device again and can be resumed or finished

#### Scenario: Workout from another device's backup
- **GIVEN** a backup made on another device while a workout was in progress there
- **WHEN** the user restores it on this device
- **THEN** the workout is shown as in progress on another device and offers Continue here

### Requirement: Restored items keep their identity
A restored item SHALL be the same item as in the backup, so links between restored items stay intact and the same item on the user's other devices is updated rather than duplicated. An item deleted on this device after the backup was made SHALL come back with its links intact and appear once on every device (assumed). An item that cannot come back SHALL be counted as not restored in the result (assumed).

#### Scenario: Links stay intact
- **GIVEN** a backup with a program whose sessions use a custom exercise that has logged sets
- **WHEN** the user restores it on a fresh install
- **THEN** the program, its sessions, the exercise and the logged sets are linked as before

#### Scenario: Same item, not a duplicate
- **GIVEN** the user is signed in on a phone and a tablet and a custom exercise exists on both
- **WHEN** the user restores, on the phone, a backup containing that exercise with an older name
- **THEN** the tablet shows one exercise with the backup's name after syncing, not two

#### Scenario: Item deleted after the backup comes back
- **GIVEN** the user deleted a program after making the backup
- **WHEN** the user restores the backup
- **THEN** the program is back with its phases, days and sessions
- **AND** it stays after syncing

#### Scenario: Deleted item comes back once on other devices
- **GIVEN** the user is signed in on a phone and a tablet and deleted a program on the phone while offline, after making the backup
- **WHEN** the user restores the backup on the phone and both devices sync
- **THEN** the tablet shows the program once

### Requirement: Gym inventory, machine setting notes and achievements follow the restore
A restore SHALL NOT delete a gym's equipment entries or plates, machine setting notes or achievements on their own. A gym's equipment and plates SHALL equal the backup's; items added after the backup SHALL become not available or removed and stay addable again. A gym, exercise or goal that comes back SHALL bring these items back. Notes and achievements not in the backup SHALL be kept while their exercise and gym or goal remain (assumed).

#### Scenario: Plate added after the backup
- **GIVEN** a backup in which gym "Home" has no 1.25 kg plates, and the user added 1.25 kg plates to "Home" afterwards
- **WHEN** the user restores the backup
- **THEN** "Home" has no 1.25 kg plates
- **AND** the user can add 1.25 kg plates to "Home" again, also on another device

#### Scenario: Deleted gym comes back with its inventory
- **GIVEN** a backup in which gym "Home" has Cable available and two 20 kg plates, and the user deleted "Home" afterwards
- **WHEN** the user restores the backup
- **THEN** "Home" is back with Cable available and two 20 kg plates

#### Scenario: Achievement earned after the backup
- **GIVEN** a goal that is in the backup and was achieved after the backup was made
- **WHEN** the user restores the backup
- **THEN** the achievement is still in the achievements archive

#### Scenario: Goal created after the backup
- **GIVEN** a goal created and achieved after the backup was made
- **WHEN** the user restores the backup
- **THEN** neither the goal nor its achievement is shown

### Requirement: Default items follow the backup
After a restore, default items SHALL have the hidden or archived state and the values they had in the backup. Default items the backup records as deleted SHALL be removed. Default items that the backup does not mention at all, because they are newer than the backup, SHALL be kept.

#### Scenario: Hidden default comes back hidden
- **GIVEN** a backup in which the default exercise "Chest Press" is hidden
- **WHEN** the user restores it on a fresh install
- **THEN** "Chest Press" is hidden

#### Scenario: Deleted default stays deleted
- **GIVEN** a backup that records that the default exercise "Hip Thrust" was deleted
- **WHEN** the user restores it on a fresh install
- **THEN** "Hip Thrust" is not in the exercise list
- **AND** it does not return after an app update

#### Scenario: Newer default kept
- **GIVEN** a backup made before the default exercise "Landmine Press" existed
- **WHEN** the user restores it with an app version that includes "Landmine Press"
- **THEN** "Landmine Press" is in the exercise list

### Requirement: Restore is all or nothing
A restore SHALL either complete fully or leave all data on the device unchanged. If it fails or the app is closed while it runs, the app SHALL tell the user that nothing was changed and that the restore can be tried again.

#### Scenario: Failure while writing
- **GIVEN** a restore is being written
- **WHEN** writing fails part-way
- **THEN** all data on the device is as it was before the restore
- **AND** the app says that the restore failed and nothing was changed

#### Scenario: App closed while restoring
- **GIVEN** a restore is being written
- **WHEN** the app process is killed
- **THEN** after the next start all data is as it was before the restore

#### Scenario: Data changed after the preview
- **GIVEN** the preview is shown
- **WHEN** a sync changes data in the background and the user then restores
- **THEN** the result equals the backup's data

### Requirement: Restore runs in the background with progress
Restore SHALL NOT block the app. The restore screen SHALL show non-blocking progress while the file is checked and while data is written. Checking SHALL be cancellable. Once writing has started it SHALL NOT be cancellable and SHALL finish even if the user leaves the screen. Changes the user makes elsewhere while it is written SHALL be saved after it finishes.

#### Scenario: Large backup
- **GIVEN** a backup with ten years of data
- **WHEN** the user restores it
- **THEN** progress is shown for checking and for writing
- **AND** the app stays responsive

#### Scenario: Cancel the check
- **GIVEN** a large file is being checked
- **WHEN** the user cancels
- **THEN** checking stops and nothing changes

#### Scenario: Done
- **WHEN** a restore finishes
- **THEN** the restore screen says that the data was restored with the number of items restored
- **AND** Home, Plan and Profile show the restored data

### Requirement: Restore is unavailable during a workout
While a workout is in progress on this device, the user SHALL NOT be able to start a restore. The app SHALL explain that the workout must be finished or discarded first (assumed).

#### Scenario: Workout in progress
- **GIVEN** a workout is in progress on this device
- **WHEN** the user chooses "Restore from backup"
- **THEN** the app says that the workout must be finished first
- **AND** no file picker opens

#### Scenario: Workout started after the preview
- **GIVEN** the preview is shown
- **WHEN** a workout is started on this device before the user taps Restore
- **THEN** the restore is refused with the same message and nothing changes

### Requirement: Calculated values follow the restored data
After a restore, values the app calculates (personal records, statuses, calendar dates, volume, goal progress) SHALL be calculated from the restored data, not carried over from before the restore.

#### Scenario: PBs from restored logs
- **GIVEN** the device has a chest press PB of 100 kg and the backup's logs have a best of 90 kg
- **WHEN** the user restores the backup
- **THEN** the chest press PB shown is 90 kg

### Requirement: Restored data syncs when signed in
When the user is signed in, restored data SHALL sync to the account in the background like other local changes. Restored values SHALL win over values that were in the account before the restore (assumed), and items deleted by the restore SHALL be deleted from the account. A deletion made on another device that this device had not received before the restore SHALL still win, and restoring the same backup again SHALL bring that item back.

#### Scenario: Restored values reach the other device
- **GIVEN** the user is signed in on a phone and a tablet
- **AND** the tablet renamed a program after the backup was made
- **WHEN** the user restores the backup on the phone and both devices sync
- **THEN** both devices show the program with the backup's name

#### Scenario: Removed items leave the account
- **GIVEN** the user is signed in and has a workout that is not in the backup
- **WHEN** the user restores the backup and the devices sync
- **THEN** the workout is gone on every device

#### Scenario: Signed out restore stays local
- **GIVEN** the user is not signed in
- **WHEN** the user restores a backup
- **THEN** nothing is sent to the cloud

#### Scenario: Deletion from another device not yet received
- **GIVEN** the tablet deleted an exercise and the phone has not synced since
- **WHEN** the user restores, on the phone, a backup containing that exercise and the phone syncs
- **THEN** the exercise is deleted again on the phone
- **AND** restoring the same backup again brings it back on both devices

### Requirement: The sign-in prompt offers to export local data first
When sign-in asks the user to choose between "Use my cloud data (local data will be lost)" and "Stay signed out", the prompt SHALL also offer "Export local data first". It SHALL make a backup through the same save flow and then show the same prompt again. Neither choice SHALL be preselected, and "Use my cloud data" SHALL be unavailable while the export runs.

#### Scenario: Export from the prompt
- **GIVEN** the account has cloud data and the device has local data
- **WHEN** the user chooses "Export local data first" and saves the file
- **THEN** a backup of the local data is saved
- **AND** the prompt is shown again with the two choices, neither preselected

#### Scenario: Cloud choice waits for export
- **GIVEN** an export started from the prompt is running
- **WHEN** the user looks at the prompt
- **THEN** "Use my cloud data (local data will be lost)" is unavailable until the export finishes or fails

#### Scenario: Export cancelled
- **GIVEN** the user chose "Export local data first"
- **WHEN** the user cancels the save dialog
- **THEN** the prompt is shown again unchanged

#### Scenario: Stay signed out while exporting
- **GIVEN** an export started from the prompt is running
- **WHEN** the user chooses "Stay signed out" or dismisses the prompt
- **THEN** the user stays signed out with local data unchanged
- **AND** the export finishes and its result is shown on the backup screen

#### Scenario: Prompt with TalkBack and large text
- **GIVEN** TalkBack is on and the font scale is 200%
- **WHEN** the prompt is shown
- **THEN** all three options are reachable, fully readable and announced with their full text

### Requirement: Android cloud backup stays off
The app SHALL NOT allow Android's system backup or device-to-device transfer to copy its data. A personal backup made by the user SHALL be the only way the app's data leaves the device other than sync to the user's own account.

#### Scenario: System backup excluded
- **WHEN** Android's system backup or a device transfer runs
- **THEN** no Denz data is included

### Requirement: Backup and restore performance
These SHALL hold on the reference device with a ten-year history (assumed about 2,000 workouts and 70,000 items), measured:
- No backup or restore work on the main thread, and no visible stutter while one runs.
- Progress shown within 200 ms of the start, updated at least once per second.
- Export with its completeness check under 15 s (assumed).
- Check and preview under 15 s, restore writing under 30 s (assumed).
- The file is never held in memory as a whole.

#### Scenario: Ten-year history
- **GIVEN** a generated ten-year history on the reference device
- **WHEN** the user makes a backup and restores it
- **THEN** each step meets its time target
- **AND** no main-thread disk access is reported

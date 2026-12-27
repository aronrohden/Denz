# portable-format Specification

## Purpose

Lets the user share training content as a file and import files from others or from their own devices, safely and offline. Files use one versioned, region-neutral format that carries a unit and its dependencies, never personal data, and every import is checked and previewed before anything is saved.

## Requirements

### Requirement: Shared files use one versioned format
Every shared file SHALL be a JSON document that identifies itself as a Denz share file and states its `schemaVersion`. It SHALL contain exactly one shared unit (its root) of one unit type: exercise, exercise block, session, routine (phase), program or gym, plus the items that unit depends on. Items inside a file SHALL refer to each other only by references local to that file.

#### Scenario: File describes itself
- **GIVEN** the user shares the exercise "Landmine Press"
- **WHEN** the file is opened in a text viewer
- **THEN** it identifies itself as a Denz share file with the current `schemaVersion`
- **AND** it names the exercise "Landmine Press" as its root unit

#### Scenario: No device identifiers as references
- **GIVEN** an exercise that uses two muscle groups
- **WHEN** it is shared
- **THEN** the exercise refers to its muscle groups by references that exist only inside the file
- **BUT** no identifier of a row on the sender's device appears in the file

### Requirement: Shared files are region-neutral
Shared files SHALL use dot decimals with no grouping, ISO-8601 for any date or time, canonical units (kilograms, metres, seconds) and stable text codes for kinds such as tracking types and weight-entry conventions. A file SHALL be byte-identical whatever the sender's region, language or display units are, and SHALL read back to the same values in any region.

#### Scenario: Danish sender, US receiver
- **GIVEN** the sender uses da-DK with pounds and the exercise's Barbell option has a minimum distance of 1.5 km
- **WHEN** the sender shares it and a receiver on en-US imports it
- **THEN** the file stores 1500 metres with a dot decimal form
- **AND** the receiver sees the value in their own unit and region format

#### Scenario: Same exercise, same file
- **GIVEN** the same exercise exists on a phone set to da-DK and a tablet set to en-US
- **WHEN** both share it
- **THEN** the two files are identical

### Requirement: User can share an exercise as a file
The exercise editor and each exercise's row actions SHALL offer Share (assumed placement). Share SHALL create the file in the background and open the Android share sheet with it, offline and signed out. The file name SHALL be derived from the exercise's name without equipment, with unsafe characters replaced and SHALL end in `.denz.json` (assumed). Archived and unsupported exercises SHALL NOT offer Share (assumed).

#### Scenario: Share from row actions
- **GIVEN** the exercise "Landmine Press" with a Barbell option
- **WHEN** the user chooses Share from its row actions
- **THEN** the Android share sheet opens with the file "Landmine Press.denz.json"

#### Scenario: Share offline and signed out
- **GIVEN** the device is in airplane mode and the user is signed out
- **WHEN** the user shares an exercise and saves it to the device's files
- **THEN** the file is saved without a network message

#### Scenario: Unsafe characters in the name
- **GIVEN** an exercise with the movement "Row / Pull: 90°?"
- **WHEN** the user shares it
- **THEN** the file name contains no path separator or other character a file system rejects
- **AND** the movement inside the file is unchanged

#### Scenario: Unsupported exercise
- **GIVEN** an exercise whose tracking type this app version does not know
- **WHEN** the user opens its row actions
- **THEN** Share is not offered

### Requirement: A shared exercise carries what it needs
A shared exercise SHALL include its movement, variations in order, alternate names, icon, tracking type, muscle tags in role order, equipment options in order with their weight-entry conventions and PB thresholds, and default cooldown. It SHALL include the muscle groups, equipment types and variations it uses, with their values. Default items SHALL carry their fixed default key. The generated name and the archive state SHALL NOT be included.

#### Scenario: Dependencies included
- **GIVEN** the exercise "Landmine Press" tagged Front delts and Triceps with a Barbell option
- **WHEN** it is shared
- **THEN** the file contains the exercise, the muscle groups Front delts and Triceps and the equipment Barbell

#### Scenario: Parts of the name
- **GIVEN** the exercise Incline Chest Press, also known as "Bench Press", with a Dumbbell option
- **WHEN** it is shared and imported on another device
- **THEN** the file contains the movement Chest Press, the variation Incline and the alternate name
- **AND** the other device shows "Incline Dumbbell Chest Press" for its Dumbbell option

#### Scenario: Default items marked
- **GIVEN** Front delts and Barbell are default items and "Serratus" is a muscle group the user created
- **WHEN** an exercise tagged with Front delts and Serratus is shared
- **THEN** Front delts and Barbell carry their default keys
- **BUT** Serratus carries no default key

#### Scenario: Deleted or missing tags left out
- **GIVEN** an exercise shows only two tags because its third tag points to a deleted muscle group
- **WHEN** it is shared
- **THEN** the file contains only the two tags shown and their muscle groups

### Requirement: A shared exercise can always be imported
A file created by Share SHALL pass the import checks of the same app version. When a stored value breaks the rules for entering it in the app, for example because it came from another device or an older version, Share SHALL adjust it in the file only, by shortening, rounding or leaving it out. Share SHALL NOT change the stored data.

#### Scenario: Too many alternate names
- **GIVEN** an exercise that came from another device with seven alternate names
- **WHEN** the user shares it and a receiver opens the file
- **THEN** the file contains the first five alternate names and the receiver sees the preview
- **AND** the sender's exercise still has all seven

#### Scenario: Name longer than the limit
- **GIVEN** an exercise whose stored movement has 70 characters
- **WHEN** the user shares it
- **THEN** the movement in the file is the first 60 characters, without an added "…"
- **AND** the file can be imported

#### Scenario: Values off the rules
- **GIVEN** an exercise with a stored cooldown of 92 s and an equipment type with a stored increment of 0 kg
- **WHEN** the user shares it
- **THEN** the file has a cooldown of 90 s and no increment for that equipment type
- **AND** the file can be imported and the sender's stored values are unchanged

### Requirement: Exercise blocks are defined in the format
An exercise block in a file SHALL contain a reference to an exercise in the same file, the planned equipment option, notes, and an ordered list of sets. Each set SHALL be marked warm-up or working, carry the target values its exercise's tracking type records, and MAY carry a cooldown override. Values outside the exercise rules (reps 1 to 1,000, cooldown 0 s to 10 min, assumed) SHALL make the file invalid.

#### Scenario: Block round trip
- **GIVEN** a block for Chest Press with Barbell, one warm-up set of 10 × 40 kg and three working sets of 8 × 60 kg with a 2:00 cooldown override on the last
- **WHEN** the block is written to a file and read back
- **THEN** the same exercise, option, sets, set kinds, targets, cooldown override and notes are read

#### Scenario: Targets must match the tracking type
- **GIVEN** a file whose block refers to Plank (Duration)
- **WHEN** a set in that block has a reps-and-weight target instead of a time
- **THEN** the file is refused as invalid

### Requirement: Shared files never contain personal data
A shared file SHALL contain only the shared unit and its dependencies. It SHALL NOT contain workout logs, results or personal records, body metrics, goals or achievements, settings or preferences, machine-setting notes, account, user or device identifiers, edit or creation times, or any other item of the user's data. The author's display name SHALL appear only as a program's credit.

#### Scenario: Exercise with history
- **GIVEN** the user has logged Chest Press many times, has a PB and a goal for it
- **WHEN** the user shares Chest Press
- **THEN** the file contains no result, PB, goal, date or time of any kind
- **AND** it contains no account, user or device identifier and no display name

### Requirement: Only programs carry author credit
A shared program SHALL carry the author's display name as its credit when the author has a name (assumed: no credit when no name is set). Exercises, exercise blocks, sessions, routines and gyms SHALL carry no credit. An imported program SHALL keep the credit as received, and import SHALL ignore credit on any other unit type.

#### Scenario: Exercise has no credit
- **GIVEN** the user's display name is "Aron"
- **WHEN** the user shares an exercise
- **THEN** the file does not contain "Aron"

#### Scenario: Credit on another unit is ignored
- **GIVEN** a file whose root is an exercise but which carries a credit "Someone"
- **WHEN** the user imports it
- **THEN** the exercise is imported and no credit is stored or shown

### Requirement: User can open a Denz file to import it
Denz SHALL be offered when the user opens or shares a JSON file from another app, such as a file manager, email or chat. Profile's Data section SHALL offer "Import from file", which opens the system file picker (assumed placement). Opening a file SHALL show the import screen with progress while the file is read, then the preview or a clear reason why the file cannot be imported.

#### Scenario: Open from a file manager
- **GIVEN** a Denz share file in the device's Downloads
- **WHEN** the user opens it from the file manager and picks Denz
- **THEN** Denz opens its import screen for that file

#### Scenario: Share to Denz from chat
- **GIVEN** a Denz share file received in a chat app
- **WHEN** the user shares it to Denz
- **THEN** Denz opens its import screen for that file

#### Scenario: Pick a file from Profile
- **WHEN** the user taps "Import from file" in Profile's Data section and picks a Denz file
- **THEN** the import screen opens for that file

#### Scenario: Picker cancelled
- **GIVEN** the user opened the file picker from Profile
- **WHEN** the user cancels it
- **THEN** Profile is shown again and nothing changes

#### Scenario: Not a Denz file
- **WHEN** the user opens a JSON file that is not a Denz share file
- **THEN** the import screen says the file is not a Denz file
- **BUT** nothing is saved

### Requirement: Opening a file leaves an open Denz screen alone
A file opened from another app SHALL be shown on top of that app and SHALL leave a Denz screen that is already open as it is. The same opened file SHALL NOT start its import again when the screen is recreated.

#### Scenario: Denz is already open
- **GIVEN** Denz is open with a sign-in in progress
- **WHEN** the user opens a Denz file from another app
- **THEN** the import screen is shown on top of that app
- **AND** the open Denz screen and its sign-in are unchanged

#### Scenario: Import not started again
- **GIVEN** the user opened a file from another app, imported it and went on to the imported exercise
- **WHEN** the device rotates or the app is restored after being killed in the background
- **THEN** the import screen is not opened again

### Requirement: Import works offline and signed out
Reading, checking, previewing and saving an import SHALL work with no network and when signed out, exactly as with network. Imported items SHALL be kept on the device and marked for upload after a later sign-in.

#### Scenario: Airplane mode import
- **GIVEN** the device is in airplane mode and the user is signed out
- **WHEN** the user opens a Denz file and taps Import in the preview
- **THEN** the items are saved and shown in the app without a network message

#### Scenario: Kept for later upload
- **GIVEN** the user imported an exercise while signed out
- **WHEN** the user signs in later and sync runs
- **THEN** the imported exercise reaches the user's other devices

### Requirement: Files are checked strictly before anything is saved
Every file SHALL be fully checked before the preview is shown. A file SHALL be refused, with a short reason and nothing saved, when it is not valid JSON, is not a Denz share file, misses a required value, contains a field the format does not define for its version, contains a code the app does not know, or contains a value outside the rules that apply to the same value when entered in the app.

#### Scenario: Broken JSON
- **WHEN** the user opens a file cut off in the middle
- **THEN** the import screen says the file is damaged or incomplete
- **AND** nothing is saved

#### Scenario: Value out of range
- **WHEN** a file contains a muscle group with a recovery period of 500 hours
- **THEN** the file is refused as invalid and nothing is saved

#### Scenario: Minimum distance as in the app
- **WHEN** a file contains an equipment option with a minimum distance of 1,000 miles, the most the app accepts
- **THEN** the file passes the check
- **BUT** a file with a longer minimum distance is refused as invalid

#### Scenario: Unknown field
- **WHEN** a file with the current `schemaVersion` contains a field the format does not define
- **THEN** the file is refused as invalid and nothing is saved

#### Scenario: Unknown code
- **WHEN** a file with the current `schemaVersion` contains an exercise with a tracking type code the app does not know
- **THEN** the file is refused as invalid and nothing is saved

#### Scenario: Invalid name
- **WHEN** a file contains a movement with a line break or longer than 60 characters
- **THEN** the file is refused as invalid and nothing is saved

#### Scenario: Invalid variations or alternate names
- **WHEN** a file contains an exercise with three variations, the same variation twice, or six alternate names
- **THEN** the file is refused as invalid and nothing is saved

### Requirement: Files are limited in size and content
A file SHALL be refused with a "file is too large" reason when it exceeds 1 MiB (assumed), more than 5,000 items in total (assumed), or a per-type limit (assumed: 200 muscle groups, 200 equipment types, 200 variations, 1,000 exercises, 20 options per exercise, 50 sets per block). Every text value SHALL stay within its rule (names as in the app, notes up to 1,000 characters, assumed). Reading SHALL stop as soon as the size limit is passed.

#### Scenario: Oversized file
- **WHEN** the user opens a 50 MiB file
- **THEN** the import screen says the file is too large within 1 second (assumed)
- **AND** the app stays responsive and nothing is saved

#### Scenario: Too many items
- **WHEN** a file under 1 MiB contains 1,001 exercises
- **THEN** the file is refused as too large and nothing is saved

#### Scenario: Huge text
- **WHEN** a file contains a note of 100,000 characters
- **THEN** the file is refused as invalid and nothing is saved

#### Scenario: Deep nesting
- **WHEN** a file contains thousands of nested arrays or objects
- **THEN** the file is refused as invalid without the app crashing

### Requirement: References inside a file must be complete
Every reference in a file SHALL point to an item of the expected type in the same file, and every local reference SHALL be unique. The root SHALL exist. A file with a missing, duplicate or wrongly typed reference SHALL be refused, and nothing SHALL be saved. Items in a file that nothing uses SHALL be ignored (assumed).

#### Scenario: Missing muscle group
- **WHEN** a file's exercise refers to a muscle group that is not in the file
- **THEN** the file is refused as invalid and nothing is saved

#### Scenario: Reference to the wrong type
- **WHEN** a file's exercise tag refers to an equipment item
- **THEN** the file is refused as invalid

#### Scenario: Unused extra item
- **GIVEN** a valid exercise file that also contains a muscle group no item uses
- **WHEN** the user previews and imports it
- **THEN** the exercise is imported
- **BUT** the unused muscle group is neither counted nor saved

### Requirement: A file can only add data
Importing a file SHALL only add the content the preview showed. Nothing in a file SHALL be run as code, open a link, read or write any other file, change a setting, or delete or change any existing item. File names, paths and links in or about a file SHALL never be used to locate data.

#### Scenario: Path-like text
- **WHEN** a file contains an exercise with the movement "../../databases/denz.db"
- **THEN** the name is imported only as the exercise's text
- **AND** no file other than the opened one is read or written

#### Scenario: Link in a note
- **GIVEN** a file whose block note contains a web link
- **WHEN** the user previews it
- **THEN** the link is shown as plain text and nothing is opened

### Requirement: Files from a newer version are refused
A file whose `schemaVersion` is newer than the app supports SHALL be refused with a message asking the user to update Denz, and nothing SHALL be saved. A missing or non-numeric `schemaVersion` SHALL make the file invalid.

#### Scenario: Newer file
- **GIVEN** the app supports `schemaVersion` 1
- **WHEN** the user opens a file with `schemaVersion` 2
- **THEN** the import screen says the file was made with a newer version of Denz and to update the app
- **AND** nothing is saved

#### Scenario: Missing version
- **WHEN** a file has no `schemaVersion`
- **THEN** the file is refused as not a valid Denz file

### Requirement: Files from an older version are upgraded
A file with an older supported `schemaVersion` SHALL be upgraded on import to the current format and then checked and previewed like a current file. Every version the app has ever written SHALL stay importable.

#### Scenario: Older file
- **GIVEN** the app supports `schemaVersion` 2 and a file has `schemaVersion` 1
- **WHEN** the user opens the file
- **THEN** the preview shows its content as a current file would
- **AND** the imported items have the values the version 1 file described

### Requirement: Units this version cannot import are refused
A valid file whose root unit type this app version cannot import yet (assumed: exercise block, session, routine, program and gym until their changes enable them) SHALL be refused with a message that this kind of content cannot be imported in this version, and nothing SHALL be saved.

#### Scenario: Exercise block file before blocks can be placed
- **GIVEN** this version cannot import exercise blocks yet
- **WHEN** the user opens a valid file whose root is an exercise block
- **THEN** the import screen says exercise blocks cannot be imported in this version
- **AND** nothing is saved

### Requirement: Import shows a preview before saving
After a file passes the checks, the import screen SHALL show the root unit's name and type, the program credit if any, and counts per item type of what will be added and of what already exists and will be reused. It SHALL offer a pinned Import action and Cancel. Nothing SHALL be saved before Import, and Cancel or back SHALL save nothing.

#### Scenario: Preview counts
- **GIVEN** the user has the default Barbell and Triceps but no "Serratus"
- **WHEN** the user opens a file with the exercise "Landmine Press" tagged Triceps and Serratus with a Barbell option
- **THEN** the preview says it adds 1 exercise and 1 muscle group
- **AND** it says it uses 2 items the user already has

#### Scenario: Cancel
- **GIVEN** the preview is shown
- **WHEN** the user taps Cancel or goes back
- **THEN** nothing is saved and the app returns to where the user was

#### Scenario: Preview survives rotation and process death
- **GIVEN** the preview is shown
- **WHEN** the device rotates or the app is restored after being killed in the background
- **THEN** the same preview is shown again without the user picking the file again

#### Scenario: Large text and TalkBack
- **GIVEN** the font scale is 200% and TalkBack is on
- **WHEN** the preview is shown
- **THEN** every count is readable and announced, and Import and Cancel are reachable

### Requirement: Imported items are independent copies
Every imported item that is not reused SHALL be created as a new item with a new identity on the receiving device. Later changes to the imported copy SHALL NOT affect the sender, and the sender's later changes SHALL NOT reach the receiver. Importing the same file twice SHALL create a second copy of every item that is not reused (assumed).

#### Scenario: Edit the copy
- **GIVEN** the user imported "Landmine Press" from a friend's file
- **WHEN** the user changes its movement to "Landmine Press (Ana)"
- **THEN** only the user's copy is renamed

#### Scenario: Same file twice
- **GIVEN** the user imported a file with the custom exercise "Landmine Press"
- **WHEN** the user imports the same file again
- **THEN** a second "Landmine Press" exists, shown with the existing duplicate-name hint

### Requirement: Default items are reused, not duplicated
An item in a file that carries a default key known to this app version SHALL be reused when the user still has that default item, live or hidden. When that default item is deleted or missing on the device, or the key is unknown to this app version, the item SHALL be imported as a new custom item (assumed for exercises; muscle groups, equipment and variations are first matched by name). Deleted defaults SHALL never come back through an import.

#### Scenario: Default exercise reused
- **GIVEN** the user has the default Chest Press
- **WHEN** the user imports a file whose block refers to the default Chest Press
- **THEN** the block uses the user's existing Chest Press
- **AND** no second Chest Press is created

#### Scenario: Deleted default stays deleted
- **GIVEN** the user deleted the unused default exercise Crunch
- **WHEN** the user imports a file that contains the default Crunch
- **THEN** a new custom exercise "Crunch" is created
- **BUT** the deleted default Crunch stays deleted

#### Scenario: Default key unknown to this version
- **WHEN** a file contains an exercise with a default key this app version does not ship
- **THEN** the exercise is imported as a custom exercise

### Requirement: Only needed items are added
An import SHALL add only the root, when it is not reused, and the items that newly added items use. An item in the file that only reused items use SHALL be neither counted nor saved. A reused item SHALL keep its own muscle groups, equipment and variations.

#### Scenario: Reused exercise with a custom muscle group
- **GIVEN** the user has the default Chest Press and no muscle group "Serratus"
- **WHEN** the user opens and imports a file whose default Chest Press is tagged with the sender's own "Serratus"
- **THEN** the preview counts Chest Press as already there and does not mention a muscle group
- **AND** no "Serratus" is added and the user's Chest Press keeps its own muscle tags

### Requirement: A failed default content import does not block an import
When a file is opened before the default content has been added for the first time, the import SHALL wait for it. If adding the default content fails, the import SHALL go ahead with the items on the device. A default item that is missing then SHALL be imported by the rules for custom items and SHALL NOT take the default item's identity.

#### Scenario: Default content could not be added
- **GIVEN** a fresh install where adding the default content failed
- **WHEN** the user opens a file with the default Chest Press and taps Import in the preview
- **THEN** Chest Press is added as a custom exercise with the items it uses
- **AND** the default Chest Press can still be added by a later app start

### Requirement: Custom muscle groups, equipment and variations are matched by name
A muscle group, equipment type or variation in a file that is not reused by default key SHALL be matched to the user's existing live or archived item of the same type with the same name, ignoring case and surrounding spaces. When several match, the oldest SHALL be used. Otherwise it SHALL be added as a new item. Exercises SHALL NOT be matched by name (assumed).

#### Scenario: Match by name
- **GIVEN** the user created the muscle group "Serratus"
- **WHEN** the user imports an exercise tagged "serratus "
- **THEN** the imported exercise is tagged with the user's existing "Serratus"
- **AND** no second "Serratus" is created

#### Scenario: Variation matched by name
- **GIVEN** the user created the variation "Deficit"
- **WHEN** the user imports an exercise with the custom variation "deficit"
- **THEN** the imported exercise uses the user's existing "Deficit"

#### Scenario: Not found
- **GIVEN** the user has no muscle group named "Serratus"
- **WHEN** the user imports an exercise tagged "Serratus"
- **THEN** a muscle group "Serratus" is added with the recovery period from the file

### Requirement: Import never changes existing items
An import SHALL NOT change any value, archive state or deletion of an item the user already has, including reused and matched items. A reused or matched item SHALL keep the user's own values even when the file has different ones.

#### Scenario: Different recovery period
- **GIVEN** the user's "Serratus" has a 72 h recovery period
- **WHEN** the user imports a file whose "Serratus" has 48 h
- **THEN** the user's "Serratus" still has 72 h

#### Scenario: Hidden item reused
- **GIVEN** the user archived the default Smith Machine
- **WHEN** the user imports an exercise with a Smith Machine option
- **THEN** the option uses the archived Smith Machine
- **AND** Smith Machine stays archived

### Requirement: An import is saved completely or not at all
Import SHALL save every item the preview counted, or nothing. If saving fails, the user SHALL see that the import failed, and no part of it SHALL remain. The saved items SHALL appear in the app as soon as they are saved.

#### Scenario: Failure while saving
- **GIVEN** the preview of a file with 1 exercise and 1 muscle group is shown
- **WHEN** saving fails after the muscle group was written
- **THEN** a message says the import failed
- **AND** neither the muscle group nor the exercise exists

#### Scenario: Process killed while saving
- **WHEN** the app is killed while an import is being saved
- **THEN** after restart either all items of the import exist or none do

### Requirement: An import can be undone
After a successful import, an undo snackbar SHALL name what was imported (assumed). Undo SHALL remove every item the import added, and SHALL NOT touch reused or matched items. If undo fails, the user SHALL see a short error message and every imported item SHALL remain.

#### Scenario: Undo an import
- **GIVEN** the user imported "Landmine Press" and the new muscle group "Serratus"
- **WHEN** the user taps Undo in the snackbar
- **THEN** "Landmine Press" and the imported "Serratus" are gone
- **BUT** the reused Barbell and Triceps are unchanged

#### Scenario: Undo fails
- **GIVEN** the user imported "Landmine Press" and the new muscle group "Serratus"
- **WHEN** the user taps Undo and storage rejects the change
- **THEN** a short message says the import could not be undone
- **AND** both "Landmine Press" and "Serratus" are still there

### Requirement: Imported items sync like any other data
Imported items SHALL be ordinary user data. When signed in, they SHALL sync to the user's other devices in the background under the same rules as items the user created.

#### Scenario: Import on the phone, see it on the tablet
- **GIVEN** the user is signed in on a phone and a tablet
- **WHEN** the user imports an exercise on the phone and both sync
- **THEN** the tablet lists the imported exercise

#### Scenario: Signed out stays local
- **GIVEN** the user is signed out
- **WHEN** the user imports a file
- **THEN** no data leaves the device

### Requirement: Import and share stay responsive
Reading, checking, previewing and saving a file and creating a share file SHALL never run on the main thread or block the UI. The import screen SHALL show non-blocking progress while work takes longer than 200 ms (assumed) and SHALL stay responsive to back and Cancel. A 1 MiB file SHALL reach the preview within 1 second, and saving 1,000 exercises SHALL finish within 2 seconds on the reference device (assumed).

#### Scenario: Back during reading
- **GIVEN** a large file is being read
- **WHEN** the user goes back
- **THEN** the import screen closes at once and nothing is saved

#### Scenario: Timing
- **WHEN** the import timing tests read a 1 MiB file and save 1,000 exercises
- **THEN** the preview is ready within 1 second and saving finishes within 2 seconds on the reference device

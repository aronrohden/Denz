# Proposal

## Why

By this point Denz holds years of a person's training history, plans, gyms, body measurements and goals, and today the only way to keep a copy is to sign in and sync. A signed-out user has no copy at all. Phone loss, a factory reset or an accidental wipe destroys everything, and Android cloud backup stays off on purpose so health data never reaches third-party backups. The first-sign-in prompt also forces "Use my cloud data (local data will be lost)" without any way to keep the local data first. Users need a personal backup they can make and restore themselves, offline and without an account, and this is the last data-holding change before release, so every kind of stored data now exists and can be covered.

## What Changes

- **Back up everything to a file**: one action in Profile's Data section writes a complete personal backup of everything the user owns: workout logs, programs and their plans, schedule decisions, gyms and equipment inventories, exercises, muscle groups, equipment and variations (default and custom, including hidden and archived states), body metric entries, goals and earned achievements, and the user profile with the synced user preferences. Data types added by later changes are covered automatically.
- **Not in the backup**: device-local preferences (theme, notification categories, keep screen on, haptics, account link) (assumed), sign-in and sync state, values the app calculates (PBs, statuses, calendar dates, volume, pace), and deleted items. The one exception is that the backup remembers which default items the user deleted, so a restore does not bring them back (assumed).
- **A file format of its own**: the backup is a versioned, region-neutral JSON file (dot decimals, ISO-8601 dates and times), kept apart from the shareable `portable-format` files. Shared files can never contain personal data, and a backup is never mistaken for a shareable file. Opening a backup through shared-file import tells the user to use Restore instead.
- **Save or share**: the user saves the backup through the system save dialog (any folder or document provider on the device) or sends it through the share sheet. Denz uploads it nowhere.
- **Sensitive data warning**: the export screen states that the file contains health and training data, is not encrypted (assumed), and that the user is responsible for where it is stored.
- **Restore from a backup** replaces all data on the device:
  - The user picks a backup file. Denz checks it fully and shows a preview (backup date, app version, what it contains, what it replaces) before anything changes.
  - Restore always replaces all local data (assumed). Merging a backup into existing data is not offered.
  - Restore cannot be undone. The user confirms on the restore screen with an explicit acknowledgement, following the deliberate-confirmation pattern from `account-deletion` instead of an "are you sure?" dialog. The preview also offers to back up the current data first (assumed).
  - Restored items keep their identity (assumed), so links between items stay intact, and the same item on the user's other devices is updated, not duplicated. Items the user deleted after making the backup come back, once on every device.
  - Default items keep the hidden or archived state they had in the backup. Default items deleted in the backup are removed, and default items that are newer than the backup are kept.
  - A gym's equipment and plates follow the backup without being deleted on their own, so they can always be added again. Earned achievements and machine setting notes made after the backup are kept while their goal, exercise and gym remain (assumed; achievements are facts once earned).
  - Restore is not available while a workout is in progress on the device (assumed). A workout that was in progress in the backup is in progress again after the restore.
- **Restore while signed in**: the restored data becomes the account's data. It syncs to the cloud and the user's other devices as new edits that win over older cloud values (assumed). Items that are not in the backup are deleted from the account too.
- **Works offline and signed out**: export and restore need no network and no account.
- **Never blocks the UI**: export and restore run in the background with visible, non-blocking progress, and can handle ten years of data. Export never leaves a half-written file behind. Restore is all or nothing: if it fails or is interrupted, the device keeps its data unchanged.
- **Untrusted files are handled safely**: damaged, oversized, newer-version or non-backup files are refused with a clear message and nothing changes. The checks reuse the hardening of `portable-format`, with limits sized for backups.
- **"Export local data first" in the sign-in prompt**: this change fills the empty place that `sign-in` keeps in its cloud-versus-local prompt, so the prompt now offers to export the local data before the user chooses "Use my cloud data (local data will be lost)" or "Stay signed out".
- **Android cloud backup stays off**: the existing "no third-party backup" setting from `app-shell` is now confirmed and guarded by a test.

### Non-goals

- Scheduled or automatic backups, backup reminders, and "last backup" tracking.
- Built-in cloud backup destinations (Google Drive, OneDrive, Denz servers). Users can still save to any document provider the system save dialog offers.
- Encryption or password protection of the backup file. Recorded as a future option for the security review.
- Partial or selective backups and restores (for example "only logs" or "only body data").
- Merging a backup into existing data.
- Restoring device-local preferences or sign-in state, or moving an account.
- Offering export from other places: the sign-out wipe choice and the account-deletion screen are unchanged (assumed).
- Importing data from other apps or Health Connect (FUTURE), and any change to shared `portable-format` payloads beyond recognising a backup file.

## Capabilities

### New Capabilities
- `full-backup`: personal backup export (scope, excluded data, file format and versioning, save and share, sensitive-data warning, progress and cancel), restore (file checks and refusals, preview, replace-all with explicit acknowledgement, back up first, identity of restored items, default items, gym inventory, machine setting notes and achievements, active-workout guard, all-or-nothing, recalculated values), restore while signed in (sync of restored data), offline and signed-out use, recognising backups in shared-file import, the "Export local data first" option in the sign-in prompt, Android cloud backup staying off, and the performance targets for large histories.

### Modified Capabilities
- None. `authentication` (`sign-in`), `data-sync` (`sync`), `portable-format` (`portable-format`), `profile` (`local-user-settings`) and the capabilities of every feature that stores data belong to unarchived changes and are not modified. This change defines the new behaviour, including the sign-in prompt's export option and the backup message in shared-file import, in `full-backup` and references the others by name.

## Impact

- **Code**: Android app only (`android/`): a backup feature with the file format, export, restore and their screens; new rows in Profile's Data section; the export option in the sign-in prompt; backup recognition in the shared-file import path; small additions to code owned by earlier changes (`sync`'s generic row store, `portable-format`'s pre-scanner, `workout-logging`'s active-workout store). No backend, API or infrastructure change, and no database schema change.
- **Dependencies**: no new libraries. JSON stays on the approved kotlinx.serialization. Saving, opening and sharing files use platform Android and AndroidX components.
- **Dependencies on other changes**: requires `app-shell` (patterns, formatting, auto-backup off, harness), `local-user-settings` (sync-ready entity convention, database, Profile Data section), `sign-in` (cloud-versus-local prompt, local data rules), `sync` (the registry of stored data types, merge rules, background sync of restored data), `portable-format` (file checks and limits, share mechanism, default content), `exercise-master-data` (default item identity), and every data-holding change before it (`gyms`, `program-editor`, `scheduling-calendar`, `workout-logging`, `records-summary`, `body-metrics`, `goals-achievements`), whose data it covers. `play-readiness` can rely on user-made backups.
- **Offline behaviour**: export and restore work fully offline and signed out. Nothing needs the network.
- **Sync**: no new synced data type and no change to the sync protocol. A restore while signed in turns the backup into ordinary local edits that sync in the background. Restored values win over older cloud values, items missing from the backup are deleted from the account, items whose deletion never reached the account come back under the same identity, and delete-wins still applies to items deleted on another device after this device last synced (design records the risk). Signed out, nothing syncs.
- **Performance**: export and restore of ten years of data run entirely off the main thread with progress, without loading the whole file into memory. While a restore is being written, other saves wait in the background until it finishes. The UI stays responsive. Targets are in the design and are measured at the release performance gate (`play-readiness` D15).
- **Security**: secretless, no new permissions, endpoints or secrets. A backup file holds all personal and health data unencrypted (assumed), so the export warns the user, the file is written only where the user chooses, and the decision is flagged for the step-0 security review. Backup files are untrusted on restore and pass strict checks before anything changes. Restore is only reachable from the user's own action in the app, never by opening a file from another app.
- **Cost**: no Azure or paid-service cost. A restore while signed in uploads the restored data once through the existing sync, which stays within the approved dev estimate.
- **Owner hands-on checkpoint**: none required. The owner reviews the export and restore screenshots, the warning wording and the assumed decisions in the PR.

# Proposal

## Why

After `sign-in`, a signed-in user's data still lives on one device only. Edits on the phone never reach the tablet, a new device starts empty, and the cloud never holds anything, so the "has cloud data" answer that `sign-in` relies on is always "no". The product promise (config.yaml) is that a signed-in user's data syncs device ↔ cloud in the background and signed-out use stays fully local. Every later change that stores facts (master data, gyms, programs, logs, goals, body metrics) needs one shared, tested way to plug its data into that sync. Without it, each feature would invent its own sync or ship local-only. This change builds that mechanism once, while only two small data types exist, so the rules (per-field merge, delete wins, tombstones, retries) are proven before real training data depends on them.

## What Changes

- **Background sync while signed in.** Changes made on a device are sent to the user's cloud account and changes from the user's other devices are brought back. This happens without the user doing anything and never blocks the UI. Signed-out use stays fully local and makes no data calls.
- **When sync runs:** shortly after the user changes something (debounced), when the app starts, right after sign-in, periodically in the background, and when the network returns after changes were made offline. Sign-out stops sync.
- **Merge rules (owner decisions):**
  - The cloud merges each field separately. Edits to different fields on two devices are both kept. For the same field, the later edit wins.
  - An edit made after a device has seen another device's change always wins over that change, even when the device clocks disagree. A device whose clock runs far ahead cannot win forever.
  - A delete wins over a concurrent edit, and deletions reach every device.
  - Undoing a delete within the undo window keeps the item. Once the deletion has reached the cloud it is final (conservative).
  - Deleted content is removed from the cloud. Only a deletion marker stays, so other devices learn of the delete.
- **Reliable delivery.** Retrying after a timeout or crash never duplicates or double-applies a change. If part of a batch fails, the accepted changes stay accepted and the rest are retried. A change the cloud refuses is kept on the device, reported, and retried after an update.
- **Sign-in integration** (rules defined by `sign-in`, carried out here):
  - First sign-in without cloud data uploads all local data.
  - Choosing cloud data (or signing in on a device with no local data) downloads the account's data.
  - The "who am I" answer reports real cloud data. Untouched automatic defaults never count as cloud data.
  - When a second device links to the same account with its own local user, profile and preferences merge per field. Untouched defaults never override a choice made on another device.
  - Data used with a new account on a shared device is uploaded to that account in full.
- **What syncs now:** the user profile (display name) and the synced user preferences (weight and distance unit). Device preferences (theme, welcome card and every later device preference) never sync.
- **Shared items keep one identity.** Items that exist on every device with the same identity, such as later default content, are never duplicated by sync. An item deleted on one device stays deleted on all of them.
- **Plug-in point for later changes.** Every later change registers its synced data types with sync, including what the cloud accepts for each type, and tests them with a shared two-device test harness. A stored fact type that is not registered fails the build checks.
- **Sync status in Profile:**
  - The Profile header shows the status: "synced N min ago", "offline, N changes waiting", "syncing", or "sync error". Tapping an error explains it and offers the fix (for example sign in again or try again).
  - A small dot on the Profile navigation item appears only while signed in and either sync has an error or the last sync is more than 24 h old.
- **Cloud API and storage.** Authenticated endpoints send and fetch changes, described in the committed API contract, with a client generated from that contract. Data is stored per account in the existing storage account and is keyed only by the account identity from the sign-in token. Payloads are validated and size-limited.

### Non-goals

- Real-time push or live collaboration. Changes arrive on the next sync run, not instantly.
- Sharing data between different users or accounts. Each account sees only its own data.
- A backup or export format. Personal backup is `full-backup`, and shared files are `portable-format`.
- Syncing derived data (records, statuses, calendar dates, volume) or device preferences.
- Syncing data types that do not exist yet. Each later change registers its own types.
- Deleting cloud data. Removing data on sign-out stays local, and account deletion is `account-deletion`.
- Purging deletion markers. They are kept for now (assumed), and a later change may add a purge once volume is measured.
- A manual "sync now" button or sync settings. The only manual action is "try again" on an error.
- Cross-device conflict review screens. Merges are automatic.
- Azure resources beyond the one table in existing storage, a production environment, or monitoring services.
- Everything on the brief's FUTURE list.

## Capabilities

### New Capabilities
- `data-sync`: background synchronisation of the signed-in user's facts between devices and the cloud: when it runs, per-field merge, delete wins, undo-of-delete, deletion markers, clock-skew handling, idempotent retries and partial failure, first upload and download after sign-in, merging profile and preferences across devices, shared item identities, account isolation and payload limits, the registration rule for synced data types, sync status in Profile with error details, and the Profile navigation dot.

### Modified Capabilities
- None. `authentication` (`sign-in`), `profile` and `app-settings` (`local-user-settings`) and `app-navigation` (`app-shell`) come from archived changes, and their requirements are not modified. This change implements the real "has cloud data" answer that `authentication` describes as a later change, and it adds the sync status line to the Profile header and a dot to the Profile navigation item through its own requirements.

## Impact

- **Code**:
  - Android (`android/`): sync engine, background work, the type registry and sync mapping for `user_profile` and `user_preferences`, two device-local sync bookkeeping tables (with a tested database migration), the generated API client, the Profile status line, error details and navigation dot.
  - Backend (`backend/`): push and pull endpoints, server-side per-field merge with optimistic concurrency, the per-type allowlist and limits, and the real cloud-data check for "who am I". The OpenAPI contract is updated.
  - Infrastructure: one table in the existing dev storage account, with its entries in the owner tooling. It ships in a small PR of its own and is applied and recorded before the feature merges, after private owner review and approval of that exact bootstrap plan.
  - CI: a change to the shared contract files in `backend/contracts/` also runs the Android checks.
- **APIs**: new authenticated sync endpoints (additive, non-breaking). "Who am I" keeps its contract and starts reporting real cloud data.
- **Dependencies**: Jetpack WorkManager and its Hilt integration (platform). Retrofit, OkHttp and kotlinx.serialization are already approved. An OpenAPI client generator (build-time only) was approved by the owner on 2026-12-24, and design.md has the fallback. No new runtime library on the backend, and no new test library.
- **Dependencies on other changes**: requires `app-shell` (navigation, shared UI, test harness), `local-user-settings` (sync-ready entity convention, database, profile and preferences), `azure-foundation` (Function app, storage account, OpenAPI gate) and `sign-in` (account state, tokens, first-sign-in decision, "who am I"). `exercise-master-data` and every later change with synced data register their types through this change's mechanism.
- **Offline behaviour**: unchanged for the user. Everything works offline and signed out. Offline changes wait on the device and sync on reconnect. Status shows "offline, N changes waiting".
- **Sync**: this change is the sync mechanism. Profile and user preferences start syncing. Device preferences never sync.
- **Performance**: all sync work runs in the background with no main-thread disk or network access. Local writes never wait for the network. Sync work is batched and limited to network-connected conditions to save battery and data. Startup is unchanged. Verified by the startup benchmark, StrictMode journeys and bounded transaction tests.
- **Security**: secretless. Data is keyed only by the account identity from the validated token, never by anything in the request. All incoming data is treated as untrusted and validated against per-type limits. HTTPS only. Deleted content is removed from the cloud. No payload is logged. Local data that is being removed is never sent to the newly linked account. WorkManager adds two permissions and one exported service that only the system can use.
- **Cost**: no new independently billed service. Extra Function executions, table storage and transactions stay within the approved dev estimate (< $1/month).
- **Owner hands-on checkpoint**: after apply, the owner signs in on the S26 Ultra and the Tab S9, edits the name and units on each (online, offline and on both at once), and judges the sync status and error behaviour before `account-deletion` starts.

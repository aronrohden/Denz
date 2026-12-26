# Design

## Context

This change builds on unarchived changes and reuses their decisions by name without redefining them:
- `app-shell`: `DenzScaffold`, `PinnedActionBar`, `DenzTopAppBar`, `StatusIcon`, `DenzIcons`, `domain.format` with the region-neutral value form (D14), Konsist (D18), `quickCheck` (D19), StrictMode (D21), Maestro smoke flow (D22), benchmarks (D23), and auto-backup off with data-extraction rules that exclude everything (D11).
- `local-user-settings`: `DenzDatabase`, the **sync-ready entity convention** (D3: ids, `created_at`, `updated_at`, `deleted_at`, `local_revision`/`synced_revision`, `<field>_changed_at`, `stamp(previous, now)`), the user/device preference split (D5), `ensureLocalUser()` (D6), `Clock`/`IdGenerator` and the application scope (D9), and Profile's Data section.
- `exercise-master-data` D4: default items carry a snake_case `default_key` (for example `exercise.chest_press`) and a name-based UUID v5 from `DefaultIds`, with change times 0. A tombstoned default is never re-inserted.
- `gyms` D3: `DefaultIds.derived(kind, parts…)` gives deterministic v5 ids to **derived-id rows** whose identity follows from their parents: `gym_equipment` (gym, equipment) and `gym_plate` (gym, weight in whole grams) in `gyms` D3, `machine_setting_note` (exercise, gym) in `workout-logging` D3, and `achievement` (goal) in `goals-achievements` D8. Such rows are never tombstoned on their own, because a final tombstone could never come back: removal is a field (`gym_equipment.available`, `gym_plate.pairs = 0`), and they are tombstoned only together with their parent.
- `portable-format`: the reading hardening (D4: bounded read, `PreScanner`, `VersionGate`, strict decode, `PortableError`), `PortableReader` (the only `openInputStream` caller), `ShareFileStore` and the `FileProvider` exposing `cache/share/` (D8), the Profile "Import from file" row, which keeps the Data placeholder line for this change (D9), `DefaultContentImporter.firstImportDone` (D10), and the custom-copy rule for defaults (D6).
- `sign-in`: `AccountRepository` with `Deciding(prompt)` (D7), the first-sign-in outcomes `AskCloudOrStay`/`AskUseOtherAccountData` with the empty "Export local data first" hook (D8), the conflict `AlertDialog` in Profile whose stacked action list hosts that hook, where back or outside tap counts as "Stay signed out" (D14), and `LocalDataDetector`/`LocalDataWiper` (D9).
- `sync`: `SyncRegistry` with `SyncEntityType` and `FieldSpec`/`FieldKind` (D4), the generic `SyncRowStore`, the only place with raw SQL over registered tables (D3, D17), singleton wire id `self` and pristine rows (D10), delete wins with final tombstones and the undo hold, during which a tombstone is not pushed and an undo clears `deleted_at` locally (D7, D11), `SyncTriggers` and the engine that uploads dirty rows (D12, D13), and the two-device harness with `FakeSyncServer` (D18).
- `workout-logging`: `ActiveWorkoutStore`, `InstallId` and the per-install active workout with `owner_install_id` and Continue here (D5, D9).
- `body-metrics` (`body_metric_entry`), `gyms` (`gym`, `gym_equipment`, `gym_plate`), `program-editor` (`program` and its `program_*` children), `scheduling-calendar` (`program_run`, `schedule_decision`), `workout-logging` (`workout_log`, `workout_exercise`, `workout_set`, `machine_setting_note`) and `goals-achievements` (`goal`, `achievement`) register their stored facts in `SyncRegistry`. Values they derive (PBs, statuses, projected dates, volume, pace, goal progress) are recomputed reactively from Room. `goals-achievements` never tombstones goals or achievements itself, but its readers honour tombstones (its D3), so a restore may remove a goal.

See proposal.md (Why) for motivation and `specs/full-backup` for the required behaviour.

Constraints that shape the approach:
- **Every stored fact type must be covered without a per-feature list.** `SyncRegistry` is already the machine-checked list of every user-owned table and field (sync D4 check 1). Device-local tables (`sync_state`, `sync_rejection`) are on the non-synced allowlist, and device preferences live in DataStore.
- **Size.** Ten years is about 2,000 workouts and about 70,000 rows, a file of about 30 MB (assumed about 400 bytes per row). portable-format's in-memory decode capped at 1 MiB does not scale to this, so reading and writing must stream.
- **Sync semantics.** The server keeps tombstones final and merges per field by the later change time (sync D7). Restored values must therefore carry new change times, and an item whose id is already a tombstone cannot be revived under that id.
- **Approved libraries.** kotlinx.serialization is the approved JSON library. Everything else must be platform.

## Goals / Non-Goals

**Goals:**
- A registry-driven export and restore: one generic path over `SyncRegistry`, so a later change's tables are backed up and restored without backup code (D4, D7), proven by a generated round-trip test over every registered type (D15).
- Streaming in both directions with bounded memory, one consistent snapshot for export, and one all-or-nothing transaction for restore (D5, D7).
- The same hostile-input discipline as `portable-format`, with limits sized for backups (D6).
- Restored data that converges correctly with sync: same ids, newer change times, deletes for missing rows, and a defined escape for ids that are already tombstones (D7, D8).

**Non-Goals:**
- No new database table or schema change, and no new synced type or field.
- No per-feature backup mappers or DTOs. Field kinds from the registry are the schema.
- No merge restore, no selective backup, and no encryption (proposal non-goals).
- No WorkManager job. Export and restore are user-initiated, short and foreground. They run on the application scope (D9).
- No change to the sync protocol, the backend or `sync-types.json`.

## Decisions

### D1. Dependencies and lean-architecture justification

No new dependency needs approval.

| Need | Provided by | Status |
|---|---|---|
| Streaming JSON write and read | kotlinx.serialization JSON: `encodeToStream` per element and `decodeToSequence(…, ARRAY_WRAPPED)` (both `@ExperimentalSerializationApi`, opt-in only in `BackupJson`) | Approved (brief) |
| Save to a user-chosen location | AndroidX Activity Result `CreateDocument("application/json")`, `ContentResolver.openOutputStream(uri, "wt")`, `DocumentsContract.deleteDocument`, persistable URI permission | Platform |
| Pick a backup | `OpenDocument` contract (system picker) | Platform |
| Share | portable-format's `ShareFileStore` and `FileProvider` (`cache/share/`), `ACTION_SEND` | Exists |
| Consistent read snapshot | Room reader connection with a deferred (read) transaction (`useReaderConnection`, Room 2.7+, assumed available in the pinned Room) | Platform |
| Generic row access | `SyncRegistry` and `SyncRowStore` (sync D3/D4), extended by this change (D7) | Exists, adds to `sync` |

Deliberately not added: a third-party streaming JSON parser (Moshi, Jackson, Gson; needs approval and duplicates kotlinx.serialization), `android.util.JsonReader` (outside the approved JSON library, Android-only so not pure-JVM testable), ZIP compression (the threat model of portable-format refuses compressed input, and a 30 MB file is acceptable), and WorkManager (D9).

### D2. Package layout additions

```
dk.rohden.denz.backup.format   pure Kotlin: element DTOs (V1), BackupJson (the only Json configuration),
                               FieldValueCodec (FieldKind <-> JSON value, limits), BackupLimits, BackupError,
                               BackupSniffer, backup file name
dk.rohden.denz.backup.data     BackupExporter, BackupChecker (copy + scan + validate), RestoreWriter,
                               DerivedIdRules (D7), BackupJobs (one job at a time, StateFlow),
                               BackupFileIo (only stream opener), PendingTargetCleanup, BackupCache
dk.rohden.denz.data.sync       (exists) + SyncRowStore additions: snapshot paging, tombstone id queries,
                               forced restore write, revive, removal edit (D7)
dk.rohden.denz.data.workout    (exists) + ActiveWorkoutStore.reload() (D7)
dk.rohden.denz.backup.ui       BackupRoute/Screen/ViewModel, RestoreRoute/Screen/ViewModel, preview categories
dk.rohden.denz.profile.ui      (exists) + "Back up data" and "Restore from backup" rows
dk.rohden.denz.auth.ui         (exists) + "Export local data first" in the cloud-or-stay prompt
dk.rohden.denz.portable.data   (exists) + backup recognition in PortableReader
```

`backup.format` imports only the pure registry model from `data.sync` (`SyncEntityType`, `FieldSpec`, `FieldKind`). Konsist keeps it free of Android, Room and Compose (D14).

### D3. File format, version 1

The file is one JSON **array**. Element 0 is the header. Then one element per row, then one element per deleted default. Each element is an object with exactly one member, so a single typed DTO can be decoded as a stream.

```
[
  {"header": {"format": "denz.backup", "schemaVersion": 1,
              "createdAt": "2026-12-15T09:30:00.000Z", "appVersionName": "1.4.0", "appVersionCode": 140}},
  {"row": {"type": "exercise", "id": "5b0c…", "createdAt": "2024-02-01T18:02:11.412Z", "pristine": true,
           "fields": {"movement": "Chest Press", "archived": false, "default_key": "exercise.chest_press", …}}},
  {"row": {"type": "user_preferences", "id": "self", "createdAt": "…", "fields": {"weight_unit": "lb", …}}},
  {"deletedDefault": {"type": "exercise", "id": "9e21…"}}
]
```

| Member | Rule |
|---|---|
| `header.format` | `"denz.backup"` (assumed code). Anything else → `NotBackup` |
| `header.schemaVersion` | integer ≥ 1, current 1. Higher → `NewerVersion` |
| `header.createdAt` | ISO-8601 UTC instant with milliseconds (app-shell neutral form) |
| `header.appVersionName`, `appVersionCode` | informative, shown in the preview. Name ≤ 40 code points |
| `row.type` | a `SyncRegistry` code. Unknown → `NewerVersion` |
| `row.id` | lowercase UUID, or `self` for singleton types only (sync D10) |
| `row.createdAt` | ISO-8601 UTC instant |
| `row.pristine` | optional `true`, allowed only when the row's `default_key` field is non-null: every field still had change time 0 at export |
| `row.fields` | one member per registered field, in registry order, nulls written explicitly. Unknown field → `NewerVersion`. A missing field means an older backup (D7) |
| `deletedDefault` | `type` + `id`. The id must be a UUID v5 and the type must have a `default_key` field |

**Field values by registry kind (`FieldValueCodec`):**

| Kind | JSON | Check |
|---|---|---|
| `text` | string | registry `maxLength` in code points, no control characters (sync D4 rule), no unpaired surrogates or bidi controls (portable-format D4) |
| `code` | string | `[a-z0-9_]{1,32}`. Unknown codes preserved (sync D4) |
| `ref` | string | lowercase UUID. Target existence is not checked (dangling refs are hidden by readers, convention) |
| `integer` | integer number | registry `min`/`max`, no fraction |
| `real` | number | finite, registry `min`/`max` |
| `boolean` | `true`/`false` | |
| `instant` | string | ISO-8601 UTC with milliseconds, ≥ epoch |

- **Region-neutral:** JSON numbers are written by kotlinx.serialization (locale-independent, dot decimal, no grouping). Canonical units (kg, metres, seconds) are what the tables store.
- **Deterministic order:** header, then rows by registry order and then by id ascending, then deleted defaults the same way. Same data and same clock give the same bytes on every device (golden test, D15).
- **Not in the file:** `updated_at`, `deleted_at`, revisions, `<field>_changed_at` (replaced by the `pristine` flag), tombstoned rows (except deleted default ids), device-local tables and DataStore, account link and username, sync state, derived values.
- **Suggested file name:** `denz-backup-<local ISO date>.json` (assumed), MIME `application/json`.

**Version rules (binding for later changes):**
- Adding a registered type or field does not raise `schemaVersion`. Older backups restore with defaults (D7), and older apps refuse newer data as `NewerVersion`.
- A change that alters the meaning of an existing field, or removes or renames a type or field, must raise `schemaVersion`, add a pure migration of elements from the previous version, and keep the committed fixture backups restoring (D15).

Alternatives considered: one JSON object with a `rows` member (kotlinx.serialization cannot stream nested arrays, so the whole file would be decoded in memory); JSON Lines (streams well, but it is not one JSON document and editors and validators treat it as invalid JSON); reusing the `denz.share` envelope with more sections (shared files must never hold personal data, and a separate format code makes a mix-up impossible to miss); exporting per-field change times (they are device clock facts that restore replaces anyway, D7).

### D4. What is exported

`BackupExporter` iterates `SyncRegistry` in registry order. For each type it reads every live row (`deleted_at IS NULL`) through `SyncRowStore` with keyset paging by id (500 rows per page, assumed), maps each field through `FieldValueCodec` and writes one `row` element. Then, for each type with a `default_key` field, it reads the ids of tombstoned rows whose `default_key` is not null (a tombstone-aware `SyncRowStore` query) and writes `deletedDefault` elements.

- Singleton types (`user_profile`, `user_preferences`) are written with id `self`.
- `pristine` is set when the row has a non-null `default_key` and every `<field>_changed_at` is 0, so untouched defaults stay untouched after restore (D7) and are never uploaded (sync D10).
- Hidden and archived states are ordinary registered fields (for example `archived`, and `show_default_exercises` on `user_preferences`), so they are exported with no special handling.
- A table not in the registry is never read. Device preferences are in DataStore and are never read.

Alternative considered: per-feature exporters registered by each change. Rejected because a missed registration silently drops data, while the registry is already complete by machine check.

### D5. Export pipeline

1. **Destination first.** Save: the backup screen launches `CreateDocument` with the suggested name. On a URI, the app takes a persistable write permission and records the URI under the device-local DataStore key `pending_backup_target` (assumed). Share needs no destination.
2. **Snapshot and write.** One deferred read transaction on a Room reader connection, so the export sees one consistent state while other writes continue (WAL). Rows are encoded element by element into a buffered stream on a temporary file `cacheDir/backup/<random uuid>.json`. Progress counts rows against a total from one count query per type inside the same transaction.
3. **Completeness check.** The temporary file goes through the full reading pipeline of D6 (scan, decode, validate). The element count must equal the number written. A failure is an internal error (`SaveFailed`). This proves every handed-out backup restores in this version.
4. **Deliver.** Save: copy the temporary file to the target with `openOutputStream(uri, "wt")`, then release the permission and clear `pending_backup_target`. Share: move the file into `ShareFileStore` under the same name and open the share sheet (portable-format D8 intent and grant rules).
5. **Clean up.** The temporary file is deleted on success, failure and cancel. On failure or cancel during step 4, the target document is deleted with `DocumentsContract.deleteDocument` (best effort).

- **Process death.** `PendingTargetCleanup` runs on the background startup path. If `pending_backup_target` is set, it deletes that document, releases the permission and clears the key. It also deletes every file left in `cacheDir/backup/` and `cacheDir/restore/` that is not in use (no job survives a process).
- **Cancel** is checked between pages and between copy buffers (64 KiB, assumed).
- **Storage.** An `IOException` from a full cache or target maps to `NotEnoughSpace` with the location named ("this device" or "the chosen location").

Alternative considered: streaming straight into the target URI. Rejected because a provider's partial file cannot be verified before the user has it, and a kill mid-write leaves a damaged backup at the user's chosen location with no completeness check.

### D6. Reading and checking pipeline (`BackupChecker`)

Every file goes through the same steps, on `Dispatchers.IO` (reading) and `Dispatchers.Default` (scanning and validation), cancellable between chunks and elements:

1. **Source.** Only a `content` URI from `OpenDocument`, or the export's own temporary file. Provider metadata (name, size, type) is not trusted.
2. **Bounded copy and incremental scan.** The stream is copied into `BackupCache` (`cacheDir/restore/<random uuid>.json`) in 64 KiB chunks. Copying stops at the size limit (`TooLarge`). Each chunk is fed to portable-format's `PreScanner` rule set in incremental form, with the limits passed in (backup limits below; portable-format keeps its own depth 16 and 10,000-character tokens): UTF-8 validity, balanced structure, depth limit, token length limit, duplicate keys within an object, no NaN or Infinity. **Adds to `portable-format`:** if its `PreScanner` only accepts a whole buffer with fixed limits, this change turns it into an incremental state machine with caller-supplied limits, with its existing tests unchanged (assumed). The cache file name goes into `SavedStateHandle`.
3. **Header gate.** The first element must be `header`. `format` ≠ `denz.backup` → `NotBackup`. `schemaVersion` above current → `NewerVersion`. Not an object or no header → `NotBackup` (a damaged structure was already `Damaged` in step 2).
4. **Strict streaming decode.** `BackupJson.strict` (unknown keys refused, no coercion, no lenient parsing, no special floating-point values) decodes elements with `decodeToSequence`. `fields` decodes as a map of JSON primitives only, so nothing can nest below a field.
5. **Element validation** (pure). For each row: type known, id format (`self` only for singletons), at most one row per singleton type, every field known and valid by `FieldValueCodec`, `pristine` only on default rows. Identity checks: a row with a non-null `default_key` must have the id `DefaultIds(type, default_key)`, and a row of a derived-id type must have the id its `DerivedIdRule` computes from its fields (D7). Ids are added to a compact per-type id set (two 64-bit values per UUID, open addressing). A duplicate id in a type → `Invalid(duplicate)`. Per-category counts for the preview are collected (D10). `deletedDefault` elements are validated the same way. Rows and deleted defaults must come in the order of D3 (assumed strictness, keeps the writer simple).
6. **Result.** `CheckedBackup` holds the header, the cache file, the id sets and the counts, or one `BackupError`.

**Limits (`BackupLimits`, assumed, tunable without changing the approach):**

| Limit | Value | Why |
|---|---|---|
| File size | 256 MiB | about eight times the expected ten-year size |
| Elements | 2,000,000 | bounds the id sets (about 64 MB worst case) and the write time |
| One element | 64 KiB serialised | above the registry's 32 KiB worst-case row (sync D4) plus ISO times |
| Nesting depth | 4 (array, element, row, fields) | the format needs exactly 4 |
| Token length | 32,768 characters | a 2,000-code-point text fully escaped fits |
| Deleted defaults | 10,000 | defaults number in the hundreds |

`BackupError` kinds and user messages (string resources, never echoing file content): `CannotOpen`, `TooLarge`, `NotBackup`, `Damaged`, `Invalid(category)`, `NewerVersion`, `NotEnoughSpace`, `SaveFailed`, `WorkoutActive`, `RestoreFailed`.

### D7. Restore writing (`RestoreWriter`)

Before writing, the checker awaits `DefaultContentImporter.firstImportDone` (portable-format D10), so all default items this app ships exist and a restored deletion of a default is final.

`RestoreWriter` runs **one Room write transaction** on the application scope with restore time `T = clock.instant()`:

1. **Guard.** If this install owns an active workout (`ActiveWorkoutStore`), roll back with `WorkoutActive`. The screen checks the same guard before the picker and before Restore is enabled. Ensure the local singletons exist (`ensureLocalUser()` inside the transaction).
2. **Identity map.** For each registered type that is not a derived-id type, iterate the ids of local tombstones and look them up in the backup's id set. Each hit is handled by whether its deletion has reached the account (sync D7/D11):
   - **Not uploaded** (the tombstone is still dirty, `local_revision > synced_revision`: every deletion made while signed out, inside sync's undo hold, or offline since): **revived in place** under the same id in step 3, the way the convention's undo restore clears `deleted_at`. The item keeps one identity on every device, and a default keeps its `default_key`.
   - **Uploaded** (clean tombstone, final on the server): **remapped** to a new id from `IdGenerator`. A remapped default row (non-null `default_key`) also loses its `default_key` and becomes a custom copy (portable-format D6 rule).
   Then, for derived-id types, every backup row's id is recomputed with its `DerivedIdRule` from its parts after the remap of their refs (so the equipment and plates of a remapped gym, or the notes of a remapped exercise, follow it). If the resulting id is an uploaded local tombstone (only possible when such a row was tombstoned on its own by a future feature or another client), the row is skipped and counted as not restored (assumed). An unuploaded one is revived in place.
3. **Rows.** Stream the cache file again. For each row, apply the remap to its id and to every `ref` field. Singleton rows target the live local singleton's id. Then:

| Local row with that id | Action |
|---|---|
| none | insert. `created_at` from the backup. Every field from the backup. `<field>_changed_at = T`, or 0 when the backup row is `pristine`. A field missing from an older backup takes the column's SQL default with change time 0. `local_revision = 1`, `synced_revision = 0` |
| live, all change times 0, values equal to a `pristine` backup row | no write (stays pristine, sync D10) |
| live, any other case | every field in the backup is set to the backup's value with `<field>_changed_at = stamp(previous, T)`, also when the value is equal (the restore must win, D8). Missing fields keep their local value. `created_at` stays. `updated_at` recomputed, `local_revision + 1` |
| unuploaded tombstone | as "live, any other case", and `deleted_at` is cleared (revive) |
| uploaded tombstone | cannot occur after step 2 |

The final id joins a "restored" id set.

4. **Removals.** For each registered non-singleton type, iterate the live local rows (keyset paging). A row not in the restored set is tombstoned with the convention's delete (`deleted_at = stamp(updated_at, T)`), with two exceptions:
   - a row with a non-null `default_key` that is not listed in the backup's `deletedDefault` elements is newer than the backup and is kept. Local defaults listed as deleted are tombstoned;
   - a **derived-id row is never tombstoned on its own** (gyms D3). It is tombstoned only when an owner named by its `DerivedIdRule` is tombstoned by this restore (the convention's parent rule). Otherwise it gets its rule's removal edit stamped `T` (a field change, so it can be added again on any device), or, for types without a removal field, it is kept unchanged (assumed).
5. **Commit.** Room's invalidation tracker notifies every observing screen. Derived values recompute from the restored facts in their owners. No DataStore value changes. After the commit `BackupJobs` calls `ActiveWorkoutStore.reload()` (**adds to `workout-logging`**: re-runs the store's existing process-start rehydration), so a workout that was in progress in the backup and owned by this install (`owner_install_id` equals this `InstallId`) is this device's active workout again. One owned by another install shows as in progress with Continue here (workout-logging D9) (assumed).

**`DerivedIdRule` (`backup.data`, one entry per derived-id type):** the parts in `DefaultIds.derived` order, the owner refs, and the removal edit.

| Type | Id parts | Owners | Not in the backup, owners kept |
|---|---|---|---|
| `gym_equipment` | `gym_id`, `equipment_id` | `gym_id` | `available = false` |
| `gym_plate` | `gym_id`, `weight_kg` in whole grams | `gym_id` | `pairs = 0` |
| `machine_setting_note` | `exercise_id`, `gym_id` | `exercise_id`, `gym_id` | kept (no removal field) |
| `achievement` | `goal_id` | `goal_id` | kept (facts once earned, goals-achievements D8) |

A Konsist rule (D14) requires a rule for every `kind` passed to `DefaultIds.derived`, so a later derived-id type cannot be restored as if its id were random.

- **Generic writes.** All reads and writes go through `SyncRowStore`, which this change extends (**adds to `sync`**: snapshot paging, tombstone id queries with their upload state, the forced restore write with no-op detection skipped, revive, removal edit and tombstone helpers), so sync's rule that raw SQL over registered tables lives only in `SyncRowStore` (sync D17) holds unchanged. Table and column names come only from `SyncRegistry`, never from the file, and every value is a bound parameter. `updated_at`, `local_revision` and the stamps use the convention helpers in `data.sync`.
- **All or nothing.** Any exception rolls back. A process kill rolls back by SQLite atomicity. The result is `RestoreFailed` and the device is unchanged.
- **Concurrent writes.** Other writers (sync batches, feature saves) wait for the write lock and commit after the restore. Their changes then apply on top, as the spec requires. A sync acknowledgement that arrives after the restore finds newer local times and keeps the row dirty (sync D8).
- **Ordering.** Parents and children may appear in any registry order. No foreign keys exist (convention), so insertion order does not matter.

Alternatives considered: wiping all tables and inserting the backup (simpler, but signed in it would neither delete removed items from the account nor win over cloud values, and it would drop sync state); new ids for every restored row (no tombstone problem, but every restore would duplicate the user's items on other devices and break deterministic default ids); chunked transactions with a staging table (bounded transaction time, but needs a non-synced table, a migration and a resume protocol, for a 30 s worst case that one transaction meets).

### D8. Sync interaction

- No sync protocol or engine change (only the `SyncRowStore` helpers of D7). Restored and tombstoned rows are dirty (`local_revision > synced_revision`), so `SyncTriggers` schedules a run after the transaction, and the engine uploads them in pages (sync D12), continuing across runs if the 8-minute budget is reached. The restore's own tombstones pass through the undo hold like any delete, so they upload about 10 s later. No undo is offered for them.
- **Restored values win.** Every restored field carries `T`, later than every change this device knew of. On the server a field wins only with a strictly greater time (sync D7), so the restore wins over the account's older values. An edit made on another device after `T` wins over the restore, as with any edit.
- **Removed items** are tombstones and delete wins, so they leave the account and the other devices.
- **Pristine defaults** keep change time 0 and are not uploaded.
- **Revived items.** An item whose deletion never reached the account is revived under its own id, so the server sees an ordinary edit of a live row and other devices keep one copy. An item whose deletion was uploaded got a new id in D7 step 2, so it is a new row to the server and is not swallowed by the final tombstone.
- **Derived-id rows** keep their deterministic identity. Removal is a field edit, so equipment or a plate removed by a restore can be added again on any device, and tombstones only arrive together with their gym, goal or exercise.
- **Known gap.** A row this device has live, or as an unuploaded tombstone, but the server already has as a tombstone (deleted on another device and not yet pulled, or an upload whose acknowledgement had not arrived) is pushed with `T`, and the server keeps the tombstone (sync D7). The device then receives the tombstone. Restoring the same backup again remaps it (it is now an uploaded local tombstone), so it comes back. This is the spec's "restoring again brings it back" behaviour (Risks).
- **Signed out.** Nothing syncs. If the user later signs in, `sign-in`'s rules apply to the restored data like any local data.

### D9. Jobs, state and lifetime (`BackupJobs`)

- `BackupJobs` is an application singleton that runs **at most one export or restore write at a time** on the application scope and exposes `StateFlow<BackupJobState>`: `Idle`, `Exporting(done, total, origin)`, `Exported(origin, delivery)`, `ExportFailed(error)`, `Restoring(done, total)`, `Restored(count, skipped, signedIn)`, `RestoreFailed`. `origin` is `BackupScreen`, `RestorePreview` (back up first) or `SignInPrompt`. A second start while a job runs is refused (the UI disables the actions).
- **Checking** a file for restore runs in `RestoreViewModel`'s scope, so leaving the screen cancels it. **Writing** runs in `BackupJobs`, so leaving the screen cannot cut it short.
- **Process death.** The restore preview recovers from the cache file in `SavedStateHandle` by re-running the check (portable-format D7 pattern). A running export or restore is lost: the export target is cleaned up (D5) and the restore transaction rolls back. The screens then show their idle states.
- Progress is published at most every 100 ms and shown only after 200 ms (assumed), so quick jobs never flash an indicator.

### D10. Screens

- **Profile Data section** (`profile.ui`): rows "Back up data" and "Restore from backup" with `DenzIcons` icons, next to portable-format's "Import from file". The placeholder line from local-user-settings is removed.
- **Backup screen** (`BackupRoute`, level 3 destination in the Profile graph): a short "what is included" paragraph, the sensitive-data warning as a `StatusIcon` warning row with text (TalkBack order before the actions), and a `PinnedActionBar` with Save (primary) and Share (secondary). During export: a linear progress indicator with "N of M items" and a Cancel action. Results show as status rows ("Backup saved", "Backup ready to share", or the error with Try again).
- **Restore screen** (`RestoreRoute`, level 3): states `Picking` → `Checking(progress)` → `Refused(error)` | `Preview` → `Restoring(progress)` → `Restored` | `Failed`.
  - The preview is a `LazyColumn` with the backup date (regional format through `domain.format`) and app version, count rows per category, the replace statement, the "Back up current data first" row, and the acknowledgement checkbox row (whole row toggles, at least 48 dp). The `PinnedActionBar` holds Restore in error colours (branding.md `error`/`onError`), disabled until the box is checked.
  - The acknowledgement and the signed-in wording live in `RestoreUiState`. Like account-deletion's acknowledgement (its D9), it is kept across rotation and reset on each new entry to the preview, after "Back up current data first" returns, and after the preview is recovered from process death. Signed in, the text names the account and other devices.
  - This follows account-deletion's acknowledgement pattern: no dialog, no typed word, no hold-to-confirm.
- **Preview categories** (`backup.ui`): a fixed map from type code to a plural string resource for workouts (`workout_log`), programs (`program`), custom exercises (`exercise` rows without `default_key`), gyms (`gym`), body metric entries (`body_metric_entry`, body-metrics D13) and goals (`goal`, goals-achievements D3). All other rows (including `achievement`, plan children, schedule decisions and default items) count as "other items". Unknown future types land in "other items" automatically. A unit test fails if a mapped code is missing from `SyncRegistry`.
- **Workout guard:** "Restore from backup" with an active workout shows a `DetailPopup` message with no picker.
- All text is in string resources. Layouts hold at 200% font scale, content width is capped on tablets (local-user-settings D10), and Roborazzi covers every state.

### D11. Sign-in prompt integration

- The `AskCloudOrStay` prompt fills sign-in's empty hook (sign-in D8): its conflict `AlertDialog` in Profile (sign-in D14) renders a third stacked action, "Export local data first", only for that prompt (not for `AskUseOtherAccountData`).
- Tapping it launches `CreateDocument` from the Profile host and starts `BackupJobs.export(origin = SignInPrompt)`. The system save dialog does not dismiss the prompt: the dialog stays in `ProfileUiState` while it is open and is shown again when it returns. While the job runs, the prompt shows an inline progress line and "Use my cloud data (local data will be lost)" is disabled. "Stay signed out", and back or outside tap, which sign-in counts as "Stay signed out", stay available and do not cancel the export (assumed); the export then finishes with the result on the backup screen. On success the prompt shows "Backup saved" and both choices, neither preselected. On cancel or failure it shows the prompt unchanged or with the error line.
- `Deciding` stays in memory as sign-in defines it. If the process dies while the save dialog is open, the app is signed out as sign-in specifies, and the export target is cleaned up (D5).
- sign-in's scenario "Export option hidden" no longer applies once this change ships. This design changes the rendering rule in sign-in's prompt code and its tests, while `authentication`'s spec is updated when the changes are archived (Risks).

### D12. Recognising a backup in shared-file import

`PortableReader` (portable-format D4) runs `BackupSniffer` on the first bytes before deciding `TooLarge`: after optional whitespace and BOM, `[`, `{`, `"header"`, `{`, `"format"`, `:`, `"denz.backup"` (whitespace-tolerant). A match returns the new `PortableError.IsBackup`, whose message points to Profile > Restore from backup. Nothing else in the shared import changes, and restore is never started from an intent.

### D13. Android system backup guard

app-shell D11 already sets `allowBackup=false` and data-extraction rules excluding all domains for cloud backup and device transfer. This change adds a merged-manifest test in `quickCheck` that fails if `allowBackup` becomes true, if the rules stop excluding any domain, or if a library manifest re-enables backup.

### D14. Konsist and checks added

| Rule | Purpose |
|---|---|
| `backup.format` imports no Android, AndroidX, Room, Compose, `backup.data` or `backup.ui`; from `data.sync` only the registry model | pure format |
| `Json {` configuration in `backup..` only in `BackupJson`; the experimental streaming opt-in only there | one strict configuration |
| `ContentResolver.openInputStream`/`openOutputStream` in `backup..` only in `BackupFileIo` | one bounded I/O path |
| No raw SQL in `backup..`: registered tables are read and written only through `SyncRowStore` (sync D17 rule unchanged) | names from the registry, bound values |
| Every `kind` passed to `DefaultIds.derived` has a `DerivedIdRule` | derived-id rows are restored by identity rule, never as random ids (D7) |
| `RestoreWriter` is called only by `BackupJobs`, and `BackupJobs.restore` only by `RestoreViewModel` | restore only from the user's action |
| No `android.util.Log` or `println` in `backup..` | no personal data in logs |
| `java.io.File` construction in `backup..` only in `BackupCache` and `BackupExporter` | no path from input |

Plus the D13 manifest test and the D15 registry coverage test.

### D15. Testing approach

| Area (spec requirement) | Test type | Runs in |
|---|---|---|
| `FieldValueCodec` for every kind and limit, header gate, element structure and order, ids and `self`, `pristine` rule, deleted defaults, file name, `BackupSniffer`, version gate | Pure JUnit with hostile fixtures (300 MiB stream, depth 10,000, 100,000-character token, duplicate keys, NaN, unknown type and field, wrong kind, duplicate ids, two singletons, v4 id as deleted default, cut-off file) | quickCheck |
| **Registry coverage round trip**: a generator builds rows for every registered type from its `FieldSpec`s (nulls, boundaries, unknown codes), exports, restores into an empty database and compares every field. A newly registered type is covered without new test code | Robolectric + in-memory Room | quickCheck |
| Format contract: export of a fixed dataset equals committed golden bytes under da-DK and en-US with a fixed clock; committed V1 fixture backups restore in every later version; privacy test (no device preferences, account data, sync tables, change times, revisions or tombstones beyond deleted default ids) | JVM tests on fixtures and goldens | quickCheck |
| `RestoreWriter` cases of D7 (insert, pristine skip, forced overwrite, missing fields, removals, newer and deleted defaults, singletons, revive in place of unuploaded tombstones including defaults, remap of uploaded tombstones with ids and refs, derived-id recomputation for a remapped gym, exercise and goal, derived-id removal edits with no child tombstoned on its own, kept achievements and notes, derived-id skip), the identity checks of D6, all-or-nothing with injected failure, active workout guard inside the transaction, `ActiveWorkoutStore.reload()` after commit for a backup made during a workout, a concurrent write waiting and applying after | Robolectric + in-memory Room, fake `Clock`/`IdGenerator`/`InstallId` | quickCheck |
| Kill during restore and export (target cleanup, cache cleanup) | Robolectric with a file-backed database and a fake document provider | quickCheck |
| Sync after restore: restored values win over the other device's older edits, removals propagate, pristine defaults not uploaded, revived items survive without duplicates (unuploaded and uploaded deletions), a plate removed by the restore added again on the other device, the known gap and its second-restore fix | sync's two-device harness (`FakeSyncServer`) | quickCheck |
| ViewModels: states, 200 ms progress delay, cancel, preview recovery from cache, acknowledgement reset, sign-in prompt with export running | JUnit + coroutines-test + Turbine | quickCheck |
| Screens: backup (idle, progress, results), restore (checking, refused kinds, preview signed in/out, progress, done), prompt with three options, Profile rows; light/dark, phone/tablet, 200% | Compose UI tests on Robolectric + Roborazzi with ATF checks | quickCheck |
| `CreateDocument`/`OpenDocument`/share intents, persistable permission, `deleteDocument` on failure, merged-manifest backup rules | Instrumented Espresso-Intents with a test `DocumentsProvider` | `connectedCheck` |
| Journey: offline, signed out → log a workout → back up to Downloads → log another workout → restore → only the first workout remains; open the backup from Files → told to use Restore | Maestro flow (smoke tag), StrictMode clean | CI `android-device` |
| Performance: generated ten-year dataset (70,000 rows) export, check and write timing with generous bounds; a nightly macrobenchmark measuring frame timing while scrolling during an export | JVM timing tests / Macrobenchmark | quickCheck / nightly |

## Performance

- **Main-thread impact:**
  - None of snapshot reads, encoding, copying, scanning, decoding, validation, the restore transaction or cleanup runs on the main thread (IO and Default dispatchers, Room's executors). StrictMode stays clean in the Maestro flow.
  - The main thread only renders `UiState` from `BackupJobs` progress, published at most every 100 ms and shown after 200 ms.
  - Export uses a read transaction, so other features keep writing under WAL. During a restore write, other writes wait for the lock. They are already off the main thread and optimistic in the UI, so nothing blocks. The active-workout guard keeps the workout writer out of this window.
  - Startup: `PendingTargetCleanup` runs in the background after the first frame and does nothing when no key or cache file exists.
- **Memory:** streaming in both directions. Held at once: one page of 500 rows, one element, 64 KiB buffers, and the id sets (about 2 MB for 70,000 rows, at most about 64 MB at the 2,000,000-element limit).
- **Expected latency (assumed targets, S26 Ultra, 70,000 rows, about 30 MB):**
  - Export with completeness check: under 15 s (write about 5 s, check about 5 s, copy under 1 s).
  - Check and preview of the same file: under 15 s.
  - Restore transaction: under 30 s (about 70,000 upserts plus removals). Typical one-year backups: a few seconds.
  - Sync after a signed-in restore: about 2,400 push requests in the background over one or more runs (sync D12 budget), no UI impact.
- **How measured:** JVM timing tests on the generated ten-year dataset (generous bounds against flakiness), the nightly macrobenchmark with frame timing during an export, the baseline profile journey extended with the backup and restore screens, the Compose stability check covering the new `UiState` classes, and StrictMode in the Maestro flow.

## Security

- **Secretless:** confirmed. No keys, tokens, endpoints, permissions or CI secrets. No exception is requested.
- **Assets:** the complete personal and health data set (confidentiality once it leaves the app as a file), the device's data (integrity: a hostile or wrong file must not corrupt it), the account's data on all devices when signed in (integrity, through sync), and the app process (availability).
- **Trust boundaries:** (1) backup files chosen in the system picker, fully untrusted, including provider metadata; (2) the document providers that receive exports; (3) apps that receive a shared backup; (4) data read back from Room for export (already validated by its writers and sync).
- **Data at rest:**
  - The backup is **unencrypted JSON** (assumed decision). The export screen warns about this, and the file is written only where the user chooses. Password-based encryption (platform `javax.crypto`, AES-GCM with a PBKDF2 or similar key, no new dependency) is the future option, **flagged for the step-0 security review** together with body-metrics' sensitive-data position.
  - Temporary files are app-private cache, deleted after use and at the next start. Shared backups sit in `cache/share/` with a per-intent read grant until portable-format's 24 h cleanup.
  - Android system backup stays off and is now test-guarded (D13).
- **Data in transit:** none by this feature. Restored data reaches the cloud only through sync's TLS to the user's own partition.
- **Authn/authz:** unchanged. A restore while signed in replaces the account's data, which the acknowledgement states. A backup from another person or account becomes this account's data. That is the user's explicit choice.
- **Threat model for backup files:**

| Threat | Example | Defence |
|---|---|---|
| Size bomb | endless or 10 GB stream | copy stops at 256 MiB; element and token caps; no decompression |
| Structure bombs | deep nesting, huge tokens, duplicate keys, NaN | incremental pre-scan before decoding (depth 4, 32,768-character tokens, duplicates refused) |
| Type confusion | objects as field values, unknown members | strict decode, fields decode as primitives only, every field checked against its registry kind |
| SQL injection | type or field names crafted as SQL | names only from `SyncRegistry` after lookup, values bound as parameters |
| Identity abuse | `self` on a non-singleton, crafted v5 ids, deleted-default ids for custom rows, a derived row under a foreign id | id rules per D3; default and derived ids must match their key or `DerivedIdRule` (D6); deleted defaults only tombstone live local rows with a `default_key` |
| Planted defaults | a file marks a modified row `pristine` | allowed only on rows with `default_key`; affects only the user's own data |
| Drive-by restore | a file opened from another app | restore only from the in-app picker after preview and acknowledgement; intents get `IsBackup` |
| Partial corruption | failure or kill while writing | one transaction, rollback; refused files never reach the writer |
| Privacy leak in export | device or account data in the file | registry-only read, privacy test, account and device stores never read |
| Exposure of shared copies | another app reading the share cache | per-intent grant only; app-private cache; 24 h cleanup |
| Logs | file content, names, counts in logcat | no logging in `backup..` (Konsist) |

- **Attack surface:** no new exported components, intent filters or permissions. Persistable URI permissions are held only for the duration of an export. The step-0 security review should include the backup format, the unencrypted-file decision and the restore path.

## Cost

No cost impact. No Azure resource or paid service is added. A signed-in restore of ten years of data uploads about 70,000 rows once through the existing sync: about 2,400 Function executions (within the monthly free grant) and about 210,000 table operations at about $0.00036 per 10,000 transactions, below $0.01 per restore, inside the approved dev estimate (< $1/month, azure-foundation). Pricing sources: https://azure.microsoft.com/pricing/details/functions/ and https://azure.microsoft.com/pricing/details/storage/tables/. Cheaper alternatives are not applicable.

## Risks / Trade-offs

- [An unencrypted file with health data can end up in an unsafe place] → Warning on the export screen, user-chosen location only, flagged for the security review with password encryption as the planned option.
- [An item deleted on another device and not yet pulled is deleted again after a restore] → Accepted as the delete-wins policy. A second restore brings it back (D8). Open question: sync first when online.
- [The restore transaction holds the write lock up to about 30 s on very large histories] → Other writes wait off the main thread and apply after it. The workout writer is excluded by the guard. Limits cap the worst case.
- [Forced stamps make every restored row upload, about 2,400 requests for ten years] → One-time, background, within the sync run budget and cost (Cost). Pristine defaults are excluded.
- [A later change alters a field's meaning without a backup migration] → Version rules in D3 are binding. The committed fixtures and the round-trip test catch most breaks, and the rule is recorded for later changes.
- [Derived-id rows that cannot be restored because their own id is an uploaded tombstone] → Only possible from a future delete feature or another client (gyms D3 and goals-achievements D8 never tombstone them alone). Counted and shown as "not restored" in the result.
- [Achievements and machine setting notes made after the backup survive a restore] → Deliberate: tombstoning them on their own would block them forever under final tombstones (an achieved goal could never be achieved again). Achievements are facts once earned (brief). Recorded as assumed.
- [A workout in progress on another device that is not in the backup is removed by a signed-in restore] → It is part of the account's data that the acknowledgement says is replaced. The local guard covers only this device's own workout.
- [An undo prompt from another screen still showing after a restore] → app-shell undo prompts live in their screen's UiState for about 10 s, and reaching Restore, checking a file and acknowledging takes longer in practice. An undo of a revived row writes ordinary stamped fields, so it cannot break sync. Accepted.
- [kotlinx.serialization's streaming APIs are experimental] → The opt-in is isolated in `BackupJson`, the version is pinned, and the golden and fixture tests catch behaviour changes on upgrade.
- [Room's reader-connection API is not available in the pinned version] → Fallback: per-table keyset pages without a cross-table snapshot, plus a check that no registered table changed during the export (table-wide maximum `updated_at` before and after), with one automatic retry (assumed).
- [A backup made by a newer app with default items this app does not ship] → They are restored as rows with their `default_key`, behave like the other defaults and stay unknown to this bundle. Harmless.
- [A backup from another account restored while signed in replaces that account's data] → Stated in the acknowledgement. Intended.
- [sign-in's "Export option hidden" scenario becomes outdated] → This change updates the prompt code and tests, and the `authentication` spec text is aligned when sign-in and this change are archived (noted in the PR).
- Trade-off: replace-only restore is simpler and predictable, but a user who wants to add an old backup's items to current data cannot. Merge stays a non-goal.

## Migration Plan

- No database schema change. One device-local DataStore key (`pending_backup_target`) is added with no default value.
- portable-format's `PreScanner` becomes incremental with caller-supplied limits if it is not already (its tests unchanged), and `PortableReader` gains the `IsBackup` result.
- sync's `SyncRowStore` gains the D7 helpers (adds to `sync`; no protocol, contract or registry change). workout-logging's `ActiveWorkoutStore` gains `reload()` (adds to `workout-logging`).
- sign-in's prompt renders the export option, and its tests are updated in the same PR.
- Rollout: the existing required checks (`android-quick`, `android-assemble`, `android-device`). No backend or infrastructure checks are affected and no new required check is added.
- Rollback: revert the PR. Backups already made stay valid files for a later version that brings the feature back. No stored data changes, and the DataStore key is ignored by older builds.

## Open Questions

- Password-protected backups: planned as a future option, decided by the step-0 security review.
- Whether a signed-in, online restore should first run one sync to narrow the "deleted elsewhere, not yet pulled" gap. It does not now (assumed, keeps restore offline-equal).
- Whether "Back up current data first" should also be offered on sign-out with wipe and on account deletion with Remove. Not now (proposal non-goal).
- Limit values, the timing targets and the preview categories are assumed and can be tuned without changing the approach.

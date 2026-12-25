# Design

## Context

This change builds on four archived changes and reuses their decisions without redefining them:
- `app-shell`: navigation scaffold (bottom bar / rail), `DenzScaffold`, `StatusIcon`/`StatusPill`, `DetailPopup` (rich tooltip or bottom sheet), `DenzIcons`, string-resource and plurals discipline, Konsist rules (D18), `quickCheck` (D19), StrictMode (D21), the Maestro smoke flow (D22), benchmarks (D23) and the CI jobs `android-quick`, `android-assemble`, `android-device`.
- `local-user-settings`: Hilt modules (D9), `DenzDatabase` and migrations (D4), and the **sync-ready entity convention** (D3): UUID `id`, `created_at`, `updated_at`, `deleted_at` tombstones, `local_revision`/`synced_revision` dirty tracking, one column per field with `<field>_changed_at`, and the monotonic stamp `stamp(previous, now) = max(now, previous + 1 ms)`. Also the schema convention test with its (empty) allowlist of non-synced tables, and `user_profile` and `user_preferences` as singletons (D6).
- `azure-foundation`: `func-denz-dev-swc` on Flex Consumption, `stdenzdevswc` with Entra-only access, the backend identity with Storage Table Data Contributor, `TableServiceClientFactory` (D8), the OpenAPI generation and `backend-contract` gate (D9), `mock_provider` tests (D10), the workflows (D12) and the deploy smoke (D13).
- `sign-in`: `AccountRepository` and `AccountState` (D7), the first-sign-in rules (D8), `LocalDataDetector` and `LocalDataWiper` (D9), the shared OkHttp/Retrofit setup and `NetworkMonitor` (D10), default-deny auth middleware with `DenzUser(ObjectId, TenantId)` (D11), and the `ICloudDataProbe` seam for "who am I" (D11/D12), which this change implements.

Constraints that shape this design:
- **Owner decisions** (brief section 0): the server merges per field (last write wins) with ETag optimistic concurrency on Table Storage. Retrofit + OkHttp + kotlinx.serialization are approved. The API contract is OpenAPI with a generated Kotlin client. The dev cost estimate (< $1/month) is approved.
- **Table Storage limits** that bound the protocol: entity at most 1 MiB and 252 custom properties, string property at most 64 KiB, an entity group transaction (EGT) at most 100 operations and 4 MiB within one partition, and no secondary indexes or server-side ordering other than PartitionKey + RowKey.
- **Default content** (`exercise-master-data` D4): default items have deterministic name-based ids and field change time 0, so the same default has the same identity on every device. That change expects an entity type registry with codes such as `muscle_group` and a two-device test harness from this change.
- **Two existing synced types**: `user_profile` (`display_name`) and `user_preferences` (`weight_unit`, `distance_unit`), both singletons created automatically by `ensureLocalUser()`, which stamps every field's change time with the creation time.

See proposal.md (Why) for motivation and `specs/data-sync` for the required behaviour.

## Goals / Non-Goals

**Goals:**
- One sync mechanism that every later change joins by adding a registry entry and a contract entry, with machine checks that fail when a stored fact type or field is not registered (D4, D17).
- Correct concurrent behaviour by construction: per-field last-write-wins, delete wins, causality across devices despite clock skew, and idempotent retries with no idempotency-key store (D7, D9).
- Commit-ordered, gap-free incremental pull from Table Storage at O(changes) cost (D6, D8).
- No change to the sync-ready entity convention's columns, so existing and later tables need no sync-specific migration (D9, D10).
- Zero main-thread work and no added startup work (Performance).

**Non-Goals:**
- No per-type DAOs or mapping classes for sync. One generic row store reads and writes registered tables by their declared columns (D4).
- No idempotency-key or request-log table on the server. Merge idempotence covers retries (D7).
- No tombstone purge on server or device in this change (D11).
- No per-user rate limiting beyond authentication, the request limits and Flex's instance cap (Security).
- No expedited work, foreground service or exact alarms for sync.
- No real-account automated cloud test in CI (would need a stored user secret). The owner checkpoint covers it.

## Decisions

### D1. Dependencies and lean-architecture justification

| Dependency | Scope | Why it is needed | Status |
|---|---|---|---|
| `androidx.work:work-runtime-ktx` | app | background sync that survives process death, with constraints, backoff, unique work and periodic work | Platform (Jetpack, binding stack) |
| `androidx.work:work-testing` | test | `TestDriver` / `WorkManagerTestInitHelper` for scheduling tests | Platform |
| `androidx.hilt:hilt-work` + `androidx.hilt:hilt-compiler` (KSP) | app | `@HiltWorker` constructor injection into `SyncWorker` | Platform (Jetpack) |
| Retrofit, OkHttp, `converter-kotlinx-serialization`, `mockwebserver` | app / test | sync API calls and client tests. Already added by `sign-in` | Approved (brief) |
| OpenAPI Generator Gradle plugin (`org.openapi.generator`, Apache-2.0, pinned) | build only | generates the Kotlin Retrofit client and models (kotlinx.serialization) from `backend/openapi/denz-api.json` into the build directory | **Approved by the owner, 2026-12-24** (build-time tool, no runtime code of its own). Fallback in D16 |
| `Azure.Data.Tables`, `System.Text.Json`, `System.Security.Cryptography` | backend | table access with ETags and transactions, strict JSON, registry hash | Binding stack / BCL |

Deliberately not added:
- property-testing libraries (Kotest property, jqwik, FsCheck). Hand-written seeded generators are enough (D18). Adding one would need owner approval.
- Ktor, Room's paging or any sync framework (for example Couchbase/Realm sync): off the binding stack and not approved.
- `Microsoft.Extensions.Azure`: one client from the existing factory is enough.

### D2. Architecture overview

```
Android app
  any feature write ──> Room (synced tables, sync-ready convention)
                          │ dirty count Flow (local_revision > synced_revision)
  sync.data.SyncTriggers ─┘ debounce 5 s ─> SyncScheduler ─> WorkManager unique work "sync"
     app start, sign-in, network return, periodic 6 h ─────────────┘
  SyncWorker (@HiltWorker, IO) ─> SyncEngine
     │  gate:  AccountRepository.syncAccount()     (link + pending removal, D12)
     │  token: AccountRepository.silentToken()     (sign-in)
     │  rows:  data.sync.SyncRowStore (generic SQL over SyncRegistry)
     │  merge: data.sync.SyncMerge (pure, same rules as server)
     │  state: sync_state, sync_rejection (device-local Room tables)
     v  generated Retrofit client (SyncApi), OkHttp, TLS
  sync.data: SyncStatusRules (pure) ─> SyncStatusRepository
     ├─ sync.ui: Profile header line, error details
     └─ MainActivity ─> navigation: Profile nav dot

func-denz-dev-swc (default-deny auth, DenzUser from token)
  POST /api/sync/push  -> SyncValidator -> SyncMerge -> UserPartitionStore (ETag + EGT)
  GET  /api/sync/pull  -> UserPartitionStore (change-entry range query)
  GET  /api/me         -> TableCloudDataProbe (replaces NoCloudDataProbe)
        │ managed identity (existing role)
        v
  stdenzdevswc / table "userdata": PartitionKey = oid
     <type>|<id>              data rows (merge target)
     ~c|<seq>|<type>|<id>     change entries (pull index, merged snapshot)
     ~meta                    per-user sequence counter (ETag-serialised)
```

### D3. Package layout additions

```
dk.rohden.denz.data.sync     (exists) + SyncRegistry, SyncEntityType, FieldSpec/FieldKind,
                             SyncRow (wire-neutral row), SyncMerge (pure), WireTimes (D10),
                             SyncRowStore (generic SQL over registered tables)
dk.rohden.denz.sync.data     SyncEngine, SyncWorker, SyncScheduler, SyncTriggers,
                             SyncStateDao + entities (sync_state, sync_rejection),
                             SyncStatusRules (pure), SyncStatusRepository,
                             SyncApiFactory (generated client + auth interceptor)
dk.rohden.denz.sync.ui       SyncStatusLine, SyncErrorDetails, relative-time formatting
dk.rohden.denz.data.api      generated client (build/openapi-client, D16)
dk.rohden.denz.di            bindings for SyncApi and AccountApi (AuthModule and FakeAuthModule)
backend/src/Denz.Api/Sync    PushFunction, PullFunction, SyncTypeRegistry, SyncValidator,
                             SyncMerge (pure), UserPartitionStore
backend/src/Denz.Api/Me      TableCloudDataProbe
backend/contracts            sync-types.json (type allowlist), merge-vectors.json (shared test vectors)
```

The registry and merge live in the shared `data.sync` package next to the convention helpers, because every feature's tables are registered there. The engine and status UI are a feature (`sync`) in the usual `data`/`ui` split. The status rules sit in `sync.data`, because `SyncStatusRepository` applies them and a data package may not import a `ui` package. `backend/contracts/` holds files read by both the backend and Android tests, following `sign-in`'s pattern of Android tests reading `backend/openapi/`.

### D4. Entity type registry (the plug-in point)

Every synced table is described once on each side, and both descriptions are checked against each other and against the database schema.

**Android** (`SyncRegistry`, an explicit ordered list in `data.sync`; each later change appends its entries):

| Property | Meaning |
|---|---|
| `code` | stable wire type code, lowercase `[a-z_]{1,40}`, equal to the table name (assumed rule; for example `user_profile`, `muscle_group`) |
| `table` | Room table name |
| `singleton` | one row per account. The wire id is the fixed value `self` (D10) |
| `fields` | for each field: column name (= wire name), kind, nullable, limits (below) |

Field kinds and their Room column, wire JSON and Table property types:

| Kind | Room | Wire | Table property | Limits |
|---|---|---|---|---|
| `text` | TEXT | string | String | `maxLength` in Unicode code points (≤ 2,000 hard cap), no control characters |
| `code` | TEXT | string | String | `[a-z0-9_]{1,32}`. Unknown codes are accepted and preserved (forward compatibility) |
| `ref` | TEXT | string | String | lowercase UUID |
| `integer` | INTEGER | number | Int64 | `min`/`max` |
| `real` | REAL | number | Double | finite, `min`/`max` |
| `boolean` | INTEGER 0/1 | boolean | Boolean | |
| `instant` | INTEGER (epoch ms) | number | Int64 | ≥ 0 |

Registrations in this change:

| Code | Singleton | Fields |
|---|---|---|
| `user_profile` | yes | `display_name` text, nullable, max 40 |
| `user_preferences` | yes | `weight_unit` code, `distance_unit` code |

**Contract** (`backend/contracts/sync-types.json`): the same declarations as data. The backend loads it as an embedded resource and uses it as its allowlist (`SyncTypeRegistry`). The registry version is the SHA-256 of the file's canonical form. The Android registry computes the same hash over its own declarations.

**Machine checks** (all in `quickCheck` or `dotnet test backend`):
1. Schema ↔ registry: every table in the latest exported Room schema that is not on the non-synced allowlist has exactly one registry entry, and the entry's fields equal the table's `<field>` columns that have a `<field>_changed_at`, with matching SQLite types and nullability. A later change that adds a table or field without registering it fails, naming it.
2. Registry ↔ contract: the Kotlin registry equals `sync-types.json` field by field, and the hashes match.
3. Limits: at most 100 fields per type (so values + times + meta stay under 252 properties), and the worst-case serialised row size from the declared limits is at most 32 KiB.
4. Backend: generic xUnit + Azurite tests iterate over every type in `sync-types.json` (round trip, limits, unknown field), so a later change gets backend coverage without writing backend code.

The non-synced allowlist gains `sync_state` and `sync_rejection` (D12), justified here as device-local bookkeeping. The tombstone rule for `@Query` reads the same allowlist (D17).

A later change plugs in by: following the convention for its table, appending a `SyncRegistry` entry, adding the same entry to `sync-types.json`, and using the two-device harness (D18) for its sync scenarios. Nothing else in the engine or backend changes.

Alternatives considered:
- Per-type Kotlin mappers and DAO methods: more code per change and no automatic completeness. Rejected.
- Hilt multibinding of registrations: hides the list and adds indirection. An explicit list is checked by test 1 anyway. Rejected.
- Generating the Kotlin registry from the JSON: an extra Gradle code generator for two to twenty entries. Rejected in favour of the equality test.

### D5. Wire format

One row on the wire:

| Member | Content |
|---|---|
| `type` | registry code |
| `id` | lowercase UUID, or `self` for singleton types |
| `createdAt` | epoch ms |
| `deletedAt` | epoch ms or null |
| `fields` | object: field name → `{ "v": <JSON scalar or null>, "t": <epoch ms change time> }` |

- `updated_at`, `local_revision` and `synced_revision` never travel (local bookkeeping, derived).
- Requests and responses are strict JSON: unknown top-level members are refused with 400. Unknown fields inside a known type are refused per row (D7), so they never silently disappear.
- Clients ignore fields and types they do not know in pull responses (D8, D12).
- All numbers are region-neutral JSON numbers. Times are UTC epoch milliseconds.

### D6. Table layout (`userdata`)

One table `userdata` (assumed name) in `stdenzdevswc`, created through the management plane by `infra/bootstrap` like `health`. The existing backend role covers the table. CI gains no storage management or data access. PartitionKey is always the token's `oid` (D7), never a request value.

| RowKey | Kind | Properties |
|---|---|---|
| `<type>|<id>` | data row, the merge target | `type`, `id`, `created_at`, `deleted_at` (absent = live), `del` (bool), `seq`, and per field `<field>` (absent = null) + `<field>_changed_at` |
| `~c|<seq:D19>|<type>|<id>` | change entry, the pull index | same properties as the data row: the merged snapshot at `seq` |
| `~meta` | per-user counter | `seq` (Int64, last committed sequence number) |

- Type codes are lowercase letters and underscores and ids are UUIDs or `self`, so RowKeys never contain characters Table Storage forbids (`/ \ # ?`, control characters). `~` sorts after all type codes, so data rows, change entries and the counter occupy separate RowKey ranges.
- Exactly one change entry exists per data row: writing a row inserts the new entry and deletes the previous one (`~c|<old seq>|…`) in the same transaction. Pull therefore returns each item at most once per cursor range, with its latest state.
- Change entries carry the full merged snapshot, so a pull page is one range query with no point reads. Storage doubles for synced data (KiB per user), which is accepted for O(changes) pulls.
- Tombstones (data row and change entry) keep only `type`, `id`, `created_at`, `deleted_at`, `del` and `seq`. All field properties are removed (D11).

Alternatives considered:
- Pull by the service `Timestamp` property: no commit ordering across concurrent writers, so a pull can skip a slower transaction's rows. Rejected.
- Pull by a filtered scan on a `seq` property: correct with the counter, but every pull scans the whole partition (about 2,000 entities/s per partition target), so cost and latency grow with history. Rejected.
- A change entry holding only a pointer: needs one point read per item. Rejected for latency.
- One table per entity type: no cross-type transactions and more Terraform. Rejected.

### D7. Push and server-side merge

`POST /api/sync/push`, body `{ "rows": [ … 0 to 30 … ] }`, at most 1 MiB. Response `{ "results": [ { type, id, status: "accepted" | "rejected", code?, row? } ], "serverTime", "registryVersion" }`.

Server steps, per request:
1. Authenticate (sign-in middleware). Partition = `DenzUser.ObjectId`.
2. Validate each row against `SyncTypeRegistry` (D4/D5): known type, id format, known fields, kind and limits, serialised size ≤ 32 KiB. Invalid rows get `rejected` with a code (`unknown_type`, `unknown_field`, `invalid_id`, `invalid_value`, `too_large`) and are excluded. Too many rows, an oversized body or a malformed body refuse the whole request (413/400) before any storage access.
3. Check times against server time + 60 s (assumed tolerance). A later `createdAt` or `deletedAt` is set to server time. A later field time `t` is replaced in the merge (step 5), because the new time depends on the stored one.
4. Read the `~meta` counter (with its ETag) and point-read each row's current data entity (with its ETag), in parallel.
5. Merge each row with the pure `SyncMerge`:

| Stored | Incoming | Result |
|---|---|---|
| none | live | new row with all incoming fields |
| none | deleted | tombstone (no field values) |
| tombstone | anything | unchanged (delete wins, tombstones are final) |
| live | deleted | tombstone with the incoming `deletedAt`, field values removed |
| live | live | per field: incoming wins only if its `t` is **strictly greater** than the stored `t`, or the stored field is absent. Fields the server has but the request lacks stay unchanged. `created_at` stays as stored |

   A field time beyond the tolerance follows its own rule, the same in the C# and the Kotlin merge:

| Stored field | Incoming value | Result |
|---|---|---|
| absent | any | incoming value with server time |
| present | same as stored | nothing is written. The stored time stays |
| present | different | incoming value with `max(server time, stored t + 1 ms)` |

6. Rows whose merge changed nothing are `accepted` with the stored row and write nothing.
7. If any row changed: one EGT in the user's partition with the counter `Update` (If-Match counter ETag) to `seq + 1`, each changed data row `Update` (If-Match its ETag) or `Add` (new), each new change entry `Add`, and each previous change entry `Delete`. At most 30 × 3 + 1 = 91 operations and about 2 MiB, inside the 100-operation and 4 MiB EGT limits.
8. On 412/409 (another device committed first), go back to step 4. Up to 5 attempts with 10–100 ms jitter, then 503 with `Retry-After: 5`.
9. Respond with every row's merged state (`row`), so the device converges without waiting for a pull.

An empty push is valid. It touches no storage and returns `registryVersion`, which only a push reports. A run whose only dirty rows were refused earlier uses it to learn whether the server has changed (D12).

Properties this gives:
- **ETag optimistic concurrency**: the counter's If-Match serialises all commits of one user, and each entity's If-Match guards its own read-merge-write. No lock is held.
- **Commit-ordered sequence numbers**: a transaction can only commit with `seq + 1` after the previous one committed, so sequence numbers appear in commit order with no gaps a reader can overtake.
- **Idempotent retries**: re-sending a row with the same times changes nothing (incoming `t` is not strictly greater), so a lost response or a duplicate send is harmless. A resent time beyond the tolerance also changes nothing while the stored value is still the same. D9 has the one accepted exception. Client-generated ids make "create" an upsert. No request-id store is needed.
- **Partial batch failure**: invalid rows are refused individually and the rest commit atomically. A transport failure leaves either the whole EGT committed (the retry is then a no-op) or nothing.
- **Ties**: equal times keep the stored value, so the first to reach the server wins. All devices adopt the server's value (D8), so they converge.

Alternatives considered:
- Client-side merge with a server that only stores what it receives: needs read-modify-write across devices without server arbitration, and contradicts the owner decision. Rejected.
- Rejecting a whole batch for one invalid row: one bad row would block all sync. Rejected.

### D8. Pull and client-side apply

`GET /api/sync/pull?cursor=<opaque>&limit=<1..100>` returns `{ "rows": [ … ], "nextCursor", "hasMore", "serverTime" }`.
- The server runs one range query over change entries with RowKey greater than the cursor's entry key and below the end of the `~c|` range, taking `limit` (default and maximum 100, assumed). The cursor is the last returned entry's RowKey, base64url-encoded and opaque to the client. An empty cursor starts at the beginning (full download).
- Invalid cursors are refused with 400. A cursor from another partition only ever ranges over the caller's own partition, so it reveals nothing.

Client apply (`SyncMerge`, the same rules as the server, applied locally), one Room transaction per page:

| Local row | Server row | Result |
|---|---|---|
| none | any | insert as received (tombstones too, so deterministic-id defaults learn of deletes), clean (`local_revision = synced_revision = 1`) |
| tombstone | live | keep local tombstone, stays dirty (it is pushed and wins) |
| any | tombstone | local becomes a tombstone with the server's `deleted_at`, clean unless the local row was already a tombstone that is still dirty |
| live | live | per field: the server value wins if its `t` ≥ the local *wire* time (D10). Local wins only if strictly newer |

- If the merged row differs from the stored row, it is written with `local_revision + 1`. It is clean (`synced_revision = local_revision`) when it now equals the server row, otherwise it stays dirty so the newer local fields are pushed.
- Received field times are stored in `<field>_changed_at` unchanged. This is what gives cross-device causality (D9).
- Unknown types in a page are skipped, unknown fields ignored.
- Rows arriving before rows they reference are stored as is. The convention has no foreign keys and leaves references to repositories (local-user-settings D3), so every later change with references makes its readers hide dangling ones (rule for later changes; `exercise-master-data` is the first).
- The cursor advances in the same transaction as the page, so a crash re-pulls at most one page, which is idempotent.

Push acknowledgement uses the same apply with one addition: for each field whose local value and time still equal what was sent, the local time is replaced by the server's time. This absorbs times the server replaced (D9) without a push loop. The row becomes clean when nothing changed locally after it was sent (`local_revision` equals the sent revision). Otherwise it stays dirty.

### D9. Change times and clock skew: per-field hybrid logical stamps

- The device keeps using the convention's stamp `max(now, previous + 1 ms)` per field (local-user-settings D3), and pulled times are stored as received (D8). Together, every field's change time works as a hybrid logical clock for that field:
  - On one device, a field's time always moves forward.
  - An edit made after receiving another device's change to the field gets a time at least that change's time + 1 ms, so it wins even if this device's clock is behind (causality).
  - Concurrent edits that saw neither change are ordered by wall-clock time. Device clocks are NTP-synced to within seconds, which is accepted for this owner-chosen model.
- Delete times come from `stamp(updated_at, now)`, so a delete is later than every field change the device knew of.
- **Future-clock guard**: a field time more than 60 s ahead of server time is not stored. If the value differs from the stored one, it gets `max(server time, stored t + 1 ms)` (D7).
  - Server time alone is not enough. The stored time may itself be up to 60 s ahead of the server, and then an edit made after seeing that change would lose. With `stored t + 1 ms`, an edit made after seeing another change always wins.
  - **Bound**: a stored time is at most 60 s ahead of the server when it is written, plus 1 ms for each guarded edit made while the stored time is still ahead. It never takes over the device's own future time, so a device with a clock far ahead wins only until another device edits the field again.
  - If the value is unchanged, nothing is written. The guarded time moves with the server's clock, so a resent value would otherwise count as a new change each time.
  - The stored time comes back in the acknowledgement and replaces the local time (D8).
- **Accepted exception** (owner, 2026-12-25): a device whose clock is more than 60 s ahead sends a change, the server stores it, and the response is lost. Another device then changes the same field. When the first device resends, the server cannot tell the resend from a new edit, so the old value may override the other device's change. All devices still converge on one value. It needs a badly wrong clock, a lost response and a change to the same field in between. Preventing it would need a request log or a second time per field on the server.
- The guard uses the server's clock only (Functions host time). Times below 0 are refused.

Why not a full hybrid logical clock (48-bit wall time + 16-bit counter + node id): it would change the meaning of every `<field>_changed_at` column and need a migration of every synced table. Under per-field LWW, causality only matters per field, and the per-field stamp already provides it. Also rejected: server-assigned times (a device's offline edits would all get the time of upload, so an offline edit could overwrite a newer online edit made on another device in the meantime) and vector clocks (per-field version vectors are too heavy for Table properties).

### D10. Default-valued fields, pristine rows and singletons

**Wire time.** A field travels with change time **0** ("default-valued") when:
1. its stored `_changed_at` is 0 (seeded defaults with deterministic ids from `exercise-master-data` D4, and columns added by a migration with time 0 per local-user-settings D4), or
2. the type is a singleton and the field's `_changed_at` equals the row's `created_at`, meaning the field was never changed since `ensureLocalUser()` created it. Any change uses `stamp(previous, now) > created_at`.

A default-valued field never overrides a value with a time above 0 (strictly-greater rule in D7 and D8), so untouched defaults never beat a real choice made on another device.

**Pristine rows.** A live row whose fields are all default-valued is not uploaded. During a push it is marked clean locally without a request. Consequences:
- An untouched default item is never uploaded by any device and never duplicated (deterministic ids). An edited or deleted default uploads normally, and its tombstone reaches devices that still hold the untouched item.
- An untouched fresh local user uploads nothing, so the account has no cloud data and "who am I" stays consistent with `sign-in`'s local-data rule (D14).

**Singletons.** `user_profile` and `user_preferences` have one row per account on the server, with the wire id `self` (RowKey `user_profile|self`). The local row keeps its own random id. Push maps the live local singleton to `self`. Pull maps `self` to the live local singleton, which the engine ensures exists first by calling `ensureLocalUser()`. When two devices link their own local users to one account, their singletons therefore merge field by field. `self` is accepted only for types registered as singletons.

Alternatives considered:
- Changing `ensureLocalUser()` to stamp defaults with 0: it would change `local-user-settings`' create rule and `sign-in`'s local-data detection. The singleton rule above gets the same effect inside sync. Rejected.
- Deriving singleton ids from the account: the local user exists before sign-in, so its id cannot depend on the account. Rejected.

### D11. Deletions: undo hold, finality and purge policy

- **Undo hold.** Push skips tombstones whose `deleted_at` is younger than the undo window. The window is app-shell's long undo snackbar duration (about 10 s), extended the same way the snackbar is, by `AccessibilityManager.getRecommendedTimeoutMillis` (app-shell D12), plus 1 s because the snackbar appears a moment after the deletion is stored. The hold therefore never ends while the user can still tap Undo.
  - The hold is never longer than one window from now, also when `deleted_at` lies ahead of the device's clock (a clock that was set back, or a stamp after another device's later time). Later runs must not renew this limit, or such a deletion would be held for as long as without it.
  - The run schedules a delayed one-time run (`sync-held`) for the earliest end of a hold. That run schedules the next one if other deletions are still held.
  - Undo within the window clears `deleted_at` locally before anything is sent, so no other device sees the delete.
- **Finality.** The server never clears a tombstone (D7 table). After the hold, the undo snackbar is gone, so the app never offers an undo for an uploaded delete. A device that still holds an unsynced edit of a deleted item loses that edit (delete wins).
- **Content removal.** Server tombstones keep no field values (D6). Device tombstones keep their values (the convention needs them for undo), and they are removed with the rest of the local data on wipe.
- **Children.** The convention tombstones children with their parent in one local transaction, and each tombstone syncs as its own row. The server does not cascade. A child created on another device under a parent deleted elsewhere stays stored and is hidden by readers (assumed rule for later changes).
- **Purge policy (assumed).** Nothing is purged in this change, on the server or on devices. Server tombstones are a few hundred bytes. Devices must keep tombstones of deterministic-id defaults, so that seeding never brings a deleted default back. A later change may purge acknowledged tombstones older than a fixed age once volume is measured. It must then define a full re-download for devices offline longer than that age, and must exempt deterministic-id rows.

### D12. Client sync engine

`SyncEngine.run()` is invoked only by `SyncWorker`:
1. **Gate**: read `AccountRepository.syncAccount()` (assumed name). It takes the account link and `local_data_removal_pending` from one snapshot of the device preferences:
   - Not signed in → return success (nothing to do).
   - A removal of local data is pending → touch neither the database nor the network, and return retry without counting a failure. This state is real: `FirstSignIn.replaceLocalData` links the account also when `LocalDataWiper` returns `INCOMPLETE`, and WorkManager can start the process before `LocalUserInitializer` has run `finishPendingRemoval()`. In both cases the new account is linked while the old rows are still stored.
   - The preferences cannot be read → retry.
   - Otherwise → the linked account id. The run works for this account only.
2. **Account binding**, one transaction: if `sync_state.account_id` differs from the linked account (first sign-in, another account, or state wiped), reset `synced_revision = 0` on every registered table, clear the cursor and rejections, and store the new account id and `bound_at`. All local data is then uploaded to the new account and the account's data downloaded (spec "Data used with a new account is uploaded in full").
3. **Registry version**: if `sync_state.registry_hash` differs from the app's registry hash (app update with new types or fields), clear the cursor for a full re-pull (idempotent) and clear rejections, so data skipped by the older version arrives.
4. Get a token for the run's account silently from `AccountRepository` (D14). "Needs sign-in" → record the error and return failure (no retries until sign-in). Network error → retry.
5. **Push loop**: select dirty rows across registered tables in registry order, at most 30 per request, skipping held tombstones (D11), pristine rows (marked clean, D10) and rows with a matching rejection. Send, then apply results per request in one transaction (D8). A `rejected` result writes `sync_rejection(type, id, revision, code, registry_version)`. If there is nothing to send but refused rows remain, the run sends one empty push (D7). When its `registryVersion` differs from the recorded one, those rejections are dropped and the rows are sent in the same run.
6. **Pull loop**: pull from the cursor until `hasMore` is false, one transaction per page (D8).
7. If rows became dirty during the run, repeat from 5, at most 3 rounds (assumed). A run stops starting new requests after 8 minutes (under WorkManager's 10-minute limit) and enqueues a continuation.
8. Record `last_success_at` and reset `consecutive_failures`. On a transient failure, increment `consecutive_failures` and return retry.

**Batch guard.** Every transaction of a run (selecting rows for a push, acknowledgement, pulled page, final state) first reads the gate again. The run stops unless the gate still returns the run's account with no removal pending, and `sync_state` still holds the `account_id` and `bound_at` the run started with. The gate is read before the rows. This is enough because:
- The link and the removal marker are written in one edit, and the marker is cleared only after the tables are. A run that sees the new account without the marker can therefore only see rows created after the removal.
- A transaction that passed the guard before a wipe began is erased by `clearAllTables()`, which waits for it.

After a sign-out or wipe, a cancelled-but-running batch therefore aborts instead of writing old-account data into the new state, and removed local data is never sent to the newly linked account.

Device-local tables (Room, on the schema allowlist, never synced, cleared by `clearAllTables` on wipe):

| Table | Content |
|---|---|
| `sync_state` (single row) | `account_id`, `bound_at`, `cursor`, `registry_hash`, `last_success_at`, `last_attempt_at`, `consecutive_failures`, `last_error` |
| `sync_rejection` | `type`, `id`, `revision`, `code`, `registry_version`, `app_version_code` |

A rejection is retried, and so removed, when the row's `local_revision` changes, the server's `registryVersion` changes, or the app version changes.

Room was chosen over DataStore for this state because the cursor must commit atomically with each pulled page, and because the wipe must clear it together with the data.

### D13. Scheduling (WorkManager)

| Work | Type | Policy | Constraints | Enqueued by |
|---|---|---|---|---|
| `sync` | one-time `SyncWorker` | by the state of the queue (below) | network connected | debounced change trigger, app start, sign-in, run continuation |
| `sync` | the same work | `REPLACE` | network connected | Try again in the error details |
| `sync-held` | one-time, delayed until the undo hold ends | `REPLACE` | network connected | the engine (D11) |
| `sync-periodic` | periodic, 6 h with 1 h flex (assumed) | `KEEP` (`UPDATE` when the interval changes) | network connected, battery not low | sign-in completion and app start while signed in |

- Backoff: exponential, 30 s initial (assumed), capped by WorkManager.
- **A new request never queues behind a run that only waits out its backoff**, because it would have to wait too. `SyncScheduler` looks at the unique work `sync` first:

| State of `sync` | New request |
|---|---|
| a run is `RUNNING`, nothing queued behind it | append one run. It picks up what the running one has already passed |
| a run is `RUNNING`, one already queued behind it | nothing. The queued run covers it |
| the head is only `ENQUEUED` (waiting for its backoff or for the network) | replace it. The new run starts as soon as there is a network |
| nothing unfinished | enqueue |

  If the head starts between the look and the replacement, that run is cancelled and the new one repeats its work. Retries are harmless (D7).
- Try again always replaces, so it runs at once.
- `SyncTriggers` (application scope, background dispatcher) observes the dirty-row count Flow (Room invalidation on registered tables, conflated) and, while signed in, enqueues `sync` 5 s after the last increase (`debounce`). Pull writes never make rows dirty, so they do not retrigger.
- Network return needs no listener: queued work waits on the connected constraint.
- App start: `DenzApplication` starts `SyncTriggers` after `LocalUserInitializer.initialize()`. It adds an item to the same `LocalUserWriteQueue`, so it runs after `finishPendingRemoval()` and `ensureLocalUser()`. When a link exists, the item enqueues `sync` and ensures `sync-periodic`. Nothing runs before the first frame.
- Pending removal: a run stopped by the gate (D12) is retried with the normal backoff, so sync starts by itself once `LocalDataWiper` has finished.
- Sign-out: `AccountRepository.signOut` calls `SyncScheduler.cancelAll()` first (all work tagged `sync`), then continues as today: `AccountLinkStore.signOutKeepingData()` for keep, or `LocalDataWiper.wipe` with `writeSignOut` for remove, which records `local_data_removal_pending`. If the sign-out cannot be stored, the user is still signed in, so it calls `SyncScheduler.onSignedIn()` again. The batch guard (D12) covers a batch that is already running.
- WorkManager uses on-demand initialisation: `DenzApplication` implements `Configuration.Provider` with `HiltWorkerFactory`. Only WorkManager's own entry is removed from the `androidx.startup` provider (other initializers stay), so app start does no WorkManager work.
- `SyncScheduler` gets WorkManager lazily and depends on neither `AccountRepository` nor `SyncEngine`. `AccountRepository` is created in `Application.onCreate` and holds the scheduler, so anything else would initialise WorkManager at startup or create a Hilt cycle.
- One run at a time: unique work covers each name, and a mutex in `SyncEngine` covers `sync`, `sync-held` and `sync-periodic` together, which WorkManager could run in parallel.

### D14. Sign-in integration

- **"Who am I"**: `TableCloudDataProbe` replaces `NoCloudDataProbe`. It runs one query in the caller's partition over data rows (RowKey below `~`) with filter `del eq false`, taking 1. One live row means cloud data. Tombstone-only partitions count as no cloud data (assumed). Pristine rows are never uploaded (D10), so untouched defaults never count. The OpenAPI contract of `/api/me` is unchanged.
- **After a link** (any `sign-in` outcome that links), `AccountRepository` calls `SyncScheduler.onSignedIn()`: an immediate `sync` and `sync-periodic`. The first run binds the account (D12):
  - `LinkKeepLocal` (no cloud data): everything is dirty and is uploaded in pages, and the pull returns the account's data, if any.
  - `LinkReplaceLocal` / "Use my cloud data": `LocalDataWiper` clears all tables, `sync_state` included. If that is delayed (`WipeResult.INCOMPLETE`), the account is already linked and the gate (D12) holds sync back until the removal is done. `ensureLocalUser()` creates pristine singletons, and the full pull overwrites them (default-valued fields lose, D10). The wiped data never reaches the account because it no longer exists.
  - "Use it with this account" (other account's data): binding resets `synced_revision`, so all data is uploaded to the new account.
- **`LocalDataDetector`** gains overrides: `sync_state` and `sync_rejection` never count as local data. The existing override-existence schema test covers them.
- **`LocalDataWiper`**: `clearAllTables()` also clears the sync tables, so the removal itself is unchanged. One thing changes: `removalDelayed` is set to false inside the edit that removes `local_data_removal_pending`, before the marker is gone from disk, and is set back if that edit fails. Sync starts when the marker is gone, and whoever sees it gone then sees no delay either.
- **Sign-in time**: the time of the sign-in is stored with the link, in the same edit of the device preferences. `AccountRepository` passes it to `sync.data` for the 24-hour rule (D15).
- **`NetworkMonitor`** gains `observe(): Flow<Boolean>` (a `ConnectivityManager` network callback, registered only while collected) for the status line. The on-demand `isOnline()` stays. `NetworkMonitor` is a `fun interface` today, so it becomes a normal interface and the test fakes written as lambdas become small classes.
- **Token for sync**: a sync-only OkHttp client built from `sign-in`'s client (shared pool, call timeout 30 s, assumed) with an interceptor that adds the bearer token of the run's account from `AccountRepository.silentToken()`, only for the configured API base URL. A 401 response is repeated once with a token from a forced refresh. It maps to "needs sign-in" only if that refresh or the repeated request is refused too.
- **Adds to `sign-in`** (hooks this change puts into sign-in's code; sign-in defines none of them yet):
  - `AccountRepository.syncAccount()`: the gate of D12. It reads the link and `local_data_removal_pending` in one read. Its result type, and that of `silentToken`, are nested in `AccountRepository`, so `sync.data` needs no other auth import (D17).
  - `AccountRepository.silentToken(accountId, forceRefresh = false)`: a silent token with the Denz scope, returning a token, "needs sign-in" or a network error.
    - It gives a token only when both the stored link and MSAL's current account are `accountId`, the comparison `AccountSession.hasEnded` makes today. If the link has changed, it gives no token and leaves the state alone, and the run stops at the batch guard. Rows of one account can therefore never travel with another account's token.
    - "Needs sign-in" (`AuthException.UiRequired`, or no or another MSAL account) also moves the state from `SignedIn` to sign-in's existing `SignInAgain`, so the account section and the sync status agree. Sync's needs-sign-in input (D15) is `AccountState is SignInAgain`.
    - In `SignInAgain` it answers "needs sign-in" at once. It never waits for the auth mutex while a sign-in page is open.
  - `AuthClient.acquireTokenSilent` gains `forceRefresh: Boolean = false` (MSAL's `AcquireTokenSilentParameters.Builder.forceRefresh`). The interface, `AccountSession`, `MsalAuthClient`, the e2e `FakeAuthClient` and the test fake in `AccountFakes.kt` change with it.
  - `AccountRepository` calls `SyncScheduler.onSignedIn()` after every outcome that writes a link (`LinkKeepLocal`, `LinkReplaceLocal`, "Use my cloud data", "Use it with this account") and after a successful re-authentication from `SignInAgain`.
  - `AccountRepository.signOut` calls `SyncScheduler.cancelAll()` before it stores anything, for both keep and remove, and restores the schedule if storing fails (D13).
  - `NetworkMonitor.observe()` and the `LocalDataDetector` overrides (above).
  - `MeApi` is replaced by the generated `AccountApi` (D16).

### D15. Sync status model and UI

`SyncStatusRules.status(input, now)` is a pure function. Its inputs are: signed in, online (`NetworkMonitor.observe`), worker running (WorkManager `WorkInfo` Flow), dirty count, rejection count, needs-sign-in, `consecutive_failures`, `last_success_at` and the sign-in time (D14). It evaluates in this order:

| # | Condition | Status | Header text (assumed) |
|---|---|---|---|
| 1 | signed out | Hidden | (none) |
| 2 | needs sign-in, or rejections > 0, or `consecutive_failures` ≥ 3 while online | Error(reason) | "Sync error" |
| 3 | offline, with changes waiting or an earlier success | Offline(n, last) | "Offline, N changes waiting" / "Offline, synced N min ago" |
| 4 | running and dirty > 0 | Syncing(n) | "Syncing, N changes left" |
| 5 | no success yet | NotSyncedYet | "Not synced yet" |
| 6 | otherwise | Synced(last) | "Synced just now" / "Synced N min ago" / "N h ago" / "N days ago" |

- The Profile navigation dot is shown when signed in and either the status is Error or `now − (last_success_at ?: sign-in time) > 24 h`. The sign-in time is used instead of `bound_at`, because `bound_at` is written only by the first run. A device where sync never gets to run would otherwise never show the dot.
- A run with nothing dirty keeps showing Synced. The text does not flicker during routine runs.
- **UI**:
  - `SyncStatusLine` is its own component in `sync.ui`: a `DenzIcons` icon and text (never colour alone) under the name in Profile's header item, announced as one element. It uses the theme's `onSurfaceVariant`, and `error` in the Error state. `StatusIcon` does not fit: it shows an icon only and needs a `FitnessMeaning`. The line ticks once a minute while Profile is resumed.
  - In the Error state it is tappable and opens `SyncErrorDetails` through `DetailPopup` (level 2). It shows one reason with at most one action: Sign in again (a callback from Profile to `sign-in`'s re-auth, so `sync.ui` needs no auth import), Try again (clears rejections and runs `sync` at once, replacing a waiting run, D13), or none. `DetailPopup` picks the form: with at most two actions and a reason of at most 120 characters it is a rich tooltip, otherwise a bottom sheet. The texts here are short, so it is normally the tooltip. Tests check the reason, the action and dismissal, not the form.
  - The navigation dot is an M3 `Badge` on the Profile item, with the semantics label "Profile, sync needs attention". **Adds to `app-shell`**: `DenzNavigationScaffold` (app-shell D6) gains an optional per-destination badge slot, a parameter that is empty by default. This change fills only Profile's.
  - Relative times use plurals resources. All texts are string resources.
- `ProfileViewModel` combines `SyncStatusRepository.status`. `MainActivity` injects `SyncStatusRepository`, collects `attention` and passes it through `DenzApp`, as it does for `LocalDataWiper.removalDelayed`, so `navigation` needs no import from `sync`. `attention` does not use `WorkInfo`, so showing the dot never initialises WorkManager. Both are `StateFlow`s computed on a background dispatcher, so the first frame uses the initial value (Hidden / no dot) and never waits.

### D16. API contract and generated client

- The backend describes `POST /api/sync/push` and `GET /api/sync/pull` with OpenAPI attributes (azure-foundation D9): bearer security, request and response schemas, and 200/400/401/403/413/503 responses. The regenerated `denz-api.json` is committed. The change is additive, so oasdiff reports no breaking change.
- A field value (`v`) is schema-typed as a nullable JSON scalar. In Kotlin it maps to `JsonPrimitive?` through a generator type mapping.
- **Trial result for `v`**: it works from the attributes to the parsed JSON, for text, numbers, booleans and null.
  - Backend: the attributes of OpenAPI extension 1.6.0 cannot express it. The document filter (`SyncOpenApi`, called from `DenzOpenApiOptions`) sets the schema of `v` to `nullable: true` without a `type`, which is how OpenAPI 3.0 describes any scalar or null. The extension stays pinned, because its approval covers exactly 1.6.0.
  - Generator: OpenAPI Generator 7.28.0 with `typeMappings` `AnyType` = `JsonPrimitive` and the matching `importMappings` entry generates `val v: JsonPrimitive?`.
  - JSON: `explicitNulls` is true (the kotlinx.serialization default), so a null value is sent as `"v": null` and not left out, which the strict server parser needs.
- **Generated client**: the OpenAPI Generator Gradle plugin (`kotlin` generator, `jvm-retrofit2`, `kotlinx_serialization`) generates `SyncApi`, `AccountApi` and the models into `android/app/build/openapi-client` on every build from the committed file. Nothing generated is committed. `sign-in`'s hand-written `MeApi` and its contract test are replaced by the generated client (sign-in D10 anticipated this).
  - The generator names interfaces after the operation's tag. `/api/me` has the tag `Account`, so `MeApi` becomes `AccountApi`.
  - Generated methods have no `Authorization` parameter. Sync attaches the token with its interceptor (D14). "Who am I" runs before an account is linked, so `FirstSignIn` gets the client from `AccountApiFactory`, which takes the token of that sign-in.
- **Contract fixtures**: backend tests write canonical request and response examples to `backend/contracts/fixtures/sync/*.json` and fail if they differ from the committed files. Android tests deserialise the same fixtures with the generated models, so drift on either side fails a required check.
- **CI and test inputs**: Android tests read `backend/contracts/`, so a change there must run them. `.github/scripts/android-scope.sh` skips the Android jobs for `backend/*` except `backend/openapi/`. `backend/contracts/` joins that exception, with a case in `android-scope.test.sh`. `android/app/build.gradle.kts` declares the directory as a test input (the OpenAPI file is an input of the generator), so Gradle does not reuse an old result.
- **Generator approval**: approved by the owner on 2026-12-24, build-time only.
- **Fallback, not needed after the trial**: hand-written Retrofit interfaces and models plus a JVM test that compares them with the committed OpenAPI file (sign-in D10's pattern), with the same fixtures. The specs are unchanged.

### D17. Konsist and build checks added

| Rule | Purpose |
|---|---|
| Only `sync.data` uses the generated `SyncApi`. `di` may name it to bind it | one sync path |
| Only `sync.data` uses WorkManager APIs. `DenzApplication` may use `androidx.work.Configuration` and `HiltWorkerFactory`, nothing else | one scheduler. WorkManager reads its configuration from the application class |
| Raw SQL over registered tables only in `data.sync.SyncRowStore` | tombstone-aware access stays in one place (the convention's `IncludingDeleted` rule for `@Query` stays) |
| `data.sync` and `sync.data` import no `..ui` and no Compose | layer direction |
| No logging of `SyncRow`, field values or tokens in `sync` (no `Log` calls taking them) | privacy |

Existing rules in `ArchitectureRules.kt` change only as follows. The owner approved narrow exceptions on 2026-12-24.

| Existing rule | Change |
|---|---|
| `accountBoundaryViolations` | `sync.data` may import `AccountRepository` and `AccountState` (with their nested types) from `auth.data`. `sync.ui` may import nothing from auth |
| `layerDirectionViolations` | `profile.ui` may import `sync.ui`, as it may import `auth.ui` |
| `syncedQueryViolations` | tables on the non-synced allowlist (D4) are exempt. The rule treats every `@Entity` table as synced, and `sync_state` and `sync_rejection` have no `deleted_at` |
| `fakeSignInViolations` | tightened: a stand-in for `SyncApi` must also live in `src/e2e` |

- Every new rule and every exception keeps a sample-violation test in `ArchitectureRulesTest`. For an exception, the sample goes just beyond it: `sync.data` importing `AccountLinkStore`, `sync.ui` importing `AccountRepository`, `home.ui` importing `sync.ui`, `DenzApplication` importing `WorkManager`, and an unfiltered query on a synced table.
- The rest of the layout needs no change to the rules: `auth.data` calling `SyncScheduler`, `profile.ui` reading `SyncStatusRepository`, the Hilt bindings in `di`, and `MainActivity` and `DenzApplication` as root wiring.

Plus the D4 registry checks and the D16 fixture checks.

### D18. Testing approach

| Area (spec requirement) | Test type | Runs in |
|---|---|---|
| `SyncMerge` rules (Kotlin and C#): field LWW, strict-greater ties, delete wins, tombstone finality, default-valued fields, times beyond the tolerance (server time, one above the stored time, unchanged value), ack time adoption | Pure unit tests plus **shared golden vectors** (`backend/contracts/merge-vectors.json`, input + expected output) run by both suites | `quickCheck`, `backend-test` |
| Merge properties: convergence of 2–3 simulated devices under random edits, deletes, skewed clocks, random push/pull interleavings, duplicate sends, dropped responses and partial batches; idempotence; order independence for distinct times; delete wins; causality; server times monotonic; default-valued fields never override. The accepted resend exception (D9) is left out of the retry property, but not out of convergence | **Property-based tests with hand-written seeded generators** (`kotlin.random.Random`, `System.Random`), 500 histories per property per run, seed printed on failure, a nightly run with more histories. No new library | `quickCheck`, `backend-test` |
| Registry checks (schema ↔ registry ↔ contract, limits, hash) | JVM tests reading the exported schema and `sync-types.json` | `quickCheck` |
| `SyncRowStore` and apply on every registered type (dirty selection, pristine, held tombstones, singleton mapping, page transactions, cursor atomicity, account-binding reset, batch guard, registry re-pull, rejections) | Robolectric + in-memory Room, file-backed Room for the crash and restart cases | `quickCheck` |
| **Two-device harness**: two Room databases running the real `SyncEngine` against `FakeSyncServer` (in-memory partition, sequence counter and `SyncMerge`, with injectable failures: timeout after commit, 503, rejection, concurrent commit). Fake `Clock` per device, fake `NetworkMonitor`. Covers the spec's two-device scenarios and is the harness later changes reuse | Robolectric | `quickCheck` |
| Pending removal of local data: a run started while `local_data_removal_pending` is set reads and sends nothing; the marker set between two batches stops the next one; a worker that runs before `finishPendingRemoval()` after a restart; the run after the removal sends none of the removed data | Robolectric, file-backed Room and DataStore, a wipe that fails first, `FakeSyncServer` request log | `quickCheck` |
| Token: MSAL account differs from the link, link changed during a run, forced refresh after 401, `SignInAgain` answered at once | JVM with the fake `AuthClient` | `quickCheck` |
| Merged release manifest: only the allowed WorkManager permissions and components (Security) | `ReleaseManifestPolicyTest` samples and `MergedReleaseManifestTest` | `quickCheck` |
| Architecture rules and their exceptions (D17) | Konsist with sample violations | `quickCheck` |
| Scheduling: unique work, a new request for each state of the queue (running, running with one queued, waiting for backoff), Try again during backoff, debounce of a burst, constraints, backoff, periodic, held tombstones, cancel on sign-out, schedule restored when the sign-out cannot be stored, retry while a removal is pending, no work while signed out | `work-testing` `TestDriver` + coroutines-test virtual time | `quickCheck` |
| Status rules, relative time, dot | Pure unit tests over the full input table | `quickCheck` |
| Status line, error details, nav dot (all states, TalkBack, 200%, phone/tablet, light/dark) | Compose on Robolectric + Roborazzi with ATF | `quickCheck` |
| Generated client against fixtures and MockWebServer (200, 400, 401 + refresh, 413, 503 + Retry-After, timeout, malformed) | JVM | `quickCheck` |
| Backend validator, limits, clamping, error codes, no detail in error bodies | xUnit | `backend-test` |
| Backend store: push and pull round trip per registered type, EGT contents, ETag conflict retry under parallel pushes (no lost update, gap-free sequence seen by concurrent pulls), tombstone stripping, partition isolation (A never sees B, ids in the body ignored), probe semantics | xUnit + **Azurite** | `backend-test` |
| Contract: generated = committed, Spectral, oasdiff, fixtures | existing gate + fixture comparison | `backend-contract` |
| Host smoke: push and pull without a token → 401 | real host + Azurite | `backend-contract` |
| Terraform and owner tooling: `userdata` belongs to bootstrap, the owner checks recognise it, and CI cannot provision it | Bootstrap `mock_provider` assertions, `test-authority.ps1`, `test-owner.ps1` | `infra-static` |
| Journeys on the `e2e` build: fake sign-in, edit, **airplane mode** on → "Offline, 1 change waiting" → off → "Synced just now"; error details with a fake refusal | **Maestro** with `FakeSyncApi` (in-process, fails while `NetworkMonitor` reports offline), StrictMode on | `android-device` (smoke), nightly full |
| Startup while signed in with dirty rows | startup macrobenchmark with the e2e fakes. The fake cloud refuses the change, so it stays unsynced | nightly |
| Deployed sync endpoints refuse anonymous calls | `smoke-health.ps1` extended | `deploy-dev` |
| Real two-device sync with a real account | owner checkpoint on the S26 Ultra and the Tab S9 | manual |

`FakeSyncApi` lives in `src/e2e` next to `sign-in`'s fakes and is bound by the e2e Hilt module. The existing release-classes check also covers it.

The benchmark and baseline profile builds (`benchmarkRelease`, `nonMinifiedRelease`) also compile the fakes in `src/e2e` instead of the MSAL code, because they need a signed-in account without a tenant. Neither the owner nor users install them. Debug and release builds keep the real code, and the release-classes check guards those two.

## Performance

- **Main-thread impact**:
  - None at startup. WorkManager is initialised on demand, and the enqueue from the initializer runs in the background. Status Flows start with Hidden and no dot.
  - All sync work runs in `SyncWorker` on the IO dispatcher. JSON parsing, merge and SQL happen there.
  - The dirty-count observer runs on a background dispatcher, conflated, so bursts of writes cause at most one recount in flight.
- **Local write contention**: sync holds the Room write lock only for one page (≤ 100 rows) or one push acknowledgement (≤ 30 rows). The target is at most 100 ms on the reference device (assumed), so a UI write waits at most one batch, off the main thread.
- **Expected latency**:
  - A change reaches the cloud about 5 s (debounce) plus one round trip after the last edit while online. Warm push or pull from a phone: under 1 s (assumed). Cold start of the Function app: within azure-foundation's 10 s budget.
  - First upload of 1,000 rows: 34 push requests, under 60 s (assumed). Full download of 1,000 rows: 10 pull requests.
  - A sync with nothing to do: one pull request and no push. While refused rows remain, one empty push is added.
- **Battery and data**:
  - Network-constrained work only. Periodic work every 6 h with the battery-not-low constraint. Denz takes no wake locks of its own and uses no foreground service and no expedited work.
  - Debounced batching, and responses gzip-compressed by OkHttp's transparent gzip when the host compresses them (assumed).
  - Payloads are KB-sized.
- **Server**: one EGT per push request, one range query per pull page, and point reads in parallel. No partition scans except the probe's take-1 query.
- **How measured**:
  - The nightly startup macrobenchmark with a signed-in fake account and dirty rows, against the 10% regression alert.
  - StrictMode in the Maestro sync journeys.
  - A Robolectric test asserting page and batch bounds, plus a timed test of one 100-row page on the JVM (regression guard).
  - The `deploy-dev` smoke records the median of the anonymous sync endpoints' rejection path.
  - Backend Azurite tests time a 30-row push (local guard only).

## Security

- **Secretless**: confirmed. The app uses `sign-in`'s MSAL tokens. The Function app reaches `userdata` with its user-assigned managed identity and existing Storage Table Data Contributor role. No key, SAS or connection string is added, and no new CI secret. No exception is requested.
- **Assets**: the user's synced facts (now the display name and units; later training logs and health-adjacent body data), the account partition, and the API.
- **Trust boundaries**:
  1. Device ↔ Function app over the internet (TLS).
  2. Function app ↔ Table Storage (managed identity, Entra-only).
  3. Pulled data entering the device database.
  4. Data from other app versions (older or newer).
- **Authorisation**: PartitionKey comes only from the validated token's `oid` (and `tid` checked by the middleware). No request member can name a partition. Type and id only select rows inside the caller's partition, and RowKeys are built from validated values only. Default-deny middleware covers the new functions (reflection test from sign-in: only `health` is anonymous).
- **Permissions and components added by WorkManager** (approved by the owner, 2026-12-24). `ReleaseManifestPolicy.kt` allows only what is needed:
  - Allowed permissions: `WAKE_LOCK` (WorkManager keeps the device awake while it works) and `RECEIVE_BOOT_COMPLETED` (work survives a reboot). `ACCESS_NETWORK_STATE` is already declared.
  - Allowed exported component: `SystemJobService`, only while guarded by `android.permission.BIND_JOB_SERVICE`, which only the system holds.
  - Removed with the manifest merger: the `FOREGROUND_SERVICE` permission and the exported `DiagnosticsReceiver`. Denz uses neither.
  - The exact merged manifest is confirmed during apply with the pinned WorkManager version. Anything beyond this list is removed, or put to the owner before the policy allows it.
- **Threats and mitigations**:

| Threat | Mitigation |
|---|---|
| Reading or writing another user's data | partition from token only. Azurite tests prove isolation with bodies that name other accounts |
| Malicious or buggy payloads (injection into RowKeys or filters, huge values, NaN, control characters) | strict JSON, allowlisted types and fields, per-kind validation, RowKey characters restricted by format, OData filters built only from validated values. Sizes: 30 rows, 1 MiB body, 32 KiB per row, per-field limits |
| Payloads that exhaust EGT or entity limits | limits chosen below Table limits (D4, D7) and checked by registry tests |
| Future timestamps used to pin values | future-clock guard with its bound (D9) |
| Resurrecting deleted data | tombstones are final on the server |
| Deleted personal data kept in the cloud | tombstones keep no field values |
| Replay of an old request | idempotent merge. An old request cannot win over newer times. The accepted exception for times beyond the tolerance (D9) stays inside the caller's own account |
| Abuse and cost | authentication required before any storage access, request limits, Flex `maximum_instance_count`, server retry cap with 503 |
| Pulled data harming the device | values validated by kind on the server. Readers already treat stored and synced data as untrusted (unknown codes, dangling references, over-long text) |
| Removed local data reaches the newly linked account | gate and batch guard on `local_data_removal_pending` (D12), with the pending-removal tests in D18 |
| Rows of one account sent with another account's token | `silentToken` checks the link and the MSAL account (D14). Token tests in D18 |
| Another app reaches WorkManager's components | only the system-guarded `SystemJobService` is exported. `MergedReleaseManifestTest` and the policy samples prove it, including a sample without the guard |
| Leaks in logs | only counts, codes and durations are logged, never values, ids or tokens (Konsist rule on the Android side, code review and tests on the backend) |

- **Data in transit**: HTTPS only, TLS 1.2+, cleartext disabled in the app (sign-in).
- **Data at rest**: Azure Storage service-side encryption (Microsoft-managed keys). On the device, the app-private database, unchanged.
- **Step 0**: the security tooling PR's threat review should include this table. Health data (`body-metrics`) will flow through this channel later. That change re-reviews whether field-level encryption is needed.

## Cost

The `userdata` table lives in the existing `stdenzdevswc` account, and the endpoints run on the existing Function app. The added usage is inside the owner-**APPROVED** dev estimate (< $1/month, decisions brief section 0, 2026-12-15). No new cost approval is needed. The bootstrap plan still requires explicit approval.

| Item | SKU / tier | Usage assumptions (dev) | Est. monthly cost (dev) | Pricing source |
|---|---|---|---|---|
| Sync executions on `func-denz-dev-swc` | Flex Consumption on demand, 512 MB | 2 devices × ~50 runs/day ≈ 3,000 runs, ~2 requests each ≈ 6,000 executions at the 1 s minimum ≈ 3,000 GB-s. Inside the free grant. Without it: 3,000 × $0.000026 + 0.006 M × $0.40 ≈ $0.08 | $0.00 (≤ $0.10) | https://azure.microsoft.com/pricing/details/functions/ |
| Table transactions in `stdenzdevswc` | Standard LRS | ~6,000 requests × ~5 transactions plus ~5,000 row writes × ~4 ≈ 50,000 transactions | ≈ $0.01 (assumed ~$0.00036 per 10,000 transactions, check at apply) | https://azure.microsoft.com/pricing/details/storage/tables/ |
| Table capacity | Standard LRS | < 10 MB including change entries and tombstones | < $0.01 | same |
| **Total added** | | | **< $0.15** | |

**Prod (later)**: the same shape and usage order per user. It is recorded and approved with the prod environment change.

**Cheaper or alternative options considered**: Cosmos DB (Table API or NoSQL with a change feed) would give ordered change feeds natively, but it has a higher minimum cost and is off the binding stack. Rejected. Pull by partition scan would have fewer writes but more read transactions and latency as history grows (D6). Rejected.

## Risks / Trade-offs

- [Kotlin and C# merge implementations drift] → Shared golden vectors and the same property suite on both sides. The two-device harness uses the Kotlin merge, and the Azurite tests use the C# merge.
- [Concurrent edits from devices with skewed clocks resolve by wall-clock, so the "wrong" device may win by seconds] → Accepted under the owner's LWW model. Causality (D9) covers the common "edit after seeing" case. The future-clock guard prevents permanent wins.
- [The per-user counter serialises all of one user's writes] → Only a user's own devices compete. Retries with jitter and 503 after 5 attempts. Expected contention is near zero.
- [Change entries double stored synced data] → KB to MB per user. Accepted for O(changes) pulls.
- [EGT or entity limits are hit by a later type with large fields] → Registry limit checks fail the build before such a type ships (D4).
- [Tombstones are never purged, so partitions grow] → Small entities with no values. A later change may add the purge described in D11.
- [Samsung battery optimisation delays periodic work] → App start and change triggers still sync. The 24-hour dot tells the user. The owner checkpoint observes the S26 Ultra and the Tab S9.
- [A device with a clock more than 60 s ahead loses a response, and its resend overrides another device's change] → Accepted by the owner (2026-12-25, D9). All devices converge, and the user can change the value again.
- [The undo hold delays deletions by about 11 s, so a device that goes offline right after a delete uploads it later] → The tombstone stays dirty locally and syncs on the next run. Accepted.
- [An older backend refuses rows with fields it does not know, for example the app installed before deploy approval] → Rows are kept with a rejection, the error is shown, and they are retried automatically when the server's registry version changes after deploy.
- [A full re-pull after every registry change costs requests] → About 1 request per 100 rows, on app updates only.
- [A running batch writes after a sign-out wipe] → Cancellation plus the batch guard (D12).
- [The removal of local data is delayed after "Use my cloud data", so the cloud data arrives late] → Sync waits and retries with backoff. The user already sees sign-in's message about the delayed removal. Accepted, because the alternative could upload removed data.
- [The singleton id `self` deviates from the UUID id rule] → Limited to registry-declared singletons and validated server-side.
- [Exactly equal change times on two devices resolve by server arrival order] → Deterministic, and all devices adopt the server value. Covered by the vectors.
- [An update of the OpenAPI extension or the generator breaks the nullable scalar `v`] → Both are pinned, and the fixture tests verify the mapping (D16).
- [A new WorkManager version adds permissions or exported components] → `MergedReleaseManifestTest` fails until they are removed or approved.
- [Clamping by server time trusts the Functions host clock] → Platform-managed time. The tolerance absorbs small differences.
- Trade-off: no real-account automated test. The owner checkpoint and Azurite tests cover the gap, because a test user would need a stored secret.

## Migration Plan

- **Database**: `DenzDatabase` version +1 adds `sync_state` and `sync_rejection` (non-synced allowlist). No change to existing tables. Migration tested with `MigrationTestHelper` from the previous committed schema (`connectedCheck`). Existing rows keep `synced_revision = 0`, so the first signed-in run uploads them.
- **Infrastructure**: `infra/bootstrap/storage.tf` adds `azapi_resource.userdata`. The rollout follows "Changing the established bootstrap" in `infra/owner/README.md`.
  - The owner tooling must know the table in the same PR, because the drift check and native planning refuse unrecognised resources: `bootstrap-state.ps1` (`Get-BootstrapResourceTarget`), `grants.ps1` (`Get-DenzGrantScope`), `infra/policy/test-authority.ps1`, and the fixtures in `test-owner.ps1` and `fixtures-bootstrap-check.ps1`.
  - `Grants` checks the new table's scope, so it passes only after the apply. The list of `StateStorage` covers only the state account and does not change.
  - Each apply needs its own owner approval. Share only the redacted action summary and outcome. Stop on missing approval, changed plans or failed verification. State operations require separate approvals.
- **Backend**: the new functions and the real probe deploy through `deploy-dev`. The OpenAPI change is additive. The deploy smoke checks 401 on the new endpoints.
- **Rollout order**:
  1. Write all code and run the one final review. Its security part also clears the owner tooling revision independently.
  2. Merge a small infrastructure PR to `main`: the Terraform change, the owner tooling entries and their tests, nothing else. Check that `infra/` on `main` equals the reviewed files, so that the clearance applies to that commit.
  3. In a separate clean checkout of that `main` commit, require a clean `Bootstrap` drift check, then plan natively.
  4. The owner reviews the plan privately and explicitly approves this one apply. The agent applies exactly that plan and reads the state back.
  5. Record the apply in `infra/owner/bootstrap-applied.json` by a second PR, which the owner confirms.
  6. Require a clean `Bootstrap` and a passing `Grants`.
  7. Only then merge the feature PR. `deploy-dev` deploys the backend after the owner approves in the GitHub UI, followed by protected verification.
  8. The owner installs the app from the merged commit on the S26 Ultra and the Tab S9 for the checkpoint: sign in on both, edit name and units online, offline and on both at once, airplane mode, then check the error details and the dot.
  - The merges in steps 2 and 5 each queue a `deploy-dev` run. No deployment is approved before step 6 is clean.
- **Rollback**: revert the app and backend changes. Older app builds ignore the extra tables. Room refuses a downgrade, so the test devices clear app data (owner test data only, before Play release). Cloud rows stay in `userdata` and are ignored. Deleting the table requires a separate destructive plan, verified recovery material and explicit owner approval before the agent executes and verifies the Terraform revert in the same order as above. The README notes that the first removal of a resource must also settle the apply readback. "Who am I" returns to always reporting no cloud data.

## Open Questions

- Resolved on 2026-12-24 by the owner: the OpenAPI Generator Gradle plugin is approved, build-time only (D1, D16). The trial showed that the nullable scalar `v` works end to end with OpenAPI Generator 7.28.0 (settings in D16), so the hand-written client is not needed.
- Resolved on 2026-12-25 by the owner, after the end-of-change review: the rule for times beyond the tolerance and the accepted resend exception (D7, D9).
- The assumed parameters can be tuned without changing the approach:
  - 5 s debounce, 6 h periodic interval, 30 s initial backoff
  - 60 s clock tolerance, undo hold equal to the undo snackbar window (about 10 s) plus 1 s, 3 failures before an error, 8-minute run budget
  - 30 rows and 1 MiB per push, 100 rows per pull page, 32 KiB per row
  - the table name `userdata`
- Status and error wordings are assumed.
- Tombstone purge (D11) is deferred until volume is measured.
- Per-user rate limiting is deferred. Revisit with prod or when abuse is observed.
- Field-level encryption for health data is decided by `body-metrics` together with the step-0 security review.

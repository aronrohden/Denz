# Design

## Context

`app-shell` provides the shared components (`DenzScaffold`, `PinnedActionBar`, `DenzTopAppBar` with overflow, `StatusPill`/`StatusIcon`, `DetailPopup`, `PillRow`, undo prompts as UiState), the `DenzIcons` registry, `domain.format` (regional number formatting, strict decimal parser, region-neutral form), the Konsist rules, `quickCheck`, StrictMode, the Maestro smoke flow and the benchmarks. `local-user-settings` provides Hilt, `DenzDatabase`, the **sync-ready entity convention** (its D3), the user-preferences rule (its D5), `domain.units` (kg/lb, canonical kg storage, its D8), the debounced-autosave editor pattern and the application scope. `exercise-master-data` provides `data.masterdata` (the `equipment` table with `default_convention` and `default_increment_kg`, `default_key`, archive state), `domain.exercise` (`WeightConvention`, `LoadRules` with `betterDirection` and `nextHarder`), `DefaultIds` (name-based UUID v5 for default content, its D4), the create-on-first-valid-name editor pattern (its D12) and `PlanRoute` with the Gyms placeholder tab (its D11). `portable-format` provides the share format (its D3: envelope `format`/`schemaVersion`/`root`, sections of items with file-local `ref` and optional `defaultKey`, current `schemaVersion` 1 with the binding version rules: every added section raises `schemaVersion` by 1 with a pure migration, own DTOs, committed fixtures, `Limits` and export allowlist DTOs), the reading pipeline and `PortableError` (D4), the `UnitHandler` seam (D5: Hilt map keyed by unit type code, with planning step, preview count labels and, for root types, an export builder; the `gym` code is already reserved and refused as `UnsupportedUnit` until a handler exists), `ImportPlanner`/`ImportWriter`/`ImportReceipt` with all-or-nothing writes and undo (D6/D7), `ExportBuilder`/`ShareFileStore` (D8), and the default content bundle `assets/default_content/defaults.denz.json` (`format = "denz.defaults"`, `defaultsVersion`, `DEFAULT_CONTENT_VERSION`, `DefaultContentImporter` inserting a default only when no row with its `DefaultIds` id exists, tombstones included, defaults lint, Restore defaults) (D10). `sign-in` provides `LocalDataDetector` with per-table overrides for automatically created rows (its D9). `sync` provides the plug-in point (its D4): an entry in the ordered `SyncRegistry` in `data.sync` (code = table name, singleton flag, fields with `FieldKind` and limits), the same entry in `backend/contracts/sync-types.json` (the backend allowlist, covered by sync's generic xUnit + Azurite tests), the schema ↔ registry ↔ contract checks, server-side per-field LWW with delete wins and **tombstones final** (its D7/D11: a deleted row is never revived on the server, and device tombstones of deterministic-id rows are kept), wire time 0 and pristine rows (D10), readers hiding children whose parent is missing (D8/D11) and the two-device harness with `FakeSyncServer` (D18).

See proposal.md (Why) for motivation and `specs/gyms/spec.md` for the required behaviour. This design reuses the items above by name and does not redefine them.

Constraints that shape the approach:
- `workout-logging` calls the weight lookups on every stepper tap and for every "+weight" suggestion, and the plate calculator calls them on every target change. They must be pure, total (always answer, never throw) and fast.
- Programs are gym-neutral, and `program-editor` does not exist yet. Support information must take a plain set of equipment ids, not a program.
- Inventories are collections, so they are child tables under the convention. Two devices may create the "same" child (Cable at Home) offline, which must not end up twice after sync.
- Weights are canonical kg `Double`s, but lb users enter lb values (5 lb = 2.26796185 kg). Step grids must round-trip to clean display values in both units.

## Goals / Non-Goals

**Goals:**
- One pure `domain.gym` package with the weight profile, step, available-weights, plate and support rules, used by this change's UI and by `workout-logging`, `program-editor` and `recovery-validation`.
- Three tables that follow the sync-ready entity convention with no allowlist entry, plus one user-preference field for the default gym.
- Lookups that always answer: with no gyms, a missing default or broken data, they fall back to "everything available" with default increments.
- Concurrent offline creation of the same inventory entry or plate merges into one row without de-duplication logic, and removing and re-adding an entry or plate is always a field edit, never a delete, so it never conflicts with sync's final tombstones.

**Non-Goals:**
- No persistent cache of computed weights, plate tables or support results (they are derived and recomputed).
- No gym-reference seam (like `ExerciseReferenceCheck`) for logs. Gyms are deleted with a tombstone. `workout-logging` stores what it needs from the gym in its own log (dependency noted for that change, assumed).
- No backend code. The backend learns the new types only through the `sync-types.json` contract entries (D11).
- No two-pane layout on tablets. The gym editor uses the capped content width from `local-user-settings` D10.

## Decisions

### D1. Dependencies and lean-architecture justification

No new dependency. Used:

| Need | Provided by | Status |
|---|---|---|
| Tables, reactive reads, migration | Room (from `local-user-settings`) | Platform |
| Injection | Hilt | Platform |
| Gym editor route in the Plan graph | Navigation Compose | Platform |
| Deterministic child ids (D3) | `DefaultIds` (from `exercise-master-data`, JDK `MessageDigest`) | Existing |
| Number input and display | `domain.format`, `domain.units` | Existing |

Plate and step rules are domain-specific and small. No library covers gym plate loading, so they are custom pure Kotlin with property-based style unit tests (hand-written generators, no new test library).

### D2. Package layout additions

```
dk.rohden.denz.domain.gym      DetailKind, WeightProfile (Range, Bar, Increment, Free), PlateSet (Limited, Unlimited),
                               steps and available weights, PlateSolver, GymSupport rules, DefaultGymResolver,
                               validation rules, bar-weight defaults, unlimited plate sets per unit
dk.rohden.denz.data.gym        entities, DAOs, GymRepository, GymWeights (lookup facade), GymSupportReader,
                               GymUnitHandler (portable-format UnitHandler for `gym`, D10)
dk.rohden.denz.portable.format (exists) + V2 gym DTOs, V1 → V2 migration, gym Limits (D10)
dk.rohden.denz.data.sync       (exists) + SyncRegistry entries; DefaultIds.derived (D3, D11)
backend/contracts              (exists) sync-types.json + the three gym types (D11; contract data, no backend code)
dk.rohden.denz.gyms.ui         Gyms tab content, GymsViewModel, GymEditor screen + ViewModel, equipment detail
                               sheet, plate sheet
dk.rohden.denz.plan.ui         (exists) Gyms tab hosts gyms.ui content instead of the placeholder
```

- `domain.gym` is shared by this change and three later features, which meets the "shared by 2+ features" rule. It depends only on `domain.exercise` and `domain.units` (pure).
- `data.gym` is shared data, like `data.masterdata`, because `workout-logging` and `program-editor` read it.
- `data.gym` and `portable.data` depend on each other, because the gym unit handler lives in `data.gym`, next to the DAOs it uses: `GymUnitHandler` implements `UnitHandler` and uses the plan and export types from `portable.data`, while `GymSharing` (export) and `DefaultContentImporter` (default gym) in `portable.data` call `GymUnitHandler` directly. Import reaches it only through the `UnitHandler` map. Accepted, as both are data packages of the same module.
- Konsist (app-shell D18, local-user-settings D13, exercise-master-data D16) is extended in D13.

### D3. Tables

All three tables **follow the sync-ready entity convention** (local-user-settings D3). Only their own fields are listed. All weights are canonical kg `REAL`.

| Table | Field | Type | Notes |
|---|---|---|---|
| `gym` | `name` | TEXT NOT NULL | validated (D12) |
| | `everything_available` | INTEGER NOT NULL (0/1) | 1 for new and default gyms |
| | `plates_unlimited` | INTEGER NOT NULL (0/1) | 1 by default |
| | `default_key` | TEXT (nullable) | `gym.default` for the bundled default gym, never edited |
| `gym_equipment` | `gym_id` | TEXT NOT NULL, indexed | parent, never changed |
| | `equipment_id` | TEXT NOT NULL, indexed | never changed |
| | `available` | INTEGER NOT NULL (0/1) | |
| | `range_from_kg`, `range_to_kg`, `range_step_kg` | REAL (nullable) | all three or none form a valid range (D6) |
| | `bar_weight_kg` | REAL (nullable) | `NULL` = default bar weight (D6) |
| `gym_plate` | `gym_id` | TEXT NOT NULL, indexed | parent, never changed |
| | `weight_kg` | REAL NOT NULL | never changed. A different weight is another row |
| | `pairs` | INTEGER NOT NULL | 0–20. 0 = removed from the plate set (the row stays) |
| `user_preferences` (exists) | `default_gym_id` | TEXT (nullable) | user preference. `NULL` and `_changed_at = 0` for the existing row |

- **Derived child ids (assumed; the convention's "derived-key rows" exception, local-user-settings D3):** a `gym_equipment` id is a UUID v5 of `gym_equipment:<gym_id>:<equipment_id>`, and a `gym_plate` id a UUID v5 of `gym_plate:<gym_id>:<weight in whole grams>`. `DefaultIds` gains a `derived(table, parts)` function so it stays the only name-based UUID source (Konsist). Two devices that mark Cable available at Home offline therefore write the same row, and sync merges it per field. The gym row itself keeps a random id (or the `DefaultIds` id for `gym.default`).
- **Derived-id rows are never deleted on their own.** Because sync's tombstones are final (sync D7/D11), a tombstoned derived row could never come back, and re-adding the same equipment or plate weight would be impossible. Removal is therefore a field: availability is `available`, and removing a plate sets `pairs = 0`. Re-adding the same plate weight, on this or another device, is a field edit of `pairs` on the same row and merges per field (later change wins). Write rule: "set with a derived id" = insert when no row exists, otherwise a field change on the live row.
- A derived-id row is tombstoned only together with its gym (convention parent rule) and restored with it by the gym's undo inside sync's undo hold. Once a gym's tombstone has synced, the gym and its children are final, which matches "delete wins". Import always creates a new random gym id (D10), so a gym's derived ids are never reused.
- Rows exist only for gyms that were configured. A gym that never left "everything available" has no `gym_equipment` rows. Rows with `pairs = 0` are not part of the plate set anywhere (editor, profiles, export, counts).
- The default gym is a user preference, not a flag on `gym`. One field with last-write-wins makes "exactly one default" hold after any merge, where a per-gym flag could end with two defaults.

Alternatives considered: a per-gym `is_default` flag was rejected (two devices produce two defaults). Deleting a removed plate row and reviving its tombstone on re-add was rejected, because sync never revives a tombstone (delete wins), so re-adding would silently fail on the server. Random child ids with de-duplication by (gym, equipment) and (gym, weight) on read was rejected, because every reader and the sync merge would need the rule, and two duplicate rows could disagree on availability or pairs. Storing the inventory as one JSON column on `gym` was rejected by the convention (no per-field merge).

### D4. Default gym and its resolution

- The bundled default gym is one item in the new `gyms` section of `portable-format`'s bundle `defaults.denz.json` (D10): `defaultKey` `gym.default` (exercise-master-data D4 key form, prefix `gym.`, slug `default`), name "My gym" (plain English data like the other bundle names, assumed), `everythingAvailable = true`, `platesUnlimited = true`, no equipment entries and no plates. This change raises the bundle's `defaultsVersion` and `DEFAULT_CONTENT_VERSION` by 1, so existing installs add it on their next start. `DefaultContentImporter` applies it through the gym handler's defaults plan: id `DefaultIds("gym", "gym.default")` (name `gym:gym.default`), `default_key = gym.default`, every `_changed_at = 0`, inserted only if no row with that id exists, tombstones included (portable-format D10), so edits and deletions stay. Untouched, it is a pristine row that no device uploads (sync D10).
- Restore defaults (portable-format D10) applies the same absent-only rule to the default gym through the gym handler: inserted when no row with its id exists, never revived when tombstoned. Gyms have no archive state, so there is nothing to un-archive.
- `LocalDataDetector` (sign-in D9) gains an override for `gym` with portable-format D11's criterion (`default_key IS NULL OR local_revision > 1 OR deleted_at IS NOT NULL`), so an untouched default gym is not local data. `gym_equipment` and `gym_plate` rows are only created by the user and count by default.
- `DefaultGymResolver` (pure) decides the effective default from the live gyms and `default_gym_id`:
  1. the gym with that id, if live;
  2. otherwise the oldest live gym by `created_at`, ties broken by id (assumed);
  3. otherwise a virtual gym with everything available that has no row and is never shown in the list.
- The resolved default is derived and never written back, so a deletion on another device never triggers writes on every device. "Set as default" writes `default_gym_id`.
- Delete refuses the resolved default inside the same Room transaction, which keeps "one default while gyms exist" true locally.
- Before the bundled content has been imported on a very first launch, lookups use the virtual gym, so `workout-logging` never sees "no gym".

### D5. Inventory and detail kinds

- `DetailKind` follows the equipment type's `default_convention` (`WeightConvention` from `domain.exercise`): `total_incl_bar` → **Bar**; `per_hand`, `single`, `stack` → **Range**; `bodyweight`, `weighted`, `assisted` and unknown codes → **AvailabilityOnly** (assumed). Changing an equipment type's default convention changes which detail is shown, and stored detail values stay in their columns.
- Effective availability of equipment E at gym G: G has everything available → available. Otherwise the `gym_equipment` row's `available`, and a missing row → not available. The equipment with `default_key = equipment.bodyweight` is always available and never listed (assumed).
- Switching "Everything available" off for a gym with no `gym_equipment` rows creates rows for every live, non-archived equipment type with `available = 1` and no detail, in one transaction. Later switches only flip `everything_available`. Rows stay.
- The editor lists available types first, then not available, each sorted by name with the locale collator. Archived types appear only while their row is available. Rows for deleted or missing equipment are ignored.

### D6. Weight profiles and steps (`domain.gym`, pure)

`WeightProfile` is built for (gym, equipment, row, user unit) and has four forms:

| Form | When | Available weights | Step up / down from v |
|---|---|---|---|
| `Range(from, to, step)` | Range kind with a valid stored range | `from + k·step` for k ≥ 0 while ≤ `to` | the next grid value above / below v. None above `to` or below `from` |
| `Bar(bar, plates)` | Bar kind | `bar + 2·s` for every per-side sum s the plate set allows (D7) | the next loadable total above / below v |
| `Increment(step)` | no valid gym detail, equipment has a default increment of at least 0.004 kg | `k·step` for k ≥ 1 up to 500 kg (assumed bound) | `v + step` / `v − step` (none when below 0) |
| `Free` | no detail and no default increment | none | none |

- Bar kind always gives `Bar`: the bar weight is the row's `bar_weight_kg` if valid, otherwise the default for the equipment's `default_key` (`equipment.barbell` 20, `equipment.ez_bar` 10, `equipment.trap_bar` 25, `equipment.smith_machine` 15 kg, any other bar type including custom ones 20 kg, all assumed; keys from exercise-master-data D5). The plate set is the gym's present plates (`pairs` 1–20, at most 20 weights) when the gym is configured and `plates_unlimited = 0`, otherwise the unlimited set for the user's unit (25, 20, 15, 10, 5, 2.5, 1.25 kg, or 45, 35, 25, 10, 5, 2.5 lb, assumed). The everything-available gym therefore steps a barbell by 2.5 kg from the bar, matching the barbell's default increment.
- Arithmetic is on kg `Double`s. Grid values are computed as `from + k·step` (never accumulated). Comparisons use a tolerance of 0.5 g (assumed). Off-grid values step to the neighbouring grid values. This keeps lb grids (5 lb steps stored as kg) displaying as clean lb values.
- Lookups are direction-neutral (up/down). `workout-logging` combines them with `LoadRules.betterDirection` from `domain.exercise`: the "+weight" suggestion is step up, and for assisted it is step down. Per hand, single and stack values are per implement, which is the same scale as the entered value, so no conversion happens here.
- Invalid stored detail (a step below 0.004 kg, `from > to`, values outside D12 bounds, a partial range) is treated as absent: Range kind falls back to `Increment`/`Free`, an invalid bar weight to the default, and invalid plates are dropped. If more than 20 present plate weights arrive (for example through sync), only the 20 heaviest are used, which keeps the solver bounded. A default increment below 0.004 kg also counts as absent, which gives `Free`. The limit is just under 0.01 lb, the smallest step that can be entered, and keeps a stored value from producing millions of weights.
- `GymWeights` (in `data.gym`) is the facade for later features: `observe(gymId?, equipmentId): Flow<EquipmentAtGym>` with availability and the profile (`null` gym id = resolved default), and a suspend `snapshot(...)` for one-off reads. The profile's pure functions answer `availableWeights()`, `stepUp(v)`, `stepDown(v)` and `plates(target)` (D7).

### D7. Plates per side (`PlateSolver`, pure)

- Per-side sums are enumerated with a bounded dynamic programme over the plate denominations (count = pairs for a limited set, as many as fit for unlimited). Sums are bounded to 250 kg per side (assumed) for limited and unlimited sets alike, so heavier loads of a large limited set are not offered. The table is a compact array, not a sparse map: its index counts sums in the greatest common number of grams of the plates (1.25 kg for the unlimited kg set), with plate weights rounded to whole grams. For each sum the solver keeps the best combination: fewest plates, then lexicographically heavier plates first. Totals are recomputed from exact plate weights.
- `plates(target)` returns `Exact(perSide)` or `Nearest(lower?, higher?)`, each with its per-side plates heaviest first. A target below the bar returns `Nearest(lower = null, higher = bar alone)`.
- The sum table is built once per (gym, bar weight, plate set, unit) on `Dispatchers.Default` when the profile is created and held in the profile object. A typical set yields a few hundred to a few thousand sums, so building takes well under 10 ms and each query is a binary search.

### D8. Gym support (`domain.gym`, pure, and `GymSupportReader`)

- `supportFor(required: Set<equipment id>, gyms, inventories, equipment)` returns, for each live gym ordered default first then by name, `Supported` or `Missing(equipment ids sorted by name)`. Everything-available gyms and the Bodyweight type are always available. Required ids that are deleted or unknown are ignored. Archived types count normally. With no live gym the result is one stand-in entry for the virtual everything-available gym (D4): `Supported`, with no id and no name (both `null`).
- `GymSupportReader.observe(required): Flow<List<GymSupport>>` combines the gym, `gym_equipment`, equipment and preference `Flow`s on `Dispatchers.Default`. `program-editor` passes the equipment ids of the program's planned equipment options. `recovery-validation` may show the same result in its pills. Neither stores it.
- Support covers availability only. Weight-range fit is out of scope (proposal).

### D9. Screens

- **Shared patterns**: every screen uses `DenzScaffold`, `DenzTopAppBar` and `DenzIcons`, one `UiState` per screen (app-shell D4), optimistic writes on the application scope, and undo prompts as UiState.
- **Gyms tab** (in `PlanRoute`, replacing the placeholder): `GymsViewModel` scoped to the Plan root back stack entry, so tab switches keep state. A `LazyColumn` with stable keys (gym id). Rows show the name, a `StatusPill` "Default" (star icon) with a `DetailPopup` explanation, and the summary ("Everything available" / plural "N equipment types", counting available non-Bodyweight types). A trailing overflow icon and long-press open Set as default, Export and Delete. For the default gym, Delete is replaced by a disabled entry with a hint. The pinned action is "New gym". The top bar has no gym-specific overflow (import uses `portable-format`'s entry, assumed). The empty state shows a short text with the pinned "New gym".
- **Gym editor** (route `GymEditor(gymId: String?)` in the Plan graph): create-on-first-valid-name (exercise-master-data D12), draft in `SavedStateHandle`, 300 ms debounced per-field writes, flush on close. Content in a `LazyColumn`:
  - name field with inline errors;
  - "Default gym" switch row: off → on sets the default. On is shown disabled with supporting text (spec);
  - "Everything available" switch row;
  - when off: the equipment section (D5 order) with an availability switch per row and the detail summary ("2–40 kg, step 2", "Bar 20 kg", "Default step +4 kg", "Available"); tapping a Range or Bar row opens a bottom sheet with From/To/Step or bar weight fields, inline errors and a "Use default" action that clears the detail;
  - when off: the plates section with an "Unlimited plates" switch and, when that is off, plate rows for present plates (weight, `IntStepper` pairs 1–20 from `designsystem`, remove with undo) and an "Add plate" row that opens a sheet with weight and pairs. Adding a weight whose row exists with `pairs = 0` sets its `pairs` (D3).
- All weights go through `domain.units` and app-shell's strict parser and formatter. Range fields show the unit symbol. The editor recomposes values when the user's unit changes, and stored values do not change.
- Delete of a gym is a tombstone with app-shell undo. Undo restores the gym and its children in one transaction (convention restore, inside sync's undo hold). The same transaction first checks the name against the live gyms (D12): if another live gym has taken it, nothing is restored, the gym and its children stay tombstoned, and the UI shows a message (string resource) that the name is already used. Removing a plate sets `pairs = 0`, and its undo sets the previous `pairs` back (field edits, D3).

### D10. Portable-format gym unit

This decision follows portable-format's binding version rules (its D3) and plugs in only through its seams (D4–D10). The envelope, reading pipeline and safety checks are unchanged.

- **Format version 2.** The `gyms` section is added to the envelope, so `schemaVersion` becomes 2 (current). V2 keeps its own DTO set. The pure migration V1 → V2 is an identity on the V1 sections (V1 has no gyms). Every committed V1 fixture still imports, and V2 gets its own committed fixtures (a configured gym, an everything-available gym, a gym with custom equipment). A V2 file opened by an app that supports only V1 gets `NewerVersion` (portable-format D4).
- **Section `gyms`** (items with the common `ref` and optional `defaultKey`, export allowlist DTO):

| Field | Type | Rules |
|---|---|---|
| `name` | string | D12 name rules (1–40 code points, no control or bidirectional control characters) |
| `everythingAvailable` | boolean | |
| `platesUnlimited` | boolean | |
| `equipment` | array of `{ equipment, available, rangeFromKg?, rangeToKg?, rangeStepKg?, barWeightKg? }` | `equipment` is a `ref` to an item of the file's `equipment` section (reference type checked, "gym → equipment" direction of portable-format D3); refs unique per gym; at most 200 entries; numbers per D12 in kg |
| `plates` | array of `{ weightKg, pairs }` | weights unique in whole grams; pairs 1–20; at most 20 entries |

- `Limits` gains `gyms` ≤ 20 per file (assumed; a share file has one root gym, the bundle one default gym). Totals stay under portable-format's 5,000-item and 1 MiB caps.
- **Export** (`GymUnitHandler`'s export builder, through `ExportBuilder` and `ShareFileStore`): root type `gym`, the gym's name, both flags, its `gym_equipment` rows whose equipment is live (default types always; custom types only when available, since a missing entry already means not available), with their valid detail values, and only present plates (`pairs` ≥ 1). Rows whose equipment type has a default convention this app version does not know (for example synced from a newer version) are left out, default and custom types alike, because the file could not be imported with them. The importer then sees that equipment as not available in a configured gym. Referenced equipment is written as items of the `equipment` section (default types with their `defaultKey`, custom ones without, as portable-format D8 does). Not exported: ids, the gym's `default_key`, `default_gym_id`, timestamps, revisions, removed plates (`pairs = 0`) and anything outside the gym. The share file name falls back to "Denz gym" (string resource).
- **Import planning** (the gym handler's step in `ImportPlanner`, after equipment): equipment references resolve through portable-format D6 (bundle defaults reused by key, custom types matched by name or created). A gym item is always **Create**: a `defaultKey` on a gym in a share file is ignored, so importing someone's default gym never resolves to the local default gym. The preview gets the gym's name as root and the count labels "adds gym '<name>' with N equipment types" (N = available non-Bodyweight types, plural string resource), or "adds gym '<name>' with everything available" when the gym has everything available, plus portable-format's created and reused equipment counts.
- **Import writing** (inside `ImportWriter`'s transaction): a new random gym id from `IdGenerator`, child ids derived from it (D3), so no row is ever planted under an existing or default identity. Name collisions among live gyms get " (2)", " (3)" … (assumed), checked inside the transaction. `default_gym_id` is never written. `ImportReceipt` lists the gym, its children and any created equipment, so portable-format's undo tombstones them together.
- **Validation** reuses the D12 rules: one violation rejects the whole file with `Invalid(category)` and saves nothing.
- **Defaults plan** (bundle only): the gym item with `defaultKey` `gym.default` follows D4. The defaults lint gains: gym keys use the `gym.` prefix and the bundle has exactly one gym.
- `GymUnitHandler` lives in `data.gym` and is registered in portable-format's `UnitHandler` map under `gym`, which makes `data.gym` and `portable.data` depend on each other (D2). It is root-capable, so `gym` files are no longer refused as `UnsupportedUnit`.

### D11. Sync integration

Plugs in exactly as sync D4 prescribes: one `SyncRegistry` entry per table appended after exercise-master-data's entries (registry order = parents first), the same entries in `backend/contracts/sync-types.json`, and the two-device harness for the scenarios. Codes equal the table names. None is a singleton. Limits mirror D12, and the server re-checks them as untrusted input:

| Code | Fields |
|---|---|
| `gym` | `name` text max 40; `everything_available` boolean; `plates_unlimited` boolean; `default_key` text nullable max 100 |
| `gym_equipment` | `gym_id` ref; `equipment_id` ref; `available` boolean; `range_from_kg`, `range_to_kg` real nullable 0–500; `range_step_kg` real nullable 0–50; `bar_weight_kg` real nullable 0–50 |
| `gym_plate` | `gym_id` ref; `weight_kg` real 0–50; `pairs` integer 0–20 |
| `user_preferences` (exists) | + `default_gym_id` ref nullable |

- The server's bounds are inclusive (sync's `real` kind has `min`/`max`). Strict "> 0" rules and the "From ≤ To" rule are re-checked by readers (D6), which treat a violating row as absent.
- Derived child ids (D3) make concurrent creations one entity on the server. Because derived rows are never tombstoned on their own, removal and re-adding are per-field changes and never meet a final tombstone.
- The untouched default gym is pristine (every `_changed_at = 0`) and never uploaded (sync D10). Its tombstone and edits upload normally.
- Partial arrival: children before their gym stay hidden (readers join on live gyms, sync D8/D11 rule). Inventory rows for equipment not yet arrived are ignored until it arrives.
- Backend: no code. Sync's generic xUnit + Azurite tests iterate over the contract and cover the new types. Clients that push before the backend with the new contract is deployed get per-row rejections, which sync retries when the registry version changes (sync D12).

### D12. Validation rules (`domain.gym`, pure)

| Value | Rule | Error type |
|---|---|---|
| Gym name | trimmed, 1–40 code points, no control characters or line breaks, unique ignoring case (`Locale.ROOT` lower case) among live gyms | empty, too long, invalid characters, duplicate |
| Range From / To | > 0 and ≤ 500 kg or the lb equivalent, at most 2 fraction digits in the display unit, From ≤ To. From empty → Step | per parser rejection, out of range, from above to |
| Range Step | > 0 and ≤ 50 kg or the lb equivalent, at most 2 fraction digits | per parser rejection, out of range |
| Bar weight | ≥ 0 and ≤ 50 kg or the lb equivalent, at most 2 fraction digits | per parser rejection, out of range |
| Plate weight | > 0 and ≤ 50 kg or the lb equivalent, at most 2 fraction digits, unique among the gym's present plates (whole grams) | per parser rejection, out of range, duplicate |
| Plate pairs | whole number 1–20 when entered (0 is written only by Remove, D3) | out of range |
| Plate count | at most 20 present plate weights per gym | too many |

- The duplicate rule also applies when a gym's deletion is undone: a name taken by another live gym in the meantime refuses the undo (D9).
- Values are parsed with app-shell's strict decimal parser in the display unit, then converted to kg with `domain.units`. Messages are string resources chosen in the UI from the error type. Invalid values are never written.
- Readers re-validate stored and synced values (D6). Over-long names are cut for display with an ellipsis.

### D13. Konsist and checks added

| Rule | Purpose |
|---|---|
| `gyms.ui`, `data.gym` and `domain.gym` are allowed packages. `domain.gym` imports only `domain..` and the JDK/Kotlin standard library | layout, pure domain |
| `gyms.ui` and `plan.ui` never import `data.gym` `*Dao`/`*Entity` | no Room in UI |
| `DefaultIds` remains the only caller of name-based UUID creation (now also for derived child ids), and its allowed callers (`data.masterdata`, `portable.data`, portable-format D15) gain `data.gym` | one identity rule |
| No DAO in `data.gym` deletes or tombstones a `gym_equipment` or `gym_plate` row except through the gym's parent delete | derived-id rows never meet a final tombstone (D3) |

### D14. Database migration

- `DenzDatabase` version +1 from the version current at apply time: the three tables with indexes on `gym_id` and `equipment_id`, and the `user_preferences.default_gym_id` column (`NULL`, `_changed_at = 0`). Auto-migration where it applies, otherwise manual. Tested with `MigrationTestHelper` in `connectedCheck`. The schema convention test covers the new tables with no allowlist entry.

### D15. Test harness for this change

| Area (spec requirement) | Test type | Runs in |
|---|---|---|
| Profiles, steps, available weights, off-grid and bounds, fallbacks, invalid detail, `PlateSolver` (exact, nearest, beyond set, below bar, fewest plates, kg and lb sets), support rules, `DefaultGymResolver`, validation rules, derived ids | Pure JUnit with da-DK/en-US where formatting is involved, plus generated-input checks (every step result is an available weight; plates always sum to the reported total) | quickCheck |
| Lookup timing for 1,000 calls and support for 20 gyms × 50 equipment types | JVM micro-timing tests with generous bounds | quickCheck |
| Schema convention on new tables, migration | JVM schema test; `MigrationTestHelper` | quickCheck / `connectedCheck` |
| Repositories: create-on-first-valid-name, first switch-off populating rows, availability, ranges, plate removal as `pairs = 0` and re-adding the same weight as a field edit on the same derived row (no tombstone ever written for a child on its own), default resolution, delete refused for the default, delete/undo of gym and children, undo refused when the name was taken, untrusted stored values (including more than 20 present plates), `LocalDataDetector` override for an untouched, edited and deleted default gym | Robolectric + in-memory Room + Turbine, fake `Clock`/`IdGenerator` | quickCheck |
| ViewModels: Gyms tab ordering and summaries, editor draft and debounced writes with process-death restore, undo prompts, unit switch | JUnit + coroutines-test + Turbine with fake repositories | quickCheck |
| Screens: Gyms tab, empty state, default pill popup, editor sections, sheets with inline errors, 200% font, tablet width, TalkBack | Compose UI tests on Robolectric + Roborazzi matrix with ATF checks | quickCheck |
| Gym unit (V2): DTO round-trip and committed V2 fixtures, V1 fixtures still importing through the V1 → V2 migration, V2 file refused as `NewerVersion` by a V1-only reader fixture, export allowlist (no ids, keys, default choice, removed plates), preview line, name suffix, never default, `defaultKey` on a shared gym ignored, equipment refs resolved through portable-format's planner, rejection of invalid content, bundled default gym idempotence and the defaults lint, `defaultsVersion` bump adding the gym once on an existing install, Restore defaults never reviving a deleted default gym | JVM tests on the DTOs, validator and lint; Robolectric import, export and default-content tests through `portable-format`'s pipeline | quickCheck |
| Sync registration and merge: registry ↔ schema ↔ `sync-types.json` checks and hash, mapping round-trip per field including nulls and derived ids, per-field merge, delete wins, default chosen on two devices, same equipment/plate on two devices → one row, plate removed on one device and re-added on the other, children before parent, pristine default gym not uploaded | `sync`'s registry checks and two-device fake-server harness (JVM); sync's generic backend tests over the contract | quickCheck / `dotnet test backend` |
| Journey: offline first launch → Plan → Gyms → default gym → new gym "Home" → configure inventory, dumbbell range, plates → set as default → export → delete with undo | Maestro flow (smoke tag), StrictMode clean | CI `android-device` |
| Frame timing on the Gyms tab and editor | Macrobenchmark and baseline profile journeys extended | nightly |

## Performance

- **Main-thread impact**:
  - All reads are Room `Flow`s mapped to UiState on `Dispatchers.Default`. The main thread only renders. No spinner is shown for local data.
  - Plate sum tables and support results are computed on `Dispatchers.Default` and held in memory with the profile. They are rebuilt only when the gym's data or the user's unit changes.
  - Writes are optimistic: UiState first, then debounced per-field writes on the application scope. The first switch-off of "Everything available" writes about 15 rows in one short background transaction.
  - Lists are lazy with stable keys and stable row models.
- **Expected latency** (assumed targets):
  - `stepUp`/`stepDown`/`plates` queries under 1 ms each on the S26 Ultra once the profile is built (binary search or arithmetic). Building a profile with a plate table under 10 ms.
  - Support results for 20 gyms × 50 equipment types within one frame (16 ms) of an inventory change. Computation itself well under 1 ms.
  - Gyms tab first frame with data from a warm database under 50 ms after selecting the tab.
  - The app-wide frame target (≥ 95% of frames within the deadline, P99 ≤ 50 ms) while scrolling the Gyms tab and the gym editor.
  - Startup targets unchanged. Nothing in this change runs on the startup path beyond `portable-format`'s existing background default-content import.
- **How measured**: JVM micro-timing tests for lookups, plate tables and support (generous bounds against flakiness); the frame-timing macrobenchmark and baseline profile journeys extended with the Gyms tab and editor, with the nightly 10% regression alert (app-shell D20/D23); the StrictMode-clean Maestro flow; the Compose stability check covering the new UiState and row models.

## Security

- **Secretless**: confirmed. No new keys, tokens, permissions, network endpoints or CI secrets. Sync uses `sync`'s authenticated, secretless channel unchanged. No exception is requested.
- **Assets**: gym names and equipment inventories. User data, not sensitive health data, and no location. Stored in the app-private Room database under the existing at-rest protections. Auto-backup stays off.
- **Trust boundaries**: (1) user input in names and weight fields; (2) imported portable-format files from anywhere (most exposed input); (3) rows read from disk or received through sync; (4) the bundled default gym (build-time trusted).
- **Untrusted inputs**:
  - Names are validated for length in code points and control characters. Numbers go through app-shell's strict parser with ranges and precision (D12).
  - Imported gym units are validated field by field with count limits before anything is saved, inside `portable-format`'s size limits and strict parsing. Unknown equipment references resolve through its dependency rules. The import never writes ids, default choices or anything outside the gym, and a `defaultKey` on a shared gym is ignored, so a file cannot overwrite or impersonate the default gym.
  - Synced and stored values are re-validated on read: invalid ranges, bar weights and plates fall back to defaults (D6), so a malformed row cannot produce wrong steps, unbounded loops or crashes. The plate solver is bounded by per-side and count limits, so a hostile plate set cannot exhaust memory or CPU.
  - All SQL uses Room parameterised queries.
- **Authn/authz**: unchanged. Synced rows are partitioned by the signed-in user's object id (`sync`).
- **Data in transit**: only through `sync`. Exported files leave the device only when the user shares them, and contain no personal data beyond the gym name the user typed.
- **Logging and privacy**: names and values are never logged.

## Cost

No cost impact. No Azure resource or paid service is added. When signed in, gyms add a few dozen Table Storage entities per user (about 1 gym row, up to about 15 inventory rows and up to 20 plate rows per configured gym) and a few transactions per edit, negligible within the approved dev estimate (< $1/month, azure-foundation). Pricing source: https://azure.microsoft.com/pricing/details/storage/tables/. Cheaper alternatives are not applicable.

## Risks / Trade-offs

- [Derived child ids use the convention's derived-key exception] → Limited to `gym_equipment` and `gym_plate`, computed only in `DefaultIds` (Konsist), and recorded as assumed for owner confirmation. Without it, duplicates after offline edits would need read-time and merge-time de-duplication. A future tombstone purge (sync D11) must exempt these rows like other deterministic-id rows, which only matters for children of deleted gyms that readers hide anyway.
- [Removed plates stay as rows with `pairs = 0`] → A user who adds and removes many different weights keeps a few small rows per gym. They are never shown, exported or counted, and readers bound the solver to 20 present plates. Accepted.
- [Per-field merge of From/To/Step can combine values from two devices into an invalid range, for example From 30 from one device and To 20 from the other] → Readers treat an invalid range as absent (default increment applies), the row shows the default step, and the next edit writes a valid range. Accepted for the rare concurrent case.
- [A plate weight entered in lb (2.5 lb = 1.134 kg) and the same weight entered in kg on another device round differently and produce two plate rows] → Derived ids use whole grams, so equal entries in the same unit match. Mixed-unit entry is outside scope (mixed-unit gyms are future).
- [The resolved default changes silently when the default gym is deleted elsewhere] → Spec'd behaviour (oldest remaining). The Default pill makes it visible, and `workout-logging` shows the gym at workout start.
- [Raising `schemaVersion` to 2 means files shared from this version cannot be opened by older app versions] → Older apps show portable-format's "update Denz" message, which is its designed behaviour. `program-editor` raises it again for its units.
- [Bar defaults and the unlimited plate sets are assumptions] → One table each in `domain.gym`, reviewed by the owner in the PR, and changing them does not change the approach.
- [The fallback `Increment` profile steps relative to the current value, so off-grid values stay off-grid, unlike Range] → Intended. Without gym detail there is no real grid, and `v ± default increment` is what the brief asks for.
- Trade-off: one range per equipment type per gym cannot model irregular dumbbell racks (for example 1 kg steps to 10 kg, then 2.5 kg). Accepted for now (proposal non-goal).

## Migration Plan

- Database: version +1 with a tested migration (D14). Existing installs get empty gym tables, and the raised `defaultsVersion` makes `portable-format`'s default-content import add the default gym on the next start. Until then, lookups use the virtual everything-available gym.
- Portable format: `schemaVersion` 2 with the V1 → V2 migration and fixtures (D10). V1 files keep importing.
- The Gyms placeholder in `PlanRoute` is replaced by the Gyms tab. No user data existed there.
- Rollout: the existing required checks (`android-quick`, `android-assemble`, `android-device` and the backend checks, which run because `backend/contracts/sync-types.json` changes). No new required checks. The backend deploy from `main` carries the new contract.
- Rollback: revert the PR. An older build refuses the newer database version, so test devices need app data cleared (owner test data only, before Play release). Synced gym entities stay in Table Storage and are ignored by older clients.

## Open Questions

- Owner confirmation of the derived child ids and "removal is a field" (D3). If rejected, child rows need random ids and `sync` and every reader must de-duplicate inventory and plate rows by (gym, equipment) and (gym, weight).
- Bar weight defaults (`equipment.barbell` 20, `equipment.ez_bar` 10, `equipment.trap_bar` 25, `equipment.smith_machine` 15, other bar types 20 kg), the unlimited plate sets (kg and lb) and the default gym's name "My gym": owner review in the PR.
- lb-native default increments for the fallback profile (also open in `exercise-master-data`).
- Whether a later change adds several ranges per equipment type or explicit weight lists for irregular racks.
- For `workout-logging`: what a log stores about the gym (id and a name snapshot are assumed), since gyms can be deleted.

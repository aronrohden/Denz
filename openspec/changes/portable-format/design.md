# Design

## Context

`app-shell` provides the shared components (`DenzScaffold`, `PinnedActionBar`, `DenzTopAppBar` with overflow, `StatusIcon`, `DetailPopup`, undo prompts as UiState per app-shell D4), the `DenzIcons` registry, `domain.format` with the region-neutral value form (app-shell D14), the Konsist rules (D18), `quickCheck` (D19), StrictMode (D21), the Maestro smoke flow (D22) and the benchmarks (D23). `local-user-settings` provides Hilt, `DenzDatabase`, the **sync-ready entity convention** (its D3), the user/device preference split (D5), the application scope and `IdGenerator`/`Clock` (D9), the Settings screen (D10) and Profile with its Data section placeholder. `exercise-master-data` provides `data.masterdata` (muscle groups, equipment, variations, exercises, options, their repositories and validation rules in `domain.exercise` D8/D9), generated exercise names (`ExerciseNames`, D18), archive versus delete (D6), `ExerciseReferenceCheck` (D7), **deterministic default ids** (D4: snake_case `default_key` such as `exercise.chest_press` plus UUID v5 from `DefaultIds`, change times 0, a tombstoned default is never re-inserted), the starter set with its seeder and the `LocalDataWiper` hook that clears `starter_set_version` and seeds again (D5), and, in its D14, the `SyncRegistry`/`sync-types.json` entries for its five tables and the five `LocalDataDetector` overrides for them. `sign-in` provides `LocalDataDetector` with per-table overrides for automatically created rows and `LocalDataWiper` (its D9). `sync` provides the `SyncRegistry` in `data.sync` and the shared contract `backend/contracts/sync-types.json` with their schema ↔ registry ↔ contract checks (its D4), the wire time 0 rule for default-valued fields and pristine rows, so an untouched default item is never uploaded by any device (its D10), delete wins with tombstones final on the server and kept on devices for deterministic-id rows (its D7/D11), and the two-device harness with `FakeSyncServer` (its D18). Imported and default rows are ordinary rows of the types exercise-master-data already registered.

This design reuses all of these by name and does not redefine them. See proposal.md (Why) for motivation and `specs/portable-format` and `specs/default-content` for the required behaviour.

Constraints that shape the approach:
- Files come from anyone. They are hostile input crossing into the single source of truth (Room), so every check must happen before the first write.
- Later changes (`gyms`, `program-editor`) must add gym, session, routine and program units without changing the envelope, the reading pipeline or the safety checks.
- Default content must arrive through the same import path, yet keep `exercise-master-data`'s identity rules: one deterministic id per default item, never resurrected, never overwriting edits.
- The UI must never wait: first launch, file reading and saving all run in the background.

## Goals / Non-Goals

**Goals:**
- One versioned envelope with a section per unit type, defined once (D3), so later unit types plug in through a small handler seam (D5).
- One reading pipeline for shared files and the bundled defaults: bounded read, structural pre-scan, version gate, strict decode, migration and validation, all pure and JVM-tested (D4).
- A plan-then-write import: the preview shows exactly what one transaction will write (D6, D7).
- Exports built only from field allowlists, so personal data cannot leak by accident (D8).

**Non-Goals:**
- No streaming decoder that writes items while reading. Files are capped at 1 MiB and decoded in memory after the bounded read, which makes the all-or-nothing rule simple.
- No JSON Schema document or generic schema validator. The typed DTOs plus a pure validator are the schema, and committed fixture files are the contract tests.
- No `SEND_MULTIPLE`, no ZIP or compressed files, no `file://` URIs.
- No import handlers for exercise blocks, sessions, routines, programs or gyms in this change. `program-editor` and `gyms` contribute them (D5).
- No backend change and no new synced entity type.

## Decisions

### D1. Dependencies and lean-architecture justification

No new dependency needs approval.

| Need | Provided by | Status |
|---|---|---|
| JSON encode/decode of typed DTOs | kotlinx.serialization (JSON, already used by local-user-settings D11) | Approved by the owner for the portable format and bundled defaults |
| Share a file | Android share sheet (`Intent.ACTION_SEND`, `Intent.createChooser`), AndroidX `FileProvider` (androidx.core) | Platform |
| Pick a file | AndroidX Activity Result `OpenDocument` contract (system document picker) | Platform |
| Read a shared file | `ContentResolver.openInputStream` on a `content` URI | Platform |
| Deterministic default ids | `DefaultIds` (exercise-master-data D4) | Exists |
| Device-local markers | DataStore (local-user-settings D5) | Exists |

Deliberately not added: a JSON Schema validator library (a second schema description to keep in sync, needs approval), Okio or Moshi (kotlinx.serialization covers it), and Jetpack WorkManager for the default content import (it is a sub-second job started at process start, and the app's `LocalUserWriteQueue`, which runs on the application scope, is enough, see D10), and Espresso-Intents (instrumented tests catch started activities with the platform's `Instrumentation.ActivityMonitor` or an equivalent, D16).

### D2. Package layout additions

```
dk.rohden.denz.domain.portable   pure Kotlin: envelope and per-version DTOs (V1), PortableJson (the only Json
                                 configuration), PreScanner, VersionGate, Migrations, Limits, PortableValidator,
                                 ValidatedContent, PortableError, UnitType codes, file-name sanitiser,
                                 exerciseShareFile (stored exercise -> export DTOs, D8)
dk.rohden.denz.portable.data     PortableReader (bounded read from a content URI), DefaultBundle (the asset), ImportCache,
                                 ShareFileStore, PortableCaches (clears both on a wipe), UnitHandler seam + handlers for
                                 muscle group, equipment, variation, exercise, ImportPlanner, ImportWriter,
                                 ExerciseSharing (share an exercise), DefaultContentImporter,
                                 DefaultContentRepository (restore, show/hide preferences)
dk.rohden.denz.portable.ui       ImportRoute/ImportScreen/ImportViewModel, share sheet launcher (called by navigation only)
dk.rohden.denz.navigation        (exists) + import destination, connects the features' callbacks to portable.ui
dk.rohden.denz.exercises.ui      (exists) + Share action (as a callback), default-hidden note
dk.rohden.denz.settings.ui       (exists) + Default content section
dk.rohden.denz.profile.ui        (exists) + "Import from file" row in the Data section
android/app/src/main/assets/default_content/defaults.denz.json   the bundled default content
```

- `domain.portable` is pure and shared by this feature and, later, by the `gyms` and `program-editor` handlers. It lives under `domain` because the package layout rule allows only `domain.*` or `<feature>.ui`/`.data`, and it reuses the rules in `domain.exercise`.
- The existing domain purity rule already keeps `domain.portable` free of Android, AndroidX, Compose and app packages outside `domain`.
- A feature must not import another feature's `ui`. `exercises.ui` and `profile.ui` therefore only expose callbacks (share this exercise, import from file), and `navigation` connects them to `portable.ui`. ViewModels in `exercises.ui` may use `portable.data`.
- `java.io.File` and `Dispatchers.IO` are banned in `ui` packages, so `portable.data` does all file work on the injected `@IoDispatcher` and gives the UI only a `content` URI or a state. `UUID.randomUUID` and `System.currentTimeMillis` are banned outside `di`, so import cache names, new ids and cleanup ages use `IdGenerator` and `Clock`.

### D3. File format, version 1

**Envelope (top-level object):**

| Field | Type | Rule |
|---|---|---|
| `format` | string | `"denz.share"` for shared files, `"denz.defaults"` for the bundle (assumed codes). Anything else → not a Denz file |
| `schemaVersion` | integer | ≥ 1. Current = 1. Missing or not an integer → not a valid Denz file |
| `root` | object `{ "type": <unit type code>, "ref": <ref> }` | required for `denz.share`, absent for `denz.defaults` |
| `credit` | object `{ "authorName": string }` | optional. Kept only when `root.type` is `program`, ignored otherwise. 1–40 code points, display-name rules (local-user-settings D6) |
| `defaultsVersion` | integer | required for `denz.defaults` only, ≥ 1 |
| `muscleGroups`, `equipment`, `variations`, `exercises`, `exerciseBlocks` | arrays | optional sections, defined in V1 |
| `sessions`, `routines`, `programs`, `gyms` | arrays | not defined in V1. Added by `program-editor` and `gyms` in a later `schemaVersion` (assumed) |

Unit type codes: `exercise`, `exercise_block`, `session`, `routine`, `program`, `gym`. All six are known to V1's root so a valid file with an unsupported root gets the "cannot import this kind in this version" message (D5).

**Common item fields:** `ref` (1–16 characters `[A-Za-z0-9_-]`, unique across the whole file) and `defaultKey` (optional, at most 100 characters, the `exercise-master-data` D4 key form with lowercase snake_case slugs such as `muscle.front_delts`, `exercise.chest_press` or `option.pull_up.bodyweight.weighted`; it must match its section's prefix and the D4 key pattern).

**V1 sections:**

| Section | Fields | Rules |
|---|---|---|
| `muscleGroups` | `name`, `recoverySeconds` | name per exercise-master-data D8 (1–40 code points); recovery 0–604800 in whole hours |
| `equipment` | `name`, `defaultConvention`, `defaultIncrementKg` (nullable), `showInName` | name 1–40; convention code (D9 of exercise-master-data); increment > 0 and ≤ 50; `showInName` boolean |
| `variations` | `name` | name 1–40 |
| `exercises` | `movement`, `variations` (array of variation refs, in order), `alsoKnownAs` (nullable string, the names joined with ", " as the app stores them), `icon` (nullable), `trackingType`, `muscles` (array of muscle group refs, role order), `cooldownSeconds`, `options` | movement 1–60; variations 0–2 distinct; alternate names per `domain.exercise.NameRules` (`parseAlternateNames`: at most 5 names of at most 60 code points, 200 in total); icon code from `domain.exercise.ExerciseIcon`; tracking type code; muscles 0–3 distinct; cooldown 0–600 in 5 s steps; options 0–20. The generated name is not in the file |
| `exercises[].options[]` | `equipment` (ref), `convention`, `pbMinReps` (nullable), `pbMinDistanceM` (nullable), `defaultKey` (optional) | (equipment, convention) unique per exercise; reps 1–50; distance per the app's own rule `domain.exercise.isValidPbDistanceM` (> 0 and ≤ 1,000 mi, about 1,609,344 m) |
| `exerciseBlocks` | `exercise` (ref), `option` (nullable index into that exercise's `options`), `notes` (nullable), `sets` | notes ≤ 1,000 code points, line breaks allowed; sets 1–50 |
| `exerciseBlocks[].sets[]` | `kind` (`warmup` \| `working`), `reps`, `weightKg`, `durationSeconds`, `distanceM`, `cooldownSeconds` (all nullable) | only values in the exercise's `MetricSet` may be present; reps 1–1,000; weight 0–1,000 kg; duration 1–86,400 s; distance per `isValidPbDistanceM` like the option's minimum distance; cooldown 0–600 in 5 s steps (ranges assumed) |

- **Region-neutral:** numbers are JSON numbers written by Kotlin's locale-independent formatting (dot decimal, no grouping), canonical kg, metres and seconds, codes are the stable lowercase codes of exercise-master-data D9. No dates are written in V1. Any later date uses app-shell's ISO-8601 neutral form.
- **Deterministic output:** fields in declaration order, sections in the order above, items in a fixed order (root first, then dependencies by name, then key), refs assigned in that order (`m1`, `q1`, `v1`, `x1`, `b1`, assumed prefixes), two-space pretty printing, explicit nulls omitted. The same content therefore gives the same bytes on every device.
- **Not in the format:** row ids, `created_at`/`updated_at`/`*_changed_at`, `deleted_at`, revisions, `archived`, user or account ids, display name (except program credit), logs, PBs, body data, goals, settings, machine-setting notes. Archived items are exported as live items, and import creates them live.

**Version rules (binding for later changes):**
- Any added section, field or code raises `schemaVersion` by 1. A reader refuses any version above its own (D4).
- Each version keeps its own DTO set. A pure migration `Vn → Vn+1` is added with the new version, and every version keeps committed fixture files that must import forever (D16).
- References point only "down" the type order: program → routines → sessions → exercise blocks → exercises → equipment, variations and muscle groups, and gym → equipment. Cycles are therefore impossible by construction, and the validator checks each reference's target type.
- Each new section declares its item limit and text limits in `Limits`, and its export fields in an allowlist DTO (D8).

Alternatives considered: one nested tree per unit (an exercise embedding its muscle groups) was rejected because shared dependencies would repeat and later units (a program using one exercise in 30 blocks) would grow large. Using the sender's row ids as references was rejected: they leak device data, and copies need new ids anyway. A semantic `major.minor` version was rejected for a single integer with "refuse newer" because there is one writer (the app) and readers cannot safely ignore new meaning.

### D4. Reading pipeline (`domain.portable` + `PortableReader`)

All steps run on the injected `@IoDispatcher` (reading) and `@DefaultDispatcher` (scanning, decoding, validation), cancellable at every step.

1. **Source.** Only a `content` URI (from `ACTION_VIEW`, `ACTION_SEND`'s single `EXTRA_STREAM` or `OpenDocument`) or the bundled asset. `file` URIs, other schemes and missing streams → "can't open this file". The provider's display name, size column and MIME type are not trusted and not used for any decision.
2. **Bounded read.** Copy at most 1 MiB + 1 byte into memory. Reading stops as soon as the cap is passed → `TooLarge`. A 10 s overall read timeout (assumed) protects against providers that stall → "can't open this file". Reads get at most four threads of their own, and a read that is given up has its stream closed, so a stalled provider blocks neither the caller nor other work. The bytes are copied to `ImportCache` (D7).
3. **Pre-scan (`PreScanner`, pure, one linear pass).** Checks UTF-8 validity, balanced brackets and closed strings (else `Damaged`), nesting depth ≤ 16 (assumed; V1 needs 5), any single token ≤ 10,000 characters (assumed), no duplicate keys within one object (assumed), and no NaN or Infinity literals. Failures map to `Invalid`, except invalid UTF-8, truncation and syntax errors, which map to `Damaged`. This step bounds the decoder's work and stack independently of library internals.
4. **Version gate.** A lenient probe (`PortableJson.probe`, unknown keys ignored) reads only `format`, `schemaVersion` and `root.type`. Wrong format → `NotDenz`. Missing or non-integer version → `NotDenz`. Version > current → `NewerVersion`. A root type without an import handler (D5) → `UnsupportedUnit(type)`.
5. **Strict decode.** `PortableJson.strict` decodes the bytes into the DTOs of the file's version with unknown keys refused, no lenient parsing, no coercion, no special floating-point values, no class discriminator and no `JsonElement` fields. Any failure → `Invalid`.
6. **Migrate** the DTOs to the current version through the pure migration chain (identity in V1).
7. **Validate (`PortableValidator`, pure).** Total items ≤ 5,000 and per-section limits (200 muscle groups, 200 equipment, 200 variations, 1,000 exercises, 20 options per exercise, 50 sets per block, assumed), every text value through the `domain.exercise` D8 rules plus: no unpaired surrogates and no bidirectional control characters (U+202A–U+202E, U+2066–U+2069) in names (assumed), codes known, ranges as in D3, refs unique, every reference resolving to the right type, the root existing, block targets within the exercise's metric set, and the `defaultKey` prefix matching its section. Items nothing reachable from the root uses are dropped (bundle: every item counts as reachable). The result is `ValidatedContent` (current-version model) or one `PortableError`.

`PortableError` kinds and their user messages (string resources): `CannotOpen`, `TooLarge`, `NotDenz`, `Damaged`, `Invalid(category)`, `NewerVersion`, `UnsupportedUnit(type)`, `SaveFailed`, `ContentChanged`. Messages name the category (for example "a value is out of range") but never echo text from the file.

Alternative considered: a true incremental streaming parser that validates while reading. It was rejected because the 1 MiB cap makes the in-memory decode cheap, while incremental parsing would complicate the all-or-nothing rule and the probe step.

### D5. Unit handler seam

- `UnitHandler` is a small interface contributed through a Hilt multibinding map keyed by unit type code. Each handler gives, for its section: what each item needs when it is added, the planning step (D6), its preview count label, whether a row is still live, and the deletion for undo (D7). Export is not part of the interface: `ExerciseUnitHandler` has its own `export` (D8). The root types that can be imported are those with a handler.
- This change contributes handlers for `muscle_group`, `equipment`, `variation` and `exercise` (exercise is root-capable). Exercise blocks have DTOs, validation and fixtures here, but no handler, so a block-root file gets `UnsupportedUnit` until `program-editor` contributes the block, session, routine and program handlers (and places blocks into sessions). `gyms` contributes the gym handler. Both raise `schemaVersion` for their new sections and update `Limits` and fixtures (dependency recorded for those changes).
- Handlers run in dependency order: muscle groups, equipment and variations, then exercises, then higher types.

Alternative considered: one `when` over all types inside the planner. Rejected because later changes would edit the core planner and it could not be tested with fake handlers now.

### D6. Import planning (`ImportPlanner`)

The planner turns `ValidatedContent` into an `ImportPlan` without writing anything. It runs one read transaction on the IO dispatcher.

1. **Wait for default content.** If the first default content import (D10) has not finished, the planner awaits it (the import screen stays in its progress state). The planner never runs as an item of `LocalUserWriteQueue`, because the import it waits for is one. Every known default item therefore exists on the device unless the user deleted it. A failed attempt releases the wait (D10), and planning goes ahead with what is stored: a default key without a row is "absent" in the table below, so a muscle group, equipment type or variation is matched by name or else created as a custom item, and an exercise is created as a custom exercise. No row ever gets a default id this way.
2. **Resolve each item, in handler order:**

| Item | Rule | Result |
|---|---|---|
| any item with a `defaultKey` this app's bundle ships | row with id `DefaultIds(<table>, key)`, read with an `…IncludingDeleted` query | live (archived or not) → **Reuse**. Tombstoned or absent → treated as custom (key dropped) |
| any item with a `defaultKey` this app's bundle does not ship | — | treated as custom (key dropped) |
| custom muscle group / equipment / variation | name match: trimmed, `Locale.ROOT` lower case (exercise-master-data D8 uniqueness key) among non-deleted rows incl. archived; several → oldest `created_at`, then smallest id | match → **Reuse**. None → **Create** with a new `IdGenerator` id and the file's values, once for all items of the file with that name |
| custom exercise | never matched by name | **Create** with a new id, its options as new child rows with new ids, its references mapped through the resolved muscle groups, equipment and variations |

3. **Leave out what only reused items need.** Whether an item is reused by default key needs no other item, so it is decided first. The planner then walks from the root and follows the references of items it will create, but not those of a reused item, whose own stored references stay as they are. An item the walk does not reach is skipped: not created, not matched, not counted. For example, a file with the default Chest Press tagged with a custom muscle group adds nothing on a device that has Chest Press. The defaults plan (D10) does not use this step.
4. **Counts.** The plan carries created and reused counts per type and the root's name and type for the preview. An exercise's name is generated with `ExerciseNames` from the resolved items, so it reads as it will in the app.

- Import never creates a row with a deterministic default id, so a file can never plant content under a default identity, and undo (D7) never turns a default into a deleted default.
- Reused and matched rows are never written. Their own values win over the file's.

### D7. Import flow, writing and undo

- **ImportCache.** The bounded bytes from D4 step 2 are written to `cacheDir/import/<IdGenerator id>.json`. Only that app-chosen name is kept in `SavedStateHandle`, and only a name of that form is accepted back. After rotation or process death the ViewModel re-runs scan, decode, validation and planning from the cache file, so the preview returns without the original URI permission. Cache files are deleted when the import screen is left for good, when older than 24 h (assumed) at app start and at each write, and all of them on a local-data wipe (D10).
- **ImportViewModel states:** `Reading` → `Preview(plan)` | `Refused(error)` → `Saving` → `Done(receipt)` | `Refused(SaveFailed)`. Progress is shown only after 200 ms (assumed) so quick files never flash an indicator. Back and Cancel stop the work during `Reading` and leave the preview without saving. While `Saving`, no Cancel is offered: the user can leave the screen, but the save finishes (see ImportWriter).
- **ImportWriter.** One Room `withTransaction`: re-check that every reused row is still live (a concurrent delete or a sync since the preview → roll back and return `ContentChanged`, after which the screen re-plans and shows the new preview, assumed), then insert every created row through the create helpers of `data.masterdata` (sync-ready convention: `created_at = every _changed_at = now` from `Clock`, `local_revision = 1`). `newExercise` is already an internal function there. `newGroup`, `newEquipment` and `newVariation` are private in their repositories and are extracted to internal functions in the same way, without behaviour change. Any exception rolls the whole transaction back → `SaveFailed`. A process kill mid-transaction leaves nothing, by SQLite atomicity. The whole transaction, re-check included, is one item of `LocalUserWriteQueue`, submitted with `submit`: it takes its turn with edits, sync and local-data removal, its result reaches the caller, and leaving the screen during `Saving` cannot cut it short.
- **Receipt and undo.** `ImportReceipt` lists the created ids per table. The `Done` state shows "Imported <root name>" with Open (navigate to the exercise) and Done, and an app-shell undo prompt. Undo tombstones the created rows in one transaction, also through `LocalUserWriteQueue` (convention delete, options with their exercise). Reused rows are untouched. If storage rejects the undo, the transaction rolls back, so every imported item stays, and the `Done` state shows a short error message (string resource) that the import could not be undone. The receipt lives in `SavedStateHandle` for the life of the screen (assumed: undo is not offered after the screen closes).

### D8. Export (`ExerciseSharing`, `exerciseShareFile`, `ShareFileStore`)

- `ExerciseSharing.share` runs `ExerciseUnitHandler.export` as an item of `LocalUserWriteQueue`, so edits made just before are in the file, then encodes the result and hands it to `ShareFileStore`. `export` reads a `StoredExercise` in one transaction and builds the file with the pure `exerciseShareFile` in `domain.portable`. "The builder" below means these two.
- The exercise handler reads the exercise, its live options in position order, and its live tags and variations through exercise-master-data's display mapping (dangling and deleted ones skipped, compacted in order), plus the referenced muscle groups, equipment and variations. It maps them into the V1 **export DTOs**, which declare only the fields in D3. There is no generic "serialise the entity" path, so a new column never leaks into files. The domain `Exercise` and the other read models have no `defaultKey` today. The exercise's is added to `Exercise` (also needed for the hide filter, D10), and the builder reads those of options, muscle groups, equipment and variations from their rows in `data.masterdata`.
- **Values import would refuse are adjusted in the file only (owner decision).** Stored values can come from sync or an older version and break the app's own entry rules. The builder reads the stored values, not the display-cut ones (`cutForDisplay` adds "…", which makes a name too long again), and brings each into the D3 rules, so the receiver can always import. Stored data is never written by Share.

| Stored value | In the file |
|---|---|
| name or movement with characters the format refuses (control, bidirectional control, unpaired surrogate) | those characters removed, then trimmed |
| name or movement longer than its limit | cut to the limit without "…", then trimmed |
| alternate names | each cleaned as above, empty and repeated ones omitted, then the first ones that fit 5 names and 200 code points |
| muscle group, equipment or variation name that is empty after cleaning | the item is omitted together with the tags, variations or options that use it |
| recovery period off the hour or out of range | rounded and limited, as `recoveryHours` does for display |
| increment that fails `isValidIncrementKg` (for example 0) | omitted |
| an equipment type's unknown default convention code | the convention of the exercise's first option with that equipment (assumed; the field is required) |
| unknown icon code | omitted |
| cooldown off the 5 s step or out of range | rounded to the nearest 5 s within 0–600 |
| PB minimum reps or distance out of range | omitted |
| repeated (equipment, convention) pair, or more than 20 options | the first ones in position order are kept |

- The adjustments are pure functions in `domain.portable` next to the validator and share its `Limits`. They are deterministic, so the same content still gives the same bytes. After building, the builder runs the `PortableValidator` on the result. If it still fails (not expected, for example a movement with no usable characters), Share shows that the exercise could not be shared and opens nothing.
- Default items and options carry their `default_key`. Custom ones carry none.
- Archived and Unsupported exercises (unknown codes, exercise-master-data D9) are not shareable. The UI does not offer Share for them, and the builder refuses them as a second guard.
- `ShareFileStore` writes the bytes to `cacheDir/share/<unique folder>/<sanitised name>.denz.json`, a new folder for each share, so a later share never changes a file another app is still reading. The name is made using the exercise's generated name without equipment. The sanitiser replaces path separators, `: * ? " < > |`, control and bidirectional control characters with `_`, trims dots and spaces, caps the name at 60 code points and falls back to "Denz exercise" when empty. Share files older than 24 h by `Clock` (assumed) are deleted at app start and at each share, and all of them on a local-data wipe (D10). It returns the `FileProvider` URI, never a `File`.
- The share intent is `ACTION_SEND` with type `application/json` (assumed; the widest receiver support), the `FileProvider` URI as `EXTRA_STREAM` and `ClipData`, `FLAG_GRANT_READ_URI_PERMISSION`, wrapped in `Intent.createChooser`. The `FileProvider` exposes only `cache/share/`.
- Building and writing run in `portable.data` on the injected default and IO dispatchers, called from the exercise list and editor ViewModels. The finished URI goes through a callback to `navigation`, which calls the launcher in `portable.ui` (D2). The share sheet opens when the file is ready (well under 100 ms for one exercise).

### D9. Entry points and navigation

- **Manifest.** `MainActivity` (already exported as the launcher) gains intent filters for `ACTION_VIEW` and `ACTION_SEND` with `mimeType="application/json"` and `scheme="content"` for VIEW (assumed; no `application/octet-stream`, see Risks). `SEND_MULTIPLE` is not registered.
- **Separate instance (owner decision).** `MainActivity` keeps its standard launch mode, so a file opened from another app starts a new `MainActivity` instance with the import screen on top of the sending app. A Denz screen that is already running, including a sign-in in progress, is left alone. No `onNewIntent` handling is needed.
- **Consumed guard.** The instance opens the import for its VIEW/SEND intent only when it is created without saved instance state. After recreation (rotation, process death) the same intent never opens the import again: the restored back stack shows the import screen from `ImportCache` (D7) if it was still open, or whatever the user moved on to.
- **Intent intake.** A small pure mapper takes the intent and returns at most one URI: `data` for VIEW, the single `EXTRA_STREAM` for SEND (`IntentCompat.getParcelableExtra`). It ignores every other extra (`EXTRA_TEXT`, subject, flags beyond the grant). Non-`content` URIs are rejected. The URI is handed to `ImportRoute` and never stored beyond the first read.
- **Navigation.** `ImportRoute` is a full-screen destination at the root of the nav host, outside the three top-level graphs, shown without the navigation bar (assumed). When opened from another app, Cancel, Close, Done and back finish that instance, so the user is back where they opened the file (assumed), and Open shows the exercise in that instance. There the import is the start destination, with nothing beneath it. From the picker, back returns to Profile.
- **Open after import.** The import screen is replaced by the exercise editor on top of Exercises (Plan) with Home beneath, in both cases, so back goes editor → Exercises → Home. Profile is left out of the back stack, because its tab would otherwise bring the editor back. Tab switches pop to `HomeRoute`, not to the graph's start destination, which can be the import, and selecting Home pops back to it.
- **Profile Data section.** The placeholder text gains an "Import from file" row (a file icon added to `DenzIcons`, which has none today, label from resources) that launches `OpenDocument` with `application/json` and `application/octet-stream` (assumed; the picker only needs the user to see their file). The placeholder line stays for `full-backup` (assumed). The picked URI reaches `ImportRoute` through a callback to `navigation` (D2).
- **Exercises.** The exercise row actions and the editor's top-bar overflow gain Share (assumed placement) for live, supported exercises. `EditorScreen` passes no overflow to `DenzScaffold` today, so it gains an optional `overflowActions` parameter that only the exercise editor uses. The row menu (`RowActions`, `ItemCallbacks`) is shared with the muscle group, equipment and variation lists, so Share is optional there and only exercise rows set it.

### D10. Default content

- **Bundle.** `assets/default_content/defaults.denz.json` with `format = "denz.defaults"`, the current `schemaVersion` and a `defaultsVersion`. Every item has a `defaultKey`. The content: the 20 muscle groups, 13 equipment types and 12 variations of exercise-master-data D5 with identical keys and values, and 50–100 exercises drafted by the agent during implementation (covering all six tracking types and seven conventions) for owner review in the PR. They follow exercise-master-data D5's rule for what is a movement, a variation or an alternate name. Names are plain English text in the asset (assumed: default content is data, not UI strings; translation stays an open question of exercise-master-data). The default gym and demo program are added by `gyms` and `program-editor` with their sections.
- **Replaces the starter set.** `StarterSet` and `StarterSetSeeder` from exercise-master-data D5 are removed, and with them their string resources and the architecture rule for starter texts (`starterSetTextViolations` with its samples). A test keeps the starter key list and values from exercise-master-data D5 as a fixture and asserts the bundle contains every one with identical values. The DataStore key `starter_set_version` is left unread (assumed; harmless). Tests, test fixtures, Maestro flows and the benchmark journey that rely on the small starter list (for example `smoke.yaml`, which expects "Back Squat" in the unscrolled list, and `NavigationJourney`) are updated to the full library without weakening what they check.
- **DefaultContentImporter.** Has a `start()` that takes the seeder's place in `DenzApplication`, after `LocalUserInitializer`, and enqueues the import on `LocalUserWriteQueue`, and a suspend function that does the work, for callers that already are an item of the queue. All of it is off the main thread. It compares the device-local DataStore key `default_content_version` with a `DEFAULT_CONTENT_VERSION` constant (a test asserts it equals the bundle's `defaultsVersion`), so an up-to-date start reads no asset. Otherwise it reads the asset through the same D4 pipeline and applies a **defaults plan** in one transaction: for every item, id = `DefaultIds(<table>, key)`, insert only if no row with that id exists, tombstones included, with every `_changed_at = 0` and `default_key` set (exercise-master-data D4 rules). Existing rows are never updated. Then it stores the version. Through the `DefaultContent` interface in `data.masterdata` it exposes `firstImportDone: Flow<Boolean>` (true once any version is stored), which ImportPlanner (D6) uses. It also exposes `importFailed` (the last attempt in this process failed), for `start()` and for the wipe hook alike. The planner waits for whichever comes first, success or a failed attempt, so an import never waits forever. `firstImportDone` itself stays false after a failure, and the next start tries again. The tab has no "no exercises" message and no seed marker today: an empty library shows an empty list. It shows no such message while `firstImportDone` is false, which a test asserts, and any empty-state message added now or later must wait for it.
- **Wipe hook (replaces exercise-master-data D5's seeder hook in `sign-in`'s `LocalDataWiper`).** Device preferences survive a wipe, so `default_content_version` would stay set while the tables are empty, and untouched defaults are never in the cloud to come back by pull (sync D10). After `LocalDataWiper` has cleared the tables, it also deletes the opened and shared files in `cache/import/` and `cache/share/` (`LocalFiles`, implemented by `PortableCaches`), since they hold the user's data. A file that cannot be deleted makes the wiper retry. Then the hook (`DefaultContent.importAgain()`) removes `default_content_version` (so `firstImportDone` turns false) and runs `DefaultContentImporter` in the same background flow that recreates the local user. `LocalDataWiper` already runs as an item of `LocalUserWriteQueue`, so the hook calls the importer's suspend function directly, as the seeder's was. Enqueueing again and waiting would deadlock. A storage failure is thrown to the wiper, whose existing retry repeats the removal. `start()` swallows it, and the next start tries again. After "Use my cloud data" the import runs first and the full pull then applies the account's edits (change times above 0 win over 0) and tombstones of defaults (delete wins) over it, so a default the user deleted on any device stays deleted. The `starter_set_version` removal from exercise-master-data's hook goes with the seeder.
- **Build-time check.** A JVM test runs the real bundle through the D4 pipeline and a defaults lint: every item keyed, keys unique, prefixed by type and matching exercise-master-data D4's snake_case slug pattern, option keys follow `option.<exercise>.<equipment>.<convention>`, 50–100 exercises, every tracking type and convention covered, no unused items (variations excepted, since the picker offers them anyway), exercise movements in title case (movements only: starter muscle groups such as "Front delts" keep their values), no movement that starts with a bundled variation or equipment name, no two exercises with the same movement and variations, no movement that is another exercise's alternate name, a 90 s cooldown for every exercise (`exercise-library`), and bundle size well below the 1 MiB cap. A broken bundle fails `quickCheck`. At runtime a failure (not expected) leaves the version unset, writes nothing and never crashes.
- **Show/hide preferences.** Two user preferences on `user_preferences` (local-user-settings D5 rule): `show_default_exercises` and `show_default_programs`, INTEGER 0/1, default 1, `_changed_at = 0` for the existing row. `ExerciseRepository` gains `observeChoosable()`, which leaves out exercises with a `defaultKey` when defaults are hidden, together with equipment only they use, so it is not offered as a filter either. The domain `Exercise` gains `defaultKey` for it. The Exercises tab and the existing `ExercisePickerSheet` (through `ExercisePickerViewModel`) use the same filter, and later exercise pickers must use it (dependency for `program-editor`). The picker still offers an exercise the user just created in it, which is never a default. When the filter hides defaults, the tab shows a note with a "Show" action that sets the preference. `show_default_programs` is read by `program-editor`'s catalogue.
- **Settings > Default content** (`settings.ui`, after Planning and before About, assumed): two switch rows and a "Restore defaults" action row. "Show default programs" is shown only when the bundle has a `programs` section with at least one item (a constant generated with the version constant, assumed), so it is hidden in this change.
- **Restore defaults** (`DefaultContentRepository`, one transaction as one item of `LocalUserWriteQueue`, undo likewise): for every bundle muscle group, equipment type, variation and exercise, a live archived row is un-archived (normal field change); an absent row is inserted as in the defaults plan; a tombstoned row is skipped. Options are not un-archived (assumed: archived options mean "removed but logged"). Both show preferences are set to 1. The undo prompt carries the un-archived ids and the previous preference values. Undo re-archives those ids and restores the preferences. Inserted rows stay (they are defaults that should exist). If storage rejects the restore, nothing is changed and Settings shows a short error message.
- **Restore never resurrects a deleted default (decision).** This follows sync's delete-wins rule with tombstones final (sync D7/D11) and the brief ("never bring back anything the user deleted"). A local tombstone is never cleared. A default deleted on another device whose tombstone has not reached this device yet may be un-archived or inserted here, but the un-archive pushes as a field change that the server's tombstone absorbs, an inserted row is pristine and never uploaded (sync D10), and the next pull turns both into tombstones. The user brings a deleted default back only by creating a new custom item.

### D11. Local-data check overrides (kept from exercise-master-data D14)

`exercise-master-data` D14 already adds `LocalDataDetector` overrides for `muscle_group`, `equipment`, `variation`, `exercise` and `exercise_equipment_option`: a row counts only when `default_key IS NULL OR local_revision > 1 OR deleted_at IS NOT NULL`. This change adds no override and does not change them. It relies on them for its default content: `DefaultContentImporter` inserts with `local_revision = 1` like the seeder did, any edit, archive or delete raises the revision or sets the tombstone, and imported rows have no `default_key`, so they count. This change keeps them working and tests them against the full bundle (fresh install with the bundle, edited, archived and deleted default, imported item, after a wipe and re-import). The new `user_preferences` columns do not change sign-in's user-preferences override.

### D12. Sync integration

- No new entity type. Imported and default rows are rows of the types exercise-master-data registered in `SyncRegistry` and `sync-types.json` (`muscle_group`, `equipment`, `variation`, `exercise`, `exercise_equipment_option`) and sync under the existing rules.
- Imported rows carry real change times, so they are dirty and upload like rows the user created.
- Default rows use deterministic ids and every field change time 0. An untouched default row is pristine and never uploaded by any device (sync D10), so two devices that added the bundle offline upload nothing for it and each shows it once. An edit, archive or delete gives the row a change time above 0 or a tombstone, so it uploads, wins over the untouched copy on every other device, and a tombstone reaches devices that still hold the untouched item.
- The two new preference fields are appended to the existing `user_preferences` entry in `SyncRegistry` and in `backend/contracts/sync-types.json` as `boolean` fields (sync D4; required by its schema ↔ registry ↔ contract checks). The registry version changes with them, so `registryVersion` in `backend/contracts/fixtures/sync/push-response.json` follows. A backend without the two fields rejects a pushed preferences row as `unknown_field`, so it is redeployed first (Migration Plan). Sync's generic xUnit + Azurite tests over every type in the contract cover the backend, so no backend code is written. The rows' existing values migrate with `_changed_at = 0` and travel as default-valued, so they never override a choice made on another device. Mapping round-trip and merge tests use sync's two-device harness.

### D13. Database migration

`DenzDatabase` version +1 from the version current at apply time: adds `show_default_exercises`, `show_default_exercises_changed_at`, `show_default_programs` and `show_default_programs_changed_at` to `user_preferences` (defaults 1 and 0). Auto-migration where it applies, tested with `MigrationTestHelper` in `connectedCheck`. The schema convention test covers the columns with no allowlist entry.

### D14. Import and Default content UI

- **Import screen:** `DenzScaffold` with a close action in `DenzTopAppBar` and a `PinnedActionBar` holding Import (primary) in the thumb zone. Preview content in a `LazyColumn`: a header with the unit type icon from `DenzIcons` (for an exercise, the drawable of its `domain.exercise.ExerciseIcon`) and the root name (plain text, no auto-linking), the credit line "By <name>" for programs, then "Adds" rows and "Uses what you have" rows with per-type counts formatted by `domain.format`. `Refused` shows a `StatusIcon` with the reason and a Close action. Plain text everywhere: notes and names are never rendered as links or markup. Content width is capped as in local-user-settings D10 on tablets. Layout holds at 200% font scale, and every count has a TalkBack description.
- **Default content section:** switch rows with title and supporting text, and the restore row with supporting text ("Shows hidden defaults again"). All text in string resources.

### D15. Konsist and checks added or changed

| Rule | Purpose |
|---|---|
| `domain.portable` is covered by the existing domain purity and package layout rules (no new rule, a violating sample is added) | pure format |
| `Json {` / `Json(` configuration in `domain.portable` and `portable..` only in `PortableJson` | one strict configuration |
| `java.io.File` construction in `portable..` only in `ImportCache` and `ShareFileStore` | no file path from input |
| No logging in `domain.portable` and `portable..` (extends the existing logging rule) | no file content or names logged |
| `ContentResolver.openInputStream` only in `PortableReader` | one bounded reading path |
| No `JsonElement`, `JsonObject` or polymorphic serializers in portable DTOs | bounded, typed decoding |
| New rule: `DefaultIds` is used only in `portable.data`, besides `data.sync`, which declares it (today only the creation of name-based ids is checked) | one identity rule |
| Changed rule: `.movement` may also be read in `domain.portable`, `portable.data` and `portable.ui` (today `data.masterdata`, `domain.exercise` and `exercises.ui`) | the format carries the parts of a name; every shown name still comes from `ExerciseNames` |
| Removed rule: starter texts are string resources (`starterSetTextViolations`) | goes with `StarterSet` |

### D16. Test harness for this change

| Area (spec requirement) | Test type | Runs in |
|---|---|---|
| PreScanner (depth, token size, duplicate keys, truncation, UTF-8), VersionGate, strict decode refusals (unknown field, unknown code, NaN), validator (every limit, every range, refs, root, metric-set targets, bidi characters, unused items), migration chain, file-name sanitiser, intent mapper | Pure JUnit with hostile fixture files (malformed, 50 MiB stream, 10,000-deep nesting, 100,000-character string, dangling refs, 1,001 exercises) | quickCheck |
| Format contract: committed V1 fixture files decode forever; export output equals committed golden files byte for byte under da-DK and en-US and lb/kg; every row of D8's adjustment table exports to a file the D4 pipeline accepts; privacy test that an exercise with logs, PB and display name produces no id, time or name outside the allowlist | JVM unit tests on fixtures and goldens | quickCheck |
| Bundle: full pipeline + defaults lint + starter-set fixture equality + version constant | JVM unit test | quickCheck |
| ImportPlanner matching (known/unknown/tombstoned default keys, name match incl. archived and oldest, never creating default ids, items only a reused item needs left out, a failed default content import releasing the wait), ImportWriter all-or-nothing with an injected failure, `ContentChanged` race, undo and its failure, DefaultContentImporter (first launch, update adds only new items, tombstoned and archived kept, edits kept, change times 0), the wipe hook (defaults back after a wipe, account edits and tombstones winning after "Use my cloud data"), Restore defaults and its undo (tombstones never cleared), choosable-exercises query, exercise-master-data's `LocalDataDetector` overrides against the bundle | Robolectric + in-memory Room + Turbine, fake `Clock`/`IdGenerator`, fake `UnitHandler` for the seam, temp DataStore | quickCheck |
| ImportViewModel states, 200 ms progress delay, cancel, process-death restore from ImportCache, share action | JUnit + coroutines-test + Turbine | quickCheck |
| Import screen (preview, refused states, done with undo), Default content section, Profile import row, Exercises note and Share action | Compose UI tests on Robolectric + Roborazzi matrix (light/dark, phone/tablet, 200%) with ATF checks | quickCheck |
| Opening a file via `ACTION_VIEW` and `ACTION_SEND` intents, a running Denz screen left alone, no reopening after recreation, share sheet launch, `FileProvider` grant | Instrumented Compose tests with the platform's `Instrumentation.ActivityMonitor` (or an equivalent), no new library | `connectedCheck` |
| Migration of `user_preferences` | `MigrationTestHelper` | `connectedCheck` |
| Registry ↔ contract check for the two preference fields; sync mapping and merge of them; two-device default content (untouched defaults never pushed, edit wins over 0, delete reaching an untouched copy, restore on a device that has not yet pulled a delete) | `sync`'s registry checks, mapping tests and `FakeSyncServer` harness; sync's generic backend tests | quickCheck / `dotnet test backend` |
| Journey: offline fresh install → Exercises filled → share an exercise to Files → import a fixture file from the picker → preview → Import → undo → Settings Default content hide/restore | Maestro flow (smoke tag), StrictMode clean | CI `android-device` |
| Timing: 1 MiB file to preview, 1,000-exercise save, first default content import | JVM micro-timing tests with generous bounds, and the cold-start macrobenchmark on a fresh install | quickCheck / nightly |

## Performance

- **Main-thread impact:**
  - None of reading, scanning, decoding, validating, planning, writing, export or the default content import runs on the main thread (IO and Default dispatchers, Room's executors). StrictMode stays clean (Maestro flow).
  - The main thread renders `ImportUiState` only. Progress appears after 200 ms and is non-blocking. Back and Cancel stay responsive because work is cancellable between steps.
  - First launch: the default content import starts after `LocalUserInitializer` as an item of `LocalUserWriteQueue`. It does not hold the splash or the first frame. Room's WAL mode lets screens keep reading while the single transaction writes, and screens fill in through their `Flow`s.
  - Later starts read one DataStore key and no asset.
- **Expected latency (assumed targets, S26 Ultra):**
  - Pre-scan, decode and validate a 1 MiB file < 300 ms. Preview ready < 1 s from opening.
  - Save 1,000 exercises with options in one transaction < 2 s. A typical exercise import < 50 ms.
  - Default content import (about 100 exercises, about 250 rows) < 300 ms, once per bundle version.
  - Export of one exercise to an open share sheet < 100 ms.
  - Cold start unchanged within app-shell's targets.
- **How measured:** JVM micro-timing tests for the pipeline on a generated 1 MiB file and for the 1,000-exercise plan and write (generous bounds against flakiness); the nightly cold-start macrobenchmark extended with a fresh-install variant (app data cleared) and the 10% regression alert (app-shell D20/D23); the baseline profile journey extended with the import screen and the Default content section; the Compose stability check covering `ImportUiState`.

## Security

- **Secretless:** confirmed. No keys, tokens, network endpoints, permissions or CI secrets. No exception is requested.
- **Assets:** the user's local data (integrity: a file must never corrupt or change it), the user's personal data (confidentiality: a shared file must never leak it), and the app's process (availability: a file must never crash or hang it).
- **Trust boundaries:** (1) files from other apps and the document picker, fully untrusted, including the provider's metadata; (2) intents from any app targeting `MainActivity`; (3) the bundled defaults asset, trusted at build time but still passed through the same pipeline and linted in CI; (4) data read back from Room and sync (handled by exercise-master-data D8's display mapping).
- **Threat model for malicious files:**

| Threat | Example | Defence |
|---|---|---|
| Size bomb | 50 MiB file, endless stream | bounded read stops at 1 MiB + 1 byte; 10 s read timeout; no decompression of any kind |
| Stalling provider | stream that never returns | timeout, cancellable job, UI responsive |
| Deep nesting | 10,000 nested arrays | pre-scan depth ≤ 16 before decoding; typed DTOs bound decoder depth to the schema |
| Huge strings or numbers | 900 KB string, `1e400`, 400-digit integer | pre-scan token cap 10,000 characters; typed numeric fields with range checks; special floating-point values refused |
| Item flood | 100,000 tiny items | 1 MiB cap bounds memory; total and per-section limits in the validator |
| Invalid or cyclic references | dangling, duplicate or wrongly typed refs | unique ref table, target-type checks, references only point down the type order |
| Unknown fields and type confusion | extra fields, `"type"` discriminators | strict decode refuses unknown keys; no polymorphism, `JsonElement` or reflection |
| Duplicate keys | two `"name"` keys | pre-scan refuses duplicates, so no "last one wins" ambiguity |
| Spoofed text | bidi override in a name, lookalike default names | bidi controls and unpaired surrogates refused; control characters refused per D8; defaults identified only by key and reused with local values |
| Default identity hijack | file claims `exercise.chest_press` with other content | known keys reuse the local row; files never create rows with default ids; unknown keys become custom |
| Path traversal | `../` in names, malicious display name | no path is ever built from file or provider data; cache files use random names; share names sanitised |
| Unsafe URIs | `file:///data/data/dk.rohden.denz/databases/denz.db`, own `FileProvider` | only `content` URIs; own `FileProvider` exposes only `cache/share/` |
| Intent abuse | extra text, multiple streams, crafted extras | only one stream URI is read; `SEND_MULTIPLE` not registered; nothing is saved without the user tapping Import |
| Code execution | scripts, links, markup | data only; no scripting, no link opening, no HTML or Markdown rendering |
| Privacy leak on export | logs, display name, ids, times | allowlist export DTOs, golden files and a privacy test; credit only on programs |
| Share file exposure | another app reading old share files | per-intent read grant only; `cache/share/` cleaned after 24 h and on a local-data wipe; cache is app-private |

- **Data at rest:** import cache and share files are in app-private cache storage. Import files are deleted after use, both kinds after 24 h (at the next app start, import or share) and on a local-data wipe. Imported data uses the existing database protections (local-user-settings Security). Auto-backup stays off.
- **Data in transit:** none. Files move through Android's intent system under the user's control.
- **Authn/authz:** unchanged. Imported data syncs only to the signed-in user's own partition (`sync`).
- **Logging and privacy:** no file content, names, URIs or counts are logged (Konsist D15). Error messages never echo file content.
- **Attack surface:** new intent filters on the already exported `MainActivity` and a `FileProvider` (not exported, grants only). No new permissions. The separate security-methodology tooling PR (step 0) should include the import path in its threat review.

## Cost

No cost impact. No Azure resource or paid service is added. Untouched default items are never uploaded (sync D10). Imported items and edited or deleted defaults add ordinary rows to the existing Table Storage account when signed in, a few KiB per user, negligible within the approved dev estimate (< $1/month, azure-foundation). Pricing source: https://azure.microsoft.com/pricing/details/storage/tables/. Cheaper alternatives are not applicable.

## Risks / Trade-offs

- [Some file managers and chat apps label `.json` files as `application/octet-stream`, so Denz may not be offered by "Open with"] → "Import from file" in Profile always works through the picker. Registering `octet-stream` was rejected because Denz would then be offered for every binary file. Revisit with owner feedback (Open Questions).
- [Registering `application/json` offers Denz for every JSON file] → Non-Denz files are refused at once with "not a Denz file" and nothing saved.
- [Strict "unknown field → refuse" means every additive format change needs a version bump and old apps refuse new files] → Intended: old apps cannot safely ignore new meaning. The refusal message asks the user to update.
- [Removing exercise-master-data's starter seeder changes a not-yet-archived change's behaviour] → The bundle is a strict superset with identical keys and values, guarded by the fixture test. exercise-master-data's spec already defers the full library to this change.
- [Default items whose default the user deleted come in as custom copies on import, so the same name can appear twice] → The existing duplicate-name hint shows. The user can delete one. Resurrecting the deleted default was rejected (brief: never bring back deleted defaults).
- [An import made after the default content import failed creates custom copies of defaults, and a later start adds the defaults next to them] → Accepted: the failure is not expected, nothing is lost, and the user can delete the copies. Waiting forever or creating rows with default ids was rejected.
- [Two devices import the same file offline and both create custom copies] → Expected for copies: two independent items sync, like two manually created ones.
- [Undo of an import after the items were already edited or used would remove data the user now depends on] → Undo is only available while the Done state is open, right after the import. An item used by a later plan would be protected by the archive rules in those changes (exercise-master-data D7).
- [`ContentChanged` re-planning could loop if sync keeps changing data] → One automatic re-plan, then the user is shown the updated preview and taps Import again (assumed).
- [URI read permission from another app may be lost after process death] → The bounded bytes are cached immediately (D7), so the preview never needs the URI again.
- [Default content in English only] → Accepted while English is the only language (exercise-master-data open question).
- [Hiding all default exercises leaves an almost empty Exercises tab] → The tab shows a note with a "Show" action.
- Trade-off: everything is decoded in memory after a 1 MiB bounded read. A larger future unit (a long program) must fit under the cap. The cap can be raised in a later version without changing the approach.

## Migration Plan

- Database: version +1 with the `user_preferences` columns (D13). Existing installs keep their starter items. On the next start the default content import adds the missing default items with the same identities and leaves every existing, edited, archived or deleted item alone.
- Code: exercise-master-data's `StarterSet` and `StarterSetSeeder` are removed in the same PR that adds the bundle and the importer, and its wiper hook is switched to `default_content_version` and `DefaultContentImporter` (D10), so there is never a build with neither.
- Order for the backend: the dev backend with the new `sync-types.json` must be deployed before an app build that has the two preference fields pushes to it, because an older backend rejects a preferences row with an unknown field. The code is unchanged, only the contract it ships with. The owner approves the GitHub `dev` deployment in the GitHub UI, and the new app is installed on signed-in devices after it has finished.
- Rollout: the existing required checks (`android-quick`, `android-assemble`, `android-device`, and `backend-test` for the `sync-types.json` entries, D12). No new required checks.
- Rollback: revert the PR. Room refuses a newer database version in an older build, so test devices need app data cleared (owner test data only, before Play release). Default and imported rows already synced stay in Table Storage and are ordinary rows for older clients.

## Open Questions

- The exact default exercise library (50–100 exercises) is drafted during implementation and reviewed by the owner in the PR.
- The demo program arrives whenever the owner provides it, through `program-editor`. It never blocks this change.
- Whether to register additional MIME types (`application/octet-stream`, a Denz-specific type) for "Open with", based on how the owner's apps label `.denz.json` files on the S26 Ultra.
- Limit values (1 MiB, 5,000 items, per-section limits, 1,000-character notes, depth 16) are assumed and can be tuned without changing the approach.

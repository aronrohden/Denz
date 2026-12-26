# Design

## Context

`app-shell` provides navigation (Plan graph with a placeholder screen), the shared components (`DenzScaffold`, `PinnedActionBar`, `DenzTopAppBar` with overflow, `StatusPill`/`StatusIcon`, `DetailPopup`, `PillRow`, undo prompts as UiState), the `DenzIcons` registry, `domain.format` (regional number formatting, strict decimal parser, region-neutral form), `RegionalSettings`, the Konsist rules, `quickCheck`, StrictMode, the Maestro smoke flow and the benchmarks. `local-user-settings` provides Hilt, `DenzDatabase`, the **sync-ready entity convention** (its D3: meta columns, `<field>_changed_at`, tombstones, `local_revision`/`synced_revision`, write and read rules, the schema convention test), the user-preferences/device-preferences split (its D5), `domain.units` (kg/lb, km/mi, canonical storage), the Settings screen with General and About sections (its D10), the debounced-autosave editor pattern and the application scope. `sign-in` provides `LocalDataDetector` (every table counts as local data by default, with per-table overrides for automatically created rows) and `LocalDataWiper` (its D9). `sync` provides the plug-in point for synced types (its D4): an entry in the ordered `SyncRegistry` in `data.sync` (code, table, singleton flag, fields with `FieldKind` and limits), the same entry in the shared contract `backend/contracts/sync-types.json` (the backend allowlist, covered by generic xUnit + Azurite tests), machine checks schema ↔ registry ↔ contract, default-valued fields and pristine rows for change time 0 (its D10: untouched defaults are never uploaded), the tombstone hold and child rules (its D11) and the two-device harness with `FakeSyncServer` (its D18).

Later changes build on this one: `portable-format` replaces this change's starter set and seeder with its bundled default content (`defaults.denz.json`, `DefaultContentImporter`, its D10) using the same keys, ids and values, and `home-current` maps the default muscle group keys of D5 to body-map regions.

This design reuses all of these by name and does not redefine them. See proposal.md (Why) for motivation, and `specs/muscle-groups`, `specs/equipment`, `specs/variations` and `specs/exercise-library` for the required behaviour.

Constraints that shape the approach:
- Master data is read by almost every later change (gyms, program editor, recovery validation, workout logging, timers, records, home, progress). It is shared data, not one feature's private data.
- Default items must have one identity on every device and across app updates, so that `portable-format`'s default content, "Restore defaults" and sync never duplicate them or bring them back.
- Later changes add references to exercises (programs, logs). This change must already define "in use → archive only" and "used → meaning locked" without knowing those tables.
- Up to about 1,000 exercises (assumed upper bound for performance targets) must search and scroll smoothly.

## Goals / Non-Goals

**Goals:**
- One shared master-data package (D2) and one pure `domain.exercise` vocabulary (tracking types, weight-entry conventions, load and direction rules) that later features import instead of re-interpreting numbers.
- Five tables that follow the sync-ready entity convention exactly, with no allowlist entries in the schema test (D3).
- Deterministic identities for default content (D4), so seeding, `portable-format`, app updates and sync agree without de-duplication logic.
- A small seam that later changes plug into to declare references to exercises (D7), with no knowledge of their tables here.
- One pure function that builds every exercise name from its parts (D18), used by every later feature, so no screen composes or stores a name of its own.
- Search and filter in memory off the main thread, with results within one frame (D10).

**Non-Goals:**
- No list-detail two-pane layout on tablets. Screens use the capped content width from `local-user-settings` (assumed). A two-pane layout may come with `program-editor`.
- No SQLite `UNIQUE` constraints on names and no `FOREIGN KEY` constraints. Names are checked by repositories at edit time (D8), and references follow the convention's "plain id columns" rule.
- No full-text search index (FTS). In-memory filtering is enough for the expected size (D10).
- No horizontal pager between Plan tabs. Tabs switch by tap only, so row gestures and later calendar swipes never conflict (assumed).
- No backend logic beyond what `sync` requires to accept new entity types (D14).
- No body-map regions, muscle hierarchies or equipment icons.

## Decisions

### D1. Dependencies and lean-architecture justification

No new dependency. Used:

| Need | Provided by | Status |
|---|---|---|
| Tables, reactive reads, migration | Room (from `local-user-settings`) | Platform |
| Injection, reference-check set (D7) | Hilt incl. multibindings | Platform |
| Plan tab host and nested screens | Navigation Compose, Material 3 `PrimaryTabRow` / `PrimaryScrollableTabRow` | Platform |
| Accent- and case-insensitive search key | `java.text.Normalizer` (NFD, strip combining marks) and `Locale.ROOT` lower-casing | JDK |
| Region-aware alphabetical order | `java.text.Collator` for the current locale, precomputed `CollationKey`s | JDK |
| Deterministic default ids (D4) | `java.security.MessageDigest` (SHA-1) for UUID v5 | JDK |
| Device-local seed marker | DataStore (from `local-user-settings`) | Platform |

Deliberately not added: Paging 3 (the whole list fits in memory, and filtering needs the full set anyway), an FTS4/FTS5 table (extra schema for no measured need), and any icon library (icons come from `DenzIcons`).

### D2. Package layout additions

```
dk.rohden.denz.domain.exercise     TrackingType, MetricSet, WeightConvention, LoadRules (load, better direction,
                                   next harder step), PbThresholdKind, name rules, ExerciseNames (D18), search key normalisation,
                                   duration bounds (recovery 0-168 h, cooldown 0-600 s / 5 s)
dk.rohden.denz.data.sync           (exists) + DefaultIds: deterministic ids for default content (D4)
dk.rohden.denz.data.masterdata     entities, DAOs, MuscleGroupRepository, EquipmentRepository, VariationRepository, ExerciseRepository,
                                   ExerciseReferenceCheck (D7), StarterSet definition + StarterSetSeeder (D5)
dk.rohden.denz.plan.ui             PlanScreen (tab host), placeholder tab content
dk.rohden.denz.exercises.ui        Exercises tab, exercise editor, muscle group, equipment and variation lists/editors,
                                   pickers (muscle, equipment, variation, convention, icon), ExercisePickerSheet (D12),
                                   ExerciseTitle (D18)
dk.rohden.denz.settings.ui         (exists) + Planning section
dk.rohden.denz.designsystem        (exists) + DurationStepper, IntStepper (D12)
```

- `data.masterdata` is shared data, like `data.user` in `local-user-settings` D2, because many later features read it.
- `domain.exercise` is pure Kotlin. Its first consumers are the editor and the tests in this change, and `workout-logging`, `records-summary`, `timers-notifications` and `progress-views` will use it. That meets the "shared by 2+ features" rule for `domain`.
- Konsist (app-shell D18, local-user-settings D13) is extended: `plan.ui`, `exercises.ui`, `data.masterdata` and `domain.exercise` become allowed packages. `exercises.ui` and `plan.ui` use `data.masterdata` repositories, never DAOs or entities.

### D3. Tables

All five tables **follow the sync-ready entity convention** (local-user-settings D3): the meta columns `id`, `created_at`, `updated_at`, `deleted_at`, `local_revision`, `synced_revision`, and a `<field>_changed_at INTEGER NOT NULL` for every field listed here. Only the tables' own fields are listed.

| Table | Field | Type | Notes |
|---|---|---|---|
| `muscle_group` | `name` | TEXT NOT NULL | validated (D8) |
| | `recovery_seconds` | REAL NOT NULL | canonical seconds. Default 172800 (48 h). The UI moves in whole hours |
| | `archived` | INTEGER NOT NULL (0/1) | archive state (D6) |
| | `default_key` | TEXT (nullable) | set only for default content, never edited (D4) |
| `equipment` | `name` | TEXT NOT NULL | validated (D8) |
| | `default_convention` | TEXT NOT NULL | `WeightConvention` code |
| | `default_increment_kg` | REAL (nullable) | canonical kg. `NULL` = no increment |
| | `show_in_name` | INTEGER NOT NULL (0/1) | default 1. Part of generated names (D18) |
| | `archived`, `default_key` | as above | |
| `variation` | `name` | TEXT NOT NULL | validated (D8) |
| | `archived`, `default_key` | as above | |
| `exercise` | `movement` | TEXT NOT NULL | validated (D8). There is no stored exercise name (D18) |
| | `variation_1_id`, `variation_2_id` | TEXT (nullable), indexed | two separate fields, like the muscle tags. The second only with the first |
| | `also_known_as` | TEXT (nullable) | alternate names, normalised and joined by ", " (D8). `NULL` = none |
| | `icon` | TEXT (nullable) | icon code. `NULL` = follow tracking type. Unknown code → tracking type icon |
| | `tracking_type` | TEXT NOT NULL | `TrackingType` code, preserved when unknown (D9) |
| | `primary_muscle_id`, `secondary_muscle_id`, `tertiary_muscle_id` | TEXT (nullable), indexed | three separate fields, so per-field merge works per role |
| | `cooldown_seconds` | REAL NOT NULL | canonical seconds. Default 90 |
| | `archived`, `default_key` | as above | |
| `exercise_equipment_option` | `exercise_id` | TEXT NOT NULL, indexed | parent reference, never changed after creation |
| | `equipment_id` | TEXT NOT NULL, indexed | never changed after creation. Changing the equipment = remove and add |
| | `convention` | TEXT NOT NULL | `WeightConvention` code, preserved when unknown (D9) |
| | `position` | INTEGER NOT NULL | user order. Ties after a merge are broken by id |
| | `pb_min_reps` | INTEGER (nullable) | `NULL` = follow the global default |
| | `pb_min_distance_m` | REAL (nullable) | canonical metres. `NULL` = any distance |
| | `archived` | INTEGER NOT NULL | option archived because a log refers to it (D7) |
| | `default_key` | TEXT (nullable) | as above |
| `user_preferences` (exists) | `pb_min_reps_default` | INTEGER NOT NULL DEFAULT 1 | new user preference (local-user-settings D5 rule). `_changed_at = 0` for the existing row (local-user-settings D4 rule) |

- Options are a child table, as the convention requires for collections. Deleting an exercise tombstones its live options in the same transaction (convention rule for parents).
- The exercise names, "used by", "incomplete", "unsupported" and effective-threshold values are derived and never stored or synced.
- Booleans are INTEGER 0/1 with a Room converter. Enum-like codes are stable lowercase text (D9).

Alternatives considered: **the variation on the equipment option** instead of the exercise was rejected. All variations would share one set of muscle tags and one cooldown, although Incline and Close-Grip work different muscles, and an equipment swap could change the variation by accident. **Every combination as its own exercise** (one row per variation, equipment and movement) was rejected: the library grows several times over, tags are entered repeatedly, and an equipment swap loses its link. **Free-text variations** were rejected for the managed table, because renames, reuse and filters need one identity per variation. **A table of movements** above exercises was rejected: nothing needs a movement without an exercise, and equal movements sort together by text. **A stored full name** was rejected, because it would go stale when a part is renamed. A muscle-tag child table (exercise_id, muscle_id, role) was rejected. At most three roles exist, three columns give per-role merge and simpler queries, and the role is the column. Storing durations as INTEGER was rejected to keep the convention's single rule (canonical seconds as REAL).

### D4. Default content identity

- Every default item has a `default_key`: `muscle.<slug>`, `equipment.<slug>`, `variation.<slug>`, `exercise.<slug>`, `option.<exercise-slug>.<equipment-slug>.<convention-code>`. A slug is lowercase snake case (`[a-z0-9_]{1,40}`, words joined by `_`, for example `front_delts`, `smith_machine`, `chest_press`), the same alphabet as the D9 codes. The slug of an exercise with variations starts with their slugs (`incline_chest_press`). A key is at most 100 characters. The full list of starter keys is in D5 and is binding for `portable-format`'s bundle and `home-current`'s body-map regions.
- Its id is a **name-based UUID v5**: a fixed Denz namespace UUID, and the name `<table>:<default_key>`, written as a lowercase UUID string (sync's `ref` kind). It is computed by `DefaultIds` in `data.sync`. The same default item therefore has the same id on every device, in every app version and in `portable-format`'s bundle.
- Consequences:
  - Seeding (D5) inserts a default item only if **no row with its id exists, including tombstones**. A deleted default is never brought back, and an edited one is never overwritten.
  - Two devices that each seeded offline hold rows with the same ids, but untouched seeded rows are never uploaded (next bullet, sync D10). Only edits and deletes of default items upload, and because the ids are identical they merge per field into one entity, so no duplicates appear.
  - Seeded rows get `created_at = now` and `local_revision = 1` (the convention's insert rule), but every `<field>_changed_at = 0` (epoch). Any real user edit on any device therefore wins the per-field merge against a seed, and an untouched seeded row is pristine and never uploaded (sync D10).
- This is a deliberate, narrow exception to the convention's "random UUID v4" id rule, for default content only (assumed; recorded for owner confirmation in Open Questions). The id column, its format and the schema test are unchanged. UUID v5 and v4 differ in their version bits, so a default id can never collide with a random one. User-created rows keep random ids from `IdGenerator`.
- `portable-format` must use `DefaultIds` and the same keys for its bundled defaults. Its bundle will contain the starter keys as a subset (dependency recorded for that change).

Alternatives considered: random ids with de-duplication by `default_key` during sync and import was rejected. It needs merge logic in `sync`, `portable-format` and every reference to a default item (programs pointing at the "losing" duplicate), and it fails while two devices are offline. Not seeding until the first sync was rejected, because offline first use must work.

### D5. Starter set and seeding

- `StarterSet` is a Kotlin definition in `data.masterdata`: keys, string resource ids for names (English, from `values/strings.xml`, so all user-facing text starts in resources), values and options. Names are resolved once at seeding time and then stored as ordinary user data (assumed; translated default names are out of scope).
- `StarterSetSeeder` runs in the background from the startup path that runs `LocalUserInitializer` (local-user-settings D6), on the application scope. It runs in one Room transaction: it reads the existing ids among the starter ids (one `…IncludingDeleted` query) and inserts the missing ones. A device-local DataStore key `starter_set_version` skips the work when the current version has already been applied (assumed). An app update that raises the version adds only new items.
- Screens render what Room emits. On a very first launch the Exercises list may be empty for the few milliseconds before seeding commits. There is no spinner, and the list fills in through the normal `Flow` (see Risks).
- **After a local-data wipe** (adds to `sign-in`): `LocalDataWiper` clears every table but keeps device preferences, so the seed marker would stay set and the starter set would never come back (untouched defaults are never in the cloud, sync D10). This change extends the wiper: after clearing the tables it removes `starter_set_version` and runs `StarterSetSeeder` in the same background flow that recreates the local user. After "Use my cloud data" the seed runs and the pull then applies the account's edits and tombstones of defaults over it (change times above 0 win, tombstones delete).
- **Interim until `portable-format`**: `StarterSet`, `StarterSetSeeder`, their string resources and the `starter_set_version` marker are replaced by `portable-format`'s bundled default content and `DefaultContentImporter` (portable-format D10), which keeps every key, id and value below (its fixture test) and replaces the seed marker with its `firstImportDone`. Nothing outside `data.masterdata`, the startup path and the wiper hook refers to the starter set, so the replacement touches only those places.
- Starter content (assumed; the owner reviews it in the PR, and the full 50–100 exercise library is drafted and shipped in `portable-format`). Keys follow D4 and are binding for `portable-format` and `home-current`:

**Muscle groups (20, all 48 h):**

| Name | Key | Name | Key |
|---|---|---|---|
| Abs | `muscle.abs` | Hamstrings | `muscle.hamstrings` |
| Abductors | `muscle.abductors` | Lats | `muscle.lats` |
| Adductors | `muscle.adductors` | Lower back | `muscle.lower_back` |
| Biceps | `muscle.biceps` | Neck | `muscle.neck` |
| Calves | `muscle.calves` | Obliques | `muscle.obliques` |
| Chest | `muscle.chest` | Quads | `muscle.quads` |
| Forearms | `muscle.forearms` | Rear delts | `muscle.rear_delts` |
| Front delts | `muscle.front_delts` | Side delts | `muscle.side_delts` |
| Glutes | `muscle.glutes` | Traps | `muscle.traps` |
| Triceps | `muscle.triceps` | Upper back | `muscle.upper_back` |

**Equipment (13):**

| Equipment | Key | Default convention | Default increment |
|---|---|---|---|
| Barbell | `equipment.barbell` | total incl. bar | 2.5 kg |
| Dumbbell | `equipment.dumbbell` | per hand | 2 kg |
| Kettlebell | `equipment.kettlebell` | single implement (assumed) | 4 kg (assumed) |
| Machine | `equipment.machine` | stack | 5 kg |
| Cable | `equipment.cable` | stack | 5 kg (assumed) |
| Smith Machine | `equipment.smith_machine` | total incl. bar (assumed) | 2.5 kg (assumed) |
| EZ Bar | `equipment.ez_bar` | total incl. bar | 2.5 kg (assumed) |
| Trap Bar | `equipment.trap_bar` | total incl. bar | 2.5 kg (assumed) |
| Bodyweight | `equipment.bodyweight` | bodyweight | 2.5 kg (assumed, step for weighted/assisted) |
| Resistance Band | `equipment.resistance_band` | assisted (assumed) | none |
| Treadmill | `equipment.treadmill` | bodyweight (assumed) | none |
| Exercise Bike | `equipment.exercise_bike` | bodyweight (assumed) | none |
| Rowing Machine | `equipment.rowing_machine` | bodyweight (assumed) | none |

`show_in_name` is 1 for every type except Bodyweight and Rowing Machine (assumed).

**Variations (12):**

| Name | Key | Name | Key |
|---|---|---|---|
| Close-Grip | `variation.close_grip` | Reverse-Grip | `variation.reverse_grip` |
| Decline | `variation.decline` | Seated | `variation.seated` |
| Eccentric | `variation.eccentric` | Single-Arm | `variation.single_arm` |
| Incline | `variation.incline` | Single-Leg | `variation.single_leg` |
| Neutral-Grip | `variation.neutral_grip` | Standing | `variation.standing` |
| Paused | `variation.paused` | Wide-Grip | `variation.wide_grip` |

**What is a movement and what is a variation** (binding for default content): two exercises that would still differ with the same equipment and the same variation are separate movements, because they would otherwise share records and history. Overhead Press, Shoulder Press and Military Press are three movements, and so are Back Squat and Front Squat, or Biceps Curl, Hammer Curl and Concentration Curl. A variation makes sense for several movements and reads naturally before the equipment ("Incline Dumbbell Chest Press", but not "Romanian Barbell Deadlift", so Romanian Deadlift is a movement). An alternate name is only another word for the same movement. When in doubt, use a separate movement.

**Exercises (18, cooldown 90 s, thresholds follow the defaults):** the key is `exercise.<slug>`. Each option's key is `option.<exercise-slug>.<equipment-slug>.<convention-code>`, for example `option.pull_up.bodyweight.weighted` and `option.walking.treadmill.bodyweight`.

| Exercise (variation + movement) | Slug | Tracking type | Primary / Secondary / Tertiary | Equipment options (convention) |
|---|---|---|---|---|
| Chest Press, also known as "Bench Press" | `chest_press` | Reps × Weight | Chest / Triceps / Front delts | Barbell (total), Dumbbell (per hand), Smith Machine (total), Machine (stack) |
| Incline + Chest Press, also known as "Bench Press" | `incline_chest_press` | Reps × Weight | Chest / Front delts / Triceps | Barbell (total), Dumbbell (per hand), Smith Machine (total) |
| Back Squat | `back_squat` | Reps × Weight | Quads / Glutes / Adductors | Barbell (total), Smith Machine (total) |
| Deadlift | `deadlift` | Reps × Weight | Hamstrings / Glutes / Lower back | Barbell (total), Trap Bar (total) |
| Overhead Press | `overhead_press` | Reps × Weight | Front delts / Triceps / Side delts | Barbell (total), Dumbbell (per hand) |
| Pull-Up | `pull_up` | Reps × Weight | Lats / Biceps / Upper back | Bodyweight (bodyweight), Bodyweight (weighted), Machine (assisted), Resistance Band (assisted) |
| Lat Pulldown | `lat_pulldown` | Reps × Weight | Lats / Biceps / Rear delts | Cable (stack), Machine (stack) |
| Biceps Curl | `biceps_curl` | Reps × Weight | Biceps / Forearms / – | Dumbbell (per hand), Barbell (total), EZ Bar (total), Cable (stack) |
| Triceps Pushdown | `triceps_pushdown` | Reps × Weight | Triceps / – / – | Cable (stack) |
| Goblet Squat | `goblet_squat` | Reps × Weight | Quads / Glutes / – | Dumbbell (single), Kettlebell (single) |
| Calf Raise | `calf_raise` | Reps × Weight | Calves / – / – | Machine (stack), Dumbbell (per hand) |
| Push-Up | `push_up` | Reps × Weight | Chest / Triceps / Front delts | Bodyweight (bodyweight), Bodyweight (weighted) |
| Crunch | `crunch` | Reps | Abs / Obliques / – | Bodyweight |
| Plank | `plank` | Duration | Abs / Obliques / – | Bodyweight |
| Walking | `walking` | Distance | Calves / Glutes / – | Bodyweight, Treadmill |
| Running | `running` | Distance + Duration | Quads / Hamstrings / Calves | Bodyweight, Treadmill |
| Rowing | `rowing` | Distance + Duration | Upper back / Lats / Quads | Rowing Machine |
| Farmer's Carry | `farmers_carry` | Weight + Distance | Forearms / Traps / Abs | Dumbbell (per hand), Kettlebell (per hand), Trap Bar (total) |

Options of non-weight tracking types store the equipment's default convention, which is hidden and has no effect (D9). The starter set has 40 options.

### D6. Archive and delete

- **Archive** sets `archived = 1` (a normal field change with its own change time). Archived rows are excluded from management lists, the Exercises list and every picker unless "Show archived" is on. They stay resolvable by id for existing references, and archived muscle groups keep counting for the exercises tagged with them. **Restore** sets `archived = 0`.
- **Delete** is the convention's tombstone. The repository decides in the same Room transaction that the item is unused (D7). A delete request for an item that became used in the meantime is refused, and the UI offers Archive instead. This protects against races between screens.
- Both actions are optimistic, and the screen's UiState carries an app-shell undo prompt. Undo of archive restores `archived = 0`. Undo of delete is the convention's restore (local-user-settings D3), which also restores the options it tombstoned in the same transaction.
- **Archived options hold their pair** (owner decision): the D8 rule that (equipment, convention) is unique counts archived options too. Adding an archived pair again sets `archived = 0` on the existing row, so its id, PB threshold, position and log references are kept and no second row is created. Changing another option's convention to an archived pair is refused with an inline message, because it would leave two options with one pair.

### D7. Usage and references

- **Muscle group usage**: an SQL count of non-deleted exercises where any of the three tag columns equals the id (indexed columns).
- **Equipment usage**: an SQL count of distinct non-deleted exercises with a non-deleted option for the type.
- **Variation usage**: an SQL count of non-deleted exercises where either variation column equals the id (indexed columns).
- **Exercise and option references from later changes**: `ExerciseReferenceCheck` is a small interface with two reactive questions, "is exercise X referenced by a program or log" and "is option Y referenced by a log". It is contributed through a Hilt multibinding set. The set is empty in this change. `program-editor` and `workout-logging` contribute their checks, and tests contribute fakes. `ExerciseRepository` combines the set to decide archive-only versus delete (D6) and to lock the tracking type and the option convention (spec "Meaning-changing edits are locked once used").
- Counts and references are exposed as `Flow`s, so "Used by N exercises" updates while an editor is open.

Alternative considered: later changes edit `ExerciseRepository`'s queries to join their tables. This was rejected because it couples master data to every referencing feature, and it cannot be tested in this change.

### D8. Validation rules (`domain.exercise`, pure)

| Value | Rule | Error type |
|---|---|---|
| Muscle group / equipment / variation name | trimmed, 1–40 code points, no control characters or line breaks, unique ignoring case (`Locale.ROOT` lower-case after trimming) among non-deleted rows, archived included | empty, too long, invalid characters, duplicate, duplicate-archived |
| Movement | trimmed, 1–60 code points, no control characters. Allowed with a hint: the same movement and variation set as another live exercise, a movement that is an alternate name of an exercise with the same variation set, or one that starts with the name of a live variation or equipment type (whole words, same folding as search) | empty, too long, invalid characters (+ hints) |
| Alternate names | split at commas, each trimmed, empty and repeated ones (ignoring case) dropped, at most 5 of 1–60 code points, no control characters, at most 200 code points joined | too many, too long, invalid characters |
| Variations | distinct ids, the second only with the first. Removing the first shifts the second up | none (UI prevents) |
| Recovery period | 0–168 whole hours | out of range |
| Cooldown | 0–600 s in 5 s steps | out of range |
| Default increment | > 0 and ≤ 50 kg (or the lb equivalent), at most 2 fraction digits in the display unit, parsed with app-shell's strict decimal parser, then converted to kg (`domain.units`) | per parser rejection + out of range |
| PB minimum reps (option and global) | whole number 1–50 | out of range |
| PB minimum distance | > 0 and ≤ 1000 km (or mi), at most 3 fraction digits, converted to metres | per parser rejection + out of range |
| Search text | trimmed, at most 100 characters (input is cut at the cap) | none |
| Muscle tags | distinct ids, Secondary only with Primary, Tertiary only with Secondary. Removing a role shifts the later ones up | none (UI prevents) |
| Option | (equipment, convention) unique among an exercise's non-deleted options, archived included (D6) | duplicate, duplicate-archived |

- Error messages are string resources chosen in the UI from the error type (app-shell D14 pattern). Invalid values are never written.
- Readers do not trust stored or synced data. Tags that point to missing or deleted groups are skipped, repeated tags are de-duplicated, and the tags are compacted into role order for display without writing anything. Variations follow the same rule: missing or deleted ones are left out of the name, repeats are de-duplicated and a gap is closed. Options whose exercise or equipment is missing or deleted are hidden. Names longer than the limit (from a sync) are shown as stored and cut with an ellipsis. This is a pure display mapping with unit tests.

### D9. Tracking types and conventions (`domain.exercise`)

- `TrackingType` codes: `reps_weight`, `reps`, `duration`, `distance`, `distance_duration`, `weight_distance`. Each maps to a `MetricSet` (reps, weight, time, distance), a default icon, and a `PbThresholdKind`: min reps for `reps_weight`, min distance for `distance_duration` and `weight_distance`, none otherwise.
- `WeightConvention` codes: `total_incl_bar`, `per_hand`, `single`, `stack`, `bodyweight`, `weighted`, `assisted`. `LoadRules` (pure, unit-tested) gives:
  - `load(entered, bodyweight?)`: total, single and stack = W. Per hand = 2W. Bodyweight = B. Weighted = B + W. Assisted = B − W. Load is `null` when B is needed and unknown (body-metrics is a later change).
  - `betterDirection`: higher, except assisted (lower).
  - `nextHarder(value, step)`: value + step, except assisted (value − step, not below 0).
  - `weightEntered`: false for bodyweight.
- **Unknown codes are preserved**, a refinement of local-user-settings D3's "unknown → default" rule. Reading an unknown tracking type or convention yields `Unknown(code)` instead of the default. The exercise is shown as Unsupported, and its tracking type and options are read-only. Other fields stay editable, and their writes never touch the preserved code. Mapping an unknown type to a default would silently change the meaning of logged numbers. Nothing crashes, which is what the D3 rule protects.
- Convention visibility: shown only when the `MetricSet` contains weight. It is stored and kept regardless.
- Effective PB threshold: the option's own value, otherwise the global `pb_min_reps_default` for min-reps kinds, or "any distance" for min-distance kinds. It is computed in `ExerciseRepository` as a derived value for `records-summary`.

### D10. Exercises tab data flow, search and filter

- `ExercisesViewModel` is scoped to the Plan root back stack entry, so it survives tab switches. It combines four Room `Flow`s (exercises, options joined with equipment names, muscle groups, variations) into immutable row models on `Dispatchers.Default`. Each row has precomputed search keys (below) and `CollationKey`s for the movement and the variations in the current locale, and sorts by both. That is four queries in total, never one per row.
- **Search keys**: folding is NFD, combining marks removed, `Locale.ROOT` lower case, apostrophes removed. A row keeps one key for its name parts (variations, live option equipment names, movement) and one for its alternate names. Each holds the text with hyphens as spaces and with hyphens removed, so "pull up" and "pullup" both match "Pull-Up". The query is folded the same way, split at spaces and hyphens, and every word must be contained in either key. When a word is found only in the alternate names, the row model carries the alternate name to show. `ExerciseSearch` is a pure function in `domain.exercise`, so later lists search the same way.
- Query text and filters live in `SavedStateHandle` (they survive process death). `combine(rows, query, filters)` with `mapLatest` filters on `Dispatchers.Default` and emits `ExercisesUiState`. A few substring checks on 1,000 precomputed keys take well under 1 ms, so results land in the next frame. The text field updates from local state immediately and never waits for the filtered list.
- The list is a `LazyColumn` with stable keys (exercise id) and content types. Rows use stable/immutable models and `StatusPill`s for Incomplete, Archived and Unsupported, collapsed with `PillRow`.
- Filter UI: a row of filter chips under the search field (Muscle, Equipment, Variation, Show archived). The first three open a multi-select bottom sheet with their own search. There is a "Clear" action when any filter is active.
- Header: the Plan top app bar hides on scroll (app-shell D9). The tab row, search field and filter chips form a pinned header that never scrolls away (assumed).

### D11. Navigation and Plan tabs

- The Plan graph's start destination becomes `PlanRoute`: a `DenzScaffold` with the title "Plan", a `PrimaryTabRow`, and content for the selected tab. The tab row becomes `PrimaryScrollableTabRow` when the labels do not fit at the current width and font scale. The selected tab is `rememberSaveable` and starts at Exercises (assumed). Tab content is composed only for the selected tab. Each tab's state lives in its ViewModel (D10), so switching tabs keeps it.
- The top bar's overflow and the `PinnedActionBar` depend on the selected tab. Exercises shows "Manage muscle groups", "Manage equipment" and "Manage variations" in the overflow and "New exercise" pinned. Placeholder tabs show neither.
- New nested destinations in the Plan graph (type-safe routes): `ExerciseEditor(exerciseId: String?, initialMovement: String?)`, `MuscleGroups`, `MuscleGroupEditor(muscleGroupId: String?)`, `EquipmentList`, `EquipmentEditor(equipmentId: String?)`, `Variations`, `VariationEditor(variationId: String?)`.
- Direct links: `muscleGroupEditorDestination()` is a `NavGraphBuilder` extension that any graph can include, so `recovery-validation`, `home-current` and `progress-views` add it to their own graph. Back then returns to the linking screen, and the selected top-level destination does not change. When the id no longer resolves, the destination replaces itself with `MuscleGroups`.
- Transitions, predictive back and insets come from app-shell D6–D10 unchanged.

### D12. Editors and inputs

- One ViewModel per editor, following the `local-user-settings` D10 pattern. The draft lives in `SavedStateHandle`. Valid field changes are written per field through the repository after a 300 ms debounce (assumed) and flushed on close on the application scope. Writes use the convention's per-field helpers, so unchanged values are no-ops.
- **Create on first valid name** (the movement for exercises): the ViewModel takes an id from `IdGenerator` when the editor opens and keeps it in `SavedStateHandle`. It inserts the row on the first valid name and updates it afterwards, so process death never creates a second row.
- Exercise editor layout (depth layers): the generated name as the header, updated from the draft, then a top block with movement (with its hints), variations, the option list, tracking type (segmented choice or sheet when it does not fit) and Primary muscle. A "More" expandable section holds alternate names, Secondary/Tertiary, icon and cooldown. Each option row shows the equipment, the convention label and the full name. Tapping a row opens a bottom sheet with the convention choice (each convention with a one-line explanation from resources) and the PB threshold ("Use default" or own value). Removing an option uses the row's remove action with undo. A lock `StatusIcon` with a `DetailPopup` explains locked fields (D7).
- Pickers are bottom sheets with search: a muscle picker and a variation picker, each with "Add '<text>'" when no name matches, an equipment picker, and an icon picker (a grid of a fixed set of exercise icons in `DenzIcons`, assumed about 12, each with a description).
- **`ExercisePickerSheet`** (for later screens; specs "Other screens can pick an exercise" and "The picker lists exercises with their equipment"): a reusable bottom sheet in `exercises.ui` that returns an `ExerciseChoice(exerciseId, optionId)`. Exercises are preconfigured with their equipment, so the sheet has one `ExerciseTitle` row per live option of each live, non-archived exercise, and no caller asks for the equipment afterwards (owner decision). It reuses the search and filter rules of D10, with the search key and equipment filter of a row covering only its own option. Exercises without an option are left out. "New exercise" opens `ExerciseEditor(null, <search text>)`. When the editor closes, one option is returned directly, several are shown in the sheet for the user to choose, and none returns to the sheet with nothing chosen. No screen in this change opens it. It is tested with a test-only host screen, like `muscleGroupEditorDestination()`. `program-editor`, `workout-logging` and `goals-achievements` open it, and `portable-format` later points its source at the choosable-exercises query.
- New `designsystem` components:
  - `DurationStepper`: value text with − / + buttons (48 dp, repeat on hold). Tap opens text entry (hours, or m:ss). Accessibility semantics are those of an adjustable value with range info and increase/decrease actions.
  - `IntStepper`: the same for whole numbers (PB reps).
  Both clamp to their range.
- Row actions: a trailing overflow icon on each row (plus long-press on the row) opens Archive/Restore and, when allowed, Delete. A hint explains when Delete is unavailable.

### D13. Settings Planning section

- `SettingsViewModel`/`SettingsUiState` gain `pbMinRepsDefault`. `UserPreferencesRepository` gains the field and its per-field update. The section is inserted between General and About (local-user-settings D10), with one `IntStepper` row "PB minimum reps (default)" with supporting text ("1 = any set counts"). Later changes (`recovery-validation`) add their rows to the same section.
- Effective thresholds (D9) observe the preference, so options that follow the default update at once.

### D14. Sync and sign-in integration

- **Registry entries** (sync D4): five entries are appended to `SyncRegistry` and the same five to `backend/contracts/sync-types.json`. Codes equal the table names. None is a singleton. Limits mirror D8, and the server re-checks them as untrusted input:

| Code | Fields (kind, nullable, limits) |
|---|---|
| `muscle_group` | `name` text max 40; `recovery_seconds` real 0–604800; `archived` boolean; `default_key` text nullable max 100 |
| `equipment` | `name` text max 40; `default_convention` code; `default_increment_kg` real nullable 0–50; `show_in_name` boolean; `archived` boolean; `default_key` text nullable max 100 |
| `variation` | `name` text max 40; `archived` boolean; `default_key` text nullable max 100 |
| `exercise` | `movement` text max 60; `variation_1_id`, `variation_2_id` ref nullable; `also_known_as` text nullable max 200; `icon` code nullable; `tracking_type` code; `primary_muscle_id`, `secondary_muscle_id`, `tertiary_muscle_id` ref nullable; `cooldown_seconds` real 0–600; `archived` boolean; `default_key` text nullable max 100 |
| `exercise_equipment_option` | `exercise_id` ref; `equipment_id` ref; `convention` code; `position` integer 0–10000 (assumed); `pb_min_reps` integer nullable 1–50; `pb_min_distance_m` real nullable 0–1609344 (1,000 mi); `archived` boolean; `default_key` text nullable max 100 |

- The existing `user_preferences` entry gains `pb_min_reps_default` integer 1–50 on both sides.
- Codes (`tracking_type`, conventions, `icon`) use sync's `code` kind, so unknown codes from a newer app version are accepted and preserved, matching D9. Icon codes therefore use the same `[a-z0-9_]` alphabet.
- sync's machine checks (schema ↔ registry ↔ contract, field and row-size limits) and its generic backend tests cover the new entries. No backend code changes; the contract file changes the registry version, which sync already handles (re-pull, retry of rejected rows).
- Default ids (D4) travel like any id. Untouched seeded rows are pristine and never uploaded (sync D10); edited, archived or deleted defaults upload normally, and their tombstones reach devices that still hold the untouched copy.
- Partial arrival: there are no foreign keys, and readers hide dangling references (D8), as sync D11 expects for children. An option that arrives before its exercise stays invisible until the exercise arrives, and a variation that has not arrived is left out of the name until it does.
- **Local-data check** (adds to `sign-in`, whose D9 counts every table by default and asks the change that creates automatic rows to add an override): `LocalDataDetector` gains overrides for `muscle_group`, `equipment`, `variation`, `exercise` and `exercise_equipment_option` that count a row only when `default_key IS NULL OR local_revision > 1 OR deleted_at IS NOT NULL`. An untouched starter set therefore never triggers sign-in's "cloud data and local data" prompt. This is the same criterion `portable-format` D11 states for its default content, so that change finds the overrides already in place. Sign-in's override-existence schema test covers the new entries.
- Tests use `sync`'s two-device harness (D18): mapping round-trip tests for every field, per-field merge and delete-wins tests with `FakeSyncServer`, and a two-device default-content test proving one row per default id.

### D15. Database migration

- `DenzDatabase` version +1 from the version current at apply time (after `sync`): it adds the five tables with indexes and the `user_preferences` column (default 1, `_changed_at` 0). Room auto-migration is used where it covers this, otherwise a manual migration. It is tested with `MigrationTestHelper` from the previous committed schema in `connectedCheck`. The schema convention test covers the new tables with no allowlist entry.

### D16. Konsist and checks added

| Rule | Purpose |
|---|---|
| `plan.ui`, `exercises.ui`, `data.masterdata`, `domain.exercise` are allowed packages. `domain.exercise` imports no Android, AndroidX, Compose or feature packages | layout, pure domain |
| `exercises.ui` and `plan.ui` never import `data.masterdata` `*Dao`/`*Entity` | no Room in UI |
| `DefaultIds` is the only caller of name-based UUID creation | one identity rule |
| Starter set names are string resource ids, not literals | strings in resources |
| `ExerciseNames` is the only code that joins movement, variation and equipment names (checked by allowing the `movement` property of the exercise models only in `data.masterdata`, `domain.exercise` and `exercises.ui`, and later in `portable-format`'s handlers, assumed) | one name everywhere |

### D17. Test harness for this change

| Area (spec requirement) | Test type | Runs in |
|---|---|---|
| `LoadRules`, tracking types/metrics, threshold kinds and effective threshold, validation rules and hints, `ExerciseNames` (every order, left-out equipment, weighted/assisted, bracketed conventions, missing parts), `ExerciseSearch`, search key normalisation, tag and variation compaction and dangling-reference display mapping, `DefaultIds` determinism and version bits | Pure JUnit with da-DK/en-US where formatting is involved | quickCheck |
| Schema convention on new tables, starter set coverage (every tracking type and convention, every tag, option and variation references a starter key, default names in title case, no movement starting with a starter variation or equipment name) | JVM unit tests on the exported schema and the `StarterSet` definition | quickCheck |
| Repositories: seeding idempotence (restart, update with new items, tombstoned defaults not revived, edited defaults kept, epoch change times), usage counts, archive vs delete in one transaction, delete refused when used, parent delete tombstones options and undo restores them, name uniqueness incl. archived, `ExerciseReferenceCheck` with fake contributions, unknown codes preserved on unrelated edits | Robolectric + in-memory Room + Turbine, fake `Clock`/`IdGenerator` | quickCheck |
| ViewModels: search/filter combination and saved state, create-on-first-valid-name with process-death restore, debounced writes and flush, undo prompts, Planning setting | JUnit + coroutines-test + Turbine with fake repositories | quickCheck |
| Screens: Plan tabs (order, placeholders, state, 200%, TalkBack), Exercises list rows and pills, `ExerciseTitle` (long names, 200%, one TalkBack text), search/filters/empty state, editor depth layers and locks, management screens, steppers' semantics, Settings Planning | Compose UI tests on Robolectric + Roborazzi matrix (light/dark, phone/tablet, 200%) with ATF checks | quickCheck |
| Sync mapping and merge for the five types and the new preference field; two-device default content; registry ↔ schema ↔ `sync-types.json` checks | `sync`'s registry checks and two-device harness (JVM); sync's generic backend tests over the contract | quickCheck / `dotnet test backend` |
| `LocalDataDetector` overrides (fresh install with starter set, edited, archived and deleted default, custom item) and the wiper hook (starter set back after a wipe, deleted defaults from the account staying deleted after the pull) | Robolectric + in-memory Room, temp DataStore | quickCheck |
| `ExercisePickerSheet` (one row per option, search and equipment filter per row, archived and incomplete not offered, create with one, several and no options, offline) | Compose UI tests with a test-only host | quickCheck |
| Migration from the previous schema | `MigrationTestHelper` | `connectedCheck` |
| Journey: offline first launch → Plan → Exercises → search → create exercise with a variation, muscles and options → manage muscle groups (recovery change, archive with undo) → Settings Planning | Maestro flow (smoke tag), StrictMode clean | CI `android-device` |
| Frame timing scrolling the Exercises list and typing in search; search latency with 1,000 exercises | Macrobenchmark journey extension (frame timing) and a JVM micro-timing test for filtering 1,000 rows | nightly / quickCheck |

### D18. Exercise names (`ExerciseNames`, `ExerciseTitle`)

```
variation(s)     equipment        movement
Incline          Dumbbell         Chest Press     full name   "Incline Dumbbell Chest Press"
Incline          -                Chest Press     name        "Incline Chest Press"
-                (Bodyweight)     Pull-Up         full name   "Pull-Up"
-                Weighted         Pull-Up         full name   "Weighted Pull-Up"
Seated,
  Single-Arm     Cable            Row             full name   "Seated Single-Arm Cable Row"
```

- `ExerciseNames` (pure, `domain.exercise`) takes an exercise's display-mapped parts (D8) and, optionally, one option, and gives an `ExerciseName`: `setup` (the parts before the movement), `movement`, and `full` (one line). The words "Weighted", "Assisted", "pair", "single" and the other convention labels come in from string resources, so the function stays free of Android.
- Order of `setup`: variation 1, variation 2, "Weighted" or "Assisted" (only when the `MetricSet` has weight), equipment (only when `show_in_name`). When `setup` would name neither equipment nor a qualifier, `setup` still ends with the equipment name, but `full` leaves it out.
- Bracketed conventions: when two live options of the exercise give the same `full`, each gets its convention label in brackets at the end.
- Unknown conventions add nothing. An archived equipment type or variation keeps its name.
- `ExerciseRepository` returns an `ExerciseName` with every exercise and option it gives out. Consumers show it and never store it. Logs, goals and plans keep ids, so a renamed part shows everywhere, including past workouts.
- `ExerciseTitle` (`exercises.ui`, reusable) renders `setup` above `movement`: `setup` in `titleMedium` and `onSurface`, `movement` one step larger and heavier (assumed styles, exact sizes set with the owner's screenshots). Both wrap and neither is ellipsised. It has no click action, and its merged semantics read `full`. One-line places use `full` with an end ellipsis, which keeps the equipment because it comes before the movement.
- In the Exercises list no option is chosen, so `setup` holds only the variations and the row lists all equipment names below the movement.
- The word order is English. Another language needs its own order (Open Questions).

## Performance

- **Main-thread impact**:
  - Seeding runs once per starter-set version in a background transaction. Later starts only read one DataStore key off the main thread.
  - All reads are Room `Flow`s. Row mapping, search keys, collation and filtering run on `Dispatchers.Default`. The main thread only renders `ExercisesUiState`.
  - The search field echoes keystrokes from local state, and results follow in the next frame.
  - Writes are optimistic: UiState first, then a debounced repository write on the application scope.
  - The lists are lazy, with stable keys and content types, and their row models are stable for Compose skipping.
  - Usage counts are indexed SQL aggregates, re-emitted only when their tables change.
- **Expected latency** (assumed targets):
  - Filtered results within 16 ms of a keystroke for 1,000 exercises on the S26 Ultra (filtering itself < 1 ms).
  - Plan first frame with the list from a warm database < 50 ms after navigation.
  - Seeding transaction < 100 ms once on first launch.
  - The app-wide frame target (≥ 95% of frames within the deadline, P99 ≤ 50 ms) while scrolling and searching.
  - Startup targets unchanged (seeding is off the startup critical path).
- **How measured**:
  - A JVM micro-timing test of the filter function over 1,000 generated rows (a generous bound to avoid flakiness).
  - The frame-timing macrobenchmark journey extended with Plan → Exercises scroll and search typing, with the nightly 10% regression alert (app-shell D20/D23).
  - The baseline profile journey extended with Plan, Exercises, the editor and the management screens.
  - The StrictMode-clean Maestro flow.
  - The Compose stability check covering the new UiState and row models.

## Security

- **Secretless**: confirmed. No new keys, tokens, permissions, network endpoints or CI secrets. Sync uses `sync`'s authenticated, secretless channel unchanged. No exception is requested.
- **Assets**: master data (exercise, muscle, equipment and variation names and settings). It is user data but not sensitive health data. It is stored in the app-private Room database under the existing at-rest protections (local-user-settings Security), and auto-backup stays off.
- **Trust boundaries**:
  - (1) user input in names, numbers and search;
  - (2) rows read from disk or received through sync, which may come from another app version or be malformed;
  - (3) the bundled starter set (build-time trusted).
- **Untrusted inputs**:
  - Names are validated for length in code points and control characters (D8). Numbers go through app-shell's strict parser with ranges and precision.
  - Search text is capped at 100 characters and only used for in-memory matching, never in SQL.
  - All SQL uses Room parameterised queries.
  - Synced values are re-validated on display: unknown codes are preserved but inert, over-long names are cut for display, dangling references are hidden, and duplicate tags are de-duplicated. Nothing crashes or changes meaning.
  - Server-side field limits come from the `sync-types.json` entries (D14), checked by sync's `SyncValidator`.
- **Authn/authz**: unchanged. Synced rows are partitioned by the signed-in user's object id (`sync`).
- **Logging and privacy**: names and values are never logged.

## Cost

No cost impact. No Azure resource or paid service is added. Untouched default items are never uploaded (sync D10), so the Table Storage footprint per user is only the defaults the user edited, archived or deleted plus user-created items and their options (tens to a few hundred small entities), and a few transactions per edit, in the existing storage account. That is negligible within the approved dev estimate (< $1/month, azure-foundation). Pricing source: https://azure.microsoft.com/pricing/details/storage/tables/. Cheaper alternatives are not applicable.

## Risks / Trade-offs

- [Deterministic ids for default content deviate from the convention's "random UUID v4" rule] → Limited to rows with a `default_key`, computed in one place (Konsist), and the version bits differ from v4. Recorded as assumed for owner confirmation. Without it, de-duplication would be needed in `sync`, `portable-format` and every referencing feature.
- [Two devices offline create custom groups with the same name, so after sync two "Serratus" exist despite the uniqueness rule] → Both are shown. Uniqueness is checked only at edit time, so renaming either works. `portable-format`'s match-by-name picks the oldest by `created_at` (noted for that change).
- [Changing the variation of an exercise with history relabels past sets, for example Incline to Decline] → Accepted: the usual reason is correcting a mistake, and locking it would leave wrong names forever. A real change of exercise is a new exercise.
- [The movement/variation split is a judgement call, so users may model the same exercise in two ways] → The D5 rule guides default content, and hints point out duplicates, alternate names and a variation typed into the movement.
- [Generated names can get long (two variations and a long equipment name)] → Cards wrap, and one-line places cut only the end. Tested at 200% font.
- [Concurrent edits of different tag roles or variations produce a repeat or a gap] → The display mapping de-duplicates and compacts. The next edit writes a clean set.
- [Locking the tracking type depends on later changes contributing reference checks] → The multibinding seam is tested now with fakes. `program-editor` and `workout-logging` must contribute their checks (dependency noted for them).
- [Clients push the new types before the backend with the new `sync-types.json` is deployed, so the server rejects them] → sync records the rejections and retries them when the server's registry version changes (sync D12). Nothing is lost, and the UI is not affected.
- [The starter set is interim and `portable-format` replaces it] → Keys, ids and values in D5 are binding for the bundle (portable-format's fixture test). The seeder is reached only from the startup path and the wiper hook (D5), so the swap is local.
- [The very first Exercises frame on a fresh install may be empty before seeding commits] → Seeding is a single fast transaction started at process start. The list fills in through the `Flow`, and no empty-state message is shown until seeding has finished once (the seed marker is part of UiState, assumed).
- [Default increments are kg values, so lb users see 5.51 lb steps] → Display rounding only. Gyms define real increments later, and lb-native defaults are an open question.
- [Starter names are stored in English and do not follow a later language change] → Accepted while English is the only language. Recorded as an open question.
- [A 1,000-row in-memory model costs memory] → About 1,000 small immutable objects (well under 1 MB). Acceptable. FTS remains possible later without changing behaviour.
- Trade-off: three tag columns and two variation columns instead of child tables limit an exercise to three muscles and two variations. This is intended by the spec.

## Migration Plan

- Database: version +1 with a tested migration (D15). Existing installs get the new tables empty, and the seeder fills them on the next start. The user-preferences row gets `pb_min_reps_default = 1` with change time 0, so any explicit choice on any device wins.
- The Plan placeholder is replaced by the tab host. No user data existed in Plan.
- Rollout: the existing required checks (`android-quick`, `android-assemble`, `android-device` and the backend checks, which run because `backend/contracts/sync-types.json` changes). No new required checks. The backend deploy from `main` carries the new contract.
- Rollback: revert the PR. Room refuses to open a database with a newer version in an older build, so a rolled-back build needs app data cleared on test devices (owner test data only, before Play release). Synced master-data entities stay in Table Storage and are ignored by older clients.

## Open Questions

- Default-content ids (D4): the owner confirms the deterministic-id exception for default content. If rejected, `portable-format` and `sync` must de-duplicate by `default_key` instead.
- lb-native default increments (for example 5 lb barbell, 5 lb dumbbell, 10 lb machine) for users whose unit is lb at seeding time.
- A global "default cooldown for new exercises" setting (the brief lists default cooldown among synced user preferences). Not built here: new exercises start at 90 s.
- Translating default content names when more languages arrive (for example keep showing a resource name until the user renames the item), and the word order of generated names in those languages.
- The final default Plan tab once Calendar exists (`scheduling-calendar`).
- Starter set content, the assumed variation list and the assumed equipment defaults (not shown in names: Bodyweight and Rowing Machine; Kettlebell single 4 kg, Cable 5 kg, Smith/EZ/Trap Bar 2.5 kg, Resistance Band assisted): the owner reviews them in the PR.

# Design

## Context

`app-shell` delivers the Android project, navigation (Home, Plan, Profile; Settings inside the Profile graph), the Denz theme, shared components (`DenzScaffold`, `PinnedActionBar`, `DenzTopAppBar`, `StatusPill`, `DetailPopup`, undo snackbar handling), the `DenzIcons` registry, regional formatting in `domain.format` with `RegionalSettings`, the Konsist rules (app-shell D18), `quickCheck` (app-shell D19), StrictMode, Maestro smoke flow and benchmarks. This design reuses all of them and does not redefine them. See proposal.md (Why) for motivation and `specs/local-user`, `specs/app-settings` and `specs/profile` for the required behaviour. Constraints that shape this design:

- **Nothing is stored yet.** No Room, DataStore, DI or clock abstraction exists (app-shell non-goals). This change adds the first database, so its schema and conventions become the baseline that all later changes migrate from.
- **Sync is designed but not built.** The brief fixes the later sync model: the server merges per field (last write wins) with ETag optimistic concurrency on Table Storage, delete wins over a concurrent edit, tombstones sync, ids are generated on the client, and only facts sync (never derived data). The local storage convention must make that possible without migrating every table when `sync` arrives.
- **Startup and theme.** app-shell D11 shows the platform splash with no keep-on-screen condition and app-shell D5 picks the scheme from `isSystemInDarkTheme()`. A stored theme override must therefore be known to the platform before the first frame, or a wrong-theme frame appears.
- **Owner approvals.** Room, DataStore and Hilt are first-party Jetpack libraries that the brief counts as platform. Any other dependency needs owner approval.
- **This change sets conventions** for 19 later changes (D3, D4, D12). Choices favour obvious, checkable rules over clever ones.

## Goals / Non-Goals

**Goals:**
- One concrete, machine-checked sync-ready entity convention (D3) that later changes follow by reference ("follows the sync-ready entity convention").
- One storage split: user preferences in Room under the convention, device preferences in DataStore (D5). Every later setting picks one of the two by a simple rule.
- Dependency injection wired once (D9) so later changes only add modules and `@Inject` constructors.
- No main-thread I/O, no added startup latency on the first frame, and no wrong-theme frame (D7, Performance).

**Non-Goals:**
- No sync engine, no upload or pull, no server columns (ETag, server timestamps), no WorkManager. `sync` adds these. The convention only reserves what the client must record locally.
- No tombstone purge. Tombstones are kept until `sync` defines a purge after server acknowledgement (assumed).
- No encryption of the local database beyond Android's file-based encryption (see Security).
- No plug-in or multibinding system for Settings sections. Later changes add their section to the Settings screen directly (D10).
- No generic repository base class or DAO generator. Each entity has its own small DAO and repository that use shared pure helpers (D3).
- No change to app-shell's navigation structure beyond adding destinations inside the Profile graph.

## Decisions

### D1. Dependencies and lean-architecture justification

| Dependency | Scope | Why it is needed | Status |
|---|---|---|---|
| Room runtime + ktx (+ compiler through KSP), Room Gradle plugin (schema location) | app / build | single source of truth for user data, reactive `Flow` reads, exported schemas for migrations | Platform (Jetpack, binding stack) |
| `room-testing` | androidTest / test | `MigrationTestHelper`, schema checks | Platform |
| DataStore Preferences | app | device preferences (theme, welcome card handled) | Platform (Jetpack) |
| Hilt (`hilt-android`, compiler through KSP, `hilt-android-testing`) and the Hilt Gradle plugin | app / test / build | dependency injection, test replacement of clock, database and DataStore | Platform (binding stack) |
| AndroidX Hilt navigation/lifecycle Compose integration (`hiltViewModel()`) | app | obtaining injected ViewModels inside Navigation Compose destinations | Platform (Jetpack) |
| KSP Gradle plugin (`com.google.devtools.ksp`) | build | annotation processing required by Room and Hilt (kapt is in maintenance mode) | Build tool of the approved libraries (assumed: covered by the Room/Hilt approval; listed for owner confirmation in Open Questions) |
| `java.time`, `java.util.UUID`, `android.app.UiModeManager` | app | clock, ids, persisted per-app night mode | Platform (JDK / Android) |
| kotlinx.serialization (already in app-shell) | app | parsing the bundled licences index (D11) | Approved (brief) |

No dependency needs new owner approval beyond the KSP confirmation. Deliberately not added:
- Proto DataStore with protobuf: needs the protobuf toolchain, which is not approved, and Preferences DataStore covers a handful of keys.
- `play-services-oss-licenses` or AboutLibraries for the licences screen: one is a Play services plugin and the other a third-party library, both needing approval. A bundled licences index with a completeness check (D11) is enough.
- SQLCipher or other database encryption: third-party, needs approval, and the threat model does not need it now (Security).
- AppCompat (for `AppCompatDelegate.setDefaultNightMode`): unnecessary with minSdk 31, where `UiModeManager.setApplicationNightMode` exists (D7).
- `kotlinx-datetime`: `java.time` is available on minSdk 31 and covers instants, zones and clocks.

### D2. Package layout additions

```
dk.rohden.denz.di                  Hilt modules: time, database, DataStore, coroutines
dk.rohden.denz.data.db             DenzDatabase, type converters, migrations
dk.rohden.denz.data.sync           sync-ready convention helpers (pure): stamps, revisions, SyncedRecord contract
dk.rohden.denz.data.user           local user + user preferences: entities, DAOs, LocalUserRepository,
                                   UserPreferencesRepository, LocalUserInitializer, display name rules
dk.rohden.denz.data.device         DevicePreferencesRepository (DataStore), ThemeApplier
dk.rohden.denz.domain.units        pure units: WeightUnit, DistanceUnit, conversions, region defaults
dk.rohden.denz.home.ui             (exists) + welcome card and welcome sheet
dk.rohden.denz.profile.ui          ProfileScreen, ProfileViewModel, name editor sheet
dk.rohden.denz.settings.ui         SettingsScreen, SettingsViewModel, licences list and detail
dk.rohden.denz.settings.data       LicencesRepository (bundled licences index)
```

- The local user and preferences are read by three features (Home, Profile, Settings) and later by almost every feature. They therefore live in a shared `dk.rohden.denz.data` package rather than in one feature's `data` package, mirroring the "domain only when shared by 2+ features" rule for shared data.
- `domain.units` is pure Kotlin. It is shared by Settings, Home's welcome sheet and every later change that shows a weight or distance.
- Konsist rules from app-shell D18 are extended (D13): `data..` and `di` become allowed packages, feature `ui` may use shared `data..` repositories but never DAOs or entities, and `data..` never imports `ui`.

### D3. The sync-ready entity convention

Every table that holds user-owned facts ("synced table") follows these rules. Later changes state "follows the sync-ready entity convention" and add only their own fields.

**Columns (Room, SQLite types):**

| Column | Type | Rule |
|---|---|---|
| `id` | `TEXT NOT NULL PRIMARY KEY` | random UUID v4, lowercase canonical 36-character form, generated on the device by the injected `IdGenerator` at creation. Never changes, never reused. Exception: default content and derived-key rows (identity follows from a key, for example one row per gym and equipment) may use deterministic name-based UUIDs in the same column format, computed in one place and documented by the owning change |
| `created_at` | `INTEGER NOT NULL` | UTC epoch milliseconds from the injected `Clock` at creation. Never changes |
| `updated_at` | `INTEGER NOT NULL` | the maximum of all `*_changed_at` values and `deleted_at`. Maintained on every effective write |
| `deleted_at` | `INTEGER` (nullable) | `NULL` = live. A value = tombstone with the deletion instant |
| `local_revision` | `INTEGER NOT NULL` | starts at 1 on create, plus 1 on every effective local write (field change, delete, restore) |
| `synced_revision` | `INTEGER NOT NULL DEFAULT 0` | the `local_revision` the server last acknowledged. Written only by `sync`. Stays 0 until then |
| `<field>` | per type | one column per synced field (see value rules) |
| `<field>_changed_at` | `INTEGER NOT NULL` | UTC epoch milliseconds of the field's last effective change |

**Naming:** snake_case singular table names (`user_profile`), snake_case column names set explicitly with `@ColumnInfo`. Kotlin entity properties use `Instant` for every `*_at` column through one Room type converter (`Instant` ↔ epoch milliseconds) in `DenzDatabase`.

**Value rules:**
- Enumerations are stored as stable lowercase text codes (`"kg"`, `"lb"`), never ordinals. An unknown code read from disk maps to the field's default, so newer data never crashes an older reader.
- Measured quantities are stored in canonical units as `REAL`: kilograms, metres, seconds (D8).
- One synced field is one column. Collections and ordered lists are child tables whose rows follow this convention and carry the parent id and their own position field. No JSON blobs inside synced columns, because they defeat per-field merge (assumed rule for later changes).
- References to other synced rows are plain `TEXT` id columns with an index. There are no SQLite `FOREIGN KEY` constraints between synced tables (assumed), because sync may pull a child before its parent and soft delete never triggers `ON DELETE`. Repositories enforce references.

**Write rules (pure helpers in `data.sync`, used by every entity's repository inside one Room transaction):**
- *Field change:* compare the new value with the stored one. Equal means no-op: nothing is written, no timestamp or revision changes. Otherwise set the value, set `<field>_changed_at = stamp(previous, now)`, recompute `updated_at`, and increment `local_revision`.
- *Monotonic stamp:* `stamp(previous, now) = max(now, previous + 1 ms)`. A field's change time on one device therefore always moves forward, even when the device clock moves backwards. Cross-device clock skew is left to the server's merge (Risks).
- *Create:* new id, `created_at = updated_at = every <field>_changed_at = now`, `deleted_at = NULL`, `local_revision = 1`, `synced_revision = 0`. Exception: seeded default content may set every `<field>_changed_at = 0` (epoch) so any real edit wins a later merge; the owning change documents it.
- *Delete:* set `deleted_at = stamp(updated_at, now)`, recompute `updated_at`, increment `local_revision`. Field values stay, so undo can restore them and `sync` can upload just the tombstone. Deleting a parent tombstones its children in the same transaction (assumed rule for later changes).
- *Restore (undo within the undo window):* set `deleted_at = NULL`, `updated_at = stamp(updated_at, now)`, increment `local_revision`. How an un-delete merges with a server tombstone is defined by `sync` (Open Questions).
- Read-modify-write always runs inside a Room transaction, so concurrent writes in the process never lose an update.

**Read rules:**
- Every DAO query used for display, counting or choices filters `deleted_at IS NULL`. Queries that must see tombstones (only `sync` and the convention tests) end their method name in `IncludingDeleted`. A Konsist rule checks every `@Query` on a synced table for one or the other (D13).
- Reads are `Flow`s from Room, so screens update reactively and never block.

**Change tracking:** a row is *dirty* (changed since its last upload) when `local_revision > synced_revision`. `sync` uploads dirty rows and, on acknowledgement, sets `synced_revision` to the revision it uploaded. A row changed again during upload stays dirty because its revision moved on. No separate dirty flag or change log is needed, and nothing is lost if the process dies mid-upload.

**Sync mapping (for `sync`, informative):** one row maps to one Table Storage entity. Each field travels with its `_changed_at`, `deleted_at` travels as its own field, and the server merges field by field by the later change time, with delete winning over a concurrent edit. `updated_at` is derived and need not be trusted from clients.

**Machine checks:** a JVM schema test reads the latest exported Room schema JSON (D4) and asserts, for every table not on an explicit allowlist of non-synced tables (empty today), the meta columns with exact types and nullability, the `id` primary key, and a `NOT NULL INTEGER <field>_changed_at` for every other column. A later change that adds a table or column without the convention fails `quickCheck`.

Alternatives considered: a single JSON map of field change times per row was rejected, because it is not checked by Room or SQL, is costly to update and is invisible to the schema test. A separate change-log table (entity, id, field, time) was rejected as an extra write per field and an extra join for every merge. A boolean dirty flag was rejected because a change made during an upload would be lost when the flag is cleared. A separately encoded hybrid logical clock (wall time + counter + node id per value) was rejected as a different column meaning than the per-field LWW model needs. The device-local monotonic stamp covers the same-device case, and once `sync` stores pulled change times as received, the same `<field>_changed_at` values act as a per-field hybrid logical stamp (framing and cross-device rules owned by `sync`) without changing this convention.

### D4. Database

- One Room database, `DenzDatabase`, file `denz.db`, version 1, with the tables `user_profile` and `user_preferences`. Every later change adds its tables to this database and bumps the version.
- `exportSchema = true`. Schemas go to `android/app/schemas/` through the Room Gradle plugin and are committed. The schema test (D3) and migration tests read them.
- Migrations: from version 1 on, every schema change ships a migration (Room auto-migration where it applies, otherwise a manual migration), tested with `MigrationTestHelper` in the instrumented suite (`connectedCheck`). Destructive fallback is never enabled (assumed, even before Play release), so the owner's test data survives updates.
- A column added by a later migration to an existing synced table gets its default value and `<field>_changed_at = 0` (epoch) for existing rows (assumed rule), so any explicit value set on any device wins a later merge.
- Room's default journal mode (WAL) and its background query executors are used. The database is opened lazily by the first query, which always runs off the main thread.

### D5. Storage split: user preferences in Room, device preferences in DataStore

| Kind | Store | Members now | Rule for later settings |
|---|---|---|---|
| User preferences | Room table `user_preferences` (one row, sync-ready convention) | weight unit, distance unit | belongs to the person and should be the same on every device: recovery mode, defaults, PB threshold, cross-program setting, auto-finish rules, default cooldown |
| Device preferences | Preferences DataStore file `device_preferences` | theme, welcome card handled | depends on the device or is a per-device UI state: notification categories, keep screen on, haptics |

Why Room for user preferences: they are facts that must sync with per-field change times, tombstone-free singleton semantics and dirty tracking. Putting them in the same database as all other user data means one convention, one schema check, one sync pipeline and transactional consistency (the local user and its preferences are created in one transaction). DataStore offers no per-field change times or change tracking, so syncing it would need a second mechanism.

Why DataStore for device preferences: they must never sync. Keeping them physically outside the synced database makes accidental upload impossible and leaves no synced-looking table without the convention. DataStore is the stack's preference store (tech-stack.md), is asynchronous and safe off the main thread, and survives process death.

- `DevicePreferencesRepository` exposes one `Flow<DevicePreferences>` with typed values. Missing keys and unknown values map to defaults (theme System, welcome card not handled). Read `IOException`s are caught and emit defaults, other errors propagate.
- Keys are stable strings. Values are stored as text codes for enums, so the same unknown-code rule as D3 applies.

### D6. Local user

- `user_profile` columns: the D3 meta columns plus `display_name TEXT` (nullable) and `display_name_changed_at`. `user_preferences` columns: the D3 meta columns plus `weight_unit TEXT NOT NULL`, `weight_unit_changed_at`, `distance_unit TEXT NOT NULL`, `distance_unit_changed_at`.
- At most one live row exists in each table. Both rows have their own random id. The `user_profile` id is the local user id that `sign-in` links to an account.
- `LocalUserInitializer` runs once per process start from `DenzApplication.onCreate`, launched on the injected application scope on a background dispatcher. It calls `LocalUserRepository.ensureLocalUser()`, which in one Room transaction inserts the profile and the preferences (with region defaults from `domain.units`, D8) only if no live profile exists. Every write path (for example setting the name or a unit) calls the same ensure step inside its own transaction, so a write that races the initializer still finds or creates exactly one user. Room serialises transactions, so concurrent callers cannot create two users.
- Reads: `LocalUserRepository.observe()` and `UserPreferencesRepository.observe()` emit `null` until the row exists. ViewModels map `null` to the no-name state and to the region-default units, so screens render at once without a spinner.
- Display name rules are a pure function in `data.user` used by both Home's welcome sheet and Profile's editor: trim surrounding whitespace, empty means no name, at most 40 characters counted as Unicode code points (assumed, so emoji count as one), refuse line breaks and other control characters with a typed rejection. Rejection messages are string resources chosen in the UI, following app-shell D14's pattern.
- The avatar initial is derived in the ViewModel: the first code point of the first word if it is a letter, upper-cased with the current locale. Otherwise there is no initial and the person icon from `DenzIcons` is used.

### D7. Theme application without a wrong-theme frame

- The theme setting's source of truth is the `theme` key in DataStore (device preference).
- `ThemeApplier` (in `data.device`) observes it in the background and mirrors it to the platform with `UiModeManager.setApplicationNightMode` (API 31+, our minSdk): Light → `MODE_NIGHT_NO`, Dark → `MODE_NIGHT_YES`, System → the mode that follows the device setting (assumed `MODE_NIGHT_AUTO`, verified by an instrumented test on API 31 and the newest CI image).
- The platform persists this per-app night mode and applies it to the app's configuration before any app code runs. The splash screen (night-qualified launch theme from app-shell D11), the window background and the first Compose frame therefore all use the chosen theme, with no read on the startup path. `DenzTheme` keeps using `isSystemInDarkTheme()` (app-shell D5), which now reflects the app's night mode, and the system bar style follows the same decision.
- `MainActivity` declares that it handles `uiMode` configuration changes itself (assumed), so a theme switch recomposes with the new configuration instead of recreating the activity. Navigation and scroll state therefore stay without a recreation flicker, and the switch to dark or light is immediate. The window background is not visible behind content, because `DenzScaffold` draws the surface.
- On every start, `ThemeApplier` re-applies the stored value once in the background if the platform's current app night mode differs from it (for example after a device restore). This is a no-op normally.

Alternatives considered: holding the splash screen until DataStore is read was rejected, because it adds startup latency and the splash itself would still show in the device theme. AppCompat's night mode was rejected as a new dependency that is not persisted before launch. Reading the theme synchronously on the main thread was rejected by the no-main-thread-I/O rule.

### D8. Units

- `domain.units` defines `WeightUnit { KG, LB }` and `DistanceUnit { KM, MI }` with text codes `kg`, `lb`, `km`, `mi`, exact factors (1 lb = 0.45359237 kg, 1 mi = 1609.344 m, 1 km = 1000 m), and pure conversions between canonical values (kg, m, s as `Double`) and display units.
- Display goes through app-shell's `domain.format` number formatting with the field type's fraction-digit limit. Input is parsed by app-shell's strict decimal parser and then converted to the canonical unit before storing. Changing a unit never touches stored values.
- `defaultUnitsFor(countryCode)`: `US`, `LR`, `MM` → lb and mi. `GB` → kg and mi (assumed). Missing or any other country → kg and km. The country comes from the first locale of the device's locale list at creation time and is evaluated only once, inside `ensureLocalUser()`.
- Unit symbols and names are string resources. A small mapping in `designsystem` turns the `domain.units` enums into resources so every later screen shows them the same way.

Alternative considered: storing values in the user's chosen unit was rejected, because switching units would rewrite history and break PB comparisons. `BigDecimal` canonical values were rejected for storage. `Double` kg is far more precise than any gym increment, and round-trips at display precision are covered by tests.

### D9. Hilt introduction

- `DenzApplication` becomes `@HiltAndroidApp`, `MainActivity` becomes `@AndroidEntryPoint`, and every ViewModel with dependencies is `@HiltViewModel` with an `@Inject` constructor. Route composables obtain them with `hiltViewModel()`. App-shell's ViewModels without dependencies (for example the Home sample rows) move to the same pattern for consistency.
- Modules in `dk.rohden.denz.di`, all `@InstallIn(SingletonComponent::class)`:
  - `TimeModule`: `java.time.Clock` (`Clock.systemUTC()`) and `IdGenerator` (UUID v4 from `UUID.randomUUID()`, which uses `SecureRandom`).
  - `DatabaseModule`: the `DenzDatabase` singleton and its DAOs.
  - `DataStoreModule`: the `device_preferences` DataStore singleton.
  - `CoroutinesModule`: an `@ApplicationScope` `CoroutineScope` (supervisor job, default dispatcher) and an `@IoDispatcher`.
- The application scope runs writes that must finish even if the screen that started them is gone, for example the last debounced name edit when an editor closes (D10).
- Date logic in later changes reads the zone at the time of use (from app-shell's `RegionalSettings` or the system default). The injected `Clock` provides UTC instants only.

### D10. Screens

- **Shared patterns:** every screen uses `DenzScaffold`, `DenzTopAppBar` and `DenzIcons` from app-shell, and follows app-shell D4 (one `UiState` per screen, `Route` + stateless `Screen`). Writes are optimistic: the ViewModel updates its `UiState` immediately and then writes through the repository on the application scope, and the next Room or DataStore emission confirms the value. Profile and Settings cap their content width at 600 dp and centre it on windows at least 600 dp wide (assumed), through a small `designsystem` content-width helper.
- **Settings** (replaces app-shell's placeholder, inside the Profile graph): one `LazyColumn` with section headers. Sections are composed in code in a fixed order, with General first and About last. Later changes insert their sections in between and extend `SettingsViewModel`/`SettingsUiState` with their fields (assumed: one ViewModel per screen per app-shell D4). Rows:
  - *Choice rows* for weight unit, distance unit and theme: title plus a Material 3 single-choice segmented button row. When the choices do not fit the width (for example at 200% font scale), the row shows the current value and opens a radio list in a bottom sheet instead (assumed). The choice component lives in `designsystem`, because Home's welcome sheet uses it too.
  - *Link rows* for Open-source licences (navigates) and Privacy policy (disabled, with supporting text, announced as unavailable).
  - The version row shows `versionName (versionCode)` from `BuildConfig` (build config generation enabled).
- **Licences:** a list destination and a detail destination inside the Profile graph (level 3 screens, app-shell transitions). See D11.
- **Profile** (replaces app-shell's placeholder): a `LazyColumn` with the header item (avatar + name or "Add your name", tappable, with an edit icon action), the Account & sync section (a `StatusIcon` "Local only" with icon and text, and a disabled filled Sign in button with supporting text), and the Data section (placeholder text). The gear action from app-shell stays in the top bar.
- **Name editor:** a modal bottom sheet with a text field (label, inline error, character counter at the 40-character limit). Text is kept in saveable state, so it survives rotation and process death. Valid input is written after a short debounce (assumed 300 ms) and flushed immediately when the sheet closes, on the application scope. Invalid input shows the error and is never written. Back, the keyboard's done action and an outside tap close the sheet. There is no Save button.
- **Welcome card (Home):** `HomeViewModel` combines the local user, the user preferences and the device preferences. The card is shown when the card is not handled and the user has no name. It stays hidden until both stores have emitted once, so it never flashes up and away. It is a card in Home's card region with Set and Later buttons, animated in with app-shell's small-component motion. In this change it is the first item above the Home placeholder content; the exact order on the redesigned Home is owned by `home-current`, which must keep hosting the card with this behaviour (dependency noted for that change). Later marks the card handled in DataStore. Set opens the welcome sheet (name field + weight and distance choice rows, same components and write paths as Profile and Settings). Closing the sheet marks the card handled.

### D11. Licences

- `res/raw/third_party_licences.json` (an index of component name, version-free artifact or asset identifier, licence id) plus one raw text file per distinct licence text (for example Apache-2.0, SIL OFL 1.1, MIT). It covers all runtime libraries of the release build, Material Symbols and the bundled fonts.
- `LicencesRepository` reads and parses the index with kotlinx.serialization on the IO dispatcher once and keeps it in memory. The detail screen reads one licence text the same way.
- Completeness check (in `quickCheck`): a Gradle task writes the resolved runtime dependency coordinates of the release variant to a build file, and a unit test fails when any of them has no entry in the index (Google/AndroidX groups may be covered by one grouped entry each, assumed). Adding a dependency without its licence entry therefore fails the build.

Alternative considered: generating the screen from Play services' licence plugin or AboutLibraries. Both need owner approval and add build or runtime weight. A hand-maintained index with a check is small and deterministic.

### D12. Conventions later changes inherit

- Synced tables follow D3, live in `DenzDatabase` (D4) and add a migration with tests.
- New settings are placed by the D5 rule. User preferences become new columns on `user_preferences` with `_changed_at` (epoch for existing rows, D4). Device preferences become new DataStore keys with defaults.
- Times come only from the injected `Clock` and random ids only from `IdGenerator` (Konsist, D13). Deterministic ids for default content or derived-key rows come from one name-based id source that the owning change introduces and documents (D3 exception).
- Measured values are stored in canonical units and converted by `domain.units` (D8).

### D13. Konsist and build checks added

| Rule | Purpose |
|---|---|
| Allowed packages extended with `di` and `data..` (`data.db`, `data.sync`, `data.user`, `data.device`) | package layout |
| `<feature>.ui` may import shared `data..` repositories and models, but never `*Dao`, `*Entity` or Room types | no Room in UI |
| `data..` imports no `..ui` package and no Compose | layer direction |
| No `Instant.now()`, `System.currentTimeMillis()`, `Clock.system*()`, no-argument `LocalDate.now()`/`ZonedDateTime.now()` or `UUID.randomUUID()` outside `di` | single replaceable clock and id source |
| Every `@Query` that names a synced table contains `deleted_at IS NULL`, or its method name ends in `IncludingDeleted` | tombstones never shown |
| Classes named `*ViewModel` with constructor parameters are annotated `@HiltViewModel`. Hilt modules live only in `di` | DI convention |
| `*Entity` classes in `data..` declare every column name with `@ColumnInfo` | explicit, stable column names |

Plus the D3 schema convention test and the D11 licence completeness check, both in `quickCheck`.

### D14. Test harness for this change

| Area (spec requirement) | Test type | Runs in |
|---|---|---|
| Stamps, revisions, no-op detection, delete/restore, display name rules, avatar initial, unit conversion and region defaults, settings fallback mapping | Pure JUnit unit tests with a fake clock (fixed and stepped, including a backwards jump) and a sequential fake `IdGenerator` | quickCheck |
| Schema convention (D3) on the exported schema | JVM unit test reading the schema JSON | quickCheck |
| DAOs and repositories: single local user under concurrent `ensureLocalUser` calls, tombstone filtering, dirty tracking across restarts, transactions | Robolectric with in-memory Room (and a file-backed database for the restart case), Turbine for `Flow`s | quickCheck |
| Device preferences: defaults, unknown values, I/O failure fallback | Robolectric with a temporary DataStore file | quickCheck |
| ViewModels: optimistic state, welcome card visibility, debounced name writes and flush on close | JUnit + coroutines-test + Turbine with fake repositories (no Hilt) | quickCheck |
| Screens: Profile, Settings, licences, welcome card and sheets, 200% font, tablet width, TalkBack semantics, disabled Sign in and Privacy entries | Compose UI tests on Robolectric + Roborazzi matrix (light/dark, phone/tablet, 200%) with ATF checks | quickCheck |
| Hilt graph and replacement of `TimeModule`/`DatabaseModule` | `@HiltAndroidTest` on Robolectric with `@TestInstallIn` fakes | quickCheck |
| Theme from the first frame (`setApplicationNightMode` mapping, splash and first frame in the chosen theme), migration baseline for version 1 | Instrumented tests on the emulator | `connectedCheck`, CI `android-device` |
| Journey: first launch offline creates the user, welcome card Later, set name in Profile, change units and theme, open licences, relaunch with Dark on a light device | Maestro smoke flow extended, StrictMode clean | CI `android-device` |
| Startup with Hilt and the initializer | Existing startup macrobenchmark and baseline profile journey extended with Profile, Settings and licences | nightly CI, reference device |

## Performance

- **Main-thread impact**:
  - Startup adds Hilt's generated component creation (no reflection) and one coroutine launch for `LocalUserInitializer`. No database or DataStore access happens on the main thread, and the first frame does not wait for either.
  - The theme is applied by the platform before app code runs (D7), so there is no theme read on the startup path.
  - Room opens the database lazily on its background executor at the first query. The initializer's single transaction is a few small inserts once per install, and a single indexed lookup on later starts.
  - Screens collect `Flow`s. Before the first emission they render default state (no-name, region-default units, theme from configuration), so nothing blocks.
  - Settings changes update `UiState` optimistically in the same frame. Storage confirms within milliseconds in the background.
  - Licences are parsed once on the IO dispatcher and cached. The list is lazy.
- **Expected latency**:
  - Cold start stays within app-shell's targets (at most 500 ms median on the S26 Ultra, at most 800 ms on the CI profile). The added cost is expected below 20 ms (assumed).
  - Setting change to visible: the next frame. To stored: under 50 ms typical (assumed).
  - First Room emission on a warm database: under 20 ms (assumed). Licences list first display: under 100 ms (assumed).
- **How measured**:
  - Nightly startup and frame-timing macrobenchmarks against the committed baseline with the 10% regression alert (app-shell D20/D23). The baseline profile journey covers Profile, Settings and licences.
  - The Maestro smoke flow runs with StrictMode crashing on any app main-thread disk access (app-shell D21), now including Room and DataStore paths.
  - Konsist bans on blocking calls in UI packages, and the Compose stability check covering the new `UiState` classes.

## Security

- **Secretless**: confirmed. No accounts, tokens, keys, network calls or new CI secrets. No secret or key exception is requested.
- **Assets**: the display name (personal data, may be a real name), unit preferences, theme and the welcome card state. Later changes add health and training data to the same database, so the storage decisions here carry forward.
- **Data at rest**: the Room database and the DataStore file live in the app's private internal storage, protected by Android's sandbox and file-based encryption. No external storage. Auto-backup stays disabled with data-extraction rules excluding everything (app-shell D11), so the display name and later health data never reach third-party backups. Application-level database encryption is not used now (it needs a third-party library and approval). Revisit with the security tooling PR and `body-metrics` (Open Questions).
- **Data in transit**: none. The app still declares no `INTERNET` permission.
- **Trust boundaries**: (1) user input in the name field, (2) data read back from disk (database and DataStore), which may come from an older or newer app version or be corrupted, (3) the bundled licences assets (build-time trusted), (4) the platform `UiModeManager`.
- **Untrusted inputs**: the display name is validated (length in code points, control characters and line breaks refused) and only written through Room's parameterised queries, so no SQL injection is possible. Values read from disk use stable codes with default fallbacks (D3, D5). Malformed licences JSON fails the build's completeness test rather than at runtime.
- **Authn/authz**: not applicable until `sign-in`. The local user id is a random UUID, so it reveals nothing about the device or person.
- **Logging and privacy**: the display name and preference values are never logged. Release builds keep no debug logging. Ids are never shown in the UI.
- **Attack surface**: no new exported components, permissions or content providers. Hilt adds no runtime reflection surface. The separate security-methodology tooling PR (step 0) applies unchanged.

## Cost

No cost impact. No Azure resource or paid service is added, and no network use exists. CI uses the existing free GitHub-hosted runners for the public repository. Cheaper alternatives are not applicable.

## Risks / Trade-offs

- [Device clocks differ between phone and tablet, so per-field last-write-wins may prefer the edit with the faster clock] → Accepted by the owner's merge model. Device-local monotonic stamps prevent same-device reordering. `sync` may add a server-side guard (for example capping client times at server receive time). Recorded for that change.
- [Two devices each create a local user with default units before sign-in, and the defaults' change times look like real choices] → The `sign-in` flow decides which data survives (cloud data versus local data prompt), so two independent local users are not merged. Recorded as an Open Question for `sign-in`.
- [`setApplicationNightMode` behaviour for "follow system" differs by Android version or OEM (Samsung One UI)] → Instrumented test on API 31 and the newest image, plus a manual check on the S26 Ultra and Tab S9 in the PR. Fallback: map System to clearing the per-app mode, and if that also fails, keep the splash until the DataStore value is read (adds a few milliseconds), recorded in the PR.
- [Handling `uiMode` changes in the activity means resources that are only read at inflation do not update] → The app is Compose-only and reads colours from `DenzTheme`. A test switches the theme and checks the screen and system bar style.
- [The schema convention test blocks a legitimately non-synced table in a later change] → An explicit allowlist in the test, which needs a design justification in that change.
- [Konsist checks query strings textually and may be fooled by unusual SQL formatting] → The convention requires single-line `deleted_at IS NULL` filters. The DAO tests also cover tombstone filtering behaviourally.
- [One `SettingsViewModel` grows as later changes add sections] → Accepted for now (one ViewModel per screen, app-shell D4). If it becomes unwieldy, a later change may split sections into child composables with their own state holders through `/opsx-update`.
- [The welcome card appears a few milliseconds after Home's first frame on first launch and shifts content] → It animates in with the shared small motion and only appears for new users. Hiding it until both stores emit prevents a flash.
- [Hand-maintained licence index drifts from the actual dependencies] → The completeness check fails `quickCheck` when a runtime dependency lacks an entry.
- [`Double` canonical values accumulate rounding errors in later sums, for example volume totals] → Display rounding hides them. Later changes that need exact sums can use exact decimals in their calculations, without changing storage.
- Trade-off: per-field `_changed_at` columns double the column count of synced tables. Accepted for typed, schema-checked, simple merges.

## Migration Plan

- Database version 1 is created fresh. Installs from `app-shell` have no stored data, so nothing is migrated. From this change on, the committed version 1 schema is the baseline, and every later schema change needs a tested migration (D4).
- Rollout: the implementing PR runs the existing required checks (`android-quick`, `android-assemble`, `android-device`). No new required checks are added. The schema test, Konsist rules and licence check run inside `quickCheck`.
- Rollback: revert the PR. A device that ran this change keeps a version 1 database that an older build ignores, and reinstalling or clearing app data removes it. No cloud state is involved.

## Open Questions

- KSP: Room and Hilt need the KSP Gradle plugin (Google). This design treats it as part of the approved Room/Hilt toolchain. The owner confirms in PR review.
- Default units for the United Kingdom (kg and mi) and other mixed-unit regions are assumed. The owner may change the table in `defaultUnitsFor` without changing the approach.
- Display name limit of 40 characters and the placeholder wordings ("Add your name", "Local only", "Sign-in arrives in a later version", "Available in a later version", "Export and backup options will appear here") are assumed. They can change without changing the approach.
- For `sync`: how an un-delete (undo after a tombstone was uploaded) merges with delete-wins, and when tombstones are purged.
- For `sign-in`: whether a local user that only has automatic defaults (no name, no changed settings) counts as "local data" in the cloud-versus-local prompt (to be answered by `sign-in`).
- Database encryption at rest: revisit with the security tooling PR and before `body-metrics` stores health data.

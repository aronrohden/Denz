# Design

## Context

`app-shell` delivers the Android project, navigation (Home, Plan, Profile; Settings inside the Profile graph), the Denz theme, shared components (`DenzScaffold`, `PinnedActionBar`, `DenzTopAppBar`, `StatusPill`, `DetailPopup`, undo snackbar handling), the `DenzIcons` registry, regional formatting in `domain.format` with `RegionalSettings`, the Konsist rules (app-shell D18), `quickCheck` (app-shell D19), StrictMode, Maestro smoke flow and benchmarks. This design reuses all of them and does not redefine them. See proposal.md (Why) for motivation and `specs/local-user`, `specs/app-settings` and `specs/profile` for the required behaviour. Constraints that shape this design:

- **Nothing is stored yet.** No Room, DataStore, DI or clock abstraction exists (app-shell non-goals). This change adds the first database, so its schema and conventions become the baseline that all later changes migrate from.
- **Sync is designed but not built.** The brief fixes the later sync model: the server merges per field (last write wins) with ETag optimistic concurrency on Table Storage, delete wins over a concurrent edit, tombstones sync, ids are generated on the client, and only facts sync (never derived data). The local storage convention must make that possible without migrating every table when `sync` arrives.
- **Startup and theme.** app-shell D11 shows the platform splash with no keep-on-screen condition and app-shell D5 picks the scheme from `isSystemInDarkTheme()`. A stored theme override must therefore be known to the platform before the first frame, or a wrong-theme frame appears.
- **Owner approvals.** Room and DataStore are AndroidX Jetpack libraries; Hilt is Google's Dagger/Hilt dependency-injection stack. The Room/Hilt stack and KSP build tooling are approved. Any other dependency needs owner approval.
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
| Room runtime + ktx + compiler through KSP, Room Gradle plugin (schema location) | app / build | single source of truth for user data, reactive `Flow` reads, exported schemas for migrations | Platform (Jetpack, binding stack) |
| `room-testing` | androidTest / test | `MigrationTestHelper`, schema checks | Platform |
| DataStore Preferences | app | device preferences (theme, welcome card handled) | Platform (Jetpack) |
| Hilt (`hilt-android`, compiler through KSP, `hilt-android-testing`) and the Hilt Gradle plugin | app / test / build | dependency injection, test replacement of clock, database and DataStore | Platform (binding stack) |
| AndroidX Hilt lifecycle ViewModel Compose integration (`hilt-lifecycle-viewmodel-compose`, `hiltViewModel()`) | app | obtaining injected ViewModels inside Compose destinations without adding a transitive Navigation dependency | Platform (Jetpack) |
| KSP Gradle plugin (`com.google.devtools.ksp`) | build | annotation processing required by Room and Hilt (kapt is in maintenance mode) | Approved by the owner as part of the Room/Hilt toolchain |
| `org.jetbrains.kotlin:kotlin-metadata-jvm:2.5.0` | Hilt KSP processor classpaths | allows the pinned Hilt processor to read Kotlin 2.5.0 metadata; without it, Hilt reports support only through metadata 2.4.0 and fails | Owner-approved 2026-12-18 |
| `androidx.test:orchestrator:1.6.1` | androidTest / `androidTestUtil` | runs each theme-startup test in a separate instrumentation invocation so persisted preference recovery is exercised after process recreation | Owner-approved 2026-12-20 |
| `java.time`, `java.util.UUID`, `android.app.UiModeManager` | app | clock, ids, persisted per-app night mode | Platform (JDK / Android) |
| kotlinx.serialization (already in app-shell) | app | parsing the bundled licences index (D11) | Approved (brief) |

The metadata compatibility and Orchestrator dependencies above have explicit owner approval. Orchestrator is test-only and is not packaged in the app runtime; no other new runtime dependency is included. Deliberately not added:
- Proto DataStore with protobuf: needs the protobuf toolchain, which is not approved, and Preferences DataStore covers a handful of keys.
- `play-services-oss-licenses` or AboutLibraries for the licences screen: one is a Play services plugin and the other a third-party library, both needing approval. A bundled licences index with a completeness check (D11) is enough.
- SQLCipher or other database encryption: third-party, needs approval, and the threat model does not need it now (Security).
- AppCompat (for `AppCompatDelegate.setDefaultNightMode`): unnecessary with minSdk 31, where `UiModeManager.setApplicationNightMode` exists (D7).
- `kotlinx-datetime`: `java.time` is available on minSdk 31 and covers instants, zones and clocks.
- A general host-driven adb startup and frame-capture harness is rejected in favour of Android Test Orchestrator, which already isolates process-start tests. A narrow host controller is still used around the device-restart check because the instrumentation process cannot survive an OS reboot; it only sequences the existing instrumented seed and verification runs and does not implement UI assertions.

**Pinned versions and supply chain (reviewed 2026-12-18):** use Room 2.8.5 (including its Gradle plugin), Preferences DataStore 1.3.0, Dagger Hilt 2.61, AndroidX Hilt 1.4.0, and KSP 2.3.15 with the existing Kotlin 2.5.0. These are stable releases from Google-maintained AndroidX, Dagger and KSP projects; the AndroidX Hilt ViewModel Compose API is in `hilt-lifecycle-viewmodel-compose`. Pin library and plugin versions in the version catalog. Strict Gradle lockfiles cover the resolved app and benchmark dependency graphs, not Gradle plugin artifacts. The dependency graph does not exist yet, so no clean-advisory claim is made at planning time: Trivy and GitHub Dependency Review must scan the resolved lockfiles, with no new HIGH/CRITICAL advisory left open before merge. Release references: [Room](https://developer.android.com/jetpack/androidx/releases/room#2.8.5), [DataStore](https://developer.android.com/jetpack/androidx/releases/datastore#1.3.0), [AndroidX Hilt](https://developer.android.com/jetpack/androidx/releases/hilt#1.4.0), [Dagger](https://github.com/google/dagger/releases/tag/dagger-2.61), and [KSP](https://github.com/google/ksp/releases/tag/2.3.15).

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
dk.rohden.denz.profile.ui          ProfileScreen, ProfileViewModel
dk.rohden.denz.designsystem        (exists) + choice component, content-width helper, name editor sheet
dk.rohden.denz.settings.ui         SettingsScreen, SettingsViewModel, licences list and detail
dk.rohden.denz.settings.data       LicencesRepository (bundled licences index)
```

- The local user and preferences are read by three features (Home, Profile, Settings) and later by almost every feature. They therefore live in a shared `dk.rohden.denz.data` package rather than in one feature's `data` package, mirroring the "domain only when shared by 2+ features" rule for shared data.
- `domain.units` is pure Kotlin. It is shared by Settings, Home's welcome sheet and every later change that shows a weight or distance.
- The name editor sheet lives in `designsystem` alongside the choice component (D10), because Profile and Home's welcome sheet both use it, and the Konsist rules (app-shell D18) allow experimental Material 3 opt-ins such as `ModalBottomSheet` only in `designsystem`.
- Konsist rules from app-shell D18 are extended (D13): `data..` and `di` become allowed packages, feature `ui` may use shared `data..` repositories but never DAOs or entities, and `data..` never imports `ui`.

### D3. The sync-ready entity convention

Every table that holds user-owned facts ("synced table") follows these rules. Later changes state "follows the sync-ready entity convention" and add only their own fields.

**Columns (Room, SQLite types):**

| Column | Type | Rule |
|---|---|---|
| `id` | `TEXT NOT NULL PRIMARY KEY` | random UUID v4, lowercase canonical 36-character form, generated on the device by the injected `IdGenerator` at creation. Never changes, never reused. Exception: default content and derived-key rows (identity follows from a key, for example one row per gym and equipment) may use deterministic name-based UUIDs in the same column format, computed in one place and documented by the owning change |
| `created_at` | `INTEGER NOT NULL` | UTC epoch milliseconds from the injected `Clock` at creation. Never changes |
| `updated_at` | `INTEGER NOT NULL` | the latest effective row-mutation time. It advances monotonically on every effective write and can advance independently of field timestamps when a tombstone is restored |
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
- *Field change:* compare the new value with the stored one. Equal means no-op: nothing is written, no timestamp or revision changes. Otherwise set the value, set `<field>_changed_at = stamp(previous, now)`, set `updated_at = max(stamp(previous updated_at, now), <field>_changed_at)`, and increment `local_revision`.
- *Monotonic stamp:* `stamp(previous, now) = max(now, previous + 1 ms)`. A field's change time on one device therefore always moves forward, even when the device clock moves backwards. Cross-device clock skew is left to the server's merge (Risks).
- *Create:* new id, `created_at = updated_at = every <field>_changed_at = now`, `deleted_at = NULL`, `local_revision = 1`, `synced_revision = 0`. Exception: seeded default content may set every `<field>_changed_at = 0` (epoch) so any real edit wins a later merge; the owning change documents it.
- *Delete:* set `deleted_at = stamp(updated_at, now)`, set `updated_at` to that same instant, and increment `local_revision`. Field values stay, so undo can restore them and `sync` can upload just the tombstone. Deleting a parent tombstones its children in the same transaction (assumed rule for later changes).
- *Restore (undo within the undo window):* set `deleted_at = NULL`, set `updated_at = stamp(previous updated_at, now)`, and increment `local_revision`. Preserve field values and their `_changed_at` timestamps. Restoration advances the row-level timestamp without pretending that any field changed. How an un-delete merges with a server tombstone is defined by `sync` (Open Questions).
- Read-modify-write always runs inside a Room transaction, so concurrent writes in the process never lose an update.

**Read rules:**
- Every DAO query used for display, counting or choices filters `deleted_at IS NULL`. Queries that must see tombstones (only `sync` and the convention tests) end their method name in `IncludingDeleted`. A Konsist rule checks every `@Query` on a synced table for one or the other (D13).
- Reads are `Flow`s from Room, so screens update reactively and never block.

**Change tracking:** a row is *dirty* (changed since its last upload) when `local_revision > synced_revision`. Creation, every effective field change, deletion and restoration increment `local_revision`; no-op writes do not. A restoration therefore remains pending for upload even when the deletion was previously acknowledged. `sync` uploads dirty rows and, on acknowledgement, sets `synced_revision` to the revision it uploaded. A row changed again during upload stays dirty because its revision moved on. No separate dirty flag or change log is needed, and nothing is lost if the process dies mid-upload.

**Sync mapping (for `sync`, informative):** one row maps to one Table Storage entity. Each field travels with its `_changed_at`, `deleted_at` travels as its own field, and the server merges field by field by the later change time, with delete winning over a concurrent edit. `updated_at` is a row-level timestamp, not a per-field merge timestamp; the sync design may derive a server-side updated time separately. How restoration interacts with a server tombstone is defined by `sync` (Open Questions).

**Machine checks:** a JVM schema test reads the latest exported Room schema JSON (D4) and asserts, for every table not on an explicit allowlist of non-synced tables (empty today), the meta columns with exact types and nullability, the `id` primary key, and a `NOT NULL INTEGER <field>_changed_at` partner for every field-value column. Field-value columns exclude the metadata columns and columns whose names already end in `_changed_at`; timestamp columns are partners, not values requiring another timestamp. A later change that adds a table or field-value column without the convention fails `quickCheck`.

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
- Display-name validation is a pure function in `data.user`, shared by Home's welcome sheet and Profile's editor. It returns typed results; the UI maps rejection results to string resources following app-shell D14. The exact validation rules are in `specs/local-user/spec.md`.
- Avatar initials are derived in the ViewModel, with `DenzIcons` supplying the visual fallback. The exact avatar behavior is in `specs/profile/spec.md`.

### D7. Theme application without a wrong-theme frame

- The theme setting's source of truth is the `theme` key in DataStore (device preference).
- `ThemeApplier` (in `data.device`) reconciles the persisted theme at startup and applies requested modes with `UiModeManager.setApplicationNightMode` (API 31+, our minSdk): Light → `MODE_NIGHT_NO`, Dark → `MODE_NIGHT_YES`, System → `MODE_NIGHT_AUTO`. The owner approved Android's documented AUTO semantics for System: automatic switching based on location and sensors, not a promise to mirror the device's explicit theme toggle. A throwaway API 37 emulator spike on 2026-12-18 observed AUTO changing with system light/dark changes, but the implementation and tests follow the documented AUTO contract.
- The platform persists this per-app night mode and applies it to the app's configuration before any app code runs. In the API 37 spike, cold-start captures showed the night-qualified splash background matching selected Light or Dark while the emulator system mode was opposite; the first activity configuration also matched. This is evidence for those Light/Dark cases on API 37 only, not proof across supported targets. `DenzTheme` keeps using `isSystemInDarkTheme()` (app-shell D5), which reflects the app's effective night mode, and the system bar style follows the same decision.
- `MainActivity` declares that it handles `uiMode` configuration changes itself (assumed), so a theme switch recomposes with the new configuration instead of recreating the activity. Navigation and scroll state therefore stay without a recreation flicker, and the switch to dark or light is immediate. The window background is not visible behind content, because `DenzScaffold` draws the surface.
- DataStore is the source of truth for the selected theme; `UiModeManager` persists the effective mode separately so Android can select the splash theme before app code starts. Theme selections enter one app-scoped FIFO path in interaction order. A selection is queued synchronously when the Settings selection event submits it; enqueue order defines interaction order. The queue applies the requested platform mode and waits until the app configuration reflects it, then persists the selection with DataStore's atomic update before processing the next selection. Do not launch independent write coroutines or rely on mutex acquisition order to preserve selection order. The DataStore flow is used for startup reconciliation, not as a second interactive apply path. The UI updates immediately; an update is complete only after its preference is durable and its effective app configuration matches the selected mode (for System, the current device mode). Once the queue drains, the last accepted selection is both stored and effective.
- If platform application or persistence fails, the last completed DataStore preference remains authoritative, and the displayed selection is reverted when it still corresponds to the failed request. The queue attempts to restore the last completed platform mode. If that rollback application also fails, the queue marks the effective platform mode as unreconciled and gates later selections. Before a later selection is applied or persisted, the queue must successfully reapply the last completed theme and verify that the app configuration matches it. If reconciliation fails, that selection is rejected without being persisted, and the gate remains in place for a later selection to retry. Startup reconciliation reads the durable selection and applies it before Home, providing recovery after process recreation. Failed selections are never written and then undone with a second DataStore write.
- At cold start, the initial DataStore value is read off the main thread and applied through `ThemeApplier`. The platform SplashScreen exit-animation callback retains the system splash view until the selected mode has been applied and the app configuration reflects it; Home is not revealed in the previous mode. On a normal start, the already-persisted platform mode matches and the splash is removed after this stable-mode check. If the process dies after the platform mode changes but before the DataStore write completes, the previous durable selection remains authoritative; startup reconciles the platform to it before revealing Home. A saved selection that is mismatched with the platform is also reconciled before Home, including interrupted or legacy states.

Alternatives considered: AndroidX AppCompat night mode was rejected as an unnecessary dependency that does not provide the required pre-launch platform mode. A synchronous DataStore read was rejected by the no-main-thread-I/O rule. The platform SplashScreen exit callback is used instead of adding a compatibility library: it can retain the splash view while a small local preference is read and the app mode is reconciled, with the callback itself remaining fast. Persisting before platform application was rejected because a platform failure would require a second DataStore write to restore the last completed choice. A mutex around independently launched theme writes was rejected because lock acquisition does not establish user-selection order. Coalescing pending selections was rejected because it can skip an accepted choice; the single FIFO path preserves the order of accepted updates.

### D8. Units

- `domain.units` defines `WeightUnit { KG, LB }` and `DistanceUnit { KM, MI }` with text codes `kg`, `lb`, `km`, `mi`, exact factors (1 lb = 0.45359237 kg, 1 mi = 1609.344 m, 1 km = 1000 m), and pure conversions between canonical values (kg, m, s as `Double`) and display units.
- Display goes through app-shell's `domain.format` number formatting with the field type's fraction-digit limit. Input is parsed by app-shell's strict decimal parser and then converted to the canonical unit before storing. Changing a unit never touches stored values.
- `defaultUnitsFor(countryCode)`: `US`, `LR`, `MM` → lb and mi. `GB` → kg and mi. Missing or any other country → kg and km. The country comes from the first locale of the device's locale list at creation time and is evaluated only once, inside `ensureLocalUser()`.
- Unit symbols and names are string resources. A small mapping in `designsystem` turns the `domain.units` enums into resources so every later screen shows them the same way.

Alternative considered: storing values in the user's chosen unit was rejected, because switching units would rewrite history and break PB comparisons. `BigDecimal` canonical values were rejected for storage. `Double` kg is far more precise than any gym increment, and round-trips at display precision are covered by tests.

### D9. Hilt introduction

- `DenzApplication` becomes `@HiltAndroidApp`, `MainActivity` becomes `@AndroidEntryPoint`, and every ViewModel with dependencies is `@HiltViewModel` with an `@Inject` constructor. Route composables obtain them with `hiltViewModel()`. App-shell's ViewModels without dependencies (for example the Home sample rows) move to the same pattern for consistency.
- Modules in `dk.rohden.denz.di`, all `@InstallIn(SingletonComponent::class)`:
  - `TimeModule`: `java.time.Clock` (`Clock.systemUTC()`) and `IdGenerator` (UUID v4 from `UUID.randomUUID()`, which uses `SecureRandom`).
  - `DatabaseModule`: the `DenzDatabase` singleton and its DAOs.
  - `DataStoreModule`: the `device_preferences` DataStore singleton.
  - `CoroutinesModule`: an `@ApplicationScope` `CoroutineScope` (supervisor job, default dispatcher) and an `@IoDispatcher`.
- The application scope runs writes that must finish even if the screen that started them is gone, including accepted name edits while the editor is open (D10).
- Date logic in later changes reads the zone at the time of use (from app-shell's `RegionalSettings` or the system default). The injected `Clock` provides UTC instants only.

### D10. Screens

- **Shared patterns:** every screen uses `DenzScaffold`, `DenzTopAppBar` and `DenzIcons` from app-shell, and follows app-shell D4 (one `UiState` per screen, `Route` + stateless `Screen`). Writes are optimistic: the ViewModel updates its `UiState` immediately and then writes through the repository on the application scope, and the next Room or DataStore emission confirms the value. Profile and Settings cap their content width at 600 dp and centre it on windows at least 600 dp wide (assumed), through a small `designsystem` content-width helper.
- **Settings** (replaces app-shell's placeholder, inside the Profile graph): one `LazyColumn` with section headers. Each section header is emitted by its own section-level item, independently of any setting row. Sections are composed in code in a fixed order, with General first and About last. Later changes insert their sections in between and extend `SettingsViewModel`/`SettingsUiState` with their fields (assumed: one ViewModel per screen per app-shell D4). Rows:
  - *Choice rows* for weight unit, distance unit and theme: title plus a Material 3 single-choice segmented button row. Settings keeps its compact fallback when the choices do not fit: show the current value with a Change action that opens a radio list in a bottom sheet.
  - Each choice row exposes one accessible setting control whose semantics convey the setting name, current selected value and that the value can be changed. The radio choices expose their selected state. Compose accessibility tests verify these announcements, including the theme setting.
  - *Link rows* for Open-source licences (navigates) and Privacy policy (disabled, with supporting text, announced as unavailable).
  - The version row shows `versionName (versionCode)` from `BuildConfig` (build config generation enabled).
- **Licences:** a list destination and a detail destination inside the Profile graph (level 3 screens, app-shell transitions). See D11.
- **Profile** (replaces app-shell's placeholder): a `LazyColumn` composed from the profile sections defined in `specs/profile/spec.md`. The gear action from app-shell stays in the top bar. Save and restore the list position across destination switches, configuration changes and process recreation using the existing navigation/state-restoration pattern.
- **Name editor:** a shared modal bottom sheet in `designsystem`, backed by saveable text state. Profile opens it from the header, and Home's welcome sheet uses it as its name field. Both validate with `data.user` and write through the same path. Accepted edits are written immediately on the application scope, so closing needs no separate flush. Input and dismissal behavior is specified in `specs/profile/spec.md` and `specs/local-user/spec.md`.
- **Welcome card (Home):** `HomeViewModel` combines the local user, user preferences and device preferences; visibility is derived only after all stores have emitted, preventing transient state. Handled state is stored in DataStore. The welcome sheet reuses the shared name editor and the existing autosave paths. Display and action behavior is specified in `specs/local-user/spec.md` and `specs/app-settings/spec.md`. Its position in the redesigned Home is owned by `home-current`, which must preserve the specified behavior (dependency noted for that change).
- **Shared unit selectors:** Settings and Home use the same `designsystem` segmented control and unit labels (D8). The host selects the compact layout. Home is already in a modal sheet, so it keeps the choices inline and avoids a nested picker. Assess each pair against its available width at the current text size. If the pair does not fit, stack its two options vertically in the scrollable welcome sheet. Both layouts expose the setting, unit and selected state for each option and use the same selection callback. Sharing the segmented control keeps the two screens consistent while allowing Settings to retain its radio sheet.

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
| No Android `Log`, console output (`System.out`, `System.err`, `println`) or configured logging calls in `data..` or Home/Profile/Settings UI packages | local names and preferences cannot be emitted by feature code |

Plus the D3 schema convention test and the D11 licence completeness check, both in `quickCheck`.

### D14. Test harness for this change

| Area (spec requirement) | Test type | Runs in |
|---|---|---|
| Stamps, revisions, no-op detection, delete/restore, display name rules, avatar initial, unit conversion and country-to-default mapping, settings fallback mapping, and UTC instants remaining unchanged across a timezone change | Pure JUnit unit tests with controllable time and id inputs | quickCheck |
| Schema convention (D3) on the exported schema | JVM unit test reading the schema JSON | quickCheck |
| DAOs and repositories: single local user under concurrent `ensureLocalUser` calls, tombstone filtering, dirty tracking, transactions, region defaults applied only at creation, timezone changes preserving stored UTC instants, and local-user/unit-value persistence across process and device restarts and app updates | Robolectric with in-memory Room and a file-backed database closed and reopened for persistence cases; create a user in one region, change locale, re-run initialization and assert saved units are unchanged; this repository test proves post-creation region changes do not replace persisted defaults; change the device timezone around database reopen and assert the stored UTC instant is unchanged; Turbine for `Flow`s | quickCheck |
| Device preferences: defaults, unknown values, I/O failure fallback, and theme/welcome-state persistence across process and device restarts and app updates | Robolectric with a temporary DataStore file closed and reopened | quickCheck |
| Theme FIFO production path: synchronous enqueue order, each platform application and durable write completing before the next selection, restoration after persistence/application failures, and gating later selections when rollback also fails | JVM tests exercise the production queue with controlled persistence and platform outcomes; they assert later selections are neither applied nor persisted while reconciliation fails, and that the queue resumes after a later successful reconciliation | quickCheck |
| Screens: Profile, Settings, licences, welcome card and sheets, 200% font, tablet width, TalkBack semantics, disabled Sign in and Privacy entries; automated tablet Settings assertions verify the visible navigation rail, one content column beside it, and rows contained within the content width; automated Light-override tests verify Light remains active after a system-mode change | Compose UI tests on Robolectric + Roborazzi matrix (light/dark, phone/tablet, 200%) with ATF checks | quickCheck |
| Welcome sheet unit selectors: segmented and stacked layouts, independent selection and offline autosave | Compose UI tests at normal and narrow widths and 200% font scale check layout, reachability, selected-state semantics and direct taps without a Change action or second sheet. Re-read both stored units while the sheet is open. Retain coverage of the Settings compact fallback. | quickCheck |
| Profile scroll position across destination changes, configuration changes and process recreation | Compose UI tests on Robolectric with saved-state restoration, asserting the same visible section and list position | quickCheck |
| Hilt graph and dependency replacement for time and database access | Robolectric Hilt integration tests | quickCheck |
| No logging calls in local-user data and Home/Profile/Settings UI packages | Konsist rule with a deliberately violating source sample | quickCheck |
| Release manifest and backup boundary (no unintended permissions or exported components; app data excluded from backup) | `verifyReleaseManifest` assertions plus a test of the data-extraction rules | quickCheck |
| Theme mapping, Light override after a device-mode change, System following test-driven system-wide day/night changes while the app preference and app mode remain System/AUTO, and System startup replacing a stale app-specific override before Home | Instrumented tests keep System selected, drive the device-wide effective night configuration from day to night and back without changing the app preference, and cold-start with a stale app-specific mode to assert the first Home frame follows the device mode | API 31 emulator local run; API 37 `connectedCheck` in CI `android-device` |
| Completed-update Light/Dark cold starts and interrupted-update recovery from a fresh process | Android Test Orchestrator runs paired seed and verification invocations. Seed durable DataStore and platform state without clearing package data, launch through `MAIN`/`LAUNCHER` in a fresh process, then reset the fixture after verification. Cover saved Dark with platform Light, saved Light with platform Dark, and saved System with a stale app-specific Dark mode on a day-mode device. Use the owner-approved verification fallback below. | API 31 emulator local run; API 37 `connectedCheck` in CI `android-device` |
| User settings survive a device restart, including Room units, DataStore device preferences and the effective platform theme | A host controller runs the instrumented seed, reboots the API 31 emulator, waits for it to reconnect, then runs the fresh-process launcher verifier against the durable values | API 31 local emulator; no CI workflow change |
| In-place package replacement preserves the local user's name, units, theme and welcome-card handled state | Device integration check reinstalls the same signed package over populated app data without changing product version numbers, then relaunches and asserts the values | CI `android-device` |
| Journey: first launch offline creates the user, welcome card Later, set name in Profile, change units and theme, open licences, relaunch with Dark on a light device | Maestro smoke flow extended, StrictMode clean | CI `android-device` |
| Startup with Hilt and the initializer | Existing startup macrobenchmark and baseline profile journey extended with Profile, Settings and licences | nightly CI, reference device |

**Theme startup verification (task 3.2).** Automated captures cannot reliably distinguish the platform splash from the first Home frame. For completed Light/Dark updates, check the selected background during launch. For mismatched modes, verify that Home stays hidden until it draws in the reconciled theme. The previous mode may briefly appear on the splash only. The owner's Samsung smoke tests supplement these checks. The first-frame requirements in `specs/app-settings/spec.md` remain unchanged.

## Performance

- **Main-thread impact**:
  - Startup adds Hilt's generated component creation (no reflection) and one coroutine launch for `LocalUserInitializer`. No database or DataStore access happens on the main thread.
  - The platform supplies its previously persisted night mode before app code runs (D7). The system splash remains visible while the initial DataStore value is read and any mode mismatch is reconciled off the main thread. The exit callback retains the splash view; after the effective configuration matches, readiness is signalled and the view is removed on the main thread without blocking. Home is not revealed before that point.
  - Room opens the database lazily on its background executor at the first query. The initializer's single transaction is a few small inserts once per install, and a single indexed lookup on later starts.
  - Screens collect `Flow`s. Before the first emission they render default state (no-name, region-default units, theme from configuration), so nothing blocks.
  - Settings changes update `UiState` optimistically in the same frame. Storage confirms within milliseconds in the background.
  - A failed rollback can require a later asynchronous platform reconciliation before another selection is applied or persisted. Retries run only on recovery paths and do not block the main thread.
  - Licences are parsed once on the IO dispatcher and cached. The list is lazy.
- **Expected latency**:
  - The first Home frame waits asynchronously for the initial local theme read and mode reconciliation; this may extend the visible splash on cold start. There is no assumed added-latency bound. Cold start must remain within app-shell's targets (at most 500 ms median on the S26 Ultra, at most 800 ms on the CI profile), measured with the startup macrobenchmark.
  - Setting change to visible: the next frame. To stored: under 50 ms typical (assumed).
  - First Room emission on a warm database: under 20 ms (assumed). Licences list first display: under 100 ms (assumed).
- **How measured**:
  - Nightly startup and frame-timing macrobenchmarks against the committed baseline with the 10% regression alert (app-shell D20/D23). The baseline profile journey covers Profile, Settings and licences.
  - The Maestro smoke flow runs with StrictMode crashing on any app main-thread disk access (app-shell D21), now including Room and DataStore paths.
  - Konsist bans on blocking calls in UI packages, and the Compose stability check covering the new `UiState` classes.
  - Orchestrator and the emulator-reboot controller are test-only; neither adds work to the release app's startup or runtime.

## Security

- **Secretless**: confirmed. No accounts, tokens, keys, network calls or new CI secrets. No secret or key exception is requested.
- **Assets**: the display name (personal data, may be a real name), unit preferences, theme and the welcome card state. Later changes add health and training data to the same database, so the storage decisions here carry forward.
- **Data at rest**: the Room database and the DataStore file live in the app's private internal storage, protected by Android's sandbox and file-based encryption. No external storage. Auto-backup stays disabled with data-extraction rules excluding everything (app-shell D11), so the display name and later health data never reach third-party backups. Application-level database encryption is not used now (it needs a third-party library and approval). Revisit with the security tooling PR and `body-metrics` (Open Questions).
- **Data in transit**: none. The app still declares no `INTERNET` permission.
- **Trust boundaries**: (1) user input in the name field, (2) data read back from disk (database and DataStore), which may come from an older or newer app version or be corrupted, (3) the bundled licences assets (build-time trusted), (4) the platform `UiModeManager`, (5) the system clock, and (6) the device locale used when creating the local user.
- **Untrusted inputs**: the display name is validated (length in code points, control characters and line breaks refused) and only written through Room's parameterised queries, so no SQL injection is possible. Values read from disk use stable codes with default fallbacks (D3, D5). Clock-derived stamps use the injected clock and monotonic same-device rule; clock skew between devices is deferred to `sync`'s merge policy. Region defaults use only the first locale's country code, a small allowlist, and kg/km fallback for missing or unrecognized regions; unit tests cover each recognized country and fallback. Malformed licences JSON fails the build's completeness test rather than at runtime.
- **Security checks**: `quickCheck`'s `verifyReleaseManifest` assertions verify the release manifest has no unintended permissions or exported components and keeps backup disabled; a related automated assertion checks that the data-extraction rules exclude app data. Clock rollback and timezone invariance are covered by timestamp tests; pure unit tests cover country defaults, and repository tests cover post-creation region changes (D14).
- **Authn/authz**: not applicable until `sign-in`. The local user id is a random UUID, so it reveals nothing about the device or person.
- **Logging and privacy**: local-user data and Home/Profile/Settings UI packages use no logging APIs, enforced by the D13 Konsist rule and a violating-sample test. The security review in task 7.3 checks source, logs, crash output and fixtures for personal data. Ids are never shown in the UI.
- **Attack surface**: no new exported components, permissions or content providers. Hilt adds no runtime reflection surface. The separate security-methodology tooling PR (step 0) applies unchanged.

## Cost

No cost impact. No Azure resource or paid service is added, and no network use exists. CI uses the existing free GitHub-hosted runners for the public repository. Cheaper alternatives are not applicable.

## Risks / Trade-offs

- [Device clocks differ between phone and tablet, so per-field last-write-wins may prefer the edit with the faster clock] → Accepted by the owner's merge model. Device-local monotonic stamps prevent same-device reordering. `sync` may add a server-side guard (for example capping client times at server receive time). Recorded for that change.
- [Two devices each create a local user with default units before sign-in, and the defaults' change times look like real choices] → The `sign-in` flow decides which data survives (cloud data versus local data prompt), so two independent local users are not merged. Recorded as an Open Question for `sign-in`.
- [DataStore and the platform night mode are separate writes; a cold start must reconcile them before Home can be revealed, adding local-read latency] → Keep the platform splash visible through off-main-thread read/application; the previous mode may appear on the splash only. Test a mismatched cold start to prove no stale-mode Home frame, and benchmark startup against app-shell targets on the API 31 local emulator, API 37 CI image and reference device.
- [A platform rollback can fail after a theme write failure, leaving the effective mode unconfirmed] → Keep the last completed DataStore theme authoritative and gate later selections until its platform mode is successfully reconciled. Reject selections that encounter another failed reconciliation without persisting them; retry on a later selection or fresh-process startup. A production-queue test proves failed retries do not apply or persist later selections and that work resumes after successful reconciliation.
- [Android Test Orchestrator adds test-only execution time and leaves durable fixture state between test invocations] → Keep package-data clearing disabled for paired seed/verification cases, seed each case deterministically, reset state after verification, and run the complete paired test class; dependency scanners cover the pinned test utility.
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
- Rollout: the implementing PR runs the existing required checks (`android-quick`, `android-assemble`, `android-device`). No new CI required check is added; the API 31 emulator-reboot verification is a local slice gate. The schema test, Konsist rules and licence check run inside `quickCheck`.
- Rollback: revert the PR. A device that ran this change keeps a version 1 database that an older build ignores, and reinstalling or clearing app data removes it. No cloud state is involved.

## Open Questions

- For `sync`: how an un-delete (undo after a tombstone was uploaded) merges with delete-wins, and when tombstones are purged.
- For `sign-in`: whether a local user that only has automatic defaults (no name, no changed settings) counts as "local data" in the cloud-versus-local prompt (to be answered by `sign-in`).
- Database encryption at rest: revisit with the security tooling PR and before `body-metrics` stores health data.

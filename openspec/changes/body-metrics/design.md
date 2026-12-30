# Design

## Context

This change builds on unarchived changes and reuses their decisions by name without redefining them:
- `app-shell`: `DenzScaffold`, `PinnedActionBar`, `DenzTopAppBar` with overflow, `StatusIcon`/`DetailPopup` with long-press tooltips, undo prompts modelled as UiState (D4) and shown by the shared undo snackbar (D12), `DenzIcons` (D13), `RegionalSettings`, `domain.format` number formatting and the strict decimal input parser with typed rejections (D14), string-resource discipline (D15), Konsist rules (D18), `quickCheck` (D19), StrictMode (D21), Maestro smoke flow (D22), baseline profile and benchmarks (D23).
- `local-user-settings`: Hilt modules, `Clock` and `IdGenerator` (D9), `DenzDatabase` with tested migrations (D4), the **sync-ready entity convention** (D3), the user-preference (Room `user_preferences`) versus device-preference (DataStore) split (D5), `domain.units` with `WeightUnit`/`DistanceUnit` and exact factors (D8), the Settings screen with code-composed sections (D10), and the debounced-write-then-flush editor pattern (D10).
- `sync`: `SyncRegistry` and `backend/contracts/sync-types.json` with field kinds and the registry hash (D4), unknown codes preserved (D4), default-valued fields with change time 0 (D10), undo hold for tombstones (D11), `HiltWorkerFactory` with on-demand WorkManager (D13), the two-device harness (D18), and the Security note that this change decides field-level encryption for health data.
- `portable-format`: export only through allowlist DTOs (D8) and the privacy test (D16). Body data is not in the format (D3).
- `sign-in`: `LocalDataDetector` counts every table by default (D9), so body entries count as local data with no override.

Changes that consume this one come earlier in the implementation order and leave named hooks with empty bindings that this change binds (D12):
- `workout-logging`: `BodyweightSource` + `NoBodyweight` with `observeLookup(): Flow<BodyweightLookup>` / `asOf(instant, zone): Double?`, `VolumeRules` (load from exercise-master-data's `LoadRules`, assisted clamped at 0, `bodyweightReps` + `needsBodyweight`) (D13), `WorkoutRepository.observeLatestFinishedAt()` (D15).
- `records-summary`: `SummaryBodyCardSource.observeDue(): Flow<Boolean>` + `NoBodyCard`, and the `bodyCard: @Composable () -> Unit` slot of `WorkoutSummaryScreen` (D11).
- `home-current`: the other-cards region `otherCards: List<OtherCard>` in `HomeUiState`, where this change adds `OtherCard.WeighIn` after `Welcome` (D7).
- `progress-views`: `ProgressSlots.body` (`ProgressSlot(isShown, content(onLink))`, built in the Home graph composition root, `ProgressLink.Destination(route)`) (D9), and the shared charts `DenzLineChart` / `DenzMiniChart` in `designsystem.chart`, the only package allowed to import Vico (D7, D12 there).
- `timers-notifications`: `NotificationCategory.BODY_METRICS` (channel `body_metrics`, fixed id 6), `NotificationGate.observeEnabled/permitted/channelOn`, `NotificationPoster.post(BODY_METRICS) { title, text, publicVersion, contentIntent }` / `cancel(BODY_METRICS)`, `DenzPendingIntents.content(route)` and `NotificationRouteParser` (D6, D10, D11), Konsist rules that forbid `NotificationManager(Compat)` and `PendingIntent` creation outside its packages (D16), and Settings > Notifications placed before this change's section (D12).
- `goals-achievements`: `BodyGoalSource` + `NoBodyGoalData` (`available`, `observeHistory(metricCode): Flow<List<BodyGoalPoint>>`) and the duplicated `domain.goals.BodyGoalMetric` / plausibility constants that this change replaces (D11, D4.7 there).

See proposal.md (Why) for motivation and `specs/body-metrics` for the required behaviour.

## Goals / Non-Goals

**Goals:**
- One sync-ready table that holds every body value, so per-metric history, latest values and later metrics need no schema change (D3).
- Pure, JVM-tested rules for units, validation, the bodyweight in effect and the weigh-in reminder, shared by every consumer (D2, D4, D7, D9).
- Bind every hook the earlier-applied consumers leave for body data, with no new hook shapes (D5, D7, D8, D12).
- A recorded, conservative decision on health-data protection, ready for the step-0 security review (D14, Security).

**Non-Goals:**
- No generic "metrics" framework, plug-in registry or metric definitions in data. The metric list is a Kotlin enum (D2).
- No body section, card region or summary screen of its own. Hosts own their screens (D12).
- No volume or load rule of its own: `workout-logging`'s `VolumeRules` with `LoadRules` already compute bodyweight-set load (D8).
- No notification channel, category toggle, permission flow, `NotificationManager(Compat)` use or own `PendingIntent`. `timers-notifications` owns them (D10).
- No application-level or field-level encryption, no Key Vault, no customer-managed keys (D14).
- No backend code beyond the contract entry, and no infrastructure change.

## Decisions

### D1. Dependencies and lean-architecture justification

No new dependency needs approval.

| Need | Provided by | Status |
|---|---|---|
| Storage, reactive reads | Room (local-user-settings D1) | Platform, exists |
| Daily notification check | WorkManager + `hilt-work` (sync D1) | Platform, exists |
| Trend chart and mini trend | `DenzLineChart` / `DenzMiniChart` (progress-views D7, on Vico, approved) | Exists. This change never imports Vico directly (progress-views Konsist rule) |
| Date picker, swipe to dismiss, chips, switch | Material 3 (`DatePicker`, `SwipeToDismissBox`, `FilterChip`, `Switch`) | Platform, exists |
| Notification posting, content intent | `NotificationPoster`, `NotificationGate`, `DenzPendingIntents` (timers-notifications D6/D10) | Exists |
| Snooze and last-notified markers | DataStore (local-user-settings D5) | Platform, exists |

Deliberately not added: SQLCipher or Jetpack Security crypto for body data (D14), any chart code outside `designsystem.chart`, and AlarmManager (no exact alarms, brief).

### D2. Package layout additions

```
dk.rohden.denz.domain.body   pure Kotlin: BodyMetric (enum: code, kind, canonical range), BodyUnits,
                             BodyValueRules, BodyweightTimeline, WeighInRules
dk.rohden.denz.data.body     BodyMetricEntryEntity, BodyMetricEntryDao, BodyMetricsRepository,
                             WeighInReminderRepository, WeighInReminderWorker, WeighInReminderScheduler,
                             hook bindings: TimelineBodyweightSource (BodyweightSource),
                             WeighInSummaryCardSource (SummaryBodyCardSource),
                             RepositoryBodyGoalSource (BodyGoalSource)
dk.rohden.denz.body.ui       BodyEntrySheet + BodyEntryViewModel, BodyEntrySheetHost,
                             BodyHistoryRoute/Screen/ViewModel, WeighInCard (stateless),
                             WeighInCardHost + WeighInCardViewModel, BodySection (stateless) +
                             BodySectionViewModel, BodyProgressSlot, BodyweightVolumeHint,
                             BodySettingsSection, body unit/metric resource mapping
```

- Body data is read by at least five features (volume, summary, Home, Progress, goals), so the repository lives in the shared `data.body` package (the `data.user` precedent, local-user-settings D2) and the rules in `domain.body` (the brief's "domain only when shared by 2+ features").
- Konsist (D13) keeps `domain.body` free of Android, Room and Compose, and feature `ui` packages away from `BodyMetricEntryDao` and the entity.

### D3. Data model: one row per measured value

Table `body_metric_entry`, following the sync-ready entity convention (id, `created_at`, `updated_at`, `deleted_at`, revisions, one `_changed_at` per field):

| Column | Type | Rule |
|---|---|---|
| `metric` | TEXT NOT NULL | stable code: `bodyweight`, `body_fat`, `waist`, `chest`, `hips`, `arm`, `thigh`, `neck`. Set at creation, not editable in the UI. Unknown codes are kept (forward compatibility) |
| `value` | REAL NOT NULL | canonical: kilograms for bodyweight, percent (0–100) for body fat (assumed: percent number rather than fraction, matches the display), metres for measurements |
| `measured_at` | INTEGER NOT NULL | UTC epoch ms of the measurement |
| `zone_id` | TEXT NOT NULL | IANA zone id at logging time (convention: logs store instant + zone). Display uses the phone's current zone (brief) |

- Index on `(metric, measured_at)` for history, latest and timeline queries. No foreign keys (convention).
- **measured_at composition:** today → now. A past date → that local date combined with the current local time of day, in the current zone (assumed), never after now. Editing the date keeps the entry's local time of day. This gives a stable order for several entries on one day.
- **Order:** `measured_at` descending, then `created_at` descending, then `id`. The same order defines "latest" everywhere.
- **Readers** filter `deleted_at IS NULL` (convention) and `metric IN (<known codes>)`, so entries of unknown metrics are stored and synced but never shown or counted (spec "Entries of unknown metrics are preserved but hidden").

Alternatives considered:
- One "check-in" row per date with a column per metric: sparse columns, a migration and registry change for every new metric, awkward per-value delete and edit, and per-metric history becomes a scan of one column. Rejected.
- One table per metric: eight near-identical tables, DAOs and registry entries. Rejected.

### D4. Units, validation and display (`BodyUnits`, `BodyValueRules`)

| Kind | Metrics | Display unit | Canonical | Canonical range (assumed) |
|---|---|---|---|---|
| Weight | bodyweight | `WeightUnit` (kg, lb) | kg | 20–400 |
| Percent | body fat | % | percent | 2–75 |
| Length | waist, chest, hips, arm, thigh, neck | cm when `DistanceUnit` is km, in when mi (assumed) | m | 0.10–3.00 |

- Factors: `domain.units` for kg/lb. Length: 1 cm = 0.01 m, 1 in = 0.0254 m (exact). The length display unit is derived, not a new setting.
- **Input:** app-shell's strict decimal parser with the field's range in the display unit (canonical bounds converted, the minimum rounded up and the maximum rounded down to 1 fraction digit, so the bounds named in the error are themselves valid) and at most 1 fraction digit (assumed). A valid value is converted to canonical and stored as `Double`. Rejections map to string resources naming the range in the display unit.
- **Display:** canonical → display unit → `domain.format` with at most 1 fraction digit, plus the unit symbol from resources. Because conversion is exact and display precision equals input precision, any accepted input shows back unchanged (property test, D16).
- **Change from previous entry:** difference of canonical values converted and formatted the same way. A displayed zero reads "No change" (assumed).

### D5. Repository and read seams (`BodyMetricsRepository`)

| Member | Type | Used by |
|---|---|---|
| `observeHistory(metric)` | `Flow<List<BodyEntry>>` in the D3 order | history screen, `RepositoryBodyGoalSource` (goals) |
| `observeLatestPerMetric()` | `Flow<Map<BodyMetric, BodyEntry>>` | BODY section, entry sheet hints |
| `observeBodyweightTimeline()` | `Flow<BodyweightTimeline>` | `TimelineBodyweightSource` (volume, D8), weigh-in due (D9) |
| `observeBodySection(now)` | `Flow<BodySectionModel>` (latest per metric + bodyweight points of the last 90 days, assumed) | `BodySectionViewModel` (progress-views slot) |
| `create`, `updateValue`, `updateMeasuredAt`, `delete`, `restore` | suspend, application scope | entry sheet, history |

- Writes follow the convention's helpers in one transaction each. `create` of a bodyweight entry also clears the weigh-in snooze and calls `NotificationPoster.cancel(BODY_METRICS)` (D9, D10).
- `BodyEntry` is a UI-neutral model with canonical values. Display conversion happens in ViewModels with the current units.
- All `Flow`s come from Room and are mapped on `Dispatchers.Default`.

### D6. Entry sheet and history screen

**Entry sheet** (`BodyEntrySheet`, a Material 3 modal bottom sheet, with `BodyEntryViewModel`):
- Modes: `New(focusMetric)` and `Edit(entryId)`. New shows the date row, Bodyweight, and "More metrics" expanding the other seven in the fixed order (expanded automatically when `focusMetric` is not bodyweight). Edit shows the date row and the entry's single metric, plus a Delete action.
- Field texts, the date, the expanded flag and the **per-field entry id** live in `SavedStateHandle`. The id for a field is generated by `IdGenerator` before its first write and kept, so autosave after process death updates the same entry instead of creating a second (spec "Sheet survives process death").
- Autosave per field follows local-user-settings D10: write after a 300 ms debounce (assumed) and flush on close, on the application scope. First valid value → `create`. Later valid value → `updateValue`. Field cleared → `delete` of the entry this sheet created, with no undo (it never left the sheet). Invalid → inline error, nothing written, the last valid value stays. Date change → `updateMeasuredAt` for every entry created in this sheet.
- Hints come from `observeLatestPerMetric()`: "Last: <value>", never a prefilled value (avoids accidental duplicates).
- Done is pinned at the bottom of the sheet. Back, outside tap and Done all flush and close. Edit mode's Delete closes the sheet and hands the id to the host's `onDelete`, so the host shows the undo prompt.
- `BodyEntrySheetHost` is the one composable hosts embed: it holds the current request in `rememberSaveable` (UI element state) and shows the sheet. Hosts call `open(New(metric))` or `open(Edit(id))` and pass `onDelete`.

**History screen** (`BodyHistoryRoute(metric = "bodyweight", openEntry = false)`, type-safe route in the Home graph, assumed):
- `DenzScaffold` with `DenzTopAppBar` ("Body metrics") and `PinnedActionBar` with Log (primary). A horizontally scrolling single-select `FilterChip` row selects the metric (selection in `SavedStateHandle`).
- A `LazyColumn`: chart header item (progress-views' `DenzLineChart`, x = local date of `measured_at` as epoch days, y = display value, no record markers), then entry rows keyed by id: date, value, change from the previous entry with an up/down `DenzIcons` icon and text (never colour alone).
- Delete: `SwipeToDismissBox` on rows plus a TalkBack custom action and an overflow action per row. The ViewModel deletes optimistically and exposes an undo prompt in its UiState (app-shell D4). Undo calls `restore`, which lands inside sync's undo hold (sync D11; the hold equals app-shell's undo snackbar window, ~10 s, longer under the accessibility timeout), so other devices never see the delete.
- Tap a row → `open(Edit(id))`. `openEntry = true` (from the notification route `body/entry`, D10) opens `New(bodyweight)` once on first composition.
- TalkBack: the chart's single semantics node (`ChartSemantics`, progress-views D7) gets a body-metrics sentence describing date range, lowest, highest and latest values (strings with formatted values). Rows merge their texts into one description.

### D7. Bodyweight in effect (`BodyweightTimeline`)

- An immutable list of bodyweight entries sorted ascending by `(measured_at, created_at)`, built from one indexed query.
- `asOf(instant, zone)`: compute the end of the instant's local day in `zone` (start of the next day minus 1 ms), then binary-search the last entry with `measured_at ≤ endOfDay`. Returns kg or none. O(log n), allocation-free, so it can run for every set of every session in a trend.
- The zone is the one the caller passes. `BodyweightSource` consumers (workout-logging, records-summary, progress-views, goals-achievements) pass the workout's stored `zone_id`, so a session's local day is the day it was logged in. Callers without a stored zone pass the phone's current zone.
- Consumers collect `observeBodyweightTimeline()` (directly or through `TimelineBodyweightSource`), so any create, edit or delete re-emits and derived volume updates without reopening a screen (spec "Logging weight fills in the volume").

Alternative considered: a per-lookup SQL query. Rejected: one query per set in a long history is slow, and it is not reactive per screen.

### D8. Bodyweight-set volume (binding `BodyweightSource`)

The load rule already exists: `workout-logging`'s `VolumeRules` takes load from exercise-master-data's `LoadRules.load(entered, bodyweight?)` (bodyweight = B, weighted = B + W, assisted = B − W clamped at 0, others unchanged) and, when load is `null`, adds the set's reps to `bodyweightReps` and sets `needsBodyweight`. That matches the spec table, so this change adds no load rule of its own.

- `TimelineBodyweightSource` (`data.body`) implements `BodyweightSource.observeLookup()` by mapping `observeBodyweightTimeline()` to a `BodyweightLookup` whose `asOf(instant, zone)` is `BodyweightTimeline.asOf`. It replaces the `NoBodyweight` Hilt binding (the empty binding is removed). Every volume consumer (log detail, summary, Progress THIS WEEK / FUN / trends, volume goals) then sees bodyweight with no change on their side.
- **"Log your weight for volume" (adds to `records-summary`)**: records-summary shows "Volume 1,440 kg + 45 bodyweight reps" but has no prompt. This change adds `BodyweightVolumeHint` (text "Log your weight for volume" + Log opening `BodyEntrySheetHost` with `New(bodyweight)`) below the summary's volume item when `needsBodyweight` is true. Other volume displays keep their existing "+ N bodyweight reps" texts (assumed, lean).
- Only derived volume uses bodyweight. Logged sets, PBs (assisted PB direction stays "less assistance is better") and logs are never changed (brief: the past is never modified).

### D9. Weigh-in reminder (`WeighInRules`, `WeighInReminderRepository`)

Pure rules:
- `isDue(reminderOn, latestBodyweightDate, today)`: true when the reminder is on and there is no bodyweight entry, or its local date is at least 7 days before today (assumed rolling window: entries from today − 6 to today count).
- `cardVisible(due, snoozedUntil, now)`: due and (no snooze or `now ≥ snoozedUntil`).
- `notificationDue(cardVisible, categoryEnabled, lastWorkoutCompletedAt, lastNotifiedAt, now)`: all of card visible, `categoryEnabled` (from `NotificationGate.observeEnabled(BODY_METRICS)`, which already combines the Denz switch, the channel and the permission), no completed workout in the last 7 × 24 h (none ever also counts, assumed), and no weigh-in notification in the last 7 × 24 h (assumed).

State:
| Value | Store | Why |
|---|---|---|
| `weigh_in_reminder` (on/off) | `user_preferences` column, INTEGER 0/1, default 1, `_changed_at = 0` for the existing row | user preference that syncs (local-user-settings D5 rule). Change time 0 makes it default-valued (sync D10) |
| `weigh_in_snoozed_until` | DataStore key (epoch ms) | per-device UI state, never syncs (assumed) |
| `weigh_in_last_notified_at` | DataStore key (epoch ms) | per-device |

- `WeighInReminderRepository.cardState: Flow<WeighInCardState>` combines the preference, the snooze key, the timeline's latest bodyweight date and a local-date ticker (re-emits at local midnight and on app resume through `RegionalSettings`' refresh, so a zone or date change re-evaluates). `snooze()` writes `now + 7 days` (assumed).
- `WeighInCard` is stateless (title "Log this week's weight?", Log and Later, `DenzIcons` scale icon with description). `WeighInCardHost` wraps it with `WeighInCardViewModel` (collects `cardState`, Later → `snooze()`) and `BodyEntrySheetHost` (Log → `New(bodyweight)`). Both hosts render `WeighInCardHost` (D12).
- Saving a bodyweight entry clears the snooze key (D5), so the snooze ends early as the spec requires.

### D10. Weigh-in notification (through timers-notifications' posting path only)

- `WeighInReminderWorker` (`@HiltWorker`) runs as unique periodic work `body-weigh-in-check`, every 24 h with 2 h flex (assumed), policy `KEEP`, no network or battery constraints.
- `WeighInReminderScheduler` observes, on the application scope, the reminder preference and `NotificationGate.observeEnabled(NotificationCategory.BODY_METRICS)`. Both true → enqueue. Either false → cancel the work. It starts from the existing background startup initializer, never before the first frame.
- The worker evaluates `notificationDue` with `WorkoutRepository.observeLatestFinishedAt().first()` (workout-logging D15), `observeEnabled(BODY_METRICS).first()` and `weigh_in_last_notified_at`. If due, it calls `NotificationPoster.post(BODY_METRICS) { title, text, publicVersion, contentIntent }` with fixed title and text from resources (no values), a public version with the same fixed text, and `contentIntent = DenzPendingIntents.content("body/entry")`, plus auto-cancel in the same builder block. The poster applies the `body_metrics` channel, fixed id 6, `VISIBILITY_PRIVATE` and the gate at post time. Only when `post` returns true is `weigh_in_last_notified_at` stored.
- **Tap route (adds to `timers-notifications`)**: this change adds `body/entry` to `NotificationRouteParser`, mapped to `BodyHistoryRoute(metric = bodyweight, openEntry = true)`. The route takes no ids, so there is nothing to validate beyond the exact string.
- Saving a bodyweight entry calls `NotificationPoster.cancel(BODY_METRICS)` (D5). Turning the category off is handled by the poster itself (timers-notifications D6).
- This change never references `NotificationManager(Compat)` and never creates a `PendingIntent` (enforced by timers-notifications' Konsist rules). No permission is requested here: Settings > Notifications asks when the category is turned on. No exact alarms and no foreground service.

### D11. Settings section

`BodySettingsSection` is added to the Settings screen in code (local-user-settings D10) after the Notifications section and before Default content (assumed): a header "Body metrics" and one switch row "Weekly weigh-in reminder" with supporting text "Shows a card when you haven't logged your weight for a week". `SettingsViewModel`/`SettingsUiState` gain the field and the optimistic write through `UserPreferencesRepository`.

### D12. Host integration (binding the hooks of earlier-applied changes)

| Host (change) | Hook it defines | This change binds or adds |
|---|---|---|
| Workout summary (`records-summary` D11) | `SummaryBodyCardSource.observeDue()` (`NoBodyCard`) and the `bodyCard` slot of `WorkoutSummaryScreen` | `WeighInSummaryCardSource` (maps `cardState` to visible) replaces `NoBodyCard`. The Route passes `WeighInCardHost` as `bodyCard`. Section position stays the summary's (`SummarySections.order`, body card last) |
| Summary volume (`records-summary` D12) | none for the prompt | **adds to `records-summary`**: `BodyweightVolumeHint` below the volume item when `needsBodyweight` (D8) |
| Home Current view (`home-current` D7) | other-cards region `otherCards: List<OtherCard>` in `HomeUiState` | **adds** `OtherCard.WeighIn` after `Welcome` (declaration order). `HomeViewModel` includes it while `cardState` is visible; `OtherCards` renders `WeighInCardHost` for it |
| Home > Progress BODY (`progress-views` D9) | `ProgressSlots.body` (`null` = hidden), built in the Home graph composition root | `BodyProgressSlot`: `isShown = flowOf(true)` (the section always shows, with the empty prompt when there are no entries), content = `BodySection` with its own header, `BodySectionViewModel` over `observeBodySection`, `DenzMiniChart` for the trend, Log via `BodyEntrySheetHost`, taps via `ProgressLink.Destination(BodyHistoryRoute(metric))`. `BodyHistoryRoute` is registered in the Home graph. Progress' ordering is untouched |
| Volume (`workout-logging` D13, reused by `records-summary`, `progress-views`, `goals-achievements`) | `BodyweightSource` (`NoBodyweight`) | `TimelineBodyweightSource` replaces `NoBodyweight` (D8) |
| Last completed workout (`workout-logging` D15) | `WorkoutRepository.observeLatestFinishedAt()` | read by the worker (D10) |
| Notifications (`timers-notifications` D6/D10/D12) | `BODY_METRICS` category, `NotificationGate`, `NotificationPoster`, `DenzPendingIntents.content`, `NotificationRouteParser`, Settings > Notifications | used as in D10. **Adds** the `body/entry` route to `NotificationRouteParser`. `BodySettingsSection` follows `NotificationsSettingsSection` (D11) |
| Body goals (`goals-achievements` D11) | `BodyGoalSource` (`NoBodyGoalData`, `available = false`), duplicated `domain.goals.BodyGoalMetric` and body plausibility constants (D4.7 there) | `RepositoryBodyGoalSource` replaces `NoBodyGoalData`: `available = true`, `observeHistory(metricCode)` maps `BodyMetricsRepository.observeHistory` to `BodyGoalPoint(entryId, value, measuredAt, zoneId)` (unknown codes → empty). The duplicated metric list, kinds, canonical units, cm/in mapping and ranges in `goals-achievements` are replaced by `BodyMetric`, `BodyUnits` and `BodyValueRules`, so both features share one list. The Body goal type then appears in the goal editor |

Every host keeps owning its layout. This change adds only the body content, its state and the bindings above. Each replaced empty binding is removed in the same PR, and the host's existing tests that used it switch to fakes or the real binding.

### D13. Sync integration

- `SyncRegistry` and `sync-types.json` gain `body_metric_entry` (not a singleton): `metric` code, `value` real (finite, 0–1,000, assumed hard bound wider than the UI ranges), `measured_at` instant, `zone_id` text (max 64 code points, IANA characters). The `user_preferences` entry gains `weigh_in_reminder` boolean. The registry hash changes, so devices re-pull once after the update (sync D12 step 3).
- Unknown `metric` codes are accepted and preserved by the `code` kind (sync D4) and hidden by readers (D3).
- The partition comes only from the token's `oid` (sync D7), which is what "syncs only to the own account" means technically. No body-specific server code.
- The generic backend tests over every type in `sync-types.json` cover the new type (sync D4 check 4). The two-device harness covers the spec's sync scenarios.

### D14. Health data handling and the encryption decision

Decision (assumed, conservative): **no application-level or field-level encryption of body data now.** Body data gets the same protection as all user data, plus extra privacy rules:

| Layer | Protection |
|---|---|
| Device at rest | app-private Room database, Android sandbox and file-based encryption. No external storage |
| Device backup | auto-backup off, data-extraction rules exclude everything (app-shell D11). A test asserts the rules still exclude the database |
| In transit | HTTPS, TLS 1.2+, cleartext disabled (sign-in) |
| Cloud at rest | Azure Storage service-side encryption (Microsoft-managed keys, AES-256), Entra-only access with shared keys disabled, managed identity (azure-foundation) |
| Cloud access | partition from the validated token's `oid` only. No request names a partition (sync D7) |
| Shared files | not in the portable format (portable-format D3). The privacy test is extended with body entries present (D16) |
| Logs and crash data | no body values, codes with values or dates logged (Konsist, D15). Release builds keep no debug logging |
| Notifications | fixed text without values, public version identical, `VISIBILITY_PRIVATE` applied by `NotificationPoster` |
| Deletion | account deletion removes the partition, device wipe removes the table (`clearAllTables`) |

Why not encrypt fields now: client-side field encryption needs a key shared by the user's devices, which means key escrow, a passphrase or a key service: a secret to manage and owner approval, against the secretless rule. It also blinds server-side validation of values. Customer-managed keys need Key Vault (running cost, approval) and protect against nothing the Microsoft-managed keys do not for this threat model. SQLCipher on the device needs a third-party library and approval and adds startup cost. **Flagged for the step-0 security review**, with revisit triggers: the prod environment, any sharing of personal data, Health Connect, or a Play policy requirement.

**Play Data safety implications (for `play-readiness`):** data type Health and fitness › Health info (bodyweight, body fat, body measurements); collected only when signed in (sent to Denz's backend), optional (the user chooses to enter it), used for app functionality only, not shared with third parties, encrypted in transit, deletable on request (account deletion). Play's health apps declaration is likely required (assumed) and is recorded for that change.

### D15. Konsist and checks added

| Rule | Purpose |
|---|---|
| `domain.body` imports no Android, AndroidX, Room or Compose | pure rules |
| `BodyMetricEntryDao` and `BodyMetricEntryEntity` used only in `data.body` | one access path |
| No `android.util.Log`, `println` or logging calls in `data.body`, `domain.body`, `body.ui` | no health values in logs |
| Every `@Query` on `body_metric_entry` filters `deleted_at IS NULL` (existing convention rule) and display queries filter known metrics | tombstones and unknown metrics hidden |

Existing rules this change must satisfy, not add: no Vico import outside `designsystem.chart` (progress-views), no `NotificationManager(Compat)` use and no `PendingIntent` creation outside timers-notifications' packages, and `NotificationPoster` called only from `notifications`, `data.timer` and `data.body` (timers-notifications D16).

### D16. Testing approach

| Area (spec requirement) | Test type | Runs in |
|---|---|---|
| `BodyMetric` list and order, `BodyUnits` conversions, `BodyValueRules` ranges and precision in every unit, input/display round trip (seeded property test over all accepted inputs), change formatting, da-DK and en-US | Pure JUnit | quickCheck |
| `BodyweightTimeline` (end-of-day rule in the passed zone, ties, none, other metrics, zones incl. DST days), `WeighInRules` (due window edges, snooze, notification conditions) with a fake `Clock` | Pure JUnit | quickCheck |
| DAO and repository: order, latest per metric, timeline, unknown metrics hidden, tombstones, create/update/delete/restore stamps, snooze clear and `NotificationPoster.cancel(BODY_METRICS)` on bodyweight save | Robolectric + in-memory Room, Turbine, fake `Clock`/`IdGenerator`/`NotificationPoster`, temp DataStore | quickCheck |
| Schema convention and sync registry checks for the new table and preference column | existing JVM schema and registry tests | quickCheck |
| `BodyEntryViewModel` (debounce, flush on close, clear deletes, date change applies to all, process death with saved ids, invalid keeps last valid), `BodyHistoryViewModel` (metric switch, undo), `WeighInCardViewModel`, `BodySectionViewModel`, `WeighInReminderRepository.cardState` | JUnit + coroutines-test + Turbine with fakes | quickCheck |
| Entry sheet, history (empty, data, 1,000 entries), weigh-in card, BODY section, volume hint, Settings row: light/dark, phone/tablet, 200%, ATF, TalkBack descriptions for chart and rows | Compose on Robolectric + Roborazzi | quickCheck |
| Worker: conditions, one post per 7 days (marker stored only when `post` returns true), category off cancels the work, `post(BODY_METRICS)` called with fixed texts, a public version and `DenzPendingIntents.content("body/entry")`; `NotificationRouteParser` maps `body/entry` to `BodyHistoryRoute(openEntry = true)` | `work-testing` `TestDriver` + Robolectric `ShadowNotificationManager` through the real `NotificationPoster` | quickCheck |
| Hook bindings: `TimelineBodyweightSource` (volume with and without bodyweight in log detail, summary and Progress), `WeighInSummaryCardSource` + summary `bodyCard` slot and volume hint, `OtherCard.WeighIn` in `HomeUiState`, `ProgressSlots.body` ordering, `RepositoryBodyGoalSource` (Body type offered, body entry meets a body goal) | the hosts' existing ViewModel, Compose and binding tests extended | quickCheck |
| Sync: two devices create/edit/delete, delete wins, field merge of value vs date, offline upload, sign-in upload, unknown metric preserved | sync's two-device harness | quickCheck |
| Backend acceptance of `body_metric_entry` and the preference field | generic xUnit + Azurite tests over `sync-types.json` | `dotnet test backend` |
| Privacy: exercise export with body entries present has no body data; backup rules exclude the database | JVM (portable privacy test), Robolectric manifest/XML test | quickCheck |
| Migration (new table, index, preference column) | `MigrationTestHelper` | `connectedCheck` |
| Journey: offline, log bodyweight from the BODY section, view history, edit, delete with undo, Home card Later | Maestro flow, StrictMode clean | Local emulator (`maestro test`) |
| History open and scroll with 1,000 entries | profile coverage and frame-timing macrobenchmark, written in `play-readiness` | at the release performance gate (`play-readiness` D15) |

## Performance

- **Main-thread impact:** none from storage. All queries run on Room's executors and are mapped on `Dispatchers.Default`. Screens render their initial UiState (empty lists, card hidden) and fill in from `Flow`s, never a blocking indicator. Writes are optimistic: the sheet's field state is the source of what the user sees, and history updates on the next Room emission.
- **Timeline:** one indexed query, re-run only when `body_metric_entry` changes. `asOf` is a binary search, about 10 comparisons for 1,000 entries, so volume over hundreds of sessions adds microseconds.
- **History:** a lazy list keyed by id. Chart points are prepared in the ViewModel off the main thread. 1,000 entries are a few tens of KB.
- **Startup:** the scheduler's observation starts on the application scope after the first frame. WorkManager stays on-demand (sync D13).
- **Background:** one short daily worker without network.
- **Expected latency (assumed targets, S25 Ultra):** sheet open < 1 frame after tap. Valid value to stored < 50 ms after the 300 ms debounce. History first content with 1,000 entries < 300 ms. Card state change after saving bodyweight: next emission, < 50 ms.
- **How measured:** at the release performance gate (`play-readiness` D15). This change adds no benchmarks, profile extensions or timing tests. StrictMode in the Maestro journey and the Compose stability check covering the new UiState classes stay on every PR.

## Security

- **Secretless:** confirmed. No keys, tokens, secrets, permissions, exported components or network endpoints are added. Sync uses the existing MSAL token and managed identity. No exception is requested.
- **Assets:** bodyweight, body fat and measurements with dates (sensitive health data), the reminder preference.
- **Trust boundaries:** (1) user input in the sheet, (2) data read back from Room and pulled by sync (possibly from another app version), (3) the device ↔ backend channel, (4) notification surfaces (lock screen), (5) the notification route extra parsed by `NotificationRouteParser`.
- **Untrusted inputs:** values parsed strictly with range and precision limits. Stored or pulled values are re-checked on read: non-finite or out-of-range values are hidden from charts and lookups (assumed), unknown metrics hidden, and an invalid `zone_id` falls back to the current zone. Server-side validation by field kind and limits (sync D7).
- **Authn/authz:** unchanged; partition from the token only.
- **Data at rest and in transit, privacy:** see D14. The encryption position is flagged for the step-0 security review.
- **Attack surface:** the content intent is built only by timers-notifications' `DenzPendingIntents` (immutable, explicit `MainActivity`). The `body/entry` route carries no ids and is matched exactly by `NotificationRouteParser`. No new intent filters.

## Cost

No cost impact. No Azure resource or paid service is added. Body entries add a few Table Storage rows per user per week (about 10 rows and a few KB per user per month), negligible within the owner-approved dev estimate (< $1/month, azure-foundation). Pricing source: https://azure.microsoft.com/pricing/details/storage/tables/. Cheaper alternatives are not applicable. Rejected costed options (Key Vault for customer-managed keys) are in D14.

## Risks / Trade-offs

- [Hooks of earlier-applied consumers differ at apply time from their designs] → D12 names each hook and its owner design. The implementer checks each one first; a missing or different hook stops the work for an `/opsx-update` of this change instead of an ad-hoc host edit. The only host additions are the ones D12 marks "adds".
- [The end-of-day rule lets a weigh-in after a workout count for it, but a weigh-in the next morning does not] → Accepted and simple to explain. Open question for the owner.
- [Rolling 7-day due window can prompt mid-week instead of on a fixed weekday] → Region-week alignment was rejected because the card would show every workout early in each week. Tunable in `WeighInRules` without approach change.
- [Snooze is per device, so the tablet still shows a card the phone snoozed] → Accepted (device preference rule). Weighing in on either device clears both via sync of the entry.
- [Autosave in the sheet creates and then deletes entries while the user types] → The 300 ms debounce limits writes. Sheet-created entries that are cleared are tombstoned before upload in most cases thanks to sync's undo hold. Tombstones are small.
- [No field-level encryption: a compromise of the storage account or backend identity exposes body values] → Entra-only access, managed identity, no keys, Microsoft-managed encryption at rest. Flagged for the security review with revisit triggers (D14).
- [Assisted sets with assistance above bodyweight count 0 kg] → Explicit rule, tested. Owner may change it.
- [Volume values in history change when old bodyweight entries are edited] → Intended: volume is derived. Logs never change.
- [Daily worker may run late under Samsung battery optimisation] → A late weigh-in notification is harmless. In-app cards do not depend on the worker.
- [Values stored as `Double` canonical drift on conversion] → Exact factors and equal input/display precision; the round-trip property test guards it.
- Trade-off: one row per value means a multi-metric sheet writes several rows. Accepted for simple per-metric history, edits and merges.

## Migration Plan

- **Database:** `DenzDatabase` version +1 from the version current at apply time: creates `body_metric_entry` with its index, and adds `weigh_in_reminder` (default 1) and `weigh_in_reminder_changed_at` (0) to `user_preferences`. Auto-migration where it applies, tested with `MigrationTestHelper` in `connectedCheck`. The schema convention and registry tests cover both.
- **Backend:** only `sync-types.json` changes. Deployed by `deploy-dev` after merge. An app that syncs before the deploy gets `unknown_type` rejections, which sync retries automatically when the server's registry version changes (sync Risks).
- **Rollout:** existing required checks (`android-quick`, `android-assemble`, `android-device`, backend checks). No new required checks.
- **Rollback:** revert the PR. Room refuses the newer version in older builds, so test devices clear app data (owner test data only, before Play release). Cloud rows of the type stay and are ignored by older clients (unknown type).

## Open Questions

- Whether a weigh-in on the morning after a workout should also count for that workout (the current rule is end of the workout's local day).
- Whether the due window should follow the region's week instead of a rolling 7 days, and whether the 7-day snooze and the 7-day notification spacing suit the owner.
- Whether the "Weekly weigh-in reminder" off switch is wanted (assumed On by default).
- Plausibility ranges (20–400 kg, 2–75 %, 10–300 cm), 1 fraction digit, and the cm/in mapping from the distance unit are assumed and can be tuned without changing the approach.
- The step-0 security review confirms or overturns the no-field-encryption position (D14).
- `play-readiness` confirms whether Play's health apps declaration applies.
- The "Log your weight for volume" prompt with Log is shown on the workout summary only (assumed); log detail, Progress and goals keep their own "+ N bodyweight reps" texts.

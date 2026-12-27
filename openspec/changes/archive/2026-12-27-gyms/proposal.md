# Proposal

## Why

Denz knows which equipment types exist and the default weight step for each (`exercise-master-data`), but not what a user's gym actually has. Real gyms differ: one has dumbbells from 2 to 40 kg in 2 kg steps and a machine stack that goes to 100 kg in 5 kg steps, a home gym has no cable and only a few plates. Without this, the workout screen cannot step weights by the values that really exist, the weight-increase suggestion may propose a dumbbell the gym does not have, the plate calculator has no plates to work with, and a user cannot see whether a program can be done at the gym they train at. Novices must not have to configure anything for the app to work, so a sensible default has to exist from the first launch. `workout-logging`, `program-editor` and `recovery-validation` all need this information, so it must exist before them.

## What Changes

- **Gym profiles**: a user can have several gyms (for example "Central" and "Home"). Exactly one is the default gym. The user can create, rename, set as default and delete gyms. The default gym cannot be deleted while it is the default (assumed). Deleting another gym takes effect at once with undo.
- **Default gym "everything available"**: on first launch, without network or sign-in, a default gym exists in which every equipment type is available, weights step by the equipment type's default increment and barbell plates are unlimited. A novice never has to configure a gym. This gym ships in `portable-format`'s bundled default content and follows its default-content rules: existing installs get it once on update, and a default gym the user edited or deleted is never brought back.
- **Equipment inventory per gym**: a gym is either "everything available" or has a configured inventory. For each equipment type the inventory records whether it is available and, where it applies:
  - a weight range with a step (for example dumbbells 2–40 kg step 2, machine stack up to 100 kg step 5);
  - the bar weight for bar equipment (barbell, EZ Bar, trap bar, smith machine);
  - for the gym as a whole, the available plate set (plate weights and how many pairs) or "unlimited" ("enough for Ronnie Coleman").
  Without a configured range, steps fall back to the equipment type's default increment.
- **Plan > Gyms tab**: replaces the Gyms placeholder created by `exercise-master-data`. It lists the gyms with the default marked and a short inventory summary, has a pinned "New gym" action, and opens a gym editor where equipment is configured under the gym. Changes save automatically, and undo replaces confirmation dialogs.
- **Weight lookups for later features**: pure, tested rules that answer, for an equipment type at a gym, which weights are available, what the next weight up or down is, and, for bar equipment, which plates go on each side to reach a weight. `workout-logging` uses them for its weight steppers, the "+weight" suggestion and the plate calculator. When the gym has no detail for an equipment type, the equipment type's default increment is used.
- **Gym support information for programs**: a rule that, for the equipment a program plans to use, tells per gym whether everything is available or which equipment is missing (for example "[ok] Central, [!] Home missing Cable, Barbell"). Programs stay gym-neutral, and this is information only, never a block. `program-editor` and `recovery-validation` display it. This change provides the computation.
- **Share gyms**: a gym can be exported as a file and imported from a file through `portable-format`, as a copy with a preview. This change adds the gym content to the shared file format as a new format version, following `portable-format`'s versioning rules, so files from older versions keep importing. An imported gym never becomes the default by itself, even when it was someone's default gym (assumed).
- **Units**: all weights are shown and entered in the user's chosen unit with the region's number format and stored in kilograms. Gyms with mixed units are future.
- Gyms and their inventories are user data. They work fully offline and signed out, and sync with the account when signed in.

### Non-goals

- Sharing gyms with other users, a gym marketplace, share codes or QR codes, and gyms publishing their equipment setup (FUTURE).
- Gyms with mixed units (for example kg dumbbells and lb plates) (FUTURE).
- Gym location, maps, geofencing or automatic gym selection by location.
- Choosing the gym at workout start, swap suggestions for missing equipment, the plate calculator screen, steppers and the "+weight" suggestion on the workout screen, and machine settings notes. These belong to `workout-logging`. This change only provides the rules and data they use.
- Showing gym support on program screens and editor pills (`program-editor`, `recovery-validation`). Programs never require or store a gym.
- Checking whether planned weights fit a gym's ranges in the support information (assumed: support covers equipment availability only).
- Several separate weight ranges per equipment type at one gym, explicit irregular weight lists, and per-machine detail (several machines of the same type with different stacks) (assumed: one range per equipment type per gym).
- Changing equipment master data (types, conventions, default increments). That stays in `exercise-master-data`.

## Capabilities

### New Capabilities
- `gyms`: gym profiles and the single default gym, the bundled "everything available" default gym, per-gym equipment inventory (availability, weight ranges with steps, bar weights, plate set or unlimited), the Plan > Gyms tab and gym editor, the weight lookups (available weights, next step up or down with fallback to the equipment default increment, plates per side), the gym support information for a set of required equipment, the gym unit for export and import, units display and input, offline use and sync.

### Modified Capabilities
- None. `exercise-library` and `equipment` (`exercise-master-data`), `portable-format` and `default-content` (`portable-format`) and `data-sync` (`sync`) belong to unarchived changes and are not modified. This change fills the Gyms tab that `exercise-library` declared as a placeholder, adds the gym unit and the default gym through the extension points `portable-format` provides, and registers its data with `sync`. It reuses the shared UI patterns by name: `DenzScaffold`, `PinnedActionBar`, `DenzTopAppBar` with overflow, `StatusPill`/`DetailPopup` with long-press tooltips, the undo snackbar, and the regional formatting and decimal input helpers. All new data follows the sync-ready entity convention.

## Impact

- **Code**: Android app (`android/`). Adds gym tables to the local database (with a tested migration), the Gyms tab and gym editor in Plan, the pure weight and support rules, the gym content in the portable format and the default gym in the bundled default content. On the backend side only the shared sync contract (`backend/contracts/sync-types.json`) gains the gym data types; no backend code or infrastructure changes.
- **Dependencies**: no new libraries.
- **Dependencies on other changes**: requires `app-shell` (shared UI patterns, formatting and input helpers, test harness), `local-user-settings` (sync-ready entity convention, database, user preferences, units), `sign-in` (local-data check for the automatically added default gym), `sync` (registration of synced data types), `exercise-master-data` (equipment types with default conventions and increments, the Plan tab host with the Gyms placeholder) and `portable-format` (share format and its versioning, import preview, bundled default content). `workout-logging` (steppers, "+weight" suggestion, plate calculator, gym at workout start), `program-editor` and `recovery-validation` (gym support display) depend on this change.
- **Offline behaviour**: everything works offline and signed out: the default gym exists on first launch, gyms can be created, edited, set as default, deleted, exported and imported, and the lookups need no network.
- **Sync**: gyms, their inventories, plates and the default-gym choice are facts and sync with the account when signed in. They merge per field, a delete wins over an edit, and tombstones sync. Removing equipment or a plate from a gym is a change to the gym's inventory, not a deletion, so it can be added again on any device. Derived values (available weights, next steps, plate breakdowns, support results, inventory summaries) are never synced.
- **Performance**: the Gyms tab and editor read local data reactively and never wait on storage. Writes are optimistic. Weight lookups and support results are computed off the main thread and are fast enough for every stepper tap. The frame-timing and baseline profile journeys are extended to the Gyms tab and editor.
- **Security**: secretless, with no new network access, permissions or secrets. All entered names and numbers are validated (length, characters, ranges, precision), and gym data from imported files, storage or sync is treated as untrusted. Gyms hold no location or sensitive personal data.
- **Cost**: no Azure or paid-service cost. Synced gym rows add a negligible number of Table Storage entities within the approved dev estimate.
- **Owner hands-on checkpoint**: none required. The owner reviews the default gym, assumed defaults (bar weights, unlimited plate set, default names) and screenshots of the Gyms tab and editor in the PR.

# Proposal

## Why

After `app-shell`, Denz is an empty shell: Profile and Settings are placeholders, the theme always follows the system, and nothing is stored. Every later feature (exercises, gyms, programs, logs, goals, body metrics) needs a user to own its data, a units choice to display weights and distances, and one agreed way to store user-owned data so it can later sync between the owner's phone and tablet without rewriting any table. The owner decided to "bake in" sync-readiness from day one. If the first stored data does not set that convention, each later change invents its own and the `sync` change has to migrate all of them. This change creates the local user, the first real settings, the Profile screen frame and the storage convention that every later change reuses. It also introduces dependency injection, because this is the first change with real dependencies to inject (storage, clock, id generation).

## What Changes

- **Silent local user**: on first launch the app creates a local user on the device with no wizard, no sign-in and no network. The app is fully usable at once. The local user is the owner of all user data until sign-in exists. When the owner signs in later (`sign-in` change), this local user becomes the signed-in user.
- **Optional display name**: the user can set or clear a display name from Profile. It is optional and is later used to credit shared programs. Without a name, Profile shows a neutral default.
- **Welcome card on Home**: a non-blocking card, "Set your name and units", with [Set] and [Later]. It never blocks Home, and it does not come back once handled on that device. It sits in Home's card region; its exact order on the redesigned Home is owned by `home-current`.
- **Sync-ready data convention** (defined here, reused by every later change, which then states that it "follows the sync-ready entity convention"): every user-owned record has an id generated on the device (random for anything the user creates; default content and rows identified by a key may use deterministic ids, documented by the change that owns them), created and updated times, a change time for each field so a future server can merge each field by "last write wins", deletions kept as tombstones so they can sync, and change tracking so a later sync knows what to upload. All times come from one replaceable clock so behaviour is testable.
- **Settings screen** (from Profile's gear) organised in sections that later changes extend with their own sections. This change provides:
  - **General**: weight unit (kg | lb), distance unit (km | mi), theme (System | Light | Dark). A new user's units follow the approved device-region defaults. Values are always stored in kg, metres and seconds and only converted for display.
  - **About**: app version, open-source licences, and a privacy policy entry that is a placeholder until `account-deletion` publishes the page.
- **Two kinds of settings**: **user preferences** (units now; later recovery mode, defaults, PB threshold, cross-program setting, auto-finish rules, default cooldown) belong to the user and will sync with the account. **Device preferences** (theme now; later notification categories, keep screen on, haptics) stay on the device. Each later setting is placed in one of the two kinds by its own change.
- **Theme choice**: System uses Android's automatic night mode (based on location and sensors). Light or Dark overrides it everywhere in the app, including the splash screen and the system bar icons, with no flash after a theme update has completed. If an update is interrupted after its selection is saved but before the platform mode is applied, startup reconciles to the saved selection before revealing Home; the splash may briefly show the previous platform mode.
- **Profile screen frame**: a header with an avatar and the display name, an **Account & sync** section that shows the signed-out state ("Local only": data stays on this device) with a **Sign in** button that is visible but disabled until `sign-in` exists, and a **Data** section placeholder for later export and backup features.
- Dependency injection is introduced app-wide, so every later change injects storage, clock and similar dependencies the same way and tests can replace them.

### Non-goals

- Sign-in, accounts, cloud storage and actual syncing. This change only stores data so that `sign-in` and `sync` can use it without migration. No network access is added.
- The sync status line in the Profile header and the sync dot on the navigation item. `sync` adds these.
- Account deletion, the real privacy policy page and the privacy contact email. `account-deletion` adds these.
- Export, import and backup in the Data section (`portable-format`, `full-backup`).
- Settings owned by later changes: Workout, Notifications, Planning, recovery validation and Default content settings. Each change adds its own section and requirements to the Settings screen.
- Profile photos or picked avatar images. The avatar is generated from the name.
- An onboarding wizard (FUTURE), and any required first-run step.
- Mixed units per gym (FUTURE), and units beyond kg/lb and km/mi.
- Showing real weights or distances anywhere. No screen in this change shows a measured value yet. The unit choice takes visible effect in the changes that first show values.
- Languages other than English, and everything else on the brief's FUTURE list.

## Capabilities

### New Capabilities
- `local-user`: silent creation of the local user on first launch, the optional display name and its rules, the Home welcome card, and the sync-ready data convention (device-generated ids, created/updated times, per-field change times, deletion tombstones, change tracking, one replaceable clock) that all user-owned data follows.
- `app-settings`: the Settings screen and its section structure, the General section (weight unit, distance unit, theme), the About section (version, licences, privacy policy placeholder), region-based default units for a new user, canonical storage units with display conversion, and the split between user preferences that will sync and device preferences that stay on the device.
- `profile`: the Profile screen frame: header with avatar and display name (including editing the name), the Account & sync section in its signed-out "Local only" state with a disabled Sign in button, and the Data section placeholder.

### Modified Capabilities
- None. `app-navigation` and `ui-foundation` belong to the unarchived `app-shell` change, so they are not modified here. This change replaces the Profile and Settings placeholders that `app-shell` declared temporary and builds on its "Settings is reached from Profile" requirement. Its theme setting refines `app-shell`'s "Brand colour schemes follow the system theme" requirement: that requirement still applies when the theme setting is System, and `app-settings` defines the Light and Dark overrides.

## Impact

- **Code**: Android app only (`android/`). Adds the app's local database and preference storage, the shared data convention, dependency injection, and the user, settings and profile features. Replaces the Profile and Settings placeholder screens and adds the welcome card above the Home placeholder content. No backend or infrastructure code.
- **Dependencies**: AndroidX Jetpack libraries (Room, DataStore and the Hilt Compose integration), Google's Dagger/Hilt dependency-injection stack, and their approved build tooling. KSP is approved as part of the Room/Hilt toolchain. Other dependencies require owner approval and are flagged in design.md.
- **Dependencies on other changes**: requires `app-shell` (navigation, Settings entry, theme, shared UI patterns, regional formatting, test harness). `sign-in`, `sync`, `account-deletion`, `full-backup` and every change that stores user data depend on this change's convention and screens.
- **Offline behaviour**: everything works offline and signed out. Creating the local user, editing the name, changing settings and viewing About need no network. The licences text is bundled.
- **Sync**: no syncing happens yet. The change defines the data convention and the user-preferences versus device-preferences split that `sync` relies on. Data stored now must be uploadable later without migration.
- **Performance**: local-user creation runs in the background and does not gate Home. On cold start, the system splash remains visible while the saved theme is read and applied; this local work never runs on the main thread, and startup targets from `app-shell` still hold and are re-measured. Settings changes apply at once (optimistic local writes). After a Light/Dark update completes, the splash and first Home frame use that theme; if interrupted, the splash may briefly show the previous platform mode before correction, but Home is not revealed in the old mode.
- **Security**: secretless, no network, no new permissions. The display name is the first personal data stored. It stays on the device (auto-backup stays off) and is excluded from logs. Stored values read back from disk are treated as untrusted input.
- **Cost**: no Azure or paid-service cost.
- **Owner hands-on checkpoint**: none required for this change (the brief lists checkpoints after `app-shell`, `sync`, `program-editor`, `workout-logging` and `home-current`). Screenshots of Profile, Settings and the welcome card in the PR are enough for review.

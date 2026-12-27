# Proposal

## Why

Denz users want to pass a plan or an exercise to a friend, or move it between their own phones and tablets without signing in, and the app needs a full default library on first launch. Today nothing can leave or enter the app except through sync, and `exercise-master-data` ships only a small starter set. Without one shared, versioned file format, every later shareable thing (gyms, sessions, phases, programs) would invent its own export, and files from untrusted senders could corrupt data or leak personal information. This change defines that format once, makes import safe and predictable, and uses the same import path to deliver the default content, so later changes only add their unit types.

## What Changes

- **Shareable file format**: one versioned JSON format (`schemaVersion`) that is region-neutral (dot decimals, ISO-8601, canonical kg/metres/seconds) and reads the same on every device and region. A file holds one shared unit plus the dependencies it needs, for example the muscle groups, equipment and variations an exercise uses.
- **Unit types**: exercise and exercise block (exercise + planned equipment option + set targets, warm-ups, cooldowns, notes) are defined in full now. Session, routine (phase), program and gym have a defined place and rules in the format, and the changes that build those features (`gyms`, `program-editor`) fill in their content and turn on their import (assumed). Until then, a file with such a unit is refused with a clear "not supported in this version" message (assumed).
- **Share**: the user shares an exercise as a file through the Android share sheet. Later changes add share actions for their units.
- **Import**: the user opens a Denz file from another app (file manager, email, chat, "Open with", "Share to") or picks one with the system file picker from Profile's Data section (assumed placement). Import works offline and signed out, with no backend.
- **Untrusted input**: every file is treated as hostile. It is checked strictly before anything is saved, with limits on file size, item counts, text length and structure. Nothing in a file is ever run, and no file name or path from a file is trusted.
- **Preview before saving**: the user sees what will be added ("Adds 2 exercises and 1 muscle group, uses 3 you already have") and chooses Import or Cancel. Nothing is saved before that, and a saved import can be undone from the snackbar (assumed).
- **Copies, not links**: imported items are new, independent copies with new identities. Changing or deleting them never affects the sender's data, and the sender's later changes never reach the receiver.
- **Matching instead of duplicating**: default items are recognised by their fixed default identity and reused. Custom muscle groups, equipment and variations are matched by name or added. Existing data is never changed by an import (assumed).
- **Privacy**: shared files never contain workout logs, body data, goals, settings, account or device identifiers, or edit history. The only personal value is the author's display name, and only as the credit on a shared program. Exercises and smaller units carry no credit.
- **Versions**: a file from a newer Denz version is refused with a message to update the app. A file from an older version is upgraded on import.
- **Default content**: a bundled default library (the full muscle group, equipment and variation lists, about 50-100 exercises drafted by the agent and reviewed by the owner, and later the default "everything available" gym and the owner's demo program) is imported on first launch through the same import path, in the background, without the UI waiting. It replaces `exercise-master-data`'s starter set as the source of default items and keeps the same default identities (assumed). The default gym and demo program are added to the bundle when `gyms` and `program-editor` complete their units. The demo program does not block this change, which ships with whatever content exists. Exercises that are truly different, such as Overhead Press, Shoulder Press and Military Press, or Biceps Curl and Concentration Curl, are separate default exercises.
- **Default content updates**: a newer app version adds new default items but never brings back anything the user deleted or hid, and never overwrites the user's edits.
- **Settings > Default content**: show or hide default exercises, show or hide default programs (shown once default programs exist, assumed), and Restore defaults, which brings back hidden default items and adds missing ones without duplicates. Restore never brings back a default the user deleted, on this or another device, because a synced deletion is final. Default items that plans or logs use can only be hidden. Unused ones can be deleted.
- **Sign-in local-data check and wipe**: default items the app added automatically and the user never changed do not count as "local data" in the sign-in prompt (the check rules `exercise-master-data` adds keep working for the full default content). After the user wipes local data, the default content is added again.

### Non-goals

- Backend import or export endpoints, share links, share codes, QR codes, a marketplace or catalogue service, and social or in-app sharing to other users. All of these are FUTURE.
- Personal full backup of all data (logs, body data, goals, settings). That is `full-backup`, with its own format.
- Share-as-image and any visual export.
- The content and import of gyms, sessions, routines (phases) and programs. Their changes complete them in this format. This change also builds no UI for sharing exercise blocks, which live inside sessions (`program-editor`).
- Live links, update notifications or merging between an imported copy and the sender's original.
- Overwriting or merging into existing items during import, for example updating a matched muscle group's recovery period.
- Translated default content. Default names are English, like all text for now.
- Exercise instructions, images or videos in shared files or in the default library (FUTURE).
- Encryption or signing of shared files.

## Capabilities

### New Capabilities
- `portable-format`: the versioned, region-neutral share file format, sharing an exercise as a file, opening files from other apps and the file picker, strict validation and limits for untrusted files, the import preview with counts, copy-on-import with matching of default and custom items, the privacy rules for shared content, program credit, and newer/older version handling.
- `default-content`: the bundled default library and its background first-launch import through the share import path, adding new defaults on app updates without bringing back deleted or hidden ones, Settings > Default content (show or hide default exercises and programs, Restore defaults), hide-versus-delete for default items, keeping untouched defaults out of the sign-in local-data check, and adding the default content again after a local-data wipe.

### Modified Capabilities
- `exercise-library`: the small starter set on first launch becomes the full default library. Its rules for coverage, naming, the 90 s default cooldown, keeping the user's edits and deletions, and not counting as local data now apply to all default exercises.

Other related capabilities (`muscle-groups`, `equipment`, `variations`, `app-settings`, `profile`, `authentication`) keep their requirements. This change adds its behaviour in its own capabilities and references them by name.

## Impact

- **Code**: Android only. A new share/import feature with a pure format and validation part, a bundled default content asset, a Default content section in Settings, an Import row in Profile's Data section, a Share action on exercises, and file-open entry points in the app manifest. No backend or infrastructure code. The two new preferences are added to the shared sync contract, so the dev backend is redeployed (owner approval) before the new app version syncs.
- **Dependencies**: kotlinx.serialization, already approved by the owner for the portable format and bundled defaults. Everything else is platform (Android share sheet, system file picker, Jetpack). No dependency needs new approval.
- **Dependencies on other changes**: requires `app-shell` (shared UI patterns, region-neutral value form, test harness), `local-user-settings` (sync-ready entity convention, database, Settings screen, Profile Data section, display name), `sync` (imported data syncs like any other data; untouched defaults are never uploaded; deletions are final), `sign-in` (local-data check and local-data wipe) and `exercise-master-data` (muscle groups, equipment, variations, exercises, options, generated names, archive and delete rules, deterministic default identities, the local-data check rules for its tables, and the starter set and its wipe hook that this change replaces). `gyms` and `program-editor` depend on this change to add their unit types, the default gym and the demo program.
- **Offline behaviour**: sharing, importing, the preview and the default content import work fully offline and signed out. Nothing in this change needs network.
- **Sync**: imported items and default items become ordinary local data and sync in the background when signed in, under the existing rules. Default items keep one identity on every device, so two devices never duplicate them, and untouched default items are never uploaded. Edits and deletions of default items sync like any change, and a synced deletion is final. The show/hide default content choices are user preferences that sync with the account (assumed). No new sync behaviour is added.
- **Performance**: reading and checking a file and the default content import run in the background. The UI never waits for them, shows non-blocking progress for long imports, and the first launch is not slowed by the default content import. Verified by timing tests and the existing startup and frame-timing benchmarks.
- **Security**: a new path for untrusted input from other apps. It is covered by a threat model for malicious files (oversized files, deep structures, huge text, broken references, unknown fields, codes the app does not know) and by tests for each. Shared files must never contain personal data beyond program credit. The app gains exported file-open entry points but no new permissions, secrets or network access. Secretless is unchanged.
- **Cost**: no cost impact. No Azure resource or paid service.
- **Owner review**: the owner reviews the drafted default exercise library in the PR. The demo program is added whenever the owner provides it and never blocks this change.

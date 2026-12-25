# app-settings Specification

## Purpose

Lets the user adjust how Denz behaves through one Settings screen organised in sections: units and theme in General, app information in About, with user preferences that belong to the user (and will sync with the account) kept apart from device preferences that stay on the device.

## Requirements

### Requirement: Settings screen is organised in sections
The Settings screen (opened from Profile's gear) SHALL show its settings in titled sections on one scrolling screen. This change provides General first and About last. Sections added by later changes SHALL appear between them. Each setting SHALL show its current value without opening it. Settings SHALL have no Save button.

#### Scenario: Sections shown
- **GIVEN** Profile is shown
- **WHEN** the user opens Settings with the gear action
- **THEN** Settings shows a General section followed by an About section
- **AND** General shows the current weight unit, distance unit and theme

#### Scenario: Settings on a tablet
- **GIVEN** a tablet window at least 600 dp wide
- **WHEN** Settings is shown
- **THEN** the sections are shown in a single readable column next to the navigation rail
- **BUT** no setting row stretches across the full window width (assumed: content width is capped)

#### Scenario: Settings at 200 percent font scale
- **GIVEN** the system font scale is 200% on a phone in portrait
- **WHEN** Settings is shown
- **THEN** every setting's name, current value and choices are readable without clipping and reachable by scrolling

#### Scenario: TalkBack on a setting
- **GIVEN** TalkBack is on
- **WHEN** focus moves to the weight unit setting
- **THEN** TalkBack announces the setting name, the current value and that it can be changed

### Requirement: Weight unit setting
General SHALL offer the weight unit with the choices kg and lb as a single-tap choice. The chosen unit SHALL be used wherever the app shows or asks for a weight. It SHALL be a user preference.

#### Scenario: Change to pounds
- **GIVEN** the weight unit is kg
- **WHEN** the user chooses lb
- **THEN** the weight unit shows lb at once
- **AND** lb is still chosen after the app restarts

#### Scenario: Changing offline and signed out
- **GIVEN** the device is in airplane mode and the user is signed out
- **WHEN** the user changes the weight unit
- **THEN** the change takes effect and is kept exactly as with network

### Requirement: Distance unit setting
General SHALL offer the distance unit with the choices km and mi as a single-tap choice. The chosen unit SHALL be used wherever the app shows or asks for a distance. It SHALL be a user preference, independent of the weight unit.

#### Scenario: Change to miles
- **GIVEN** the distance unit is km and the weight unit is kg
- **WHEN** the user chooses mi
- **THEN** the distance unit shows mi
- **BUT** the weight unit stays kg

### Requirement: A new user's units follow the device region
When the local user is created, the weight and distance units SHALL default from the device region: lb and mi for the United States, Liberia and Myanmar; kg and mi for the United Kingdom; kg and km for every other region. The defaults SHALL be decided once. Later region changes SHALL NOT change the units.

#### Scenario: Danish device
- **GIVEN** the device region is Denmark
- **WHEN** the app is launched for the first time
- **THEN** the weight unit is kg and the distance unit is km

#### Scenario: US device
- **GIVEN** the device region is the United States
- **WHEN** the app is launched for the first time
- **THEN** the weight unit is lb and the distance unit is mi

#### Scenario: UK device
- **GIVEN** the device region is the United Kingdom
- **WHEN** the app is launched for the first time
- **THEN** the weight unit is kg and the distance unit is mi

#### Scenario: Region without a country
- **GIVEN** the device locale has a language but no country
- **WHEN** the app is launched for the first time
- **THEN** the weight unit is kg and the distance unit is km

#### Scenario: Region changes later
- **GIVEN** the local user was created on a device set to Denmark with kg and km
- **WHEN** the device region is changed to the United States
- **THEN** the units stay kg and km

### Requirement: Values are stored in canonical units and converted only for display
Weights SHALL be stored in kilograms, distances in metres and durations in seconds, whatever units the user chose. Display and input SHALL convert using exact factors (1 lb = 0.45359237 kg, 1 mi = 1609.344 m, 1 km = 1000 m). Changing a unit setting SHALL NOT change any stored value.

#### Scenario: Weight shown in pounds
- **GIVEN** a stored weight of 100 kg and the weight unit lb
- **WHEN** the weight is shown with two fraction digits in the en-US region
- **THEN** it reads "220.46 lb"

#### Scenario: Distance shown in miles
- **GIVEN** a stored distance of 5000 m and the distance unit mi
- **WHEN** the distance is shown with two fraction digits in the da-DK region
- **THEN** it reads "3,11 mi"

#### Scenario: Entered value round-trips
- **GIVEN** the weight unit is lb
- **WHEN** the user enters 45 lb and the value is stored and shown again
- **THEN** it is shown as 45 lb

#### Scenario: Switching units keeps stored values
- **GIVEN** a stored weight of 20 kg
- **WHEN** the user switches the weight unit from kg to lb and back to kg
- **THEN** the stored weight is still exactly 20 kg and is shown as 20 kg

### Requirement: Theme setting
General SHALL offer the theme with the choices System, Light and Dark, defaulting to System. System SHALL use Android's automatic night mode, which switches based on location and sensors. Light or Dark SHALL apply the brand light or dark scheme on every screen and to the system bar icons at once, whatever that automatic mode. The theme SHALL be a device preference.

#### Scenario: Choose Dark on a light device
- **GIVEN** the device uses a light theme and the theme setting is System
- **WHEN** the user chooses Dark
- **THEN** every screen switches to the brand dark scheme at once
- **AND** the system bar icons stay legible on the dark background

#### Scenario: System follows Android automatic day and night changes
- **GIVEN** the theme setting is System and Android's automatic night mode is in day mode
- **WHEN** Android's automatic night mode changes to night mode and later returns to day mode
- **THEN** the app uses the brand dark scheme while night mode is active and the brand light scheme when day mode returns
- **AND** System remains the selected theme throughout

#### Scenario: System startup replaces a stale app-specific override
- **GIVEN** System is stored, the device's automatic mode is day, and the app-specific mode is still Dark
- **WHEN** the app starts in a fresh process
- **THEN** the app returns to Android automatic night mode before Home appears
- **AND** Home uses the brand light scheme
- **BUT** no Dark-mode Home content appears
- **AND** System remains selected

#### Scenario: Override ignores device changes
- **GIVEN** the theme setting is Light
- **WHEN** the device switches to dark theme
- **THEN** the app stays in the brand light scheme

#### Scenario: Rapid theme selections finish with the last choice
- **GIVEN** the theme setting is Light
- **WHEN** the user quickly selects Dark and then Light
- **THEN** the app finishes in the brand light scheme with legible system bar icons
- **AND** Light remains selected after the app restarts

#### Scenario: Navigation state kept on theme change
- **GIVEN** the user scrolled Settings halfway down
- **WHEN** the user changes the theme
- **THEN** Settings stays open at the same scroll position

### Requirement: Chosen theme applies from the first frame
After a Light or Dark update is complete (the selected value is durable and the matching Android app mode is applied), the next launch SHALL show the splash and first Home frame in that theme. If interrupted after the selection is saved, startup SHALL restore that selection before revealing Home. The splash MAY briefly show the previous platform mode; no Home frame SHALL appear in that mode.

#### Scenario: Cold start with Dark chosen on a light device
- **GIVEN** Dark has been stored and applied before shutdown and the device uses a light theme
- **WHEN** the user launches the app from the launcher
- **THEN** the splash screen and the first Home frame use the brand dark background
- **BUT** no light-coloured frame appears
- **AND** launch does not wait on network

#### Scenario: Cold start with Light chosen on a dark device
- **GIVEN** Light has been stored and applied before shutdown and the device uses a dark theme
- **WHEN** the user launches the app
- **THEN** the splash screen and the first Home frame use the brand light background
- **BUT** no dark-coloured frame appears
- **AND** launch does not wait on network

### Requirement: User preferences and device preferences are kept apart
Each setting SHALL be either a user preference (belongs to the user, follows the sync-ready rules and will travel with the account) or a device preference (stays on this device only and is never part of the user's data). Units SHALL be user preferences. The theme and the welcome card's handled state SHALL be device preferences.

#### Scenario: Unit change is part of the user's data
- **GIVEN** the user is signed out
- **WHEN** the user changes the weight unit
- **THEN** the change is recorded with its own change time
- **AND** the user preferences are marked as changed since their last upload

#### Scenario: Theme change is not part of the user's data
- **WHEN** the user changes the theme
- **THEN** no user-owned record is created, changed or marked for upload

#### Scenario: Welcome card state stays with the device
- **WHEN** the user taps Later on the welcome card
- **THEN** no user-owned record is created, changed or marked for upload

### Requirement: Settings apply instantly, persist and work offline
Every setting change SHALL update the screen immediately without a Save action and work offline and signed out. Completed changes SHALL survive app and device restarts, process death and app updates. A theme update is complete only when its selected value and matching Android app mode are durable.

#### Scenario: Process death after a setting is stored and applied
- **GIVEN** the theme Light has been stored and applied on the device
- **WHEN** the system kills the app process and the user returns
- **THEN** the theme is Light

#### Scenario: Interrupted theme update is reconciled
- **GIVEN** Dark is saved and the platform mode is still Light because the process stopped before applying the saved selection
- **WHEN** the app starts and restores the saved theme
- **THEN** the splash may briefly show the previous Light mode while the selection is reconciled
- **AND** the first Home frame uses the brand dark scheme
- **BUT** no Home content appears in Light mode

#### Scenario: Failed theme update restores the last completed choice
- **GIVEN** Dark is the last successfully completed theme
- **WHEN** a Light update fails while being saved or applied
- **THEN** Dark remains selected and is restored as the effective theme
- **AND** a later queued theme selection can still complete

#### Scenario: Later theme selection is rejected while rollback reconciliation fails
- **GIVEN** Dark is the last completed theme, a Light update fails during persistence, and restoring Dark also fails
- **WHEN** a later System selection is attempted and restoring Dark still fails
- **THEN** System is not applied or stored
- **AND** Dark remains selected as the last completed theme
- **AND** later selections remain gated until reconciliation succeeds

#### Scenario: Theme selection resumes after rollback reconciliation succeeds
- **GIVEN** later theme selections are gated because restoring the last completed Dark theme failed
- **WHEN** a later selection arrives and restoring Dark succeeds
- **THEN** that selection can be applied and stored
- **AND** the queue continues processing selections in their accepted order

#### Scenario: Settings survive a device restart
- **GIVEN** the weight unit is lb, the distance unit is mi and the theme is Dark
- **WHEN** the device restarts and the user opens the app
- **THEN** the weight unit is lb, the distance unit is mi and the theme is Dark

#### Scenario: Settings survive an app update
- **GIVEN** the weight unit is lb, the distance unit is mi and the theme is Dark
- **WHEN** the app is updated to a newer version and opened
- **THEN** the weight unit is lb, the distance unit is mi and the theme is Dark

### Requirement: Unknown setting codes and unreadable device preferences use safe defaults
Unknown stored codes SHALL use their defined defaults: theme System, weight kg and distance km. An I/O failure reading a device preference SHALL use its default (theme System or welcome card unhandled) without crashing the app.

#### Scenario: Unknown stored theme value
- **GIVEN** the stored theme value is not one of System, Light or Dark
- **WHEN** the app starts
- **THEN** the theme is System and the app works normally

#### Scenario: Unknown stored unit codes
- **GIVEN** the stored weight and distance unit codes are unknown
- **WHEN** Settings reads them
- **THEN** the weight unit is kg and the distance unit is km
- **AND** the app works normally

#### Scenario: Device preference cannot be read
- **GIVEN** a device preference cannot be read because of an I/O failure
- **WHEN** the app reads that preference
- **THEN** its default value is used and the app works normally

#### Scenario: Rapid repeated changes
- **WHEN** the user taps kg, lb, kg, lb in quick succession
- **THEN** lb is shown and stored
- **AND** the screen never stutters or freezes

### Requirement: About section shows version and licences
About SHALL show the app version name and build number, and an Open-source licences entry that opens a screen listing every bundled third-party component with its licence text. Licences SHALL be available offline.

#### Scenario: Version shown
- **WHEN** About is shown
- **THEN** it shows the installed app's version name and build number

#### Scenario: Licences offline
- **GIVEN** the device is in airplane mode
- **WHEN** the user opens Open-source licences
- **THEN** a list of bundled third-party components is shown, including Material Symbols and the bundled fonts
- **AND** tapping a component shows its full licence text

#### Scenario: Back from licences
- **GIVEN** the licences screen is open
- **WHEN** the user presses back or the up action
- **THEN** Settings is shown at the About section

### Requirement: Privacy policy entry opens the privacy policy page
About SHALL show an available Privacy policy entry, signed in or signed out and with or without network. Tapping it SHALL open the privacy policy page in the device's browser. The "Available in a later version" text SHALL NOT be shown.

#### Scenario: Entry opens the page
- **GIVEN** About is shown
- **WHEN** the user taps Privacy policy
- **THEN** the privacy policy page opens in the browser

#### Scenario: Entry shown offline and signed out
- **GIVEN** the device is in airplane mode and the user is signed out
- **WHEN** About is shown
- **THEN** the Privacy policy entry is shown as available, without the text "Available in a later version"

#### Scenario: TalkBack on the entry
- **GIVEN** TalkBack is on
- **WHEN** focus moves to the Privacy policy entry
- **THEN** TalkBack announces it as a link that opens in the browser
- **BUT** not as unavailable

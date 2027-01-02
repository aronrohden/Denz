# Spec Delta

## MODIFIED Requirements

### Requirement: Launch opens Home without a blank screen
When launched from the launcher, the app SHALL show the system splash screen with the Denz icon on a brand background and then go straight to Home. No blank, white or unthemed frame appears between splash and Home in light or dark theme. The splash SHALL be dismissed as soon as Home's first frame is ready and SHALL NOT wait on network.

#### Scenario: Launcher entry
- **WHEN** the app is installed
- **THEN** the launcher shows one entry named "Denz" with an adaptive icon that supports themed (monochrome) icons

#### Scenario: Cold start in light theme
- **GIVEN** the app is not running
- **AND** the system theme is light
- **WHEN** the user taps the Denz launcher icon
- **THEN** the splash screen shows the Denz icon on the brand light background
- **AND** the next frame after the splash shows Home with its title
- **BUT** no white, black or empty frame appears in between

#### Scenario: Cold start in dark theme
- **GIVEN** the app is not running
- **AND** the system theme is dark
- **WHEN** the user launches the app
- **THEN** the splash and the first Home frame use the brand dark background
- **BUT** no light-coloured frame appears at any point

#### Scenario: Cold start without network
- **GIVEN** the device is in airplane mode
- **AND** the app has never been launched before
- **WHEN** the user launches the app
- **THEN** Home is shown just as fast as with network
- **AND** all text is readable in the bundled fallback fonts

#### Scenario: Warm start returns to the last destination
- **GIVEN** the user left the app from Plan and the process is still alive
- **WHEN** the user returns to the app from recents
- **THEN** Plan is shown immediately with no splash screen

### Requirement: Three top-level destinations
The app SHALL have exactly three top-level destinations, in this order: Home, Plan and Profile. Each SHALL have an icon and a text label from string resources. Each SHALL open its screen with a top app bar showing the destination name. Home SHALL be the start destination.

#### Scenario: Navigation items shown in order
- **WHEN** the app shows any top-level destination
- **THEN** the navigation shows Home, Plan and Profile in that order, each with an icon and a label
- **AND** the current destination's item is marked as selected

#### Scenario: Switching to another destination
- **GIVEN** Home is shown
- **WHEN** the user selects Plan
- **THEN** the Plan screen is shown with the title "Plan"
- **AND** Plan's navigation item is selected

#### Scenario: Selecting the destination that is already selected
- **GIVEN** the Profile destination is selected and the Settings screen is open on top of Profile
- **WHEN** the user selects Profile again
- **THEN** the Profile screen is shown and Settings is no longer in the back stack

#### Scenario: Fast repeated taps
- **GIVEN** Home is shown
- **WHEN** the user taps Plan, Profile and Plan in quick succession
- **THEN** Plan ends up shown and selected
- **AND** only one Plan screen exists in the back stack

# Spec Delta

## MODIFIED Requirements

### Requirement: Home welcome card invites setting name and units
While the welcome card has not been handled on this device and the local user has no display name, Home SHALL show a welcome card, "Set your name and units", with Set and Later, in Home's region for cards from other features, at the position `home-dashboard` defines. The card SHALL NOT block or cover other Home content and SHALL have TalkBack labels.

#### Scenario: Card shown to a new user
- **GIVEN** the app was just installed
- **WHEN** Home is shown
- **THEN** the welcome card is shown in Home's content with Set and Later
- **AND** the rest of Home stays visible and usable

#### Scenario: Later dismisses the card for good
- **GIVEN** the welcome card is shown
- **WHEN** the user taps Later
- **THEN** the card disappears
- **AND** it is not shown again on this device, also after restarting the app

#### Scenario: Set opens the welcome sheet
- **GIVEN** the welcome card is shown
- **WHEN** the user taps Set
- **THEN** a sheet opens with the display name field, the weight unit choice and the distance unit choice, showing the current values

#### Scenario: Changes in the welcome sheet are saved as they are made
- **GIVEN** the welcome sheet is open
- **WHEN** the user enters "Aron", chooses lb and mi, and closes the sheet with the keyboard's Done action
- **THEN** the display name is "Aron", the weight unit is lb and the distance unit is mi, with no Save button involved
- **AND** the welcome card is no longer shown on this device
- **AND** after the app restarts, the display name remains "Aron", the weight unit remains lb, the distance unit remains mi and the card remains hidden

#### Scenario: Back closes the edited welcome sheet
- **GIVEN** the welcome sheet is open
- **WHEN** the user enters "Aron", chooses lb and mi, and closes it with Back
- **THEN** the display name is "Aron", the weight unit is lb and the distance unit is mi
- **AND** after the app restarts, the display name remains "Aron", the weight unit remains lb, the distance unit remains mi and the card remains hidden

#### Scenario: Back closes the unchanged welcome sheet
- **GIVEN** the welcome sheet is open
- **WHEN** the user closes it with Back without changing the name or either unit
- **THEN** the name and unit values remain unchanged
- **AND** the welcome card is no longer shown on this device
- **AND** the card remains hidden after the app restarts

#### Scenario: Done closes the unchanged welcome sheet
- **GIVEN** the welcome sheet is open
- **WHEN** the user closes it with the keyboard's Done action without changing the name or either unit
- **THEN** the name and unit values remain unchanged
- **AND** the welcome card is no longer shown on this device
- **AND** the card remains hidden after the app restarts

#### Scenario: Outside tap closes the unchanged welcome sheet
- **GIVEN** the welcome sheet is open
- **WHEN** the user closes it with an outside tap without changing the name or either unit
- **THEN** the name and unit values remain unchanged
- **AND** the welcome card is no longer shown on this device
- **AND** the card remains hidden after the app restarts

#### Scenario: Outside tap closes the edited welcome sheet
- **GIVEN** the welcome sheet is open
- **WHEN** the user enters "Aron", chooses lb and mi, and closes it with an outside tap
- **THEN** the display name is "Aron", the weight unit is lb and the distance unit is mi
- **AND** after the app restarts, the display name remains "Aron", the weight unit remains lb, the distance unit remains mi and the card remains hidden

#### Scenario: Name already set elsewhere
- **GIVEN** the welcome card was never handled on this device
- **AND** the user already set a display name from Profile
- **WHEN** Home is shown
- **THEN** the welcome card is not shown

#### Scenario: Card offline
- **GIVEN** the device is in airplane mode
- **WHEN** the user uses Set or Later on the welcome card
- **THEN** both work exactly as with network

# Spec Delta

## ADDED Requirements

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

## REMOVED Requirements

### Requirement: Privacy policy entry is a placeholder
**Reason**: The privacy policy page now exists, so the entry is no longer an unavailable placeholder that opens nothing.
**Migration**: Replaced by "Privacy policy entry opens the privacy policy page". No stored data is affected.

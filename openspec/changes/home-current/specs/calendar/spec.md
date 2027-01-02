# Spec Delta

## MODIFIED Requirements

### Requirement: The missed-sessions prompt resolves missed sessions without blocking
A prompt component SHALL show, per program with pending missed sessions, how many sessions were missed and offer Push (when allowed, with scope), Skip and Pick up the slack. It SHALL never block other actions. The Calendar tab SHALL show it above the calendar, and Home SHALL show the same prompt on its next workout card, placed as `home-dashboard` defines.

#### Scenario: Prompt shown on the calendar
- **GIVEN** "Strength" has two pending missed sessions
- **WHEN** the Calendar tab is shown
- **THEN** a prompt above the calendar says two "Strength" sessions were missed and offers Skip and Pick up the slack

#### Scenario: Prompt disappears when resolved
- **GIVEN** the prompt is shown for "Strength"
- **WHEN** the user chooses Skip
- **THEN** the prompt for "Strength" is gone and an undo snackbar is shown

#### Scenario: Prompt does not block
- **GIVEN** the prompt is shown
- **WHEN** the user taps a future session instead
- **THEN** its preview opens and the prompt stays until resolved

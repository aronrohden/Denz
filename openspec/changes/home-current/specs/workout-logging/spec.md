# Spec Delta

## MODIFIED Requirements

### Requirement: Auto-finished workouts ask for review
An auto-finished workout SHALL show "Auto-finished: N exercises marked skipped – review", where N counts exercises that had a set skipped by the auto-finish. The note SHALL show on its log detail, on its summary and on Home (see `home-dashboard`) until the user reviews or dismisses it. That state SHALL sync. Correcting the log SHALL follow the past-workout edit rules.

#### Scenario: Review note
- **GIVEN** a workout auto-finished with pending sets in 2 exercises
- **WHEN** the user opens Home
- **THEN** Home shows "Auto-finished: 2 exercises marked skipped – review"
- **AND** its Review action opens that workout's log detail

#### Scenario: Dismissed on one device
- **GIVEN** the user dismissed the review note on the phone
- **WHEN** the tablet syncs
- **THEN** the tablet no longer shows the note

#### Scenario: Nothing skipped
- **GIVEN** a workout auto-finished with no pending sets left
- **WHEN** Home is shown
- **THEN** no review note is shown

## REMOVED Requirements

### Requirement: Interim Home entry
**Reason**: It was specified only until `home-current` replaced it.
**Migration**: None for users' data. `home-dashboard` now specifies Resume (active workout card), Start empty workout (pinned on Home) and the auto-finish review note.

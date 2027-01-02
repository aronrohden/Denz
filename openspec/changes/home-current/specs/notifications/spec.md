# Spec Delta

## MODIFIED Requirements

### Requirement: Tapping a notification opens the matching screen
Tapping a notification SHALL open Denz at:
- the workout screen for the pinned card and Cooldown finished;
- the session preview for a reminder or pin before start about one session;
- Plan > Calendar on today for a reminder about several sessions (assumed);
- Plan > Calendar with the missed-sessions prompt for Missed sessions, also now that Home shows the prompt.

#### Scenario: Pinned card tap
- **GIVEN** the pinned card is shown
- **WHEN** the user taps it
- **THEN** the workout screen opens at the current set

#### Scenario: Reminder tap
- **GIVEN** the reminder "Push · 18:00" is shown
- **WHEN** the user taps it
- **THEN** the session preview of "Push" opens with Start

#### Scenario: Missed tap
- **GIVEN** a Missed sessions notification is shown
- **WHEN** the user taps it
- **THEN** Plan > Calendar opens with the missed-sessions prompt for that program
- **AND** Home is not opened, although it shows the same prompt

#### Scenario: Target gone
- **GIVEN** a reminder for "Push" is shown and "Push" was deleted from the program on another device
- **WHEN** the user taps it
- **THEN** Plan > Calendar opens on today and no error is shown

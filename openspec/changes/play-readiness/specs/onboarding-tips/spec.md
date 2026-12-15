# Spec Delta

## Purpose

Helps users discover advanced features through short, one-time contextual tips that never block or interrupt, such as "Tip: tap a set to customise it".

## ADDED Requirements

### Requirement: A tip is shown in context at most once
Each tip SHALL belong to one screen and one feature on it, and SHALL appear only when that feature is visible. Once a tip has been shown, it SHALL NOT be shown again on this device unless tips are reset.

#### Scenario: First time the feature is visible
- **GIVEN** the "tap a set to customise it" tip has never been shown
- **WHEN** the user opens a session screen with at least one exercise block in the program editor
- **THEN** the tip "Tip: tap a set to customise it" is shown next to the exercise blocks

#### Scenario: Feature not visible
- **GIVEN** the "tap a set to customise it" tip has never been shown
- **WHEN** the user opens a session screen with no exercise blocks
- **THEN** that tip is not shown

#### Scenario: Shown before
- **GIVEN** a tip has been shown once
- **WHEN** its screen is shown again, also after a restart
- **THEN** the tip is not shown

### Requirement: At most one tip per screen visit
At most one tip SHALL be shown during one visit to a screen. When several tips are eligible, the first in the catalogue order SHALL be shown and the others SHALL wait for later visits.

#### Scenario: Two eligible tips
- **GIVEN** two tips are eligible on the same screen
- **WHEN** the user opens that screen
- **THEN** only the first tip in catalogue order is shown

#### Scenario: Next visit
- **GIVEN** the first tip was shown on an earlier visit
- **WHEN** the user opens the screen again and the second tip is eligible
- **THEN** the second tip is shown

### Requirement: Tips never block
A tip SHALL be inline content that covers no other content or action, SHALL NOT take focus or open a dialog, and SHALL NOT delay any screen. Every action on the screen SHALL work while a tip is shown.

#### Scenario: Using the screen with a tip
- **GIVEN** a tip is shown
- **WHEN** the user taps any action or item on the screen
- **THEN** the action happens at once, without dismissing the tip first

#### Scenario: Pinned actions stay reachable
- **GIVEN** a tip is shown on a screen with pinned actions
- **WHEN** the screen is shown at 200% font scale
- **THEN** the pinned actions stay visible and the tip text is not clipped

### Requirement: Tips can be dismissed
Every tip SHALL have a dismiss action. Dismissing a tip or performing the action the tip describes SHALL remove it from the screen at once.

#### Scenario: Dismiss
- **GIVEN** a tip is shown
- **WHEN** the user taps its dismiss action
- **THEN** the tip disappears and the content moves up without a jump in scroll position

#### Scenario: Performing the hinted action
- **GIVEN** "Tip: tap a set to customise it" is shown
- **WHEN** the user taps a block's set summary
- **THEN** the tip disappears and the sets open for editing as the program editor defines (inline for equal sets, the block editor for customised sets)

### Requirement: No tips during a workout or next to the health notice
Tips SHALL NOT be shown on the active workout screen. On a screen where the health notice is shown, no tip SHALL be shown during that visit.

#### Scenario: Active workout screen
- **GIVEN** a workout is in progress
- **WHEN** the workout screen is shown
- **THEN** no tip is shown

#### Scenario: Health notice on Home
- **GIVEN** the health notice is shown on Home
- **WHEN** a Home tip would be eligible
- **THEN** no tip is shown on Home during that visit

### Requirement: Tips work offline and stay on the device
Tips and their shown state SHALL work without network and while signed out. The shown state SHALL be kept on the device across restarts and SHALL NOT sync to other devices.

#### Scenario: Offline and signed out
- **GIVEN** the device has no network and the user is signed out
- **WHEN** a tip becomes eligible
- **THEN** the tip is shown and its shown state is kept

#### Scenario: Another device
- **GIVEN** a tip was shown on the phone
- **WHEN** the same user opens that screen on the tablet for the first time
- **THEN** the tip is shown on the tablet

### Requirement: Tips can be reset
Settings SHALL offer "Show tips again". Using it SHALL make every tip eligible again and SHALL show a short confirmation message.

#### Scenario: Reset tips
- **GIVEN** all tips have been shown
- **WHEN** the user taps "Show tips again" in Settings
- **THEN** a message confirms that tips will show again
- **AND** each tip is shown again the next time its feature is visible

### Requirement: Tips are accessible and come from string resources
Tip text and the dismiss label SHALL come from string resources. TalkBack SHALL read a tip as part of the screen content without interrupting the current announcement, and the dismiss action SHALL have a label and a touch target of at least 48 dp.

#### Scenario: TalkBack
- **GIVEN** TalkBack is on
- **WHEN** a tip appears
- **THEN** TalkBack reads the tip text when the user reaches it, and the dismiss action is announced as "Dismiss tip"

### Requirement: Initial tip catalogue
The app SHALL ship these tips, in this order: "Tip: tap a set to customise it" in the program editor's session screen; "Tip: tap an icon for details, long-press for its name" on the first screen that shows a status pill; and, on phones only, "Tip: swipe to switch between Current and Progress" on Home's Current view. On Home, a tip SHALL appear below the workout cards and SHALL never push the active workout card or today's workout cards down.

#### Scenario: Home tip placement
- **GIVEN** the swipe tip is eligible on a phone and a workout card is shown on Home's Current view
- **WHEN** the tip is shown
- **THEN** it appears below the workout cards and the workout cards keep their position

#### Scenario: Pill tip
- **GIVEN** the pill tip has never been shown
- **WHEN** a screen shows a status pill for the first time
- **THEN** "Tip: tap an icon for details, long-press for its name" is shown on that screen

#### Scenario: Home swipe tip on a tablet
- **GIVEN** the app runs on a tablet where Current and Progress are side by side
- **WHEN** Home is shown
- **THEN** the swipe tip is not shown

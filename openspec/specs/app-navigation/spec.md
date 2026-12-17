# app-navigation Specification

## Purpose

Defines how a user enters Denz and moves around it: launch and splash hand-off, the Home/Plan/Profile top-level destinations with an adaptive bottom bar or rail, the Settings entry, back and predictive back, screen transitions, system bar and inset handling, and bars that hide on scroll. Every later feature screen plugs into this navigation.

## Requirements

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
- **AND** the next frame after the splash shows Home with its title and placeholder content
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
The app SHALL have exactly three top-level destinations, in this order: Home, Plan and Profile. Each SHALL have an icon and a text label from string resources. Each SHALL open a placeholder screen with a top app bar showing the destination name and scrollable placeholder content. Home SHALL be the start destination.

#### Scenario: Navigation items shown in order
- **WHEN** the app shows any top-level destination
- **THEN** the navigation shows Home, Plan and Profile in that order, each with an icon and a label
- **AND** the current destination's item is marked as selected

#### Scenario: Switching to another destination
- **GIVEN** Home is shown
- **WHEN** the user selects Plan
- **THEN** the Plan placeholder screen is shown with the title "Plan"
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

### Requirement: Navigation adapts to window width
The app SHALL show a bottom navigation bar when the window is narrower than 600 dp and a navigation rail at the start edge when the window is 600 dp or wider (assumed: medium width, such as phone landscape or tablet split screen, uses the rail). The rail SHALL group its destinations and centre the group vertically within the rail's height. Changing the window width SHALL switch between bar and rail and keep the current destination and its state.

#### Scenario: Phone in portrait
- **GIVEN** a phone window narrower than 600 dp
- **WHEN** a top-level destination is shown
- **THEN** a bottom navigation bar with Home, Plan and Profile is shown
- **AND** no navigation rail is shown

#### Scenario: Tablet
- **GIVEN** a tablet window at least 600 dp wide, in portrait or landscape
- **WHEN** a top-level destination is shown
- **THEN** a navigation rail with Home, Plan and Profile is shown at the start edge
- **AND** no bottom navigation bar is shown

#### Scenario: Rail destinations are centred vertically
- **GIVEN** a tablet window at least 600 dp wide showing the navigation rail
- **WHEN** a top-level destination is shown
- **THEN** the Home, Plan and Profile destinations form one group in their usual order
- **AND** the vertical centre of that group is within 8 dp of the vertical centre of the rail

#### Scenario: Rail stays centred when the window height changes
- **GIVEN** the rail is shown in a window 840 dp wide
- **WHEN** the window height changes, for example by rotating the tablet or entering split screen
- **THEN** the group of destinations is centred in the new rail height

#### Scenario: Rail destinations stay reachable at the largest font size
- **GIVEN** the system font scale is 200% and the rail is shown in a tablet window at least 600 dp wide and at least 262 dp high
- **WHEN** a top-level destination is shown
- **THEN** every rail destination is fully visible and can be selected

#### Scenario: Window resized across the breakpoint
- **GIVEN** Plan is shown in a window 840 dp wide with the rail
- **WHEN** the window is resized to 400 dp wide, for example by entering split screen
- **THEN** the bottom navigation bar replaces the rail
- **AND** Plan stays selected and its scroll position is kept

### Requirement: Destination state is preserved
Each top-level destination SHALL keep its own back stack and UI state (such as scroll position) when the user switches to another destination and back. State SHALL also survive configuration changes (rotation, theme change, font scale change, locale change) and process death.

#### Scenario: Scroll position kept across destination switches
- **GIVEN** the user has scrolled Plan's placeholder content halfway down
- **WHEN** the user selects Home and then Plan again
- **THEN** Plan shows the same scroll position as before

#### Scenario: Rotation keeps the open screen
- **GIVEN** Settings is open on top of Profile
- **WHEN** the device is rotated
- **THEN** Settings is still shown and back still returns to Profile

#### Scenario: Process death restores navigation
- **GIVEN** the user had Settings open on top of Profile
- **AND** the system killed the app process in the background
- **WHEN** the user returns to the app from recents
- **THEN** Settings is shown with Profile selected
- **AND** back returns to Profile

### Requirement: Settings is reached from Profile
The Profile top app bar SHALL contain a gear action, labelled "Settings" for TalkBack and in its long-press tooltip, that opens the Settings screen. Settings SHALL be a placeholder screen with the title "Settings" and an up/back action. While Settings is open, Profile SHALL remain the selected top-level destination (assumed: the bar or rail stays visible).

#### Scenario: Open Settings
- **GIVEN** Profile is shown
- **WHEN** the user taps the gear action in the top app bar
- **THEN** the Settings screen is shown with the title "Settings"
- **AND** Profile stays selected in the navigation

#### Scenario: Leave Settings with the up action
- **GIVEN** Settings is open
- **WHEN** the user taps the up action
- **THEN** Profile is shown

#### Scenario: Gear only on Profile
- **WHEN** Home or Plan is shown
- **THEN** their top app bars do not contain the Settings gear

### Requirement: System back follows the navigation hierarchy
System back (button or gesture) SHALL close the current nested screen first. From the root screen of Plan or Profile, back SHALL go to Home. From Home's root, back SHALL leave the app using the platform's default behaviour.

#### Scenario: Back from a nested screen
- **GIVEN** Settings is open on top of Profile
- **WHEN** the user presses system back
- **THEN** Profile is shown

#### Scenario: Back from a non-start destination
- **GIVEN** Plan's root screen is shown and the user came there from Home
- **WHEN** the user presses system back
- **THEN** Home is shown and selected

#### Scenario: Back from Home
- **GIVEN** Home's root screen is shown
- **WHEN** the user presses system back
- **THEN** the app moves to the background, following the platform's default back-to-home behaviour

### Requirement: Predictive back previews the destination
On every in-app back navigation, the app SHALL support predictive back. During the back gesture it SHALL show a preview of the screen that back leads to, using the shared motion system. Cancelling the gesture SHALL return to the current screen unchanged. From Home's root, the system back-to-home preview SHALL be shown.

#### Scenario: Back gesture preview
- **GIVEN** Settings is open and gesture navigation is enabled
- **WHEN** the user starts a back swipe and holds it partway
- **THEN** the current screen moves and scales with the gesture and Profile is visible behind it

#### Scenario: Cancelled back gesture
- **GIVEN** a back gesture preview from Settings is in progress
- **WHEN** the user releases the gesture without committing
- **THEN** Settings returns to its full position with its state unchanged

#### Scenario: Back-to-home preview from Home
- **GIVEN** Home's root screen is shown and gesture navigation is enabled
- **WHEN** the user starts a back swipe
- **THEN** the system back-to-home animation preview is shown

### Requirement: Shared motion system for screen transitions
All screen transitions SHALL use one shared motion system. Forward and back navigation use a short combined fade and slide. Switching top-level destinations uses a short fade without sliding. Each transition SHALL finish within 300 ms. With system animations turned off, transitions SHALL complete without animation.

#### Scenario: Forward navigation transition
- **GIVEN** Profile is shown
- **WHEN** the user opens Settings
- **THEN** Settings enters with a fade and slide that finishes within 300 ms

#### Scenario: Top-level switch transition
- **GIVEN** Home is shown
- **WHEN** the user selects Profile
- **THEN** Profile appears with a fade that finishes within 300 ms
- **BUT** no sliding animation is used

#### Scenario: Animations disabled
- **GIVEN** the system "Remove animations" accessibility setting is on
- **WHEN** the user navigates between any two screens
- **THEN** the new screen is shown without a transition animation

### Requirement: Content respects system bars and cutouts
The app SHALL draw edge-to-edge, with backgrounds extending behind the system bars, and SHALL NOT place content or touch targets under the status bar, navigation bar or display cutout. This applies with both 3-button and gesture navigation, in portrait and landscape. System bar icons SHALL be legible on the current theme.

#### Scenario: Gesture navigation
- **GIVEN** gesture navigation is enabled on a phone
- **WHEN** any screen is shown
- **THEN** no text, icon or touch target overlaps the status bar or the gesture handle area

#### Scenario: 3-button navigation
- **GIVEN** 3-button navigation is enabled on a phone
- **WHEN** any screen is shown, including the bottom navigation bar and pinned actions
- **THEN** nothing is hidden behind the system navigation buttons

#### Scenario: Landscape with side navigation buttons and cutout
- **GIVEN** a phone in landscape with 3-button navigation on the side and a display cutout
- **WHEN** any screen is shown
- **THEN** content and the navigation rail are inset from both the system navigation bar and the cutout

#### Scenario: System bar icon contrast
- **WHEN** the theme is light
- **THEN** status and navigation bar icons are dark
- **AND** in the dark theme they are light

### Requirement: Bars hide on scroll and come back right away
On a screen with scrollable content, the top app bar and the bottom navigation bar SHALL hide as the user scrolls content down and SHALL start reappearing on the first reverse scroll. While hidden, they SHALL also start reappearing when the user taps the content area, and the tap SHALL still reach whatever was tapped. They SHALL be fully shown at the top of the content and whenever a screen is opened or returned to. Pinned actions and the navigation rail SHALL never hide.

#### Scenario: Scroll down hides bars
- **GIVEN** Plan's placeholder content is longer than the screen on a phone
- **WHEN** the user scrolls the content down
- **THEN** the top app bar slides out of view as the content moves
- **AND** the bottom navigation bar slides out of view

#### Scenario: Reverse scroll shows bars immediately
- **GIVEN** the bars are hidden after scrolling down
- **WHEN** the user scrolls up by any amount
- **THEN** the bars start reappearing in the same gesture

#### Scenario: Screen tap shows hidden bars
- **GIVEN** the bars are hidden on Plan
- **WHEN** the user taps the content area
- **THEN** the top app bar and bottom navigation bar start reappearing immediately
- **AND** they end fully shown

#### Scenario: Tapping a control while bars are hidden
- **GIVEN** the bars are hidden on Home
- **WHEN** the user taps a status pill
- **THEN** the pill's detail opens
- **AND** the top app bar and bottom navigation bar start reappearing

#### Scenario: Content that does not scroll
- **GIVEN** a screen whose content fits on the screen
- **WHEN** the user drags on the content
- **THEN** the bars stay fully visible

#### Scenario: Rail and pinned actions never hide
- **GIVEN** a tablet window showing the navigation rail and a screen with pinned actions
- **WHEN** the user scrolls the content down
- **THEN** the rail and the pinned actions stay fully visible

#### Scenario: Bars stay visible for accessibility services
- **GIVEN** TalkBack or Switch Access is on (assumed)
- **WHEN** the user scrolls the content
- **THEN** the top app bar and the bottom navigation bar stay visible

#### Scenario: Accessibility service turned on while bars are hidden
- **GIVEN** the bars are hidden after scrolling down on Plan
- **WHEN** TalkBack or Switch Access is turned on
- **THEN** the top app bar and the bottom navigation bar are fully shown

#### Scenario: Navigation shows hidden bars again
- **GIVEN** the bars are hidden after scrolling down on Plan
- **WHEN** the user opens another screen or returns to Plan
- **THEN** the top app bar and the bottom navigation bar are fully shown

#### Scenario: Partly hidden top bar settles
- **GIVEN** the user stops scrolling while the top app bar is partly hidden
- **WHEN** the scroll comes to rest
- **THEN** the top app bar settles to fully shown or fully hidden, whichever is closer

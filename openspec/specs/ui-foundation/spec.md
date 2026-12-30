# ui-foundation Specification

## Purpose

Defines the Denz look and the shared interaction rules every screen follows: brand theme, pinned actions, icon detail levels and tooltips, undo instead of confirmation, swappable icons, regional formatting and number input, string resources, the accessibility baseline and the performance targets. Later features reuse these rules instead of inventing their own.

## Requirements

### Requirement: Brand colour schemes follow the system theme
The app SHALL use the brand light and dark colour schemes defined in branding.md, with the exact role values listed there. It SHALL switch between them to follow the system dark-theme setting while running. Wallpaper-based dynamic colour SHALL NOT be used on any Android version.

#### Scenario: Light scheme applied
- **GIVEN** the system theme is light
- **WHEN** any screen is shown
- **THEN** the background is Maui Mist #EDF4F5 and the primary colour is Fjord #606342

#### Scenario: Dark scheme applied
- **GIVEN** the system theme is dark
- **WHEN** any screen is shown
- **THEN** the background is #1A1D12 and the primary colour is Organza #B8CDC0

#### Scenario: Theme switches while running
- **GIVEN** a screen is shown in the light scheme
- **WHEN** the user turns on system dark theme
- **THEN** the screen redraws in the dark scheme without restarting and keeps its state

#### Scenario: Dynamic colour ignored
- **GIVEN** a device whose wallpaper colours would produce a different dynamic palette
- **WHEN** the app is shown
- **THEN** colours match the brand scheme exactly
- **BUT** no wallpaper-derived colour appears

### Requirement: Colour pairs meet contrast thresholds
In both schemes, every foreground role paired with its background role (on* with its base role and its container) SHALL meet WCAG 2.2 contrast: at least 4.5:1 for body text pairs and at least 3:1 for large text and non-text UI pairs such as outline on surface, icons and progress fills.

#### Scenario: Text pairs pass
- **WHEN** contrast is measured for every on* and container pair in the light and dark schemes
- **THEN** each text pair is at least 4.5:1

#### Scenario: Non-text pairs pass
- **WHEN** contrast is measured for outline on surface and for primary on surfaceContainerHighest in both schemes
- **THEN** each is at least 3:1

#### Scenario: A failing colour change is caught
- **GIVEN** a role value is changed so that its pair falls below its threshold
- **WHEN** the automated checks run
- **THEN** the checks fail and name the failing pair and scheme

### Requirement: Brand typography with offline fallback
Display and headline text SHALL use Fraunces, and body and label text SHALL use Inter. Numeric values SHALL use tabular figures so digits line up. When the brand fonts cannot be downloaded, for example on a first launch offline, text SHALL render at once in a bundled copy of the same families, with no invisible text and no blocking.

#### Scenario: Brand fonts shown
- **GIVEN** the brand fonts are available
- **WHEN** a screen with a headline and body text is shown
- **THEN** the headline is in Fraunces and the body in Inter

#### Scenario: Tabular numbers
- **WHEN** the values "111.1" and "888.8" are shown on top of each other in a numeric style
- **THEN** their digits line up in columns

#### Scenario: First launch offline
- **GIVEN** the device has never downloaded the brand fonts and has no network
- **WHEN** the app is launched
- **THEN** all text is visible in the first Home frame using the bundled fonts

### Requirement: Brand shapes
Components SHALL use the brand corner sizes: extra small 6 dp, small 10 dp, medium 16 dp, large 24 dp and extra large 32 dp. Buttons and chips SHALL be pill-shaped (fully rounded ends).

#### Scenario: Shape scale applied
- **WHEN** a card, a bottom sheet and a button are shown
- **THEN** the card uses the medium 16 dp corners, the sheet's top corners use extra large 32 dp, and the button has fully rounded ends

### Requirement: Fitness meaning colours never stand alone
The app SHALL provide the branding.md fitness meanings: progress on track, personal record (gold #8A6A1F light / #D9B45A dark), goal achieved (secondary) and missed or over limit (error). Each SHALL always be shown together with an icon or text, so the meaning never depends on colour alone.

#### Scenario: Personal record indicator
- **WHEN** a personal-record indicator is shown in the light theme
- **THEN** it uses gold #8A6A1F together with a record icon and a TalkBack description

#### Scenario: Greyscale display
- **GIVEN** the system colour correction is set to greyscale
- **WHEN** indicators for goal achieved and missed are shown side by side
- **THEN** they can still be told apart by their icons

### Requirement: Primary actions are pinned in the thumb zone
A screen's primary actions SHALL sit in a bottom action area above the navigation bar and system bars. It SHALL never scroll away, hide on scroll or be covered by the on-screen keyboard. Secondary and rare actions SHALL sit in the top app bar, with any beyond the visible slots in its overflow menu. Scrolled content SHALL NOT end hidden behind the action area.

#### Scenario: Primary action stays reachable
- **GIVEN** a screen with a pinned primary action and content longer than the screen
- **WHEN** the user scrolls to the end of the content
- **THEN** the primary action stays visible at the bottom
- **AND** the last content item can be scrolled fully above the action area

#### Scenario: Keyboard open
- **GIVEN** a screen with a pinned primary action and a text field
- **WHEN** the on-screen keyboard opens for the text field
- **THEN** the pinned action is shown directly above the keyboard

#### Scenario: Secondary actions overflow
- **GIVEN** a screen with more secondary actions than the top app bar's visible slots
- **WHEN** the screen is shown
- **THEN** the extra actions are listed in the overflow menu, each with a text label

#### Scenario: Tablet placement
- **GIVEN** a tablet window with the navigation rail
- **WHEN** a screen with a pinned primary action is shown
- **THEN** the action sits at the bottom of the content area, not under the rail

### Requirement: Icon detail levels and tooltips
Status icons and pills SHALL follow three levels. Level 1 is the inline icon or pill. Level 2 is reached by tapping it: a rich tooltip with a title, a short reason and up to two actions, or a bottom sheet when more actions or longer text are needed (assumed). Long-pressing an icon or pill SHALL show a plain tooltip with its name. Level 3 is a full screen for rare deep detail.

#### Scenario: Tap opens a rich tooltip
- **GIVEN** a row shows a status pill that has a reason and one action
- **WHEN** the user taps the pill
- **THEN** a rich tooltip appears anchored to the pill with the title, the reason and the action

#### Scenario: Tap opens a sheet for larger detail
- **GIVEN** a pill whose detail has more than two actions
- **WHEN** the user taps the pill
- **THEN** a bottom sheet opens with the reason and all actions

#### Scenario: Long-press shows the name
- **GIVEN** an icon-only action or pill
- **WHEN** the user long-presses it
- **THEN** a plain tooltip shows the icon's name

#### Scenario: Dismissing detail
- **GIVEN** a rich tooltip or sheet is open
- **WHEN** the user taps outside it or presses back
- **THEN** it closes and the screen beneath is unchanged
- **BUT** no action is triggered

#### Scenario: Several indicators on one row
- **GIVEN** a row has more indicators than fit in its space
- **WHEN** the row is shown
- **THEN** the visible indicators are followed by one "+N" pill, and tapping it lists all indicators (assumed)

### Requirement: Undo replaces confirmation dialogs
A reversible action SHALL take effect at once without an "are you sure?" dialog. The app SHALL show a snackbar naming the action, with an Undo action, for about 10 seconds (assumed). Undo SHALL restore the exact previous state. A new undoable action SHALL replace the current snackbar and keep the earlier action. The snackbar SHALL NOT cover pinned actions or the navigation bar.

#### Scenario: Undo restores
- **GIVEN** the user performed an undoable action on a placeholder item
- **WHEN** the user taps Undo in the snackbar
- **THEN** the item is back in its exact previous state and position

#### Scenario: Snackbar times out
- **GIVEN** an undo snackbar is shown
- **WHEN** about 10 seconds pass without the user tapping Undo
- **THEN** the snackbar disappears and the action stays done

#### Scenario: Second action replaces the first snackbar
- **GIVEN** an undo snackbar for action A is shown
- **WHEN** the user performs undoable action B
- **THEN** the snackbar for B replaces the one for A
- **AND** action A stays done

#### Scenario: Snackbar placement
- **GIVEN** a screen with a pinned primary action and a bottom navigation bar
- **WHEN** an undo snackbar is shown
- **THEN** it appears above the pinned action area and does not cover it

### Requirement: Placeholder screens demonstrate the shared patterns
Until their features replace them, the Home placeholder SHALL demonstrate the shared patterns for the owner checkpoint (assumed): scrollable sample rows with a status pill (tap and long-press detail), a pinned primary action, top-bar secondary actions with overflow, and an undoable remove of a sample row. Sample content SHALL be clearly labelled as a placeholder and SHALL NOT be stored.

#### Scenario: Sample row removal with undo
- **GIVEN** the Home placeholder shows sample rows
- **WHEN** the user removes a sample row
- **THEN** the row disappears and an undo snackbar is shown

#### Scenario: Sample content is not kept
- **GIVEN** the user removed a sample row
- **WHEN** the app process is restarted
- **THEN** the Home placeholder shows its original sample rows again

### Requirement: Icons are swappable resources
Every icon the app shows SHALL come from the app's own drawable resources. It SHALL use the Material Symbols set at first, and SHALL NOT be fetched from the network or a bundled icon-font library. Each meaning SHALL map to one named icon resource, so replacing that resource file changes the icon everywhere it appears.

#### Scenario: Replacing an icon resource
- **GIVEN** the Settings gear is shown through its named icon resource
- **WHEN** that resource file is replaced with a different drawing and the app is rebuilt
- **THEN** the new drawing appears everywhere the Settings icon is used, with no other changes

#### Scenario: Icons offline
- **GIVEN** the device has no network
- **WHEN** any screen is shown
- **THEN** every icon is drawn

### Requirement: Numbers are formatted for the system region
Numbers shown to the user SHALL use the system region's decimal and grouping separators. They SHALL show at most the fraction digits the value type allows and trim trailing zeros (assumed: 2 digits by default), and SHALL use the region's minus sign. Formatting SHALL update when the region changes, without a restart.

#### Scenario: Danish region
- **GIVEN** the region is da-DK
- **WHEN** the value 10000 with two fraction digits allowed is shown
- **THEN** it reads "10.000"
- **AND** the value 10000.5 reads "10.000,5"

#### Scenario: US region
- **GIVEN** the region is en-US
- **WHEN** the value 10000.5 is shown
- **THEN** it reads "10,000.5"

#### Scenario: Region changed while running
- **GIVEN** a formatted value is shown in en-US
- **WHEN** the user changes the system region to da-DK and returns to the app
- **THEN** the value is shown with Danish separators

#### Scenario: Negative and zero values
- **GIVEN** the region is da-DK
- **WHEN** the values -2.5 and 0 are shown
- **THEN** they read "-2,5" and "0"

### Requirement: Decimal input accepts the region separator
Numeric input SHALL accept the region's decimal separator. When the region uses a comma, a dot SHALL also be accepted as the decimal separator, because some keyboards offer only a dot (assumed). Input SHALL reject grouping separators, more than one decimal separator, letters, empty input, values outside the field's range and too many fraction digits. Leading and trailing spaces SHALL be ignored.

#### Scenario: Danish comma input
- **GIVEN** the region is da-DK
- **WHEN** the user enters "62,5" in a weight field
- **THEN** the value 62.5 is accepted

#### Scenario: Danish dot input
- **GIVEN** the region is da-DK
- **WHEN** the user enters "62.5"
- **THEN** the value 62.5 is accepted and shown back as "62,5"

#### Scenario: US input
- **GIVEN** the region is en-US
- **WHEN** the user enters "62.5"
- **THEN** the value 62.5 is accepted

#### Scenario: US comma rejected
- **GIVEN** the region is en-US
- **WHEN** the user enters "62,5"
- **THEN** the input is rejected with an inline error message
- **BUT** no value is committed

#### Scenario: Malformed input
- **WHEN** the user enters "1,2,3", "abc", "" or "1.000,5"
- **THEN** each is rejected with an inline error message and the app keeps running

#### Scenario: Out of range or too precise
- **GIVEN** a field that allows 0 to 999 with at most 2 fraction digits
- **WHEN** the user enters "1000" or "2.555"
- **THEN** the input is rejected with a message stating the allowed range or precision

#### Scenario: Surrounding spaces
- **WHEN** the user enters " 80 "
- **THEN** the value 80 is accepted

#### Scenario: Dot in a comma region is always a decimal separator
- **GIVEN** the region is da-DK
- **WHEN** the user enters "10.000"
- **THEN** the value 10 is accepted and shown back as "10" (assumed: a dot is never read as a grouping separator)

### Requirement: Decimal input rejects oversized text
Numeric input longer than 32 characters, counted before surrounding spaces are trimmed, SHALL be rejected with an inline error stating that the value is too long, and no value SHALL be committed.

#### Scenario: Input exceeds the length limit
- **GIVEN** a numeric input field
- **WHEN** the user enters a 33-character value
- **THEN** the input is rejected with an inline error stating that the value is too long
- **AND** no value is committed

#### Scenario: Input at the length limit
- **GIVEN** a field that allows at most 30 fraction digits
- **WHEN** the user enters a valid 32-character value
- **THEN** the value is accepted

#### Scenario: Spaces count toward the length limit
- **GIVEN** a numeric input field
- **WHEN** the user enters "80" surrounded by spaces to a total of 33 characters
- **THEN** the input is rejected as too long
- **AND** no value is committed

### Requirement: Dates, times and first day of week follow the region
Dates SHALL be shown in the system region's format. Times SHALL use 12-hour or 24-hour format following the device's 24-hour setting. The first day of the week SHALL follow the region, or the user's Android regional preference for the first day of week when one is set. Date logic SHALL use the device's current time zone.

#### Scenario: Danish date and time
- **GIVEN** the region is da-DK and the device uses 24-hour time
- **WHEN** 15 December 2026 at 18:30 is shown
- **THEN** the date is in Danish format with the day before the month
- **AND** the time reads "18.30", the Danish 24-hour format

#### Scenario: US date and time
- **GIVEN** the region is en-US and the device uses 12-hour time
- **WHEN** 15 December 2026 at 18:30 is shown
- **THEN** the date has the month before the day and the time reads "6:30 PM"

#### Scenario: 24-hour setting overrides the region default
- **GIVEN** the region is en-US and the device 24-hour setting is on
- **WHEN** 18:30 is shown
- **THEN** it reads "18:30"

#### Scenario: First day of week
- **WHEN** the first day of the week is asked for in da-DK
- **THEN** it is Monday
- **AND** in en-US it is Sunday

#### Scenario: Regional preference override
- **GIVEN** the region is en-US and the user's Android regional preference sets Monday as first day of week
- **WHEN** the first day of the week is asked for
- **THEN** it is Monday

### Requirement: Region-neutral value form
The app SHALL provide a region-neutral form of values for data leaving the device, such as export files. Numbers use a dot decimal separator with no grouping, and dates and instants use ISO-8601. The output SHALL be identical whatever the system region is, and reading it back SHALL give the original value.

#### Scenario: Neutral form in Danish region
- **GIVEN** the region is da-DK
- **WHEN** the value 10000.5 and the date 15 December 2026 are written in neutral form
- **THEN** they read "10000.5" and "2026-12-15"

#### Scenario: Round trip
- **WHEN** a value is written in neutral form under en-US and read back under da-DK
- **THEN** the same value results

#### Scenario: Invalid neutral input
- **WHEN** neutral input "10,5" or "15-12-2026" is read
- **THEN** it is rejected as invalid

### Requirement: All user-facing text comes from string resources
Every user-facing text, including content descriptions, tooltips and snackbar messages, SHALL come from string resources. English SHALL be the only and default language. On a device set to any other language, the app SHALL show English text. Plurals and placeholders SHALL use resource formatting.

#### Scenario: Other device language
- **GIVEN** the device language is Danish
- **WHEN** any screen is shown
- **THEN** all text is in English

#### Scenario: Hard-coded text is caught
- **GIVEN** a user-facing text literal is added outside string resources
- **WHEN** the automated checks run
- **THEN** the checks fail and name the location

### Requirement: Accessibility baseline
Every screen SHALL meet this baseline in light and dark, on phone and tablet:
- every icon, pill, image and navigation item has a TalkBack description
- touch targets are at least 48 x 48 dp
- focus order follows the visual order
- status is never shown by colour alone
- text and non-text contrast meets the brand thresholds

#### Scenario: TalkBack navigation labels
- **GIVEN** TalkBack is on
- **WHEN** focus moves to each navigation item
- **THEN** TalkBack announces "Home", "Plan" or "Profile" with the selected state

#### Scenario: Icon-only action label
- **GIVEN** TalkBack is on
- **WHEN** focus moves to the Settings gear
- **THEN** TalkBack announces "Settings" as a button

#### Scenario: Pill detail with TalkBack
- **GIVEN** TalkBack is on and focus is on a status pill
- **WHEN** the user double-taps
- **THEN** the pill's detail opens and its reason and actions can be reached with TalkBack

#### Scenario: Touch targets
- **WHEN** automated accessibility checks run on every screen and shared component
- **THEN** no interactive element has a touch target smaller than 48 x 48 dp

#### Scenario: Automated checks catch a missing label
- **GIVEN** an icon is added without a description
- **WHEN** the automated accessibility checks run
- **THEN** they fail and identify the element

#### Scenario: Focus follows visual order
- **GIVEN** TalkBack is on
- **WHEN** the user moves accessibility focus through an interactive screen
- **THEN** controls receive focus in their visual reading order

### Requirement: Layouts hold from 85 to 200 percent font scale
At every system font scale from 85% up to 200%, every screen and shared component SHALL stay usable on phone and tablet. Text does not overlap or clip, all actions stay reachable, and text that must be shortened offers its full value through a tooltip or TalkBack.

#### Scenario: Largest font on a phone
- **GIVEN** the system font scale is 200% on a phone in portrait
- **WHEN** each top-level destination, Settings and the shared components are shown
- **THEN** no text overlaps other text or is clipped
- **AND** the navigation labels, pinned actions and top-bar actions stay reachable

#### Scenario: Largest font in landscape
- **GIVEN** the system font scale is 200% on a phone in landscape
- **WHEN** a screen with a pinned action is shown
- **THEN** the content area stays scrollable and the pinned action stays visible

#### Scenario: Smallest font scale remains usable
- **GIVEN** the system font scale is 85% on a phone or tablet
- **WHEN** each top-level destination, Settings and the shared components are shown
- **THEN** text does not overlap and every action remains reachable

### Requirement: Startup time target
Cold start to the first Home frame SHALL take at most 500 ms at the median on the reference device (Galaxy S25 Ultra) (assumed target), measured at the release performance gate on a release-optimised build with startup profiles applied. A run on the CI emulator has no absolute target: it reports the trend against the stored baseline.

#### Scenario: Startup benchmark
- **GIVEN** a release-optimised build with startup profiles
- **WHEN** the cold-start benchmark runs with at least 10 iterations
- **THEN** on the reference device the median time to the first Home frame is within the target

#### Scenario: Startup target missed
- **GIVEN** a reference-device result with a median cold start above 500 ms
- **WHEN** the result is compared with the targets
- **THEN** the comparison fails and names the measure, the result and the target

#### Scenario: Startup regression
- **GIVEN** a CI emulator run whose startup result is more than 10% slower than the stored baseline
- **WHEN** the run finishes
- **THEN** its summary names the measure with the result and the baseline

### Requirement: Smooth frames during navigation and scrolling
While the user switches destinations, opens and closes Settings, uses back and scrolls placeholder content, at least 95% of frames SHALL finish within the display's frame deadline, and the 99th-percentile frame SHALL take at most 50 ms (assumed targets). This is measured at the release performance gate on a release-optimised build on the reference device. A run on the CI emulator has no absolute frame targets: it reports the trend against the stored baseline.

#### Scenario: Frame timing benchmark
- **GIVEN** a release-optimised build
- **WHEN** the frame-timing benchmark runs the navigation and scrolling journey with at least 5 iterations on the reference device
- **THEN** at least 95% of frames finish within the frame deadline
- **AND** the 99th-percentile frame duration is at most 50 ms

#### Scenario: Frame timing regression
- **GIVEN** a CI emulator run whose 99th-percentile frame duration is worse than the stored baseline by more than 10%
- **WHEN** the run finishes
- **THEN** its summary names the measure with the result and the baseline

### Requirement: No disk or network work on the main thread
The app SHALL NOT read or write disk or network on the main thread. In debug builds, any such access SHALL be reported as a violation. The end-to-end smoke journey SHALL finish with zero violations.

#### Scenario: Smoke journey clean
- **GIVEN** a debug build with violation reporting enabled
- **WHEN** the smoke journey launches the app, visits Home, Plan, Profile and Settings and goes back
- **THEN** no main-thread disk or network violation is reported

#### Scenario: Violation detected
- **GIVEN** a debug build where code reads a file on the main thread
- **WHEN** that code runs
- **THEN** a violation is reported that names the access

### Requirement: Performance is measured only at the release performance gate
Startup, frame-timing and latency targets, in every capability, SHALL be measured at the release performance gate, together with timing bounds and startup-profile coverage. They SHALL NOT be measured on pull requests or on a schedule. A target that is not yet measured SHALL NOT block a merge.

#### Scenario: New screen without startup-profile rules
- **GIVEN** a pull request adds a screen that the committed startup profile does not cover
- **WHEN** the required checks run
- **THEN** no check fails because of the missing profile rules
- **AND** no benchmark, profile generation or timing bound runs

#### Scenario: Nightly run
- **WHEN** the nightly Android checks run
- **THEN** the sync property tests run with their larger number of histories
- **AND** a failure of them raises or updates an alert on the repository
- **BUT** no benchmark or profile generation runs

#### Scenario: Gate checks started by hand
- **WHEN** someone starts the performance checks by hand
- **THEN** the timing bounds and the startup-profile coverage are checked, and the run fails and names each one that is not met
- **AND** the startup profile is regenerated and the benchmarks run, with the results in the run's summary

#### Scenario: Timing bound added outside the gate
- **GIVEN** a change adds a unit test that measures elapsed time but is not marked as a timing test
- **WHEN** the required checks run
- **THEN** they fail and name the test

#### Scenario: Committed profile keeps shipping
- **GIVEN** the startup profile was not regenerated since the last gate
- **WHEN** a release build is made
- **THEN** it contains the committed startup profile

### Requirement: Cheap performance guards stay on every pull request
Checks that prevent whole classes of slowness without measuring time SHALL stay required on every pull request that runs the Android checks: no disk or network work on the main thread, stable UI state and shared components, and a release build with code optimisation and resource shrinking.

#### Scenario: Unstable UI state
- **GIVEN** a pull request makes a screen's UI state unstable for the UI framework
- **WHEN** the required checks run
- **THEN** they fail and name the class

#### Scenario: Release build broken by optimisation
- **GIVEN** a pull request with code that the optimised release build cannot process
- **WHEN** the required checks run
- **THEN** they fail

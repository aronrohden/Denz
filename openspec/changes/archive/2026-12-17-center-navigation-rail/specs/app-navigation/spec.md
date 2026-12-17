## MODIFIED Requirements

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

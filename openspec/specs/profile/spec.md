# profile Specification

## Purpose

Gives the user one place for who they are and where their data lives: a Profile screen with avatar and display name, an Account & sync section that shows the signed-out "Local only" state, and a Data section that later export and backup features fill.

## Requirements

### Requirement: Profile header shows avatar and display name
Profile SHALL show a header with an avatar and the local user's display name. With a name, the avatar SHALL show the name's first letter (assumed: first letter of the first word, upper-cased per the device locale) on a brand-coloured circle. Without a name, it SHALL show a generic person icon and the header text "Add your name".

#### Scenario: User with a name
- **GIVEN** the display name is "Aron Rohden"
- **WHEN** Profile is shown
- **THEN** the header shows "Aron Rohden" and an avatar with the letter "A"

#### Scenario: User without a name
- **GIVEN** the local user has no display name
- **WHEN** Profile is shown
- **THEN** the header shows a generic person avatar and "Add your name"

#### Scenario: Name starting with an emoji or symbol
- **GIVEN** the display name is "💪 Aron"
- **WHEN** Profile is shown
- **THEN** the avatar shows the generic person icon (assumed: only letters are used as the avatar initial)
- **AND** the header shows "💪 Aron"

#### Scenario: Long name
- **GIVEN** the display name has 40 Unicode code points
- **WHEN** Profile is shown on a phone at 200% font scale
- **THEN** the name wraps or is shortened without overlapping other content
- **AND** the full name is available to TalkBack

#### Scenario: Header with TalkBack
- **GIVEN** TalkBack is on
- **WHEN** focus moves to the Profile header
- **THEN** TalkBack announces the display name, or "Add your name", and that it can be edited
- **BUT** the avatar is not announced separately

### Requirement: Display name is edited from Profile
Tapping the Profile header or its edit action SHALL open a name editor showing the current name. Edits SHALL follow the display name rules, SHALL be saved as they are typed without a Save button, and SHALL show in the header as soon as the editor closes. The editor SHALL close with back, the keyboard's done action or a tap outside.

#### Scenario: Edit the name
- **GIVEN** the display name is "Aron"
- **WHEN** the user opens the name editor, changes the name to "Aron R" and presses back
- **THEN** Profile's header shows "Aron R"
- **AND** "Aron R" is still the name after the app restarts

#### Scenario: Invalid input in the editor
- **GIVEN** the name editor is open
- **WHEN** the user pastes a text containing a line break
- **THEN** an inline message explains the problem
- **AND** the header keeps the previously stored name

#### Scenario: Editing offline and signed out
- **GIVEN** the device is in airplane mode and the user is signed out
- **WHEN** the user edits the display name
- **THEN** the new name is kept and shown exactly as with network

#### Scenario: Editor survives rotation
- **GIVEN** the name editor is open with unsaved typing in progress
- **WHEN** the device is rotated
- **THEN** the editor is still open with the same text

### Requirement: Data section placeholder
Profile SHALL show a Data section below Account & sync with the text "Export and backup options will appear here" and no actions, until later changes add them.

#### Scenario: Data section shown
- **WHEN** Profile is shown
- **THEN** a Data section with its placeholder text is shown below the Account & sync section
- **BUT** it contains no buttons or links

### Requirement: Profile layout and state
Profile SHALL show, in order, the header, Account & sync and Data, scrolling as one column with the Settings gear in its top app bar. On windows at least 600 dp wide, the content width SHALL be capped and centred (assumed). Profile SHALL keep its scroll position across destination switches, configuration changes and process death, and SHALL be shown at once without a loading spinner.

#### Scenario: Section order
- **WHEN** Profile is shown
- **THEN** the header, Account & sync and Data appear in that order

#### Scenario: Profile on a tablet
- **GIVEN** a tablet window at least 600 dp wide
- **WHEN** Profile is shown
- **THEN** its content is a centred column of capped width next to the navigation rail

#### Scenario: Scroll position survives a destination switch
- **GIVEN** Profile is scrolled so Account & sync is at the top of the screen
- **WHEN** the user switches to Home and then returns to Profile
- **THEN** Account & sync remains at the same visible position

#### Scenario: Scroll position survives a configuration change
- **GIVEN** Profile is scrolled so Account & sync is at the top of the screen
- **WHEN** the device configuration changes
- **THEN** Account & sync remains at the same visible position

#### Scenario: Scroll position survives process death
- **GIVEN** Profile is scrolled so Account & sync is at the top of the screen
- **WHEN** the app process is killed and the user returns to Profile
- **THEN** Account & sync remains at the same visible position

#### Scenario: Name change elsewhere updates Profile
- **GIVEN** the user visited Profile and then switched to Home
- **WHEN** the display name is changed through the welcome sheet on Home and the user selects Profile again
- **THEN** Profile shows the new name without a reload action

### Requirement: Account & sync section offers sign-in while signed out
Profile SHALL show an Account & sync section. While the user is signed out, it SHALL show a "Local only" status with an icon and the text "Your data is stored only on this device", and an enabled Sign in button. The other states of this section are defined by the `authentication` capability. The status SHALL NOT rely on colour alone.

#### Scenario: Signed-out state
- **GIVEN** the user is signed out
- **WHEN** Profile is shown
- **THEN** the Account & sync section shows the "Local only" icon and text
- **AND** an enabled Sign in button without a "later version" text

#### Scenario: Showing Profile uses no network
- **GIVEN** the user is signed out
- **WHEN** Profile is shown and the user does not tap Sign in
- **THEN** no network is used

#### Scenario: TalkBack on Sign in
- **GIVEN** TalkBack is on and the user is signed out
- **WHEN** focus moves to the Sign in button
- **THEN** TalkBack announces "Sign in" as an enabled button

#### Scenario: Offline
- **GIVEN** the user is signed out and the device is in airplane mode
- **WHEN** Profile is shown
- **THEN** the Account & sync section shows the same "Local only" state as with network

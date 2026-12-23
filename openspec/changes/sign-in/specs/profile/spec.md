# Spec Delta

## REMOVED Requirements

### Requirement: Account & sync section shows the signed-out state
**Reason**: Sign-in now exists, so the disabled Sign in button, its "Sign-in arrives in a later version" text and the scenario for tapping it no longer apply.
**Migration**: Replaced by "Account & sync section offers sign-in while signed out" below. The signed-in, in-progress and "Sign in again" states are defined by the `authentication` capability.

## ADDED Requirements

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

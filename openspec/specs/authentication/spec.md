# authentication Specification

## Purpose

Lets a Denz user connect the app to a personal cloud account by signing in with an email address and a one-time passcode, decides safely which data survives the first sign-in, lets the user sign out with a clear choice about local data, and protects the Denz API so only the signed-in person can use it. Signed-out and offline use stay fully functional.

## Requirements

### Requirement: Sign-in starts from Profile
While the user is signed out, Profile's Account & sync section SHALL show the "Local only" status and an enabled Sign in button. This replaces the disabled placeholder. Tapping Sign in SHALL start sign-in. Sign-in SHALL NOT be offered anywhere else in the app, and the app SHALL never ask for sign-in on launch or in another flow (assumed).

#### Scenario: Sign in offered when signed out
- **GIVEN** the user is signed out
- **WHEN** Profile is shown
- **THEN** the Account & sync section shows "Local only" with its icon and text
- **AND** an enabled Sign in button

#### Scenario: Tapping Sign in
- **GIVEN** the user is signed out and the device is online
- **WHEN** the user taps Sign in
- **THEN** the sign-in page opens and asks for an email address

#### Scenario: No sign-in prompt elsewhere
- **GIVEN** the user is signed out
- **WHEN** the user launches the app and uses Home, Plan, Profile and Settings
- **THEN** no screen asks the user to sign in
- **BUT** the Sign in button in Profile stays available

#### Scenario: TalkBack on Sign in
- **GIVEN** TalkBack is on and the user is signed out
- **WHEN** focus moves to the Sign in button
- **THEN** TalkBack announces "Sign in" as an enabled button

### Requirement: Email and one-time passcode is the only sign-in method
Sign-in SHALL ask only for an email address and a one-time passcode sent to that address. It SHALL create the account on first use of an email address. It SHALL NOT offer a password, a social or work account, or a phone number. The app itself SHALL never show a field for the email or the passcode, and SHALL never see the passcode.

#### Scenario: New email address
- **GIVEN** no account exists for "aron@example.com"
- **WHEN** the user enters that address on the sign-in page and then the passcode received by email
- **THEN** an account is created and the user is signed in

#### Scenario: Existing email address
- **GIVEN** an account exists for "aron@example.com"
- **WHEN** the user enters that address and the passcode received by email
- **THEN** the user is signed in to the existing account

#### Scenario: Wrong passcode
- **GIVEN** the sign-in page asks for the passcode
- **WHEN** the user enters a wrong passcode
- **THEN** the sign-in page refuses it and lets the user try again or request a new code
- **AND** the app stays signed out until a correct passcode is entered

#### Scenario: No other method is offered
- **WHEN** the sign-in page is shown
- **THEN** it offers no password field, no social or work account button and no phone number option

### Requirement: Sign-in never blocks the app
While sign-in is in progress, Profile SHALL show an inline progress state in the Account & sync section, and every other part of the app SHALL stay usable. The user SHALL be able to cancel sign-in at any time by leaving the sign-in page. Local data SHALL NOT change until sign-in completes.

#### Scenario: Progress is shown inline
- **GIVEN** the user completed the passcode step
- **WHEN** the app finishes sign-in in the background
- **THEN** the Account & sync section shows "Signing in…" with a progress indicator
- **AND** the user can switch to Home and Plan and use them meanwhile

#### Scenario: User cancels on the sign-in page
- **GIVEN** the sign-in page is open
- **WHEN** the user presses back or closes the page
- **THEN** the app returns to Profile in the signed-out state
- **AND** no message about an error is shown
- **AND** local data is unchanged

#### Scenario: Rotation during sign-in
- **GIVEN** sign-in is in progress
- **WHEN** the device is rotated
- **THEN** the progress state is still shown and sign-in continues

### Requirement: Sign-in failures leave the device unchanged
When sign-in cannot complete, the app SHALL stay signed out, SHALL keep all local data unchanged, and SHALL show a short non-blocking message with a Try again action. Cases: no network when Sign in is tapped, the Denz cloud not answering within the sign-in time limit, old data still being removed when that limit passes, and any other sign-in error. Error details and tokens SHALL NOT be shown.

#### Scenario: Offline when tapping Sign in
- **GIVEN** the device is in airplane mode
- **WHEN** the user taps Sign in
- **THEN** no sign-in page opens
- **AND** a message says sign-in needs an internet connection
- **AND** the app stays signed out and fully usable

#### Scenario: Cloud does not answer
- **GIVEN** the user completed the passcode step
- **AND** the Denz cloud does not answer within the sign-in time limit
- **WHEN** the time limit passes
- **THEN** the app is signed out, with all local data unchanged
- **AND** a message offers Try again

#### Scenario: Try again after a cloud failure
- **GIVEN** sign-in failed because the Denz cloud did not answer
- **WHEN** the user taps Try again while the cloud is reachable
- **THEN** sign-in completes without asking for a new passcode (assumed)

#### Scenario: App closed during sign-in
- **GIVEN** sign-in is in progress and the first-sign-in decision is not made yet
- **WHEN** the app process is killed and the app is launched again
- **THEN** the app is signed out with all local data unchanged (assumed)

#### Scenario: Unexpected error
- **GIVEN** the sign-in service returns an unexpected error
- **WHEN** sign-in ends
- **THEN** the app shows a short generic message with Try again
- **BUT** the message contains no error codes, stack traces or token values

### Requirement: Local data is any user-created or user-changed record
For the first-sign-in decision, the device SHALL count as having local data when any user-owned record exists that the user created, changed or deleted. Records the app created automatically and the user never changed SHALL NOT count, such as the silently created local user with its default units. Device preferences such as theme and whether the welcome card was handled SHALL NOT count (assumed).

#### Scenario: Fresh install
- **GIVEN** the app was just installed and the user changed nothing
- **WHEN** local data is checked
- **THEN** the device has no local data

#### Scenario: Name was set
- **GIVEN** the user set a display name
- **WHEN** local data is checked
- **THEN** the device has local data

#### Scenario: Unit was changed and changed back
- **GIVEN** the user changed the weight unit to lb and back to kg
- **WHEN** local data is checked
- **THEN** the device has local data (assumed: any change counts, even if the value is back to its default)

#### Scenario: Only device preferences changed
- **GIVEN** the user only changed the theme and dismissed the welcome card
- **WHEN** local data is checked
- **THEN** the device has no local data

#### Scenario: Later features add records
- **GIVEN** a later feature stores records the user created
- **WHEN** local data is checked
- **THEN** those records count as local data
- **BUT** default content the app added automatically and the user never changed does not count

### Requirement: First sign-in without cloud data keeps the local user
When the signed-in account has no cloud data, the app SHALL make the device's local user the signed-in user without asking, whether or not local data exists, and SHALL keep all local data unchanged. This applies unless the local data was last used with a different account (see the requirement on other accounts).

#### Scenario: New account with local data
- **GIVEN** the device has local data, including the display name "Aron"
- **AND** the account has no cloud data
- **WHEN** sign-in completes
- **THEN** Profile shows the signed-in state
- **AND** the display name is still "Aron" and all other local data is unchanged

#### Scenario: New account on a fresh install
- **GIVEN** the device has no local data and the account has no cloud data
- **WHEN** sign-in completes
- **THEN** Profile shows the signed-in state without any prompt

### Requirement: First sign-in with cloud data and no local data uses the cloud data
When the signed-in account has cloud data and the device has no local data, the app SHALL use the cloud data without asking. The automatically created local records SHALL be replaced, so they never compete with the cloud data (assumed). Until cloud data can be downloaded (a later change), the app SHALL show default values.

#### Scenario: Second device
- **GIVEN** the account has cloud data
- **AND** the device has no local data
- **WHEN** sign-in completes
- **THEN** Profile shows the signed-in state without any prompt
- **AND** the device's automatically created local records are no longer used

#### Scenario: Something was changed while sign-in was finishing
- **GIVEN** the account has cloud data and the device had no local data when sign-in started
- **WHEN** the user sets a display name before sign-in completes
- **THEN** the name is not removed
- **AND** the cloud and local data conflict prompt is shown

### Requirement: Cloud and local data conflict asks the user
When the signed-in account has cloud data and the device has local data not last used with this same account, the app SHALL ask the user to choose "Use my cloud data (local data will be lost)" or "Stay signed out", with neither preselected. "Export local data first" SHALL NOT be shown: the prompt SHALL keep an empty place for it, filled later by `full-backup`. Dismissing the prompt SHALL count as "Stay signed out" (assumed).

#### Scenario: Choose cloud data
- **GIVEN** the account has cloud data and the device has local data
- **WHEN** the user chooses "Use my cloud data (local data will be lost)"
- **THEN** all local data on the device is removed
- **AND** the user is signed in

#### Scenario: Stay signed out
- **GIVEN** the prompt is shown
- **WHEN** the user chooses "Stay signed out"
- **THEN** the app is signed out and all local data is unchanged
- **AND** the next sign-in with the same account asks again

#### Scenario: Prompt dismissed
- **GIVEN** the prompt is shown
- **WHEN** the user presses back or taps outside it
- **THEN** the result is the same as "Stay signed out"

#### Scenario: Export option hidden
- **GIVEN** personal backup export does not exist in the app (before `full-backup`)
- **WHEN** the prompt is shown
- **THEN** it shows only "Use my cloud data (local data will be lost)" and "Stay signed out"
- **BUT** no disabled or greyed-out "Export local data first" option is shown

#### Scenario: Same account with cloud data and kept local data
- **GIVEN** the user signed out of account A and kept the data on the device
- **AND** account A has cloud data
- **WHEN** the user signs in with account A again
- **THEN** no prompt is shown and all local data is unchanged

#### Scenario: Prompt survives rotation
- **GIVEN** the prompt is shown
- **WHEN** the device is rotated
- **THEN** the prompt is still shown with the same options

#### Scenario: Prompt with TalkBack and large text
- **GIVEN** TalkBack is on and the font scale is 200%
- **WHEN** the prompt is shown
- **THEN** both options are reachable, fully readable and announced with their full text

### Requirement: Local data from another account is not handed over silently
When the device's local data was last used with a different account on this device, and the newly signed-in account has no cloud data, the app SHALL ask "Use this data with the new account?" with the options "Use it with this account" and "Stay signed out" (assumed wording) instead of keeping the data silently. Signing back in with the same account SHALL continue without a prompt.

#### Scenario: Different account on a shared device
- **GIVEN** the user signed out of account A and kept the data on the device
- **AND** account B has no cloud data
- **WHEN** someone signs in with account B
- **THEN** the app asks whether to use the data with this account
- **AND** nothing changes until an option is chosen

#### Scenario: Use it with the new account
- **GIVEN** the question about another account's data is shown
- **WHEN** the user chooses "Use it with this account"
- **THEN** the local user becomes account B's user with all local data unchanged

#### Scenario: Decline
- **GIVEN** the question about another account's data is shown
- **WHEN** the user chooses "Stay signed out" or dismisses it
- **THEN** the app is signed out and all local data is unchanged

#### Scenario: Same account signs back in
- **GIVEN** the user signed out of account A and kept the data on the device
- **WHEN** the user signs in with account A again
- **THEN** the user is signed in without any prompt and all local data is unchanged (assumed)

#### Scenario: Other account with cloud data
- **GIVEN** the device's local data was last used with account A
- **AND** account B has cloud data
- **WHEN** someone signs in with account B
- **THEN** the cloud and local data conflict prompt is shown

### Requirement: Signed-in state is shown in Profile
While signed in, the Account & sync section SHALL show a "Signed in" status with an icon, the account's email address (or "Signed in" alone when no address is known), and a Sign out action. The Sign in button SHALL NOT be shown. The status SHALL NOT rely on colour alone. The state SHALL be shown at once, without waiting for network.

#### Scenario: Signed in
- **GIVEN** the user is signed in as "aron@example.com"
- **WHEN** Profile is shown
- **THEN** the Account & sync section shows the "Signed in" icon and text with "aron@example.com"
- **AND** a Sign out action
- **BUT** no Sign in button

#### Scenario: Signed in and offline
- **GIVEN** the user is signed in and the device is in airplane mode
- **WHEN** Profile is shown
- **THEN** it shows the same signed-in state as with network

#### Scenario: TalkBack on the account status
- **GIVEN** TalkBack is on and the user is signed in
- **WHEN** focus moves to the account status
- **THEN** TalkBack announces that the user is signed in and the email address

### Requirement: Sign-in persists and renews in the background
A completed sign-in SHALL persist across app restarts, device restarts and app updates. The app SHALL renew access in the background without asking the user while the session is valid. App start SHALL NOT wait for any sign-in or network work.

#### Scenario: Restart while signed in
- **GIVEN** the user is signed in
- **WHEN** the app is closed and launched again
- **THEN** Profile shows the signed-in state without the user signing in again

#### Scenario: Restart while offline
- **GIVEN** the user is signed in and the device is in airplane mode
- **WHEN** the app is launched
- **THEN** Home is shown without waiting for sign-in or network, and Profile shows the signed-in state

#### Scenario: Start does no sign-in work
- **GIVEN** the user is signed in or signed out
- **WHEN** the app starts and shows Home
- **THEN** no request is sent and the sign-in component is not started

#### Scenario: Short-lived access expires
- **GIVEN** the user signed in more than a day ago and the session is still valid
- **WHEN** the app needs access to the Denz cloud
- **THEN** access is renewed without any visible prompt

### Requirement: An expired session asks to sign in again without blocking
When the session can no longer be renewed without the user, the Account & sync section SHALL show "Sign in again" with an icon, short text and a Sign in again action. The app SHALL stay fully usable and local data SHALL stay unchanged. Signing in again with a different account SHALL be refused, and the existing account SHALL stay connected (assumed).

#### Scenario: Session expired
- **GIVEN** the user is signed in and the session can no longer be renewed
- **WHEN** Profile is shown
- **THEN** the Account & sync section shows the "Sign in again" state and action
- **AND** all other screens work as before

#### Scenario: Sign in again with the same account
- **GIVEN** the "Sign in again" state is shown
- **WHEN** the user taps Sign in again and completes sign-in with the same account
- **THEN** the signed-in state is shown and no first-sign-in prompt appears

#### Scenario: Sign in again with a different account
- **GIVEN** the "Sign in again" state is shown for "aron@example.com"
- **WHEN** the user completes sign-in with "other@example.com"
- **THEN** a message says to sign out first to use a different account
- **AND** the "Sign in again" state for "aron@example.com" remains and local data is unchanged

#### Scenario: Sign in again while offline
- **GIVEN** the "Sign in again" state is shown and the device is in airplane mode
- **WHEN** the user taps Sign in again
- **THEN** a message says sign-in needs an internet connection and nothing else changes

### Requirement: Sign-out always asks keep or remove
Tapping Sign out SHALL ask every time whether to keep the data on this device or remove it, with "Keep data on this device" preselected. The dialog SHALL state that removed data that is not in the cloud is lost for good (assumed wording). Confirming SHALL sign out. Cancelling SHALL change nothing. Sign-out SHALL work offline.

#### Scenario: Keep data
- **GIVEN** the user is signed in and has local data
- **WHEN** the user taps Sign out and confirms with "Keep data on this device" selected
- **THEN** the app is signed out and shows the "Local only" state with the Sign in button
- **AND** all local data is unchanged and usable

#### Scenario: Keep is preselected
- **WHEN** the sign-out dialog opens
- **THEN** "Keep data on this device" is selected

#### Scenario: Cancel sign-out
- **GIVEN** the sign-out dialog is open
- **WHEN** the user cancels or presses back
- **THEN** the user is still signed in and nothing changes

#### Scenario: Sign out offline
- **GIVEN** the user is signed in and the device is in airplane mode
- **WHEN** the user signs out and keeps the data
- **THEN** the app is signed out at once and all local data is unchanged

#### Scenario: Sign out from the "Sign in again" state
- **GIVEN** the "Sign in again" state is shown
- **WHEN** the user signs out
- **THEN** the same keep-or-remove dialog is shown

### Requirement: Removing data on sign-out leaves a fresh local user
When the user confirms sign-out with "Remove data from this device", the app SHALL sign out, permanently delete all user-owned data on the device, and continue with a new, empty local user as on a fresh install. Device preferences such as theme SHALL stay (assumed). If the app is interrupted after the choice was recorded, the removal and sign-out SHALL complete during the next launch, before any new edit is stored. An edit made while the removal runs SHALL belong to the new local user.

#### Scenario: Remove data
- **GIVEN** the user is signed in with the display name "Aron" and changed units
- **WHEN** the user signs out with "Remove data from this device"
- **THEN** Profile shows "Local only", no display name and the default units
- **AND** the app works as after a fresh install, including the welcome card rules
- **BUT** the theme setting is unchanged

#### Scenario: Interrupted removal
- **GIVEN** the user confirmed sign-out with "Remove data from this device"
- **WHEN** the app process is killed before the removal finished and the app is launched again
- **THEN** the removal and sign-out complete during that launch
- **AND** the user ends up signed out with only a new, empty local user

#### Scenario: Interrupted before the choice was recorded
- **GIVEN** the user confirmed sign-out with "Remove data from this device"
- **WHEN** the app process is killed before anything was stored
- **THEN** the user is still signed in with all data unchanged

#### Scenario: Edit right after an interrupted removal
- **GIVEN** a removal was interrupted and the app is launched again
- **WHEN** the user sets the display name "Eva" as soon as Profile is shown
- **THEN** the old data is gone and the new local user has the name "Eva"

#### Scenario: Removal does not freeze the screen
- **GIVEN** the device holds a lot of local data
- **WHEN** the user removes data on sign-out
- **THEN** the Account & sync section shows "Signing out…" and the app stays responsive
- **AND** it shows the signed-out state when the removal is done

### Requirement: New data waits for a delayed removal
When the device refuses to remove local data, no new user data SHALL be stored until the removal has succeeded. Changes SHALL be shown at once, held in memory and then stored for the new local user. A short non-blocking message SHALL say that old data is not fully removed and that Denz must stay open to save new changes. Held changes are lost if the app closes first. A removal SHALL never erase data stored after it was chosen.

#### Scenario: Changes made while the removal is delayed
- **GIVEN** a removal keeps failing
- **WHEN** the user sets the display name "Eva" and changes the weight unit to lb
- **THEN** both changes are shown at once but not stored
- **AND** after the removal has succeeded they are stored for the new local user, and none of the old data is left

#### Scenario: App closed while the removal is delayed
- **GIVEN** a removal keeps failing and the user set the display name "Eva"
- **WHEN** the app process is killed, the storage works again and the app is launched
- **THEN** the old data is removed before anything new is stored
- **AND** the new local user has no display name

#### Scenario: Pending removal cannot be determined
- **GIVEN** the app cannot read at launch whether a removal is pending
- **WHEN** the user changes something
- **THEN** the change is shown at once but stored only after the app could read it and has finished any pending removal
- **BUT** if that record is damaged for good, the change is stored as usual

### Requirement: A delayed removal never blocks the app
While a removal is delayed, the app SHALL keep trying in the background while it is open and again at every launch, and SHALL stay fully usable. Sign-in and sign-out SHALL wait for it only for a limited time. Until it succeeds, screens may still show the old data.

#### Scenario: Removal fails and then succeeds
- **GIVEN** the device storage refuses the removal
- **WHEN** the user removes data on sign-out and the storage works again a moment later
- **THEN** the user is signed out after the first failed attempt and the message is shown
- **AND** the removal completes without a restart or any action by the user

#### Scenario: Removal still fails after a restart
- **GIVEN** a removal is pending from an earlier launch and the storage still refuses it
- **WHEN** the app is launched
- **THEN** Home is shown without waiting, the message is shown on the visible screen and the app keeps trying

#### Scenario: Sign-in while the removal is delayed
- **GIVEN** the user is signed out and a removal keeps failing
- **WHEN** the user signs in and the removal has not succeeded when the sign-in time limit passes
- **THEN** the app is signed out and a message says that old data is still being removed, with Try again
- **AND** the app stayed usable meanwhile, and Try again asks for no new passcode

#### Scenario: Removal succeeds during sign-in
- **GIVEN** a removal is delayed and the user completed the passcode step
- **WHEN** the removal succeeds within the sign-in time limit
- **THEN** sign-in completes, and the old data does not count as local data
- **BUT** changes the user made while the removal was delayed do count

#### Scenario: Signing out with removal while another removal is delayed
- **GIVEN** the user chose "Use my cloud data" and that removal keeps failing
- **WHEN** the user signs out with "Remove data from this device" and the removal still fails after 15 seconds
- **THEN** the user is still signed in, a short message is shown and the sign-out does not happen later by itself
- **BUT** signing out with "Keep data on this device" works at once

### Requirement: Signed-out and offline use stays fully functional
Every feature that works without an account SHALL work the same while signed out, offline, during sign-in, or in the "Sign in again" state. The app SHALL contact the network only for sign-in, session renewal and calls to the Denz cloud for the signed-in user.

#### Scenario: Signed out and offline
- **GIVEN** the user never signed in and the device is in airplane mode
- **WHEN** the user edits the display name and changes units and theme
- **THEN** every change is kept and shown exactly as before this change

#### Scenario: No network use while signed out
- **GIVEN** the user is signed out
- **WHEN** the user uses the app without tapping Sign in
- **THEN** the app sends no request to the sign-in service or the Denz cloud

### Requirement: The Denz API accepts only valid Denz tokens
Every Denz API endpoint except the health endpoint and the public account deletion and privacy policy pages SHALL require a bearer access token issued by the Denz customer tenant for the Denz API with the Denz data permission, signed by that tenant and not expired. A missing, malformed, expired, wrongly signed or other-tenant token, or one for another audience, SHALL get 401. A valid token without the permission SHALL get 403. Errors SHALL reveal no detail.

#### Scenario: Valid token
- **GIVEN** a token issued by the Denz tenant for the Denz API with the data permission
- **AND** the account's deletion was not requested
- **WHEN** a client calls a protected endpoint with it
- **THEN** the request is processed

#### Scenario: Valid token of a deleted account
- **GIVEN** a valid Denz API token for an account whose deletion was requested
- **WHEN** a client calls any protected endpoint except the deletion request with it
- **THEN** the response is 410 with an empty body and the request does no work
- **BUT** the deletion request itself is processed, so that it can be repeated

#### Scenario: Deletion record cannot be checked
- **GIVEN** a valid Denz API token
- **AND** the lookup of the account's deletion record fails
- **WHEN** a client calls any protected endpoint except the deletion request with it
- **THEN** the response is 503 with an empty body and the request does no work

#### Scenario: No token
- **WHEN** a client calls a protected endpoint without a token
- **THEN** the response is 401 and the request does no work

#### Scenario: Expired token
- **GIVEN** a token from the Denz tenant that has expired
- **WHEN** a client calls a protected endpoint with it
- **THEN** the response is 401

#### Scenario: Token from another tenant
- **GIVEN** a valid token issued by the workforce tenant or any other tenant
- **WHEN** a client calls a protected endpoint with it
- **THEN** the response is 401

#### Scenario: Token for another audience
- **GIVEN** a Denz tenant token issued for a different application
- **WHEN** a client calls a protected endpoint with it
- **THEN** the response is 401

#### Scenario: Tampered token
- **GIVEN** a Denz tenant token whose content was changed after signing
- **WHEN** a client calls a protected endpoint with it
- **THEN** the response is 401

#### Scenario: Missing permission
- **GIVEN** a valid Denz API token that lacks the data permission
- **WHEN** a client calls a protected endpoint with it
- **THEN** the response is 403

#### Scenario: Health stays public
- **WHEN** a client calls `GET /api/health` without a token
- **THEN** the health endpoint behaves exactly as before this change

#### Scenario: Account deletion and privacy policy pages are public
- **GIVEN** a valid privacy contact email address is configured
- **WHEN** a client requests the account deletion page or the privacy policy page without a token
- **THEN** the page is returned
- **BUT** a request without a token to any other endpoint except health still gets 401

#### Scenario: Sign-in settings missing
- **GIVEN** the API runs without valid sign-in settings, as on a local machine or before the customer tenant is set up
- **WHEN** a client calls a protected endpoint with or without a token
- **THEN** the response is 401 with an empty body
- **AND** the health endpoint works as usual

### Requirement: The API tells the signed-in user who they are and whether cloud data exists
The API SHALL provide an authenticated "who am I" endpoint that returns the caller's account identifier taken from the token and whether any cloud data exists for that account. It SHALL take no input and SHALL NOT be cached. Until cloud data storage exists (a later change), it SHALL report that no cloud data exists (assumed).

#### Scenario: Signed-in user asks who they are
- **GIVEN** a valid Denz API token for account A
- **AND** account A's deletion was not requested
- **WHEN** the client calls the "who am I" endpoint
- **THEN** the response is 200 with account A's identifier and whether cloud data exists for A
- **AND** the response forbids caching

#### Scenario: Deleted account asks who they are
- **GIVEN** a valid Denz API token for account A, whose deletion was requested
- **WHEN** the client calls the "who am I" endpoint
- **THEN** the response is 410 with an empty body

#### Scenario: No cloud data storage yet
- **GIVEN** no cloud data storage exists yet
- **WHEN** any signed-in user calls the "who am I" endpoint
- **THEN** the response says that no cloud data exists

#### Scenario: Described in the API contract
- **WHEN** the committed API description is read
- **THEN** it describes the "who am I" endpoint with its 200, 401, 403, 410 and 503 responses and requires a bearer token for it

### Requirement: Account identity comes only from the token
The API SHALL identify the account only from the validated token. It SHALL ignore any account identifier sent in the request path, query, headers or body, so one account can never read or change another account's data.

#### Scenario: Request names another account
- **GIVEN** a valid token for account A
- **WHEN** the client calls the "who am I" endpoint with a query or header naming account B
- **THEN** the response describes account A only

### Requirement: Identity setup is secretless and defined in code
The customer tenant SHALL be created once under owner control and recorded in infrastructure code. The Android and API app registrations, the API permission, the app's consent to it and the sign-in flow settings SHALL be defined in infrastructure code (or, where code cannot manage a setting, in a documented owner step that is checked). No app registration SHALL have a password or certificate credential.

#### Scenario: No credentials on app registrations
- **WHEN** the Denz app registrations in the customer tenant are listed
- **THEN** neither has a password or certificate credential

#### Scenario: A secret is caught before merge
- **GIVEN** a pull request adds a password or certificate credential to a Denz app registration
- **WHEN** the infrastructure checks run
- **THEN** the infrastructure check fails

#### Scenario: Sign-in flow settings are checked
- **GIVEN** the exported sign-in flow settings of the customer tenant
- **WHEN** the check evaluates them
- **THEN** it passes only if there is one flow, email one-time passcode is its only method, sign-up is allowed, no attribute but the email is collected and only the Denz Android app is linked
- **BUT** missing, malformed or incomplete settings never pass

#### Scenario: Token issuer is confirmed
- **GIVEN** the customer tenant exists
- **WHEN** the check reads the tenant's public sign-in metadata
- **THEN** it passes only if the issuer is exactly the one the API accepts

#### Scenario: Re-applying identity code is a no-op
- **GIVEN** the identity code was applied and nothing changed
- **WHEN** the local agent plans it again
- **THEN** the plan shows no changes

#### Scenario: Users never land in the workforce tenant
- **WHEN** a user signs up with a new email address
- **THEN** the account is created in the customer tenant
- **BUT** no user is added to the workforce tenant

### Requirement: Tenant bootstrap and identity changes require separate plan approvals
The owner SHALL review and approve each saved tenant bootstrap and identity plan separately. The local agent SHALL run all Terraform operations under the owner's interactive sign-in. The tenant SHALL be created through the guarded bootstrap apply. First setup of identity state and any import SHALL each need their own approval. CI SHALL check both roots offline only. Manual tenant steps SHALL remain with the owner; the agent SHALL do the user-flow step only if the owner asks, under that sign-in.

#### Scenario: Tenant and identity checks in CI stay offline
- **GIVEN** a change affects tenant bootstrap or app registrations
- **WHEN** CI checks the infrastructure
- **THEN** it runs offline checks without a live plan or apply for either local root

#### Scenario: A bootstrap approval cannot be reused for identity changes
- **GIVEN** only tenant bootstrap was approved, or the approved identity plan was replaced or targets a different tenant or environment
- **WHEN** an agent prepares to apply identity changes
- **THEN** no identity changes are made and a separate matching approval is required

#### Scenario: First identity state
- **GIVEN** the identity state does not exist, has no history and the owner approved its first setup
- **WHEN** the agent sets it up
- **THEN** it verifies an empty, versioned state at the intended place
- **BUT** a missing state that existed before is restored, never set up again

#### Scenario: Import of a tenant created by hand
- **GIVEN** the owner created the tenant by hand after automatic creation was confirmed to have failed
- **WHEN** an import of the tenant is planned while the guarded bootstrap procedure does not support it
- **THEN** the procedure refuses it, and neither the tenant nor the state changes
- **AND** support for exactly this import needs its own reviewed change before the owner can approve an import plan

#### Scenario: Tenant creation outcome is uncertain
- **GIVEN** tenant creation stopped or failed and the agent cannot establish whether a tenant was created
- **WHEN** a fallback or import is proposed
- **THEN** both are blocked until the outcome is established and the owner reviews the resulting action

#### Scenario: No implicit state setup or import
- **GIVEN** the owner only approved a tenant creation plan or manual fallback, or the intended state or tenant cannot be verified
- **WHEN** the agent prepares to set up identity state or import a tenant
- **THEN** no state is set up and no tenant is imported

### Requirement: An identity change applies only the checked and approved plan
An identity change SHALL apply exactly the saved plan that passed the identity policy and that the owner approved for that tenant, and SHALL be verified by a new plan without changes. The policy SHALL accept only the known kinds of identity resources, and SHALL refuse everything else.

#### Scenario: Separately approved identity plan
- **GIVEN** the saved identity plan passed the identity policy and the owner approved exactly that plan for the intended customer tenant
- **WHEN** the agent has verified the plan, the target tenant and the state
- **THEN** only that plan is applied under the owner's sign-in and a new plan shows no changes
- **AND** no new credential or CI permission is granted to the executor

#### Scenario: Identity plan contains something unexpected
- **GIVEN** an identity plan with another resource type, a password or certificate, a wider audience or a redirect to another app or address
- **WHEN** the identity policy checks it
- **THEN** the check fails and the plan is not presented for approval

#### Scenario: Approved identity plan is outdated or already applied
- **GIVEN** the identity state changed after the plan was made, for example because the plan was already applied
- **WHEN** the plan is applied
- **THEN** it is refused without a change, and a new plan needs a new approval

### Requirement: Identity plans are discarded when state changes
Identity planning SHALL take no lease and need no owner approval. The plan SHALL be discarded unless the state's version and ETag are the same before and after planning and the policy check. If the state is lost during planning, Terraform may write an empty one; this accepted risk SHALL lead to a restore, never to a usable plan.

#### Scenario: Identity state is lost or changed during planning
- **GIVEN** the identity state existed and was verified before planning
- **WHEN** it disappears, becomes empty or gets another version or ETag before planning and the policy check are complete
- **THEN** the plan is discarded and not presented for approval
- **AND** an empty state is never accepted as the established one: the agent stops, diagnoses the loss and needs a separately approved restore

#### Scenario: Identity state is unusable before planning
- **GIVEN** the established identity state is missing, empty or leased
- **WHEN** the agent prepares an identity plan
- **THEN** it stops before Terraform opens the state

### Requirement: Only the genuine Denz app can complete sign-in
The Android app registration SHALL accept sign-in results only for the package `dk.rohden.denz` signed with a listed signing certificate. The list SHALL contain the shared debug certificate now, and the release certificate SHALL be added when it exists. An app with another package or certificate SHALL NOT receive sign-in results.

#### Scenario: Genuine debug build
- **GIVEN** the app is built with the shared debug certificate
- **WHEN** it starts sign-in
- **THEN** its sign-in configuration is accepted and sign-in can complete

#### Scenario: App signed with an unlisted certificate
- **GIVEN** a build of `dk.rohden.denz` signed with a certificate that is not listed
- **WHEN** it attempts sign-in
- **THEN** sign-in cannot complete and no token is returned to it

#### Scenario: Unlisted redirect is caught before merge
- **GIVEN** a pull request adds a sign-in redirect for another package or a non-app address
- **WHEN** the infrastructure checks run
- **THEN** the infrastructure check fails

#### Scenario: Release build asks for network access only
- **WHEN** the release build's declared permissions and externally reachable entry points are inspected
- **THEN** sign-in adds only network permissions and one entry point, which accepts only the Denz sign-in redirect

### Requirement: Tokens stay private
Tokens SHALL be stored only in the app's private, encrypted storage and SHALL be sent only to the sign-in service and the Denz API over HTTPS. Tokens, passcodes and email addresses SHALL never be logged by the app or the API, and SHALL never be included in device backups. Sign-out SHALL remove the account's tokens from the device. If sign-out or sign-in was interrupted, leftover tokens SHALL NOT be used and SHALL be removed at the latest when Profile is next shown.

#### Scenario: Plain HTTP refused
- **WHEN** the app would contact the Denz API over plain HTTP
- **THEN** the connection is refused by the app and no token is sent

#### Scenario: Logs contain no secrets
- **GIVEN** a complete sign-in, a protected call and a sign-out
- **WHEN** the app's and the API's logs are inspected
- **THEN** they contain no token, passcode or email address

#### Scenario: Tokens removed on sign-out
- **GIVEN** the user signed out
- **WHEN** the app needs access to the Denz cloud
- **THEN** no token is available and the user must sign in again

#### Scenario: Leftover tokens after an interruption
- **GIVEN** the app was killed after sign-out was recorded but before the tokens were removed
- **WHEN** the app is launched again and the user opens Profile
- **THEN** Profile shows the signed-out state and the leftover tokens are removed in the background, also offline

### Requirement: Test-only fake sign-in never ships
Automated end-to-end journeys SHALL be able to sign in with a fake account that needs no network, choosing whether the fake account has cloud data. The fake SHALL exist only in test builds and SHALL NOT be present in debug or release builds that users or the owner install.

#### Scenario: Fake sign-in in a journey test
- **GIVEN** the end-to-end test build and a fake account with cloud data
- **WHEN** the journey signs in while the device has local data
- **THEN** the cloud and local data conflict prompt is shown

#### Scenario: Release build has no fake
- **WHEN** the release build is inspected
- **THEN** it contains no fake sign-in

### Requirement: Performance criteria
Sign-in SHALL add no sign-in, network or main-thread disk work to app start, signed in or signed out. Signed-out startup SHALL stay within app-shell's targets. Profile's account state SHALL appear in the first frame of Profile. Inline progress SHALL appear within 100 ms of finishing the passcode step. The local data check SHALL finish within 200 ms (assumed). The "who am I" call SHALL time out after 15 s (assumed). "Who am I" latency SHALL be reported after each deployment, not gated.

#### Scenario: Startup unchanged
- **GIVEN** the user is signed out
- **WHEN** the startup benchmark runs
- **THEN** the cold start stays within app-shell's startup targets

#### Scenario: Signed-in use keeps the main thread free
- **GIVEN** the end-to-end test build with violation reporting enabled
- **WHEN** the journeys sign in, use the app signed in and sign out
- **THEN** no main-thread disk or network violation is reported

#### Scenario: Deployed "who am I" refuses anonymous calls
- **GIVEN** the dev backend was just deployed and is healthy
- **WHEN** the post-deploy check sends ten calls without a token to the "who am I" endpoint
- **THEN** the check passes only if each is refused with 401 and an empty body
- **AND** the median response time is reported in the workflow summary
- **BUT** a slow response alone does not fail the check

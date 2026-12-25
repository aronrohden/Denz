# account-deletion Specification

## Purpose

Lets a Denz user permanently delete their account, its cloud data and its sign-in identity, from the app or by request without the app, and publishes the account deletion and privacy policy pages that Google Play requires.

## Requirements

### Requirement: Delete account is offered in Profile while signed in
Profile's Account & sync section SHALL show a "Delete account" action whenever an account is linked on the device, including the "Sign in again" state. It SHALL NOT be shown while signed out. The action SHALL open the account deletion screen and SHALL NOT delete anything by itself.

#### Scenario: Signed in
- **GIVEN** the user is signed in
- **WHEN** Profile is shown
- **THEN** the Account & sync section shows a "Delete account" action
- **AND** TalkBack announces it as "Delete account"

#### Scenario: Session ended
- **GIVEN** an account is linked and Profile shows "Sign in again"
- **WHEN** Profile is shown
- **THEN** the "Delete account" action is shown

#### Scenario: Signed out
- **GIVEN** the user is signed out
- **WHEN** Profile is shown
- **THEN** no "Delete account" action is shown

#### Scenario: Opening the action deletes nothing
- **GIVEN** the user is signed in
- **WHEN** the user taps "Delete account"
- **THEN** the account deletion screen opens
- **AND** no data is deleted and sync continues

### Requirement: The deletion screen explains the consequences
The account deletion screen SHALL state that the Denz account and all of its data in the cloud will be deleted permanently and cannot be restored, that other signed-in devices will stop syncing, and what happens to data on this device for each local data choice. It SHALL show the account's email address when known. All text SHALL come from string resources.

#### Scenario: Consequences shown
- **WHEN** the account deletion screen is shown
- **THEN** it states that the account and all its cloud data are deleted permanently and cannot be restored
- **AND** it states that other devices signed in to this account stop syncing
- **AND** it shows the account's email address

#### Scenario: Large text
- **GIVEN** the font scale is 200%
- **WHEN** the account deletion screen is shown on a phone in portrait
- **THEN** all text and actions are reachable by scrolling and nothing is clipped

#### Scenario: Leaving the screen
- **GIVEN** the account deletion screen is shown
- **WHEN** the user presses back or the up action
- **THEN** Profile is shown and nothing is deleted

### Requirement: The user chooses what happens to data on this device
The deletion screen SHALL offer exactly two local data choices: "Keep data on this device" and "Remove data from this device". Keep SHALL be preselected each time the screen opens. When Remove is selected, the screen SHALL state that the data on this device will be deleted too.

#### Scenario: Keep preselected
- **WHEN** the account deletion screen opens
- **THEN** "Keep data on this device" is selected

#### Scenario: Remove selected
- **GIVEN** the account deletion screen is shown
- **WHEN** the user selects "Remove data from this device"
- **THEN** the screen states that the data on this device will also be deleted

#### Scenario: Choice survives rotation
- **GIVEN** the user selected "Remove data from this device"
- **WHEN** the device is rotated
- **THEN** "Remove data from this device" is still selected

### Requirement: Deletion needs a deliberate acknowledgement
The deletion screen SHALL keep its "Delete account" button disabled until the user checks an acknowledgement that the deletion is permanent. No confirmation dialog SHALL be shown. The acknowledgement SHALL be cleared each time the screen opens.

#### Scenario: Button disabled until acknowledged
- **WHEN** the account deletion screen opens
- **THEN** the acknowledgement is unchecked
- **AND** the "Delete account" button is disabled and TalkBack announces it as disabled

#### Scenario: Acknowledged
- **GIVEN** the account deletion screen is shown
- **WHEN** the user checks the acknowledgement
- **THEN** the "Delete account" button becomes enabled

#### Scenario: Acknowledgement not kept
- **GIVEN** the user checked the acknowledgement and then left the screen
- **WHEN** the user opens the account deletion screen again
- **THEN** the acknowledgement is unchecked

### Requirement: Deletion is confirmed by signing in again
After the user taps "Delete account", the app SHALL ask the user to sign in again with the linked account's email one-time passcode. The deletion SHALL start only after that sign-in succeeds with the same account. Cancelling the sign-in or signing in with a different account SHALL start nothing.

#### Scenario: Same account confirmed
- **GIVEN** the user acknowledged and tapped "Delete account"
- **WHEN** the user completes sign-in with the linked account
- **THEN** the account deletion starts

#### Scenario: Sign-in cancelled
- **GIVEN** the sign-in page for the deletion is open
- **WHEN** the user cancels or presses back
- **THEN** the deletion screen is shown again with its choices
- **AND** nothing is deleted and sync continues

#### Scenario: Different account
- **GIVEN** the sign-in page for the deletion is open
- **WHEN** the user signs in with a different account
- **THEN** the app shows "Use the account you want to delete" (assumed wording)
- **AND** nothing is deleted and the linked account stays signed in

### Requirement: Deletion needs a network connection
Deleting an account SHALL need a network connection. When the user taps "Delete account" while offline, the app SHALL show a message that deleting the account needs a connection, SHALL NOT ask for sign-in and SHALL change nothing. The deletion screen SHALL still open and show its information offline.

#### Scenario: Offline
- **GIVEN** the device is in airplane mode
- **AND** the user acknowledged on the deletion screen
- **WHEN** the user taps "Delete account"
- **THEN** a message says that deleting the account needs a connection
- **AND** no sign-in page opens, nothing is deleted and the account stays linked

#### Scenario: Screen opens offline
- **GIVEN** the device is in airplane mode
- **WHEN** the user opens the account deletion screen
- **THEN** the screen shows its information and choices

### Requirement: Deletion progress never blocks the app
Once a deletion has started, the app SHALL return to Profile and show a non-blocking "Deleting account" status in the Account & sync section. All other screens SHALL stay usable while the deletion runs. When it finishes, the app SHALL show "Your account was deleted" (assumed wording).

#### Scenario: Status while deleting
- **GIVEN** an account deletion has started
- **WHEN** Profile is shown
- **THEN** the Account & sync section shows a "Deleting account" status
- **AND** the user can switch to Home and Plan and use them while it runs

#### Scenario: Finished
- **GIVEN** an account deletion is running
- **WHEN** the deletion completes
- **THEN** the message "Your account was deleted" is shown
- **AND** Profile shows the signed-out "Local only" state

### Requirement: A started deletion completes after interruptions
A started deletion SHALL NOT be cancellable. It SHALL continue after the app is closed, after process death and after a lost connection, and SHALL finish once a connection is available, unless the sign-in identity was removed before the app learned the result. While it waits, Profile SHALL show that the deletion is waiting for a connection. Local data SHALL stay usable until the cloud deletion is confirmed.

#### Scenario: Process death
- **GIVEN** an account deletion has started
- **WHEN** the app process is killed and the app is opened again
- **THEN** the deletion continues without asking the user again
- **AND** it completes

#### Scenario: Connection lost
- **GIVEN** an account deletion has started
- **WHEN** the connection drops before the cloud deletion is confirmed
- **THEN** Profile shows that the deletion is waiting for a connection
- **AND** local data stays visible and editable
- **AND** the deletion completes after the connection returns

#### Scenario: Cloud temporarily unavailable
- **GIVEN** an account deletion has started
- **WHEN** the backend is unavailable or times out
- **THEN** the deletion is retried later without user action

#### Scenario: Session expired during deletion
- **GIVEN** an account deletion is waiting
- **WHEN** the app can no longer get a valid sign-in for the account
- **THEN** Profile shows that the deletion needs the user to sign in again
- **AND** after the user signs in with the same account the deletion continues

### Requirement: Sync stops when a deletion starts
From the moment a deletion starts, the device SHALL upload or download no data for the account. Changes made while the deletion runs SHALL stay on the device only.

#### Scenario: No sync during deletion
- **GIVEN** an account deletion has started
- **WHEN** the user edits their display name
- **THEN** the edit is saved on the device
- **AND** it is never uploaded to the deleted account

### Requirement: The account's cloud data is deleted
On a deletion request, the backend SHALL delete every cloud record that belongs to the requesting account, including deleted-record markers, and SHALL leave every other account's records unchanged. It SHALL report completion only when no record of the account remains in the cloud.

#### Scenario: All records deleted
- **GIVEN** an account has profile, preferences and deleted records in the cloud
- **WHEN** the account's deletion request completes
- **THEN** no cloud record of that account remains

#### Scenario: Other accounts untouched
- **GIVEN** accounts A and B both have cloud records
- **WHEN** account A's deletion request completes
- **THEN** every record of account B is unchanged

#### Scenario: Account without cloud data
- **GIVEN** an account has no cloud records
- **WHEN** it requests deletion
- **THEN** the request completes successfully

#### Scenario: Large account
- **GIVEN** an account has more records than the backend deletes in one request
- **WHEN** the deletion request is answered
- **THEN** the answer says the deletion is still in progress
- **AND** repeating the request continues the deletion until it completes

### Requirement: Deletion requests are idempotent
Repeating a deletion request for the same account SHALL give the same successful outcome and SHALL NOT fail because data is already gone. A request interrupted part-way SHALL leave the account blocked, and a repeated request SHALL finish the deletion.

#### Scenario: Repeated request
- **GIVEN** an account's deletion request has completed
- **WHEN** the same account sends the deletion request again
- **THEN** the request completes successfully again

#### Scenario: Interrupted request
- **GIVEN** a deletion request stopped after deleting some of the account's records
- **WHEN** the request is sent again
- **THEN** the remaining records are deleted
- **AND** the request completes successfully

### Requirement: Only the signed-in account can be deleted
A deletion request SHALL delete only the account identified by the request's validated sign-in. Any account identifier supplied in the request SHALL be ignored. Requests without a valid sign-in SHALL be refused without deleting anything. A request without the explicit deletion confirmation value SHALL be refused.

#### Scenario: Supplied identifier ignored
- **GIVEN** account A is signed in
- **WHEN** a deletion request from A names account B
- **THEN** only account A is deleted
- **AND** account B is unchanged

#### Scenario: No sign-in
- **WHEN** a deletion request is sent without a valid sign-in
- **THEN** it is refused as unauthenticated
- **AND** nothing is deleted

#### Scenario: Missing confirmation
- **GIVEN** account A is signed in
- **WHEN** a deletion request from A lacks the deletion confirmation value
- **THEN** it is refused as a bad request
- **AND** nothing is deleted and A is not blocked

### Requirement: A deleted account is blocked
From the moment its deletion is requested, an account SHALL be refused by every backend operation except the deletion request itself, with a response that means the account is gone. If the backend cannot check whether an account is deleted, it SHALL refuse the request as temporarily unavailable. Nothing SHALL be stored for a blocked account again.

#### Scenario: Sync refused
- **GIVEN** account A's deletion was requested
- **WHEN** any device sends a sync request for account A
- **THEN** the backend refuses it as gone
- **AND** nothing is stored for account A

#### Scenario: Write racing the deletion
- **GIVEN** a sync upload for account A is in progress when A's deletion is requested
- **WHEN** the deletion completes
- **THEN** no record of account A remains in the cloud

### Requirement: Signing in to an account being deleted is refused
While a deleted account's sign-in identity still exists, signing in to Denz with it SHALL leave the app signed out, SHALL leave local data untouched and SHALL show "This account was deleted" (assumed wording).

#### Scenario: Sign-in with a deleted account
- **GIVEN** account A's deletion was requested and its sign-in identity is not yet removed
- **AND** the user is signed out with local data
- **WHEN** the user signs in with account A
- **THEN** the app shows "This account was deleted"
- **AND** the app stays signed out with its local data unchanged

### Requirement: The sign-in identity is removed within 30 days
The account's sign-in identity SHALL be removed permanently, including from the directory's recycle bin, within 30 days (assumed) of the deletion request, after the account's cloud data is confirmed deleted. After removal, the same email address SHALL be able to sign up again as a new, empty account.

#### Scenario: Identity removed
- **GIVEN** account A's cloud data deletion has completed
- **WHEN** the owner deletion procedure runs
- **THEN** account A's sign-in identity no longer exists and cannot be restored
- **AND** the deletion record shows when the identity was removed

#### Scenario: Data deleted before identity
- **GIVEN** account A's deletion was requested but some of its cloud records remain
- **WHEN** the owner deletion procedure runs
- **THEN** the remaining records are deleted before the identity is removed

#### Scenario: Signing up again
- **GIVEN** account A's identity was removed
- **WHEN** the person signs up again with the same email address
- **THEN** a new account without cloud data is created

#### Scenario: Pending identities listed
- **GIVEN** deletions were requested for two accounts whose identities still exist
- **WHEN** the owner lists pending deletions
- **THEN** both accounts are listed with the time each was requested

### Requirement: Keeping local data leaves a signed-out local user
When a deletion completes with "Keep data on this device", the device SHALL be signed out, all local data SHALL remain visible and editable as a signed-out local user, and that data SHALL count as never uploaded. A later sign-in with a different account SHALL ask before using this data, as for data last used with another account.

#### Scenario: Keep
- **GIVEN** the user chose "Keep data on this device"
- **WHEN** the deletion completes
- **THEN** Profile shows the signed-out "Local only" state
- **AND** the display name, units and all other local data are unchanged

#### Scenario: Later sign-in with another account
- **GIVEN** a deletion completed with "Keep data on this device"
- **WHEN** the user signs in with a different account that has no cloud data
- **THEN** the app asks whether to use this data with the new account
- **AND** if the user agrees, all of it is uploaded to the new account

### Requirement: Removing local data leaves a fresh local user
When a deletion completes with "Remove data from this device", the device SHALL be signed out and all local user data SHALL be deleted, leaving a new empty local user with region default units, as after a fresh install. Device preferences such as the theme SHALL be kept. Local data SHALL NOT be removed before the cloud deletion is confirmed.

#### Scenario: Remove
- **GIVEN** the user chose "Remove data from this device"
- **WHEN** the deletion completes
- **THEN** Profile shows the signed-out "Local only" state with no display name
- **AND** no earlier local data is shown anywhere
- **AND** the theme setting is unchanged

#### Scenario: Not removed before confirmation
- **GIVEN** the user chose "Remove data from this device"
- **AND** the deletion is waiting for a connection
- **WHEN** the user opens Profile
- **THEN** the earlier local data is still shown

#### Scenario: Interrupted local removal
- **GIVEN** the cloud deletion was confirmed and the local removal was interrupted by process death
- **WHEN** the app is opened again
- **THEN** the local removal completes during that launch
- **AND** the app ends signed out with a fresh local user

### Requirement: Other devices learn that the account was deleted
A device still signed in to an account that was deleted elsewhere SHALL stop syncing, sign out, keep its local data as a signed-out local user and show "This account was deleted on another device" (assumed wording) the next time the backend refuses it as gone.

#### Scenario: Second device
- **GIVEN** a tablet and a phone are signed in to account A
- **AND** account A was deleted from the phone
- **WHEN** the tablet next contacts the backend
- **THEN** the tablet signs out and keeps its local data
- **AND** it shows "This account was deleted on another device"
- **AND** it uploads nothing for account A

#### Scenario: Second device offline
- **GIVEN** the tablet signed in to deleted account A is in airplane mode
- **WHEN** the user uses the tablet
- **THEN** all features keep working with local data
- **AND** the tablet signs out only after it reaches the backend

### Requirement: Deletion can be requested by email
A person SHALL be able to request deletion of their Denz account without the app by emailing the privacy contact address from the account's email address. A request is verified when an answer contains the random code sent to that address. A verified request SHALL delete the account's cloud data and sign-in identity within 30 days (assumed), the same as an in-app deletion. A request for an email address without a Denz account SHALL delete nothing.

#### Scenario: Verified email request
- **GIVEN** the owner received a deletion request from the email address of account A
- **WHEN** the owner runs the deletion procedure for that email address
- **THEN** account A is blocked, its cloud data is deleted and its sign-in identity is removed

#### Scenario: Unknown email address
- **GIVEN** no Denz account exists for an email address
- **WHEN** the owner runs the deletion procedure for that email address
- **THEN** the procedure reports that no account exists
- **AND** nothing is deleted

### Requirement: The deletion record is minimal and short-lived
For each deletion, the backend SHALL keep only a record of the account's identifier and the times the deletion was requested, the data was deleted and the identity was removed. It SHALL hold no email address or other personal data, and SHALL be removed 30 days (assumed) after the identity is removed.

#### Scenario: Record contents
- **WHEN** an account deletion is requested
- **THEN** the deletion record holds the account identifier and the request time only
- **BUT** no email address, display name or training data

#### Scenario: Record removed
- **GIVEN** an account's identity was removed more than 30 days ago
- **WHEN** the owner deletion procedure runs
- **THEN** the account's deletion record no longer exists

### Requirement: Public account deletion page
The backend SHALL serve a public account deletion page over HTTPS without sign-in. It SHALL name Denz, explain the in-app steps, explain how to request deletion by email with the contact address, list what is deleted and what is kept and for how long, and state the 30-day period. It SHALL contain no forms, scripts or cookies.

#### Scenario: Page content
- **WHEN** anyone opens the account deletion page in a browser
- **THEN** the page names Denz and shows the in-app steps "Profile > Delete account"
- **AND** it shows the privacy contact email address for deletion requests
- **AND** it states what is deleted, what is kept, and the 30-day period

#### Scenario: No sign-in, no forms
- **WHEN** the account deletion page is loaded
- **THEN** no sign-in is required
- **AND** the page contains no form, script or cookie

#### Scenario: Plain HTTP
- **WHEN** the page is requested over plain HTTP
- **THEN** the request is redirected to HTTPS

#### Scenario: Other methods
- **WHEN** the page address receives a request other than GET or HEAD
- **THEN** the request is refused and nothing changes

### Requirement: Public privacy policy page
The backend SHALL serve a public privacy policy page over HTTPS without sign-in. It SHALL name Denz and cover at least what data is collected, why, where it is stored, how long it is kept, who it is shared with, the user's rights including deletion with a link to the account deletion page, and the contact email address. It SHALL contain no forms, scripts or cookies.

#### Scenario: Page content
- **WHEN** anyone opens the privacy policy page
- **THEN** it names Denz and shows the sections on collected data, purpose, storage, retention, sharing and user rights
- **AND** it links to the account deletion page and shows the contact email address

#### Scenario: Works without the app
- **GIVEN** a browser that has never used Denz
- **WHEN** the privacy policy page is opened
- **THEN** it loads without sign-in

### Requirement: The contact email address must be configured
Both pages SHALL show the configured privacy contact email address. If no valid address is configured, the backend SHALL answer both pages as temporarily unavailable without showing an incomplete page, and an environment without the address SHALL NOT be deployable.

#### Scenario: Not configured
- **GIVEN** no privacy contact email address is configured
- **WHEN** the account deletion page is requested
- **THEN** the backend answers that the page is temporarily unavailable
- **BUT** no page without a contact address is shown

#### Scenario: Deployment without the address
- **GIVEN** the environment configuration has no privacy contact email address
- **WHEN** the infrastructure plan runs
- **THEN** the plan fails and names the missing value

#### Scenario: Address shown
- **GIVEN** a valid privacy contact email address is configured
- **WHEN** either page is loaded
- **THEN** the page shows exactly that address

### Requirement: Privacy policy link in Settings
Settings > About SHALL show a Privacy policy entry that opens the privacy policy page in the device's browser. This replaces the unavailable placeholder entry. The app SHALL NOT wait for the page to load.

#### Scenario: Open the policy
- **WHEN** the user taps Privacy policy in Settings > About
- **THEN** the privacy policy page opens in the browser

#### Scenario: Offline
- **GIVEN** the device is in airplane mode
- **WHEN** the user taps Privacy policy
- **THEN** the browser opens and shows its own offline message
- **AND** the app stays responsive

#### Scenario: No browser
- **GIVEN** no app on the device can open web links
- **WHEN** the user taps Privacy policy
- **THEN** a message says no browser is available
- **AND** the app does not crash

#### Scenario: TalkBack
- **GIVEN** TalkBack is on
- **WHEN** focus moves to the Privacy policy entry
- **THEN** TalkBack announces it as a link that opens in the browser

### Requirement: Account deletion performance criteria
The following SHALL hold and SHALL be measured:
- Tapping "Delete account", choices and the acknowledgement respond within one frame, with no disk or network work on the main thread.
- The "Deleting account" status appears within 100 ms after the confirming sign-in returns.
- The backend completes a deletion of 1,000 records within 10 s when warm.
- Blocking deleted accounts adds at most 50 ms median to authenticated requests.
- Both public pages load in under 1 s median when warm.

#### Scenario: No main-thread work
- **WHEN** the account deletion journey runs end to end with the debug main-thread checks on
- **THEN** no disk or network access on the main thread is reported

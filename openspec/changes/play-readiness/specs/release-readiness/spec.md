# Spec Delta

## Purpose

Makes Denz releasable to invited testers on Google Play: how release builds are signed, versioned, configured and verified, which environment they use, the health disclaimer, the privacy and Play declaration content, the store listing, crash data, and the closed testing path.

## ADDED Requirements

### Requirement: Release bundles are signed only with the upload key
A release bundle intended for Google Play SHALL be signed with the owner-held upload key registered with Play App Signing. The same key SHALL sign internal and closed testing releases. A release bundle SHALL never be signed with the shared debug key. When the upload key is not available to the build, the release bundle SHALL be produced unsigned, so it cannot be uploaded by mistake.

#### Scenario: Owner builds a release bundle
- **GIVEN** the upload key is available on the owner's machine
- **WHEN** the owner builds the release bundle
- **THEN** the bundle is signed with the upload key
- **AND** Play Console accepts it as an upload for Denz

#### Scenario: Upload key not available
- **GIVEN** the upload key is not available to the build, for example on a pull request in CI
- **WHEN** the release bundle is built
- **THEN** the bundle is unsigned
- **AND** the build still runs all release checks

#### Scenario: Debug key configured as release key
- **GIVEN** the release signing configuration points at the shared debug key
- **WHEN** the release bundle is built
- **THEN** the build fails and names the debug key as the reason

### Requirement: Upload key material never enters the repository
No upload keystore, key password or keystore password SHALL be committed to the repository or written to build output, CI logs or the PR. The only keystore allowed in the repository SHALL be the shared debug keystore.

#### Scenario: Keystore file added
- **GIVEN** a change adds a keystore file other than the shared debug keystore
- **WHEN** the repository checks run
- **THEN** the checks fail and name the file

#### Scenario: Release build output
- **WHEN** a release bundle is built with the upload key
- **THEN** no key or keystore password appears in the build log or in any build output file

### Requirement: Signing in CI only with owner approval
The upload key SHALL be usable in CI only if the owner has approved storing it as a protected secret. If approved, only an owner-approved run from `main` SHALL be able to sign, and pull-request runs, including from forks, SHALL never have access to the key. If not approved, CI SHALL never sign release bundles.

#### Scenario: Signing approved and owner approves a run
- **GIVEN** the owner approved CI signing
- **WHEN** the owner approves a signing run from `main`
- **THEN** CI produces a release bundle signed with the upload key

#### Scenario: Pull request run
- **GIVEN** a pull request, from the repository or from a fork
- **WHEN** CI builds the release bundle
- **THEN** the bundle is unsigned and the run has no access to the upload key

#### Scenario: Signing not approved
- **GIVEN** the owner has not approved CI signing
- **WHEN** any CI run builds a release bundle
- **THEN** the bundle is unsigned

### Requirement: Owner builds reach the Google Play internal testing track
Signed release bundles SHALL be distributed to the owner's own devices on the Google Play internal testing track before any tester is invited. Until the prod environment exists, Play-installed builds SHALL use dev and SHALL be able to sign in there (assumed).

#### Scenario: Owner installs from Play
- **GIVEN** the owner uploaded a signed bundle to the internal testing track and prod does not exist yet
- **WHEN** the owner installs Denz from Play on the S25 Ultra and signs in
- **THEN** the app starts, sign-in to dev succeeds and a workout can be logged

#### Scenario: Local build replaced by the Play build
- **GIVEN** a device has a local build signed with the shared debug key, and its data is synced to dev or saved in a full backup
- **WHEN** the owner uninstalls it, installs Denz from Play, and signs in to dev or restores the backup
- **THEN** the earlier workouts are shown

### Requirement: Play-installed builds sign in to prod
Builds installed from Google Play are signed with Google's app signing key. Once prod exists, the prod sign-in configuration SHALL accept builds signed with the app signing key and SHALL NOT accept builds signed with the shared debug key.

#### Scenario: Tester signs in with a Play-installed build
- **GIVEN** a tester installed Denz from the closed testing track
- **WHEN** the tester signs in with email and one-time passcode
- **THEN** sign-in succeeds against the prod environment

#### Scenario: Debug-signed build against prod
- **GIVEN** a build signed with the shared debug key is configured for prod
- **WHEN** a user tries to sign in
- **THEN** the prod environment refuses the sign-in redirect

### Requirement: Every uploaded build has a unique increasing version
Each release bundle SHALL carry a version name of the form MAJOR.MINOR.PATCH and a version code derived from it, so a higher version name always gives a higher version code. Each uploaded bundle SHALL be traceable to the exact source it was built from. The first internal testing release SHALL be 0.1.0 with version code 1000, and closed testing releases SHALL continue above it.

#### Scenario: Version code follows the version name
- **GIVEN** the version name is 1.2.3
- **WHEN** the release bundle is built
- **THEN** its version code is greater than the version code of 1.2.2 and of 1.1.99
- **AND** less than the version code of 1.3.0

#### Scenario: First version
- **GIVEN** the version name is 0.1.0
- **WHEN** the release bundle is built
- **THEN** its version code is 1000 and lower than that of 0.1.1

#### Scenario: First closed testing release continues the internal track versions
- **GIVEN** the internal testing track already has 0.1.0 with version code 1000
- **WHEN** the first closed testing release is built
- **THEN** its version name is higher than 0.1.0 and its version code is higher than 1000

#### Scenario: Version not increased
- **GIVEN** a change that alters the version sets a version lower than or equal to the version on `main`
- **WHEN** the checks run
- **THEN** the checks fail and name both versions

#### Scenario: Invalid version name
- **GIVEN** the version name is not MAJOR.MINOR.PATCH or a part is out of range
- **WHEN** the build runs
- **THEN** the build fails and names the invalid value

#### Scenario: Version shown in the app
- **WHEN** the user opens Settings > About in a release build
- **THEN** the version name and version code of the installed build are shown

#### Scenario: Uploaded build traced to source
- **GIVEN** a release bundle was uploaded to Google Play
- **WHEN** someone looks up its version name in the repository
- **THEN** exactly one tagged commit matches it

### Requirement: Release builds use the prod environment
Once the prod environment exists, release builds SHALL use the prod backend, the prod sign-in tenant and the prod privacy and account deletion pages. Debug and test builds SHALL keep using dev. Data SHALL never be copied between dev and prod.

#### Scenario: Release build talks to prod
- **GIVEN** prod exists and a user is signed in on a release build
- **WHEN** data syncs
- **THEN** it is stored in the prod environment only

#### Scenario: Debug build talks to dev
- **GIVEN** a signed-in user on a debug or test build
- **WHEN** data syncs
- **THEN** it is stored in the dev environment only

#### Scenario: Privacy link in a release build
- **WHEN** the user opens the privacy policy from Settings > About in a release build
- **THEN** the prod privacy policy page opens in the browser

#### Scenario: Signed out on a release build
- **GIVEN** the user is signed out on a release build
- **WHEN** the user uses the app without network
- **THEN** every feature that does not need an account works and nothing contacts prod

### Requirement: The prod environment mirrors dev and is deployed only with owner approval
A prod environment SHALL exist with the same shape and security posture as dev: backend, storage, a separate sign-in tenant, app registrations without credentials, and the public privacy and deletion pages. Changes to prod SHALL be applied only by the production pipeline, after the owner approves each run.

#### Scenario: Prod deployment waits for the owner
- **GIVEN** a change to the backend or infrastructure is merged to `main`
- **WHEN** a prod deployment is requested
- **THEN** nothing is changed in prod until the owner approves that deployment

#### Scenario: Prod health after deployment
- **WHEN** a prod deployment completes
- **THEN** the prod health endpoint reports ok with the deployed version
- **AND** the prod privacy and account deletion pages return the configured contact email

#### Scenario: Dev and prod accounts are separate
- **GIVEN** a person has a dev account
- **WHEN** they sign in on a release build for the first time
- **THEN** they sign up as a new prod account with no dev data

#### Scenario: Internal-track install signed in to dev is updated to a prod release
- **GIVEN** an install from the internal testing track is signed in to a dev account and holds local data
- **WHEN** it is updated to a release build that uses prod
- **THEN** all local data is kept and the app keeps working offline
- **AND** nothing is sent to dev or prod until the user signs in to prod
- **AND** after the user signs out keeping local data and signs in to prod with no prod data yet, the local data is uploaded to the new prod account (assumed)

### Requirement: Release bundles are optimised and ship startup profiles
Every release bundle SHALL be code-optimised and resource-shrunk, SHALL contain the baseline and startup profiles, and SHALL carry the mapping data that lets Google Play show readable stack traces. A release bundle missing any of these SHALL fail the release checks.

#### Scenario: Release checks pass
- **WHEN** the release bundle is built on a pull request
- **THEN** the checks confirm that it is optimised and shrunk, contains the baseline and startup profiles, and contains the mapping data

#### Scenario: Profile missing
- **GIVEN** the release bundle does not contain the baseline profile
- **WHEN** the release checks run
- **THEN** they fail and name the missing profile

### Requirement: Release bundles contain no debug or test code
A release bundle SHALL NOT be debuggable, SHALL NOT contain debug-only checks, test fakes or test hooks, SHALL NOT log personal data or tokens, and SHALL allow no cleartext traffic and no app data backup. Any violation SHALL fail the release checks.

#### Scenario: Debuggable release
- **GIVEN** the release configuration is made debuggable
- **WHEN** the release checks run
- **THEN** they fail and name the debuggable flag

#### Scenario: Test fake in release
- **GIVEN** test fake code is reachable from the release bundle
- **WHEN** the release checks run
- **THEN** they fail and name the fake

#### Scenario: Clean release
- **WHEN** the release checks run on a correct release bundle
- **THEN** they report not debuggable, no debug-only checks, no test code, no cleartext traffic and backup disabled

### Requirement: No third-party crash, analytics or advertising code
Release bundles SHALL contain no crash-reporting, analytics, attribution or advertising SDK and SHALL NOT request the advertising ID permission. Crash and ANR data SHALL come only from Google Play's built-in vitals, and the app SHALL send no crash reports itself.

#### Scenario: Forbidden SDK added
- **GIVEN** a change adds a crash-reporting, analytics or advertising library to the release build
- **WHEN** the release checks run
- **THEN** they fail and name the library

#### Scenario: Advertising ID permission merged
- **GIVEN** a library adds the advertising ID permission to the release manifest
- **WHEN** the release checks run
- **THEN** they fail and name the permission

#### Scenario: App crashes in a release build
- **GIVEN** a tester runs a Play-installed build
- **WHEN** the app crashes
- **THEN** the app sends nothing to any crash service
- **AND** the crash appears in Play Console vitals with a readable stack trace

### Requirement: Release bundles meet the Play target API level
Release bundles SHALL target an API level at or above Google Play's current minimum for new apps and updates (API 36 from 31 August 2026). The project's target of API 37 SHALL be checked against that minimum.

#### Scenario: Target below the Play minimum
- **GIVEN** the target API level is set below the Play minimum
- **WHEN** the release checks run
- **THEN** they fail and name both levels

#### Scenario: Current target
- **WHEN** the release checks run with target API 37
- **THEN** the target API check passes

### Requirement: Performance gate before a release to testers or production
Before the first closed testing release, and before every release promoted to production, all performance targets in the specs SHALL be measured on the release candidate. The measurement SHALL use a build with the release's optimisation and profiles, on the reference device where a target names it. A missed or missing result SHALL hold the release until it is fixed or the owner accepts it in the release PR.

#### Scenario: Reference device measurement
- **GIVEN** a release-equivalent build on the S25 Ultra
- **WHEN** the startup and frame-timing benchmarks run
- **THEN** the median cold start is at most 500 ms
- **AND** at least 95% of frames meet the deadline with P99 at most 50 ms

#### Scenario: Target missed
- **GIVEN** a gate result misses a target
- **WHEN** the result is recorded
- **THEN** the release is held until the target is met or the owner accepts the result in the release PR

#### Scenario: Gate not run
- **GIVEN** no gate result exists for the release candidate
- **WHEN** the release is about to be promoted
- **THEN** it is held until the gate has run

#### Scenario: Screen missing from the startup profile
- **GIVEN** a screen has no rules in the committed startup profile
- **WHEN** the gate runs
- **THEN** it fails and names the screen

#### Scenario: Internal testing build
- **GIVEN** a build for the owner's own devices on the internal testing track
- **WHEN** it is uploaded
- **THEN** no gate result is needed

### Requirement: Health disclaimer on first use
On first use on a device, Home's Current view SHALL show a notice that Denz is not medical advice and that the user should consult a professional before starting a training programme. The notice SHALL be the first item of the Current view, above every workout card. It SHALL NOT block any action and SHALL stay visible there until the user acknowledges it once.

#### Scenario: First launch
- **GIVEN** Denz was just installed
- **WHEN** Home is shown
- **THEN** the health notice is shown at the top of Home's Current view with an "I understand" action

#### Scenario: Workout running before acknowledging
- **GIVEN** the user has not acknowledged the notice and a workout is in progress
- **WHEN** Home's Current view is shown
- **THEN** the health notice is shown above the active workout card

#### Scenario: Notice does not block
- **GIVEN** the health notice is shown
- **WHEN** the user switches destinations, edits a plan or starts a workout
- **THEN** each action works without acknowledging the notice

#### Scenario: Not acknowledged yet
- **GIVEN** the user has not acknowledged the notice
- **WHEN** the user returns to Home's Current view later or restarts the app
- **THEN** the notice is shown again

#### Scenario: Acknowledged
- **GIVEN** the user tapped "I understand"
- **WHEN** Home is shown again, also after a restart
- **THEN** the notice is not shown

#### Scenario: Offline and signed out
- **GIVEN** the device has no network and the user is signed out
- **WHEN** the user acknowledges the notice
- **THEN** the acknowledgement is kept

#### Scenario: Another device
- **GIVEN** the user acknowledged the notice on the phone
- **WHEN** the user signs in on the tablet for the first time
- **THEN** the tablet shows the notice until it is acknowledged there

#### Scenario: Accessible notice
- **GIVEN** TalkBack is on or the font scale is 200%
- **WHEN** the health notice is shown
- **THEN** TalkBack reads the full notice and the action, and nothing is clipped

### Requirement: Health disclaimer is always available
The full health disclaimer SHALL be reachable from Settings > About at any time, including after it was acknowledged, and SHALL appear in the store's full description.

#### Scenario: Read after acknowledging
- **GIVEN** the user acknowledged the health notice
- **WHEN** the user opens Settings > About > Health disclaimer
- **THEN** the full disclaimer text is shown

### Requirement: Prod serves only the final privacy policy
The prod privacy policy page SHALL contain the owner's final text with no draft marks. A prod deployment whose privacy policy page still contains a draft mark SHALL fail its checks. The store listing SHALL link to the prod privacy policy page.

#### Scenario: Draft text still present
- **GIVEN** the privacy policy page still contains a draft mark
- **WHEN** a prod deployment's checks run
- **THEN** they fail and name the page

#### Scenario: Dev keeps the draft
- **GIVEN** the privacy policy page still contains a draft mark
- **WHEN** a dev deployment's checks run
- **THEN** they pass

#### Scenario: Store listing link
- **GIVEN** the store listing draft
- **WHEN** the listing checks run
- **THEN** its privacy policy link equals the prod privacy policy page address

### Requirement: Data safety answers match the app
The drafted Data safety answers SHALL declare email address, display name, user id, fitness information and health information (bodyweight, body fat and body measurements) as collected only when the user signs in, used for app functionality and account management, not shared, encrypted in transit, and deletable in-app and on the web. Every data type registered for sync SHALL map to a declared data type.

#### Scenario: Synced data not declared
- **GIVEN** a change registers a data type for sync without a Data safety mapping
- **WHEN** the checks run
- **THEN** they fail and name the unmapped data

#### Scenario: Owner review
- **WHEN** the owner reviews the Data safety draft
- **THEN** it lists each declared data type with collection, purpose, sharing, optionality and deletion answers
- **AND** it gives the prod account deletion page as the deletion link

#### Scenario: Signed-out use
- **GIVEN** a user never signs in
- **WHEN** the user uses Denz
- **THEN** no data leaves the device, which matches the answers

### Requirement: Play declarations are drafted for the owner
The agent SHALL draft every Play Console declaration needed for closed testing (Health apps declaration as Activity and Fitness and not a medical device, content rating answers, target audience 18 and over, no ads, app access with no special access needed, Data safety) for the owner to review and submit.

#### Scenario: Declarations complete
- **WHEN** the owner opens the declarations draft
- **THEN** it covers each required App content section of Play Console with a proposed answer and its reason

#### Scenario: Health apps declaration
- **WHEN** the owner reads the Health apps declaration draft
- **THEN** it declares Activity and Fitness only, covering workout logs and the body measurements recorded by body metrics, and states that Denz is not a medical device

### Requirement: Store listing assets meet Play limits and show real screens
The store listing SHALL have the app name "Denz", a short description of at most 80 characters, a full description of at most 4,000 characters that includes the health disclaimer, a 512 x 512 icon, a 1024 x 500 feature graphic, and phone and tablet screenshots rendered from the app's real screens with sample data only.

#### Scenario: Text too long
- **GIVEN** the short description is longer than 80 characters or the full description longer than 4,000
- **WHEN** the listing checks run
- **THEN** they fail and name the field and its length

#### Scenario: Image size wrong
- **GIVEN** the icon, feature graphic or a screenshot does not meet its required size
- **WHEN** the listing checks run
- **THEN** they fail and name the file

#### Scenario: Screenshots show real screens
- **WHEN** the screenshots are produced
- **THEN** they come from the app's real screens for phone and tablet
- **AND** they contain only sample data and no personal data

### Requirement: Builds reach testers through a closed testing track
Release bundles for user testing SHALL be distributed on a Google Play closed testing track to invited testers only, with a feedback channel. The track SHALL be run so it can satisfy Google's rule for new personal accounts: at least 12 testers opted in continuously for 14 days.

#### Scenario: Invited tester
- **GIVEN** a person is on the closed test's tester list
- **WHEN** they open the opt-in link and accept
- **THEN** they can install Denz from Google Play
- **AND** they can send feedback to the developer

#### Scenario: Not invited
- **GIVEN** a person is not on the tester list
- **WHEN** they search for Denz on Google Play
- **THEN** Denz is not available to them

#### Scenario: Tester count tracked
- **WHEN** the owner checks the closed test
- **THEN** the number of testers opted in continuously for 14 days is known, so production access can be requested later

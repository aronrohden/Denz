# Proposal

## Why

Denz works fully on one device without an account, but the owner trains with a phone and a tablet and wants his data safe in the cloud. Background sync (the next change) needs a signed-in person to sync for, and a server that knows which data belongs to whom. This change adds sign-in now, so `sync` can rely on a proven account, a protected API and clear rules for which data survives the first sign-in. Signing in must never get in the way of training: the app stays fully usable signed out, offline or when sign-in fails, and no local data is lost without the user choosing it.

## What Changes

- **Sign-in from Profile.** The Sign in button in Profile's Account & sync section (a disabled placeholder today) becomes active. Sign-in uses only an email address and a one-time passcode sent to that address. There is no password, no social account and no in-app account form.
- **No secrets anywhere.** The app signs in as a public client. No client secret, certificate or password is stored in the app, the backend, the repository or CI.
- **A separate customer identity directory.** App users live in their own Entra External ID tenant, apart from the workforce tenant that holds the Azure subscription. Creating that tenant is a one-time, owner-approved bootstrap step. The app registrations inside it are defined in infrastructure code: one for the Android app, bound to the app's package `dk.rohden.denz` and its signing certificate (a shared debug certificate now, the release certificate added later), and one for the Denz API, which exposes the permission the app asks for. Identity changes use their own owner-approved plan, with a lighter procedure than bootstrap.
- **A protected API.** The backend accepts calls only with a valid token from the Denz tenant, issued for the Denz API with the Denz permission. A minimal "who am I" endpoint answers for the signed-in person and says whether cloud data already exists for them. The health endpoint stays public. Real data endpoints arrive with `sync`.
- **First sign-in decides which data survives:**
  - no cloud data for the account: the local user becomes the signed-in user, and its data will upload once `sync` exists.
  - cloud data exists and the device has no local data: the app uses the cloud data.
  - cloud data and local data both exist: the user chooses "Use my cloud data (local data will be lost)" or "Stay signed out". An "Export local data first" option is hidden (not shown disabled): the prompt keeps an empty place for it, which the later `full-backup` change fills once personal backup export exists.
  - "Local data" means any record the user created or changed. Records the app created automatically, and never changed, do not count (assumed).
  - local data that was last used with a different account on this device is never handed silently to a new account. The user is asked first (assumed).
- **Signed-in state in Profile.** The Account & sync section shows the signed-in account and a Sign out action. Sign-in stays across restarts. Tokens are refreshed in the background. If the session expires, Profile shows a non-blocking "sign in again" state, and everything else keeps working.
- **Sign-out always asks.** Each sign-out offers "Keep data on this device" (preselected) or "Remove data from this device". Removing leaves a fresh, empty local user. An interrupted removal finishes on the next launch. If the device refuses the removal, the app keeps trying in the background and stays usable. New changes wait in memory until it is done, and a short message says so. They are lost if the app is closed first (accepted by the owner).
- **Failures never block.** No network, a cancelled sign-in, an unreachable backend or an expired session each show a short, non-blocking message. The app stays usable and nothing local changes.
- **Testability.** Automated tests cover the decision rules, the screens, the API's token checks and the infrastructure definitions. A small on-device check proves the app's sign-in configuration is valid without needing the live tenant. End-to-end journeys use a test-only fake sign-in that never ships in release builds.
- **One shared debug signing key.** All developer, test and interim release builds are signed with one committed debug keystore (approved by the owner on 2026-12-23), because sign-in is bound to the signing certificate. Installs made before this must be uninstalled once, which deletes their local data.
- **Delivery in four steps.** The API and identity code merges first, then the record of the created tenant, then the API's sign-in settings, and the app last. Until the last step the app keeps its disabled button, so nobody meets a Sign in that does not work.

**Non-goals:**
- Social or other identity providers (Google, Apple, Facebook, Microsoft accounts) and password sign-in. Social providers need a separately approved change.
- Data sync, upload or download. "Use my cloud data" and "local user becomes the signed-in user" only record the decision. `sync` moves the data.
- Account deletion and the privacy pages (`account-deletion`).
- Personal backup export. "Export local data first" stays hidden until `full-backup`.
- Several accounts on one device at the same time, and switching accounts without signing out.
- A production identity tenant. Only dev is created now. Prod comes with the prod environment.
- Custom sign-in page branding or a custom sign-in domain.
- Changes to how bootstrap plans are made. The finished change `bootstrap-native-planning` provides that procedure, and this change only uses it.
- Automated sign-in with a real account in CI. The owner verifies real sign-in by hand (see Impact).
- A signed-in startup benchmark (owner decision 2026-12-23). Benchmarks stay signed out, and a test proves that startup does no sign-in work.

## Capabilities

### New Capabilities
- `authentication`: signing in with email and one-time passcode from Profile, the signed-in, signed-out and "sign in again" states, the first-sign-in decision about local and cloud data (including what counts as local data), sign-out with keep or remove, failure handling that never blocks the app, the protected API with its "who am I" endpoint, and the secretless, code-defined identity setup (customer tenant and app registrations).

### Modified Capabilities
- `profile`: the Account & sync section offers an enabled Sign in button while signed out, instead of the disabled placeholder.
- `local-user`: a fresh local user also replaces the old one when the user removes all data from the device, and that removal erases records instead of keeping tombstones.
- `cloud-infrastructure`: the customer tenant is the one exception to the naming and region rules, the static checks also cover the identity root and must check identity plans, identity planning accepts the same small state-loss risk as bootstrap planning, and the Android app may call the backend for a signed-in user.

## Impact

- **Code**: Android `dk.rohden.denz.auth` feature (sign-in, decision, sign-out), Profile's Account & sync section, one shared order for local-user writes, startup recovery and removal, a first network client for the one "who am I" call, a test-only build type with a fake sign-in for end-to-end flows. Backend: token validation for protected endpoints and the "who am I" endpoint, plus the committed API description. Infrastructure: the customer tenant in bootstrap with its policy and owner-tooling entries, a new identity root for the app registrations, and the backend's sign-in settings in the dev environment. CI: the identity root in the infrastructure checks, and Android checks when the API description changes.
- **APIs**: adds an authenticated "who am I" endpoint to the API contract. It is a non-breaking addition. `GET /api/health` is unchanged.
- **Dependencies**: MSAL Android (binding stack), Retrofit + OkHttp with kotlinx.serialization (approved by the owner) and Microsoft.Identity.Web (approved by the owner). Anything else is flagged for owner approval in design.md.
- **Dependencies on other changes**: `app-shell`, `local-user-settings`, `azure-foundation` and `bootstrap-native-planning` are done and archived, so nothing blocks this change. Creating the tenant is the first live use of the new bootstrap planning with a real change. `sync` builds on the account, the API protection and the first-sign-in outcome. `sync` and `account-deletion` need a small plan update for the changed sign-out recovery. `full-backup` later fills the prompt's empty "Export local data first" place; this change does not depend on it.
- **Offline behaviour**: everything except the sign-in action itself works offline and signed out, as before. Sign-in needs network and says so without blocking. Sign-out works offline.
- **Sync**: no data moves in this change. It defines the account that `sync` syncs for and records whether local data is kept or replaced on the first sign-in.
- **Performance**: no sign-in or network work on app start, and nothing on the main thread. Sign-in runs in the background with visible, non-blocking progress. The token check adds little latency to protected API calls; the post-deploy check reports it without failing on it.
- **Security**: high impact. It adds the app's first network use, its first account, tokens on the device and the first protected endpoint. design.md covers token theft, redirect hijacking, account mixing on shared devices and accidental wiping. The setup stays secretless.
- **Cost**: no new paid resource. The customer tenant is free below 50,000 monthly active users, inside the owner-approved dev estimate. The extra endpoint calls fit the existing Functions free grant.
- **Owner steps**: the owner signs in, privately reviews the tenant plan and each identity plan and approves each separately, confirms the applied record, creates the user flow and exports it for checking (or asks the local agent to do so under the owner's sign-in), approves deployments in GitHub, and checks real sign-in with an email address and passcode on the S26 Ultra before the app part merges. The local agent runs Terraform, including separately approved state setup and any approved import.

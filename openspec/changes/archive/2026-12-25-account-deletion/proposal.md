# Proposal

## Why

Once `sign-in` and `sync` exist, people can create a Denz account and store their training data in the cloud. Google Play's User Data policy requires every app that lets users create an account to offer two things: an in-app path to delete the account and its data, and a public web resource where users can request deletion without reinstalling the app. Play's Data safety form also needs a privacy policy URL. Without this change Denz cannot be published, and a user who wants to leave has no way to remove their data or their sign-in identity. Deleting an account destroys data for good, so the experience must be clear and deliberate. It must never take away local data the person chose to keep, and it must never freeze the app.

## What Changes

- **Delete account from Profile**: while signed in, Profile's Account & sync section offers "Delete account". It opens a dedicated screen that explains in plain words what is deleted, what stays, and that the deletion cannot be undone.
- **Local data choice**: the user chooses to keep the data on this device as a signed-out local user (preselected, assumed) or to remove it from this device too.
- **Deliberate confirmation instead of an "are you sure?" dialog**: the person acknowledges that the deletion is permanent, then confirms their identity by signing in again with their email one-time passcode (assumed). Undo is impossible here, so the app-wide "undo over confirmation" rule cannot apply. A deliberate, accessible step on its own screen replaces the confirmation dialog.
- **Deletion needs network, the UI never waits**: offline, the app says deletion needs a connection and changes nothing. Once confirmed, the deletion runs in the background with a visible, non-blocking status in Profile. It survives app restarts and lost connections, and the rest of the app stays usable. Sync stops right away.
- **Cloud data deleted, idempotently**: the backend deletes every cloud record that belongs to the signed-in account (including tombstones), and only that account's records. Repeating a request after a timeout or retry gives the same result and never fails because something is already gone.
- **Sign-in identity deleted**: the account's Entra External ID user is removed (permanently, not just moved to the recycle bin) within a stated period (30 days, assumed) through a documented owner procedure. Until then the account is blocked: the API refuses it, and signing in with it shows that the account is being deleted. Removing the identity automatically and without secrets is not possible with External ID today (see design), so the owner procedure is the conservative default (assumed).
- **Other devices**: a second device still signed in to the deleted account stops syncing, signs out, keeps its local data, and tells the user why.
- **Public account deletion page**: served by the existing backend. It names Denz, explains the in-app path, explains how to request deletion by email without the app, and lists what is deleted, what is kept and for how long. It has no forms and no sign-in.
- **Public privacy policy page**: served by the existing backend from a content outline. The final legal text is provided by the owner.
- **Privacy policy link in the app**: Settings > About > Privacy policy opens the privacy policy page. This replaces the "Available in a later version" placeholder from `local-user-settings`.
- **Privacy contact email**: a configured value that both pages show. The owner has provided it: `GDPR@rohden.dk`. Pages and deployment refuse to go live without a value.
- **Requests by email**: the owner procedure also handles deletion requests sent from the account's email address. It deletes the same data and the identity within the stated period.

### Non-goals

- **Exporting data before deletion**. Personal export arrives with `full-backup`. The deletion screen does not offer it.
- **Admin tooling** beyond the minimal owner deletion procedure: no admin web UI, no admin API, no support dashboard.
- **Deleting an account from the web page itself**: no web sign-in, form or self-service deletion on the web. Web requests go by email.
- **A grace period, undo or account recovery** after deletion is confirmed.
- **Deleting data that was never in the cloud for a signed-out user**: signed-out users already control their local data, and uninstalling removes it.
- **Final legal wording** of the privacy policy, the Play Data safety form answers and store listing. The owner provides the text. `play-readiness` covers the form and the listing.
- **Fully automated identity deletion** using a stored secret or certificate, or the paid M2M add-on. This needs an explicit owner decision and a later change.
- **Third-party deletion requests**: crash data in Play Console vitals and Google's own data are governed by Google.

## Capabilities

### New Capabilities
- `account-deletion`: deleting a Denz account from the app (entry point, consequences screen, local data choice, deliberate confirmation with re-authentication, online-only, non-blocking background progress, local outcome), idempotent server-side deletion of the account's cloud data limited to that account, removal of the sign-in identity within a stated period and blocking the account until then, the behaviour of other signed-in devices, handling of deletion requests by email, the deletion record's retention, the public account deletion and privacy policy pages with the configured contact email, and the in-app privacy policy link.

### Modified Capabilities
- `authentication`: the public account deletion and privacy policy pages join the health endpoint as the only API endpoints that need no bearer token. A valid token of a deleted account is refused as gone, also by "who am I", and a request is refused as temporarily unavailable when the deletion record cannot be checked.
- `app-settings`: the Privacy policy entry in About is no longer a placeholder that opens nothing. It opens the privacy policy page in the browser.

## Impact

- **Code**:
  - Android: a new `account` deletion feature in the app (Profile entry, deletion screen, background deletion work). It extends the account state from `sign-in` and the sync scheduling from `sync`, and changes the About privacy entry.
  - Backend: an account deletion endpoint, the deleted-account guard on authenticated endpoints, and the two public pages.
  - Infrastructure: the deletion record table and the owner's data role are added to dev with the local dev apply command, after the owner's yes to the plan it shows. The contact email setting follows the protected backend deployment. Deletion operations stay with the owner.
  - Owner procedure: a small command-line tool and its documentation in `AGENTS.md`.
- **APIs**: one new authenticated operation and two anonymous page routes in the committed OpenAPI description. Existing authenticated operations gain a "gone" response for deleted accounts. All additive.
- **Dependencies**: no new libraries expected. It reuses MSAL, Retrofit/OkHttp, WorkManager, Microsoft.Identity.Web, `Azure.Data.Tables` and `Azure.Identity`. Any other dependency is flagged for owner approval in design.md.
- **Dependencies on other changes**: `app-shell`, `local-user-settings` (Profile, Settings About, local data wiping conventions), `azure-foundation` (Function app, storage, OpenAPI gate, deploy smoke), `sign-in` (account state, MSAL, token validation, sign-out keep/remove behaviour) and `sync` (the per-user cloud data table, device sync bookkeeping, background sync scheduling, sync status and the generated API client). All must be applied first. This change adds small hooks to `sync`'s code (pause sync while a deletion is pending, handle "account gone", clear sync bookkeeping) without changing sync's specified behaviour.
- **Offline behaviour**: deleting an account inherently needs the network. Offline, the action is refused with a message and nothing changes. All other features keep working offline. A deletion already confirmed waits in the background for a connection. Local data is removed (if chosen) only after the cloud deletion is confirmed. Signed-out use is unaffected.
- **Sync**: sync stops as soon as a deletion is confirmed. The backend refuses all further sync for a deleted account. Kept local data is treated as never uploaded, so it can be uploaded to a different account later. Other devices stop syncing when they learn the account is gone.
- **Performance**: no work on app start. All deletion work runs off the main thread with a non-blocking status. The backend adds one small lookup per authenticated request to block deleted accounts. Targets and how they are measured are in design.md.
- **Security**: flagged for security review. This is a destructive, irreversible operation on personal and health-adjacent data. Authorisation is limited to the token's own account, never a client-supplied id. Deletion needs re-authentication in the app. The web pages are static, with no forms or cookies. The identity is removed through the owner's interactive, secretless sign-in, and no secret, certificate or new CI privilege is added. The design's Security section covers assets, trust boundaries, abuse, least privilege and the audit record.
- **Cost**: no new resource with a running cost. A table in the existing storage account, a few executions and transactions inside the approved dev estimate. The paid External ID M2M add-on is deliberately not used.
- **Owner actions**: the privacy contact email is provided (`GDPR@rohden.dk`) and is committed during implementation. Before Play release, provide the final privacy policy text. Run the deletion procedure on the stated schedule (recorded in `AGENTS.md`).

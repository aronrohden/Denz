# Design

## Context

This change builds on five earlier changes and reuses their decisions without redefining them:
- `app-shell`: `DenzScaffold`, `PinnedActionBar`, `DenzTopAppBar`, `DenzIcons`, the snackbar host, the Konsist rules, `quickCheck`, StrictMode, the Maestro smoke flow and the CI jobs.
- `local-user-settings`: `DenzDatabase` and the sync-ready entity convention (D3), the storage split with `device_preferences` in DataStore (D5), `ensureLocalUser()` and `LocalUserInitializer` (D6), and the Profile and Settings screens (D10).
- `azure-foundation`: `stdenzdevswc`, `func-denz-dev-swc` and its user-assigned identity `id-denz-dev-swc` (D5), `TableServiceClientFactory` (D8), the OpenAPI gate (D9), `mock_provider` tests (D10), the policy scans (D11), the bootstrap root and its grants (D4) and the deploy smoke (D13).
- `fast-dev-infra-apply`: the dev apply command `infra/apply-dev.ps1` with its two-step form for agents (D1, D2), and the drift check that compares dev with `main` (D5). It replaces the local apply procedure of `azure-foundation` D4.
- `sign-in`: `AccountRepository` and `AccountState` (D7), `AuthClient`/MSAL with `Prompt.LOGIN` (D8), `LocalDataWiper` and the `pending_sign_out` recovery (D9), `NetworkMonitor` and the OkHttp/Retrofit setup (D10), the default-deny `AuthenticationMiddleware` with `DenzUser` (D11), the owner-controlled `infra/identity` root and the owner's interactive session in the external tenant (D5), and the e2e fakes (D15).
- `sync`: the single cloud table `userdata` with PartitionKey = `oid` holding data rows, `~c|…` change entries and the `~meta` counter (D6), the device-local Room tables `sync_state` (with `account_id`) and `sync_rejection` and the account-binding reset of `synced_revision` (D12), the WorkManager work `sync`, `sync-held` and `sync-periodic` with `SyncScheduler.cancelAll()` and `SyncTriggers` (D13), `onSignedIn()` and the sync-only OkHttp client with `AccountRepository.silentToken()` (D14), `SyncStatusRules`/`SyncStatusRepository` (D15), the generated client (`SyncApi`, and `AccountApi` with the "who am I" call `getMe`) (D16), the Konsist rules (D17) and `FakeSyncApi` in `src/e2e` (D18). The few hooks this change adds to sync's code are listed in D11 as "adds to `sync`".

See proposal.md (Why) for motivation and `specs/account-deletion` for the required behaviour. Constraints that shape this design:

- **Facts checked on Microsoft Learn (2026-12-15):**
  - Graph `DELETE /users/{id}` moves a user to the recycle bin for 30 days. `DELETE /directory/deletedItems/{id}` removes it permanently. Least-privileged application permission for both: `User.DeleteRestore.All`.
  - External tenants support create, update and delete of customer users through Microsoft Graph, and app-only access through application permissions.
  - Machine-to-machine (client credentials) authentication in an external tenant needs the **M2M Premium add-on**. It is billed per transaction and has no free tier. It is configured with a client secret or certificate.
  - A managed identity can only be a federated credential on an app registration in **its own tenant**. Reaching another tenant needs a *multitenant* app provisioned there. The External ID deployment guide states that External ID does not support multitenant applications.
  - Deleting a user in the admin center needs at least the User Administrator role in that tenant.
- **Facts checked on Google Play Console Help (answer 13327111):**
  - Apps that allow account creation must provide an in-app path to delete the account and its data, plus a working web link where users can request deletion without reinstalling the app.
  - The web resource must name the app or developer, must make the deletion path prominent, and may use a customer-service email.
  - Retention of any data must be disclosed. Requests should be completed "within a reasonably quick period" that users are told about.
- **Conclusion on identity removal:** the backend's managed identity lives in the workforce tenant, so it cannot obtain a Graph token for the external tenant without one of two things:
  - a stored secret or certificate, plus the paid M2M add-on, or
  - a cross-tenant federation that External ID does not support.
  Neither is secretless and free, so automated identity removal is not built (assumed, owner decision in Open Questions). The identity is removed by an owner procedure that runs with the owner's own interactive, MFA-protected sign-in, as for `sign-in`'s identity root (D3).
- **Privacy contact email:** provided by the owner: `GDPR@rohden.dk`. It is committed in `infra/env/dev.tfvars` during implementation (D8).
- **No new libraries** are expected (D1). Graph is called with plain REST.

## Goals / Non-Goals

**Goals:**
- One server-side deletion path (`AccountEraser`), used both by the API and by the owner tool, so in-app and email requests delete exactly the same data. It is tested once against Azurite.
- A durable **deletion record**, written before any data is removed. It blocks the account (D7), makes every step idempotent, and is the only audit trail. Nothing depends on logs, which are not retained without App Insights.
- Destruction is safe by construction:
  - nothing local is removed before the cloud confirms,
  - a started deletion resumes after process death,
  - sync is stopped before the request is sent,
  - unknown user-data tables are caught by a test, not forgotten.
- No added work on app start, and no main-thread I/O.

**Non-Goals:**
- No automated identity removal, no Graph SDK, no Key Vault, no secret.
- No admin API or admin UI. The owner tool talks to Azure directly with the owner's identity.
- No web form, web sign-in or cookie on the public pages.
- No notification or email sent to the user by Denz. The owner replies to email requests by hand.
- No change to how `sync` merges data, beyond stopping, refusing and resetting described here.

## Decisions

### D1. Dependencies and lean-architecture justification

| Dependency | Where | Use | Status |
|---|---|---|---|
| MSAL Android, Retrofit + OkHttp + kotlinx.serialization, WorkManager, Hilt, DataStore, Room | app | re-authentication, API call, background deletion, pending state | Already in use (binding stack or approved) |
| `Microsoft.Identity.Web`, `Azure.Data.Tables`, `Azure.Identity` | backend | token validation, table access, owner credentials (`AzureCliCredential`) | Already in use |
| `System.Net.Http` + `System.Text.Json` | owner tool | a few Graph REST calls (D3) | Part of .NET |
| `azurerm` provider (pinned) | infra | the deletion record table and app setting | Already in use |

Deliberately not added:
- `Microsoft.Graph` SDK: a few REST calls do not justify a large dependency.
- a HTML template engine: two static pages with one placeholder each.
- AndroidX Browser/Custom Tabs as a direct dependency: a plain `ACTION_VIEW` intent is enough (D12).

### D2. Architecture overview

```
Android app
  account.ui     AccountDeletionScreen + ViewModel (Profile graph), Account & sync rows
  account.data   AccountDeletionRepository (start, state), AccountDeletionWorker (WorkManager),
                 AccountGoneHandler (410 from any call), AccountLocalFinisher
  auth.data      (sign-in) AccountRepository + AccountState.Deleting, AuthClient (+ reauthenticate), LocalDataWiper
      | POST /api/account/deletion  (bearer token, body {"confirm":"delete-my-account"})
      v
func-denz-dev-swc
  AuthenticationMiddleware (sign-in) -> DeletedAccountGuard (new) -> functions
  Account/AccountDeletionFunction -> AccountEraser -> tables in stdenzdevswc
  Pages/PrivacyPageFunction, Pages/AccountDeletionPageFunction (anonymous GET/HEAD, HTML)
      |
  stdenzdevswc tables:  userdata (sync, PK = oid)   accountdeletion (new, PK = oid)

Owner workstation (interactive az login, two tenants)
  backend/tools/Denz.AccountTool  -> same AccountEraser (tables, workforce tenant)
                                  -> Graph REST (external tenant): find user, delete, purge
```

### D3. Identity removal through an owner procedure (assumed)

- Why not automated: see Context. Both possible automations need an owner decision: a stored credential (security exception) and the paid M2M add-on (cost approval). The specs say "within 30 days", so adding automation later changes neither specs nor the app.
- `backend/tools/Denz.AccountTool` (a .NET 10 console project in the backend solution, never deployed) offers these commands:

| Command | Effect |
|---|---|
| `pending` | lists deletion records without `IdentityDeletedAt`, oldest first, with their age. Exits non-zero if any record is older than 21 days (assumed early warning) |
| `complete` | for each pending record: run `AccountEraser.EraseAsync(oid)` until the partition is empty, set `DataDeletedAt` if missing, call Graph `DELETE /users/{oid}`, then `DELETE /directory/deletedItems/{oid}`, then set `IdentityDeletedAt`. A user that is already gone counts as deleted (idempotent). After a delete in the same run, a 404 from the recycle bin is retried, up to five attempts, because Graph replicates with a delay. If the purge is still not confirmed, the record stays pending and the command exits non-zero. Stops on the first other error and reports it |
| `request` | asks for the address at a prompt, so it never lands in the shell history or a process list. Resolves the external tenant user with `GET /users?$filter=identities/any(i:i/issuerAssignedId eq '<address>' and i/issuer eq '<tenant>.onmicrosoft.com')`, falling back to `mail eq '<address>'`. The address is OData-escaped. It reports "no account" and stops if there is no match, and refuses if there is more than one. It then writes the deletion record (same as the API) and runs `complete` for that oid |
| `prune` | deletes deletion records whose `IdentityDeletedAt` is more than 30 days ago |

- Safety checks. A wrong id would delete a real person or the owner's own access, so the tool refuses instead of guessing:
  - It accepts only GUIDs as record keys. A record with any other key stops the command before Graph is called with it.
  - Before it writes a record or deletes anything for an account, it reads the user from Graph. It refuses the signed-in operator, anyone who holds a directory role, and a user without a local identity from the pinned issuer.
  - A refusal deletes nothing, leaves an existing record pending and exits non-zero.
- Credentials:
  - Graph: `AzureCliCredential` with `TenantId` = external tenant. The owner first runs `az login --tenant <external> --allow-no-subscriptions`. The owner, who created the tenant, holds Global Administrator there. User Administrator would be enough (recorded for a later least-privilege clean-up).
  - Tables: `AzureCliCredential` with the workforce tenant, through the existing `TableServiceClientFactory` code path for an explicit credential.
  - No credential is stored. Tokens live only in the Azure CLI cache.
- Owner table role: the bootstrap root assigns the owner's user object id `Storage Table Data Contributor` scoped to `stdenzdevswc`. The grant gets its entry in the owner tooling in the same commit (D14). The deploy identity has no RBAC administration rights (`azure-foundation` D4). The owner's yes to the infrastructure plan does not authorize an agent to run the deletion procedure.
- Procedure (in `AGENTS.md`):
  - run `pending` weekly (assumed) and `complete` when it lists anything. Then run `prune`.
  - email requests:
    1. Check that the request came from the address it names.
    2. Send the confirmation question as a new email with a fresh random code, a new one for each request. Type the address by hand and never use Reply, because a Reply-To header can send the question to someone else.
    3. Run `request` only when an answer contains that code. A plain "yes" is not enough: a sender who forges the address can send one without seeing the question.
    4. Answer within 30 days.
  - only the owner runs `request`. Agents never run it, also not after a yes, because only the owner can see the emails.
  - record nothing about the person beyond the mailbox thread. Delete the thread after completion (assumed).

### D4. Deletion record table

- Table `accountdeletion` in `stdenzdevswc`. It is created by Terraform through the management plane (`azurerm_storage_table`, or `azapi` as for `health` if needed). The name follows the `health` precedent: table names allow no hyphens and are not separate billable resources, so the `<abbrev>-denz-<env>-<region>` pattern does not apply (recorded exception, assumed). Tables have no tags.
- Entity: PartitionKey = `oid`, RowKey = `deletion`. Properties:
  - `RequestedAt` (UTC),
  - `DataDeletedAt` (nullable),
  - `IdentityDeletedAt` (nullable),
  - `Source` (`app` | `email`).
  No email address, name or token data.
- Write rule: insert-if-absent (`AddEntity`, with 409 treated as "already exists"), so a repeated request keeps the first `RequestedAt`. Updates use `UpdateEntity` with `ETag.All` on single properties. Last write wins is acceptable, because each property is only ever set from null to a time.

### D5. Deletion endpoint

`POST /api/account/deletion`, authenticated (sign-in D11 middleware, scope `Data.ReadWrite`):
1. Body must be JSON `{"confirm":"delete-my-account"}` (assumed literal). Anything else gives 400 with an empty body, before any write. This guards against a client bug calling the endpoint by accident.
2. `oid` comes only from `DenzUser`. Query, route and body ids are never read.
3. Insert the deletion record if absent (D4). From here on, the guard (D7) blocks the account.
4. `AccountEraser.EraseAsync(oid, budget: 20 s)` (assumed budget, well inside the 230 s HTTP limit and the client's 30 s call timeout):
   - for each table in `UserDataTables` (today only sync's `userdata`): query the partition `PartitionKey eq '<oid>'` selecting only keys, in pages of 1,000. This removes every RowKey kind in the partition: data rows and tombstones, `~c|…` change entries and the `~meta` counter (sync D6).
   - delete in entity-group transactions of up to 100 (all in one partition).
   - 404 on an individual delete counts as success.
   - stop when the budget is exceeded.
5. When every table's partition query returns empty: set `DataDeletedAt` if not set and return 200 `{"status":"completed","identity":"pending"|"removed"}`. Otherwise return 202 `{"status":"inProgress"}`.
6. `Cache-Control: no-store`. Storage failures give 503 with an empty body (retryable). Exceptions are never serialised.

`UserDataTables` is one static list in the backend, created by this change with `userdata` as its only entry. Later changes that add a per-user table append it (D11). An xUnit test parses `infra/bootstrap/storage.tf` (or the Terraform table names exported for tests) and fails if any table other than `health` and `accountdeletion` is missing from the list. This is fail-safe, like `sign-in`'s local data detector.

### D6. Racing writes

A sync request authenticated just before the record exists could still write after the eraser has passed. Three layers handle this:
- the guard (D7) blocks every request that starts after the record insert.
- the eraser re-queries until empty, so a write that lands during the same call is deleted. This includes a push that was already inside sync's ETag retry loop (sync D7 step 8) and recreated the `~meta` counter after the eraser removed it.
- `complete` in the owner tool erases again before the identity is removed, which catches anything written in the seconds after a 200.

No lock or lease is used. Table Storage has none across partitions, and these three layers make the window irrelevant to the outcome the spec requires.

### D7. Deleted-account guard

- `Auth/DeletedAccountGuard` is a second `IFunctionsWorkerMiddleware`, registered after the authentication middleware. For every authenticated function except `AccountDeletionFunction`, it does a point read of (`oid`, `deletion`) in `accountdeletion`:
  - record found: **410 Gone**, empty body, `Cache-Control: no-store`.
  - not found (404): continue.
  - storage error: 503, so a request never proceeds unchecked (fail closed).
- `GET /api/me` is covered automatically, so sign-in with a pending-deletion account gets 410.
- No cache, because a cached "not deleted" would widen the race. The cost is one point read (about 5–20 ms, see Performance) per authenticated request.

### D8. Public pages and the contact email

- Routes (anonymous, `AuthorizationLevel.Anonymous`, `[AllowAnonymous]`, methods `get`, `head`):
  - `GET /api/account-deletion` (assumed path)
  - `GET /api/privacy` (assumed path)
  The `/api` prefix is kept, because changing `routePrefix` would move `health` and break the existing contract. Other methods get the host's 404/405.
- Content: two embedded HTML resources (`Pages/account-deletion.html`, `Pages/privacy.html`), English, with one placeholder `{{contactEmail}}`. It is replaced with the HTML-encoded value, and the `mailto:` link is URL-encoded. No other request data is ever reflected. The pages have no script and no form, and use a small inline `<style>`.
- Headers:
  - `Content-Type: text/html; charset=utf-8`.
  - `Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'`.
  - `X-Content-Type-Options: nosniff`, `Referrer-Policy: no-referrer`.
  - `Cache-Control: public, max-age=3600` (assumed).
  - No `Set-Cookie`.
  HTTPS-only and HTTP redirect come from the Function app (azure-foundation D5).
- Account deletion page outline:
  1. "Delete your Denz account" heading, naming Denz and the developer as on the store listing.
  2. In the app: Profile > Delete account, sign in to confirm, choose whether to keep data on the phone.
  3. Without the app: email the contact address from the account's email address, with the subject "Delete my Denz account". You will get a reply asking you to confirm.
  4. What is deleted: all Denz data stored in the cloud for the account, and the sign-in identity (email address).
  5. What is kept: data on your own devices until you remove it or uninstall, and a deletion record (an internal account number and dates only) for 30 days after completion.
  6. When: cloud data at once for in-app requests, everything within 30 days.
  7. Link to the privacy policy.
- Privacy policy outline (draft headings with short placeholder paragraphs marked "Draft. Final text provided by the owner."). The final legal text is supplied by the owner before Play release, without spec changes:
  1. Who we are.
  2. What we collect: account email, training data, body metrics, settings.
  3. Why.
  4. Where it is stored: Azure, Sweden Central, and Entra External ID in the Europe data location.
  5. How long.
  6. Who it is shared with: no one, apart from processors Microsoft and Google Play.
  7. No ads or tracking.
  8. Your rights, with deletion linking to the deletion page.
  9. Children.
  10. Changes.
  11. Contact.
- Contact email:
  - Terraform variable `privacy_contact_email` with **no default** and a validation that it matches a simple email pattern. `env/dev.tfvars` must set it, so plan and apply fail without it. The dev value is `GDPR@rohden.dk`.
  - App setting `Privacy__ContactEmail`.
  - The backend validates it once at start with `MailAddress` parsing. If it is missing or invalid, both page functions return 503 with a plain "temporarily unavailable" body.
  - The deploy smoke (D15) fails unless both pages return 200 and contain the configured address.
- The email address is not a secret. It is public on the pages by design.

### D9. Android: starting a deletion

- `AccountState` (sign-in D7) gains `Deleting(waitingFor: None | Connection | SignIn | Error)`. It is derived from the DataStore key `pending_account_deletion` (`keep` | `remove` | `elsewhere`) plus the worker's state. `elsewhere` is not a user choice: `AccountGoneHandler` writes it when another device deleted the account (D11), and the data is kept. The initial value is still read from DataStore only, so Profile renders in its first frame.
- `AccountDeletionViewModel.onDeleteClicked(activity)`:
  1. If `NetworkMonitor.isOnline()` is false: emit the offline message and stop.
  2. `AuthClient.reauthenticate` for the linked account, with its username as login hint: a new method that opens the sign-in page with `Prompt.LOGIN` and does not sign the current account out first.
     - The existing `signIn` cannot be used here: `MsalAuthClient.signIn` signs a cached account out before the page opens. A cancel would then leave the linked account without a session and stop sync, but the spec says that nothing is deleted and sync continues.
     - `MsalAuthClient` implements it with MSAL's single-account `signInAgain`, which keeps the cached account. When no account is cached (possible in the "Sign in again" state), there is nothing to keep and it signs in as `signIn` does.
     - Cancel: back to the screen with its choices.
     - A different `oid`: `reauthenticate` itself removes the account that signed in, before it returns. The app shows "Use the account you want to delete", and the linked account stays signed in.
       - MSAL makes the account that signed in the current one but keeps the tokens of both, and its `signOut` removes only the current one. The next read of the current account finds the linked one again.
       - Reading the current account can already switch back to the linked one, and a sign-out after that would remove the wrong account. So the sign-in and the removal are serialised with all other MSAL calls, and `MsalAuthClient.signOut` calls MSAL's `signOut` directly, without reading the current account first. "No current account" counts as signed out.
  3. `AccountDeletionRepository.start(choice)`, on the application scope:
     - in one DataStore edit, check that the confirmed account is still linked and that no deletion is pending, and only then write `pending_account_deletion = choice` and `pending_account_deletion_stage = cloud`. Otherwise nothing starts, so a sign-out or a 410 during the sign-in page is never overwritten,
     - `SyncScheduler.cancelAll()` (sync D13: `sync`, `sync-held` and `sync-periodic`, D11),
     - enqueue unique work `account-deletion` (`@HiltWorker`, `ExistingWorkPolicy.KEEP`, expedited with fallback to normal, `NetworkType.CONNECTED`, exponential backoff starting at 30 s).
  4. Navigate up to Profile. The state is now `Deleting(None)`.
- The acknowledgement and choice live in `AccountDeletionUiState` with `SavedStateHandle`. The choice survives rotation. The acknowledgement is reset on each new entry to the screen, but kept across rotation, because a configuration change does not create a new entry.

### D10. Android: background worker and local finish

`AccountDeletionWorker` (`CoroutineWorker`, Hilt-injected):
1. `stage == cloud`:
   - no linked account: there is no account to delete from this device, so go to the local finish. The cloud has not confirmed anything, so the data is kept, whatever the choice was.
   - get a token with `AccountRepository.silentToken()` (sign-in's MSAL `acquireTokenSilent`), through sync's sync-only OkHttp client (sync D14).
     - "Needs sign-in" (`MsalUiRequiredException`): set `waitingFor = SignIn` and return `failure`. The pending key stays. "Sign in to continue" in Profile runs the step 2 re-auth and re-enqueues.
   - call `POST /api/account/deletion` with the generated `AccountDeletionApi` (D13, 30 s call timeout).
     - 200: write `stage = local`, continue.
     - 202 or 503, or a network error or timeout: return `retry`. WorkManager waits for the connection and backoff. Profile shows `waitingFor = Connection` when the constraint is unmet or the last attempt failed on the network.
     - 401: as `MsalUiRequiredException`.
     - 400 or 403: `waitingFor = Error` with "Couldn't delete your account. Try again." and Try again, which re-enqueues. Both are unexpected, because the body and the requested scope are fixed.
2. `stage == local` (`AccountLocalFinisher`, idempotent steps):
   1. `remove`: `LocalDataWiper` (sign-in D9). A completed wipe is recorded in DataStore, and a repeated finish then skips it. Without that record, a retry after a failure in a later step would wipe data the user has stored since.
      `keep` and `elsewhere`: sync-state reset: delete the `sync_state` row and all `sync_rejection` rows in one Room transaction through sync's `SyncStateDao` (D11). The deleted `oid` and its cursor are gone, so sync's account binding (sync D12 step 2) resets `synced_revision = 0` on every registered table at the next link and uploads all kept data to that account. This change writes no raw SQL over synced tables (sync D17).
   2. In one DataStore edit:
      - `previous_account_id = account_id`. The deleted account never returns, and keeping its id makes a later sign-in with another account ask before using the kept data (sign-in D8 rule 4).
      - clear `account_*` and `pending_account_deletion*`, and set sign-in's `token_cleanup_pending`.
      - set the key of the message to show: `account_deleted_message_pending`, or `account_deleted_elsewhere_message_pending` for `elsewhere`.
   3. MSAL `signOut`. It comes after the link is cleared, so a failure or process death here leaves a signed-out device, and `token_cleanup_pending` makes sign-in's existing clean-up remove the tokens later.
   4. Show the signed-out state and the message: "Your account was deleted", or "This account was deleted on another device" for `elsewhere`. The message key is removed once the message was shown or a new account is linked, so a message that was missed appears after the next app start.
- `LocalUserInitializer` (local-user-settings D6, already extended by sign-in for `pending_sign_out`) checks `pending_account_deletion_stage` on each launch:
  - `local`: run the finisher before `ensureLocalUser()`.
  - `cloud`: make sure the unique work is enqueued (KEEP).
- WorkManager persists the work across process death. The DataStore keys make the intent explicit and recoverable, even if work is pruned.
- There is no cancel. Once the cloud call has been attempted, the server may already have deleted the data, so a "cancel" could not be honest.

### D11. Seams in `sync` and `sign-in` code (implementation, not spec deltas)

`sync` is applied first. The following small hooks are **added to `sync`'s code** by this change at apply time:
- **No sync while a deletion is pending**: `SyncEngine.run()` step 1 treats a set `pending_account_deletion` like "not signed in" and returns success. `SyncTriggers`, the app-start enqueue and `SyncScheduler.onSignedIn()` enqueue nothing while it is set. The per-batch binding check (sync D12) also aborts a running batch when it is set, so a batch cancelled by `SyncScheduler.cancelAll()` writes nothing more.
- **Status while deleting**: `SyncStatusRules` treats `AccountState.Deleting` like signed out (Hidden, no navigation dot), so the Profile header never shows "Offline, N changes waiting" next to the "Deleting account" status.
- **410 handling** (`AccountGoneHandler`): `SyncEngine` maps a 410 from push or pull to a typed "account gone" result: it stops the run, returns success (no retry) and calls the handler. The "who am I" call (`AccountApi.getMe`, sync D16) does the same.
  - During sign-in (`AccountApi.getMe`, sign-in D8 step 4): MSAL `signOut`, stay `SignedOut`, local data untouched, message "This account was deleted".
  - While signed in (sync worker): record `pending_account_deletion = elsewhere` with `stage = local`, unless this device already has a pending deletion or another account is linked. Then `SyncScheduler.cancelAll()`, the local finish without wiping (D10 step 2) and the message "This account was deleted on another device".
- **Sync-state reset**: `SyncStateDao` gains one transactional `clearAll()` (deletes the `sync_state` row and all `sync_rejection` rows) if sync does not already provide it. It is the only sync state the keep finish touches (D10).
- **Konsist** (sync D17): the rule "only `sync.data` uses WorkManager APIs" is widened to also allow `account.data` (the deletion worker). The account-boundary rule (`accountBoundaryViolations`), which lets only `profile.ui` and `sync.data` use parts of `auth`, is widened so that the new `account.ui` and `account.data` packages may import `auth`: they need the account state, the re-authentication and the sign-out. The new rule "only `account.data` calls the deletion operation" is added (Security).
- **e2e fakes**: `FakeAccountDeletionApi` lives in `src/e2e` next to `FakeSyncApi` (sync D18). `FakeSyncApi` and the existing "who am I" fake (`FakeAccountApiFactory`) gain a scenario that answers 410.
- **`UserDataTables`** (D5) lists `userdata`. Later changes that add a per-user cloud table append to it, and the completeness test keeps it complete.

### D12. Android UI

- **Profile, Account & sync section** (extends sign-in D14):

| State | Content |
|---|---|
| `SignedIn`, `SignInAgain` | existing content, plus a text button **Delete account** in the error colour (assumed placement: last row of the section, below Sign out) |
| `Deleting(None)` | `StatusIcon` "Deleting account" + inline indeterminate linear progress. No Sign out, no Delete |
| `Deleting(Connection)` | `StatusIcon` "Deleting account" + "Waiting for a connection" |
| `Deleting(SignIn)` | `StatusIcon` "Deleting account" + "Sign in to continue" button |
| `Deleting(Error)` | `StatusIcon` "Deleting account" + error text + Try again |

- **Account deletion screen** (level 3, inside the Profile graph, app-shell transitions):
  - `DenzScaffold` with a top bar "Delete account" and up action.
  - One `LazyColumn` holding:
    1. a warning icon,
    2. the consequences text (account and all cloud data deleted permanently, cannot be restored, other devices stop syncing),
    3. the account email,
    4. a radio group "Keep data on this device" (selected) / "Remove data from this device", with a warning line under Remove,
    5. a full-row checkbox "I understand that my account and cloud data will be deleted permanently" (assumed wording, row is the 48 dp touch target).
  - The `PinnedActionBar` holds the filled **Delete account** button in error colours (`error`/`onError` roles from branding.md), disabled until the box is checked. Messages (offline, different account) use the snackbar host above the action bar.
- **Why a checkbox plus re-authentication instead of a typed word or a hold-to-confirm button** (assumed):
  - typing a word depends on the language and on the keyboard, and is slow at 200% font scale.
  - hold-to-confirm is hard to discover and awkward with TalkBack and switch access.
  - two deliberate, accessible actions on a dedicated screen (check, then tap), followed by proving control of the email address, are harder to trigger by accident than either. Re-authentication also protects against someone using an unlocked phone.
  - undo is impossible for an irreversible server action, which is the exception the "undo over confirmation" principle allows. No modal dialog is used.
- **Privacy policy entry**: Settings > About's placeholder row (local-user-settings D10) becomes a link row with an "opens in browser" trailing icon. Compose has no `Role.Link`, so the icon's description "Link, opens in browser" and the click label "open in browser" tell TalkBack users that it is a link. Tap: `startActivity(Intent(ACTION_VIEW, privacyUrl))`. `ActivityNotFoundException` gives the snackbar "No browser available". `privacyUrl` = API base URL from `auth/dev.properties` + `privacy`, as a `BuildConfig` field. The deletion page URL is generated the same way, for `play-readiness`.

### D13. API contract

- OpenAPI additions (azure-foundation D9):
  - `POST /api/account/deletion` with bearer security, the request schema, and responses 200/202 `AccountDeletionResponse`, 400, 401, 403 and 503.
  - `GET /api/account-deletion` and `GET /api/privacy` with `text/html` 200 and 503 responses and no security.
  - every other authenticated operation gains a `410` response. Their existing `503` now also covers a deletion record that cannot be read.
- All of this is additive. oasdiff reports added operations and added non-success responses as non-breaking (assumed. If it flags the 410 additions, the PR takes the `api-breaking-change` label with that justification).
- Android uses sync's generated client (sync D16). The deletion operation gets its own tag, `AccountDeletion`, so the generator adds `AccountDeletionApi` next to `SyncApi` and `AccountApi`. The tag `Account` is not reused: it belongs to the "who am I" operation, whose generated `AccountApi` (`getMe`) would otherwise gain the deletion call. 410 is mapped to a typed "account gone" result where `SyncEngine` and the "who am I" call handle responses (D11). If sync uses its hand-written fallback (sync D16), `AccountDeletionApi` is hand-written the same way with its contract test.

### D14. Infrastructure

- `infra/bootstrap/storage.tf`: `accountdeletion` table alongside `health` and `userdata`.
- `infra/function.tf`: app setting `Privacy__ContactEmail = var.privacy_contact_email`.
- `infra/variables.tf`: `privacy_contact_email` (no default, validation).
- `infra/env/dev.tfvars`: the value, `GDPR@rohden.dk`.
- `infra/bootstrap`: the owner's `Storage Table Data Contributor` role assignment on `stdenzdevswc` (D3).
- Owner tooling, in the same commit: the table and the grant in the recognised resources (`infra/owner/bootstrap-state.ps1`), and the table scope and the direct grant in `infra/owner/grants.ps1`. The apply command does not need these entries; the drift and grant checks do.
- Table and grant are applied with `infra/apply-dev.ps1` (`fast-dev-infra-apply` D1):
  - The agent runs `-Root foundation -PlanOnly`, shows the summary in the conversation and runs `-Apply <sha256>` only after the owner's yes to that plan in the current conversation.
  - The plan must show exactly two additions. This change deletes nothing, so `-AllowDelete` is not used. Any other change in the plan stops the apply until it is explained.
  - Share only the redacted action summary and outcome.
- Tests (`mock_provider`):
  - the table name,
  - the setting present and its value from the variable,
  - the variable validation rejects empty and malformed values (`expect_failures`),
  - the bootstrap assignment's role, scope and principal.
- The existing negative assertion on secret-like setting names still passes: `Privacy__ContactEmail` contains none of `Secret|Certificate|Password|Key|ConnectionString`.
- The backend identity's roles are unchanged: `Storage Table Data Contributor` already covers the new table.

### D15. Testing approach

| Area (spec requirement) | Test type | Runs in |
|---|---|---|
| `AccountEraser`: all rows incl. tombstones, other partitions untouched, empty partition, >100 and >1,000 rows (batching, paging), budget leads to in-progress then completes on repeat, 404 on delete ignored, racing insert removed by the re-query | xUnit + Azurite | `backend-test` |
| Deletion endpoint: confirm body required (400, nothing written), ids in body/query ignored, 200/202 shapes, idempotent repeat keeps first `RequestedAt`, storage failure 503, no-store, no detail in errors | xUnit (unit with fakes) + Azurite integration | `backend-test` |
| Guard: 410 for every authenticated function when a record exists (reflection over functions), deletion endpoint exempt, `me` returns 410, storage error fails closed (503) | xUnit | `backend-test` |
| `UserDataTables` completeness against Terraform tables | xUnit reading `infra` table names | `backend-test` |
| Pages: content sections present, contact email HTML-encoded (malicious value test), 503 without/invalid email, headers (CSP, nosniff, no cookie), GET and HEAD only, no `<form>` or `<script>` | xUnit + host smoke | `backend-test`, `backend-contract` |
| Owner tool: `pending` ordering and the 21-day exit code, `complete` order (erase before identity), a user that is already gone, purge retries and an unconfirmed purge (record pending, non-zero exit), stop on error, non-GUID record keys, refusal of the operator, directory-role holders and users without a local identity from the pinned issuer (nothing written or deleted), `request` with a prompted address and no match, one match and several matches, OData escaping, `prune` | xUnit + Azurite with a fake Graph `HttpMessageHandler` | `backend-test` |
| Deletion screen: preselected keep, warning on remove, acknowledgement gating and reset, rotation, offline message without sign-in, re-auth cancel and different account (the linked account stays signed in), TalkBack, 200%, tablet, light/dark | Compose on Robolectric + Roborazzi with ATF; ViewModel tests with fake `AuthClient`/`NetworkMonitor` | `quickCheck` |
| Repository and worker: start writes keys, calls `SyncScheduler.cancelAll()` and enqueues, and starts nothing when the account is no longer linked or a deletion is pending; 200/202/503/401/400/403/network paths; a pending deletion without a link finishes locally and keeps the data; a repeated finish does not wipe newer data; process death at each stage (`pending_account_deletion_stage`); keep finish clears `sync_state` and `sync_rejection`, sets `previous_account_id`, and a later link with another account uploads all kept data (sync binding reset); remove finish wipes; sync never runs, never enqueues and shows no sync status while pending | JUnit + Turbine; Robolectric + `work-testing` TestDriver + in-memory Room + temp DataStore + sync's two-device harness | `quickCheck` |
| `AccountGoneHandler` from `SyncEngine` and from "who am I" | Robolectric with `FakeSyncServer`/fake `AccountApi` answering 410 | `quickCheck` |
| Privacy link: intent fired with the URL, no browser available, TalkBack description and click label | Robolectric | `quickCheck` |
| Journeys: delete with keep, delete with remove, offline refusal, second device signed out after 410 | Maestro on the `e2e` build with fake auth (sign-in D15), `FakeSyncApi` (sync D18) and `FakeAccountDeletionApi` scenarios | `android-device` (delete-keep in the smoke set), nightly full |
| Infra: table, setting, variable validation, bootstrap role | `terraform test` with `mock_provider` | `infra-static` |
| Live: both pages 200 with the configured email and the headers, `POST /api/account/deletion` without token gives 401, POST to a page refused, page warm median | `smoke-health.ps1` extended | `deploy-dev` |
| Real end-to-end deletion with a real test account (create by sign-up, delete in app, owner `complete`, sign-up again gives an empty account) | Owner manual check, recorded in the PR | manual |

## Performance

- **Main-thread impact**: none added at app start (no new initializer work unless a deletion is pending). Screen state is in-memory UiState. DataStore writes, WorkManager enqueue, MSAL calls, the API call, wiping and the sync-state reset all run on IO or worker threads. Konsist already bans blocking calls in `ui` packages, and StrictMode runs during the Maestro deletion journeys.
- **Expected latency**:
  - UI reactions within one frame. The "Deleting account" status appears within 100 ms of the re-auth returning (one DataStore write and one state emission).
  - Server, warm: point insert plus partition scan plus batch deletes. About 1–2 s for a typical account (a few hundred records) and at most 10 s for 1,000 records (assumed from about 20–50 ms per batch transaction plus paging). Larger accounts continue in 20 s slices (202).
  - Cold start: up to the 10 s Flex budget (azure-foundation) inside the 30 s client timeout.
  - Guard: one point read per authenticated request, about 5–20 ms server-side, target at most 50 ms median added.
  - Pages: static, no storage access, warm under 1 s median from a runner (same bound as health).
  - Local finish: `clearAllTables` (remove) or deleting the two small sync bookkeeping tables' rows (keep), under 500 ms for current data sizes (assumed).
- **How measured**:
  - an Azurite xUnit timing test for 1,000 records (asserting within 10 s on the CI runner).
  - the deploy smoke records the page median and the guard overhead (median of 10 authenticated `me` calls is not possible without a token, so the guard overhead is measured in the Azurite integration test as the difference with and without the guard, assumed).
  - the startup macrobenchmark is unchanged.
  - StrictMode in Maestro journeys.

## Security

Flagged for security review (brief item 6). It is ready for the step 0 threat review.

- **Secretless**: confirmed, with no exception requested.
  - The app uses MSAL as a public client.
  - The API validates tokens and calls no downstream API.
  - Storage access uses the backend's managed identity.
  - The owner tool uses the owner's interactive `az login` (MFA) in both tenants, with tokens only in the CLI cache.
  - No secret, certificate, app registration credential, Graph application permission or new CI privilege is added.
- **Assets**:
  - the user's cloud data (including health-adjacent body data from later changes),
  - the sign-in identity,
  - the local data the user chose to keep,
  - the deletion record (pseudonymous oid and dates),
  - the owner's elevated session,
  - the public pages' integrity (Play compliance).
- **Trust boundaries**:
  1. App ↔ Function app (internet, bearer token).
  2. Browser ↔ public pages (anonymous internet).
  3. Owner workstation ↔ storage and the external tenant's Graph.
  4. Email from the public ↔ owner.
  5. Test fakes ↔ shipped code (sign-in D15 rules apply).
- **Authn/authz**:
  - Deletion requires the validated token (issuer, audience, `tid`, scope `Data.ReadWrite`).
  - The target is always the token's `oid`.
  - Every other function is blocked by the guard once a record exists, and the guard fails closed.
  - In the app, deletion additionally needs fresh interactive re-authentication with the same `oid`.
- **Threats and mitigations**:

| Threat | Mitigation |
|---|---|
| Deleting someone else's account (IDOR) | `oid` only from the validated token. Request ids ignored, with tests that put another oid in body, query and route |
| Stolen access token used to delete | Token lifetime is short (tenant default). Same exposure as sync's delete operations. The confirm literal stops accidental calls. Accepted: the server cannot prove the in-app re-auth happened. Re-auth protects the realistic case, an unlocked phone |
| Accidental deletion through a UI or client bug | Dedicated screen, acknowledgement, re-auth, fixed confirm body, no automatic trigger anywhere else (Konsist rule: only `account.data` may call the deletion operation) |
| CSRF / clickjacking on the web | The API uses bearer tokens with no cookies and no CORS, so CSRF does not apply. Pages have no state-changing actions, no forms (`form-action 'none'`), and `frame-ancestors 'none'` |
| XSS / injection in pages | No request data is reflected. Only the configured email is inserted, HTML- and URL-encoded. CSP `default-src 'none'` blocks scripts |
| Abuse of anonymous pages (cost) | Static responses with no storage access, cacheable, and capped by `maximum_instance_count` |
| Fake email deletion request (social engineering) | The request must come from the account's address, and the owner sends a question with a fresh random code to that address, typed by hand, and runs `request` only when an answer contains the code. A forged sender can still send a blind "yes", and with Reply a Reply-To header could even send them the question. The code and the typed address close both ways. Remaining risk: someone who can read the mailbox, who could also sign in with a passcode |
| Data left behind | Fail-safe table list test, re-query until empty, sweep again before identity removal. The `pending` command warns at 21 days |
| Re-use of a deleted account before identity removal | Guard 410 on every operation including `me`. App stays signed out |
| Owner session misuse | Same accepted risk as the bootstrap and identity roots. MFA, no stored credential. The tool has no bulk "delete all" command and acts only on records or one verified email. It refuses non-GUID record keys, the signed-in operator, directory-role holders and users without a local identity from the pinned issuer (D3). `request` is never run by agents |
| Audit without App Insights | The deletion record is the audit trail (requested, data deleted, identity removed), kept 30 days after completion, then pruned. Function logs are not retained (no App Insights or Log Analytics by policy), so no evidence depends on them. The endpoint logs only outcome categories at Information level, never oid, email or tokens |

- **Least privilege**:
  - The backend identity keeps exactly its two roles.
  - The owner gains one data role on one storage account.
  - Graph access is the owner's directory role in the external tenant. User Administrator is the least role needed, Global Administrator is held today (Open Questions).
- **Data at rest**: unchanged posture (Microsoft-managed encryption, shared key off). The dev storage account has no blob versioning or table backup (azure-foundation D5), so deleted entities leave no copies (assumed: Table Storage has no soft delete). The privacy page states this.
- **Data in transit**: HTTPS only, TLS 1.2+.
- **Untrusted inputs**: the deletion request body (exact literal match, size cap of 1 KB, assumed), page requests (method only), the address typed at the owner tool's prompt (OData-escaped, validated as an address), deletion record keys (GUIDs only) and Graph responses (strict parsing; several matches give a refusal).

## Cost

No cost impact: no new resource with a running cost and no paid service. The External ID M2M add-on is deliberately not used.

| Item | SKU / tier | Usage assumptions (dev) | Est. monthly cost (dev) | Pricing source |
|---|---|---|---|---|
| Table `accountdeletion` in `stdenzdevswc` | existing StorageV2 Standard_LRS | a few entities, a few KB | $0.00 (well under $0.01) | https://azure.microsoft.com/pricing/details/storage/tables/ |
| Guard point reads, eraser transactions | existing account | assumed about 10,000 transactions/month with daily sync on 2 devices | about $0.00 (about $0.0004 per 10,000 transactions class 2, assumed) | same |
| Page and deletion executions | existing Flex Consumption | a few hundred/month, inside the free grant | $0.00 | https://azure.microsoft.com/pricing/details/functions/ |
| Graph calls by the owner | Microsoft Graph | a few/month | $0.00 | free with the tenant |
| **Total added** | | | **$0.00** | |

**Prod (later)**: same shape and same negligible cost. It is recorded in the change that adds prod.

**Alternatives considered**:
- Automated identity removal with an app registration in the external tenant plus a certificate or secret and the M2M add-on. Transaction-billed with no free tier, needs a stored credential, and needs Key Vault to hold the credential properly, which is another resource. Rejected for now (Open Questions).
- A separate static website (Storage static website or Static Web Apps) for the pages. A new resource, and the brief says to use the existing Function app.
- A queue for deletions. A new moving part with no need at this scale.

## Risks / Trade-offs

- [The owner forgets to run the procedure and an identity outlives 30 days] → `pending` exits non-zero after 21 days. AGENTS.md lists a weekly check. The account is blocked from day 0, so no data can be added meanwhile. Automation remains an owner decision (Open Questions).
- [External ID behaviour assumptions: user lookup by `identities` filter, and the oid in tokens equal to the Graph user id] → verified during the owner checkpoint with a real test account. The tool refuses ambiguous matches.
- [A sync table added later is not erased] → the `UserDataTables` completeness test fails the build.
- [Racing writes after a 200] → layered mitigation (D6). The owner `complete` sweep runs before identity removal.
- [The guard's extra point read on every authenticated call] → about 5–20 ms, measured. It fails closed, so a storage outage makes the API unavailable rather than letting deleted accounts through. Health already reports storage outages.
- [oasdiff flags added 410 responses as breaking] → label with justification. Clients treat unknown statuses as errors anyway.
- [The privacy policy is a draft outline in dev] → acceptable in dev. `play-readiness` requires the owner's final text before any public release (Open Questions).
- [Kept local data later uploaded to a new account by mistake] → `previous_account_id` makes sign-in ask first (sign-in rule 4). Nothing uploads without that choice.
- [A user loses all copies by choosing Remove] → Keep is preselected, a warning is shown, and the wipe runs only after the cloud deletion is confirmed. Export arrives with `full-backup`.
- [Process death between the server's 200 and `stage = local`] → the next run calls the endpoint again (idempotent 200) and continues.
- [The server's answer is lost (app death, timeout or 202) and the owner removes the sign-in identity before the app retries] → accepted limitation (owner decision: accept and document).
  - The app then needs a new sign-in that can never succeed, so "Sign in to continue" stays in Profile. Signing up again with the same email address gives a different account, which is refused as such.
  - Local data stays usable on the device, but it cannot sync and no other account can be linked. The only way out is to clear the app's data, which also removes the local data.
  - It is rare: the app must stay without a successful retry from the request until the owner's next `complete`. Making `complete` wait seven days was considered and not chosen.
- [Email deletion requests reveal personal data in the owner's mailbox] → the thread is deleted after completion (assumed procedure). The page tells users what to include (only the request).
- Trade-off: no grace period or undo. This is simpler and honest, and matches the spec. Users are warned clearly.
- Trade-off: deletion needs fresh email OTP sign-in, which takes a little longer. Accepted for an irreversible action.

## Migration Plan

1. **Code with fakes**: backend eraser, endpoint, guard and pages (Azurite), owner tool (fake Graph), Android screen, worker and handlers (e2e fakes), Terraform with mock tests. All offline checks green. No Azure dependency.
2. **Commit the privacy contact email** the owner provided, `GDPR@rohden.dk`, to `infra/env/dev.tfvars`. `infra-plan` stays red until then by design.
3. **Foundation**: with the security review done and the required checks green, the agent plans the table and grant from the branch with `infra/apply-dev.ps1 -Root foundation -PlanOnly`, gets the owner's yes and applies that plan with `-Apply <sha256>` (D14). The command's second plan must report that nothing is left. Account deletion remains an owner procedure.
4. **Merge** soon after the apply, because dev shows as drift until then. From a clean clone on `main`, require a clean `verify.ps1 Bootstrap` and `verify.ps1 Grants` before the owner approves the waiting deployment in the GitHub UI. `deploy-dev` then applies the setting, deploys the backend, and smoke-checks both pages and the 401 for anonymous deletion. Finish with `verify.ps1 Protected` for that run.
5. **Owner checkpoint**:
   - sign up a test account on the S26 Ultra and let it sync.
   - delete it in the app with Keep, confirm the phone stays usable and signed out.
   - run `AccountTool pending` and `complete`.
   - confirm the user is gone from the external tenant and the recycle bin.
   - sign up again with the same email and see an empty account.
   - repeat with Remove on the Tab S9. Record the results in the PR.

Rollback: revert the PR. The guard disappears. Deletion records remain but are ignored, and the owner can prune them. Accounts deleted so far stay deleted (irreversible by nature). The pages disappear and the About entry goes back to the placeholder. After the revert, the next foundation plan deletes the table and the grant, and with them the deletion records. That plan needs the owner's explicit yes to those deletions and is applied with `-Apply <sha256> -AllowDelete`; until then the drift check reports drift.

## Open Questions

- **Privacy contact email value** (resolved): the owner provided `GDPR@rohden.dk`. It is committed in `infra/env/dev.tfvars` during implementation (`privacy_contact_email` has no default).
- Final privacy policy text and the developer name shown on the pages: owner-provided before Play release (`play-readiness`). Wording changes need no spec change.
- Automated identity removal: approve a credential exception plus the M2M add-on cost, or wait for a supported secretless cross-tenant option. Specs ("within 30 days") stay the same either way.
- Reduce the owner's external-tenant role from Global Administrator to User Administrator for routine deletions (a separate admin account in the external tenant, assumed later).
- Page paths `/api/account-deletion` and `/api/privacy`, the confirm literal, the 20 s budget, the weekly schedule and the 21-day warning are assumed values that can change without changing the approach.
- `sync`'s table name `userdata` is itself assumed there (sync Open Questions). If it changes, `UserDataTables` follows; the completeness test catches any mismatch.

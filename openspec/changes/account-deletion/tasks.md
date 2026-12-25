# Tasks

## 1. A signed-in account can request deletion through the API, all its cloud data is erased idempotently, and the account is refused from then on

- [x] 1.1 Add `accountdeletion` to `infra/bootstrap/storage.tf` per D4 and D14, with its entries in the owner tooling in the same commit. Use bootstrap mock tests to assert name and parent, authority tests to exclude table management from CI, and the owner fixtures to prove that the drift and grant checks recognise the table. Verify recursive formatting, validation and tests for both roots
- [x] 1.2 Deliver the "The account's cloud data is deleted" and "Deletion requests are idempotent" requirements in the backend `AccountEraser` and the deletion record per design D4–D6:
  - insert-if-absent record that keeps the first request time,
  - partition-only erase of every table in `UserDataTables`, including tombstones, with paging, 100-entity batches and ignored 404s,
  - re-query until empty, time budget giving "in progress", completion only when empty.
  Driven first by xUnit + Azurite tests covering other accounts untouched, empty accounts, more than 1,000 records, an interrupted erase finished on repeat, and a racing insert
- [x] 1.3 Add the `UserDataTables` completeness check per design D5: a test that fails when a Terraform-defined table other than `health` and `accountdeletion` is missing from the list, with sync's `userdata` table registered. Verify it fails when a table is added to Terraform without registering it
- [x] 1.4 Deliver the "Only the signed-in account can be deleted" requirement as `POST /api/account/deletion` per design D5:
  - `oid` only from the validated token, with ids supplied in body, query or route ignored,
  - exact confirm literal required (400 with nothing written), 1 KB body cap,
  - 200 completed and 202 in-progress shapes, 503 on storage failure, `no-store`, no error detail.
  Driven first by unit tests with fakes and an Azurite integration test
- [x] 1.5 Deliver the "A deleted account is blocked" requirement with `DeletedAccountGuard` per design D7: 410 with an empty body for every authenticated function once a record exists (reflection test over all functions), the deletion endpoint exempt, `GET /api/me` returning 410, fail closed with 503 on storage errors, and nothing stored for a blocked account. Include the guard-overhead measurement from the Performance section in the Azurite integration tests
- [x] 1.6 Regenerate the committed OpenAPI description per design D13 (new operation, 410 on authenticated operations) with `backend/scripts/update-openapi.ps1`. Verify Spectral lint passes and oasdiff reports no breaking change, or record the `api-breaking-change` label justification in the PR
- [x] 1.7 Run `dotnet test backend` and the infra commands `terraform -chdir=infra fmt -check`, `terraform -chdir=infra validate` and `terraform -chdir=infra test`, and confirm all pass

## 2. Anyone can open the public account deletion and privacy policy pages, which show the configured contact email, and an environment without the email cannot be deployed

- [x] 2.1 Record the privacy contact email address the owner provided, `GDPR@rohden.dk`, in `infra/env/dev.tfvars` and the PR description. `infra-plan` stays red until then by design
- [x] 2.2 Deliver the "The contact email address must be configured" requirement in infrastructure per design D8 and D14: `privacy_contact_email` variable with no default and email validation, and the `Privacy__ContactEmail` app setting. Driven first by `mock_provider` tests with `expect_failures` for empty and malformed values, and by an assertion that the setting comes from the variable. Verify `terraform -chdir=infra test` passes
- [x] 2.3 Deliver the "Public account deletion page" and "Public privacy policy page" requirements, and the public pages scenario of the `authentication` delta, per design D8:
  - anonymous GET/HEAD routes `/api/account-deletion` and `/api/privacy`,
  - embedded English HTML following the two content outlines (privacy sections marked as draft),
  - HTML- and URL-encoded contact email, links between the pages,
  - CSP and other headers, no forms, scripts or cookies,
  - 503 when the address is missing or invalid.
  Driven first by xUnit tests for content sections, a malicious email value, headers, methods and the 503 case
- [x] 2.4 Extend the host smoke in `backend-contract` and `backend/scripts/smoke-health.ps1` per design D15:
  - both pages 200 with the configured address and headers,
  - POST to a page refused,
  - anonymous `POST /api/account/deletion` gives 401,
  - page warm median recorded.
  Verify the local host smoke passes against Azurite
- [x] 2.5 Regenerate the OpenAPI description for the page operations. Run `dotnet test backend`, `terraform -chdir=infra validate` and `terraform -chdir=infra test`, and confirm all pass

## 3. The owner can list pending deletions, complete them by removing the sign-in identity for good, handle email requests and prune old records, using only their interactive sign-in

- [x] 3.1 Deliver `backend/tools/Denz.AccountTool` per design D3, reusing `AccountEraser`:
  - `pending`: oldest first, non-zero exit after 21 days,
  - `complete`: erase before identity, user delete then permanent purge, a user already gone counts as done, an unconfirmed purge leaves the record pending with a non-zero exit, stop on the first other error,
  - safety checks before writing or deleting: GUID record keys only, refusal of the operator, directory-role holders and users without a local identity from the pinned issuer,
  - `request`: address read from a prompt, OData-escaped lookup, "no account" result, refusal on several matches, record with source `email`,
  - `prune`: records older than 30 days after identity removal.
  Uses `AzureCliCredential` for both tenants. This covers the "The sign-in identity is removed within 30 days", "Deletion can be requested by email" and "The deletion record is minimal and short-lived" requirements. Driven first by xUnit + Azurite tests with a fake Graph message handler
- [x] 3.2 Add the owner's `Storage Table Data Contributor` assignment on `stdenzdevswc` to `infra/bootstrap` per D3 and D14, with its entries in the owner tooling in the same commit. Verify that bootstrap mocks and owner fixtures accept exactly the intended role, scope and principal and reject extra grants. Run `terraform -chdir=infra/bootstrap test` and the affected `infra/owner/test-owner.ps1` cases
- [x] 3.3 Document the owner deletion procedure in `AGENTS.md` per design D3: two-tenant `az login`, the weekly `pending`/`complete`/`prune` routine, email request verification with a fresh random code sent to the hand-typed address, `request` run by the owner only, the 30-day promise and mailbox clean-up. Verify the documented commands run against Azurite with the fake Graph configuration
- [x] 3.4 Run `dotnet test backend` and `terraform -chdir=infra/bootstrap test`, and confirm both pass

## 4. A signed-in user opens Delete account in Profile, understands the consequences, chooses keep or remove, acknowledges, signs in again, and the deletion starts with sync stopped

- [x] 4.1 Deliver the "Delete account is offered in Profile while signed in" requirement: the error-coloured Delete account action in the Account & sync section for `SignedIn` and `SignInAgain`, hidden while signed out, navigating to the new screen inside the Profile graph per design D12. Driven first by Compose tests and Roborazzi screenshots of each state
- [x] 4.2 Deliver the "The deletion screen explains the consequences", "The user chooses what happens to data on this device" and "Deletion needs a deliberate acknowledgement" requirements as `AccountDeletionScreen`/`AccountDeletionViewModel` per design D9 and D12:
  - consequences text with the account email,
  - keep preselected, remove warning,
  - full-row acknowledgement reset on each entry, the choice kept across rotation,
  - pinned Delete account button disabled until acknowledged, no dialog, all strings in resources.
  Driven first by ViewModel tests with Turbine and Compose tests, with Roborazzi coverage for phone, tablet, light, dark, 200% font scale and ATF
- [x] 4.3 Deliver the "Deletion needs a network connection" and "Deletion is confirmed by signing in again" requirements per design D9: offline gives the message with no sign-in and no change, interactive re-authentication with login hint through the new `AuthClient.reauthenticate`, which does not sign the current account out first, cancel returns to the screen with its choices, and a different account is removed by `reauthenticate` itself with the message, while the linked account stays signed in. Driven first by ViewModel tests with fake `NetworkMonitor` and `AuthClient`
- [x] 4.4 Deliver starting the deletion and the "Sync stops when a deletion starts" requirement per design D9 and D11:
  - `AccountDeletionRepository.start` writes the pending keys only if the confirmed account is still linked and no deletion is pending, calls `SyncScheduler.cancelAll()` and enqueues unique `account-deletion` work,
  - `AccountState.Deleting` drives the non-blocking Profile status, and sync's status line and navigation dot stay hidden while it is set,
  - the sync hooks added to `sync` per design D11: `SyncEngine`, `SyncTriggers`, the app-start enqueue and `onSignedIn()` do nothing while a deletion is pending, and the per-batch binding check aborts a running batch,
  - sync's Konsist WorkManager rule widened to allow `account.data`, and the account-boundary rule widened so that `account.ui` and `account.data` may import `auth`.
  Driven first by Robolectric tests with `work-testing`, a temp DataStore and sync's two-device harness, including a local edit that is never uploaded
- [x] 4.5 Run `.\gradlew.bat quickCheck` and confirm it passes

## 5. A started deletion finishes in the background through restarts, lost connections and expired sessions, and leaves the device signed out with kept data or a fresh local user

- [x] 5.1 Deliver the "A started deletion completes after interruptions" and "Deletion progress never blocks the app" requirements in `AccountDeletionWorker` per design D10:
  - silent token; 200 moves to the local stage,
  - 202, 503, network errors and timeouts retry with backoff and show "Waiting for a connection",
  - 401 or UI-required shows "Sign in to continue" and resumes after re-auth with the same account,
  - 400 or 403 shows the error with Try again,
  - a pending deletion without a linked account finishes locally,
  - no cancel.
  Driven first by `work-testing` TestDriver tests with a fake API for each response
- [x] 5.2 Deliver the "Keeping local data leaves a signed-out local user" and "Removing local data leaves a fresh local user" requirements in `AccountLocalFinisher` per design D10:
  - remove: `LocalDataWiper`, with a completed wipe recorded so that a retry does not wipe newer data,
  - keep: the sync-state reset through `SyncStateDao` (`sync_state` and `sync_rejection` cleared in one transaction, `clearAll()` added to sync if absent), so sync's account binding uploads all kept data at the next link,
  - then `previous_account_id` set to the deleted account, link and pending keys cleared, MSAL sign-out, and the "Your account was deleted" message.
  Local data is never removed before cloud confirmation. Driven first by Robolectric tests with in-memory Room, including a later sign-in with another account that asks before using the kept data
- [x] 5.3 Extend `LocalUserInitializer` recovery per design D10: the local stage finishes before `ensureLocalUser()`, and the cloud stage re-enqueues the work. Driven first by simulated-restart tests at every step of both stages, including process death between the server's 200 and the local stage
- [x] 5.4 Run `.\gradlew.bat quickCheck` and confirm it passes

## 6. Another device signed in to a deleted account signs out and keeps its data, and signing in with an account being deleted is refused

- [x] 6.1 Deliver the "Other devices learn that the account was deleted" requirement with `AccountGoneHandler` per design D11: `SyncEngine` maps a 410 from push or pull to "account gone" (stop, no retry), and the handler cancels all sync work, runs the keep finish without wiping, uploads nothing and shows "This account was deleted on another device". An offline device keeps working until it reaches the backend. Driven first by two-device harness tests with `FakeSyncServer` answering 410
- [x] 6.2 Deliver the "Signing in to an account being deleted is refused" requirement: a 410 from "who am I" during sign-in signs out of MSAL, stays signed out with local data unchanged, and shows "This account was deleted". Driven first by `AccountRepository` tests with fakes
- [x] 6.3 Add a Konsist rule that only `account.data` may call the deletion operation, and verify it detects a violating sample
- [x] 6.4 Run `.\gradlew.bat quickCheck` and confirm it passes

## 7. Settings > About > Privacy policy opens the privacy policy page in the browser, also offline and without a browser installed

- [x] 7.1 Deliver the "Privacy policy link in Settings" requirement and the `app-settings` delta per design D12: the About placeholder becomes a link row with a "Link, opens in browser" description, an "open in browser" click label and an opens-in-browser icon, an `ACTION_VIEW` intent to the `BuildConfig` privacy URL derived from the API base URL, and a "No browser available" message on `ActivityNotFoundException`. Driven first by Robolectric intent tests and an updated Roborazzi screenshot of About
- [x] 7.2 Run `.\gradlew.bat quickCheck` and confirm it passes

## 8. The full deletion journey works end to end on emulators and in dev, within the performance targets, and is ready for the owner checkpoint

- [x] 8.1 Add `FakeAccountDeletionApi` and 410 scenarios for `FakeSyncApi` and `FakeAccountApiFactory` in `src/e2e` per design D11, and Maestro flows on the `e2e` build per design D15: delete with keep (added to the smoke set), delete with remove, offline refusal, and a second device signed out after a fake 410. Verify the release-classes check still passes and StrictMode reports no main-thread disk or network access during the flows, covering the "Account deletion performance criteria" no-main-thread scenario
- [x] 8.2 Verify the remaining performance criteria per the design's Performance section: the Azurite 1,000-record timing test within 10 s, the guard overhead within 50 ms median, the page warm median under 1 s from the host smoke, and the status appearing within 100 ms in the ViewModel test with a controlled clock. Record the numbers in the PR
- [x] 8.3 Verify offline that the foundation configuration adds only the table and owner grant, that the compute plan covers only the application setting for this change and that the deployment smoke rejects missing pages, incorrect email or unexpected access
- [x] 8.4 Add owner checkpoint instructions to the PR description per the design's Migration Plan step 5:
  - real sign-up, sync and deletion with Keep on the S26 Ultra,
  - `AccountTool pending` and `complete`,
  - the identity gone from the tenant and the recycle bin,
  - signing up again gives an empty account,
  - deletion with Remove on the Tab S9.
  Verify the documented tool commands work against Azurite
- [ ] 8.5 Deliver the security review per `docs/foundation/security.md`, run by a reviewer separate from the implementer: map each threat in design.md's Security section to its mitigation and the test that proves it, check untrusted-input validation, secrets and personal data in code/logs/fixtures, permissions, exported components and RBAC, and new dependencies and actions, and confirm `security-scan`, `dependency-review` and `codeql` are green with no new suppression. Record findings with severity, status and evidence in the PR body; an open HIGH or CRITICAL finding blocks the PR. Verified by the findings table in the PR and the green scan checks
- [ ] 8.6 Run `.\gradlew.bat quickCheck`, `.\gradlew.bat connectedCheck`, `maestro test android\maestro`, `dotnet test backend`, `terraform -chdir=infra test`, `terraform -chdir=infra/bootstrap test` and `infra/owner/test-owner.ps1`, and confirm all pass and all required CI checks are green on the PR
- [ ] 8.7 After 8.5 and 8.6, before merge, apply the table and grant with the dev apply command per D14: `infra/apply-dev.ps1 -Root foundation -PlanOnly`, the summary shown to the owner, and `-Apply <sha256>` only after the owner's yes to that plan in the current conversation. Stop if the plan shows anything but the two additions. Verify that the command's second plan reports nothing left to change; record only the redacted outcome
- [ ] 8.8 After merge, require a clean `verify.ps1 Bootstrap` and `verify.ps1 Grants` from a clean clone on `main`, which prove the table and the exact grant. After the owner's `dev` approval in GitHub, verify `deploy-dev` applies the setting, deploys the backend and passes the extended smoke: both pages live with the configured email, anonymous deletion refused with 401, POST to a page refused. Require clean `verify.ps1 Protected` for that run. Record only redacted outcomes in the PR

## Workflow follow-up

- Owner hands-on checkpoint (real account deletion on the S26 Ultra and the Tab S9). Record the results in the PR.
- Before Play release, `play-readiness` uses the two page URLs in the Data safety form and needs the owner's final privacy policy text.
- Archive the change after the PR is merged and the checkpoint is done.

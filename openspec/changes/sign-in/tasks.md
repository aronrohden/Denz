# Tasks

Slices 1–9 need nothing from Azure. Slices 10–12 are live steps in the order of design D16, each with its own owner approval. All code is written on one working branch, reviewed once in slice 9 and then delivered in four PRs. Slices run targeted tests only; the full suites run once in slice 9.

## 1. The Denz API refuses every call without a valid Denz token and tells a signed-in caller who they are (PR 1)

- [x] 1.1 Deliver the "The Denz API accepts only valid Denz tokens" requirement (`authentication`) per design D11: Microsoft.Identity.Web, the pinned issuer and audience, and the default-deny middleware with empty 401 and 403 bodies. Cover it with xUnit tests using an in-test RSA key and a static OpenID configuration for every token case in design D15, plus a reflection test that the pass-through set is exactly `health` and the OpenAPI allowlist. Regenerate the NuGet lock files
- [x] 1.2 Fail closed without sign-in settings (scenario "Sign-in settings missing", design D11): missing or malformed `AzureAd` settings give 401 on protected endpoints and leave `health` unchanged. Cover it with xUnit tests for each missing and malformed value
- [x] 1.3 Deliver the "The API tells the signed-in user who they are and whether cloud data exists" and "Account identity comes only from the token" requirements: `GET /api/me` with the always-false probe (design D11/D12) and `no-store`. Cover it with xUnit tests, including a request that names another account, and a test that tokens and emails never reach the logs
- [x] 1.4 Describe `GET /api/me` in the committed OpenAPI document with bearer security on the operation, its 200, 401 and 403 responses and the `Account` tag; `health` keeps no security requirement. Extend `test-openapi.ps1` and the local host smoke (anonymous `/api/me` gives 401 with an empty body). Verify contract regeneration, Spectral, oasdiff and the host smoke
- [x] 1.5 Extend `smoke-health.ps1` with the ten anonymous `/api/me` calls (scenario "Deployed "who am I" refuses anonymous calls"): fail on any answer but 401 with an empty body, report the median only. Cover it in `test-smoke-health.ps1` and `test-deploy-workflow.sh`, including a wrong status, a non-empty body and slow calls that still pass
- [x] 1.6 Run `dotnet test backend --filter` for the new tests, `pwsh -File backend/scripts/test-openapi.ps1` and `bash backend/scripts/test-deploy-workflow.sh`, and confirm they pass

## 2. The customer tenant and the Denz app registrations are defined in code, checked offline, with no credential anywhere (PR 1)

- [x] 2.1 Add the external tenant to the bootstrap root per design D3, with `prevent_destroy`, no `ignore_changes`, the 45-minute create timeout and no new output. Cover the exact values with `mock_provider` tests, and add the tenant to the approved resources and the `prevent_destroy` check in `test-authority.ps1`
- [x] 2.2 Limit the naming and region exception to this tenant in `plan-check.ps1` (`cloud-infrastructure` scenarios "Customer tenant exception" and "The tenant exception cannot spread"). Cover it with policy fixtures, including a plan that imports the tenant
- [x] 2.3 Update the owner tooling per design D3: tenant target, shared inventory entry and the 60-minute apply limit. The planning procedure and its handling of missing resources stay as merged. Cover it with `test-owner.ps1 -CaseFilter` cases for a tenant awaiting its first apply, an applied tenant, a missing one and a tainted one that is refused
- [x] 2.4 Read the state back over a new Azure connection after a successful apply (design D3). Cover it with `test-owner.ps1 -CaseFilter` cases in which the connection from before the apply has passed its deadline: the apply is recorded as succeeded with the approved owner, and as uncertain when the new sign-in fails or shows another user. Add a case that the apply limit is longer than the tenant's create timeout
- [x] 2.5 Create the identity root `infra/identity/` per design D5, with the backend pinned to the workforce tenant. Cover every setting, the hash validation failures and the absence of credentials with `mock_provider` tests ("Identity setup is secretless and defined in code", "Only the genuine Denz app can complete sign-in")
- [x] 2.6 Add the `identity` mode to `plan-check.ps1` and make `azuread_*` resources a violation in every other mode (scenarios "Identity plan contains something unexpected" and "Identity resource outside the identity root"). Cover it with one passing and one failing fixture per rule
- [x] 2.7 Extend `forbidden-resources.ps1` with the azuread credential and redirect rules in design D13. Cover it with scan tests that fail on a password resource, a password block, a certificate resource and a foreign redirect URI
- [x] 2.8 Add `infra/identity/scripts/check-user-flow.ps1` per design D4, which judges exported Graph responses and the public issuer metadata. Cover it with sample responses: one passing, and one failing per rule, plus missing, malformed, oversized and paged input
- [x] 2.9 Cover `infra/identity` in `infra.yml` (validate, test, TFLint, checker fixtures; "Identity root is checked like the others") and add its commands to `AGENTS.md` and `infra/README.md`
- [x] 2.10 Write the identity procedure (design D5), the diagnosis and state correction after a failed tenant creation, the tenant fallback (design D3) and the user-flow steps in `infra/owner/README.md`, with no new guard scripts. Say that identity planning takes no lease and discards the plan if the state's version or ETag changed, and that the guarded procedure refuses an import of the tenant until the separate fix in design D3 is merged. Then point `AGENTS.md` to these sections. Check them against each scenario of "Tenant bootstrap and identity changes require separate plan approvals" and "Identity plans are discarded when state changes"
- [x] 2.11 Commit the shared debug keystore (approved 2026-12-23) with its `.gitignore` exception, sign debug and the interim release with it, and put its SHA-1 hash into `infra/identity/env/dev.tfvars` (design D6). Cover it with a JVM test that both build types use the committed keystore. Note the one-time uninstall for the PR description
- [x] 2.12 Run `terraform -chdir=infra fmt -check -recursive`, then `init -backend=false -input=false -lockfile=readonly`, `validate` and `test` for `infra/bootstrap` and `infra/identity`, `pwsh -NoProfile -File infra/policy/test-policy.ps1` and the targeted `test-owner.ps1` cases, and confirm they pass

## 3. The app decides correctly which data survives a first sign-in and can remove local data safely (PR 4)

<<<<<<< HEAD
- [x] 3.1 Deliver the decision rules behind the four first-sign-in requirements as the pure function in design D8. Cover them with table tests over every combination of previous account, new account, cloud data and local data
- [x] 3.2 Deliver the "Local data is any user-created or user-changed record" requirement through `LocalDataDetector` per design D9. Cover its scenarios and an unknown new table with Robolectric tests, plus the schema test that fails on an override naming a missing table
- [x] 3.3 Route edits, startup recovery and removal through one injectable `LocalUserWriteQueue` in `data.user` per design D9. Cover it with Robolectric tests that an edit submitted at startup or during a removal is applied after it, and that existing name and unit edits behave as before
- [x] 3.4 Deliver `LocalDataWiper` with its marker and startup recovery per design D9 (`local-user` delta: "Fresh local user after removing all data", "Removing all data leaves no tombstones"). Cover it on file-backed Room and DataStore with a simulated kill at every step, a failing database and a condition that no longer holds
- [x] 3.5 Run the targeted tests with `.\gradlew.bat testDebugUnitTest --tests` and confirm they pass

## 4. The app is set up to sign in as the genuine Denz app and asks for network access only (PR 4)

- [x] 4.1 Add MSAL with the restricted Maven feed, Retrofit and OkHttp per design D1. Regenerate the Gradle locks and add the licence entries. Verified by `LicencesIndexCompletenessTest` and strict locking
- [x] 4.2 Add `android/app/auth/dev.properties` with placeholders and the build step for the MSAL config, redirect filter and `BuildConfig` fields per design D6. Cover it with a JVM test that the redirect matches the committed keystore's certificate
- [x] 4.3 Restrict the merged manifest per design D6 (scenarios "Release build asks for network access only" and "Plain HTTP refused"): two network permissions, one Denz redirect activity, the unused MSAL components and `NFC` removed, no cleartext. Update `ReleaseManifestPolicy` and its positive and negative cases
- [x] 4.4 Implement `AuthClient` and `MsalAuthClient` (single account, CIAM authority, browser, `Prompt.LOGIN`, lazy start off the main thread, logging without personal data) and its Kover exclusion per design D15. Add the offline instrumented MSAL smoke test, which never skips itself
- [x] 4.5 Run the targeted JVM tests, then once `.\gradlew.bat connectedCheck` on an emulator because the manifest changed, and confirm they pass

## 5. A user can sign in from Profile, sees the right first-sign-in outcome, and is never blocked by failures (PR 4)

- [x] 5.1 Add `NetworkMonitor`, the shared OkHttp/Retrofit setup and the "who am I" client per design D10. Cover it with MockWebServer tests (200, 401, malformed body, timeout, plain HTTP refused) and the contract test against the committed OpenAPI document. Declare that file as a Gradle test input and stop `android-scope.sh` from skipping Android for `backend/openapi/*`, with its test
- [x] 5.2 Deliver `AccountLinkStore` and sign-in in `AccountRepository` per design D7/D8, covering "Sign-in never blocks the app" and "Sign-in failures leave the device unchanged". Verify with coroutines-test and Turbine tests against fakes, including cancel, timeout, unexpected error, process death and Try again without a new passcode
- [x] 5.3 Apply the first-sign-in outcomes per design D8, including the re-check before local data is replaced (scenario "Something was changed while sign-in was finishing"). Cover each outcome and the re-check with repository tests on file-backed storage
- [x] 5.4 Deliver "Sign-in starts from Profile", "Signed-in state is shown in Profile" and the `profile` delta per design D14: all account states, the conflict and other-account dialogs with the empty export place, messages, rotation, the Konsist exception and the Hilt `AuthModule`. Cover each scenario with Robolectric Compose tests and the Roborazzi matrix
- [x] 5.5 Deliver "Signed-out and offline use stays fully functional" and "Showing Profile uses no network". Replace the "no `INTERNET` permission" assertions in `OfflineLaunchTest` and `ProfileScreenTest` with tests that count outgoing requests
- [x] 5.6 Run the targeted tests with `.\gradlew.bat testDebugUnitTest --tests` and confirm they pass

## 6. A signed-in user signs out every time with a clear keep-or-remove choice, offline too, and interrupted sign-outs finish safely (PR 4)

- [x] 6.1 Deliver the "Sign-out always asks keep or remove" requirement per design D9/D14. Cover it with ViewModel and repository tests and Compose tests, including the "Sign in again" entry point and screenshots
- [x] 6.2 Deliver the "Removing data on sign-out leaves a fresh local user" requirement per design D9, with the "Signing out…" state. Cover it with restart simulations at every step for keep and remove, an edit right after an interrupted removal, a failing removal and a large removal that keeps the UI responsive
- [x] 6.3 Deliver token removal ("Tokens stay private"): MSAL sign-out on both paths and the cleanup after an interruption when Profile is shown. Cover it with repository tests against the fake `AuthClient` and a Konsist rule that `auth` code never logs tokens, emails or passcodes
- [x] 6.4 Run the targeted tests with `.\gradlew.bat testDebugUnitTest --tests` and confirm they pass
- [x] 6.5 Deliver the "New data waits for a delayed removal" and "A delayed removal never blocks the app" requirements (`authentication`) and the scenario "New data waits for a delayed removal" (`local-user`) per design D9: retry in the same queue item, a result after the first failed attempt, the 15-second limits for sign-in and for a second removal, the marker read at startup, and the message on every screen. Update the tests listed in design D15 that expected a retry only at the next launch. Cover each scenario on file-backed Room and DataStore with a database that refuses and then recovers, and re-read stored state before asserting "saved" or "not stored yet". Add Compose tests that Home, Profile and Settings show the message once and stay usable. Run these tests with `.\gradlew.bat testDebugUnitTest --tests` and confirm they pass

## 7. A signed-in user stays signed in across restarts and is asked to sign in again, without blocking, when the session ends (PR 4)

- [x] 7.1 Deliver the "Sign-in persists and renews in the background" requirement per design D7. Cover it with repository tests for restart, offline restart and silent renewal
- [x] 7.2 Prove that app start does no sign-in or network work (scenario "Start does no sign-in work"), signed in and signed out, with the Robolectric test in design D15
- [x] 7.3 Deliver the "An expired session asks to sign in again without blocking" requirement. Cover each scenario with repository and Compose tests
- [x] 7.4 Run the targeted tests with `.\gradlew.bat testDebugUnitTest --tests` and confirm they pass

## 8. End-to-end journeys sign in, decide and sign out on an emulator with a test-only fake that never ships (PR 4)

- [x] 8.1 Deliver the "Test-only fake sign-in never ships" requirement per design D15: the `e2e` build type with the debug StrictMode sources, the real `AuthModule` in `src/msal` for every other build type, the fakes, and the Detekt and lock updates. Cover it with the Gradle class check, shown to fail when a fake is placed in main sources, and assemble the `e2e`, `benchmarkRelease` and `nonMinifiedRelease` variants
- [x] 8.2 Add the Maestro journeys in design D15, tagged `smoke`, and run the `android-device` smoke set on the `e2e` APK (scenario "Signed-in use keeps the main thread free"). Keep the existing flow and the install-replace check on the debug APK green
- [x] 8.3 Install the `e2e` build and run `maestro test --include-tags=smoke android\maestro` once on a local emulator, and confirm it passes
=======
- [ ] 3.1 Deliver the decision rules behind the four first-sign-in requirements as the pure function in design D8. Cover them with table tests over every combination of previous account, new account, cloud data and local data
- [ ] 3.2 Deliver the "Local data is any user-created or user-changed record" requirement through `LocalDataDetector` per design D9. Cover its scenarios and an unknown new table with Robolectric tests, plus the schema test that fails on an override naming a missing table
- [ ] 3.3 Route edits, startup recovery and removal through one injectable `LocalUserWriteQueue` in `data.user` per design D9. Cover it with Robolectric tests that an edit submitted at startup or during a removal is applied after it, and that existing name and unit edits behave as before
- [ ] 3.4 Deliver `LocalDataWiper` with its marker and startup recovery per design D9 (`local-user` delta: "Fresh local user after removing all data", "Removing all data leaves no tombstones"). Cover it on file-backed Room and DataStore with a simulated kill at every step, a failing database and a condition that no longer holds
- [ ] 3.5 Run the targeted tests with `.\gradlew.bat testDebugUnitTest --tests` and confirm they pass

## 4. The app is set up to sign in as the genuine Denz app and asks for network access only (PR 4)

- [ ] 4.1 Add MSAL with the restricted Maven feed, Retrofit and OkHttp per design D1. Regenerate the Gradle locks and add the licence entries. Verified by `LicencesIndexCompletenessTest` and strict locking
- [ ] 4.2 Add `android/app/auth/dev.properties` with placeholders and the build step for the MSAL config, redirect filter and `BuildConfig` fields per design D6. Cover it with a JVM test that the redirect matches the committed keystore's certificate
- [ ] 4.3 Restrict the merged manifest per design D6 (scenarios "Release build asks for network access only" and "Plain HTTP refused"): two network permissions, one Denz redirect activity, the unused MSAL components and `NFC` removed, no cleartext. Update `ReleaseManifestPolicy` and its positive and negative cases
- [ ] 4.4 Implement `AuthClient` and `MsalAuthClient` (single account, CIAM authority, browser, `Prompt.LOGIN`, lazy start off the main thread, logging without personal data) and its Kover exclusion per design D15. Add the offline instrumented MSAL smoke test, which never skips itself
- [ ] 4.5 Run the targeted JVM tests, then once `.\gradlew.bat connectedCheck` on an emulator because the manifest changed, and confirm they pass

## 5. A user can sign in from Profile, sees the right first-sign-in outcome, and is never blocked by failures (PR 4)

- [ ] 5.1 Add `NetworkMonitor`, the shared OkHttp/Retrofit setup and the "who am I" client per design D10. Cover it with MockWebServer tests (200, 401, malformed body, timeout, plain HTTP refused) and the contract test against the committed OpenAPI document. Declare that file as a Gradle test input and stop `android-scope.sh` from skipping Android for `backend/openapi/*`, with its test
- [ ] 5.2 Deliver `AccountLinkStore` and sign-in in `AccountRepository` per design D7/D8, covering "Sign-in never blocks the app" and "Sign-in failures leave the device unchanged". Verify with coroutines-test and Turbine tests against fakes, including cancel, timeout, unexpected error, process death and Try again without a new passcode
- [ ] 5.3 Apply the first-sign-in outcomes per design D8, including the re-check before local data is replaced (scenario "Something was changed while sign-in was finishing"). Cover each outcome and the re-check with repository tests on file-backed storage
- [ ] 5.4 Deliver "Sign-in starts from Profile", "Signed-in state is shown in Profile" and the `profile` delta per design D14: all account states, the conflict and other-account dialogs with the empty export place, messages, rotation, the Konsist exception and the Hilt `AuthModule`. Cover each scenario with Robolectric Compose tests and the Roborazzi matrix
- [ ] 5.5 Deliver "Signed-out and offline use stays fully functional" and "Showing Profile uses no network". Replace the "no `INTERNET` permission" assertions in `OfflineLaunchTest` and `ProfileScreenTest` with tests that count outgoing requests
- [ ] 5.6 Run the targeted tests with `.\gradlew.bat testDebugUnitTest --tests` and confirm they pass

## 6. A signed-in user signs out every time with a clear keep-or-remove choice, offline too, and interrupted sign-outs finish safely (PR 4)

- [ ] 6.1 Deliver the "Sign-out always asks keep or remove" requirement per design D9/D14. Cover it with ViewModel and repository tests and Compose tests, including the "Sign in again" entry point and screenshots
- [ ] 6.2 Deliver the "Removing data on sign-out leaves a fresh local user" requirement per design D9, with the "Signing out…" state. Cover it with restart simulations at every step for keep and remove, an edit right after an interrupted removal, a failing removal and a large removal that keeps the UI responsive
- [ ] 6.3 Deliver token removal ("Tokens stay private"): MSAL sign-out on both paths and the cleanup after an interruption when Profile is shown. Cover it with repository tests against the fake `AuthClient` and a Konsist rule that `auth` code never logs tokens, emails or passcodes
- [ ] 6.4 Run the targeted tests with `.\gradlew.bat testDebugUnitTest --tests` and confirm they pass
- [ ] 6.5 Deliver the "New data waits for a delayed removal" and "A delayed removal never blocks the app" requirements (`authentication`) and the scenario "New data waits for a delayed removal" (`local-user`) per design D9: retry in the same queue item, a result after the first failed attempt, the 15-second limits for sign-in and for a second removal, the marker read at startup, and the message on every screen. Update the tests listed in design D15 that expected a retry only at the next launch. Cover each scenario on file-backed Room and DataStore with a database that refuses and then recovers, and re-read stored state before asserting "saved" or "not stored yet". Add Compose tests that Home, Profile and Settings show the message once and stay usable. Run these tests with `.\gradlew.bat testDebugUnitTest --tests` and confirm they pass

## 7. A signed-in user stays signed in across restarts and is asked to sign in again, without blocking, when the session ends (PR 4)

- [ ] 7.1 Deliver the "Sign-in persists and renews in the background" requirement per design D7. Cover it with repository tests for restart, offline restart and silent renewal
- [ ] 7.2 Prove that app start does no sign-in or network work (scenario "Start does no sign-in work"), signed in and signed out, with the Robolectric test in design D15
- [ ] 7.3 Deliver the "An expired session asks to sign in again without blocking" requirement. Cover each scenario with repository and Compose tests
- [ ] 7.4 Run the targeted tests with `.\gradlew.bat testDebugUnitTest --tests` and confirm they pass

## 8. End-to-end journeys sign in, decide and sign out on an emulator with a test-only fake that never ships (PR 4)

- [ ] 8.1 Deliver the "Test-only fake sign-in never ships" requirement per design D15: the `e2e` build type with the debug StrictMode sources, the real `AuthModule` in `src/msal` for every other build type, the fakes, and the Detekt and lock updates. Cover it with the Gradle class check, shown to fail when a fake is placed in main sources, and assemble the `e2e`, `benchmarkRelease` and `nonMinifiedRelease` variants
- [ ] 8.2 Add the Maestro journeys in design D15, tagged `smoke`, and run the `android-device` smoke set on the `e2e` APK (scenario "Signed-in use keeps the main thread free"). Keep the existing flow and the install-replace check on the debug APK green
- [ ] 8.3 Install the `e2e` build and run `maestro test --include-tags=smoke android\maestro` once on a local emulator, and confirm it passes
>>>>>>> origin/main

## 9. The whole change is verified and reviewed before anything goes live

- [x] 9.1 Run the full local suites once: `.\gradlew.bat quickCheck`, `.\gradlew.bat connectedCheck` and the smoke set, `dotnet test backend`, the backend contract and workflow scripts, the Terraform, TFLint, Trivy and policy checks for all three roots, and `infra/owner/test-owner.ps1` in a disposable copy. Confirm all pass
- [x] 9.2 Run the signed-out startup and frame-timing benchmarks once, because `DenzApplication` changed, and confirm app-shell's targets hold (scenario "Startup unchanged"). Regenerate the baseline profile only if the journey needs it
- [x] 9.3 Deliver the security review per `docs/foundation/security.md`, run by a reviewer separate from the implementer: map each threat in design.md's Security section to its mitigation and test, check inputs, secrets and personal data, permissions, exported components, RBAC, dependencies and the new Maven feed. It also clears the identity procedure (design D5) and the tooling edits (design D3) for live use. Record the findings table for the PR bodies; an open HIGH or CRITICAL finding blocks PR 1
<<<<<<< HEAD
- [x] 9.4 Update `docs/foundation/testing.md` and `tech-stack.md` for the identity root, the `e2e` build and the shared keystore

## 10. The dev customer tenant and its app registrations exist and match the code (PRs 1 and 2)

- [x] 10.1 Open PR 1 with slices 1–2, confirm that `infra-plan` shows no change and every required check is green, and merge it. After clean protected verification the owner may approve its deployment; confirm that the smoke passes
=======
- [ ] 9.4 Update `docs/foundation/testing.md` and `tech-stack.md` for the identity root, the `e2e` build and the shared keystore

## 10. The dev customer tenant and its app registrations exist and match the code (PRs 1 and 2)

- [ ] 10.1 Open PR 1 with slices 1–2, confirm that `infra-plan` shows no change and every required check is green, and merge it. After clean protected verification the owner may approve its deployment; confirm that the smoke passes
>>>>>>> origin/main
- [x] 10.2 Create the tenant from PR 1's `main` commit per design Migration Plan step 4: clearance of the merged tooling, clean drift check from a separate checkout, registration check, native plan with exactly one creation, private owner review, one approval, apply. Plan natively again and confirm no changes; if a change shows, apply nothing and follow design D3. Read the tenant id and compare it with the public metadata. On a failed or uncertain outcome stop and follow design D3: diagnose, correct the state only under its own owner approval, then retry or use the fallback, whose import first needs the separate reviewed fix in design D3. Approve no deployment until 10.3 is done
- [ ] 10.3 Merge PR 2 with the applied record, confirmed by the owner, and the tenant id. Verify with a clean `verify.ps1 Bootstrap` and `verify.ps1 StateStorage`
- [ ] 10.4 Set up the identity state and apply the identity plan per design D5, each with its own owner approval. Verify that the re-plan shows no changes (scenario "Re-applying identity code is a no-op") and that neither registration has a credential
- [ ] 10.5 The owner creates the user flow and exports the two responses (design D4). Verify that `check-user-flow.ps1` passes, including the issuer check, and record only the verdict

## 11. The deployed dev API accepts Denz tokens and still refuses everyone else (PR 3)

- [ ] 11.1 Add the three variables with their verified values and the `AzureAd__*` settings per design D13. Cover them with the extended exact assertions in `dev.tftest.hcl` and validation failures for a malformed and an all-zero id. Run `fmt -check`, `validate` and `test` for `infra`
- [ ] 11.2 Merge PR 3 when `infra-plan` shows only the settings change. After the owner's approval in GitHub, confirm that `deploy-dev` passes with ten 401 answers and a reported median, and that protected verification is clean

## 12. The owner signs in for real on the reference device (PR 4)

- [ ] 12.1 Replace the placeholders in `dev.properties` with the verified values and add the JVM test that rejects placeholders and a wrong hash (design D15). Run the targeted tests and the MSAL smoke
- [ ] 12.2 Put the owner checkpoint into the PR description and try its steps on an emulator first. With a build of this PR on the S26 Ultra the owner checks: email and passcode are the only option (Chrome and Samsung Internet as default browser), signed in after a restart, airplane mode, sign-out keep and remove, and a second email address showing the other-account prompt. Record the result in the PR
- [ ] 12.3 Have the security reviewer check what changed since 9.3 (values, applied identity, live posture) and confirm that `security-scan`, `dependency-review` and `codeql` are green with no new suppression
- [ ] 12.4 Final verification: run `.\gradlew.bat quickCheck` on the final branch, confirm that every required CI check is green on PR 4, list any gaps under Outstanding verification, and merge

# Design

## Context

This change builds on four archived changes, now covered by the main specs, and reuses their decisions without redefining them. Decision numbers refer to the archived design documents under `openspec/changes/archive/`.
- `app-shell`: the Android project, navigation, `DenzScaffold`/`DenzTopAppBar`/`DenzIcons`, the undo pattern, the Konsist rules (app-shell D18), `quickCheck` (D19), StrictMode (D21), the Maestro smoke flow (D22), benchmarks (D23) and the CI jobs `android-quick`, `android-assemble` and `android-device`.
- `local-user-settings`: Hilt modules in `dk.rohden.denz.di` (D9), `DenzDatabase` and the sync-ready entity convention (D3/D4), the storage split with device preferences in DataStore (D5), `LocalUserInitializer`, `ensureLocalUser()` and the edit queue in `LocalUserEdits` (D6), and the Profile screen with its Account & sync section (D10).
- `azure-foundation`: the owner-controlled bootstrap root and its guarded apply (D4) with state in `stdenzsharedswc`, the environment root `infra/` (D5/D7), the backend skeleton with `TableServiceClientFactory` (D8), the OpenAPI gate (D9), `mock_provider` tests (D10), the static and policy checks (D11), the workflows (D12) and the post-deploy smoke (D13).

- `bootstrap-native-planning` (merged and archived on 2026-12-23, PRs #53–#55): native planning against the established bootstrap state (D1), missing resources judged by the plan (D2) and the order merge, plan, apply, record (D4). The procedure is in `infra/owner/README.md` ("Changing the established bootstrap"). Its live proof was a plan without changes, so creating the tenant is the first live remote apply.

See proposal.md (Why) for motivation and `specs/authentication` for the required behaviour. Constraints that shape this design:

- **Facts checked on Microsoft Learn (2026-12-15):**
  - An external tenant can be created as the ARM resource `Microsoft.AzureActiveDirectory/ciamDirectories` (API `2023-05-17-preview`). It is resource-group scoped, takes a data `location` (`Europe` and others), `countryCode`, `displayName` and a SKU of tier `A0`, and has an `azapi` definition. The published definition lists only the SKU names `Standard`, `PremiumP1` and `PremiumP2`; Azure returns another one (D3).
  - The creator needs at least the Tenant Creator role. Creation can take up to 30 minutes.
  - External tenants support email one-time passcode as a first factor for sign-up and sign-in through a sign-up/sign-in user flow. User flows are managed through the Admin center or Microsoft Graph (`identity/authenticationEventsFlows`, v1.0). Each application can be linked to only one user flow.
  - The MSAL authority for Microsoft-hosted sign-in is `https://<tenant-subdomain>.ciamlogin.com/`. Microsoft's Android tutorial for external tenants uses an MSAL config with an authority of type `CIAM`, single-account mode and a redirect URI `msauth://<package>/<signature hash>` registered on the Android platform.
  - App registrations in external tenants are single-tenant only. They support federated credentials, and admin consent is required for delegated permissions to custom APIs. "Expose an API" with custom scopes is supported.
  - Microsoft.Identity.Web validates signature, issuer, audience, lifetime and scopes. The documented authority form for external tenants is `https://<subdomain>.ciamlogin.com/`.
- **Measured on 2026-12-23** (read-only checks, nothing committed):
  - *Issuer format, confirmed.* The public OpenID metadata of an existing external tenant (`contoso.ciamlogin.com`) states the issuer `https://<tenant-id>.ciamlogin.com/<tenant-id>/v2.0`, with token and key endpoints under `https://<subdomain>.ciamlogin.com/<tenant-id>/`. The host of the issuer is the tenant id, not the subdomain.
  - *User-flow scope.* `GET /identity/authenticationEventsFlows` needs the delegated Graph permission `EventListener.Read.All` (Learn). Creating or changing a flow needs `EventListener.ReadWrite.All` (Learn). An Azure CLI Graph token for the workforce tenant carries neither. Its scopes are `Application.ReadWrite.All`, `AppRoleAssignment.ReadWrite.All`, `AuditLog.Read.All`, `DelegatedPermissionGrant.ReadWrite.All`, `Directory.AccessAsUser.All`, `Group.ReadWrite.All`, `User.Read.All`, `User.ReadWrite.All`, `SubjectNameRegistration.ReadWrite` and the OIDC scopes. So the check judges exported responses (D4). Measured on 2026-12-24 in the external tenant: the CLI token of its Global Administrator, with `Directory.AccessAsUser.All` and no `EventListener.*` scope, could create and read flows through Graph v1.0.
  - *MSAL's manifest.* The published manifests of MSAL 8.7.1 and its dependencies add `INTERNET`, `ACCESS_NETWORK_STATE`, `NFC` (from YubiKit) and three exported components: `BrowserTabActivity`, `CurrentTaskBrowserTabActivity` and Google's `RevocationBoundService`. D6 removes what Denz does not use.
  - *MSAL's dependencies.* `common` 25.1.1 still needs `com.microsoft.device.display:display-mask`, which is not on Google's or Maven Central's repository (D1).
  - *`azuread` provider.* The source of 3.10.0 accepts any URI scheme with a host in `public_client.redirect_uris`, so `msauth://dk.rohden.denz/<hash>` passes its validation.
- **Not verified, needs the real tenant** (each has a fallback under Risks):
  - whether the `azuread` provider works against an external tenant with the owner's Azure CLI sign-in.
  - whether the `ciamDirectories` API accepts the SKU name `Base` when a tenant is created. Creating one with `Standard` worked on 2026-12-24 (D3).
  - whether a Graph *application* permission can be granted to an automation app there. Not needed now.
- **Owner approvals already given** (brief section 0): MSAL Android (binding stack), Retrofit + OkHttp with kotlinx.serialization, Microsoft.Identity.Web, and the dev cost estimate that already includes External ID (free below 50,000 MAU).
- **The app has no network access yet.** It declares no `INTERNET` permission, and tests forbid it. Both build types are signed with a per-machine debug keystore. MSAL redirect URIs are bound to the signing certificate, so a per-machine key cannot work for CI or for a second machine.
- **No cloud data storage exists yet.** `sync` defines the table layout (PartitionKey = user object id, proposed). This change must not invent it.

## Goals / Non-Goals

**Goals:**
- One account state source on the device, readable instantly from local storage, so Profile never waits for network (D7).
- The first-sign-in decision as one pure, exhaustively tested function, and a local-data check that is safe by default: an unknown table counts as data (D8, D9).
- Default-deny API protection: every function except `health` requires a valid Denz token, enforced in one place and checked by a test (D11).
- Identity infrastructure in code wherever a provider exists, with separate owner approval per local plan, no credential on any app registration and no new CI privilege (D3, D4, D5).
- `main` stays deployable and the app's Sign in is never broken between PRs (D16).
- No sign-in or network work on app start (Performance).

**Non-Goals:**
- No CI identity in the external tenant. Bootstrap changes use the guarded apply of `azure-foundation` D4, identity changes the lighter procedure in D5.
- No change to the native planning procedure of `bootstrap-native-planning`. This change only uses it (D3 lists the boundary).
- No broker (Microsoft Authenticator / Company Portal) integration, no WebView sign-in, no native-authentication API (custom in-app passcode screens).
- No generated Kotlin API client. `sync` introduces OpenAPI client generation. This change hand-writes one Retrofit method (D10).
- No cloud data probe implementation beyond "none exists" (D12).
- No custom sign-in domain, no tenant branding and no Conditional Access policies.
- No token refresh scheduling or WorkManager work. Renewal happens on demand when a token is needed.

## Decisions

### D1. Dependencies and lean-architecture justification

| Dependency | Scope | Why it is needed | Status |
|---|---|---|---|
| MSAL Android (`com.microsoft.identity.client:msal`, pinned) | app | interactive sign-in through the system browser, encrypted token cache, silent renewal | Binding stack (tech-stack.md) |
| Microsoft's Azure DevOps Maven feed for `com.microsoft.device.display:display-mask`, declared in `android/settings.gradle.kts` (`FAIL_ON_PROJECT_REPOS`) with `exclusiveContent` limited to that group | build | resolve MSAL's dependency | Approved by the owner on 2026-12-23, limited to this group. Removed when MSAL no longer needs it |
| Retrofit + `converter-kotlinx-serialization`, OkHttp | app | the "who am I" call with timeouts. Reused by `sync` | Approved (brief) |
| OkHttp `mockwebserver` | test | JVM tests of the API client: timeouts, 401, malformed body | Test artifact of approved OkHttp (assumed: no extra approval) |
| AndroidX Browser (Custom Tabs) | app (transitive via MSAL) | MSAL's browser sign-in | Platform (Jetpack) |
| `Microsoft.Identity.Web` | backend | JWT bearer validation: issuer, audience, signature, lifetime | Approved (brief) |
| `Microsoft.Azure.Functions.Worker.Extensions.Http.AspNetCore` | backend | `HttpContext` and authentication schemes in the isolated worker | Already used (`ConfigureFunctionsWebApplication` in `Program.cs`) |
| `Microsoft.IdentityModel.JsonWebTokens` | backend test | build signed test tokens with a test-only RSA key | Transitive dependency of Microsoft.Identity.Web |
| Terraform `azuread` provider (pinned `~> 3.<minor>`, lock file committed) | infra/identity | app registrations, scopes, consent | Named in tech-stack.md |
| Terraform `azapi` (already pinned in both roots by azure-foundation D2) | infra/bootstrap | the `ciamDirectories` tenant resource | Named in tech-stack.md |

Each dependency change regenerates and commits its lock files: `app/gradle.lockfile` (now also the `e2e` classpaths) and `benchmark/gradle.lockfile`, the `packages.lock.json` of `Denz.Api` and `Denz.Api.Tests` (and of `backend/worker-extensions` if it changes), and `infra/identity/.terraform.lock.hcl`. Every new release dependency gets an entry in `third_party_licences.json`, which `LicencesIndexCompletenessTest` enforces.

Deliberately not added:
- excluding `display-mask` instead of adding the feed: MSAL's browser activity refers to its classes, so the exclusion would be an unsupported configuration.
- the `msgraph` Terraform provider, which could manage the user flow. Considered again on 2026-12-23 and not used (D4). The user flow is an owner-authorised, checked step instead.
- a JWT library on Android: the app never validates tokens.
- certificate pinning libraries.
- Ktor: Retrofit is approved and reused by `sync`.
- AppAuth: MSAL already covers the flow.

### D2. Architecture overview

```
Android app (dk.rohden.denz)
  auth.ui        AccountSection, sign-in/conflict/other-account/sign-out dialogs (hosted by Profile)
  auth.data      AccountRepository (state machine, application scope)
                 AuthClient  <- MsalAuthClient (real)  | FakeAuthClient (src/e2e only)
                 MeApi (Retrofit)  <- real             | FakeMeApi (src/e2e only)
                 AccountLinkStore (DataStore keys in device_preferences)
                 FirstSignInRules (pure), LocalDataDetector
  data.user      LocalUserWriteQueue (every local-user write, startup recovery, wipe), LocalDataWiper
  data.network   NetworkMonitor (ConnectivityManager), OkHttp/Retrofit setup
  di             AuthModule (src/msal, every build type except e2e) | FakeAuthModule (src/e2e only)
      |  MSAL, system browser (Custom Tabs)
      v
  <tenant>.ciamlogin.com   Entra External ID external tenant "ciamdenzdeveu"
      |  access token (aud = Denz API, scp = Data.ReadWrite)
      v
  func-denz-dev-swc   GET /api/me   (Microsoft.Identity.Web, default-deny middleware)
                      GET /api/health (anonymous, unchanged)

Terraform
  infra/bootstrap   (local, guarded apply)  + azapi ciamDirectories in rg-denz-shared-swc
  infra/identity    (local, lighter procedure, NEW)  azuread against the external tenant: Denz API + Denz Android
  infra             (CI)     + AzureAd__* app settings on func-denz-dev-swc
```

Dependencies point from `auth` to `data.user`, never back: `data.user` knows nothing about accounts or MSAL (D9).

Package rules (adds to app-shell D18 and local-user-settings D13):
- `auth` is a feature package (`auth.ui`, `auth.data`). `data.network` is a shared `data..` package, because `sync` reuses it. Hilt modules, real and fake, live in `di`.
- Profile hosts the account UI, so one cross-feature exception is added to the Konsist rules: `profile.ui` may import `auth.ui` (the section and its dialogs) and `auth.data`'s `AccountRepository` and `AccountState`. No other feature imports `auth`. The Konsist rule lists this exception explicitly, so any other cross-feature import still fails.

### D3. External tenant in the bootstrap root (`azapi`)

- The bootstrap root gains `azapi_resource.external_tenant` of type `Microsoft.AzureActiveDirectory/ciamDirectories@2023-05-17-preview` (the only published API version). `azapi` `~> 2.14.0` is already pinned there.
  - name `ciamdenzdeveu` (confirmed by the owner on 2026-12-23: `ciam` after the resource type, `eu` for the data location. Pattern `^[a-zA-Z0-9]{1,26}`, so no hyphens. The name becomes `ciamdenzdeveu.onmicrosoft.com` and the sign-in host `ciamdenzdeveu.ciamlogin.com`, and the subdomain is permanent).
  - parent `rg-denz-shared-swc`, where CI has no rights, so a compromised workflow cannot delete the tenant.
  - location `Europe` (data residency), `countryCode = "DK"`, `displayName = "Denz (dev)"` (confirmed by the owner on 2026-12-23; it appears on the sign-in page and in the passcode email, and can be changed later), SKU `Base`/`A0` (measured, see the re-plan below).
  - tags `project=denz`, `env=dev`, `managed-by=terraform`.
  - `lifecycle { prevent_destroy = true }` and no `ignore_changes`. `test-authority.ps1` rejects every drift override in both roots, and none should be needed: `createTenantProperties` is create-only and probably not returned by reads (assumed), and `azapi` 2.14 hides differences for `body` properties that the API does not return (`ignore_missing_property`, on by default). The re-plan after the apply proves it (below).
  - `timeouts { create = "45m" }`, because Learn allows up to 30 minutes for creation.
- **No new bootstrap output.** The agent reads `properties.tenantId` once with a read-only `az resource show` after the apply and compares it with the tenant's public OpenID metadata. This keeps the state's output allow-list unchanged.
- **Naming and region exception**: the resource deviates from `<abbrev>-denz-<env>-<region>`, and its location is a data geography, not `swedencentral`. The `cloud-infrastructure` delta records this for this one resource.
- **Owner tooling edits, all in PR 1:**

| File | Edit |
|---|---|
| `infra/policy/plan-check.ps1` | catalog entry for `ciamDirectories`, accepted only in `bootstrap` mode at `azapi_resource.external_tenant` with exactly this name, `Europe` and the three tags. Any other address, name or location still fails |
| `infra/owner/bootstrap-state.ps1` | `azapi_resource.external_tenant` with its ARM id in `Get-BootstrapResourceTarget` |
| `infra/policy/monitoring-inventory.ps1` | the tenant in the expected `shared` inventory |
| `infra/policy/test-authority.ps1` | the tenant in the list of approved bootstrap resources, and in the check that `prevent_destroy` stays on, which covers only `state` and `state_container` today |
| `infra/owner/local-apply.ps1` | apply time limit from 15 to 60 minutes. Today the guard kills Terraform after 15 minutes and reports `uncertain`, which a normal tenant creation could hit |
| `infra/owner/local-apply.ps1` | a new Azure connection for the check after the apply (below) |
| fixtures, `infra/bootstrap/tests`, `infra/policy/test-*.ps1` | matching cases. The policy cases include a plan that imports the tenant. The policy accepts it, but the guarded procedure does not yet (fallback below) |

- **New connection after the apply.** `Invoke-BootstrapSavedPlan` connects just before it starts Terraform and reads the state back over that same connection. `Connect-Owner` gives a connection one 15-minute deadline for all its requests and keeps its access tokens. After a longer apply the readback is therefore cancelled, and a successful tenant creation is recorded as `uncertain`, whatever the apply limit is.
  - When Terraform reports success, the guard closes the old connection, calls `Connect-Owner` again, requires the approved owner and then reads back. It already does the same between the policy check and the apply.
  - If the new sign-in fails or shows another user, the outcome stays `uncertain`, as for any failed readback.
  - Rejected: only extending the deadline of the old connection. Its token could expire during a 60-minute apply. The 15-minute deadline in `Connect-Owner` stays for all other tools.
- **Boundary with `bootstrap-native-planning`** (checked against the merged code on 2026-12-23): it provides the native planning procedure and lets the plan judge resources that the tooling lists but the state lacks: drift if the recorded revision defines them, clean if they await their first apply. So the target entry above can be merged without making the drift check or protected verification incomplete. The readback after an apply still requires every listed resource. This change owns everything specific to the tenant and changes nothing in the planning procedure.
- **Order (owner decision 2026-12-23, runbook "Changing the established bootstrap")**: bootstrap code is merged first, planned and applied from that `main` commit, and recorded in `infra/owner/bootstrap-applied.json` by a second PR (D16). Between the apply and the record PR the drift check reports drift, so no deployment is approved from the apply until a clean drift check after PR 2 (confirmed by the owner on 2026-12-23). `verify.ps1 StateStorage` compares an exact list and fails from the merge until the apply, so it runs only after the apply. `bootstrap remote verification` fails in the same window.
- **Re-plan right after the apply**: the native procedure runs again on the same commit and must report no changes. PR 2 follows only then. If it shows a change to the tenant, for example in `createTenantProperties`:
  - Nothing is applied to clear it, because that could send creation values to an existing tenant. PR 2 and all deployments wait.
  - The cause is corrected in code by PR, and a native plan from that commit must show no changes. An exception in `test-authority.ps1` for exactly this property of this resource is the last resort and needs the owner's approval.
  - The applied record then has to name the corrected commit, because the applied one would keep reporting drift. The runbook expects the sources that were applied, so the owner approves this deviation together with the correction.
  - **Happened on 2026-12-24 with the SKU name.** The tenant was created with `Standard`/`A0`. Azure stores and returns `Base`/`A0`, in every API version that was read, with `billingConfig.billingType = MAU`. The re-plan therefore showed one in-place update, `Base` to `Standard`, and nothing was applied. `infra/bootstrap/tenant.tf` and its test change to `Base` by PR, and a native plan from that commit must show no changes. The applied record names that corrected commit instead of the one the tenant was created from (approved by the owner on 2026-12-24).
  - **The state needed its own correction.** After the code fix (PR #58) the native plan showed no changes, but the drift check still listed the tenant: a plan without changes never writes state, so the stored state kept `Standard`. A one-off refresh-only state write, independently cleared and approved by the owner on 2026-12-24, changed only the SKU name (serial 35 to 36), and `verify.ps1 Bootstrap` was then clean. It changed nothing in Azure. Details are in `infra/verification.md`.
- Verify the `Microsoft.AzureActiveDirectory` provider registration before planning. Registration needs separate owner authorization; planning must not change provider registrations.
- **After a failed or uncertain creation**: retry nothing and approve no deployment. First look for `errored.tfstate` in the root that ran the apply. If it exists, keep it: the remote state may be behind, and the runbook's one-off restore comes first. Then read privately whether the tenant exists in Azure and has finished provisioning, and whether the state holds it as tainted. Terraform may record a half-finished creation that way, and then the drift check, protected verification and native planning all stop as incomplete. A new plan cannot repair it either, because replacing the tenant is blocked by `prevent_destroy`. The state then needs its own correction:

| Found in Azure | Correction the owner decides on |
|---|---|
| Tenant exists, is complete and matches the code | clear the mark with `terraform untaint` for this one address |
| No tenant | remove this one address with `terraform state rm`, then plan again or use the fallback |
| Tenant exists but is incomplete or different | change no state until the owner has decided what happens to the tenant. Deleting it is a manual owner action |

  - The correction is a one-off, not new tooling: the exact command is security-cleared, the owner approves one attempt for it, and the state version before it is noted for a restore. Afterwards the agent reads the state back and confirms that only this entry changed.
  - Then a native plan that names the diagnosed attempt must show no changes (after `untaint`) or exactly the expected creation. An import comes only after the fix in the fallback below. The applied record follows only once the tenant is in state and that plan is clean.
- **Fallback** if creation fails (preview API): first establish, as above, that no tenant was created and that the state holds no entry for it. An `import` block does nothing for an address that is already in state. The owner then decides on the fallback and creates the tenant in the Entra admin center with the same name, location and resource group. **The import itself does not work today**:
  - A saved plan with an `import` block lists the imported tenant in its previous state, while the captured state lacks it. `Get-BootstrapApplyState` in `infra/owner/local-apply.ps1` compares the two, and native planning and the apply both use it. The procedure therefore stops with `established state changed` and leaves no usable plan.
  - The check stays as it is in this change (owner decision 2026-12-23), because creation is expected to work and the check protects every other apply.
  - If the fallback is needed, a separate reviewed PR comes first. It ignores only `azapi_resource.external_tenant`, and only when the plan marks it as importing and the captured state lacks it. Its `test-owner.ps1` cases show that this import passes and that every other difference is still refused: another address, a tenant that is already in state, or an entry not marked as importing. The existing case `native remote plan tenant import plan` in `infra/owner/fixtures-operation-guard.ps1` proves today's refusal. That PR intentionally changes it from refused to passing.
  - After that PR is merged and cleared, the `import` block is added by PR, and the guarded procedure plans and applies it from `main` under its own approval. Until then the tenant stays outside state and no deployment is approved.
- The owner who creates the tenant becomes its first administrator. No other administrator is added.

### D4. Sign-up/sign-in user flow (owner-authorised, checked step)

- The `azuread` provider has no user-flow resource (assumed). The `msgraph` provider was considered again on 2026-12-23 and is not used (owner decision):
  - With Azure CLI sign-in it would need `EventListener.ReadWrite.All`, which the CLI's Graph token does not carry (measured on the workforce tenant). In the external tenant the calls worked without it (measured on 2026-12-24, see Context). The flow still stays outside Terraform.
  - Its service principal options need a stored secret or certificate. Managed identity and OpenID Connect need none, but work only from Azure or CI and need another privileged identity in the external tenant.
- So the flow is a one-time step outside Terraform. The owner does it in the Entra admin center, as documented in the runbook, or asks the agent to do it through Graph under the owner's sign-in:
  - Email one-time passcode enabled as a local-account method.
  - One user flow "Denz sign-up and sign-in" with **Email one-time passcode** only, no password, no social providers, and no extra attributes collected (assumed: email only, since the display name lives in the app).
  - "Denz Android (dev)" linked to that flow.
- `infra/identity/scripts/check-user-flow.ps1` (PowerShell 5.1 and pwsh) judges two exported Graph responses and signs in nowhere:
  - The two responses come from the agent's Graph calls under the owner's sign-in, or from the owner: the owner opens Graph Explorer in the external tenant, consents to `EventListener.Read.All`, runs `GET /identity/authenticationEventsFlows` and `GET /identity/authenticationEventsFlows/{id}/conditions/applications/includeApplications`, and saves both JSON responses. They hold no secret and no personal data.
  - The script fails unless exactly one flow exists, its only identity provider is email one-time passcode (`EmailOtpSignup-OAUTH`, confirmed by the first real response), sign-up is allowed, no attribute but the email is collected, and the only linked application is the given Android client id. A missing, malformed, oversized or paged (`@odata.nextLink`) response fails.
  - With `-TenantId` and `-Subdomain` it also reads the tenant's public OpenID metadata without sign-in and fails unless the issuer is exactly the value that the API pins (D11).
- It runs after setup and after every identity change. The verdict goes into the PR.
- **Done on 2026-12-24** by the agent at the owner's request: flow `30d26452-296f-485e-94bb-3ad06b2ca6dc` was created and linked as above, and the check passed, including the issuer. The tenant-wide email passcode policy could not be read (403), so the owner's real sign-in (task 12.2) still has to confirm that it is enabled.
- This is the one tenant setting not under Terraform. It is recorded as an exception to "Terraform-only", confirmed by the owner on 2026-12-23. It is Entra configuration, not an Azure resource.

### D5. Identity root `infra/identity/` (separate owner-approved local plan, `azuread`)

- files: `versions.tf`, `providers.tf`, `backend.tf`, `variables.tf`, `main.tf`, `outputs.tf`, `env/dev.tfvars`, `env/dev.backend.hcl`, `tests/identity.tftest.hcl`, `scripts/check-user-flow.ps1` and `.terraform.lock.hcl`.
- state: `stdenzsharedswc`, container `tfstate-bootstrap` (owner only), key `identity-dev.tfstate`, `use_azuread_auth = true`, with the workforce `tenant_id` and `subscription_id` written in `env/dev.backend.hcl`, so signing in to the external tenant cannot redirect the backend. The bootstrap drift check lists only the prefix `bootstrap.tfstate`, so this blob does not disturb it.
- provider: `azuread` with `tenant_id = var.external_tenant_id`, authenticated with the owner's own Azure CLI session in the external tenant (`az login --tenant <id> --allow-no-subscriptions`, then `az account set` back to the workforce subscription). This is secretless: an interactive user sign-in with the owner's MFA, and no stored credential.
- CI runs offline checks only for this root; no Graph application permission is granted to CI.

**Procedure (owner decision 2026-12-23: lighter than the bootstrap guard, no new guard scripts).** It is one new section in `infra/owner/README.md`, cleared by this change's security review. It runs from a clean checkout of `main`:
1. State setup, once: the runbook's existing plain `terraform init` for "a later identity root" (State setup, step 6), under its own approval, after confirming that the blob is absent without history. Established state that is missing or damaged goes to the one-off restore, never to a new init.
2. Verify the signed-in owner, the external tenant id, the workforce backend and the revision.
3. Note the version and ETag of the state blob, which must exist, hold state and be unleased. Run `terraform init -input=false -lockfile=readonly` if the checkout needs it, and `terraform plan -lock=false -out` to a private temporary file, so that planning takes no lease. Then `terraform show -json` and `plan-check.ps1 -Environment identity`. If the version or ETag has changed by then, discard the plan and diagnose. **Accepted by the owner on 2026-12-23**, as for native bootstrap planning: if the state is lost while Terraform runs, Terraform may write an empty one. An empty state is never taken as established. It leads to the one-off restore under its own approval, never to a usable plan or a new setup.
4. The owner privately reviews the plan and approves it in the conversation by its SHA-256, target tenant and revision. The same approval names the plan and its export for deletion in step 6.
5. `terraform apply` of exactly that file. Terraform's state lock stops a parallel apply, and Terraform refuses a saved plan whose state has changed since, so a plan cannot be applied twice.
6. `terraform plan -lock=false -detailed-exitcode`, with the same check of the state blob, must report no changes. Then the plan and its export are deleted.

A changed plan, tenant or revision needs a new approval. A failed or interrupted apply stops the rollout until its result is known. A bootstrap approval never covers an identity change, or the reverse. PRs carry only a redacted summary.

**Policy.** `plan-check.ps1` skips types that are neither `azurerm_*` nor `azapi_*` today, so an identity plan would pass without being checked. It gains the mode `identity`, which allows only the resource types in the table below, only `AzureADMyOrg`, and only redirect URIs that start with `msauth://dk.rohden.denz/`, and rejects any `password` block. In every other mode an `azuread_*` resource is a violation. `forbidden-resources.ps1` already scans all of `infra/` and gains the source rules in D13.

Resources:

| Resource | Settings |
|---|---|
| `azuread_application.api` "Denz API (dev)" | `sign_in_audience = "AzureADMyOrg"`. `api { requested_access_token_version = 2 }` with one `oauth2_permission_scope`: value `Data.ReadWrite` (assumed name), type `Admin`, admin/user consent texts "Read and write your Denz data", enabled. No `password`, no certificate, no redirect URIs, no app roles |
| `azuread_application_identifier_uri.api` | `api://<api client id>` |
| `azuread_service_principal.api` | `app_role_assignment_required = false` (any tenant user may get a token. Authorization is the scope plus per-user partitioning) |
| `azuread_application.android` "Denz Android (dev)" | `sign_in_audience = "AzureADMyOrg"`. `public_client.redirect_uris` = one `msauth://dk.rohden.denz/<url-encoded base64 SHA-1>` per entry in `var.android_signature_hashes`. `fallback_public_client_enabled = false` (assumed: the browser flow does not need it; flipped only if MSAL proves otherwise). `required_resource_access`: Denz API `Data.ReadWrite`, Microsoft Graph `openid` and `offline_access`. No secret, no certificate |
| `azuread_service_principal.android` | |
| `azuread_application_pre_authorized` | API pre-authorises the Android client for `Data.ReadWrite` |
| `azuread_service_principal_delegated_permission_grant` (two) | admin consent for all users: Android → API (`Data.ReadWrite`) and Android → Graph (`openid offline_access`). Graph's service principal is read with a data source by its well-known app id |

- `var.android_signature_hashes`: list of base64 SHA-1 hashes. Validation: each entry is 28 base64 characters, the list is not empty, and there are no duplicates. The package is fixed in code, not a variable. Dev holds the shared debug certificate hash (D6). The change that introduces release/Play signing adds the release hash (Open Questions).
- `var.external_tenant_id` has no default. PR 2 adds it to `env/dev.tfvars` once the tenant exists. Offline tests pass their own value, so CI needs none.
- Outputs: tenant id, API client id, scope URI `api://<api client id>/Data.ReadWrite` and Android client id. None are sensitive. They are copied into `infra/env/dev.tfvars` (D13) and `android/app/auth/dev.properties` (D6).

### D6. Android sign-in configuration and signing

- **Shared debug keystore**: `android/keystores/debug.keystore` is committed with the Android SDK's standard public debug credentials (store/key password `android`, alias `androiddebugkey`). `debug`, `e2e` and the interim `release` (app-shell D2) are all signed with it on every machine and in CI, so the redirect URI hash is the same everywhere. **Approved by the owner on 2026-12-23** (see Security).
  - `.gitignore` ignores `*.keystore` and gets the exception `!android/keystores/debug.keystore`, for this one file.
  - It lands in PR 1, so the hash given to the tenant comes from a committed, reviewed file.
  - **One-time effect**: Android refuses to update an app signed with another key. Every install made with a per-machine key must be uninstalled once, which deletes its local data. The PR description says so.
- `android/app/auth/dev.properties` (committed, non-secret): tenant id, tenant subdomain, Android client id, API scope URI, API base URL (`https://<function default hostname>/api/`) and the signature hash. A small Gradle step generates `res/raw/msal_config.json`, the `BrowserTabActivity` manifest placeholder and `BuildConfig` fields for the base URL and scope. Release also uses dev until a prod environment exists (assumed).
  - While the tenant does not exist, the working branch holds well-formed placeholders (all-zero GUIDs), so the code builds and CI is green on the draft PR. PR 4 replaces them and adds a JVM test that rejects placeholders. Placeholders never reach `main`.
- MSAL config: `client_id`, `redirect_uri` (url-encoded hash), `account_mode = SINGLE`, `authorization_user_agent = DEFAULT` (Custom Tabs or the browser, never WebView), `broker_redirect_uri_registered = false` (assumed: no broker for external tenants). Authorities: one `CIAM` authority `https://<sub>.ciamlogin.com/<tenant-id>`, default. Logging: level `ERROR`, PII disabled. The logger callback drops messages in release and never forwards PII in debug.
- Manifest: `INTERNET` and `ACCESS_NETWORK_STATE` (normal permissions, no runtime prompt). MSAL's `BrowserTabActivity` is exported with an intent filter for `msauth://dk.rohden.denz/<hash>` only. What MSAL's dependencies add and Denz does not use is removed with `tools:node="remove"`: the `NFC` permission, `CurrentTaskBrowserTabActivity` and `RevocationBoundService`. `android:usesCleartextTraffic="false"` plus a network security config with `cleartextTrafficPermitted="false"` for the base config.
- `ReleaseManifestPolicy` changes with this: it allows exactly the two network permissions and `BrowserTabActivity` with exactly the Denz filter, and still rejects everything else.
- The debug `applicationId` has no suffix (as in app-shell). The `e2e` build type keeps the same id, so Maestro's `appId` stays `dk.rohden.denz`.

### D7. Account state and storage

- `AccountLinkStore` adds keys to the existing `device_preferences` DataStore (local-user-settings D5 rule: per-device state, never synced):

| Key | Meaning |
|---|---|
| `account_id` | object id (`oid`) of the linked account. Absent = signed out |
| `account_tenant_id` | tenant id the link belongs to, so a link from another tenant is ignored |
| `account_username` | display email from the MSAL account (shown in Profile, never logged) |
| `previous_account_id` | account the local data was last used with, set on keep-sign-out, cleared on link and on remove |
| `token_cleanup_pending` | MSAL may hold an account that Denz no longer uses, or does not use yet. Set before interactive sign-in and when signing out, cleared when the account is linked or removed from MSAL |

`data.user` owns one more key, `local_data_removal_pending` (D9).

- `AccountRepository` (singleton, application scope) exposes `StateFlow<AccountState>`:
  - `SignedOut`, `SigningIn`, `Deciding(prompt)`, `SignedIn(username)`, `SignInAgain(username)`, `SigningOut` (only while local data is being removed).
  - Messages (offline, cloud unavailable, old data still being removed, generic error, different account) follow app-shell D4's "state over events" rule: the repository exposes a pending `AccountMessage` with an id as state, `ProfileUiState` carries it, and the ViewModel reports it handled after the snackbar is shown. There is no event channel, so a message survives rotation.
  - The initial value comes from `AccountLinkStore` only: link present = `SignedIn`. No MSAL call or network call is needed, so Profile shows the right state in its first frame. Until the store's first emission (normally long before Profile is opened), the section keeps its height and shows no status or button, so a signed-in user never sees a Sign in button flash.
  - `SigningIn` and `Deciding` live only in memory. After process death they are gone, and with no link the state is `SignedOut`, as the spec requires.
- MSAL is initialised lazily on the IO dispatcher, on first need: Profile becoming visible while signed in, Sign in tapped, or a token requested. It is never initialised at app start, and signed-out use without tapping Sign in does not initialise it either, with one exception: if `token_cleanup_pending` was left by an earlier process, Profile becoming visible starts MSAL in the background to remove that account. This needs no network. Until then the tokens stay in MSAL's encrypted store and nothing in the app can use them, because no link exists.
- Session check: when Profile becomes visible and a link exists, the repository calls `getCurrentAccount` and then `acquireTokenSilent` once per process (assumed frequency) in the background:
  - `MsalUiRequiredException`, or no MSAL account for the link: `SignInAgain`.
  - Network errors: stay `SignedIn` (offline is not an auth failure).
- `ProfileViewModel` combines its existing flows with `AccountRepository.state` into `ProfileUiState` (one ViewModel per screen, app-shell D4).

### D8. First sign-in decision (pure rules)

`FirstSignInRules.decide(previousAccountId, newAccountId, hasCloudData, hasLocalData)` is a pure Kotlin function, evaluated in this order:

| # | Condition | Outcome |
|---|---|---|
| 1 | `previousAccountId == newAccountId` | `LinkKeepLocal` (same account returns) |
| 2 | `hasCloudData && hasLocalData` | `AskCloudOrStay` |
| 3 | `hasCloudData && !hasLocalData` | `LinkReplaceLocal` |
| 4 | `!hasCloudData && hasLocalData && previousAccountId != null` (and ≠ new) | `AskUseOtherAccountData` |
| 5 | otherwise (`!hasCloudData`) | `LinkKeepLocal` |

Outcomes:
- `LinkKeepLocal`: write the link (`account_*`), clear `previous_account_id`, local data untouched.
- `LinkReplaceLocal` and the choice "Use my cloud data": `LocalDataWiper` (D9) records the link and the pending removal in one DataStore edit and then wipes. If the app is killed in between, the next launch is signed in and finishes the wipe.
- `LinkReplaceLocal` runs without a prompt, so it checks for local data again inside the write queue, just before wiping. If the user changed something while signing in, nothing is wiped and the outcome becomes `AskCloudOrStay`.
- `Ask*`: show the dialog (`Deciding`). "Stay signed out", back and outside tap all sign the new account out of MSAL and leave the link and data untouched. "Use it with this account" maps to `LinkKeepLocal`.
- The "Export local data first" option is a hook: `Deciding(AskCloudOrStay)` has no export action in this change, and the conflict dialog renders only its two choices (no disabled placeholder). `full-backup` (D11 there) fills the hook later: a third action on `AskCloudOrStay` only, its progress line, and "Use my cloud data" disabled while the export runs. `Deciding` stays in memory as defined here. Nothing in this change depends on `full-backup`.

Sign-in sequence in `AccountRepository.signIn(activity)`:
1. `NetworkMonitor.isOnline()`. If false, emit the offline message and stop.
2. MSAL interactive `signIn` with the Denz scope and `Prompt.LOGIN` (assumed). This always asks for the email, even if the browser still has a session cookie for another person, which prevents account mixing on shared devices.
3. State `SigningIn`.
4. `MeApi.me()` with the fresh access token, using a 15 s call timeout and no automatic retry.
5. `LocalDataDetector.hasLocalData()` in parallel with step 4, as an item of the write queue. It therefore sees every earlier change and never counts old data that is still waiting to be removed. It waits at most 15 s for its turn (D9, delayed removal).
6. `decide(...)`, then apply the outcome. On a `MeApi` failure: state `SignedOut`, message "Couldn't reach Denz. Try again." with Try again. The MSAL account stays cached in memory for the process, so Try again uses `acquireTokenSilent` and needs no new passcode.
7. The "who am I" response's `userId` must equal the MSAL account's `oid`. A mismatch is treated as an error (defence in depth).

Re-authentication from `SignInAgain`: interactive sign-in with a login hint for the stored username. If the returned `oid` differs from `account_id`, that account is signed out of MSAL, the message "Sign out first to use a different account" is shown, and the state stays `SignInAgain`. No decision rules run for the same account.

### D9. Local data detection and wiping

- `LocalDataDetector` (in `auth.data`) runs one read transaction on the IO dispatcher. It enumerates the database's tables from `sqlite_master`, excluding Room's and SQLite's internal tables (`room_master_table`, `android_metadata`, `sqlite_sequence`, and `sqlite_%`):
  - default for every table: **any row counts as local data**, including tombstones. A table added by a later change is therefore counted safely without anyone remembering to register it.
  - overrides for automatically created rows: `user_profile` and `user_preferences` count only rows with `local_revision > 1 OR deleted_at IS NOT NULL`. Rows created by `ensureLocalUser()` have `local_revision = 1` (local-user-settings D3), so an untouched fresh install has no local data, and any edit makes `local_revision` at least 2. A change made and then undone still counts.
  - later changes that add automatic rows (for example `portable-format` default content) add their own override with a criterion that keeps untouched defaults out. This rule is documented next to local-user-settings D12's conventions (assumed placement: a KDoc on the detector plus a design note in those changes).
  - a JVM test reads the exported schema (as in local-user-settings D3's schema test) and fails if a table appears in an override without existing in the schema. A typo in an override would otherwise silently count nothing.
- **One write order.** Today `LocalUserEdits` owns a FIFO queue for name and unit edits, while `LocalUserInitializer` writes outside it. Every edit also creates the local user if it is missing. An edit could therefore slip in before or during a wipe and be lost, or survive a removal. So `LocalUserWriteQueue` becomes an injectable singleton in `data.user`, and three things run through it: edits, startup recovery and wipes.
  - `DenzApplication.onCreate` calls `LocalUserInitializer.initialize()`, which enqueues the first item before any activity exists: finish a pending removal, then `ensureLocalUser()`. It needs one DataStore read and no account code or MSAL.
  - An edit made during a wipe waits behind it and applies to the new local user. The optimistic value still shows at once.
  - Later features that write user-owned records, including records downloaded by `sync`, must use this queue (KDoc on the queue, next to the detector's override rule). `sync` stops its own work before a wipe (its D13).
- **`LocalDataWiper`** (in `data.user`) runs as one queue item. The caller passes the account keys to change and, optionally, a condition that must hold:
  1. Check the condition. If it fails, change nothing and report it.
  2. One DataStore edit: `local_data_removal_pending = true` together with the caller's account keys. This is the point of no return.
  3. `DenzDatabase.clearAllTables()` on the IO dispatcher. Rows are erased, without tombstones: this is not a record deletion that should sync.
  4. `ensureLocalUser()`: a new id with region defaults.
  5. One DataStore edit: remove `welcome_card_handled` (fresh-install welcome rules) and `local_data_removal_pending`. `theme` and other device preferences stay.

  Startup recovery repeats steps 3–5, which are idempotent. If any of them fails, the removal is delayed (below). Screens render the null-user default state while the new user is created (local-user-settings D6).
- **Delayed removal** (owner decision 2026-12-23: it runs in the background, new data waits for it, and nothing hangs). One rule covers it: **a removal keeps its place at the head of the write queue until it has succeeded.**
  - **Retry**: when steps 3–5 fail, the same queue item repeats them after 1 s, 2 s and 5 s, then every 10 s, for as long as the process lives. Startup recovery does the same from its first item. No WorkManager and no retry button: a closed app tries again at its next launch.
  - **New data**: the queue is FIFO with one drain, so every later write waits in memory behind the removal, and the queue itself needs no change. Edits still show at once through the existing optimistic state. They are stored in order, for the new local user, once the marker is gone. Nothing is therefore ever stored that a pending removal could erase, whoever signs in meanwhile. If the app closes first, the waiting changes are lost (accepted by the owner).
  - **The caller does not wait for the retries**: `wipe` returns `INCOMPLETE` after the first failed attempt, while its queue item carries on. Sign-out then shows `SignedOut` and removes the tokens, and "Use my cloud data" shows `SignedIn`.
  - **Whoever needs the removal finished waits at most 15 s**, in the background:
    - Sign-in: the local-data check (D8 step 5) waits for its turn. If the time runs out, the state is `SignedOut` with the message "Old data is still being removed. Try again." The account stays cached, so Try again needs no new passcode. An unreachable cloud is reported first. The wait always contains at least one new attempt.
    - Another removal, which today means signing out with Remove while a removal chosen at sign-in is delayed: if its turn has not come after 15 s, it is withdrawn, so that it can never run later. `wipe` throws, nothing has changed, and the existing `SignOutFailed` path keeps the user signed in. Keep works at once, because it does not use the queue. This cannot happen before `sync`, because no account reports cloud data until then.
  - **Marker cannot be read at startup**: an `IOException` no longer counts as "no removal", because edits stored after it could be erased at the next launch. The read is repeated on the same schedule. Only a `CorruptionException` continues as today: a damaged file never becomes readable again, so no later launch can find a marker in it.
  - **Message**: "Old data isn't fully removed yet. Keep Denz open to save new changes." It is shown once per process, after the first failed attempt, and it blocks nothing. Name and units are edited on Home, Profile and Settings, so it must not depend on Profile. `LocalDataWiper` replaces `recoveryFailed` with one state, true from the first failure until the message was shown or the removal succeeded. The app root passes it to `DenzScaffold` through a composition local defined in `designsystem`, so the visible screen shows it. `MessageKind.RemovalIncomplete` and `Linked.removalIncomplete` go away.
  - **Until the removal succeeds, screens still show the old data**, as the message says. Hiding it would need a gate in every repository and would suggest that it is gone.
  - Rejected: letting edits through and removing only older records (every table would need a reliable "older than" test), storing waiting edits in a file (a second store for user data that must itself be removed), and sign-in without a time limit (it would show "Signing in." for as long as the removal fails).
- **Sign-out `remove`**: state `SigningOut`, then the wiper with "clear `account_*` and `previous_account_id`, set `token_cleanup_pending`", then MSAL `signOut` (local only, works offline), then clear `token_cleanup_pending`.
- **Sign-out `keep`**: one DataStore edit that sets `previous_account_id = account_id` and `token_cleanup_pending` and clears `account_*`. Then MSAL `signOut` and clear `token_cleanup_pending`.
- If the app is killed before the first DataStore edit, nothing has happened and the user is still signed in. After it, the user is signed out on every path.
- Rejected: recovery in `LocalUserInitializer` that also calls the auth code (the earlier plan). It made `data.user` depend on `auth` and started MSAL at launch.
- **Downstream**: the unimplemented changes `sync` (D13) and `account-deletion` (D10) refer to the earlier single marker `pending_sign_out`. They need an update before they are applied.

### D10. API client (Android)

- `data.network`: one OkHttp client (connect timeout 10 s, call timeout 15 s, no cache, no logging interceptor in release, header redaction of `Authorization` in debug logging if any), and one Retrofit instance with the kotlinx.serialization converter (`ignoreUnknownKeys = true`). `sync` reuses both.
- `MeApi.me(@Header("Authorization") bearer)` returns `MeResponse(userId: String, hasCloudData: Boolean)`. The token is passed per call, not through a global interceptor. That keeps the token flow explicit for the single call. `sync` may introduce an authenticator.
- A JVM contract test reads `backend/openapi/denz-api.json` and asserts that the path, method, security requirement and response properties match `MeApi`/`MeResponse` (assumed: replaced by the generated client in `sync`). The file is declared as an input of the Gradle test tasks, and `android-scope.sh` stops skipping the Android jobs for `backend/openapi/*`, so an API change cannot bypass this test.
- `NetworkMonitor.isOnline()` uses `ConnectivityManager.activeNetwork` with `NET_CAPABILITY_INTERNET`, read on demand (no callback registration needed now).

### D11. Backend token validation (Microsoft.Identity.Web, default deny)

- `Program.cs` already uses `ConfigureFunctionsWebApplication` and hides the documentation functions with `UseWhen`. It gains:
  - `services.AddAuthentication(JwtBearer).AddMicrosoftIdentityWebApi(configuration.GetSection("AzureAd"))` with `Instance = https://<sub>.ciamlogin.com/`, `TenantId` and `ClientId` = API client id.
  - `ValidAudience` pinned to the client id (v2 tokens) and `ValidIssuers` pinned to `https://<tenant-id>.ciamlogin.com/<tenant-id>/v2.0` (format measured, see Context).
  - `ValidateLifetime` with Microsoft.Identity.Web's default clock skew.
- **Missing or malformed `AzureAd` settings fail closed**: authentication is not registered, every protected function answers 401, one startup warning names the category `unconfigured`, and `health` is unaffected. The API runs like this in dev between PR 1 and PR 3 (D16), on a local host and in the five host configurations of `update-openapi.ps1`, none of which has these settings.
- `Auth/AuthenticationMiddleware` (`IFunctionsWorkerMiddleware`) runs for every HTTP function:
  - Functions annotated `[AllowAnonymous]` (only `HealthFunction`, which gains the attribute) pass through.
  - The OpenAPI extension's own document and UI functions (azure-foundation D9) are not Denz endpoints. They pass through by an explicit name allowlist, so `update-openapi.ps1` and `backend-contract` keep fetching the document locally. In Azure they stay hidden (azure-foundation D7/D9), so the deployed API's only anonymous endpoint is health.
  - All others call `HttpContext.AuthenticateAsync(JwtBearerDefaults.AuthenticationScheme)`.
    - A failure or missing token gives 401 with `WWW-Authenticate: Bearer` and an empty body.
    - A token without `Data.ReadWrite` in `scp` gives 403 with an empty body. The scope is a constant in code.
  - On success it puts a `DenzUser(ObjectId, TenantId)` into the function context. `ObjectId` comes from the `oid` claim, and the `tid` claim must equal the configured tenant.
  - Exceptions are never serialised.
- `Me/MeFunction`: `GET me`. It reads `DenzUser` only, ignores query, headers and body, and calls `ICloudDataProbe.HasCloudDataAsync(objectId)`. It returns 200 `{"userId":"<oid>","hasCloudData":false}` with `Cache-Control: no-store`.
- `ICloudDataProbe` with `NoCloudDataProbe` (always `false`). This seam exists because `sync` replaces it with a top-1 query on the user's partition, and the tests fake it. No table is created here.
- Logging: the middleware logs only the outcome category (`missing`, `invalid`, `forbidden`) at debug level, never tokens, claims or emails. Microsoft.Identity.Web's PII logging stays off.
- OpenAPI (azure-foundation D9): `GET /api/me` is documented with an `http` `bearer` (JWT) security scheme **on the operation**, because the contract checks reject document-wide security. 200/401/403 responses, the `MeResponse` schema, and a second tag `Account` next to `Health` in `DenzOpenApiOptions.Apply`. `health` keeps no security requirement. The change is additive, so oasdiff reports it as non-breaking.

### D12. "Has cloud data" until `sync`

Without cloud storage, every account reports `hasCloudData = false`, so in production only rules 1, 4 and 5 can occur until `sync` ships. Rules 2 and 3 and their dialogs are fully tested with fakes (unit, Robolectric and Maestro), so they are ready when `sync` provides real answers. `sync` owns the probe implementation and must also define how singleton records (profile, preferences) merge after `LinkReplaceLocal` creates a fresh local user (recorded for `sync`).

### D13. Environment root additions (CI-applied, PR 3)

- `infra/variables.tf` gains `external_tenant_id`, `external_tenant_subdomain` and `api_client_id`, set in `env/dev.tfvars`. They are non-secret identifiers. They are required, and the two ids are validated as GUIDs that are not all zeros.
- Function app settings: `AzureAd__Instance`, `AzureAd__TenantId` and `AzureAd__ClientId`. There is no `ClientSecret`, no `ClientCertificates` and no `ClientCredentials`.
- The variables, settings and values arrive together in PR 3, after the identity apply. Before that the root is unchanged, so `infra-plan` stays green with no diff. No nullable variables or placeholders are needed. (Empty placeholders would also break protected verification, which refuses empty expected values.)
- `infra/tests/dev.tftest.hcl` asserts the exact settings map and the exact contents of `env/dev.tfvars` today. Both assertions are extended with the new entries. The exact map already rejects any secret-like extra setting.
- Source scan (`forbidden-resources.ps1`, PR 1), for everything under `infra/`: fail on `azuread_application_password`, `azuread_service_principal_password`, `azuread_application_certificate`, `azuread_service_principal_certificate`, any `password` block inside `azuread_application`, and any literal redirect URI that does not start with `msauth://dk.rohden.denz/`.

### D14. Profile UI

- `auth.ui.AccountSection` replaces the Account & sync placeholder (local-user-settings D10) inside Profile's `LazyColumn`:

| State | Content |
|---|---|
| `SignedOut` | `StatusIcon` "Local only" + "Your data is stored only on this device" + filled **Sign in** button |
| `SigningIn` | `StatusIcon` "Signing in…" + inline linear progress, no buttons. Other destinations stay usable |
| `SignedIn` | `StatusIcon` "Signed in" + username (or "Signed in" alone) + outlined **Sign out** button |
| `SignInAgain` | `StatusIcon` "Sign in again" + "Your session ended. Sign in again to keep your account connected." + **Sign in again** + text **Sign out** |
| `SigningOut` | `StatusIcon` "Signing out…" + inline linear progress, no buttons. Other destinations stay usable |

- Dialogs are sign-in's own Material 3 `AlertDialog`s (app-shell defines no dialog pattern; `full-backup` builds on this conflict `AlertDialog`) that survive rotation (state held in `ProfileUiState`) and use string resources. Texts are assumed wordings:
  - **Conflict**: title "This account already has cloud data". Actions "Use my cloud data (local data will be lost)" and "Stay signed out", stacked vertically so long labels wrap at 200%, with no default focus. The stacked action list is where `full-backup` later adds "Export local data first" (D8 hook). It is empty of that option now.
  - **Other account's data**: title "Use this data with the new account?", body "The data on this device was last used with another account." Actions "Use it with this account" and "Stay signed out".
  - **Sign out**: title "Sign out". Two radio options "Keep data on this device" (selected) and "Remove data from this device", plus a warning line shown when Remove is selected: "Data that isn't in the cloud is deleted for good." Buttons Cancel and Sign out.
- These are choice dialogs, not confirmations, so they do not conflict with the "undo instead of are-you-sure" principle. They are consistent with the brief's non-blocking rule: the conflict and other-account prompts appear only after an explicit Sign in (and the sign-out dialog only after tapping Sign out), never on launch or during normal use, and the rest of the app stays usable.
- Messages (offline, cloud unavailable, old data still being removed, generic, different account) use the app-shell snackbar host, with Try again where the spec asks for it. The message about a delayed removal is not an account message and appears on any screen (D9).
- Activity access: the Sign in click handler passes the current activity from `LocalActivity` straight to `AccountRepository.signIn(activity)`. No activity reference is stored beyond MSAL's call.

### D15. Testing approach

| Area (spec requirement) | Test type | Runs in |
|---|---|---|
| `FirstSignInRules` (all rows plus edge combinations), wipe/keep step sequencing, username fallback | Pure JUnit (property-style table tests over all input combinations) | `quickCheck` |
| `LocalDataDetector` (fresh install, name set, unit changed and back, tombstone, theme only, unknown new table counts, override-table existence check) | Robolectric + in-memory Room, schema JSON test | `quickCheck` |
| `LocalDataWiper`, the write queue and startup recovery: a kill at each step, an edit before, during and after a wipe, an edit during `LinkReplaceLocal`; a database that refuses once, several times and until a restart; edits held and then stored in order; an unreadable and a damaged marker file; a withdrawn removal | Robolectric, file-backed Room + temp DataStore, simulated restart | targeted, `quickCheck` |
| Startup does no sign-in or network work: `DenzApplication` start and Home, signed out and signed in, create no `AuthClient` or `MeApi` and send no request | Robolectric Hilt test with counting fakes behind `Provider` | `quickCheck` |
| `AccountRepository` state machine (offline, cancel, timeout, Try again without new passcode, process death, different-account re-auth, `MsalUiRequiredException` → `SignInAgain`, network error stays signed in) | JUnit + coroutines-test + Turbine with fake `AuthClient`, `MeApi`, `NetworkMonitor`, `AccountLinkStore` | `quickCheck` |
| `MeApi` client (200, 401, malformed JSON, timeout, no cleartext) and OpenAPI contract match | JVM + MockWebServer, JSON read of committed OpenAPI | `quickCheck` |
| Profile account section and all dialogs (all states, rotation, TalkBack, 200%, tablet, light/dark) | Compose on Robolectric + Roborazzi matrix with ATF | `quickCheck` |
| Hilt replacement of `AuthClient`/`MeApi` | `@HiltAndroidTest` with `@TestInstallIn` | `quickCheck` |
| No fake in non-e2e builds, no `Log` of tokens in `auth`, MSAL logging config | Konsist rules + a Gradle check that the debug and release classes contain none of the classes compiled from `src/e2e` | `quickCheck` |
| Merged release manifest: only the two network permissions, only the Denz redirect exported, no cleartext | `ReleaseManifestPolicy` with positive and negative cases | `quickCheck` |
| **MSAL smoke, offline**: the committed config builds a single-account client, there is no current account, and the redirect hash equals the running app's signing certificate. It uses no network and never skips itself, because `android-device` fails a test that is skipped in both navigation passes | Instrumented on the emulator (debug build, shared keystore) | `connectedCheck`, CI `android-device` |
| Real values: no placeholder in `dev.properties`, scope and client ids well-formed, hash equals the committed keystore | JVM test, added in PR 4 | `quickCheck` |
| Journeys: offline Sign in message, fake sign-in without cloud data (local user kept), fake with cloud data + local data → conflict prompt → Stay signed out, Use cloud data, sign-out keep and remove, other-account prompt. StrictMode stays clean while signed in | Maestro flows on the `e2e` build, tagged `smoke`. Fake scenario passed by `launchApp` arguments, read only by e2e code | CI `android-device` |
| Backend auth: valid, missing, malformed, expired, not-yet-valid, wrong issuer, workforce issuer, wrong audience, wrong signature, missing scope, wrong `tid`; missing and malformed settings; health stays anonymous; only `health` is `[AllowAnonymous]` and the pass-through set is exactly `health` plus the OpenAPI extension allowlist (reflection test over all functions); `me` ignores request-supplied ids; no-store; no detail in error bodies | xUnit with an in-test RSA key and a static OpenID configuration replacing metadata download | `backend-test` |
| Host smoke: `GET /api/me` without token → 401 empty body | real host + Azurite | `backend-contract` |
| Identity root (redirect URIs from hashes, hash validation, scope, token version, pre-authorisation, grants, no credentials) | `terraform test` with `mock_provider "azuread"` | `infra-static` |
| Tenant resource, env root settings, `plan-check` identity mode and tenant exception, forbidden azuread resources, user-flow checker samples | `terraform test` + policy and script fixtures | `infra-static` |
| Owner tooling: targets, shared inventory, time limit, readback over a new connection after a long apply, tainted tenant refused. A planned import of the tenant is covered only as a refusal: native planning stops with `established state changed` and leaves state and attempt record unchanged (D3). | `test-owner.ps1` fixtures | local |
| Deployed `/api/me` rejects anonymous calls; median latency is reported only | `smoke-health.ps1` extended (10 unauthenticated calls) with its own fixtures | `deploy-dev` |
| Live issuer equals the pinned issuer | `check-user-flow.ps1` against public metadata, after the identity apply | manual run, verdict in the PR |
| Real email-OTP sign-in end to end | Owner manual check on the S26 Ultra, recorded in the PR | manual |

**`e2e` build type**: `initWith(debug)`, signed with the shared keystore. `initWith` copies settings but no source sets or `debugImplementation` dependencies, so:
- `e2e` adds `src/debug/kotlin` (StrictMode setup and classification) to its sources next to `src/e2e/kotlin`. `ui-test-manifest` is not needed, because no Compose test runs on `e2e`. Its unit and instrumented test variants are disabled.
- The real `AuthModule` and `MsalAuthClient` live in `src/msal/kotlin`, which the variant API adds to **every build type except `e2e`**. That includes `benchmarkRelease` and `nonMinifiedRelease`, which the baseline-profile plugin creates and which would otherwise not compile. `src/e2e/` provides `FakeAuthModule` with `FakeAuthClient` and `FakeMeApi`.
- `src/e2e/kotlin` and `src/msal/kotlin` join Detekt's source list, and the dependency locks gain the `e2e` classpaths.
- `MsalAuthClient` is a thin adapter that JVM tests cannot run. It is excluded from Kover's 80% floor with that reason and covered by the MSAL smoke and the owner check. All logic stays in `AccountRepository`.

CI's `android-device` job runs `connectedCheck` on `debug`, then installs the `e2e` APK for the Maestro smoke set (the existing flow included), then runs the install-replace check on the debug APK as before. No new required check is added. The nightly runs no Maestro and stays as it is.

**Existing tests that change because the spec changes** (intended, not weakened):
- `ReleaseManifestPolicy` and its tests: from "no `INTERNET`" to the exact allow-list in D6.
- `OfflineLaunchTest` and `ProfileScreenTest`: they assert that the app has no `INTERNET` permission. They now assert that no request is sent while signed out. The disabled Sign in button becomes enabled (`profile` delta).
- `dev.tftest.hcl` (D13), `test-openapi.ps1`, `test-smoke-health.ps1`, `test-deploy-workflow.sh` and `android-scope.test.sh`: new expected entries.
- `fixtures-local-apply.ps1`: a successful apply now signs in three times instead of two.
- `LocalDataWiperTest`, `AccountRepositorySignOutTest`, `AccountRepositoryFirstSignInTest` and `ProfileAccountTest`: a refused removal used to wait for the next launch with the generic message. They now assert the retry in the same process, the held changes and the new message (D9).

**CI wiring**: `infra.yml` hard-codes `infra infra/bootstrap` for validate, test and TFLint. Both lists gain `infra/identity`, and the user-flow checker's fixtures run there.

### D16. Delivery in four PRs

The owner decided on 2026-12-23 that bootstrap code is merged before it is planned and applied, and recorded by a second PR. That rules out one PR for the whole change. The owner confirmed this four-PR split the same day. It keeps `main` deployable and needs no feature flag, because the app comes last:

| PR | Content | Merges when | After the merge |
|---|---|---|---|
| 1 Foundation | Slices 1–2: `GET /api/me`, tenant and identity Terraform, policy, owner tooling, runbook, CI wiring, shared debug keystore | the whole-change review is clear and every required check is green | `deploy-dev` may be approved: no infrastructure change, and `/api/me` answers 401 to everyone. Once that run has ended, the tenant is planned and applied from this commit |
| 2 Record | `infra/owner/bootstrap-applied.json` and `external_tenant_id` in `infra/identity/env/dev.tfvars` | the tenant apply succeeded, the re-plan from the corrected commit (D3) shows no changes and the owner confirmed the record | Clean drift check and `StateStorage`. Then identity state setup, identity apply, user flow and its check |
| 3 API settings | D13: variables, values and `AzureAd__*` settings | the identity re-plan is clean and the user-flow check passed | The owner approves `deploy-dev`. The API accepts Denz tokens |
| 4 App | Slices 3–8 with the real `dev.properties` | the owner's full sign-in check on the S26 Ultra, with a build of this PR | Nothing to deploy |

- **Users never see a broken Sign in**: until PR 4 merges, the app on `main` keeps its disabled button. When it merges, the tenant, the registrations and the API already work and have been checked with that app.
- All code is written and reviewed on one working branch before PR 1. PR 1 is cut from it, and the rest is rebased. CI is green on every PR without the tenant: offline tests use their own values, `infra-plan` shows no diff before PR 3, and PR 4 is a draft with placeholders until PR 3 is deployed.
- Rejected: two PRs with a "sign-in available" build flag (temporary code and a second UI state to test), and merging the app before the API settings (Sign in would fail for whoever installs that build).

## Performance

- **Main-thread impact**:
  - App start: no sign-in, MSAL or network work, signed in or signed out. The account state is read from DataStore in the background as part of the existing device-preferences flow. The existing background initializer reads one DataStore key more. Only after an interrupted removal does it also finish that removal, and repeat it in the background if it fails (at most one attempt every 10 s after the first three retries).
  - MSAL initialisation (config parsing and cache setup, tens of ms) runs on the IO dispatcher on first need.
  - The "who am I" call, local-data detection and wiping all run off the main thread. The UI shows `SigningIn` or the dialogs from `StateFlow` updates only.
  - Custom Tabs open in a separate browser process. Returning to the app is a normal activity resume.
- **Expected latency**:
  - Inline progress within 100 ms after returning from the sign-in page (one state emission).
  - Local-data check under 200 ms (assumed. A handful of `EXISTS` queries).
  - "Who am I" warm: server under 100 ms (token validation with cached keys, no storage call). End to end from a phone is typically under 1 s.
  - Cold "who am I": up to the 10 s Flex cold-start budget (azure-foundation) plus one OpenID metadata fetch, inside the 15 s timeout.
  - Wiping: one `clearAllTables` transaction, under 500 ms for today's data (assumed). Non-blocking either way.
- **How measured**:
  - A JVM test proves that startup creates no sign-in or API client and sends no request, signed out and signed in (D15).
  - Startup and frame-timing benchmarks stay **signed out**, and the baseline-profile journey keeps the signed-out Profile (owner decision 2026-12-23: no signed-in benchmark). Because this change touches `DenzApplication`, they run once locally at the end of the Android work.
  - StrictMode (app-shell D21) runs during the Maestro journeys including sign-in, signed-in use and sign-out. The journeys use the fake, so MSAL itself is covered by StrictMode only in the instrumented smoke and the owner check on a debug build.
  - Konsist bans blocking calls in `auth.ui`.
  - The `deploy-dev` smoke writes the warm `/api/me` (401 path) median to the job summary. It is **reported only** (owner decision 2026-12-23), like the health latency.
  - The backend unit tests assert that validation makes no storage call before authentication.

## Security

- **Secretless**: confirmed for runtime and CI.
  - The Android app is a public client (MSAL, PKCE handled by MSAL) with no client secret.
  - The API validates tokens and calls no downstream API, so it needs no credential.
  - No password or certificate exists on any app registration, and the policy scan enforces this.
  - Identity Terraform runs with the owner's interactive sign-in.
  - CI gains no new credential or secret.
- **Exception APPROVED by the owner on 2026-12-23**: the committed shared debug keystore (D6). It is a signing key, but it uses the Android SDK's public standard credentials and signs only debug, e2e and interim builds. It lets the same redirect URI work on every machine and in CI without a GitHub secret.
  - Risk: anyone can sign an APK as `dk.rohden.denz` with this key. Android refuses to install it next to an existing `dk.rohden.denz` with a different key, and it can only obtain tokens for the person who signs in with it on that device, in the dev tenant.
  - Real users get the release key's hash later, and the debug hash is removed from the prod tenant's registration (prod never lists it).
  - Rejected alternatives: per-machine debug hashes (CI emulators get a fresh key per run), and a keystore in a GitHub secret (a real secret).
- **Assets**: the user's tokens (access and refresh), the account identifier and email, the local data that a wrong decision could destroy or hand to someone else, the API, and the external tenant's configuration.
- **Trust boundaries**:
  1. App ↔ system browser ↔ `ciamlogin.com` (redirect back through `msauth://`).
  2. App ↔ Function app over the internet.
  3. Function app ↔ `ciamlogin.com` metadata and keys.
  4. Owner workstation ↔ the external tenant (Terraform, user flow).
  5. Test-only code ↔ shipped code.
- **Threats and mitigations**:

| Threat | Mitigation |
|---|---|
| Token theft from the device | MSAL's cache is encrypted with an Android Keystore key in app-private storage. Auto-backup is off with exclusion rules (app-shell). Tokens are never logged (Konsist rule, MSAL PII off, no OkHttp body logging in release). Short-lived access tokens (tenant default). Sign-out removes the tokens. The admin can revoke sessions (Learn: supported in external tenants). A rooted or compromised device is out of scope |
| Token theft in transit / replay elsewhere | HTTPS only: cleartext disabled app-wide, HTTPS-only Function app with TLS 1.2. The API accepts only its own audience (no confused deputy). Tokens are sent only to the configured base URL. No certificate pinning (Microsoft rotates certificates; accepted) |
| Redirect hijack / authorization-code interception | Redirect URI bound to package + signing certificate hash, and MSAL uses PKCE. The `BrowserTabActivity` filter matches only the Denz host and path. MSAL's second redirect activity is removed from the manifest. System browser, not WebView, so the app never sees the passcode. The policy scan and the identity plan check reject any other redirect URI |
| Account mixing on shared devices | `Prompt.LOGIN` on every interactive sign-in. The other-account prompt (rule 4) before local data is used with a new account. Same-account return (rule 1) without a prompt. Re-auth with a different account refused. The `userId` must equal the MSAL `oid`. Server partitions only by the validated `oid` and `tid`, never by a client-supplied id |
| Accidental or malicious wiping | Wipe only after an explicit choice: Keep is preselected and Remove shows a warning. "Use my cloud data" spells out the loss and is never preselected. Dismissal is always the safe option. Rules 3 and 2 only wipe when the server says cloud data exists, and until `sync` it never does. Rule 3 checks for local data again right before wiping. The detector counts unknown tables as data (fail safe). Edits, recovery and wipes share one queue, so none is lost or survives by accident. Interrupted wipes complete instead of leaving half-states. While a wipe is delayed nothing new is stored, so it can never erase newer data or data of the next account |
| Forged or other-tenant tokens | Microsoft.Identity.Web validates signature (tenant keys), pinned issuer, audience and lifetime. The middleware checks `tid` and scope. Missing settings refuse every call. Default-deny middleware with a reflection test that only `health` is anonymous |
| API abuse and cost | Anonymous calls end at the middleware with 401, with no storage access. Worst-case scale is capped by azure-foundation's `maximum_instance_count` |
| Phishing look-alike sign-in page | Sign-in happens in the system browser on `*.ciamlogin.com`, with its address visible. Custom branding is out of scope |
| Test fake shipped | Fake code only in `src/e2e`. A Gradle check on debug and release classes and Konsist rules |
| Extra attack surface from MSAL's dependencies (NFC, exported Google and MSAL components) | Removed from the manifest. The release manifest test allows an exact list and fails on anything a later update adds |
| Dependency confusion through the extra Maven feed | `exclusiveContent` limits the feed to `com.microsoft.device.display`, strict dependency locking pins versions, and Trivy and dependency review scan them |
| Owner workstation compromise or approval used for the wrong tenant or root | Interactive MFA sign-in, no stored credential. Tenant: the guarded apply of `azure-foundation` D4. Identity: approval bound to the plan's digest, tenant and revision, a fail-closed identity policy, a backend pinned to the workforce tenant, Terraform's lock and stale-plan refusal, and a clean re-plan (D5). The identity root can change only two app registrations without credentials, which is why a lighter procedure is acceptable |

- **Data at rest**: no new user data in the cloud. On the device, the account keys live in `device_preferences` (app-private). The email address is personal data and is never logged or shown outside Profile.
- **Data in transit**: TLS 1.2+ to `ciamlogin.com` and the Function app.
- **Authn/authz**: authentication by Entra External ID with email OTP only (user flow check, D4). Authorization by the `Data.ReadWrite` scope plus per-user partitioning by `oid` (enforced by `sync` for data).
- **Untrusted inputs**: the redirect intent (validated by MSAL), the "who am I" response (strict schema, `oid` cross-check) and the API request (no inputs used besides the token).
- **Step 0**: the security tooling PR's threat review should include this table. Nothing here conflicts with it.

## Cost

No new running cost. The only new Azure resource, the external tenant (`ciamdenzdeveu`, `ciamDirectories`, SKU `Base`/`A0`), is free for the first 50,000 monthly active users. This is already part of the owner-approved dev estimate ("Entra External ID, free below 50,000 MAU"), recorded as **APPROVED** in the decisions brief section 0 on 2026-12-15. No extra approval is needed. The SKU name `Base` does not change this: the tenant reports the basic `MAU` billing model, and the retail price list shows only a free `Standard Monthly Active Users` meter (checked on 2026-12-24).

| Item | SKU / tier | Usage assumptions (dev) | Est. monthly cost (dev) | Pricing source |
|---|---|---|---|---|
| External tenant `ciamdenzdeveu` | External ID, `Base`/`A0` (core MAU) | 1–5 monthly active users | $0.00 (free below 50,000 MAU) | https://learn.microsoft.com/entra/external-id/external-identities-pricing |
| Email one-time passcodes | included | a few sign-ins/month | $0.00 (assumed: only SMS and premium add-ons are charged, and none are used) | same |
| App registrations, service principals, user flow | n/a | n/a | $0.00 | free |
| `GET /api/me` executions | existing Flex Consumption | about 100 calls/month (sign-ins + smoke) inside the existing free grant | $0.00 | https://azure.microsoft.com/pricing/details/functions/ |
| **Total added** | | | **$0.00** | |

**Prod (later)**: a separate prod external tenant of the same shape, still free at the owner's usage. Recorded and approved in the change that adds prod.

**Cheaper or alternative options considered**:
- Users in the workforce tenant (guests or members): mixes app users into the subscription's tenant. Rejected by tech-stack.md.
- Azure AD B2C: superseded by External ID (assumed: not offered to new customers).
- Third-party identity services (Firebase Auth, Auth0): off the binding stack and need approval.
- Built-in App Service authentication ("Easy Auth") instead of Microsoft.Identity.Web: free too, but its Flex Consumption support and external-tenant issuer handling are less testable locally. The owner approved Microsoft.Identity.Web.

## Risks / Trade-offs

- [The tenant is the first live remote bootstrap apply. The native procedure has only been proven live with a plan without changes] → Every mismatch makes planning or the apply refuse, not pass. Listed under Outstanding verification until it has run.
- [The `ciamDirectories` API is preview-only and may fail or change] → Fallback: manual creation in the admin center, then a Terraform `import`. The guarded procedure refuses that import today, so a narrow fix must be reviewed and merged first (D3). This delays the rollout, but nothing is lost. `prevent_destroy` guards against accidental deletion. The tenant id is copied into tfvars, so no other root depends on the azapi resource's shape.
- [A failed or interrupted tenant creation leaves a tainted entry in the bootstrap state] → All bootstrap checks and plans stop, and with them deployment approvals, until a separately approved state correction (D3). Diagnose in Azure first. The state storage keeps earlier versions.
- [Tenant creation takes longer than the 15 minutes the owner tooling allows today] → 60-minute apply limit and a new connection for the readback (D3). If Terraform still runs out of time, the outcome is treated as uncertain.
- [The tenant's ARM id or location comes back in another form than coded, or `createTenantProperties` shows as a change, so the re-plan or the inventory check differs] → A different id makes the readback fail and the outcome uncertain. The re-plan right after the apply shows the rest. Correct the code or the expected id by PR as described in D3. Do not edit state and do not apply an update to clear it. The SKU name was such a case (D3).
- [The SKU name `Base` is undocumented. Azure may refuse it when a tenant is created, or return another name later] → It matters only if the tenant is ever created again, which `prevent_destroy` guards against. Fallback: create with `Standard`, which worked, and correct the name by PR afterwards. A later change of the returned name shows up in the drift check and is handled as in D3.
- [The `azuread` provider or the Azure CLI token does not work against an external tenant (unverified)] → Seen at the first plan, before anything changes. Fallback: the owner creates the two registrations by hand from the documented values, as the spec allows for settings that code cannot manage, and they are imported once the provider works. Recorded in the PR.
- [The user flow cannot be exported, or the email passcode provider id differs. Neither happened on 2026-12-24 (D4)] → The owner checks the same five points in the admin center and records them, and the checker's expected id is corrected from the first real response.
- [MSAL refuses to build its client from the placeholder values] → The smoke test shows it while the slice is written. Fallback: use a real-looking random GUID on the branch.
- [The user flow is not in Terraform, so it can drift] → The check script, run on setup and on every identity change, with its result in the PR. Accepted by the owner on 2026-12-23 (D4).
- [Wrong identity values are copied into tfvars or Android properties] → The real-values test catches placeholders and a wrong hash. A wrong API client id fails the owner's sign-in check before PR 4 merges.
- [MSAL behaviour with `Prompt.LOGIN` or CIAM authority on Samsung browsers] → Owner check on the S26 Ultra with Samsung Internet and Chrome as default browser, before PR 4 merges.
- [Tokens of an interrupted sign-out stay on the device until Profile is next shown] → They are encrypted, app-private and unused, because no link exists. Accepted, so MSAL never starts at launch.
- [Drift is reported between the tenant apply and PR 2] → Expected and short. No deployment is approved in that window.
- [Device storage keeps refusing the removal] → The app stays usable and says that new changes are not saved yet. They are lost if the app closes first, and the old data stays on the device and visible until a retry succeeds (accepted by the owner on 2026-12-23). Sign-in cannot complete until then, but it never hangs (D9).
- [`clearAllTables` also clears a future non-synced table that should survive] → None exist. A later change that adds one must exclude it from the wiper explicitly. Noted next to the detector's override rule.
- [Until `sync`, `hasCloudData` is always false, so a user who signs in on two devices links both local users to one account] → Intended per the brief ("local data will upload when sync exists"). `sync` defines the merge of two local users' singleton records (D12).
- [Committed debug keystore is misused] → Limited to dev, see Security. Prod never lists its hash.
- [The interim release build is signed with the debug key and points at dev] → Unchanged from app-shell until `play-readiness`/`workout-logging` introduce real signing and its hash.
- [The added journeys push `android-device` past its 45-minute limit] → Measure on the first PR 4 run. Raise the limit before splitting or dropping journeys.
- Trade-off: identity plans remain private on the owner workstation. PRs receive only redacted action summaries and outcomes, as for bootstrap.
- Trade-off: no automated real-account sign-in in CI. A test user with a password would be a stored secret. Real sign-in is covered by the owner check, and required CI does not depend on the live tenant being reachable.

## Migration Plan

Steps 1–2 need nothing from Azure. Steps 3–5 follow the runbook's order for changing the established bootstrap.

1. **Write all code** on the working branch: slices 1–8 with offline tests, mock providers and placeholders.
2. **Verify and review the whole change** offline (slice 9). The security review also clears the identity procedure (D5) and the tooling edits (D3).
3. **PR 1**: merge. Approve its deployment after clean protected verification. Installs signed with a per-machine key must be uninstalled once (D6).
4. **Tenant**: wait until no deployment is running. Clear the merged tooling revision, prepare a separate clean checkout of that `main` commit and require a clean drift check from it. Verify the provider registration, plan with the native procedure (exactly one creation, nothing else), get private owner review and one approval, and apply. Run the native procedure again, which must report no changes, and read the tenant id. It showed the SKU name, so the correction is merged by its own PR first and the native plan is repeated from that commit. The stored state then needed a separately approved refresh-only write (D3). Approve no deployment until step 5 is done.
5. **PR 2**: update the applied record, naming the corrected commit (D3), and add the tenant id. The owner confirms the record before the merge. Require a clean drift check, and run `StateStorage`. The deployment that this merge queues may be approved or rejected: nothing changes.
6. **Identity**: from that `main` commit, set up the state, then plan, check, approve, apply and re-plan (D5). The user flow is created and its two responses are exported (D4), and `check-user-flow.ps1` passes.
7. **PR 3**: add the settings and values. After the merge the owner approves `deploy-dev`. The smoke confirms that anonymous calls get 401, and protected verification is clean.
8. **PR 4**: replace the placeholders, add the real-values test and rerun the affected checks. With a build of this PR the owner checks real sign-in on the S26 Ultra, including restart, airplane mode, both sign-out choices and a second email address. Then merge.

Rollback:
- PR 4: revert it. The app returns to the disabled Sign in button. Stored account keys in DataStore are ignored by the old code, and MSAL's cache is removed with the app's data or left unused. A pending removal would not be finished, so revert only builds that are not in that state (dev only, one user).
- PR 3: revert it. The API refuses all tokens again.
- PR 1: revert the backend part if needed. Never revert the tenant resource or its tooling entries after the apply: the tenant stays because of `prevent_destroy`, and deleting it is a deliberate manual action.
- The owner may destroy `infra/identity` (app registrations) under its own approved plan.

## Open Questions

- Social or other OIDC sign-in providers can be added later by a separate change. Google and Apple need a client secret stored in the tenant, so that change needs secret approval. Existing users keep their original sign-in method (Microsoft Learn). Whether a social sign-in can be linked to an existing email-passcode account is unverified.
- The `msgraph` provider is closed for this change (considered again on 2026-12-23, D4). The Azure CLI token turned out to be able to manage flows in the external tenant (D4), so a later change may look at it again. The provider itself was not tried.
- A federated CI identity in the external tenant (app registration with GitHub OIDC) once Graph application permissions there are verified. Until then identity changes require owner-approved local plans.
- The release signing certificate hash is added by the change that introduces release signing (`workout-logging` for the Play internal track, or `play-readiness`).
- Scope name `Data.ReadWrite` and all dialog and status wordings are assumed. They can change without changing the approach.
- For `sync`: implement `ICloudDataProbe`, and define how singleton records merge after `LinkReplaceLocal` or when two devices link two local users to one account. `sync` and `account-deletion` must also replace their references to `pending_sign_out` (D9).
- A nightly real-account sign-in test would need a test user with a stored password (a secret). It is deferred until the owner decides.

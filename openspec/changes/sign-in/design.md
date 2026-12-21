# Design

## Context

This change builds on three unarchived changes and reuses their decisions without redefining them:
- `app-shell`: the Android project, navigation, `DenzScaffold`/`DenzTopAppBar`/`DenzIcons`, the undo pattern, the Konsist rules (app-shell D18), `quickCheck` (D19), StrictMode (D21), the Maestro smoke flow (D22), benchmarks (D23) and the CI jobs `android-quick`, `android-assemble` and `android-device`.
- `local-user-settings`: Hilt modules in `dk.rohden.denz.di` (D9), `DenzDatabase` and the sync-ready entity convention (D3/D4), the storage split with device preferences in DataStore (D5), `LocalUserInitializer` and `ensureLocalUser()` (D6), and the Profile screen with its Account & sync section (D10).
- `azure-foundation`: the owner-controlled bootstrap root and local apply procedure (D4) with state in `stdenzsharedswc`, the environment root `infra/` (D5/D7), the backend skeleton with `TableServiceClientFactory` (D8), the OpenAPI gate (D9), `mock_provider` tests (D10), the static and policy checks (D11), the workflows (D12) and the post-deploy smoke (D13).

See proposal.md (Why) for motivation and `specs/authentication` for the required behaviour. Constraints that shape this design:

- **Facts checked on Microsoft Learn (2026-12-15):**
  - An external tenant can be created as the ARM resource `Microsoft.AzureActiveDirectory/ciamDirectories` (API `2023-05-17-preview`). It is resource-group scoped, takes a data `location` (`Europe` and others), `countryCode`, `displayName` and SKU `Standard`/`A0`, and has an `azapi` definition.
  - The creator needs at least the Tenant Creator role. Creation can take up to 30 minutes.
  - External tenants support email one-time passcode as a first factor for sign-up and sign-in through a sign-up/sign-in user flow. User flows are managed through the Admin center or Microsoft Graph (`identity/authenticationEventsFlows`, v1.0). Each application can be linked to only one user flow.
  - The MSAL authority for Microsoft-hosted sign-in is `https://<tenant-subdomain>.ciamlogin.com/`. Microsoft's Android tutorial for external tenants uses an MSAL config with an authority of type `CIAM`, single-account mode and a redirect URI `msauth://<package>/<signature hash>` registered on the Android platform.
  - App registrations in external tenants are single-tenant only. They support federated credentials, and admin consent is required for delegated permissions to custom APIs. "Expose an API" with custom scopes is supported.
  - Microsoft.Identity.Web validates signature, issuer, audience, lifetime and scopes. The documented authority form for external tenants is `https://<subdomain>.ciamlogin.com/`.
- **Not verified, so treated as assumed:**
  - whether the `azuread` provider can manage user flows: it has no such resource as far as known.
  - whether a Graph *application* permission such as `Application.ReadWrite.OwnedBy` can be granted to an automation app in an external tenant. Learn lists a restricted permission set for external tenants.
  - the exact token issuer format (`https://<tenant-id>.ciamlogin.com/<tenant-id>/v2.0`).
- **Owner approvals already given** (brief section 0): MSAL Android (binding stack), Retrofit + OkHttp with kotlinx.serialization, Microsoft.Identity.Web, and the dev cost estimate that already includes External ID (free below 50,000 MAU).
- **The app has no network access yet.** It declares no `INTERNET` permission, and app-shell signs both build types with a per-machine debug keystore. MSAL redirect URIs are bound to the signing certificate, so a per-machine key cannot work for CI or for a second machine.
- **No cloud data storage exists yet.** `sync` defines the table layout (PartitionKey = user object id, proposed). This change must not invent it.

## Goals / Non-Goals

**Goals:**
- One account state source on the device, readable instantly from local storage, so Profile never waits for network (D7).
- The first-sign-in decision as one pure, exhaustively tested function, and a local-data check that is safe by default: an unknown table counts as data (D8, D9).
- Default-deny API protection: every function except `health` requires a valid Denz token, enforced in one place and checked by a test (D11).
- Identity infrastructure in code wherever a provider exists, with separate owner approval per local plan, no credential on any app registration and no new CI privilege (D3, D4, D5).
- Zero added work on app start (Performance).

**Non-Goals:**
- No CI identity in the external tenant. Identity and bootstrap changes use the local approval procedure in `azure-foundation` D4.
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
| Transitive MSAL repository needs: if the pinned MSAL still pulls `com.microsoft.device.display:display-mask` from Microsoft's Azure DevOps Maven feed, that repository is added with a content filter limited to that group | build | resolve MSAL's dependency | Part of the MSAL approval (assumed). Removed when no longer needed |
| Retrofit + `converter-kotlinx-serialization`, OkHttp | app | the "who am I" call with timeouts. Reused by `sync` | Approved (brief) |
| OkHttp `mockwebserver` | test | JVM tests of the API client: timeouts, 401, malformed body | Test artifact of approved OkHttp (assumed: no extra approval) |
| AndroidX Browser (Custom Tabs) | app (transitive via MSAL) | MSAL's browser sign-in | Platform (Jetpack) |
| `Microsoft.Identity.Web` | backend | JWT bearer validation: issuer, audience, signature, lifetime, scope | Approved (brief) |
| `Microsoft.Azure.Functions.Worker.Extensions.Http.AspNetCore` | backend | `HttpContext` and authentication schemes in the isolated worker (ASP.NET Core integration) | Binding stack tooling. Already used if azure-foundation picked `ConfigureFunctionsWebApplication` (assumed) |
| `Microsoft.IdentityModel.JsonWebTokens` | backend test | build signed test tokens with a test-only RSA key | Transitive dependency of Microsoft.Identity.Web |
| Terraform `azuread` provider (pinned `~> 3.<minor>`, lock file committed) | infra/identity | app registrations, scopes, consent | Named in tech-stack.md |
| Terraform `azapi` (already pinned in both roots by azure-foundation D2) | infra/bootstrap | the `ciamDirectories` tenant resource | Named in tech-stack.md |

Deliberately not added:
- the `msgraph` Terraform provider, which could manage the user flow. It is a new dependency and needs owner approval (Open Questions). The user flow is a checked owner step instead (D4).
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
                 FirstSignInRules (pure), LocalDataDetector, LocalDataWiper
  data.network   NetworkMonitor (ConnectivityManager), OkHttp/Retrofit setup
  di             AuthModule (debug + release source dir) | FakeAuthModule (src/e2e only)
      |  MSAL, system browser (Custom Tabs)
      v
  <tenant>.ciamlogin.com   Entra External ID external tenant "ciamdenzdeveu" (assumed name)
      |  access token (aud = Denz API, scp = Data.ReadWrite)
      v
  func-denz-dev-swc   GET /api/me   (Microsoft.Identity.Web, default-deny middleware)
                      GET /api/health (anonymous, unchanged)

Terraform
  infra/bootstrap   (local, owner approval)  + azapi ciamDirectories in rg-denz-shared-swc
  infra/identity    (local, separate owner approval, NEW)  azuread against the external tenant: Denz API + Denz Android
  infra             (CI)     + AzureAd__* app settings on func-denz-dev-swc
```

Package rules (adds to app-shell D18 and local-user-settings D13):
- `auth` is a feature package (`auth.ui`, `auth.data`). `data.network` is a shared `data..` package, because `sync` reuses it. Hilt modules, real and fake, live in `di`.
- Profile hosts the account UI, so one cross-feature exception is added to the Konsist rules: `profile.ui` may import `auth.ui` (the section and its dialogs) and `auth.data`'s `AccountRepository` and `AccountState`. No other feature imports `auth`. The Konsist rule lists this exception explicitly, so any other cross-feature import still fails.

### D3. External tenant bootstrap (owner-approved `azapi` plan)

- The bootstrap root gains `azapi_resource` of type `Microsoft.AzureActiveDirectory/ciamDirectories@2023-05-17-preview`:
  - name `ciamdenzdeveu` (assumed: `ciam` after the resource type, `eu` for the data location. Pattern `^[a-zA-Z0-9]{1,26}`, so no hyphens. The name becomes `ciamdenzdeveu.onmicrosoft.com` and the sign-in host `ciamdenzdeveu.ciamlogin.com`).
  - parent `rg-denz-shared-swc`, where CI has no rights, so a compromised workflow cannot delete the tenant.
  - location `Europe` (data residency), `countryCode = "DK"`, `displayName = "Denz (dev)"`, SKU `Standard`/`A0`.
  - tags `project=denz`, `env=dev`, `managed-by=terraform`.
  - `lifecycle { prevent_destroy = true }`, and `ignore_changes` on `body.properties.createTenantProperties`, because these are create-only and not returned by reads (assumed).
- Naming and region exceptions: the resource deviates from `<abbrev>-denz-<env>-<region>`, and its location is a data geography, not `swedencentral`. Both are recorded here as exceptions (assumed, owner may rename before the first apply). Bootstrap mock tests and private plan policy verify the exact reviewed exceptions only for this tenant resource.
- Verify `Microsoft.AzureActiveDirectory` registration before planning. Registration needs separate owner authorization; planning must not change provider registrations. The local agent runs Terraform throughout under `azure-foundation` D4, including planning, approved apply and verification.
- Output: `external_tenant_id` (from `properties.tenantId`) and the tenant domain. Not sensitive.
- **Fallback** if `azapi` creation fails (preview API): diagnose first and establish that creation did not succeed. The owner decides on fallback and creates the tenant in the Entra admin center with the same name, location and resource group. The agent verifies the tenant and prepares a fresh plan with an `import` block. Require explicit owner approval of that import before the agent applies and verifies it. AGENTS.md documents both paths.
- The owner who creates the tenant becomes its first administrator. No other administrator is added.

### D4. Sign-up/sign-in user flow (checked owner step)

- The `azuread` provider has no user-flow resource (assumed), and `msgraph` is not approved. So the flow is an owner step in the Entra admin center, documented in AGENTS.md:
  - Email one-time passcode enabled as a local-account method.
  - One user flow "Denz sign-up and sign-in" with **Email one-time passcode** only, no password, no social providers, and no extra attributes collected (assumed: email only, since the display name lives in the app).
  - "Denz Android (dev)" linked to that flow.
- `infra/identity/scripts/check-user-flow.ps1` (PowerShell 5.1 and pwsh) runs with the owner's `az` session in the external tenant. It reads the flow through Graph (`GET identity/authenticationEventsFlows`, plus the linked applications and identity providers) and fails unless:
  - exactly one Denz flow exists,
  - its only identity provider is email OTP,
  - sign-up is allowed, and
  - the Android app is linked.
  It is read-only. The owner runs it after setup and pastes the result into the PR. It is the "checked" part of the spec requirement.
- This is the one tenant setting not under Terraform. It is recorded as an exception to "Terraform-only" (assumed acceptable, because it is Entra configuration, not an Azure resource). If the owner approves `msgraph`, a follow-up `/opsx-update` moves it into `infra/identity` without changing specs.

### D5. Identity root `infra/identity/` (separate owner-approved local plan, `azuread`)

Layout follows azure-foundation D1:
- files: `versions.tf`, `providers.tf`, `backend.tf`, `variables.tf`, `main.tf`, `outputs.tf`, `env/dev.tfvars`, `env/dev.backend.hcl`, `tests/identity.tftest.hcl`, `scripts/check-user-flow.ps1` and `.terraform.lock.hcl`.
- state: `stdenzsharedswc`, container `tfstate-bootstrap` (owner only), key `identity-dev.tfstate`, `use_azuread_auth = true`.
- provider: `azuread` with `tenant_id = var.external_tenant_id`, authenticated with the owner's own Azure CLI session in the external tenant (`az login --tenant <id> --allow-no-subscriptions`). This is secretless: an interactive user sign-in with the owner's MFA, and no stored credential. The backend still authenticates with the owner's workforce-tenant session.
- CI runs offline checks only for this root; no Graph application permission is granted to CI. Under `azure-foundation` D4 the local agent verifies the external tenant for identity operations and the workforce tenant, subscription and environment-specific state key for the backend. Before the first plan obtain separate approval to initialize and verify empty identity state. Preserve existing state; missing established state requires recovery. After policy checks and private owner approval the agent executes only the reviewed saved plan and verifies the re-plan. A bootstrap approval never carries over. Share a redacted summary and outcome in the PR. A CI federated identity in the external tenant is deferred (Open Questions).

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

- `var.android_signature_hashes`: list of base64 SHA-1 hashes. Validation: each entry is 28 base64 characters, the list is not empty, and there are no duplicates. The package is fixed in code, not a variable. Dev now holds the shared debug certificate hash (D6). The change that introduces release/Play signing adds the release hash (Open Questions).
- Outputs: tenant id, tenant subdomain, API client id, scope URI `api://<api client id>/Data.ReadWrite` and Android client id. None are sensitive. After apply, the owner copies them into `infra/env/dev.tfvars` (D13) and `android/app/auth/dev.properties` (D6). They are identifiers, not secrets. The MSAL smoke test (D15) fails if the Android values are wrong.

### D6. Android sign-in configuration and signing

- **Shared debug keystore**: `android/keystores/debug.keystore` is committed with the Android SDK's standard public debug credentials (store/key password `android`, alias `androiddebugkey`). `debug`, `e2e` and the interim `release` (app-shell D2) are all signed with it on every machine and in CI, so the redirect URI hash is the same everywhere. This replaces app-shell's per-machine debug keystore. It is key material in the repository, so it **needs owner approval** (see Security). Its SHA-1 goes into `infra/identity/env/dev.tfvars`.
- `android/app/auth/dev.properties` (committed, non-secret): tenant subdomain, Android client id, API scope URI, API base URL (`https://<function default hostname>/api/`) and the signature hash. A small Gradle step generates `res/raw/msal_config.json` and the `BrowserTabActivity` manifest placeholder from it, plus `BuildConfig` fields for the base URL and scope. Release also uses dev until a prod environment exists (assumed).
- MSAL config: `client_id`, `redirect_uri` (url-encoded hash), `account_mode = SINGLE`, `authorization_user_agent = DEFAULT` (Custom Tabs or the browser, never WebView), `broker_redirect_uri_registered = false` (assumed: no broker for external tenants). Authorities: one `CIAM` authority `https://<sub>.ciamlogin.com/<sub>.onmicrosoft.com/`, default. Logging: level `ERROR`, PII disabled. The logger callback drops messages in release and never forwards PII in debug.
- Manifest: `INTERNET` and `ACCESS_NETWORK_STATE` (normal permissions, no runtime prompt). MSAL's `BrowserTabActivity` is exported with an intent filter for `msauth://dk.rohden.denz/<hash>` only. `android:usesCleartextTraffic="false"` plus a network security config with `cleartextTrafficPermitted="false"` for the base config.
- The debug `applicationId` has no suffix (assumed, as in app-shell). The `e2e` build type keeps the same id, so Maestro's `appId` stays `dk.rohden.denz`.

### D7. Account state and storage

- `AccountLinkStore` adds keys to the existing `device_preferences` DataStore (local-user-settings D5 rule: per-device state, never synced):

| Key | Meaning |
|---|---|
| `account_id` | object id (`oid`) of the linked account. Absent = signed out |
| `account_tenant_id` | tenant id the link belongs to, so a link from another tenant is ignored |
| `account_username` | display email from the MSAL account (shown in Profile, never logged) |
| `previous_account_id` | account the local data was last used with, set on keep-sign-out, cleared on link and on remove |
| `pending_sign_out` | `keep` or `remove` while a sign-out is in progress, so an interrupted sign-out completes on next launch |

- `AccountRepository` (singleton, application scope) exposes `StateFlow<AccountState>`:
  - `SignedOut`, `SigningIn`, `Deciding(prompt)`, `SignedIn(username)`, `SignInAgain(username)`.
  - Messages (offline, cloud unavailable, generic error, different account) follow app-shell D4's "state over events" rule: the repository exposes a pending `AccountMessage` with an id as state, `ProfileUiState` carries it, and the ViewModel reports it handled after the snackbar is shown. There is no event channel, so a message survives rotation.
  - The initial value comes from `AccountLinkStore` only: link present = `SignedIn`. No MSAL call or network call is needed, so Profile shows the right state in its first frame. Until the store's first emission (normally long before Profile is opened), the section keeps its height and shows no status or button, so a signed-in user never sees a Sign in button flash.
  - `SigningIn` and `Deciding` live only in memory. After process death they are gone, and with no link the state is `SignedOut`, as the spec requires.
- MSAL is initialised lazily on the IO dispatcher, on first need: Profile becoming visible, Sign in tapped, or a token requested. It is never initialised at app start. On initialisation, an MSAL account with no matching link (left by a killed sign-in) is signed out of MSAL silently.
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
- `LinkReplaceLocal` and the choice "Use my cloud data": run `LocalDataWiper` (D9), then link.
- `Ask*`: show the dialog (`Deciding`). "Stay signed out", back and outside tap all sign the new account out of MSAL and leave the link and data untouched. "Use it with this account" maps to `LinkKeepLocal`.
- The "Export local data first" option is a hook: `Deciding(AskCloudOrStay)` has no export action in this change, and the conflict dialog renders only its two choices (no disabled placeholder). `full-backup` (D11 there) fills the hook later: a third action on `AskCloudOrStay` only, its progress line, and "Use my cloud data" disabled while the export runs. `Deciding` stays in memory as defined here. Nothing in this change depends on `full-backup`.

Sign-in sequence in `AccountRepository.signIn(activity)`:
1. `NetworkMonitor.isOnline()`. If false, emit the offline message and stop.
2. MSAL interactive `signIn` with the Denz scope and `Prompt.LOGIN` (assumed). This always asks for the email, even if the browser still has a session cookie for another person, which prevents account mixing on shared devices.
3. State `SigningIn`.
4. `MeApi.me()` with the fresh access token, using a 15 s call timeout and no automatic retry.
5. `LocalDataDetector.hasLocalData()` in parallel with step 4.
6. `decide(...)`, then apply the outcome. On a `MeApi` failure: state `SignedOut`, message "Couldn't reach Denz. Try again." with Try again. The MSAL account stays cached in memory for the process, so Try again uses `acquireTokenSilent` and needs no new passcode.
7. The "who am I" response's `userId` must equal the MSAL account's `oid`. A mismatch is treated as an error (defence in depth).

Re-authentication from `SignInAgain`: interactive sign-in with a login hint for the stored username. If the returned `oid` differs from `account_id`, that account is signed out of MSAL, the message "Sign out first to use a different account" is shown, and the state stays `SignInAgain`. No decision rules run for the same account.

### D9. Local data detection and wiping

- `LocalDataDetector` (in `auth.data`) runs one read transaction on the IO dispatcher. It enumerates the database's tables from `sqlite_master`, excluding Room's and SQLite's internal tables (`room_master_table`, `android_metadata`, `sqlite_sequence`, and `sqlite_%`):
  - default for every table: **any row counts as local data**, including tombstones. A table added by a later change is therefore counted safely without anyone remembering to register it.
  - overrides for automatically created rows: `user_profile` and `user_preferences` count only rows with `local_revision > 1 OR deleted_at IS NOT NULL`. Rows created by `ensureLocalUser()` have `local_revision = 1` (local-user-settings D3), so an untouched fresh install has no local data, and any edit makes `local_revision` at least 2. A change made and then undone still counts.
  - later changes that add automatic rows (for example `portable-format` default content) add their own override with a criterion that keeps untouched defaults out. This rule is documented next to local-user-settings D12's conventions (assumed placement: a KDoc on the detector plus a design note in those changes).
  - a JVM test reads the exported schema (as in local-user-settings D3's schema test) and fails if a table appears in an override without existing in the schema. A typo in an override would otherwise silently count nothing.
- `LocalDataWiper`:
  1. `DenzDatabase.clearAllTables()`, one transaction on the IO dispatcher.
  2. `ensureLocalUser()`, a new id with region defaults.
  3. Reset the DataStore key `welcome_card_handled` (fresh-install welcome rules) and keep `theme` and other device preferences.
  This order means that no state exists where old data sits next to the signed-out link. Screens render the null-user default state while the new user is created (local-user-settings D6).
- Sign-out `remove`:
  1. write `pending_sign_out = remove`
  2. wiper
  3. MSAL `signOut` (removes the account and tokens; local only, works offline)
  4. clear `account_*` and `previous_account_id`
  5. clear `pending_sign_out`
- Sign-out `keep`:
  1. write `pending_sign_out = keep`
  2. MSAL `signOut`
  3. `previous_account_id = account_id`
  4. clear `account_*`
  5. clear `pending_sign_out`
- `LocalUserInitializer` (local-user-settings D6) checks `pending_sign_out` first on each launch, completes the remaining idempotent steps, and only then calls `ensureLocalUser()`. If the wipe transaction had not committed, the old data is removed during that launch. A sub-second window in which old rows are readable is accepted (Risks).

### D10. API client (Android)

- `data.network`: one OkHttp client (connect timeout 10 s, call timeout 15 s, no cache, no logging interceptor in release, header redaction of `Authorization` in debug logging if any), and one Retrofit instance with the kotlinx.serialization converter (`ignoreUnknownKeys = true`). `sync` reuses both.
- `MeApi.me(@Header("Authorization") bearer)` returns `MeResponse(userId: String, hasCloudData: Boolean)`. The token is passed per call, not through a global interceptor. That keeps the token flow explicit for the single call. `sync` may introduce an authenticator.
- A JVM contract test reads `backend/openapi/denz-api.json` and asserts that the path, method, security requirement and response properties match `MeApi`/`MeResponse` (assumed: replaced by the generated client in `sync`).
- `NetworkMonitor.isOnline()` uses `ConnectivityManager.activeNetwork` with `NET_CAPABILITY_INTERNET`, read on demand (no callback registration needed now).

### D11. Backend token validation (Microsoft.Identity.Web, default deny)

- `Program.cs`:
  - `ConfigureFunctionsWebApplication`.
  - `services.AddAuthentication(JwtBearer).AddMicrosoftIdentityWebApi(configuration.GetSection("AzureAd"))` with:
    - `Instance = https://<sub>.ciamlogin.com/`, `TenantId`, `ClientId` = API client id, `Audience` = API client id (v2 tokens).
    - `TokenValidationParameters.ValidIssuers` pinned to `https://<tenant-id>.ciamlogin.com/<tenant-id>/v2.0` (assumed format, confirmed against a real token during the owner checkpoint).
    - `ValidateLifetime` with Microsoft.Identity.Web's default clock skew.
- `Auth/AuthenticationMiddleware` (`IFunctionsWorkerMiddleware`) runs for every HTTP function:
  - Functions annotated `[AllowAnonymous]` (only `HealthFunction`, which gains the attribute) pass through.
  - The OpenAPI extension's own document and UI functions (azure-foundation D9) are not Denz endpoints. They pass through by an explicit name allowlist, so `update-openapi.ps1` and `backend-contract` keep fetching the document locally. In Azure they stay hidden (azure-foundation D7/D9), so the deployed API's only anonymous endpoint is health.
  - All others call `HttpContext.AuthenticateAsync(JwtBearerDefaults.AuthenticationScheme)`.
    - A failure or missing token gives 401 with `WWW-Authenticate: Bearer` and an empty body.
    - A token without `Data.ReadWrite` in `scp` gives 403 with an empty body.
  - On success it puts a `DenzUser(ObjectId, TenantId)` into the function context. `ObjectId` comes from the `oid` claim, and the `tid` claim must equal the configured tenant.
  - Exceptions are never serialised.
- `Me/MeFunction`: `GET me`. It reads `DenzUser` only, ignores query, headers and body, and calls `ICloudDataProbe.HasCloudDataAsync(objectId)`. It returns 200 `{"userId":"<oid>","hasCloudData":false}` with `Cache-Control: no-store`.
- `ICloudDataProbe` with `NoCloudDataProbe` (always `false`). This seam exists because `sync` replaces it with a top-1 query on the user's partition, and the tests fake it. No table is created here.
- Logging: the middleware logs only the outcome category (`missing`, `invalid`, `forbidden`) at debug level, never tokens, claims or emails. Microsoft.Identity.Web's PII logging stays off.
- OpenAPI (azure-foundation D9): `GET /api/me` is documented with an `http` `bearer` (JWT) security scheme, 200/401/403 responses and the `MeResponse` schema. `health` keeps no security requirement. The change is additive, so oasdiff reports it as non-breaking.

### D12. "Has cloud data" until `sync`

Without cloud storage, every account reports `hasCloudData = false`, so in production only rules 1, 4 and 5 can occur until `sync` ships. Rules 2 and 3 and their dialogs are fully tested with fakes (unit, Robolectric and Maestro), so they are ready when `sync` provides real answers. `sync` owns the probe implementation and must also define how singleton records (profile, preferences) merge after `LinkReplaceLocal` creates a fresh local user (recorded for `sync`).

### D13. Environment root additions (CI-applied)

- `infra/variables.tf` gains `external_tenant_id`, `external_tenant_subdomain` and `api_client_id`, set in `env/dev.tfvars`. They are non-secret identifiers copied from the identity outputs.
- Function app settings: `AzureAd__Instance`, `AzureAd__TenantId`, `AzureAd__ClientId`, `AzureAd__Audience` and `AzureAd__Scopes = Data.ReadWrite`. There is no `ClientSecret`, no `ClientCertificates` and no `ClientCredentials`.
- `infra/tests/dev.tftest.hcl` asserts the values and adds a negative assertion that no app setting name matches `Secret|Certificate|Password|Key|ConnectionString`.
- Policy scan (azure-foundation D11) extended for all roots: fail on `azuread_application_password`, `azuread_service_principal_password`, `azuread_application_certificate`, `azuread_service_principal_certificate`, any `password` block inside `azuread_application`, and any redirect URI that does not start with `msauth://dk.rohden.denz/`.

### D14. Profile UI

- `auth.ui.AccountSection` replaces the Account & sync placeholder (local-user-settings D10) inside Profile's `LazyColumn`:

| State | Content |
|---|---|
| `SignedOut` | `StatusIcon` "Local only" + "Your data is stored only on this device" + filled **Sign in** button |
| `SigningIn` | `StatusIcon` "Signing in…" + inline linear progress, no buttons. Other destinations stay usable |
| `SignedIn` | `StatusIcon` "Signed in" + username (or "Signed in" alone) + outlined **Sign out** button |
| `SignInAgain` | `StatusIcon` "Sign in again" + "Your session ended. Sign in again to keep your account connected." + **Sign in again** + text **Sign out** |

- Dialogs are sign-in's own Material 3 `AlertDialog`s (app-shell defines no dialog pattern; `full-backup` builds on this conflict `AlertDialog`) that survive rotation (state held in `ProfileUiState`) and use string resources. Texts are assumed wordings:
  - **Conflict**: title "This account already has cloud data". Actions "Use my cloud data (local data will be lost)" and "Stay signed out", stacked vertically so long labels wrap at 200%, with no default focus. The stacked action list is where `full-backup` later adds "Export local data first" (D8 hook). It is empty of that option now.
  - **Other account's data**: title "Use this data with the new account?", body "The data on this device was last used with another account." Actions "Use it with this account" and "Stay signed out".
  - **Sign out**: title "Sign out". Two radio options "Keep data on this device" (selected) and "Remove data from this device", plus a warning line shown when Remove is selected: "Data that isn't in the cloud is deleted for good." Buttons Cancel and Sign out.
- These are choice dialogs, not confirmations, so they do not conflict with the "undo instead of are-you-sure" principle. They are consistent with the brief's non-blocking rule: the conflict and other-account prompts appear only after an explicit Sign in (and the sign-out dialog only after tapping Sign out), never on launch or during normal use, and the rest of the app stays usable.
- Messages (offline, cloud unavailable, generic, different account) use the app-shell snackbar host, with Try again where the spec asks for it.
- Activity access: the Sign in click handler passes the current activity from `LocalActivity` straight to `AccountRepository.signIn(activity)`. No activity reference is stored beyond MSAL's call.

### D15. Testing approach

| Area (spec requirement) | Test type | Runs in |
|---|---|---|
| `FirstSignInRules` (all rows plus edge combinations), wipe/keep step sequencing, username fallback | Pure JUnit (property-style table tests over all input combinations) | `quickCheck` |
| `LocalDataDetector` (fresh install, name set, unit changed and back, tombstone, theme only, unknown new table counts, override-table existence check) | Robolectric + in-memory Room, schema JSON test | `quickCheck` |
| `LocalDataWiper` and interrupted sign-out recovery (`pending_sign_out` keep/remove at each step) | Robolectric, file-backed Room + temp DataStore, simulated restart | `quickCheck` |
| `AccountRepository` state machine (offline, cancel, timeout, Try again without new passcode, process death, different-account re-auth, `MsalUiRequiredException` → `SignInAgain`, network error stays signed in) | JUnit + coroutines-test + Turbine with fake `AuthClient`, `MeApi`, `NetworkMonitor`, `AccountLinkStore` | `quickCheck` |
| `MeApi` client (200, 401, malformed JSON, timeout, no cleartext) and OpenAPI contract match | JVM + MockWebServer, JSON read of committed OpenAPI | `quickCheck` |
| Profile account section and all dialogs (all states, rotation, TalkBack, 200%, tablet, light/dark) | Compose on Robolectric + Roborazzi matrix with ATF | `quickCheck` |
| Hilt replacement of `AuthClient`/`MeApi` | `@HiltAndroidTest` with `@TestInstallIn` | `quickCheck` |
| No fake in non-e2e builds, no `Log` of tokens in `auth`, MSAL logging config | Konsist rules + a Gradle check that the debug and release classes contain none of the classes compiled from `src/e2e` | `quickCheck` |
| **MSAL smoke**: the real config builds a `SingleAccountPublicClientApplication` (MSAL rejects a redirect URI that does not match the installed signature), no current account, the authority's OpenID metadata is reachable, and the redirect hash equals the running app's signing certificate | Instrumented on the emulator (debug build, shared keystore) | `connectedCheck`, CI `android-device` |
| Journeys: offline Sign in message, fake sign-in without cloud data (local user kept), fake with cloud data + local data → conflict prompt → Stay signed out, Use cloud data, sign-out keep and remove, other-account prompt | Maestro flows on the `e2e` build. Fake scenario passed by `launchApp` arguments, read only by e2e code | CI `android-device` (smoke set), nightly full |
| Backend auth: valid, missing, malformed, expired, not-yet-valid, wrong issuer, workforce issuer, wrong audience, wrong signature, missing scope, wrong `tid`; health stays anonymous; only `health` is `[AllowAnonymous]` and the pass-through set is exactly `health` plus the OpenAPI extension allowlist (reflection test over all functions); `me` ignores request-supplied ids; no-store; no detail in error bodies | xUnit with an in-test RSA key and a static OpenID configuration replacing metadata download | `backend-test` |
| Host smoke: `GET /api/me` without token → 401 empty body | real host + Azurite | `backend-contract` |
| Identity root (redirect URIs from hashes, hash validation, scope, token version, pre-authorisation, grants, no credentials) | `terraform test` with `mock_provider "azuread"` | `infra-static` |
| Bootstrap tenant resource values, env root `AzureAd__*` settings, forbidden azuread credential resources | `terraform test` + policy scan | `infra-static` |
| Deployed `/api/me` rejects anonymous calls, median latency | `smoke-health.ps1` extended (10 unauthenticated calls) | `deploy-dev` |
| Real email-OTP sign-in end to end | Owner manual check on the S26 Ultra, recorded in the PR | manual |

`e2e` build type: `initWith(debug)`, signed with the shared keystore. The real `AuthModule` (in `di`, binding MSAL and Retrofit) lives in a source directory compiled only into `debug` and `release`. `src/e2e/` provides `FakeAuthModule` (in `di`) with `FakeAuthClient` and `FakeMeApi` (in `auth.data`), scenario from launch arguments. CI's `android-device` job installs the `e2e` APK for Maestro (all existing flows still pass with it) and runs `connectedCheck` on `debug`. No new required check is added.

## Performance

- **Main-thread impact**:
  - App start: none added. The account state is read from DataStore in the background as part of the existing device-preferences flow. MSAL is not initialised at start. `pending_sign_out` recovery runs inside the existing background initializer.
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
  - The existing startup macrobenchmark runs signed in (fake link), nightly, against the 10% regression alert, and the baseline profile journey includes Profile's signed-in state.
  - StrictMode (app-shell D21) runs during the Maestro journeys including sign-in and sign-out.
  - Konsist bans blocking calls in `auth.ui`.
  - The `deploy-dev` smoke records the warm `/api/me` (401 path) median.
  - The backend unit tests assert that validation makes no storage call before authentication.

## Security

- **Secretless**: confirmed for runtime and CI.
  - The Android app is a public client (MSAL, PKCE handled by MSAL) with no client secret.
  - The API validates tokens and calls no downstream API, so it needs no credential.
  - No password or certificate exists on any app registration, and the policy scan enforces this.
  - Identity Terraform runs with the owner's interactive sign-in.
  - CI gains no new credential or secret.
- **Exception requested, needs owner approval before apply**: the committed shared debug keystore (D6). It is a signing key, but it uses the Android SDK's public standard credentials and signs only debug, e2e and interim builds. It lets the same redirect URI work on every machine and in CI without a GitHub secret.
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
| Redirect hijack / authorization-code interception | Redirect URI bound to package + signing certificate hash. MSAL verifies the installed signature against the configured redirect and uses PKCE. The `BrowserTabActivity` filter matches only the Denz host and path. System browser, not WebView, so the app never sees the passcode. The policy scan rejects any other redirect URI |
| Account mixing on shared devices | `Prompt.LOGIN` on every interactive sign-in. The other-account prompt (rule 4) before local data is used with a new account. Same-account return (rule 1) without a prompt. Re-auth with a different account refused. The `userId` must equal the MSAL `oid`. Server partitions only by the validated `oid` and `tid`, never by a client-supplied id |
| Accidental or malicious wiping | Wipe only after an explicit choice: Keep is preselected and Remove shows a warning. "Use my cloud data" spells out the loss and is never preselected. Dismissal is always the safe option. Rules 3 and 2 only wipe when the server says cloud data exists, and until `sync` it never does. The detector counts unknown tables as data (fail safe). Interrupted wipes complete instead of leaving half-states |
| Forged or other-tenant tokens | Microsoft.Identity.Web validates signature (tenant keys), pinned issuer, audience, lifetime, `tid` and scope. Default-deny middleware with a reflection test that only `health` is anonymous |
| API abuse and cost | Anonymous calls end at the middleware with 401, with no storage access. Worst-case scale is capped by azure-foundation's `maximum_instance_count` |
| Phishing look-alike sign-in page | Sign-in happens in the system browser on `*.ciamlogin.com`, with its address visible. Custom branding is out of scope |
| Test fake shipped | Fake code only in `src/e2e`. A Gradle check on debug and release classes and Konsist rules |
| Owner workstation compromise or approval used for the wrong tenant or root | Interactive MFA sign-in, no stored credential; `azure-foundation` D4 checks and isolated tests for separate approvals, changed plan, wrong tenant or backend and reused authority |

- **Data at rest**: no new user data in the cloud. On the device, the account keys live in `device_preferences` (app-private). The email address is personal data and is never logged or shown outside Profile.
- **Data in transit**: TLS 1.2+ to `ciamlogin.com` and the Function app.
- **Authn/authz**: authentication by Entra External ID with email OTP only (user flow check, D4). Authorization by the `Data.ReadWrite` scope plus per-user partitioning by `oid` (enforced by `sync` for data).
- **Untrusted inputs**: the redirect intent (validated by MSAL), the "who am I" response (strict schema, `oid` cross-check) and the API request (no inputs used besides the token).
- **Step 0**: the security tooling PR's threat review should include this table. Nothing here conflicts with it.

## Cost

No new running cost. The only new Azure resource, the external tenant (`ciamdenzdeveu`, `ciamDirectories`, SKU `Standard`/`A0`), is free for the first 50,000 monthly active users. This is already part of the owner-approved dev estimate ("Entra External ID, free below 50,000 MAU"), recorded as **APPROVED** in the decisions brief section 0 on 2026-12-15. No extra approval is needed.

| Item | SKU / tier | Usage assumptions (dev) | Est. monthly cost (dev) | Pricing source |
|---|---|---|---|---|
| External tenant `ciamdenzdeveu` | External ID, Standard (core MAU) | 1–5 monthly active users | $0.00 (free below 50,000 MAU) | https://learn.microsoft.com/entra/external-id/external-identities-pricing |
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

- [The `ciamDirectories` API is preview-only and may fail or change] → Fallback: manual creation in the admin center plus a Terraform `import` (D3). `prevent_destroy` guards against accidental deletion. The tenant id flows from an output into tfvars, so no other root depends on the azapi resource's shape.
- [The `azuread` provider misbehaves against an external tenant (unverified)] → Verified on the owner's first plan and apply. Fallback: the owner creates the two registrations by hand and imports them (still code-defined). Recorded in the PR.
- [Token issuer format differs from the pinned value] → Owner checkpoint: a real sign-in must reach `SignedIn`, which proves `/api/me` accepted the token. If it fails, read `iss` from a real token in a local debug session (never logged in CI) and update the setting through `/opsx-update`.
- [The user flow is not in Terraform, so it can drift] → The read-only check script, run by the owner on setup and on every identity change, with its result pasted into the PR. Moving it into code needs `msgraph` approval (Open Questions).
- [The owner forgets to copy identity outputs into tfvars and Android properties] → The MSAL smoke test fails on a wrong client id or redirect. A wrong API client id fails the owner's real sign-in checkpoint. Values are documented next to the outputs.
- [MSAL behaviour with `Prompt.LOGIN` or CIAM authority on Samsung browsers] → Owner checkpoint on the S26 Ultra with Samsung Internet and Chrome as default browser. MSAL falls back across Custom Tabs browsers.
- [Sub-second window after an interrupted remove-sign-out in which old rows are readable before the initializer wipes them] → Very rare (a process kill between two writes). The wipe still completes before the user can act meaningfully. Accepted, and documented in the spec as "completes during the next launch".
- [`clearAllTables` also clears a future non-synced table that should survive] → None exist. A later change that adds one must exclude it from the wiper explicitly. Noted next to the detector's override rule.
- [Until `sync`, `hasCloudData` is always false, so a user who signs in on two devices links both local users to one account] → Intended per the brief ("local data will upload when sync exists"). `sync` defines the merge of two local users' singleton records (D12).
- [Committed debug keystore is misused] → Limited to dev, see Security. Prod never lists its hash.
- [The interim release build is signed with the debug key and points at dev] → Unchanged from app-shell until `play-readiness`/`workout-logging` introduce real signing and its hash.
- Trade-off: identity plans remain private on the owner workstation. PRs receive only redacted action summaries and outcomes, as for bootstrap.
- Trade-off: no automated real-account sign-in in CI. A test user with a password would be a stored secret. Real sign-in is covered by the owner checkpoint and by the MSAL smoke for configuration.

## Migration Plan

Rollout, all from the implementing branch:
1. **Code first, no Azure dependency**: rules, detector, wiper, repository, UI with fakes, backend auth with test keys, identity and bootstrap Terraform with mock tests. `android-quick`, `backend-test`, `backend-contract` and `infra-static` stay green.
2. **Tenant**: the agent applies the explicitly approved saved bootstrap plan (D3). Manual fallback and import decisions remain with the owner; the agent runs any expressly approved Terraform import. Verify the resulting tenant id.
3. **Identity**: the owner signs in to the external tenant. The agent verifies or separately initializes the identity state under D5, plans `infra/identity` with `env/dev.tfvars` (including the shared debug hash), obtains private owner review and approval, applies and verifies the result. The owner sets up the user flow (D4) and runs `check-user-flow.ps1`. Publish only redacted summaries and the safe check result.
4. **Values**: commit the verified public identity outputs into `infra/env/dev.tfvars` and `android/app/auth/dev.properties`. Verify the expected `AzureAd__*` setting names privately and publish only a redacted compute summary. The MSAL smoke in `android-device` turns green against the real tenant.
5. **Before merge**: require owner approval of the shared debug keystore and the owner's real email-and-passcode check of the tenant sign-in flow on the S26 Ultra. The full app checkpoint needs the deployed API in step 6.
6. **Merge**: after owner approval in the GitHub UI, `deploy-dev` applies the settings, deploys the backend and smoke-checks `/api/me` (401 anonymous). Then the owner checkpoint: real email-OTP sign-in on the S26 Ultra, sign-out keep and remove, airplane-mode behaviour.

Rollback:
- Revert the PR. The app goes back to the disabled Sign in placeholder. Stored account keys in DataStore are ignored by the old code, and MSAL's cache is removed with the app's data or left unused.
- The backend loses `/api/me`. No data exists.
- The owner may destroy `infra/identity` (app registrations). The tenant stays because of `prevent_destroy`, and deleting it is a deliberate manual action.

## Open Questions

- Tenant name `ciamdenzdeveu` (visible in the sign-in address bar) and display name "Denz (dev)" are assumed. The owner may choose others before the first bootstrap apply. Only tfvars and the resource name change.
- Owner approval of the committed shared debug keystore (Security). It is needed before the values slice merges.
- Owner approval of the `msgraph` Terraform provider, to move the user flow into code (D4). Specs and tasks stay the same apart from replacing the check script.
- A federated CI identity in the external tenant (app registration with GitHub OIDC) once Graph application permissions there are verified. Until then identity changes require owner-approved local plans.
- The release signing certificate hash is added by the change that introduces release signing (`workout-logging` for the Play internal track, or `play-readiness`).
- Scope name `Data.ReadWrite` and all dialog and status wordings are assumed. They can change without changing the approach.
- For `sync`: implement `ICloudDataProbe`, and define how singleton records merge after `LinkReplaceLocal` or when two devices link two local users to one account.
- A nightly real-account sign-in test would need a test user with a stored password (a secret). It is deferred until the owner decides.

# Denz - Tech Stack & Architecture Foundation

Status: accepted baseline (2026-12-14). Changes to anything here require an OpenSpec change.

## Data flow

```
Android app -> Room                       read/write locally, always (offline first)
Android app -> Entra External ID (MSAL)   sign in, acquire API access token
Android app -> Azure Functions -> Tables  upload/download the signed-in user's records
```

## Android client

| Concern | Choice | Why |
|---|---|---|
| Language/UI | Kotlin, Jetpack Compose, Material 3 (incl. M3 Expressive components where stable) | Google's primary Android stack; best LLM training coverage; declarative UI is easy to test on JVM |
| SDK levels | compileSdk/targetSdk 37, minSdk 31 | Reference S25 Ultra (Android 17); S24+ and Tab S9 receive Android 16+; minSdk 31 keeps the test matrix small |
| Form factors | Phone + tablet via window size classes / adaptive layouts | Galaxy Tab S9 is a target device |
| Local storage | Room (single source of truth), DataStore for preferences | Offline first; reactive Flows into UI |
| Background sync | WorkManager (unique, constrained, backoff) | Survives process death; never blocks UI |
| DI | Hilt | First-party, compile-time checked, test replacement support |
| Async | Kotlin coroutines + Flow; Dispatchers injected | Main thread never does I/O |
| Networking | Retrofit+OkHttp with kotlinx.serialization; the client is generated from the backend's OpenAPI file at build time | Contract-first with backend |
| Auth | MSAL Android (public client, system browser, no broker) -> Entra External ID | No client secret on device |
| Build | Gradle Kotlin DSL, version catalog (`gradle/libs.versions.toml`), JDK 21 toolchain | Single place for versions |
| Build types | `debug`, `release`, and `e2e`: the debug build with a fake sign-in and a clock that a journey can move (`src/e2e`) for Maestro journeys. The benchmark and profile builds (`benchmarkRelease`, `nonMinifiedRelease`) use the same fakes. MSAL code and the real clock (`src/msal`) are in every other build type | Journeys and benchmarks need no live tenant; `verifyNoFakeSignIn` keeps the fake out of debug and release |
| Signing | Committed `android/keystores/debug.keystore` (public Android debug credentials) signs `debug`, `e2e` and the interim `release`, which use the dev values in `app/auth/dev.properties` | The sign-in redirect is bound to the signing certificate; approved exception |
| Performance | Baseline Profiles, R8 full mode, Compose compiler stability reports, StrictMode in debug. Guards run on PRs; targets are measured at the release performance gate | UI must stay fast/seamless |

Lean architecture rules:
- Start with a single `:app` module plus feature packages; add modules only when a measured build-time or boundary need exists.
- Layers inside a feature: `ui` (Compose + ViewModel) -> `data` (repository, Room, remote). A `domain` layer only when logic is shared by 2+ features.
- UI state: one immutable `UiState` per screen exposed as `StateFlow`; unidirectional data flow.
- Boundaries enforced by Konsist tests (see testing.md).

## Backend

| Concern | Choice | Why |
|---|---|---|
| Compute | Azure Functions, C# .NET 10 (LTS) isolated worker, Flex Consumption plan | First-class runtime; in-process model is retired; Linux Consumption retiring |
| Storage | Azure Table Storage (`Azure.Data.Tables`) | Cheap, simple per-user partitioning (PartitionKey = user object id) |
| Auth to storage | System/user-assigned managed identity + RBAC (`Storage Table Data Contributor`); shared-key access disabled | Secretless |
| API auth | Entra External ID JWT validation (Microsoft.Identity.Web in a default-deny worker middleware; only `health` is anonymous) | Secretless; token from MSAL |
| API contract | OpenAPI generated from the Functions app, committed, diffed in CI | Contract tests between app and API |

## Identity

- Workforce tenant: `rohdenfamily.onmicrosoft.com` (`0b79d738-0b74-4be7-b81d-6f8667f3bce5`) hosts the Azure subscription.
- End-user sign-in (decided 2026-12-14): a separate **Entra External ID external tenant** linked to the subscription. App users never exist in the workforce tenant.
  - The bootstrap root creates the external tenant (`ciamdenzdeveu`, data location `Europe`) with `azapi`, in `rg-denz-shared-swc` where CI has no rights. A manual creation and import is the documented fallback.
  - Inside it, the identity root `infra/identity` (`azuread` provider, run locally with the owner's own sign-in, never by CI) manages two app registrations, neither with a secret:
    - **Denz Android**: public client, MSAL redirect URI bound to package name + signing certificate hash.
    - **Denz API**: exposes scopes; the Function validates issuer, audience and scope.
  - Sign-in method: **email + one-time passcode**, fully secretless. The user flow is not in Terraform: the owner (or the agent at the owner's request) creates it and `infra/identity/scripts/check-user-flow.ps1` checks it.
  - Social identity providers (Google/Apple/Facebook) are out of scope. They require a provider client secret or key stored in the tenant, so adding one needs a separate, explicitly approved change.
  - Data is partitioned by the user's object id from the external tenant token.
- CI/CD -> Azure: GitHub Actions OIDC federated credential on a user-assigned managed identity. No client secrets.

## Infrastructure (Terraform)

- Terraform >= 1.14, providers `azurerm`, `azuread`, `azapi` pinned in `infra/`.
- Remote state: Azure Storage backend with `use_azuread_auth = true` (no access keys). State storage is bootstrapped once by a minimal Terraform root.
- Roots: `infra/bootstrap` (owner-applied), `infra` (CI-deployed) and `infra/identity` (owner-applied, state `identity-dev.tfstate` in the owner-only `tfstate-bootstrap` container).
- The owner applies dev `infra/bootstrap` and `infra` from any Windows or Linux machine with `infra/apply-dev.ps1`; CI also deploys `infra` from `main`. Production infrastructure changes only through a pipeline.
- Environments: `dev` first; `prod` added when the app is used for real data.
- Default region: `swedencentral` (abbrev `swc`) - closest region with Flex Consumption.
- Naming: `<abbrev>-denz-<env>-<region>`, e.g. `rg-denz-dev-swc`, `func-denz-dev-swc`, `id-denz-dev-swc`; no-hyphen resources `stdenzdevswc`. The external tenant `ciamdenzdeveu` is the one exception (permanent subdomain, `Europe` instead of an Azure region). Tags: `project=denz`, `env`, `managed-by=terraform`.
- No Application Insights or Log Analytics workspaces (running cost).
- Any new resource or paid service with a running cost needs explicit approval. The change's design.md gives the SKU, an estimated monthly cost with assumptions and a pricing source, and cheaper alternatives considered.

## Repository layout (target)

```
android/            Gradle project (:app)
backend/            .NET 10 Functions app + tests
infra/              Terraform roots/modules + tests
openspec/           specs, changes, config
docs/foundation/    this baseline
.github/workflows/  CI
```

## Developer/agent tooling

- OpenCode with OpenSpec + OpenSpec Plus skills (`.agents/skills/`).
- LSP: JetBrains Kotlin LSP (local install), terraform-ls (auto), C# via `csharp-ls`/Roslyn (auto when backend exists).
- MCP: Azure MCP (read-only, scoped namespaces), Microsoft Learn MCP; Terraform, Maestro and mobile MCP enabled on demand. GitHub via `gh` CLI (no MCP, saves tokens).

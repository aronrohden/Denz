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
| SDK levels | compileSdk/targetSdk 37, minSdk 31 | Reference S26 Ultra (Android 17); S24+ and Tab S9 receive Android 16+; minSdk 31 keeps the test matrix small |
| Form factors | Phone + tablet via window size classes / adaptive layouts | Galaxy Tab S9 is a target device |
| Local storage | Room (single source of truth), DataStore for preferences | Offline first; reactive Flows into UI |
| Background sync | WorkManager (unique, constrained, backoff) | Survives process death; never blocks UI |
| DI | Hilt | First-party, compile-time checked, test replacement support |
| Async | Kotlin coroutines + Flow; Dispatchers injected | Main thread never does I/O |
| Networking | Ktor client or Retrofit+OkHttp, client generated from OpenAPI | Contract-first with backend (pick in the sync change) |
| Auth | MSAL Android (public client, broker-aware) -> Entra External ID | No client secret on device |
| Build | Gradle Kotlin DSL, version catalog (`gradle/libs.versions.toml`), JDK 21 toolchain | Single place for versions |
| Performance | Baseline Profiles, R8 full mode, Compose compiler stability reports, StrictMode in debug | UI must stay fast/seamless |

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
| API auth | Entra External ID JWT validation (built-in App Service auth or middleware) | Secretless; token from MSAL |
| API contract | OpenAPI generated from the Functions app, committed, diffed in CI | Contract tests between app and API |

## Identity

- Workforce tenant: `rohdenfamily.onmicrosoft.com` (`0b79d738-0b74-4be7-b81d-6f8667f3bce5`) hosts the Azure subscription.
- End-user sign-in (decided 2026-12-14): a separate **Entra External ID external tenant** linked to the subscription. App users never exist in the workforce tenant.
  - Creating the external tenant is a one-time bootstrap step, handled in the auth change. Use Terraform `azapi` if verified to work, otherwise a documented manual step.
  - Inside it, Terraform (`azuread` provider, secretless identity in the external tenant) manages two app registrations, neither with a secret:
    - **Denz Android**: public client, MSAL redirect URI bound to package name + signing certificate hash.
    - **Denz API**: exposes scopes; the Function validates issuer, audience and scope.
  - Sign-in method: **email + one-time passcode**, fully secretless.
  - Social identity providers (Google/Apple/Facebook) are out of scope. They require a provider client secret or key stored in the tenant, so adding one needs a separate, explicitly approved change.
  - Data is partitioned by the user's object id from the external tenant token.
- CI/CD -> Azure: GitHub Actions OIDC federated credential on a user-assigned managed identity. No client secrets.

## Infrastructure (Terraform)

- Terraform >= 1.14, providers `azurerm`, `azuread`, `azapi` pinned in `infra/`.
- Remote state: Azure Storage backend with `use_azuread_auth = true` (no access keys). State storage is bootstrapped once by a minimal Terraform root.
- Environments: `dev` first; `prod` added when the app is used for real data.
- Default region: `swedencentral` (abbrev `swc`) - closest region with Flex Consumption.
- Naming: `<abbrev>-denz-<env>-<region>`, e.g. `rg-denz-dev-swc`, `func-denz-dev-swc`, `id-denz-dev-swc`; no-hyphen resources `stdenzdevswc`. Tags: `project=denz`, `env`, `managed-by=terraform`.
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

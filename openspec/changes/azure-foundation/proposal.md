# Proposal

## Why

Denz has no cloud side yet. Sign-in, sync, account deletion and every later synced feature need a running backend, a place to keep each signed-in user's data, and a safe, repeatable way to change both. If that ground is laid feature by feature, it ends up with hand-made Azure resources, stored keys and untested deployments, which breaks the project's secretless, Terraform-only and tests-first rules. This change builds the smallest cloud foundation once, for the dev environment only, so `sign-in` and `sync` can start from a known-good, cheap and fully automated base.

## What Changes

- A one-time **remote state foundation** for infrastructure code: state is stored in Azure and reachable only with Microsoft Entra identities. No access keys exist anywhere. The owner sets it up once with his own credentials, and everything after that runs from CI.
- A **dev environment** in Sweden Central containing:
  - one storage account that holds the future user data (tables) and the backend's deployment package. It rejects shared-key and anonymous access and accepts only encrypted traffic (TLS 1.2 or newer).
  - a serverless backend that scales to zero when idle and runs as its own managed identity. That identity can reach only the data it needs.
- Every Azure resource follows the project naming pattern and carries the project, environment and managed-by tags. Every resource is created and changed only through infrastructure code.
- **CI/CD for infrastructure without secrets**: CI signs in to Azure with federated workload identity, never with a stored secret.
  - Every pull request shows the infrastructure plan.
  - Changes are applied only from `main`, and only after the owner approves the dev environment deployment.
  - Pull-request runs can read but never change Azure.
- A **minimal backend skeleton**:
  - a public health endpoint, served only over HTTPS, that reports whether the backend is up and can reach its storage through its managed identity.
  - automated unit tests and local storage-emulator tests.
  - a committed API description that CI keeps in sync with the code, lints, and checks for breaking changes against `main`.
  - automatic deployment of the backend to dev from `main` after the infrastructure is applied, followed by a health smoke check.
- **Automated infrastructure checks on every pull request**: formatting, validation, lint rules, a security misconfiguration scan, and offline infrastructure tests. The tests assert naming, tags, the secretless storage posture, HTTPS/TLS settings, identity permissions, and that no paid monitoring resource exists.
- The new CI jobs become **required status checks** on `main`. `AGENTS.md` records the newly installed toolchains (.NET 10 SDK, the Functions tooling and the storage emulator) and the local verification commands. `docs/foundation/testing.md` lists the new required checks.
- The design records the **approved dev cost estimate** (under $1/month) and the owner's approval.

### Non-goals

- No **prod** environment. Prod comes later, "when the app is used for real data", with the same shape and its own cost estimate.
- No **user sign-in or API authorization**: no Entra External ID tenant, no app registrations and no token validation. These belong to `sign-in`. The only endpoint in this change is the public health endpoint.
- No **user data, tables or API for sync**. The table layout, sync endpoints and the generated Android API client belong to `sync`.
- No change to the **Android app**. It does not call the backend in this change.
- No **Application Insights, Log Analytics** or any other paid monitoring or logging resource.
- No **private networking**, custom domains, API gateway or always-ready (pre-warmed) instances. Each would add cost or complexity with no present need.
- No **account-deletion or privacy web pages**. `account-deletion` adds them to the same backend.
- **Security methodology tooling** (threat review process, extra CI scanning beyond the infrastructure scan named in testing.md). This is the separate "step 0" tooling PR.

## Capabilities

### New Capabilities
- `cloud-infrastructure`: the Azure foundation and how it is changed. This covers secretless remote state, the dev environment's resources with naming, tags and region, the storage security posture, the backend runtime and its managed identity permissions, and the public HTTPS health endpoint. It also covers the absence of paid monitoring resources, pull-request plans and approved applies from `main` through federated identity, backend deployment with a smoke check, and the infrastructure, backend and API-contract checks that gate merges.

### Modified Capabilities
- None. `app-shell` and `local-user-settings` own Android capabilities only, and no capability is modified.

## Impact

- **Code**: creates `infra/` (an environment root used for dev, plus a small one-time state bootstrap root, with tests) and `backend/` (.NET 10 isolated Functions app, tests and the committed API description). No Android code changes.
- **CI / repo**: adds infrastructure and backend workflows under `.github/workflows/`. They follow the CI conventions set by `app-shell` (read-only default permissions, pinned actions, no path filters on required workflows). Their PR jobs become required checks on `main`. Adds a GitHub `dev` environment that requires the owner's approval and allows deployments from `main` only. Updates `AGENTS.md` (toolchains, commands) and `docs/foundation/testing.md` (required checks now).
- **Azure**: new resources in subscription `6a803e98-cebf-4e80-abac-1dc32db85b80` (tenant rohdenfamily): a shared state resource group and state storage, the CI identities with federated credentials, and the dev resource group with storage, the serverless backend plan and app, and the backend's managed identity. All of it is in Sweden Central and managed by Terraform.
- **Dependencies on other changes**: depends on `app-shell` for CI conventions and the required-checks process only. `sign-in`, `sync` and `account-deletion` build on this change.
- **New dependencies**: the binding stack's backend and test tools (testing.md and tech-stack.md). One API-description generator library is flagged in design.md as needing owner approval.
- **Owner actions**: the owner runs the one-time state bootstrap with his own Azure credentials and confirms the GitHub `dev` environment and its approval rule. The owner then approves the first dev deployment. No hands-on app checkpoint is needed for this change.
- **Offline behaviour**: no impact. The Android app does not use the backend yet and keeps working fully offline and signed out.
- **Sync**: no direct impact. This change only provides the place where `sync` will store data. No data is synced.
- **Performance**: no impact on the app. The backend scales to zero, so the first call after idle has a cold start of a few seconds. The app will only call it in the background (from `sync` onwards) and never waits on it. The design states the cold-start expectation and how it is measured.
- **Security**: adds the project's first cloud attack surface: one public HTTPS health endpoint and public storage endpoints that accept Entra identities only. Everything is secretless: managed identity for the backend, federated identity for CI, and no keys, connection strings or client secrets. Pull-request runs get read-only cloud access, and changes need owner approval. The design's Security section covers assets, trust boundaries and least privilege.
- **Cost**: new running cost in dev, under $1/month, **approved by the owner**. The estimate, assumptions, pricing sources and the approval are recorded in design.md.

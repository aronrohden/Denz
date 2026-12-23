# Proposal

## Why

Sign-in, sync and account deletion need a running backend, storage and a repeatable way to change both. Establishing this in dev first lets those features share a low-cost, tested foundation without stored credentials or manual changes in Azure.

## What Changes

- **Owner-controlled infrastructure**: a local agent runs Terraform from planning through verification for storage, identities, grants, resource groups and state. The owner reviews each plan or proposed state operation privately and explicitly approves each change separately. The agent handles state setup, restores and removal of local copies, including prompts, and preserves verified copies until their removal is approved. These are plain, separately reviewed and approved operations without their own tooling. The unused tooling for reconciling, migrating, initializing, recovering and cleaning up state is removed. The guarded apply of a reviewed saved plan stays. State access uses Microsoft Entra identities exclusively. Protected CI maintains dev compute within those boundaries.
- A **dev environment** in Sweden Central containing:
  - one storage account that holds the future user data (tables) and the backend's deployment package. It rejects shared-key and anonymous access and accepts only encrypted traffic (TLS 1.2 or newer).
  - a serverless backend that scales to zero when idle and runs as its own managed identity. That identity can reach only the data it needs.
- Top-level resources follow the project naming pattern and every taggable resource carries the project, environment and managed-by tags. Every resource is created and changed only through infrastructure code.
- **CI/CD for infrastructure without secrets**: CI signs in to Azure with federated workload identity, never with a stored secret.
  - Eligible repository pull requests show a redacted, read-only dev plan. Fork and Dependabot PRs run offline checks with a visible live-plan skip.
  - CI applies changes only from `main`, after the owner approves the dev environment deployment. It cannot change access grants or retrieve credentials.
  - Owner checks cover protected infrastructure, access grants and settings unavailable to the read-only plan. The bootstrap drift, protected settings and grant checks are repeatable from any clean clone under the owner's sign-in and need no private records from earlier operations.
- A **minimal backend skeleton**:
  - a public health endpoint, served only over HTTPS, that reports whether the backend is up and can reach its storage through its managed identity.
  - automated unit tests and local storage-emulator tests.
  - a committed API description that CI keeps in sync with the code, lints, and checks for breaking changes against `main`.
  - automatic deployment of the backend to dev from `main` after the infrastructure is applied, followed by a health smoke check.
- **Automated infrastructure checks on every pull request**: formatting, validation, lint rules, a security misconfiguration scan, and offline infrastructure tests. The tests assert naming, tags, the secretless storage posture, HTTPS/TLS settings, identity permissions, and that no paid monitoring resource exists.
- The new PR validation jobs become **required status checks** on `main`. `AGENTS.md` records the newly installed toolchains (.NET 10 SDK, the Functions tooling and the storage emulator) and the local verification commands. `docs/foundation/testing.md` lists the new required checks.
- The design records the **approved dev cost estimate** (under $1/month) and the owner's approval.

### Non-goals

- No **prod** environment. Prod comes later, "when the app is used for real data", with the same shape and its own cost estimate.
- No **user sign-in or API authorization**: no Entra External ID tenant, no app registrations and no token validation. These belong to `sign-in`. The only endpoint in this change is the public health endpoint.
- No **user data, tables or API for sync**. The table layout, sync endpoints and the generated Android API client belong to `sync`.
- No change to the **Android app**. It does not call the backend in this change.
- No **Application Insights, Log Analytics** or any other paid monitoring or logging resource.
- No **private networking**, custom domains, API gateway or always-ready (pre-warmed) instances. Each would add cost or complexity with no present need.
- No **account-deletion or privacy web pages**. `account-deletion` adds them to the same backend.
- No redesign of the security review process. Existing security checks extend to the new backend and infrastructure.

## Capabilities

### New Capabilities
- `cloud-infrastructure`: the Azure foundation and how it is changed. This covers secretless remote state, the dev environment's resources with naming, tags and region, the storage security posture, the backend runtime and its managed identity permissions, and the public HTTPS health endpoint. It also covers the absence of paid monitoring resources, pull-request plans and approved applies from `main` through federated identity, backend deployment with a smoke check, and the infrastructure, backend and API-contract checks that gate merges.

### Modified Capabilities
- None. `app-shell` and `local-user-settings` own Android capabilities only, and no capability is modified.

## Impact

- **Code**: creates `infra/` (owner bootstrap and dev compute roots with tests) and `backend/` (.NET 10 isolated Functions app, tests and the committed API description). No Android code changes.
- **CI / repo**: adds infrastructure and backend workflows under `.github/workflows/`. They follow the CI conventions set by `app-shell` (read-only default permissions, pinned actions, no path filters on required workflows). Their PR jobs become required checks on `main`. Adds a GitHub `dev` environment that requires the owner's approval and allows deployments from `main` only. Updates `AGENTS.md` (toolchains, commands), `docs/foundation/testing.md` (required checks now) and the owner runbook, including the state and verification procedures in all three.
- **Azure**: new resources in subscription `6a803e98-cebf-4e80-abac-1dc32db85b80` (tenant rohdenfamily): a shared state resource group and state storage, the CI identities with federated credentials, and the dev resource group with storage, the serverless backend plan and app, and the backend's managed identity. All of it is in Sweden Central and managed by Terraform.
- **Dependencies on other changes**: depends on `app-shell` for CI conventions and the required-checks process only. `sign-in`, `sync` and `account-deletion` build on this change. Before `sync` can add tables, a separate change must provide a safe way to plan changes to the established bootstrap. Until then the established bootstrap cannot be changed. Lost or damaged state is restored from a retained version or a verified backup by a separately reviewed, owner-approved one-off operation (design D4).
- **New dependencies**: the binding stack's backend and test tools and the owner-approved Functions OpenAPI extension, with an owner-approved override of one vulnerable package it pulls in (design D8).
- **Owner actions**: sign in personally, review the evidence, approve one local change at a time, control GitHub protections and approve dev deployments in the GitHub UI. Also confirm the people with inherited access by name, confirm each change to the committed check records, and approve the exact list of leftover legacy files to delete. Independently reviewed tooling lets the agent run the checks under the owner's sign-in. The owner never needs to run Terraform or answer a Terraform prompt. No standing permission follows from approval. Read access for the package check is limited to its container. No hands-on Android checkpoint is needed.
- **Offline behaviour**: no impact. The Android app does not use the backend yet and keeps working fully offline and signed out.
- **Sync**: no direct impact. This change only provides the place where `sync` will store data. No data is synced.
- **Performance**: no impact on the app, which is offline-first and syncs in the background, so backend latency never blocks the UI. The backend scales to zero, so the first call after idle can take several seconds. The design states the reachability deadlines, reports latency as a measurement only and records the accepted deviation from the earlier latency budget.
- **Security**: adds one public HTTPS health endpoint and public storage endpoints that accept Entra identities only. The backend uses managed identity and CI uses federation. Provisioning, deployment and verification require no account keys, host keys, publishing credentials or stored client secrets. The bootstrap drift, protected settings and grant checks trust committed records instead of private local ones; the design lists the protection this gives up. State setup, restores and removal of local copies now rely on review, one-attempt owner approval and checks by the agent instead of enforcement in code; access roles, versioning and retention do not change (design D4). The committed records hold no secret and no name, address or object ID of a person. People with inherited access appear only as one-way digests, which someone who already knows the ID could confirm.
- **Cost**: new running cost in dev, under $1/month, **approved by the owner**. The estimate, assumptions, pricing sources and the approval are recorded in design.md.

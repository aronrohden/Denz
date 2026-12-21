# Design

## Context

This is Denz's first backend. The approved bootstrap ran once and its local state was verified. The pinned checkout is prepared for migration. Resume at migration preflight after independent clearance; migration and compute deployment are pending. `app-shell` supplies the CI conventions in D12. See proposal.md (Why) for motivation and `specs/cloud-infrastructure` for required behaviour.

- **Binding stack** (tech-stack.md, config.yaml): Azure Functions C# .NET 10 isolated on Flex Consumption, Azure Table Storage via `Azure.Data.Tables`, managed identity + RBAC with shared-key access disabled, Terraform >= 1.14 with pinned providers, remote state in Azure Storage with `use_azuread_auth = true`, GitHub Actions with OIDC federation, region `swedencentral` (`swc`), naming `<abbrev>-denz-<env>-<region>` and tags `project`, `env`, `managed-by=terraform`. No Application Insights or Log Analytics.
- **Harness** (testing.md): xUnit + Azurite; OpenAPI committed, Spectral lint, oasdiff breaking-change gate; `terraform fmt -check`, `validate`, tflint (azurerm), Trivy config scan; `terraform test` with `mock_provider`; redacted compute plan via GitHub OIDC posted to the PR. Compute applies run only from `main` with environment approval. Local bootstrap applies follow D4.
- **Facts checked on Microsoft Learn** (2026-12-15): Flex Consumption supports C# isolated on .NET 10. Its deployment package lives in a blob container that can be accessed with a user-assigned identity holding `Storage Blob Data Contributor` (or higher). The host storage connection uses `AzureWebJobsStorage__accountName` with managed identity. On-demand billing is per GB-s of active execution plus executions, with a monthly free grant, a 1,000 ms minimum billable execution, and no free grant for always-ready instances. With the `azurerm` provider, Microsoft documents a workaround that sets `AzureWebJobsStorage` to an empty string until a provider fix is released.
- **Environment**: Windows with PowerShell 7; policy scripts also support Windows PowerShell 5.1. Local tooling is recorded in AGENTS.md. The repository `aronrohden/Denz` is public. `gh` and the agents act as `aronrohden`, also the owner's account.
- **Owner decisions**: dev cost (see Cost), Functions OpenAPI extension (D9), and the 2026-12-21 amendment covering owner authority, verification boundaries, direct bearer publishing and conditional scanner exceptions. These decisions authorize no live operation.

## Goals / Non-Goals

**Goals:**
- Two Terraform roots. The **bootstrap root** owns both groups, all storage, identities, federation and access controls. The **environment root** (`infra/`) owns dev compute and its publishing controls.
- Least privilege by construction:
  - The pull-request identity can only read.
  - The deploy identity manages dev compute, uses the backend identity, publishes code and writes and leases dev state. It cannot delegate access.
  - The backend identity holds data roles on one storage account only.
- Offline checks and live evidence complement each other. D13–D15 distinguish observable platform configuration, actual runtime results and simulated failures.
- A backend skeleton that later changes extend without reshaping: one Functions project, one test project, one committed OpenAPI file, and one storage client factory that works for both managed identity and Azurite.

**Non-Goals:**
- No Terraform modules. With one environment, a module would be a speculative layer. Prod reuses the same root with its own variable and backend files.
- No `azuread` provider. This change has no app registrations, and the CI identities are user-assigned managed identities, which `azurerm` manages. `sign-in` adds `azuread` (assumed).
- No Key Vault. There are no secrets to store.
- No custom domain, CORS, API Management, private endpoints, VNet integration or always-ready instances.
- No GitHub Terraform provider. It needs a GitHub token, which is a secret. GitHub environment and variables are configured once with `gh` and documented.
- No sync tables or table layout. Only the `health` probe table exists.

## Decisions

### D1. Repository layout

```
infra/                         environment root (dev now, prod later)
  versions.tf                  terraform + provider pins
  providers.tf                 azurerm features, storage_use_azuread, no RP auto-registration
  backend.tf                   azurerm backend, partial config
  variables.tf  locals.tf      env, location, naming + tags locals
  function.tf  outputs.tf      compute and references to owner-managed resources
  env/dev.tfvars  env/dev.backend.hcl
  tests/*.tftest.hcl           mock_provider tests
  policy/                      forbidden-resource scan + plan policy check scripts
  .tflint.hcl  .terraform.lock.hcl
infra/bootstrap/               owner-controlled local root
  versions.tf providers.tf backend.tf main.tf variables.tf outputs.tf
  storage.tf identity.tf rbac.tf
  tests/*.tftest.hcl
  .terraform.lock.hcl
backend/
  Denz.Backend.slnx            solution (so `dotnet test backend` works)
  src/Denz.Api/                Functions app (isolated worker)
  tests/Denz.Api.Tests/        xUnit unit + Azurite integration tests
  openapi/denz-api.json        committed, generated OpenAPI 3 description
  .spectral.yaml               lint ruleset
  scripts/                     update-openapi.ps1, smoke-health.ps1 (pwsh-compatible)
.github/workflows/
  infra.yml  backend.yml  deploy-dev.yml  backend-nightly.yml
```

Alternatives considered: one root per environment directory (`infra/envs/dev`) was rejected. It duplicates code, or forces a module, as soon as prod exists. Using the same root with per-environment `*.tfvars` and `*.backend.hcl` keeps one definition of the shape, which is what "prod has the same shape" needs. Putting the bootstrap resources in the environment root was rejected, because CI would then hold rights over its own identities and state.

### D2. Terraform and provider pinning

- `required_version = ">= 1.14, < 2.0"`.
- Use Terraform 1.14.9 in CI. Lock AzureRM 4.81.0 and AzAPI 2.14.0 in both roots for `linux_amd64` and `windows_amd64`; constrain updates to reviewed patches and initialize with read-only locks. AzureRM handles groups, identities, access controls and the service plan. AzAPI manages storage accounts and their children, the Flex site and site configuration directly over ARM.
- This split avoids AzureRM's [account key reads](https://github.com/hashicorp/terraform-provider-azurerm/blob/v4.81.0/internal/services/storage/storage_account_resource.go#L2322-L2336) even for the privileged owner. Avoid storage account data sources that fetch keys. AzureRM's [Flex create and refresh](https://github.com/hashicorp/terraform-provider-azurerm/blob/v4.81.0/internal/services/appservice/function_app_flex_consumption_resource.go#L424) call subscription name availability and list settings, connection strings and publishing credentials. Its empty host-storage workaround [drifts on refresh](https://github.com/hashicorp/terraform-provider-azurerm/issues/33211). Granting CI more rights or ignoring the entire settings map would defeat D4 or D7.
- AzAPI: disable provider registration, deployment preflight and default output. Pin resource API versions validated against the provider schema; export only required identifiers and non-sensitive endpoints. Use ordinary resource GETs for refresh, never credential-listing actions. The 2026-12-21 isolated offline schema check confirmed these provider options and resource body/export controls in the locked providers. It did not prove Azure accepts the payload, permits the operations or returns all fields. Verify these under D15.
- Environment root provider: `subscription_id` is set explicitly. `storage_use_azuread = true` makes any data-plane call use Entra. `resource_provider_registrations = "none"`, because CI must not need subscription-level rights. OIDC comes from `ARM_USE_OIDC=true`, `ARM_CLIENT_ID`, `ARM_TENANT_ID` and `ARM_SUBSCRIPTION_ID` environment variables in CI, and from the az CLI login locally.
- Bootstrap provider: owner credentials through the az CLI. Verify the tenant, subscription and required registrations, including `Microsoft.Web` explicitly alongside Storage and Managed Identity. Any registration is an owner-authorized bootstrap operation.
- Backend: `azurerm` with `use_azuread_auth = true`. Partial configuration files hold the storage account, container and key, which are not secrets. No access key, SAS or `ARM_ACCESS_KEY` is ever set.

### D3. Naming, tags and environments

`locals.tf` builds names from `var.env` and a fixed region abbreviation `swc`. `var.location` has a validation that allows only `swedencentral`. `local.tags = { project = "denz", env = var.env, managed-by = "terraform" }` is applied to every taggable resource.

| Resource | Name | Root | Notes |
|---|---|---|---|
| Resource group (shared) | `rg-denz-shared-swc` | bootstrap | `env=shared` (assumed env name for cross-environment resources) |
| State storage account | `stdenzsharedswc` | bootstrap | containers `tfstate-bootstrap`, `tfstate-dev` |
| Resource group (dev) | `rg-denz-dev-swc` | bootstrap | created here so CI roles can be scoped to it (assumed) |
| CI plan identity | `id-denz-plan-dev-swc` | bootstrap | in the shared RG |
| CI deploy identity | `id-denz-deploy-dev-swc` | bootstrap | in the shared RG |
| Backend identity | `id-denz-dev-swc` | bootstrap | only identity assignable by deploy |
| Storage account (dev) | `stdenzdevswc` | bootstrap | container `deploymentpackage`, table `health` |
| Flex Consumption plan | `asp-denz-dev-swc` | env | SKU `FC1`, Linux |
| Function app | `func-denz-dev-swc` | env | |

A purpose segment (`plan`, `deploy`) applies only to repeated types per environment. Only `rg-denz-shared-swc` and `stdenzsharedswc` carry `env=shared`. All other taggable assets are dev-specific, including the CI identities in the shared group. Child resources and nonregional access controls (including GUID role definitions/assignments) are exempt from regional naming. Keep dev inputs and backend configuration separate; no prod resources.

Alternatives considered: tags through `azurerm` provider `default_tags` do not exist in azurerm 4.x. Azure Policy "require tags" adds a policy resource, and with one author tflint's `azurerm_resource_missing_tags` rule plus tests is enough.

### D4. Bootstrap root and agent-operated Terraform

Creates:
1. `rg-denz-shared-swc` and `stdenzsharedswc`: StorageV2, Standard_LRS, `allowSharedKeyAccess=false`, `defaultToOAuthAuthentication=true`, `allowBlobPublicAccess=false`, `supportsHttpsTrafficOnly=true`, `minimumTlsVersion=TLS1_2`, blob versioning on, blob and container soft delete for 30 days and `prevent_destroy` on the account and state containers.
2. Containers `tfstate-bootstrap` (owner only) and `tfstate-dev` (CI), created through the management plane.
3. `rg-denz-dev-swc`.
4. Backend identity, dev storage and children (D5–D6), and the CI identities. GitHub's [immutable subject format](https://docs.github.com/en/actions/reference/security/oidc#immutable-subject-claims) was confirmed on 2026-12-21 by the repository OIDC API (`use_default` and `use_immutable_subject` true, exact prefix below). Issuer `https://token.actions.githubusercontent.com`, audience `api://AzureADTokenExchange`, one credential per CI identity:
   - plan: `repo:aronrohden@16116105/Denz@1496371755:pull_request`
   - deploy: `repo:aronrohden@16116105/Denz@1496371755:environment:dev`
5. Owner-defined roles with explicit action lists and assignments. Scope grants separately; do not combine rights across scopes.

| Principal | Role | Scope | Why |
|---|---|---|---|
| Owner (current signed-in user) | Storage Blob Data Contributor | state account | bootstrap uses the owner's sign-in; the owner can recover state |
| Owner | Storage Blob Data Reader | `stdenzdevswc` / `deploymentpackage` container only | owner-approved read access to verify the actual package before testing anonymous denial (D13) |
| plan and deploy, separately | Custom read role: group, plan, site, ordinary site configuration, publishing policies, backend identity and storage metadata reads only | `rg-denz-dev-swc` | refresh and verify readable fields; no wildcard Reader |
| deploy identity | Group resource inventory and diagnostic settings read | `rg-denz-dev-swc` | D13 dev inventory |
| plan identity | Storage Blob Data Reader | container `tfstate-dev` | read state. PR plans run with `-lock=false` |
| deploy identity | Custom compute role: server farm and site creation/update, required plan join, site configuration and basic publishing policy writes, site publish and deployment status reads | `rg-denz-dev-swc` | manage and publish dev compute; no group write, role change or deletion privileges |
| deploy identity | User-assigned identity `assign/action` only | `id-denz-dev-swc` | attach only the backend identity |
| deploy identity | Custom state role: container read and blob read/write data actions only | `tfstate-dev` | persist state and [lease the blob](https://learn.microsoft.com/rest/api/storageservices/lease-blob#authorization); no container write/delete or blob deletion |
| backend identity | Storage Blob Data Owner and Storage Table Data Contributor | `stdenzdevswc` | host and deployment blobs and table operations |

The CI identities live in the shared group. Neither CI identity can modify a group, account, container, identity, federation, role or assignment, access bootstrap state, directly access backend data or register providers. No subscription role for CI, `listKeys`, publish profile/XML, host secrets or [sensitive config listing](https://learn.microsoft.com/azure/role-based-access-control/permissions/web-and-mobile#microsoftweb). Restrict assignable scopes to the relevant groups and actual grants to the scopes above. No RBAC delegation, even conditional: filtering only on role and principal type permits grants to unrelated service principals. The bootstrap root creates the two backend assignments under the owner's identity. Do not grant Contributor or state Blob Data Contributor to deploy. Report any additional required operation with evidence before changing the plan.

The [built-in storage data roles](https://learn.microsoft.com/azure/role-based-access-control/built-in-roles/storage) include container/table operations. The backend can change that data and its children, and approved deployed code runs with that authority. This is distinct from direct CI access. Treat deployment as privileged; check the effective and inherited grants and detect child drift in the owner plan.

**Who runs Terraform**: the owner signs in personally, reviews the private evidence and approves each change. The local agent runs all local Terraform commands, including init, plan, apply, import, migration, verification, recovery and cleanup. It handles expected prompts and reports results. No approval requires a terminal command or prompt response from the owner. CI still checks local roots offline only. D12 keeps compute deployment exclusively in protected CI after the owner's GitHub UI approval. These rules also apply separately to each later identity root and environment. No new principal, permission, dependency, secret or paid resource is needed.

**Approval before execution**: require independent security clearance of the exact tooling and procedure before live use. The agent presents a private review of one action, expected effects, recovery path and refusal conditions, including the policy-checked saved plan for an apply. Bind the owner's explicit current-conversation approval to one attempt, action, reviewed revision, pinned checkout and root, environment, default workspace, backend, exact state paths, owner, cloud, tenant and subscription. Include the relevant source digest or version, target absence or current version and ETag, and any exact files to create, move or delete. Verify the original instruction and any withdrawal immediately before execution. Approval of a design, cost, prior action or plan preparation never authorizes the next operation.

**Planning and verification**: the agent checks global names before first bootstrap, prepares the approved ignored local override and runs private plans and policy checks (D11 for bootstrap). Read-only inspection gives no authority to register providers, initialize missing state or mutate shared data. Check backend metadata and state presence before opening an established backend. [Terraform 1.14.9's Azure backend](https://github.com/hashicorp/terraform/blob/v1.14.9/internal/backend/remote-state/azure/backend_state.go#L105-L151) can take a lease and create missing state before a plan or migration prompt. Require approval before launching an operation that could write, including any necessary write lease. Run read-only comparisons against stable state with exclusive access and recheck versions; never disable locking for writes. Discard stale results. The environment root reads designated metadata by resource ID, never bootstrap state.

**Saved-plan apply**: resolve the exact plan from the reviewed clean checkout using an explicit working directory. Match its digest, embedded sources, locks and prior state to the reviewed file and verified target. Check policy against that file's current export. A first bootstrap uses the verified local override; later applies use the established remote backend. Refuse missing, changed, stale or unverifiable inputs. Never substitute a freshly generated plan. An import through a reviewed plan must be explicitly included in that approval. A standalone state import needs its own approval. No apply authorizes subsequent state operations.

**One attempt**: extend the private, durable apply record to distinguish operations without losing past claims. Serialize attempts by target across checkouts and claim the unique owner approval before the first side effect. Check exclusive access to the checkout, profile and state, including exclusion of CI and other writers. Keep native state locking. Refuse simultaneous attempts, conflicting or unverifiable history and replay after interruption. The record cannot grant consent. Keep raw plans, state, credentials, prompts and diagnostics private. Publish a bounded redacted action summary and outcome only.

**Bootstrap migration**:

1. After grant propagation verify the pinned revision, explicit local backend metadata, default workspace, primary state, expected inventory and any backups. Use independently cleared tooling against that root even if the tooling revision is newer. Verify the configured destination is the Entra backend at `stdenzsharedswc/tfstate-bootstrap/bootstrap.tfstate`. Require authenticated `BlobNotFound`, complete empty version/deletion history for that key and evidence of first use. Stop on conflicts, links, changed files or uncertainty. Capture the source digest, lineage, serial, resources, grants and outputs privately.
2. Obtain migration approval before launching Terraform. Include the protected recovery copy and removal of the exact recognized override if still present. Accept an already prepared checkout only with verified preparation evidence and unchanged source and local backend metadata. Preserve existing copies; create and independently verify a private recovery copy outside Terraform's working paths before risking the primary. Recheck both ends immediately before migration.
3. Run the pinned migration with locking. Match the complete expected [empty-destination prompt](https://github.com/hashicorp/terraform/blob/v1.14.9/internal/command/meta_backend_migrate.go#L406-L464) for the verified backend pair and answer it once. Reject a blind input stream, forced copy, backend reconfiguration, overwrite, unexpected workspace, missing, repeated or malformed prompt, timeout or ambiguous completion. Terraform can already have changed the destination. Stop and inspect both sides even on a prompt failure.
4. Verify backend configuration, effective default workspace and authenticated current blob against the pre-migration evidence and recovery copy: lineage, serial, exact resource, grant and output inventories, version listing, current version and ETag. Verify a clean remote bootstrap re-plan and stable state. A changed version or failed comparison blocks cleanup and rollout.

**Feasibility check (2026-12-21)**: on Windows, Terraform 1.14.9 migrated synthetic state between two explicit local backend paths. Answering the recognized empty-target prompt once exited 0 and preserved lineage, serial, resource and output. Closing input at the prompt and refusing an occupied target each exited 1 without copying state. Source and independent recovery bytes matched in all three cases. The disposable files were removed. This establishes prompt handling locally; Azure lease, version and interruption behavior need separate evidence. Blanket automatic confirmation would also accept overwrite prompts. A manual owner prompt would defeat the required workflow.

**First initialization**: after verified bootstrap migration, the agent separately obtains approval to initialize `stdenzsharedswc/tfstate-dev/dev.tfstate` using Terraform's Entra backend in an empty root, without compute configuration. Require exclusive first use, authenticated absence and complete empty history as for migration. Verify an empty versioned state, correct backend, workspace and current version before enabling read-only CI. Preserve any existing state, even empty. A missing established state always needs recovery. Each later identity or prod state requires its own equivalent checks and approval.

**Failure and recovery**: on refusal, failure or uncertain completion, stop, preserve all copies and the attempt record, and diagnose privately using actual local and remote evidence. Block ordinary work until the result is reconciled. A further attempt requires fresh review and approval, including a new saved plan for an apply. For each recovery action present the diagnosed attempt, exact verified source and destination, current evidence, expected result and rollback copy. Protect any surviving destination independently before restoring a version or moving a verified backup. Require exclusive access and recheck the target immediately before writing. Verify restored lineage, expected serial and contents, backend and current remote version where applicable, then re-plan and resolve drift. Never infer recovery authority from a failed operation or automatically retry, overwrite, unlock or delete anything. Exercise destructive recovery tests only on separately authorized disposable state.

**Cleanup**: after verification and a clean re-plan, inventory all ignored and external copies, temporary plans and crash files privately. Obtain distinct cleanup approval listing exact paths, provenance and digests. Recertify the remote version, ETag and contents and recheck each file before removal. Remove verified duplicates before the primary; retain the protected recovery copy until last. Historical copies require individual review. Preserve backend metadata and attempt history. Unknown or changed evidence or interrupted removal requires diagnosis and new approval before further deletion. Verify there are no remaining local state or backup copies before sign-off.

### D5. Dev resources and handoff between roots

Owner bootstrap:

- `id-denz-dev-swc`: user-assigned identity for the backend. A user-assigned identity was chosen over system-assigned, because its client id is known before the app exists. Role assignments and app settings can then be created without a dependency cycle, and the identity survives an app recreate.
- `stdenzdevswc`: StorageV2, Standard_LRS. It has the same posture as the state account, without versioning and without `prevent_destroy` (dev data is disposable, assumed). Public network access stays enabled with default `Allow`, because Flex without VNet integration and the GitHub runners must reach it. Entra-only authorisation is the control (see Security).
- Container `deploymentpackage` (private) and table `health`, both created through the management plane. CI then needs no data-plane role on the dev account.
Dev compute root:

- `asp-denz-dev-swc`: `azurerm_service_plan`, SKU `FC1`.
- `func-denz-dev-swc`: [ARM `Microsoft.Web/sites` Flex configuration](https://learn.microsoft.com/azure/azure-functions/functions-infrastructure-as-code?pivots=flex-consumption-plan) via AzAPI:
  - runtime `dotnet-isolated` `10.0`.
  - `instanceMemoryMB` = 512, the smallest size, to limit compute cost.
   - `functionAppConfig.scaleAndConcurrency.maximumInstanceCount` = 1, the [documented minimum per scale group](https://learn.microsoft.com/azure/azure-functions/event-driven-scaling#limit-scale-out), no always-ready instances. Only HTTP triggers here.
  - deployment storage `blobContainer` at `<blob endpoint>deploymentpackage`, with `UserAssignedIdentity` authentication and the backend identity.
  - identity `UserAssigned` (the backend identity only).
  - `httpsOnly=true`, site and SCM minimum TLS 1.2, HTTP/2 on, no CORS origins, client certificates off.
   - explicit `basicPublishingCredentialsPolicies/scm` and `/ftp` child resources with `allow=false`. Manage ordinary site configuration through the readable web configuration resource where the site GET omits it. Give each setting a single Terraform writer.
  - app settings: see D7.
- Outputs: function app default hostname (Flex may assign a unique default hostname, so nothing hard-codes `*.azurewebsites.net`), health URL, storage account name and backend identity client id. None are sensitive.

Alternatives considered: separate storage accounts for host/deployment and for user data give a cleaner blast radius. They were rejected for dev because the brief's approved estimate is one account, and the backend needs both roles anyway. This may be revisited for prod.

### D6. Health probe table

Bootstrap creates `health` through ARM. Probe it with one bounded, read-only entity query filtered to partition `health` and row `probe`, selecting only the key and consuming the first page. A successful empty page proves authorisation and table availability. This avoids depending on a point-read 404: the [Azure SDK recording](https://github.com/Azure/azure-sdk-assets/blob/net/tables/Azure.Data.Tables_36f4ccc6ab/net/sdk/tables/Azure.Data.Tables/tests/SessionRecords/TableClientLiveTests%28StorageAAD%29/GetEntityIfExistsDoesNotThrowWhenNotExists.json) also shows `ResourceNotFound` for an absent entity outside loopback. A failed query, including any 404, denied access, network failure or the two-second deadline, means unavailable. Never write a probe row. `sync` owns separate tables.

### D7. Function app settings (identity-based, no keys)

| Setting | Value | Purpose |
|---|---|---|
| `AzureWebJobsStorage__accountName` | `stdenzdevswc` | host storage over managed identity |
| `AzureWebJobsStorage__credential` | `managedidentity` | |
| `AzureWebJobsStorage__clientId` | backend identity client id | selects the user-assigned identity |
| `DenzStorage__tableServiceUri` | `https://stdenzdevswc.table.core.windows.net/` | app data connection |
| `DenzStorage__credential` | `managedidentity` | |
| `DenzStorage__clientId` | backend identity client id | |
| `OpenApi__HideSwaggerUI`, `OpenApi__HideDocument` | `true` | enforced by worker middleware (D9) |

Send the complete intended `siteConfig.appSettings` collection with the site. Omit bare `AzureWebJobsStorage`, connection strings, keys, monitoring and `FUNCTIONS_WORKER_RUNTIME`. Check exact names and values, duplicates and the selected identity. Keep desired changes visible in plans. No blanket lifecycle ignore.

**Drift boundary**: ARM GET can omit settings. The read-only plan checks desired settings and refreshes readable compute fields. It cannot certify omitted values. After each deployment and before subsequent approvals, the agent runs a local automated check against the last applied revision's expected map using the owner's personal Entra access to the app settings endpoint only. Derive expectations from the reviewed Terraform configuration and verified IDs; compare in memory, reject missing, unexpected, duplicated or changed entries and report categories only. Also check ordinary site fields omitted from refresh. Never put the live map in Terraform state, files, logs or PRs. Unknown revision or unreadable configuration blocks sign-off.

Before approval compare against the last successfully applied revision, never the incoming revision. Confirmed drift blocks unrelated approvals. Permit only a reviewed corrective change through the responsible root under normal controls. For hidden settings resubmit the complete configuration through Terraform. Require fresh clean plans and comparison against the successfully applied corrective revision for sign-off. Never repair through the portal.

### D8. Backend skeleton

- `src/Denz.Api` is an isolated-worker Functions app on .NET 10 using the ASP.NET Core integration (`ConfigureFunctionsWebApplication`, the current isolated template's default). There is no ASP.NET Core MVC. `sign-in` relies on this integration for `HttpContext`-based JWT validation with Microsoft.Identity.Web.
- `Health/HealthFunction`: HTTP trigger `GET health`, `AuthorizationLevel.Anonymous`, so no function key is needed or shared.
  - Returns `{"status":"ok","storage":"ok","version":"<sha>"}` with 200, or `{"status":"degraded","storage":"unavailable","version":"<sha>"}` with 503.
  - Sets `Cache-Control: no-store` and `Content-Type: application/json`.
  - Exceptions are caught and never serialised.
  - Other methods get the host's default 404/405 response.
- `Health/IStorageProbe` with `TableStorageProbe` (D6). The interface exists only so unit tests can fake the probe. It is the one seam the tests need.
- `Storage/TableServiceClientFactory`: reads `DenzStorage`.
   - In Azure require `managedidentity`, the designated nonempty user-assigned client GUID and the exact HTTPS Table service origin in D7. Reject user info, non-default ports, extra paths, query, fragment, conflicting settings and unsupported modes before any request. Pass that GUID to the managed identity credential.
   - Only explicit local development or tests with absent identity settings may use an Azurite connection. No fallback on invalid or failed identity configuration.
  - Missing or invalid configuration makes the probe report `unavailable`, so the endpoint stays up and says what is wrong in a safe way (assumed).
  - `sync` reuses this factory.
- Version: CI publishes with `-p:SourceRevisionId=<sha>`. The informational version carries the commit and is read once at startup. Local builds report `dev`. Using the assembly avoids a deploy-time app setting that Terraform would see as drift.
- `local.settings.json` is git-ignored. `local.settings.sample.json` uses `UseDevelopmentStorage=true` (the public Azurite development account, not a secret).

**Dependencies and approval status:**

| Package / tool | Purpose | Status |
|---|---|---|
| `Microsoft.Azure.Functions.Worker`, `.Sdk`, `.Extensions.Http`, `.Extensions.Http.AspNetCore` | Functions isolated runtime with ASP.NET Core integration | binding stack |
| `Azure.Data.Tables` | table access | binding stack |
| `Azure.Identity` | managed-identity credential | first-party Azure SDK required by the binding managed-identity decision (assumed: no extra approval) |
| `Microsoft.Azure.Functions.Worker.Extensions.OpenApi` 1.6.0 | generate the OpenAPI description from the functions | **approved by the owner during apply** (D9) |
| `xunit.v3`, `Microsoft.NET.Test.Sdk`, `xunit.runner.visualstudio` | tests | named in testing.md |
| Azurite (npm), Azure Functions Core Tools v4 | local storage emulator, running the host for OpenAPI generation | testing.md / binding stack tooling |
| Spectral CLI (npm), oasdiff, tflint + `tflint-ruleset-azurerm`, Trivy | CI gates | named in testing.md |

No assertion or mocking library is added. xUnit `Assert` and hand-written fakes are enough. No `Microsoft.Extensions.Azure`: building one client in a factory is simpler than a client-builder dependency.

**Generated dependencies**: Worker SDK 2.1.0 performs its own restore of `WorkerExtensions.csproj` with directory imports disabled. Keep a dedicated reviewed `packages.lock.json` outside build outputs, separate from solution locks. Pass its path and locked mode specifically to nested restore; fail on missing or mismatched locks. On 2026-12-21 an isolated `_WorkerExtensionsRestore` spike resolved 139 packages for net8.0, accepted that lock and rejected the parent lock with NU1004 in a fresh directory. Forced re-evaluation regenerated an incompatible lock instead; prohibit it in verification and publishing. Prove the normal build/test/publish paths enforce the lock on clean runners and the scanner reads it; the spike tested only the nested target.

### D9. OpenAPI generation and contract gate

- Generator: `Microsoft.Azure.Functions.Worker.Extensions.OpenApi` attributes on `HealthFunction` describe the operation, the 200 and 503 responses and the body schema. No security scheme is declared for health. The generated document is OpenAPI 3.0 JSON.
- `scripts/update-openapi.ps1` builds the app, starts Azurite and the host with Core Tools, fetches `/api/openapi/v3.json`, normalises it (drops `servers` and sorts keys), and writes `backend/openapi/denz-api.json`. Developers run it after changing endpoints and commit the result.
- The `backend-contract` CI job runs the same script into a temp file and fails on any difference from the committed file, showing the diff. It then runs:
  - Spectral with `.spectral.yaml`: `spectral:oas` recommended rules plus "every operation has an operationId, summary and response descriptions" (assumed ruleset).
   - `oasdiff breaking` against the verified `main` baseline. Skip only when the base tree proves this is the first contract. A current `api-breaking-change` label acknowledges listed breaking differences only. Re-evaluate on label addition/removal; tooling and baseline retrieval errors always fail.
- The same job's running host is reused for a local HTTP smoke (`smoke-health.ps1` against `localhost` and Azurite), which exercises routing, the method rule and the JSON body end to end.
- Worker middleware refuses document, Swagger UI and OAuth redirect triggers outside development or when hidden. The isolated extension alone ignored the flags. Two local real-host generations matched byte for byte, Spectral passed and seven routes changed from 200 to 404 with hiding enabled while ASP.NET Core integration and health remained working. Recheck non-development defaults, upgrades and live deployment.

The approved extension preserves generation from code and the binding stack's ASP.NET Core integration. A hand-written contract loses that source of truth; an isolated unit test cannot prove host routing.

### D10. Terraform tests (`mock_provider`)

- Both roots: mock AzureRM and AzAPI with no credentials and backend disabled. Assert D3 names, regions and tags, including negative location cases. Check ARM types and bodies as well as typed resources. Count all grants across both providers; mutate each root with a third grant through either provider and require rejection.
- Bootstrap: verify both accounts' D4–D5 controls, retention, state protection, containers, table, identity placement, exact issuer/audience/subjects and the complete role matrix (principals, actions, data actions, scopes, no wildcard delegation). Check negative legacy and wrong-context subjects, wrong principals, broad role definitions and grants to another account.
- Dev: use `env/dev.tfvars` values and mock pre-existing metadata. Assert no storage, identity or access-control writers. Inspect D5 Flex configuration, identity, package origin, runtime, scale, memory, HTTPS, TLS and both publishing policies, plus the exact D7 map. Reject unknown policy-critical fields, invalid modes, bare storage overrides, keys and monitoring settings.

### D11. Infra static checks and policy checks

- `infra-static` job (no Azure access), for `infra` and `infra/bootstrap`:
  - `terraform fmt -check -recursive`.
  - `init -backend=false` + `validate`.
  - `terraform test`.
   - TFLint with `tflint-ruleset-azurerm` and `azurerm_resource_missing_tags`. Keep destroy protection on state storage. Any necessary rule exception is declaration-local, justified and disclosed. Test ARM resources explicitly where a scanner cannot interpret the generic body.
   - Trivy `config`, HIGH and CRITICAL blocking, and the repository scan with compatible pinned versions and dev inputs. Keep synthetic plan files as `.json.fixture` to avoid parsing them as deployable templates; run every fixture. Exclude downloaded provider caches only from infrastructure discovery.
   - `policy/forbidden-resources` identifies literal monitoring resources, workspace sinks and monitoring settings in both providers. Distinguish actual keys from values, comments, nested templates and heredocs. Include benign nested `zipmap`/`keys`/`replace` and heredoc regressions. Resolve computed names in the plan; never claim the source scan evaluates arbitrary HCL.
- `policy/plan-check.ps1` (PowerShell 5.1 and pwsh compatible) reads `terraform show -json` of PR, approved compute and owner bootstrap plans privately. Reject malformed, errored or incomplete input, unknown required fields and invalid resource addresses. Inspect nested modules, unchanged resources and AzAPI types and settings. Fail when a desired resource:
  - has a location other than `swedencentral` (resources with a location only),
  - lacks a required tag (taggable resources only),
  - has a name outside the naming pattern (top-level resources only; containers, tables, role assignments and federated credentials are exempt, D3), or
   - is forbidden or has forbidden or indeterminate setting names.

**Scanner decision, owner approved 2026-12-21**: the only exception to security.md's `.trivyignore` location rule is a conditional, resource-local `AVD-AZU-0012` annotation if still reported for `stdenzsharedswc` or `stdenzdevswc`. Public network access supports hosted runners and Flex without private networking. Expire on 2027-06-21, require disabled shared key and public blobs, OAuth default, HTTPS and TLS 1.2, and disclose rationale and residual risk in the PR. No global ignore. Require independent review and mutations for expiry, other accounts and every weakened control on both scan paths. If scoping cannot be proven, block. Add no suppression for a finding the revised sources do not produce.

### D12. CI workflows and required checks

Conventions from `app-shell` apply (D20 there): `ubuntu-latest`, `contents: read` default, SHA-pinned actions, `concurrency` per ref with cancel for PR workflows, and no path filters on required workflows.

| Workflow / job | Trigger | Content | Azure identity | Required check |
|---|---|---|---|---|
| `infra.yml` / `infra-static` | pull_request, push to main | D11 static checks + `terraform test` for both roots | none | Yes |
| `infra.yml` / `infra-plan` | pull_request | Gate eligibility before credentials. Eligible: OIDC, `env/dev.backend.hcl`, `plan -lock=false -var-file=env/dev.tfvars`, D11 policy, update one bounded PR comment (`<!-- denz-infra-plan -->`) with summary link and D7 coverage limits. Missing configuration fails. Fork or Dependabot author/actor: visible skip, no live output | plan for eligible PRs only | Yes |
| `backend.yml` / `backend-test` | pull_request, push to main | .NET 10 setup, `dotnet test backend` with an Azurite service container | none | Yes |
| `backend.yml` / `backend-contract` | pull_request, push to main | D9: regenerate and compare, Spectral, oasdiff against `main` (label override), local HTTP smoke | none | Yes |
| `deploy-dev.yml` / `deploy-dev` | push to main with paths `infra/**`, `backend/**`, `.github/workflows/deploy-dev.yml`; manual | Protected `dev`, exact main ref before sign-in, concurrency `deploy-dev` without cancelling a running deployment. OIDC, validate, fresh locked plan with dev inputs, D11 policy and safe summary, apply that same private plan, publish the exact SHA, D13 checks | deploy | No (post-merge) |
| `backend-nightly.yml` / `backend-coldstart` | schedule (nightly) + manual | anonymous timed `GET /api/health` against `vars.DENZ_DEV_API_BASE_URL` after the overnight idle, failing above 10 s. GitHub's default failed-scheduled-run e-mail alerts the owner | none | No (alerting) |

GitHub configuration, done once with `gh` (no secrets):
- environment `dev` with required reviewer `aronrohden`, administrator bypass disabled, branch `main` only and no tags. Allow the owner to review their own runs; agents never approve.
- repository variables `AZURE_TENANT_ID`, `AZURE_SUBSCRIPTION_ID`, `AZURE_CLIENT_ID_PLAN` and `DENZ_DEV_API_BASE_URL`.
- environment variable `AZURE_CLIENT_ID_DEPLOY` on `dev`.

`infra-static`, `infra-plan`, `backend-test` and `backend-contract` are added to `main` branch protection once green on the implementing PR, and are listed in testing.md "Required checks now" next to the Android checks.

**Workflow boundaries**: use `pull_request`, never privileged execution of fork code. Scope `id-token: write` to sign-in jobs and `pull-requests: write` to comment publication. Validate event repository, actor and author; no token request or privileged step on skipped runs. Keep private plans and JSON in restricted temporary files, clean on all exits and never upload. Filter every command including init, validate, output, build deployment diagnostics and stderr. Publish only bounded counts, allowlisted actions, safe resource addresses with instance keys removed and fixed failure categories. Reject malformed input, escape markup, disable debug traces and credential-bearing CLI logs. Never dump responses, maps or tokens.

**Publishing**: after a successful apply check the exact subscription, group, app, Flex SKU and both disabled publishing policies before upload. Resolve the SCM host from trusted ARM metadata for that site, validate the Azure HTTPS origin and forbid redirects. POST the already-built ZIP directly to [Flex `/api/publish`](https://learn.microsoft.com/azure/azure-functions/deployment-zip-push?pivots=flex-consumption-plan) with a short-lived Entra bearer token in memory, no remote build. Use only same-origin deployment status for that upload with a bounded timeout. Fail on ambiguous status, conflict, partial success or unexpected origin. Require D13's independent SHA check. Never fetch a key or fall back to Basic. The [Functions action](https://github.com/Azure/functions-action/blob/c5060b3b8bb1ebbcb531abd00c822ecbaa8ea656/lib/appservice-rest/Utilities/AzureAppServiceUtility.js#L86-L101) requests publishing credentials; [CLI 2.93.0](https://github.com/Azure/azure-cli/blob/azure-cli-2.93.0/src/azure-cli/azure/cli/command_modules/appservice/custom.py#L840-L883) uses a bearer upload but then requests the host master key. Neither wrapper meets the end-to-end rule.

Alternatives considered:
- Public saved-plan artifacts risk exposing full attributes. Approval covers the reviewed revision and PR summary. Re-plan inside the protected job and apply exactly the checked plan.
- Two jobs with `environment: dev` would ask for approval twice, so one job does apply, deploy and smoke.
- Triggering `deploy-dev` on every push to `main` would leave a pending approval after every Android-only merge. `deploy-dev` is not a required check, so the path filter does not conflict with the no-path-filter rule for required workflows.

### D13. Post-deploy smoke and posture checks

`smoke-health.ps1 -BaseUrl <url> [-Expect ok] [-Version <sha>]`:
- Retries `GET /api/health` with backoff for up to 60 s (assumed, covers the cold start and the post-deploy restart). It then requires 200, `storage` `ok` and `version` = SHA.
- Sends 10 warm calls and writes the median to the job summary, failing above 1,000 ms.
- Checks that plain `http://` returns a redirect without a health body.
- Check TLS 1.0 and 1.1 separately with a client proven capable of offering each version. Require successful modern TLS to the same host and evidence of peer rejection for the old version. Local protocol errors, DNS or network failures and missing evidence are inconclusive and block sign-off. Apply the same client controls to storage.
- Checks that `POST` is not served.

The deployment also checks hidden document routes, repeats the publishing checks and verifies dev posture:
- require `allowSharedKeyAccess=false` explicitly on the [live account](https://learn.microsoft.com/azure/storage/common/shared-key-authorization-prevent#verify-that-shared-key-access-is-not-allowed); fail on absent or indeterminate policy. The local agent runs the equivalent automated check on state storage under the owner's sign-in. Test denial handling with synthetic shared-key and SAS cases. Record policy evidence separately from direct signed requests, which are not run. No real key retrieval.
- the deploy job checks the configured package container and its private access policy through ARM. It has no dev blob data permission. The local agent completes the separate package check below.
- a plain-HTTP request to storage is refused.
- for storage, accept a verified peer rejection or [HTTP 400 `TlsVersionNotPermitted`](https://learn.microsoft.com/azure/storage/common/transport-layer-security-configure-minimum-version); never accept local TLS incapability or a generic 403 as proof. Confirm target existence separately and require specific denials for anonymous reads. The local agent covers state endpoints under the owner's sign-in.
- a basic-authentication publishing request to the function app's deployment (SCM) endpoint is refused, and the app's FTP and SCM basic-publishing policies read as disabled.
- verify complete dev inventory including monitoring resources and diagnostic sinks via explicit read permissions (resource group inventory and diagnostic settings read in D4). The local agent runs the same automated inventory for shared resources under the owner's sign-in. Missing, incomplete or unauthorized results cannot pass.

**Package check under owner sign-in** (approved 2026-12-21): after each deployment, the local agent correlates the successful upload and SHA with the current package in the verified private container. Use Entra-authenticated [blob properties](https://learn.microsoft.com/rest/api/storageservices/get-blob-properties#authorization) to confirm the exact target exists. Request the same HTTPS blob anonymously with fresh credentials-free headers, no SAS and no redirects. Confirm the authenticated target and ETag remain unchanged across the denial. Reject any anonymous content. Missing, ambiguous, changed or inaccessible targets and unrelated errors leave the result inconclusive and block sign-off. Report outcome only. The owner can read package contents under this grant; no writes, table access or other container access follow from it. Test those boundaries and both false-positive and successful verification cases.

### D14. Developer documentation

- AGENTS.md:
  - installs: .NET 10 SDK, Azure Functions Core Tools v4, Azurite, tflint with the azurerm ruleset, Trivy, Spectral CLI and oasdiff, with Windows install commands (winget or npm where available, assumed). "Not yet installed" is removed for the .NET 10 SDK.
  - commands: `dotnet test backend`; `terraform -chdir=infra fmt -check -recursive`; `terraform -chdir=infra init -backend=false`, `validate` and `test`, and the same three for `infra/bootstrap`; `tflint --chdir=infra --recursive`; `trivy config infra`; `backend/scripts/update-openapi.ps1`; Spectral lint.
  - the D4 agent procedure and owner approval examples for each local operation, with the same duties, stop conditions and recovery guidance in `infra/owner/README.md` and `docs/foundation/testing.md`.
  - the rule that agents never approve `dev` environment deployments.
- testing.md: "Required checks now" gains the four new checks.
- `dotnet test backend` needs no separate terminal. Coordinate local fixture ownership across processes for the complete lifecycle, including setup and cleanup on default ports. Use isolated test data, await readiness, and stop only a fixture-owned process. CI may supply a service container. Contract host runs use private emulator ports.

### D15. Testing approach

| Layer | What | Where |
|---|---|---|
| Backend unit | HealthFunction status mapping (ok, unavailable, probe exception, probe timeout), body shape, `no-store`, version source, no exception detail; factory credential selection and invalid config | `backend-test` |
| Backend integration | Successful empty page, missing table, denied and stalled query, overlapping fixtures; synthetic non-loopback transport verifies only the expected identity and origin | `backend-test` (Azurite service container / local fixture) |
| Host HTTP smoke | real host + Azurite: route, GET only, unknown route 404 without detail, JSON, 200/503 | `backend-contract` |
| Contract | generated = committed, Spectral, oasdiff | `backend-contract` |
| IaC offline | `terraform test` (mock_provider), tflint, Trivy, forbidden-resource scan, fmt, validate | `infra-static` |
| IaC live plan | readable dev drift, protected map comparison and bootstrap plan, no-op after apply and publish | `infra-plan`, protected deployment and local agent under owner sign-in |
| Live smoke | health, HTTPS/TLS, storage policy, publishing controls, hidden routes, monitoring inventory | `deploy-dev` for dev; local agent under owner sign-in for shared and protected checks |
| Cold start | nightly timed probe | `backend-coldstart` |
| Android independence | no Android code changes; the existing Android required checks (app-shell) stay green, and the app contains no backend URL or HTTP client | `android-quick`, `android-device` |

Map every scenario to an automated assertion before checking its task. Negative authorization tests evaluate permitted action/scope pairs and mismatched federation claims offline; owner verification compares live effective permissions, including inheritance, without retrieving credentials. Verify state lock contention and recovery on disposable state under separate authorization. Inspect state and plan fields privately for unexpected credential material; report presence only. Any detected secret blocks release and triggers owner incident handling. Do not attempt destructive negative tests on live resources.

The agent also enumerates assignments for **all principals** at both groups and every managed child scope under the owner's sign-in. Compare direct grants and custom role definitions with the D4 inventory and inherited access with an explicitly reviewed parent-scope baseline. Resolve group membership where relevant and follow pagination. Extra, missing or changed grants block ordinary approval even with an empty Terraform plan. Incomplete scope, membership or inheritance evidence is inconclusive. Never automatically adopt or revoke an unexpected grant.

Use controlled mutations for readable and protected drift, failure handling and stale or missing deployment status. After approved rollout verify both no-op plans, state hygiene, actual bearer deployment and effective permissions. No offline result substitutes for live evidence. Verify idle scale using the free [InstanceCount metric](https://learn.microsoft.com/azure/azure-functions/monitor-functions-reference) after idle; missing samples are inconclusive. A scheduled first request measures latency but alone cannot prove prior scale-to-zero.

## Performance

- **Main-thread impact**: none. The Android app does not change and makes no calls to the backend. When `sync` starts calling it, calls run in WorkManager off the main thread, and the UI never waits on them (config.yaml).
- **Expected latency** (dev, from a GitHub-hosted runner):
  - warm `GET /api/health`: at most 1,000 ms median, including the runner's network distance to Sweden Central and a fresh TLS handshake per call. Measure the bounded one-page table query with its 2 s failure deadline.
  - cold start after scale-to-zero: at most 10 s budget. The expectation for a minimal .NET isolated app at 512 MB is a few seconds (assumed). If the budget is missed, the first lever is instance memory (more CPU) before always-ready instances, which have a running cost and would need a new approval.
- **How measured**: the deploy smoke reports and enforces the warm median. The nightly `backend-coldstart` job measures the first call after overnight idle. Both write numbers to the job summary. No App Insights is used. Free platform metrics (execution count and units in Azure Monitor metrics) are available in the portal for ad-hoc checks.

## Security

- **Secretless**: confirmed, with no exceptions requested.
  - The backend uses its user-assigned managed identity for host storage, deployment storage and table data.
  - CI uses GitHub OIDC federated credentials on user-assigned identities.
  - State uses Entra auth (`use_azuread_auth`).
  - No client secret, certificate, SAS, storage key or connection string is configured for Azure. Repository and environment configuration holds identifiers and a public URL.
  - The health function is anonymous, so no function key is distributed. The platform still generates host keys internally, and they are unused.
  - Azurite's well-known development key is public and local only.
- **Assets**: future user data in `stdenzdevswc` tables (none yet), infrastructure state, the CI identities' rights, the deployment package, and the deployment pipeline itself.
- **Trust boundaries**:
  1. Internet to the function app's HTTPS endpoint, which is public by necessity for a mobile client.
  2. Internet to the storage endpoints: public network, Entra-only authorisation.
  3. GitHub Actions to Azure through OIDC tokens bound to repository plus event (PR) or environment (`dev`).
  4. The owner's workstation to Azure for bootstrap.
  5. Third-party actions and tools in CI (SHA-pinned).
- **Least privilege**: D4 separates ownership, read-only plans, privileged deployment and backend data access. D10 negative role tests and D15 effective-permission checks cover both providers and inherited grants. A repository PR subject is not a branch or workflow restriction. Trust same-repository authors with the read-only scope and non-secret dev state. D12 tests gate fork/Dependabot execution and verify exact main ref and environment controls.
- **Approval control**: only the owner approves compute deployment in the GitHub UI. Local agent execution under the owner's sign-in is a process control: the agent must check the original owner instruction. Technical checks can verify the saved plan and target, but shared credentials cannot prove consent. Offline fixtures cover an exact match, missing or reused authorization, changed targets and plans, concurrent attempts, failed applies and redaction. Retain the deployment refusal tests and separately review owner approval evidence; never infer consent from a successful sign-in.
- **Local state operations**: trust only reviewed tooling and pinned inputs. Bound and validate approval fields, state sizes and shapes, prompts and histories. Keep recovery copies and records in private access-controlled local storage outside shared logs and artifacts. Exercise malformed, oversized, redirected and linked inputs, competing writers, replay across operations, prompt substitution, interrupted writes, stale versions and partial cleanup. Assert refusal, redaction and preservation of recoverable bytes. Check that clearance covers the exact procedure and tooling used; shared sign-in alone proves neither clearance nor exclusivity.
- **Data in transit**: HTTPS only on the function app and storage, minimum TLS 1.2 everywhere, HTTP redirected (function app) or refused (storage).
- **Data at rest**: Azure Storage service-side encryption with Microsoft-managed keys (default; customer-managed keys would need Key Vault, not needed now). State has versioning and soft delete.
- **Public network posture**: public Azure endpoints are required for hosted runners and Flex without private networking. D10–D13 test storage Entra-only access, private blobs, HTTPS/TLS, disabled publishing credentials, no CORS and the limits of any D11 exception. Anonymous health is intentionally public. Per-user authorization is not applicable: there are no user records or user endpoints.
- **Secret exposure**: prevent key reads with D2/D4, restrict state and logs per D12 and verify state field presence privately per D15. Test synthetic sensitive errors at every workflow stage, temporary-file cleanup, no raw artifacts and denial of credential operations. Do not treat disabled keys as safe state values.
- **Untrusted inputs**: host limits and routes bound request processing. Ignore query, body and headers for storage selection. Host tests cover malformed, oversized, replayed and unsupported requests, unknown routes, hidden documentation and safe failure bodies. Factory tests reject invalid identity modes, IDs and origins. Policy and workflow fixtures reject malformed plans, unknown fields, malicious instance keys, misleading refs, wrong token contexts, untrusted destinations and redirects.
- **Abuse and failure**: one bounded read per health request, scale cap, no mutable request input. Verify timeout, sustained request behaviour at expected dev load, duplicate deployments, lock contention, stale SHA and failed apply with no upload. No user data is logged. The cap limits concurrency; it does not cap transactions or cost.
- **Supply chain**: use the D8 dependencies only, verify locked graphs and provider checksums, pin actions by SHA and verify tool downloads. Include the generated worker graph in scans and test incompatible locks. Require Trivy, dependency review, CodeQL Actions/C# with a build, and Dependabot for NuGet and both Terraform roots. Until pinned Kotlin is supported, retain Detekt, Lint, Trivy and dependency review; enable Java/Kotlin when supported. Independent review records each mitigation, assertion, severity, disposition and remaining uncertainty before PR and merge.

## Cost

**Approval**: the owner (Aron) explicitly **APPROVED** this dev cost estimate (< $1/month) in the product-decisions session, recorded in the decisions brief section 0 on 2026-12-15. No other paid resource is added.

| Resource | SKU / tier | Usage assumptions (dev) | Est. monthly cost (dev) | Pricing source |
|---|---|---|---|---|
| Function app on Flex Consumption (`asp-denz-dev-swc` / `func-denz-dev-swc`) | FC1, on demand, 512 MB, no always-ready | about 1,000 executions/month (smoke runs per merge, nightly probe, manual checks), each billed at the 1 s minimum: about 500 GB-s. Both are inside the monthly free grant. Without the grant: 500 × $0.000026 + 0.001 M × $0.40 ≈ $0.014 | $0.00 (≤ $0.02 if the free grant is used elsewhere in the subscription) | https://azure.microsoft.com/pricing/details/functions/ |
| Storage account dev (`stdenzdevswc`) | StorageV2, Standard LRS, hot | one deployment package (< 100 MB), host blobs (KB), `health` table empty; a few thousand transactions/month | ≈ $0.01–0.05 | https://azure.microsoft.com/pricing/details/storage/tables/ (tables), https://azure.microsoft.com/pricing/details/storage/blobs/ (package) |
| State storage (`stdenzsharedswc`) | StorageV2, Standard LRS, hot, versioning | < 10 MB of state including versions; a few hundred transactions/month | ≈ $0.01 | as above |
| User-assigned identities (3), federated credentials, role definitions and assignments, resource groups | n/a | n/a | $0.00 | free |
| Entra External ID | n/a | not created in this change (`sign-in`); free below 50,000 MAU | $0.00 | https://learn.microsoft.com/entra/external-id/external-identities-pricing |
| GitHub Actions and environments | public repository | standard runners and environment protection rules are free for public repositories | $0.00 | GitHub Actions billing docs |
| Outbound data | n/a | KB-sized responses | $0.00 (inside the free egress allowance) | https://azure.microsoft.com/pricing/details/bandwidth/ |
| **Total dev** | | | **< $0.10 expected, < $1 approved estimate at stated usage** | |

**Prod (later, not built now)**: same shape. At the owner's own usage it is expected to stay in the same range, under $1/month without always-ready instances. The prod estimate (including any redundancy change such as ZRS) is recorded and approved in the change that adds prod.

**Cheaper or alternative options considered**:
- Legacy Linux Consumption: retiring and does not run .NET 10. Rejected.
- Azure Container Apps (consumption): also has a free grant, but needs a container registry (ACR Basic about $5/month) or a public registry, and is off the binding stack. Rejected.
- App Service Free/Basic: not the binding stack. Basic has a fixed monthly price. Rejected.
- Always-ready instance: removes cold start but adds a baseline charge with no free grant. Rejected; the app never waits on the backend.
- Private endpoints or VNet integration: about $7–8/month per private endpoint plus DNS. Rejected; Entra-only auth is the control.
- Separate storage accounts for host and data: same cost order, more resources. Rejected for dev.
- Cosmos DB Table API: higher minimum cost. Rejected, and off the binding stack.
- Application Insights / Log Analytics: forbidden by config (running cost).

## Risks / Trade-offs

- [HIGH: existing delegation and credential-bearing publishing paths] → Keep apply paused pending a separate security re-review of D4 and D12 remediation. The amendment alone closes no finding. Resume only the remediation under the security gate; no PR, bootstrap or deployment with an open High or Critical.
- [Azure permissions or ARM shape differ from the reviewed design] → Verify schema offline, then capture safe live error codes under owner authorization. Stop on missing operations, unstable plans or credential requirements. Never grant broad roles or silence drift to pass.
- [Hidden settings drift between owner checks] → D7 comparison before approval and after deployment; explicitly disclose the PR coverage gap. Verify actual deployment status and public health independently. Stop if upload cannot be correlated or requires host keys.
- [`func-denz-dev-swc` or `stdenzdevswc` is already taken globally] → Names are checked with `az` before the first apply. A collision is resolved by an `/opsx-update` naming exception, never by an ad-hoc suffix.
- [No logs without App Insights make backend failures hard to diagnose] → Health reports storage status. Platform metrics are free. Failures are reproduced locally with Azurite and the host. Exceptions are logged to the host console for local runs. Accepted by the cost constraint.
- [An agent approves its own `dev` deployment through the owner's account] → AGENTS.md rule, approval only in the GitHub UI by the owner, and the dev environment holds no user data. A dedicated bot account would make this technical. It is listed as an open question and not added now.
- [PR plan differs from the approved job's fresh plan] → D12 checks both, publishes safe action summaries and applies only the protected job's own saved plan. Approval is for the revision, not a byte-identical PR plan.
- [Scale cap affects latency or usage exceeds the estimate] → Test the 512 MB HTTP group under expected load and measure warm and cold behaviour. Revisit sizing with owner approval before increasing cost or capacity.
- [The bootstrap first-run procedure leaves a local state file] → Override file and state are git-ignored. The procedure ends by deleting the local state after migration, and `git status` is checked.
- [`infra-plan` runs on every PR including Android-only ones] → Accepted, because required workflows must not use path filters. The plan is fast and free.
- Trade-off: the shared storage account for host and data means the backend identity has Blob Data Owner on the account that will hold user tables. Accepted for dev; revisited for prod.

## Migration Plan

Greenfield. Rollout:
1. Resolve the security findings and independently review fixes on the branch before publishing. Run offline checks for both roots and the backend. Obtain separate authorization for shared changes. Verify GitHub protections before enabling federation.
2. Under D4 the agent prepares the private plan, executes the separately approved bootstrap once, then obtains distinct approvals for migration, cleanup and dev initialization. For the rollout already in progress, preserve the successful apply record and prepared checkout. Resume at migration preflight after independent clearance of the revised tooling. Never replay bootstrap or preparation. Verify actual permissions, both state targets and hygiene. With separate authorization configure identifiers, exercise eligible and skipped PR checks, then add required checks once green. Confirm the full independent security review including hosted scans before merge.
3. Before merge test the exact ref guard offline and inspect the environment rules. [Manual dispatch requires the workflow on the default branch](https://docs.github.com/en/actions/reference/workflows-and-actions/events-that-trigger-workflows#workflow_dispatch). After merge, with owner authorization exercise refusal from a non-main ref containing the workflow, confirm no sign-in and record actual environment evidence. Reject a separate pending main run to test rejection.
4. The owner approves a main deployment in the UI. Verify compute, publish, smoke, owner checks and clean re-plans. Set `DENZ_DEV_API_BASE_URL` from the verified output. Record idle, warm and cold evidence and refresh the security review before archive.

Rollback:
- Reject pending deployments and fix forward or revert through a checked PR and approved deployment. Preserve state and inspect a fresh plan after partial failure. Do not retry a failed publish or apply without its actual cause.
- Destructive recovery requires separate owner approval, retained definitions, verified backups and an owner-reviewed Terraform plan. Retire compute before its identity or storage. Keep state protected and preserve required checks; no automatic teardown or branch-protection changes.

## Open Questions

- A free Azure cost-management budget alert on the subscription (no running cost) would catch runaway spend. It needs an owner e-mail address and is not in the brief, so it is not added.
- A dedicated GitHub bot account for agents would make the approval control technical. This is deferred to the owner.

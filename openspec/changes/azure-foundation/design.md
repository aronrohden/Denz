# Design

## Context

The repository has no backend or infrastructure code yet. `app-shell` creates the Android project and sets the CI conventions: `ubuntu-latest` runners, `permissions: contents: read` by default, third-party actions pinned to commit SHAs, `concurrency` per ref, no path filters on required workflows, and required checks added to `main` branch protection once green and listed in testing.md "Required checks now". See proposal.md (Why) for motivation and `specs/cloud-infrastructure` for the required behaviour. Constraints that shape this design:

- **Binding stack** (tech-stack.md, config.yaml): Azure Functions C# .NET 10 isolated on Flex Consumption, Azure Table Storage via `Azure.Data.Tables`, managed identity + RBAC with shared-key access disabled, Terraform >= 1.14 with pinned providers, remote state in Azure Storage with `use_azuread_auth = true`, GitHub Actions with OIDC federation, region `swedencentral` (`swc`), naming `<abbrev>-denz-<env>-<region>` and tags `project`, `env`, `managed-by=terraform`. No Application Insights or Log Analytics.
- **Harness** (testing.md): xUnit + Azurite; OpenAPI committed, Spectral lint, oasdiff breaking-change gate; `terraform fmt -check`, `validate`, tflint (azurerm), Trivy config scan; `terraform test` with `mock_provider`; `terraform plan` via GitHub OIDC posted to the PR; `apply` only from `main` with environment approval.
- **Facts checked on Microsoft Learn** (2026-12-15): Flex Consumption supports C# isolated on .NET 10. Its deployment package lives in a blob container that can be accessed with a user-assigned identity holding `Storage Blob Data Contributor` (or higher). The host storage connection uses `AzureWebJobsStorage__accountName` with managed identity. On-demand billing is per GB-s of active execution plus executions, with a monthly free grant, a 1,000 ms minimum billable execution, and no free grant for always-ready instances. With the `azurerm` provider, Microsoft documents a workaround that sets `AzureWebJobsStorage` to an empty string until a provider fix is released.
- **Environment**: Windows, PowerShell 5.1. JDK 21, Node, gh, az and terraform are installed locally. The .NET 10 SDK, Azure Functions Core Tools, Azurite, tflint, Trivy, Spectral and oasdiff are not installed yet. The repository `aronrohden/Denz` is public. `gh` and the agents act as `aronrohden`, which is also the owner's account.
- **Owner approvals already given** (brief section 0): the dev cost (see Cost). Any new library outside the binding stack still needs owner approval and is flagged below.

## Goals / Non-Goals

**Goals:**
- Two Terraform roots and nothing more. A tiny owner-applied **bootstrap root** holds everything CI must not be able to change: state storage, CI identities, their federated credentials and roles, and the environment resource group. An **environment root** (`infra/`) holds the dev resources that CI plans and applies.
- Least privilege by construction:
  - The pull-request identity can only read.
  - The deploy identity can change only the dev resource group, and can grant only two named data roles there.
  - The backend identity holds data roles on one storage account only.
- Every posture rule in the spec is checked in at least two places: offline (`terraform test`, tflint, Trivy, the forbidden-resource scan) and live (the PR plan policy check or the post-deploy smoke).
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
  identity.tf  storage.tf  function.tf  rbac.tf  outputs.tf
  env/dev.tfvars  env/dev.backend.hcl
  tests/*.tftest.hcl           mock_provider tests
  policy/                      forbidden-resource scan + plan policy check scripts
  .tflint.hcl  .trivyignore  .terraform.lock.hcl
infra/bootstrap/               owner-applied root
  versions.tf providers.tf backend.tf main.tf variables.tf outputs.tf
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
- `azurerm`: pessimistic pin (`~> 4.<minor>`) on the latest 4.x at apply time. `.terraform.lock.hcl` is committed with hashes for `linux_amd64` and `windows_amd64`. `azapi` is pinned the same way and used only for the table (D6) when `azurerm` cannot create tables through the management plane in the pinned version (assumed).
- Environment root provider: `subscription_id` is set explicitly. `storage_use_azuread = true` makes any data-plane call use Entra. `resource_provider_registrations = "none"`, because CI must not need subscription-level rights. OIDC comes from `ARM_USE_OIDC=true`, `ARM_CLIENT_ID`, `ARM_TENANT_ID` and `ARM_SUBSCRIPTION_ID` environment variables in CI, and from the az CLI login locally.
- Bootstrap provider: owner credentials through the az CLI. It uses the provider's `core` registration set, which covers `Microsoft.Storage`, `Microsoft.Web` and `Microsoft.ManagedIdentity` (assumed). This one-time subscription-level step is done with the owner's rights.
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
| Backend identity | `id-denz-dev-swc` | env | |
| Storage account (dev) | `stdenzdevswc` | env | container `deploymentpackage`, table `health` |
| Flex Consumption plan | `asp-denz-dev-swc` | env | SKU `FC1`, Linux |
| Function app | `func-denz-dev-swc` | env | |

A purpose segment (`plan`, `deploy`) is used only where one resource type occurs more than once per environment (assumed naming extension). The CI identities and `rg-denz-dev-swc` are dev-specific, so they carry `env=dev` even though the bootstrap root creates them; only `rg-denz-shared-swc` and `stdenzsharedswc` carry `env=shared`. The name pattern applies to top-level resources only; containers, tables, role assignments (GUID names) and federated credentials are exempt. Prod later adds `env/prod.tfvars`, `env/prod.backend.hcl`, a `tfstate-prod` container, `rg-denz-prod-swc` and prod CI identities in the bootstrap root. No dev code changes.

Alternatives considered: tags through `azurerm` provider `default_tags` do not exist in azurerm 4.x. Azure Policy "require tags" adds a policy resource, and with one author tflint's `azurerm_resource_missing_tags` rule plus tests is enough.

### D4. Bootstrap root (owner-applied)

Creates:
1. `rg-denz-shared-swc` and `stdenzsharedswc`: StorageV2, Standard_LRS, `shared_access_key_enabled = false`, `default_to_oauth_authentication = true`, `allow_nested_items_to_be_public = false`, `https_traffic_only_enabled = true`, `min_tls_version = "TLS1_2"`, blob versioning on, blob and container soft delete for 30 days (assumed), and `prevent_destroy` on the account.
2. Containers `tfstate-bootstrap` (owner only) and `tfstate-dev` (CI), created through the management plane.
3. `rg-denz-dev-swc`.
4. The two CI identities, each with federated identity credentials (issuer `https://token.actions.githubusercontent.com`, audience `api://AzureADTokenExchange`):
   - plan identity: subject `repo:aronrohden/Denz:pull_request`.
   - deploy identity: subject `repo:aronrohden/Denz:environment:dev`.
5. Role assignments:

| Principal | Role | Scope | Why |
|---|---|---|---|
| Owner (current signed-in user) | Storage Blob Data Contributor | state account | owner applies bootstrap and can recover state |
| plan identity | Reader | `rg-denz-dev-swc` | refresh during plan |
| plan identity | Storage Blob Data Reader | container `tfstate-dev` | read state. PR plans run with `-lock=false` |
| deploy identity | Contributor | `rg-denz-dev-swc` | create and change dev resources and deploy code |
| deploy identity | Role Based Access Control Administrator, with an ABAC condition allowing only Storage Blob Data Owner and Storage Table Data Contributor for service principals | `rg-denz-dev-swc` | lets the env root grant the backend identity its two data roles and nothing else |
| deploy identity | Storage Blob Data Contributor | container `tfstate-dev` | write state and take the lease |

The CI identities live in the shared resource group, where CI has no rights. A compromised workflow therefore cannot add a federated credential for another repository or widen its own roles.

**State of the bootstrap root itself**: `backend.tf` declares the azurerm backend with key `bootstrap.tfstate` in `tfstate-bootstrap`. For the very first apply, the owner adds a git-ignored `backend_override.tf` that selects the local backend (a Terraform override file). The owner applies, deletes the override, and runs `init -migrate-state`. The local state file is then deleted. AGENTS.md documents the procedure.

CI never plans or applies the bootstrap root. It only runs the offline checks on it (D11). Later bootstrap changes are applied by the owner and reviewed through the PR's test results and a locally produced plan pasted into the PR (assumed).

### D5. Environment root resources

- `id-denz-dev-swc`: user-assigned identity for the backend. A user-assigned identity was chosen over system-assigned, because its client id is known before the app exists. Role assignments and app settings can then be created without a dependency cycle, and the identity survives an app recreate.
- `stdenzdevswc`: StorageV2, Standard_LRS. It has the same posture as the state account, without versioning and without `prevent_destroy` (dev data is disposable, assumed). Public network access stays enabled with default `Allow`, because Flex without VNet integration and the GitHub runners must reach it. Entra-only authorisation is the control (see Security).
- Container `deploymentpackage` (private) and table `health`, both created through the management plane. CI then needs no data-plane role on the dev account.
- `asp-denz-dev-swc`: `azurerm_service_plan`, SKU `FC1`.
- `func-denz-dev-swc`: `azurerm_function_app_flex_consumption`:
  - runtime `dotnet-isolated` `10.0`.
  - `instance_memory_in_mb = 512`, the smallest size, which lowers the worst-case cost (assumed. Raise it only if the cold-start budget is missed).
  - `maximum_instance_count` at the platform's lowest allowed value (assumed 40), and no `always_ready` blocks.
  - deployment storage `blobContainer` at `<blob endpoint>deploymentpackage`, with `storage_authentication_type = "UserAssignedIdentity"` and the backend identity.
  - identity `UserAssigned` (the backend identity only).
  - `https_only = true`, site `minimum_tls_version = "1.2"` and `scm_minimum_tls_version = "1.2"`, HTTP/2 on, no CORS origins, client certificates off.
  - `webdeploy_publish_basic_authentication_enabled = false`. FTP basic auth is also off where the resource exposes it.
  - app settings: see D7.
- `rbac.tf`: the backend identity gets Storage Blob Data Owner (needed for host storage: keys, leases and the deployment package) and Storage Table Data Contributor, both scoped to `stdenzdevswc` only.
- Outputs: function app default hostname (Flex may assign a unique default hostname, so nothing hard-codes `*.azurewebsites.net`), health URL, storage account name and backend identity client id. None are sensitive.

Alternatives considered: separate storage accounts for host/deployment and for user data give a cleaner blast radius. They were rejected for dev because the brief's approved estimate is one account, and the backend needs both roles anyway. This may be revisited for prod.

### D6. Health probe table

The health endpoint must prove that the backend's identity and RBAC work end to end, which a static "200 OK" cannot. Terraform creates the table `health` (assumed name). The probe does a point read of entity (`health`, `probe`), which never exists:
- "entity not found" means the service was reached, authorised, and the table exists: `ok`.
- "table not found", authorisation failure, network failure or a 2-second timeout (assumed) means `unavailable`.

A point read is the cheapest authorised data-plane call: one transaction, no data. The table is created through the management plane, so CI needs no table data role. `sync` defines its own tables and does not touch `health`.

### D7. Function app settings (identity-based, no keys)

| Setting | Value | Purpose |
|---|---|---|
| `AzureWebJobsStorage__accountName` | `stdenzdevswc` | host storage over managed identity |
| `AzureWebJobsStorage__credential` | `managedidentity` | |
| `AzureWebJobsStorage__clientId` | backend identity client id | selects the user-assigned identity |
| `AzureWebJobsStorage` | `""` | only while the documented azurerm workaround is still needed. Removed when the pinned provider no longer requires it |
| `DenzStorage__tableServiceUri` | `https://stdenzdevswc.table.core.windows.net/` | app data connection |
| `DenzStorage__credential` | `managedidentity` | |
| `DenzStorage__clientId` | backend identity client id | |
| `OpenApi__HideSwaggerUI`, `OpenApi__HideDocument` | `true` | the OpenAPI UI/document endpoints are not served in Azure (D9) (assumed setting names) |

No `APPLICATIONINSIGHTS_CONNECTION_STRING`, no `*ConnectionString*` and no `*Key*` values. Terraform tests assert this. The Flex runtime and version live in the app's function app config, not in `FUNCTIONS_WORKER_RUNTIME`.

### D8. Backend skeleton

- `src/Denz.Api` is an isolated-worker Functions app on .NET 10 using the ASP.NET Core integration (`ConfigureFunctionsWebApplication`, the current isolated template's default). There is no ASP.NET Core MVC. `sign-in` relies on this integration for `HttpContext`-based JWT validation with Microsoft.Identity.Web.
- `Health/HealthFunction`: HTTP trigger `GET health`, `AuthorizationLevel.Anonymous`, so no function key is needed or shared.
  - Returns `{"status":"ok","storage":"ok","version":"<sha>"}` with 200, or `{"status":"degraded","storage":"unavailable","version":"<sha>"}` with 503.
  - Sets `Cache-Control: no-store` and `Content-Type: application/json`.
  - Exceptions are caught and never serialised.
  - Other methods get the host's default 404/405 response.
- `Health/IStorageProbe` with `TableStorageProbe` (D6). The interface exists only so unit tests can fake the probe. It is the one seam the tests need.
- `Storage/TableServiceClientFactory`: reads `DenzStorage`.
  - When `credential=managedidentity`, it builds a `TableServiceClient(uri, new ManagedIdentityCredential(clientId))`.
  - Otherwise it treats `DenzStorage` as a connection string (local and Azurite only).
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
| `Microsoft.Azure.Functions.Worker.Extensions.OpenApi` | generate the OpenAPI description from the functions | **needs owner approval** (D9) |
| `xunit.v3`, `Microsoft.NET.Test.Sdk`, `xunit.runner.visualstudio` | tests | named in testing.md |
| Azurite (npm), Azure Functions Core Tools v4 (npm) | local storage emulator, running the host for OpenAPI generation | testing.md / binding stack tooling |
| Spectral CLI (npm), oasdiff, tflint + `tflint-ruleset-azurerm`, Trivy | CI gates | named in testing.md |

No assertion or mocking library is added. xUnit `Assert` and hand-written fakes are enough. No `Microsoft.Extensions.Azure`: building one client in a factory is simpler than a client-builder dependency.

### D9. OpenAPI generation and contract gate

- Generator: `Microsoft.Azure.Functions.Worker.Extensions.OpenApi` attributes on `HealthFunction` describe the operation, the 200 and 503 responses and the body schema. No security scheme is declared for health. The generated document is OpenAPI 3.0 JSON.
- `scripts/update-openapi.ps1` builds the app, starts Azurite and the host with Core Tools, fetches `/api/openapi/v3.json`, normalises it (drops `servers` and sorts keys), and writes `backend/openapi/denz-api.json`. Developers run it after changing endpoints and commit the result.
- The `backend-contract` CI job runs the same script into a temp file and fails on any difference from the committed file, showing the diff. It then runs:
  - Spectral with `.spectral.yaml`: `spectral:oas` recommended rules plus "every operation has an operationId, summary and response descriptions" (assumed ruleset).
  - `oasdiff breaking` against `main`'s committed file, failing on errors unless the PR has the label `api-breaking-change` (assumed marker). The breaking list is printed either way.
- The same job's running host is reused for a local HTTP smoke (`smoke-health.ps1` against `localhost` and Azurite), which exercises routing, the method rule and the JSON body end to end.
- In Azure, the document and UI endpoints are hidden through settings (D7). If the extension cannot hide them, the extension's functions are excluded from the deployed build through a build property (assumed).

Alternatives considered: a hand-written contract-first OpenAPI file with a conformance test was rejected, because tech-stack.md asks for a description generated from the Functions app. It is the fallback if the owner rejects the extension or it does not work on .NET 10 (see Risks). Running the generator inside an xUnit test was rejected because the extension needs the running host.

### D10. Terraform tests (`mock_provider`)

- `infra/tests/dev.tftest.hcl`:
  - `mock_provider "azurerm"` with `override_data` for the client config and the pre-existing dev resource group. `command = plan` runs with `env/dev.tfvars` values.
  - Assertions:
    - names and tags of every resource.
    - location `swedencentral`.
    - storage posture (shared key off, OAuth default, no public nested items, HTTPS only, TLS1_2).
    - Flex settings (runtime and version, no always-ready, max instances, memory, user-assigned identity, https_only, TLS 1.2, basic publishing off).
    - app settings (identity-based keys present; no monitoring connection string; no setting name containing `ConnectionString` or `Key`).
    - exactly two role assignments for the backend identity, with the expected role names and storage-account scope.
    - the deploymentpackage container is private.
  - Negative runs use `expect_failures` on variable validations, for example a location other than Sweden Central.
- `infra/bootstrap/tests/bootstrap.tftest.hcl`: state account posture, versioning and soft delete, container names, federated credential issuer, audience and exact subjects, plan identity roles limited to Reader and Blob Data Reader, the deploy identity's RBAC-admin condition naming only the two allowed role definition ids, and the CI identities located in the shared RG.
- Tests run offline with no credentials (`terraform init -backend=false`, then `terraform test`).

### D11. Infra static checks and policy checks

- `infra-static` job (no Azure access), for `infra` and `infra/bootstrap`:
  - `terraform fmt -check -recursive`.
  - `init -backend=false` + `validate`.
  - `terraform test`.
  - tflint with `tflint-ruleset-azurerm` and `azurerm_resource_missing_tags` configured for `project`, `env` and `managed-by`.
  - Trivy `config` at severity HIGH and CRITICAL with exit code 1. Each accepted finding goes in `.trivyignore` with a one-line justification, for example storage public network access (see Security).
  - `policy/forbidden-resources`: a scan of `infra/**/*.tf` that fails on `azurerm_application_insights*`, `azurerm_log_analytics_*`, `azurerm_monitor_diagnostic_setting`, or any `APPLICATIONINSIGHTS_` setting. It names the file and resource.
- `policy/plan-check.ps1` (PowerShell 5.1 and pwsh compatible) reads `terraform show -json` of the live PR plan. It fails when any planned resource:
  - has a location other than `swedencentral` (resources with a location only),
  - lacks a required tag (taggable resources only),
  - has a name outside the naming pattern (top-level resources only; containers, tables, role assignments and federated credentials are exempt, D3), or
  - is a forbidden type.
  It runs in `infra-plan`, which covers anything the per-resource tests do not know about yet.

### D12. CI workflows and required checks

Conventions from `app-shell` apply (D20 there): `ubuntu-latest`, `contents: read` default, SHA-pinned actions, `concurrency` per ref with cancel for PR workflows, and no path filters on required workflows.

| Workflow / job | Trigger | Content | Azure identity | Required check |
|---|---|---|---|---|
| `infra.yml` / `infra-static` | pull_request, push to main | D11 static checks + `terraform test` for both roots | none | Yes |
| `infra.yml` / `infra-plan` | pull_request | OIDC login (plan identity, `id-token: write`), `init` with `env/dev.backend.hcl`, `plan -lock=false -var-file=env/dev.tfvars`, `plan-check.ps1`, post or update one sticky PR comment (marker `<!-- denz-infra-plan -->`, `pull-requests: write`, text plan truncated to fit with a link to the job summary). Fork PRs: Azure steps skipped with a notice in the summary | plan | Yes |
| `backend.yml` / `backend-test` | pull_request, push to main | .NET 10 setup, `dotnet test backend` with an Azurite service container | none | Yes |
| `backend.yml` / `backend-contract` | pull_request, push to main | D9: regenerate and compare, Spectral, oasdiff against `main` (label override), local HTTP smoke | none | Yes |
| `deploy-dev.yml` / `deploy-dev` | push to main with paths `infra/**`, `backend/**`, `.github/workflows/deploy-dev.yml`; manual | `environment: dev` (owner approval, main only); `concurrency: deploy-dev`, `cancel-in-progress: false`. Steps: OIDC login (deploy identity); `plan -var-file=env/dev.tfvars -out` shown in the job summary; `apply` of that plan; publish the backend with the commit SHA; deploy with `Azure/functions-action` in its Flex Consumption mode after `azure/login` (fallback `az functionapp deploy`, see Risks); `smoke-health.ps1` against the Terraform health URL; posture smoke (D13) | deploy | No (post-merge) |
| `backend-nightly.yml` / `backend-coldstart` | schedule (nightly) + manual | anonymous timed `GET /api/health` against `vars.DENZ_DEV_API_BASE_URL` after the overnight idle, failing above 10 s. GitHub's default failed-scheduled-run e-mail alerts the owner | none | No (alerting) |

GitHub configuration, done once with `gh` (no secrets):
- environment `dev` with required reviewer `aronrohden` and a deployment branch policy of `main` only.
- repository variables `AZURE_TENANT_ID`, `AZURE_SUBSCRIPTION_ID`, `AZURE_CLIENT_ID_PLAN` and `DENZ_DEV_API_BASE_URL`.
- environment variable `AZURE_CLIENT_ID_DEPLOY` on `dev`.

`infra-static`, `infra-plan`, `backend-test` and `backend-contract` are added to `main` branch protection once green on the implementing PR, and are listed in testing.md "Required checks now" next to the Android checks.

Alternatives considered:
- A separate plan job on `main` with a saved plan artifact applied after approval would let the owner approve the exact plan. It was rejected because plan files contain full attribute values (including the storage accounts' unused keys) and workflow artifacts of a public repository are downloadable. The owner reviews the PR plan, and the apply job prints its fresh plan before applying.
- Two jobs with `environment: dev` would ask for approval twice, so one job does apply, deploy and smoke.
- Triggering `deploy-dev` on every push to `main` would leave a pending approval after every Android-only merge. `deploy-dev` is not a required check, so the path filter does not conflict with the no-path-filter rule for required workflows.

### D13. Post-deploy smoke and posture checks

`smoke-health.ps1 -BaseUrl <url> [-Expect ok] [-Version <sha>]`:
- Retries `GET /api/health` with backoff for up to 60 s (assumed, covers the cold start and the post-deploy restart). It then requires 200, `storage` `ok` and `version` = SHA.
- Sends 10 warm calls and writes the median to the job summary, failing above 1,000 ms.
- Checks that plain `http://` returns a redirect without a health body.
- Checks that a TLS 1.1-only connection fails (curl `--tls-max 1.1`).
- Checks that `POST` is not served.

The deploy job then checks storage posture live:
- an account-key-signed request to the dev table endpoint is refused. The key is fetched in-job with the deploy identity's Contributor rights and never printed or stored.
- an anonymous GET of the deployment blob is refused.
- a plain-HTTP request to storage is refused.
- a basic-authentication publishing request to the function app's deployment (SCM) endpoint is refused, and the app's FTP and SCM basic-publishing policies read as disabled.
- `az` lists no Application Insights or Log Analytics resources in the two resource groups.

### D14. Developer documentation

- AGENTS.md:
  - installs: .NET 10 SDK, Azure Functions Core Tools v4, Azurite, tflint with the azurerm ruleset, Trivy, Spectral CLI and oasdiff, with Windows install commands (winget or npm where available, assumed). "Not yet installed" is removed for the .NET 10 SDK.
  - commands: `dotnet test backend`; `terraform -chdir=infra fmt -check -recursive`; `terraform -chdir=infra init -backend=false`, `validate` and `test`, and the same three for `infra/bootstrap`; `tflint --chdir=infra --recursive`; `trivy config infra`; `backend/scripts/update-openapi.ps1`; Spectral lint.
  - the owner bootstrap procedure (D4).
  - the rule that agents never approve `dev` environment deployments.
- testing.md: "Required checks now" gains the four new checks.
- The Azurite integration tests start Azurite through `npx azurite --inMemoryPersistence` from the test fixture when nothing listens on the default ports (assumed). `dotnet test backend` then needs no separate terminal. In CI, the service container is already listening.

### D15. Testing approach

| Layer | What | Where |
|---|---|---|
| Backend unit | HealthFunction status mapping (ok, unavailable, probe exception, probe timeout), body shape, `no-store`, version source, no exception detail; factory credential selection and invalid config | `backend-test` |
| Backend integration | TableStorageProbe against Azurite: entity missing means ok, table missing means unavailable, unreachable endpoint means unavailable within the timeout | `backend-test` (Azurite service container / local fixture) |
| Host HTTP smoke | real host + Azurite: route, GET only, unknown route 404 without detail, JSON, 200/503 | `backend-contract` |
| Contract | generated = committed, Spectral, oasdiff | `backend-contract` |
| IaC offline | `terraform test` (mock_provider), tflint, Trivy, forbidden-resource scan, fmt, validate | `infra-static` |
| IaC live plan | plan against Azure + `plan-check.ps1` | `infra-plan` |
| Live smoke | health, HTTPS/TLS, storage posture, basic publishing refused, no monitoring resources | `deploy-dev` |
| Cold start | nightly timed probe | `backend-coldstart` |
| Android independence | no Android code changes; the existing Android required checks (app-shell) stay green, and the app contains no backend URL or HTTP client | `android-quick`, `android-device` |

Spec scenarios that need live Azure and an attacker's view (for example "token from another repository is refused" or "CI cannot modify bootstrap resources") are covered by the federated-credential subject and role assertions in the bootstrap tests. During apply, a one-time manual verification is also recorded in the PR, such as an attempt by the plan identity to create a resource, which must fail (assumed: no automated attack test). "Idle backend runs no instances" is checked once after apply through the free platform instance-count metric after an idle period, and is guarded offline by the no-always-ready assertion.

## Performance

- **Main-thread impact**: none. The Android app does not change and makes no calls to the backend. When `sync` starts calling it, calls run in WorkManager off the main thread, and the UI never waits on them (config.yaml).
- **Expected latency** (dev, from a GitHub-hosted runner):
  - warm `GET /api/health`: at most 1,000 ms median, including the runner's network distance to Sweden Central and a fresh TLS handshake per call. Server time is expected well under 100 ms: one table point read with a 2 s timeout.
  - cold start after scale-to-zero: at most 10 s budget. The expectation for a minimal .NET isolated app at 512 MB is a few seconds (assumed). If the budget is missed, the first lever is instance memory (more CPU) before always-ready instances, which have a running cost and would need a new approval.
- **How measured**: the deploy smoke reports and enforces the warm median. The nightly `backend-coldstart` job measures the first call after overnight idle. Both write numbers to the job summary. No App Insights is used. Free platform metrics (execution count and units in Azure Monitor metrics) are available in the portal for ad-hoc checks.

## Security

- **Secretless**: confirmed, with no exceptions requested.
  - The backend uses its user-assigned managed identity for host storage, deployment storage and table data.
  - CI uses GitHub OIDC federated credentials on user-assigned identities.
  - State uses Entra auth (`use_azuread_auth`).
  - No client secret, certificate, SAS, storage key or connection string is configured anywhere. Repository and environment configuration holds only ids.
  - The health function is anonymous, so no function key is distributed. The platform still generates host keys internally, and they are unused.
  - Azurite's well-known development key is public and local only.
- **Assets**: future user data in `stdenzdevswc` tables (none yet), infrastructure state, the CI identities' rights, the deployment package, and the deployment pipeline itself.
- **Trust boundaries**:
  1. Internet to the function app's HTTPS endpoint, which is public by necessity for a mobile client.
  2. Internet to the storage endpoints: public network, Entra-only authorisation.
  3. GitHub Actions to Azure through OIDC tokens bound to repository plus event (PR) or environment (`dev`).
  4. The owner's workstation to Azure for bootstrap.
  5. Third-party actions and tools in CI (SHA-pinned).
- **Least privilege**: see the D4 role table and D5 RBAC.
  - The PR identity is read-only (Reader + state Blob Data Reader).
  - The deploy identity is scoped to the dev RG and its state container, and its RBAC-admin role is ABAC-limited to two data roles for service principals.
  - The backend identity holds two data roles on one account.
  - The CI identities cannot modify themselves (shared RG).
  - Fork PRs never get OIDC tokens (GitHub does not grant `id-token: write` to fork PRs), and the workflows use `pull_request`, never `pull_request_target`.
- **Approval control**: applies need the `dev` environment approval. Because agents use the owner's GitHub account, an agent could technically approve its own deployment. AGENTS.md forbids it, and the owner approves in the GitHub UI. This is a process control, not a technical one (see Risks).
- **Data in transit**: HTTPS only on the function app and storage, minimum TLS 1.2 everywhere, HTTP redirected (function app) or refused (storage).
- **Data at rest**: Azure Storage service-side encryption with Microsoft-managed keys (default; customer-managed keys would need Key Vault, not needed now). State has versioning and soft delete.
- **Public network posture**: the function app and both storage accounts are reachable from the internet. Private endpoints were rejected on cost (see Cost). Compensating controls: Entra-only auth, no anonymous blobs, HTTPS/TLS 1.2, basic publishing off, and no CORS. Trivy findings for "storage allows public network access" are accepted in `.trivyignore` with this justification.
- **Secrets in state**: the azurerm provider may record the storage accounts' access keys as computed, sensitive attributes. They cannot authenticate because shared-key authorisation is disabled on both accounts. State is readable only by the owner and the CI identities over Entra. This is recorded as accepted, not as an approved secret, because no key is used (assumed). The implementation checks whether the pinned provider skips key retrieval when shared keys are disabled, and the PR states the result.
- **Untrusted inputs**: the only endpoint takes no input. The method and path are matched by the host, and the response never echoes request data. Plan comments in a public PR show resource ids and the tenant and subscription ids. These are identifiers, not credentials (accepted). Sensitive values are redacted by Terraform.
- **Abuse and cost safety**: the anonymous health endpoint costs one execution plus one table transaction per call. Worst-case scale-out is capped by `maximum_instance_count` at 512 MB.
- **Step 0**: the separate security tooling PR adds threat review and broader scanning. Nothing here conflicts with it.

## Cost

**Approval**: the owner (Aron) explicitly **APPROVED** this dev cost estimate (< $1/month) in the product-decisions session, recorded in the decisions brief section 0 on 2026-12-15. No other paid resource is added.

| Resource | SKU / tier | Usage assumptions (dev) | Est. monthly cost (dev) | Pricing source |
|---|---|---|---|---|
| Function app on Flex Consumption (`asp-denz-dev-swc` / `func-denz-dev-swc`) | FC1, on demand, 512 MB, no always-ready | about 1,000 executions/month (smoke runs per merge, nightly probe, manual checks), each billed at the 1 s minimum: about 500 GB-s. Both are inside the monthly free grant. Without the grant: 500 × $0.000026 + 0.001 M × $0.40 ≈ $0.014 | $0.00 (≤ $0.02 if the free grant is used elsewhere in the subscription) | https://azure.microsoft.com/pricing/details/functions/ |
| Storage account dev (`stdenzdevswc`) | StorageV2, Standard LRS, hot | one deployment package (< 100 MB), host blobs (KB), `health` table empty; a few thousand transactions/month | ≈ $0.01–0.05 | https://azure.microsoft.com/pricing/details/storage/tables/ (tables), https://azure.microsoft.com/pricing/details/storage/blobs/ (package) |
| State storage (`stdenzsharedswc`) | StorageV2, Standard LRS, hot, versioning | < 10 MB of state including versions; a few hundred transactions/month | ≈ $0.01 | as above |
| User-assigned identities (3), federated credentials, role assignments, resource groups | n/a | n/a | $0.00 | free |
| Entra External ID | n/a | not created in this change (`sign-in`); free below 50,000 MAU | $0.00 | https://learn.microsoft.com/entra/external-id/external-identities-pricing |
| GitHub Actions and environments | public repository | standard runners and environment protection rules are free for public repositories | $0.00 | GitHub Actions billing docs |
| Outbound data | n/a | KB-sized responses | $0.00 (inside the free egress allowance) | https://azure.microsoft.com/pricing/details/bandwidth/ |
| **Total dev** | | | **< $0.10 expected, < $1 ceiling** | |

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

- [The OpenAPI extension is not approved, or does not support .NET 10 isolated, the ASP.NET Core integration or Flex] → The owner approval task comes before the contract slice. Fallback: a committed, hand-maintained OpenAPI file with a conformance test (via `/opsx-update`). The required check name `backend-contract` stays the same.
- [`Azure/functions-action` cannot deploy to Flex with the OIDC login at apply time] → Use `az functionapp deploy` with the same deploy identity. Either way the deployment goes through the management plane with Entra auth and no publishing credentials.
- [azurerm still needs the `AzureWebJobsStorage = ""` workaround, or Flex attribute names differ in the pinned version] → Follow the provider documentation for the pinned version. The workaround is asserted in tests and removed when it is no longer needed.
- [Plan refresh of a storage account needs data-plane or listKeys access that Reader lacks] → If it does, add Storage Blob/Queue/Table Data Reader for the plan identity on the dev RG in the bootstrap root (read-only, no user data in dev). Only if listKeys is required, use "Reader and Data Access" (keys stay unusable). Record the outcome in the PR.
- [`func-denz-dev-swc` or `stdenzdevswc` is already taken globally] → Names are checked with `az` before the first apply. A collision is resolved by an `/opsx-update` naming exception, never by an ad-hoc suffix.
- [No logs without App Insights make backend failures hard to diagnose] → Health reports storage status. Platform metrics are free. Failures are reproduced locally with Azurite and the host. Exceptions are logged to the host console for local runs. Accepted by the cost constraint.
- [An agent approves its own `dev` deployment through the owner's account] → AGENTS.md rule, approval only in the GitHub UI by the owner, and the dev environment holds no user data. A dedicated bot account would make this technical. It is listed as an open question and not added now.
- [Public PR plan comments expose resource and principal ids] → Identifiers only. Sensitive attributes are redacted. Accepted.
- [Drift between the PR plan the owner reviewed and the plan applied on `main`] → The apply job prints its plan in the summary before applying. Linear history and required checks keep `main` close to the PR head.
- [Flex `maximum_instance_count` lower bound is higher than expected, raising the worst-case cost under abuse] → Use the lowest allowed value. 512 MB keeps the worst case at about $2/hour of sustained attack. Revisit with throttling when `sync` adds authenticated endpoints.
- [The cold-start budget is missed at 512 MB] → Raise memory first (still free-grant-sized at dev volume). Always-ready needs a new cost approval.
- [The bootstrap first-run procedure leaves a local state file] → Override file and state are git-ignored. The procedure ends by deleting the local state after migration, and `git status` is checked.
- [`infra-plan` runs on every PR including Android-only ones] → Accepted, because required workflows must not use path filters. The plan is fast and free.
- Trade-off: the shared storage account for host and data means the backend identity has Blob Data Owner on the account that will hold user tables. Accepted for dev; revisited for prod.

## Migration Plan

Greenfield. Rollout:
1. Implementing PR (branch): adds `infra/`, `backend/`, the workflows and docs. `infra-static`, `backend-test` and `backend-contract` run green with no Azure access.
2. Owner bootstrap: the owner runs the documented first-run bootstrap with his credentials, migrates the bootstrap state, and sets the GitHub variables and the `dev` environment through `gh`. After this, `infra-plan` turns green on the PR with a plan creating the dev resources.
3. Required checks: the four job names are added to `main` branch protection and testing.md.
4. Merge: `deploy-dev` waits for the owner's approval, then applies, deploys and smoke-checks. `DENZ_DEV_API_BASE_URL` is set from the Terraform output, and the nightly probe starts.

Rollback:
- Revert the PR and remove the four required checks.
- The owner destroys the env root locally (`terraform destroy -var-file=env/dev.tfvars` with owner credentials). The bootstrap root is destroyed only by deliberately removing `prevent_destroy`.
- No user data exists, so nothing is lost.

## Open Questions

- Owner approval of `Microsoft.Azure.Functions.Worker.Extensions.OpenApi` (D9). It is needed before the contract slice is implemented. The fallback keeps the specs and check names unchanged.
- A free Azure cost-management budget alert on the subscription (no running cost) would catch runaway spend. It needs an owner e-mail address and is not in the brief, so it is not added.
- A dedicated GitHub bot account for agents would make the approval control technical. This is deferred to the owner.

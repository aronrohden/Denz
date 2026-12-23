# Design

## Context

This is Denz's first backend. The bootstrap was applied once, its state was moved to remote storage under the legacy exception in D4, and dev compute is deployed. The owner no longer has the private local records of that rollout, except the attempt journal that the guarded apply reads, and will not recreate them, so ordinary checks start from the repository and Azure only (D4, D7, D15). `app-shell` supplies the CI conventions in D12. See proposal.md (Why) for motivation and `specs/cloud-infrastructure` for required behaviour.

- **Binding stack** (tech-stack.md, config.yaml): Azure Functions C# .NET 10 isolated on Flex Consumption, Azure Table Storage via `Azure.Data.Tables`, managed identity + RBAC with shared-key access disabled, Terraform >= 1.14 with pinned providers, remote state in Azure Storage with `use_azuread_auth = true`, GitHub Actions with OIDC federation, region `swedencentral` (`swc`), naming `<abbrev>-denz-<env>-<region>` and tags `project`, `env`, `managed-by=terraform`. No Application Insights or Log Analytics.
- **Harness** (testing.md): xUnit + Azurite; OpenAPI committed, Spectral lint, oasdiff breaking-change gate; `terraform fmt -check`, `validate`, tflint (azurerm), Trivy config scan; `terraform test` with `mock_provider`; redacted compute plan via GitHub OIDC posted to the PR. Compute applies run only from `main` with environment approval. Local bootstrap applies follow D4.
- **Facts checked on Microsoft Learn** (2026-12-15): Flex Consumption supports C# isolated on .NET 10. Its deployment package lives in a blob container that can be accessed with a user-assigned identity holding `Storage Blob Data Contributor` (or higher). The host storage connection uses `AzureWebJobsStorage__accountName` with managed identity. On-demand billing is per GB-s of active execution plus executions, with a monthly free grant, a 1,000 ms minimum billable execution, and no free grant for always-ready instances. With the `azurerm` provider, Microsoft documents a workaround that sets `AzureWebJobsStorage` to an empty string until a provider fix is released.
- **Environment**: Windows with PowerShell 7; policy scripts also support Windows PowerShell 5.1. Local tooling is recorded in AGENTS.md. The repository `aronrohden/Denz` is public. `gh` and the agents act as `aronrohden`, also the owner's account.
- **Owner decisions**: dev cost (see Cost), Functions OpenAPI extension (D9), and the 2026-12-21 amendment covering owner authority, verification boundaries, direct bearer publishing and conditional scanner exceptions. The 2026-12-23 amendment makes the bootstrap drift check, protected verification and grant check repeatable from a clean clone, waives two latency probes, keeps 2048 MB and removes the reconciliation, guarded migration, guarded dev initialization, guarded recovery and guarded cleanup procedures. The answers are recorded as P1-P13 under Owner decisions at the end of this document. These decisions authorize no live operation.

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
  owner/                       owner-side checks and guards, applied-bootstrap record, grant baseline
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
| Owner (current signed-in user) | Storage Blob Data Contributor | state account | bootstrap uses the owner's sign-in; the owner can recover state. The role can delete a current blob but not blob versions |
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

**Who runs Terraform**: the owner signs in personally, reviews the private evidence and approves each change. The local agent runs all local Terraform commands, including init, plan, apply, import, state setup, verification, restores and removal of local copies. It handles expected prompts and reports results. No approval requires a terminal command or prompt response from the owner. CI still checks local roots offline only. D12 keeps compute deployment exclusively in protected CI after the owner's GitHub UI approval. These rules also apply separately to each later identity root and environment. No new principal, permission, dependency, secret or paid resource is needed.

**Approval before execution**: require independent security clearance of the exact tooling and procedure before live use. The repeatable read-only checks below are the only exception. The agent presents a private review of one action, expected effects, recovery path and refusal conditions, including the policy-checked saved plan for an apply. Bind the owner's explicit current-conversation approval to one attempt, action, reviewed revision, pinned checkout and root, environment, default workspace, backend, exact state paths, owner, cloud, tenant and subscription. Include the relevant source digest or version, target absence or current version and ETag, and any exact files to create, move or delete. Verify the original instruction and any withdrawal immediately before execution. Approval of a design, cost, prior action or plan preparation never authorizes the next operation.

**Planning and verification**: the agent checks global names before first bootstrap, prepares the approved ignored local override and runs private plans and policy checks (D11 for bootstrap). Read-only inspection gives no authority to register providers, initialize missing state or mutate shared data. Except in the repeatable read-only checks below, keep exclusive access and verify backend metadata without opening an established backend through Terraform for inspection. The environment root reads designated metadata by resource ID, never bootstrap state. The PR plan identity remains read-only; the protected deployment follows D12.

**Private attempt record**: the journal belongs to the guarded apply alone. It claims each plan and approval once, links a plan to the planning run that made it, and records the outcome with the applied revision, lineage and serial read back afterwards. A missing record, an unknown entry or an undiagnosed failed or uncertain attempt blocks the next apply. A legacy success without a revision stays unproven and nothing can supplement it. The repeatable drift check does not read this journal; it uses the committed applied record below, which the guarded apply never accepts as proof.

**Legacy checkout exception (owner decision 2026-12-22, amended 2026-12-23)**: the existing checkout's review, execution and preparation records were never retained, so the applied revision cannot be proven from private records. Evidence recorded at the time: the original journal claim and `succeeded` result for attempt `76dfad62-09cc-471b-a9cb-187566d6235b`; its plan digest matched `foundation-preflight-corrected.tfplan`; the plan's embedded sources matched `729d77c` apart from the removed `backend_override.tf`. The owner chose a plain one-time migration over new tooling: copy the local state to a private backup, run one owner-approved `terraform init -migrate-state` in that checkout, verify the remote blob's lineage and serial, then initialize empty dev state with a plain `terraform init`. The remote bootstrap state was at lineage `77f19748-67f4-fc10-84dc-e07c63bc0e46`, serial 33, Terraform 1.14.9, with no active lease on 2026-12-23.

This exception is the accepted evidence for the first apply, migration and dev initialization. No private receipt exists or is expected for them. The no-change result comes from the repeatable drift check below, never from a native remote plan. The local backup need not be retained. Owner decision P4 (2026-12-23): any state or plan file still left from the old checkout is removed by a plain owner-approved deletion after a clean verdict: list the exact paths without opening them, get approval for that list, delete, confirm they are gone. This one deletion needs no separate clearance and covers those files only. Accepted residual risk: "unchanged since apply" rests on consistency with the reviewed sources and live Azure, not a retained digest, and recovery rests on the versioned remote state, not a local copy.

**The guarded apply and the legacy journal**: the journal holds one success with no revision and no receipt. Verified on 2026-12-23 by reading the real record: it holds only the header, one local claim for attempt `76dfad62-09cc-471b-a9cb-187566d6235b` and `result succeeded`. That entry neither blocks nor authorizes an apply. An apply to the established remote state still needs native planning provenance, which is disabled (see native remote saved-plan creation below), so **no such apply can run today**. The guard does not block the local first-bootstrap path, which state setup below uses. For this foundation it would plan to create resources that already exist, so it must never be prepared or approved while the foundation exists. The first later guarded apply records its own revision and ends the legacy situation.

Owner decision P5 (2026-12-23): a safe native planning procedure must be designed in a separate change before the first change that needs a bootstrap apply (`sync` adds tables there). Until then the versioned remote state is the recovery source, through the one-off restore below.

**Repeatable bootstrap drift check**: one command checks established remote bootstrap state from any clean clone of the repository, under the owner's sign-in. It is the `Bootstrap` mode of `infra/owner/verify.ps1` and uses that script's exit codes: `0` clean, `2` drift, `1` incomplete. It needs no journal, receipt, clearance record, exclusivity attestation, prepared checkout or retained copy, and no owner approval, because it changes nothing. Use it for sign-off of the migrated state, for convergence after deployment and inside protected verification (D7). It shares the isolated planning and policy code with protected verification.

The **applied record** `infra/owner/bootstrap-applied.json` is committed and holds three non-secret values:

| Field | Meaning | First value |
|---|---|---|
| `revision` | commit on `main` whose `infra/bootstrap` tree equals the applied one | `31025ebaf98791c4de2b052eb23538ce393283fdb493b9e5cde912f2fbe525aa` |
| `lineage` | expected state lineage | `77f19748-67f4-fc10-84dc-e07c63bc0e46` |
| `minimumSerial` | serial read back after that apply, or after a later verified restore | `33` |

The applied commit `729d77c` is reachable only from the unmerged branch `origin/azure-foundation`, so a fresh clone could lose it. `main` has the squash merge `31025eb`, and both commits have the identical `infra/bootstrap` tree `6825758a87095ee660bb8aef92b0161791e10f9620521509e8de3bb9c1854328`. After every bootstrap apply a PR updates the record. GitHub requires green checks but no second approval on `main`, and agents use the owner's account, so review is a process rule here, not a technical one. Agents therefore ask the owner to confirm the exact change in the conversation before merging any change to this record or to the grant baseline (D15). Because both files live under `infra/`, a merge queues a `deploy-dev` run, which the owner may approve or reject as usual (D7).

1. **Preconditions**: a Windows shell without authentication, Terraform or Git overrides, and a clean clone, freshly fetched, whose checked-out commit is on `origin/main`. Read the record from that commit and validate its exact shape. Require the recorded revision to be present and an ancestor of `origin/main` too, so that only reviewed code runs with the owner's credentials. Never fall back to another revision. Verify the owner's tenant, subscription and user sign-in. The committed files do not say which user is the Denz owner (the grant baseline holds only digests of two subscription Owners), so this step cannot recognise another user of the same tenant and subscription. That user is stopped in step 2: at state capture if Azure refuses the read, otherwise at state identity, because the captured grants name a different owner. Both come before the temporary directory and any Terraform run.
2. **Capture**: with Entra and GET/HEAD requests only, read the current state blob, its version ID and ETag, its version listing and its lease state. Bound the size, then validate the shape, the exact lineage, a serial at or above the minimum, and the expected resource, grant and output inventory. A missing, zero-byte or leased blob stops the check. Nothing is ever created. State reads use the read-only request limits of the owner tooling, so code enforces GET and HEAD on this one blob.
3. **Isolation**: create a new owner-only temporary directory outside the clone. Export the bootstrap sources and provider lock of the recorded revision from Git objects, not from the working tree. Replace the backend with an explicit local backend holding the captured bytes. Initialize with read-only provider locks and verify the effective local backend and default workspace.
4. **Plan and policy**: plan with refresh enabled using D2's read-only provider operations, then apply the D11 policy from the clone to the exported plan, for both no-op and drift results.
5. **Freshness**: read the current blob's version ID and ETag immediately before planning, immediately after planning (even if it failed) and after policy. Both must equal the captured pair each time. Never accept a historical version as proof.
6. **Result**: report clean, drift or incomplete. A refresh difference counts as drift unless it is an update whose only differences are null against an empty list, which Azure returns for unset lists ([PR 47](https://github.com/aronrohden/Denz/pull/47)); planned changes always count. Drift names only the affected resource addresses, which are already public in the repository. Incomplete names one stage from a fixed list: checkout, applied record, sign-in, state capture, state identity, source export, initialization, planning, freshness, policy or temporary files. Raw errors, state, plan content and identifiers are never printed. If the serial is above the recorded minimum, add a note that the record may be out of date; the verdict does not change.
7. **Temporary files**: delete the directory on every exit, including failures and timeouts. If deletion fails, report incomplete and print the local path so the owner can remove it. A process killed from outside can leave a directory behind. The runbook names its fixed prefix so the owner can find and delete it.

D11 needs Terraform's JSON export, which needs a plan file. That file exists only inside the temporary directory, is bound to the temporary local backend, is never reported and is deleted in the same run. No guarded apply path accepts it (saved-plan apply below). Owner decision P6 (2026-12-23): accepted as the closest achievable form of "never produces an appliable plan".

**Protection dropped from this check and from protected verification**:

| Dropped input | Protection lost | Why this is acceptable |
|---|---|---|
| Journal and migration receipt | Proof of which exact attempt and plan was applied, and that the state is byte-identical to a receipt | The verdict compares live Azure with reviewed code. A wrong recorded revision either shows as drift or has the same configuration. Lineage, minimum serial and full inventory still have to match. Changing the record takes a PR with green checks and the owner's confirmation. Unlike a Terraform change it has no further gate, so a wrongly confirmed record is only caught by the comparison itself. Not detected: a state rewrite at a higher serial that leaves the resources and inventory consistent, apart from the newer-serial note |
| Per-use clearance | Independent sign-off of the exact tooling revision before each run | The check is read-only. Its code gets the slice 8 security review, later changes arrive by PR, and the clean-clone rule catches accidental local edits. It cannot stop deliberate tampering, because an edited script could skip it. The guarded apply and every one-off state operation keep clearance |
| Exclusivity attestation | A declared absence of other writers | Any write to the state blob changes its version ID and ETag, which are checked three times. A resource changed during refresh is corrected by the next run |
| Block on unresolved operations | A failed or uncertain guarded apply no longer stops this check, so it can report clean while one is open | A clean verdict never resolves such an attempt. The next guarded apply still blocks on it, and sign-off still requires its reviewed diagnosis. No operation was open on 2026-12-23 |
| Inspection authority | Owner permission before bootstrap state is read. An agent can now place a short-lived copy on this machine without asking | The owner's sign-in could already read it. The copy is owner-only, never printed and deleted in the same run, and storage keys are disabled |
| Retained-copy inventory | Assurance that local recovery copies exist and are intact | The copies no longer exist. The versioned remote state is the recovery source, and the `StateStorage` check verifies its versioning and retention |

The owner accepted these losses on 2026-12-23 (P3), including that an agent may read bootstrap state into a short-lived private copy without approval for each run. No identity, role, network rule or approval for a change to Azure is weakened.

**Alternatives considered**: repairing the journal with a new legacy entry keeps a machine-local dependency and lets a record be written after the fact. A scheduled CI check needs a CI identity that can read bootstrap state, which D4 forbids. Recording the applied revision as a Git tag is as readable but is not reviewed in a PR and has no place for lineage and serial.

**Evidence and limitation**: on 2026-12-22 disposable local Terraform 1.14.9 planning distinguished no changes from drift and left the snapshot bytes identical in both cases. The first live run reported false drift on the five custom role definitions, because Azure's refresh returned empty lists where state holds null; [PR 47](https://github.com/aronrohden/Denz/pull/47) fixed that (step 6 above). The later run on 2026-12-23 was clean, and the state's version ID, ETag, lease and length were identical before and after it (task 6.9). Real drift, stale evidence and failures were not exercised live; they rest on the offline fixtures in D15.

**Native remote saved-plan creation**: Terraform 1.14.9 [opens the state manager before applying the plan lock setting](https://github.com/hashicorp/terraform/blob/v1.14.9/internal/backend/local/backend_local.go#L43-L55). The [Azure backend](https://github.com/hashicorp/terraform/blob/v1.14.9/internal/backend/remote-state/azure/backend_state.go#L105-L151) can then lease and persist empty state if the blob is missing or zero-byte. A preflight, `-lock=false` and a later ETag check cannot prevent this write. Keep native remote plan creation disabled until a separately reviewed and independently cleared procedure demonstrates prevention throughout backend access, including disappearance or truncation after preflight. Validate the exact established target and require distinct one-attempt owner approval before any write-capable operation including a lease. A lease approval never permits initialization. Preserve normal locking for writes. The snapshot experiment provides no clearance for this path.

**Saved-plan apply**: resolve the exact native plan from the reviewed clean checkout using an explicit working directory. Match its digest, embedded sources, locks and prior state to the reviewed file and verified target. Check policy against that file's current export. A first bootstrap uses the verified local override; later applies use the established remote backend. Require verified provenance from the matching native planning procedure. Reject inspection plans even if moved, renamed, policy-checked or presented with approval. A matching filename, digest or local backend type alone cannot prove first-bootstrap provenance. Refuse missing, changed, stale or unverifiable inputs. Never substitute a freshly generated plan. An import through a reviewed plan must be explicitly included in that approval. A standalone state import needs its own approval. No apply authorizes subsequent state operations.

**One attempt**: serialize guarded applies across checkouts and claim the unique owner approval before the first side effect. Check exclusive access to the checkout, profile and state, including exclusion of CI and other writers. Keep native state locking. Refuse simultaneous attempts, conflicting or unverifiable history and replay after interruption. The record cannot grant consent. Keep raw plans, state, credentials, prompts and diagnostics private. Publish a bounded redacted action summary and outcome only. The legacy exception and the plain operations below (setup, restore, removal of copies) are not claimed in this record; each has its own approval in the conversation and a sanitized entry in `infra/verification.md`.

**Removed state procedures (owner decisions P7, P9 and P10, 2026-12-23)**: prepared-source reconciliation, guarded first-use migration, guarded dev initialization, guarded bootstrap recovery and guarded bootstrap cleanup are removed with their code, fixtures, documentation and verification rows. So is the generic start function for recovery and cleanup in `operation-guard.ps1`, which nothing calls. All were tested offline and never run live. The first three have no remaining use here, because the migration and dev initialization were done once by plain commands. The last two could not run before a guarded remote apply, which native planning still blocks.

With them go their attempt-record entries, authority types and prompt handling, the applied-source proof and journal-based snapshot entry, the inspection source records, the external-copy inventory, the first-use and extended recovery listings, the request that could write state bytes, the old migrated-state checks, and the retired migration and dev-state modes of `verify.ps1`. The real attempt record holds none of the removed entry types (verified 2026-12-23, see above). A record that did would be refused as unknown, which blocks the guarded apply and does not skip the entry.

**What removing the recovery and cleanup guards gives up**: code no longer binds a restore to the last proven apply, enforces the conditional write and the rollback copy, or records the outcome. Code no longer checks the inventory of the restored state before the write. Code no longer searches for stray copies or rechecks each file while deleting. The steps below replace this with an exact review, one approval, a conditional write and a clean drift check, all carried out by the agent. No approval, role, versioning or retention setting is weakened, and no owner tool can write or delete state content any more, except Terraform during an approved apply. Code enforces that: the shared request function refuses every method except GET and HEAD on the state containers, apart from the lease requests on a disposable `owner-proof-*` blob.

**What remains and what it protects**:

| Part | Protects | Needed by |
|---|---|---|
| Guarded apply with local state, and its planning entry (`bootstrap local plan`) | Only the exact reviewed and policy-checked plan runs, once, from a clean reviewed checkout, under the right owner and target, with state unchanged since the review. Snapshot and foreign plans are refused | First bootstrap in state setup below |
| Guarded apply to remote state, and the native remote planning entry that always refuses | The same for later applies, but nothing can pass today. The refusal keeps Terraform from opening and initializing established state | The native planning change (P5). Kept by owner decision P12 |
| Attempt record | A plan or approval cannot be reused after a restart or from another checkout, two attempts cannot overlap, and a failed or uncertain attempt blocks the next one. It cannot grant consent | Guarded apply |
| Applied revision, lineage and serial in that record | No code reads them any more. They are the source for the applied-record PR after each apply | Applied record |
| Readback after an apply, including the check of local copies, moved out of the reconciliation script | "Succeeded" means the state advanced with the full expected inventory, not only exit code 0. The digest it added for a later migration goes | Guarded apply |
| Clearance, exclusivity, shell and private-path checks | Only the cleared tooling revision runs, without overrides, links or readable private files | Guarded apply |
| Isolated planning without the journal and source record it needs today, strict version listing, read-only request limits | A drift check cannot open the real backend, miss a changed state or send a write | Repeatable checks (D4, D7) |
| Function that writes and removes the exact `backend_override.tf`, called directly from the runbook | The local backend for a first bootstrap is exactly the reviewed one | State setup |
| `Recovery` mode of `verify.ps1` and the lock check | Proof on a disposable blob that earlier versions are readable (read-only), and that a second lock is refused (takes and releases one lease). Unrelated to the removed recovery guard | Task 6.10 |
| `bootstrap remote verification` planning entry, and the `PrepareLocal` and `Lock` modes of `verify.ps1` | The first is a read-only capture that gives no drift verdict; the repeatable check covers its purpose. The two modes refuse before any sign-in or Terraform call, so an old command cannot do anything | Kept by owner decision P11. The first uses only code that stays; just its check for unresolved migration entries goes, because such entries no longer exist |

**State setup for a new or rebuilt environment**: this applies only when the state never existed, or the owner confirms in the conversation that the environment and its state account were deliberately removed. If the state account still exists, its blob versions exist too, and the work continues from the established state. It is a short runbook procedure without its own tooling. The same steps apply to the first state of a later identity root or of prod.

1. For the bootstrap, first run the guarded first-bootstrap apply with local state. It creates the state account.
2. Confirm by authenticated read that the target blob is absent and has no versions, deleted versions or snapshots. Anything found means the state is established: stop and use the one-off restore if it is damaged. A missing established state is never replaced this way.
3. For the bootstrap, copy the local state to a private backup outside the checkout. Confirm that neither the backend configuration nor the shell enables automatic blob snapshots. With the owner's approval for one attempt, delete the exact `backend_override.tf`, because Terraform keeps using local state while it exists. Then run one `terraform init -migrate-state` and answer only the expected question about copying to the empty destination.
4. Verify the remote default workspace, lineage, inventory and released lease. The remote serial must be at least the local one; Terraform normally advances it by one when the destination was initialized first.
5. Update the applied record by PR, then run the repeatable drift check and require clean. Then remove the local copies as described below.
6. For any other root, run one approved plain `terraform init` from an empty root that holds only the backend. Verify a valid, versioned, empty state before CI may read it.
7. After any failure, interruption or unexpected prompt, stop, keep both sides and diagnose. Never retry, overwrite, delete or unlock without new approval.

Before Terraform asks for confirmation, its [Azure backend](https://github.com/hashicorp/terraform/blob/v1.14.9/internal/backend/remote-state/azure/client.go#L168-L209) can create a zero-byte blob, take a lease and [persist an empty state](https://github.com/hashicorp/terraform/blob/v1.14.9/internal/backend/remote-state/azure/backend_state.go#L105-L151). The approval must name those writes. Owner decision P8 (2026-12-23): accepted that, compared with the removed tooling, the agent checks absence, the prompt and the result, and no code enforces them, and that no attempt record or receipt is kept for the setup itself.

**Established dev state**: a verified, versioned state with no resources is valid; a zero-byte blob is not. A missing or zero-byte established blob requires diagnosis and a separately approved restore. If no version and no verified backup is left, stop: never initialize a new state over existing resources. Rebuilding the state by importing them needs its own reviewed change. Owner approval of a compute deployment does not authorize initialization, recovery or manual unlock. D12 records the accepted risk that a protected run could meet lost or truncated state.

**After a failure**: on refusal, failure or uncertain completion, stop, preserve all copies and the attempt record, and diagnose privately using actual local and remote evidence. Block ordinary work until the result is reconciled. A further attempt requires fresh review and approval, including a new saved plan for an apply. Never infer authority from a failed operation or automatically retry, overwrite, unlock or delete anything. A failed or uncertain guarded apply stays in the attempt record; the next apply must cite its reviewed diagnosis.

**One-off restore of bootstrap or dev state (owner decisions P9 and P10, 2026-12-23)**: no tool restores state. The state storage is the source: overwritten versions stay until they are deleted, and deleted blobs, versions and containers stay recoverable for 30 days. The runbook holds these steps. State setup and removal of local copies are cleared once with the runbook in the slice 8 security review; a restore also needs independent clearance of its exact commands each time.

1. **Diagnose**: stop other writers, including CI. Read the current blob, its lease and its version history with the owner's sign-in. An active lease stops the restore; with its own approval the agent releases the blob lease directly. For bootstrap state, compare with the applied record and resolve what any unfinished apply did.
2. **Choose the source**: one exact retained version, or a verified backup, that is valid and has a known serial and resource inventory. Take the newest intact version from before the loss. Never take an empty state that a later `init` wrote, even if it is the newest version. The expected lineage is the one in the applied record, or for dev the lineage of the last version before the loss. Restoring state does not roll back Azure resources, so a source may lack resources created since. A bootstrap source must have the full expected inventory; otherwise stop until native planning exists (P5). For dev, missing resources are imported through a reviewed change and never created again.
3. **Copy**: with the owner's permission, save the source and any surviving destination, including a zero-byte one, to private files outside the checkout and verify their digests.
4. **Clear and approve**: a reviewer separate from the author clears the exact commands. The owner then reviews the diagnosis, those commands, the source and its digest, the expected serial, the current destination version and ETag or its confirmed absence, and the way back. The approval covers one attempt.
5. **Write once**: write those exact bytes under the owner's sign-in, on condition that the destination ETag is unchanged or the blob is still absent. Never use `terraform state push`, `terraform init` or `terraform force-unlock` for this, because they open the backend, and never delete a version.
6. **Read back**: require a new current version with the approved bytes, lineage and serial, no lease, and all earlier versions still present.
7. **Check**: for bootstrap state run the repeatable drift check and require clean. If the restored serial is below `minimumSerial`, first lower that value to the exact restored serial by a PR that the owner confirms and that cites the restore; until it merges the check reports incomplete. The merge queues a `deploy-dev` run, which must not be approved before the restore is signed off. For dev state require clean protected verification (D7). In both cases confirm that the current version is still the restored one.
8. **Stop on anything else**: drift, an incomplete check, an interruption or a changed destination blocks sign-off and rollout. Keep the copies and start again at step 1 with new approval. Record the sanitized result.

There is one exception to steps 7 and 8. If dev state was lost in a failed deployment, protected verification stays incomplete until a later deployment succeeds. After a matching readback, and if nothing else is wrong, the owner may approve one deployment once the read-only PR plan explains every difference and creates nothing that already exists. Clean protected verification after that deployment signs off the restore; the current version is then the one that deployment wrote.

Lowering `minimumSerial` accepts any state with the right lineage and inventory at or above that serial, not only the restored bytes. The readback in step 6 and the version check in step 7 cover the restore itself. The next apply raises the value again.

**Removing local copies**: after a clean check, list every local state, backup, plan and export file, including copies outside the checkout, with its path and digest. The owner approves that exact list. Recheck each digest just before deletion, delete a restore's rollback copy last, and confirm that every listed file is gone. A changed file or a failed deletion stops the removal; continuing needs a fresh list and approval. The attempt record and backend metadata stay. Remote state and its versions are never removed this way. The legacy exception above lists its files without opening them, so it has no digests. The repeatable checks delete their own files and leave nothing to list.

### D5. Dev resources and handoff between roots

Owner bootstrap:

- `id-denz-dev-swc`: user-assigned identity for the backend. A user-assigned identity was chosen over system-assigned, because its client id is known before the app exists. Role assignments and app settings can then be created without a dependency cycle, and the identity survives an app recreate.
- `stdenzdevswc`: StorageV2, Standard_LRS. It has the same posture as the state account, without versioning and without `prevent_destroy` (dev data is disposable, assumed). Public network access stays enabled with default `Allow`, because Flex without VNet integration and the GitHub runners must reach it. Entra-only authorisation is the control (see Security).
- Container `deploymentpackage` (private) and table `health`, both created through the management plane. CI then needs no data-plane role on the dev account.
Dev compute root:

- `asp-denz-dev-swc`: `azurerm_service_plan`, SKU `FC1`.
- `func-denz-dev-swc`: [ARM `Microsoft.Web/sites` Flex configuration](https://learn.microsoft.com/azure/azure-functions/functions-infrastructure-as-code?pivots=flex-consumption-plan) via AzAPI:
  - runtime `dotnet-isolated` `10.0`.
  - `instanceMemoryMB` = 2048 (1 vCPU), Microsoft's [recommended default size](https://learn.microsoft.com/azure/azure-functions/flex-consumption-plan#instance-sizes), raised from 512 MB (0.25 vCPU) on owner decision 2026-12-22. Evidence: `AverageMemoryWorkingSet` on `func-denz-dev-swc` sat at 450–502 MB of the 512 MB instance (up to about 94%), while 5 of 12 fresh-connection `/api/health` requests got no response within 30 s (TCP and TLS completed in under 0.33 s; the delay is time to first byte), and run 51122216934 failed at the deploy health step. Memory pressure was tested as a hypothesis and is **not supported**: free platform diagnostics on 2026-12-22 showed the stalls continuing at 2048 MB with memory at about 21%. The owner decided on 2026-12-23 to keep 2048 MB. No always-ready instances, no new resources and no secrets.
   - `functionAppConfig.scaleAndConcurrency.maximumInstanceCount` = 3, raised from 1 (the [documented minimum per scale group](https://learn.microsoft.com/azure/azure-functions/event-driven-scaling#limit-scale-out)) on owner decision 2026-12-22, no always-ready instances. Only HTTP triggers here. Evidence (free platform diagnostics via the `Microsoft.Web/sites/detectors` API, 2026-12-22): the Health function logged 134 successful and 0 failed executions, while the front-end request log showed a median of 78–484 ms but a 90th percentile of about 60,000 ms in 11 of 15 five-minute windows, with `ClientTimeout` entries. The stalls also hit routes that never run our code (unknown route, OpenAPI) and continued at 2048 MB with memory at about 21%. Two public Microsoft Q&A reports describe the same pattern on Flex Consumption with a maximum of one instance and no always-ready instances (requests held about 60 s before dispatch). Hypothesis: the one-instance cap causes front-end waits during instance start, stop or recycle. Result (2026-12-23): supported, provisionally; the measurements are in task 7.2. The owner waived the hosted-runner probe and the 10-minute repeat, so one quiet sample may miss stalls that cluster after restarts. A cap of three leaves room for a replacement instance while another stops or recycles, and still bounds concurrency.
  - deployment storage `blobContainer` at `<blob endpoint>deploymentpackage`, with `UserAssignedIdentity` authentication and the backend identity.
  - identity `UserAssigned` (the backend identity only).
  - `httpsOnly=true`, site and SCM minimum TLS 1.2, HTTP/2 on, no CORS origins, client certificates off.
   - explicit `basicPublishingCredentialsPolicies/scm` and `/ftp` child resources with `allow=false`. Manage ordinary site configuration through the readable web configuration resource where the site GET omits it. Give each setting a single Terraform writer.
   - `ignore_casing = true` on the whole site resource ([PR 48](https://github.com/aronrohden/Denz/pull/48)), because Azure returns the plan ID with `serverfarms` and Terraform builds it with `serverFarms`, which updated the app on every plan. See the drift boundary in D7 for what this hides.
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

**Drift boundary**: ARM GET can omit settings. The read-only plan checks desired settings and refreshes readable compute fields. It cannot certify omitted values. Because of `ignore_casing` (D5), no plan shows a value in the site's request body that differs only in letter case, whether it is drift or an intended change. The comparison below checks app settings case-sensitively, but not the other fields of the site resource. It takes its expected values from the plan, so it detects live case drift but not an intended case-only change that the plan suppressed. Such a change is not deployed and needs another way to force the update. The web configuration and publishing policies are separate resources without this option. After each deployment and before subsequent approvals, the agent runs a local automated check against the last applied revision's expected map using the owner's personal Entra access to the app settings endpoint only. Derive expectations from the reviewed Terraform configuration and verified IDs; compare in memory, reject missing, unexpected, duplicated or changed entries and report categories only. Also check ordinary site fields omitted from refresh. Never put the live map in Terraform state, files, logs or PRs. Unknown revision or unreadable configuration blocks sign-off.

Before approval compare against the last successfully applied revision, never the incoming revision. Confirmed drift blocks unrelated approvals. Permit only a reviewed corrective change through the responsible root under normal controls. For hidden settings resubmit the complete configuration through Terraform. Require a fresh clean D4 drift check, clean dev plan and comparison against the successfully applied corrective revision for sign-off. Bootstrap correction stays blocked while safe native plan creation is unavailable. Never repair through the portal.

**Protected verification** runs from any clean clone in the `Protected` mode of `infra/owner/verify.ps1`. Its only inputs are the deployed revision and its workflow run ID, both public. It confirms that the run is the latest successful apply on `main`. A newer run that is still waiting, or that was rejected, cancelled or expired before any step ran, does not count as an apply. A newer run whose apply started without verified success makes the check incomplete. On 2026-12-23 the live check stayed clean after a rejected run; the other cases rest on offline fixtures. It then exports that revision's dev root from Git instead of using a prepared checkout, and runs a fresh D4 bootstrap drift check and an isolated dev plan. The dev plan follows the same version and ETag, policy, reporting and temporary-file rules. It then compares the protected settings in memory. A correction review takes a candidate revision instead of a second checkout. The candidate must also be on `main`: the merged correction waits at the `dev` approval while it is reviewed, so no unmerged code runs with the owner's credentials. Between the applied and the candidate revision only `infra/*.tf` may change among the paths that `deploy-dev` acts on. Changes to `infra/owner/**` and Markdown files are ignored, as is everything outside those paths, so an unrelated Android or documentation merge does not block the review. As for D4, it uses no journal, receipt, clearance, exclusivity or retained-copy input, and it approves nothing.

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
| `YamlDotNet` 18.1.2 | direct reference that overrides the OpenAPI extension's transitive dependency (it asks for 12.0.1). Fixes [GHSA-r5w3-c3gf-w53h](https://github.com/advisories/GHSA-r5w3-c3gf-w53h) (high, stack exhaustion, affects versions below 18.1.2). Our code does not use it directly. Remove it once the extension itself requires a fixed version | **approved by the owner 2026-12-23** |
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
- `policy/plan-check.ps1` (PowerShell 5.1 and pwsh compatible) reads `terraform show -json` of PR, approved compute and owner bootstrap plans privately. Check both native and snapshot bootstrap plans, including no-op results. Policy success never makes a snapshot plan eligible for apply. Reject malformed, errored or incomplete input, unknown required fields and invalid resource addresses. Inspect nested modules, unchanged resources and AzAPI types and settings. Fail when a desired resource:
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
| `deploy-dev.yml` / `deploy-dev` | push to main with paths `infra/**`, `backend/**`, `.github/workflows/deploy-dev.yml`; manual | Protected `dev`, exact main ref, concurrency `deploy-dev` without cancelling a running deployment. OIDC, validate, fresh locked plan with dev inputs, D11 policy and safe summary, apply that same private plan, publish the exact SHA, D13 checks | deploy | No (post-merge) |
| `backend-nightly.yml` / `backend-coldstart` | schedule (nightly) + manual | anonymous timed `GET /api/health` against `vars.DENZ_DEV_API_BASE_URL` after the overnight idle, failing on a non-200 response or no response within 60 s; time written to the job summary. GitHub's default failed-scheduled-run e-mail alerts the owner | none | No (alerting) |

GitHub configuration, done once with `gh` (no secrets):
- environment `dev` with required reviewer `aronrohden`, administrator bypass disabled, branch `main` only and no tags. Allow the owner to review their own runs; agents never approve.
- repository variables `AZURE_TENANT_ID`, `AZURE_SUBSCRIPTION_ID`, `AZURE_CLIENT_ID_PLAN` and `DENZ_DEV_API_BASE_URL`.
- environment variable `AZURE_CLIENT_ID_DEPLOY` on `dev`.

`infra-static`, `infra-plan`, `backend-test` and `backend-contract` are added to `main` branch protection once green on the implementing PR, and are listed in testing.md "Required checks now" next to the Android checks.

**Workflow boundaries**: use `pull_request`, never privileged execution of fork code. Scope `id-token: write` to sign-in jobs and `pull-requests: write` to comment publication. Validate event repository, actor and author; no token request or privileged step on skipped runs. Keep private plans and JSON in restricted temporary files, clean on all exits and never upload. Filter every command including init, validate, output, build deployment diagnostics and stderr. Publish only bounded counts, allowlisted actions, safe resource addresses with instance keys removed and fixed failure categories. Reject malformed input, escape markup, disable debug traces and credential-bearing CLI logs. Never dump responses, maps or tokens.

**Protected deployment**: deployment runs only from `main` after the owner's approval of the `dev` environment in the GitHub UI. The job-level `if` skips any other ref before the environment is evaluated. Another branch can change its own copy of the workflow, so the environment's `main`-only rule refuses it independently. The job's first step checks the ref once more. All three come before the Azure sign-in. The first two were seen live on 2026-12-23: a non-`main` dispatch was skipped ([run 51325392385](https://github.com/aronrohden/Denz/actions/runs/51325392385)), and a temporary branch without the `if` was refused by the environment before any step ([run 51334125200](https://github.com/aronrohden/Denz/actions/runs/51334125200)). The deployment uses Terraform's native locking on the versioned dev state (deleted data stays recoverable for 30 days) and applies only the saved plan that passed D11 in that run; a snapshot or inspection plan is never applied. Deployment approval does not authorize state recovery or manual unlock. Owner decision (2026-12-22): the earlier closed gate and its separate state safeguard were dropped. Terraform's `init` can initialize an absent or zero-byte blob, but for a single-owner dev environment versioning, locking, owner approval and the D11 saved plan are sufficient. Accepted residual risk: if dev state is lost or truncated during a run, the run fails or plans creates against existing resources, and recovery comes from the retained versions under separate approval.

**Publishing**: after a successful apply check the exact subscription, group, app, Flex SKU and both disabled publishing policies before upload. Resolve the SCM host from trusted ARM metadata for that site, validate the Azure HTTPS origin and forbid redirects. POST the already-built ZIP directly to [Flex `/api/publish`](https://learn.microsoft.com/azure/azure-functions/deployment-zip-push?pivots=flex-consumption-plan) with a short-lived Entra bearer token in memory, no remote build. Use only same-origin deployment status for that upload with a bounded timeout. Fail on ambiguous status, conflict, partial success or unexpected origin. Require D13's independent SHA check. Never fetch a key or fall back to Basic. The [Functions action](https://github.com/Azure/functions-action/blob/c5060b3b8bb1ebbcb531abd00c822ecbaa8ea656/lib/appservice-rest/Utilities/AzureAppServiceUtility.js#L86-L101) requests publishing credentials; [CLI 2.93.0](https://github.com/Azure/azure-cli/blob/azure-cli-2.93.0/src/azure-cli/azure/cli/command_modules/appservice/custom.py#L840-L883) uses a bearer upload but then requests the host master key. Neither wrapper meets the end-to-end rule.

Alternatives considered:
- Public saved-plan artifacts risk exposing full attributes. Approval covers the reviewed revision and PR summary. Re-plan inside the protected job and apply exactly the checked plan.
- Two jobs with `environment: dev` would ask for approval twice, so one job does apply, deploy and smoke.
- Triggering `deploy-dev` on every push to `main` would leave a pending approval after every Android-only merge. `deploy-dev` is not a required check, so the path filter does not conflict with the no-path-filter rule for required workflows.

### D13. Post-deploy smoke and posture checks

`smoke-health.ps1 -BaseUrl <url> [-Expect ok] [-Version <sha>]`:
- Retries `GET /api/health` with backoff for up to 180 s, each request limited to 30 s (assumed; covers the cold start, the post-deploy restart and the intermittent timeouts in the Performance section). It requires 200, `storage` `ok` and `version` = SHA, and fails with the last result if none arrives in the window.
- Then sends 10 more calls (30 s limit each) and writes the median, maximum and count of timed-out or failed calls to the job summary. This is a measurement only; it never fails the check.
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
  - installs: .NET 10 SDK, Azure Functions Core Tools v4, Azurite, tflint with the azurerm ruleset, Trivy, Spectral CLI and oasdiff, with Windows install steps: winget for the .NET SDK, npm for Azurite and Spectral, and pinned release archives checked by SHA-256 for the rest. "Not yet installed" is removed for the .NET 10 SDK.
  - backend commands: `dotnet test backend`; `pwsh -File backend/scripts/update-openapi.ps1`; `spectral lint --ruleset backend/.spectral.yaml --fail-severity warn backend/openapi/denz-api.json`.
  - infrastructure commands: `terraform -chdir=infra fmt -check -recursive`, which covers both roots, then `init -backend=false -input=false -lockfile=readonly`, `validate` and `test` for each of `infra` and `infra/bootstrap`. AGENTS.md refers to `infra/README.md` for the TFLint, Trivy, policy and simulated workflow commands.
   - the D4 agent procedure and owner approval examples for each local operation, with the same duties, stop conditions and recovery guidance in `infra/owner/README.md` and `docs/foundation/testing.md`. Distinguish the repeatable read-only checks, separately gated native plan creation and approval of the exact saved plan for apply. Describe how to update the applied record after an apply and the grant baseline after an intended change.
  - the rule that agents never approve `dev` environment deployments.
- `infra/README.md` holds the full offline list for both roots:
  - TFLint runs once per root with the shared configuration, not with `--recursive`, because only the environment root takes the dev variable file: `tflint --chdir=infra --init`, `tflint --chdir=infra --config "$PWD/infra/.tflint.hcl" '--var-file=env/dev.tfvars'` and `tflint --chdir=infra/bootstrap --config "$PWD/infra/.tflint.hcl"`.
  - Trivy runs twice: `trivy config --misconfig-scanners terraform --severity HIGH,CRITICAL --exit-code 1 --skip-dirs '**/.terraform' --tf-vars infra/env/dev.tfvars infra`, and the repository scan `trivy fs` with `trivy.yaml` (D11).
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
| IaC live plan | readable dev drift, protected map comparison and D4 bootstrap drift check; no-op after apply and publish once deployment is cleared | `infra-plan`, cleared protected deployment and local agent under owner sign-in |
| Live smoke | health, HTTPS/TLS, storage policy, publishing controls, hidden routes, monitoring inventory | `deploy-dev` for dev; local agent under owner sign-in for shared and protected checks |
| Cold start | nightly timed probe | `backend-coldstart` |
| Android independence | no Android code changes; the existing Android required checks (app-shell) stay green, and the app contains no backend URL or HTTP client | `android-quick`, `android-device` |

Map every scenario to an automated assertion before checking its task. These process scenarios have no code to test and are recorded as manual checks instead: the one-time legacy migration, the plain dev initialization, removal of leftover legacy files, first-time state setup (including its stop on existing state), a restore and its refusals, removal of local copies, the applied-record update, the grant-inventory update, and that the agent itself stops when an approval is missing for a change to established state or when Terraform asks an unexpected question. Tests still cover what code enforces around them: the format and refusal of both committed files, the drift check on missing, zero-byte, leased or low-serial state and after a lowered minimum, refusal of a native plan on missing or empty state, the refusal of owner requests that would write or delete state content, and the timeout and interruption of a guarded apply. Task 6.10 rehearses the restore steps once on disposable state. The owner accepted this deviation from the testing rule for state setup (P8) and for restores and removal of local copies (P13). Negative authorization tests evaluate permitted action/scope pairs and mismatched federation claims offline; owner verification compares live effective permissions, including inheritance, without retrieving credentials. Verify state lock contention and recovery on disposable state under separate authorization. Cleaning up a proof blob deletes only the current blob: the owner's role cannot delete its versions (D4), and no lifecycle rule removes them. The 2026-12-23 rehearsal therefore left four synthetic versions without resources in `tfstate-dev`. State hygiene checks count them as expected residue. The same limit protects the versions of real state. Inspect state and plan fields privately for unexpected credential material; report presence only. Any detected secret blocks release and triggers owner incident handling. Do not attempt destructive negative tests on live resources.

For the repeatable D4 check combine disposable pinned-CLI no-op and drift plans with simulated authenticated storage reads. Drive the real command from a disposable clean clone with a synthetic applied record and no journal, receipt or retained copy. Assert that the effective backend is local, refresh is enabled, storage receives only GET and HEAD, no remote Terraform backend is opened, and policy runs on both outcomes. Vary version ID and ETag independently at each of the three boundaries, including a historical version still readable after replacement. Cover wrong lineage, low serial, a lowered minimum after a restore, the newer-serial note, an unclean clone, a wrong or missing sign-in, a malformed, missing or uncommitted record, a revision or checked-out commit that is absent or not on `main`, missing, zero-byte, leased and unverifiable state, failed initialization, failed or incomplete plans and policy refusal. Assert the named stage, output without private values, removal of the temporary directory after every outcome, and the incomplete result with its path when removal fails. Run Protected with the same setup and no private inputs. Require live evidence for the migrated state (6.9) and after deployment (7.3). Keep the fixtures of the guarded apply, including its local success case, and add: the legacy journal, a valid applied record that changes nothing, an undiagnosed attempt that still blocks after a clean verdict, and a record with a removed or otherwise unknown entry. Send byte and text bodies and `DELETE` to both state containers through the owner request function and require refusal. Assert that the removed procedures and `verify.ps1` modes are no longer accepted. Retain the independent grant and protected-setting checks.

For protected deployment, exercise the workflow offline: refusal on other refs and tags before sign-in, the approval wait, serialization, D11 policy refusal, application of the same saved plan, refusal of a non-run plan, partial-apply handling with preserved state and no upload, and redacted diagnostics. Run destructive cases only on disposable state; no live deployment or authorization is implied by a fixture.

The agent also enumerates assignments for **all principals** at both groups and every managed child scope under the owner's sign-in. Compare direct grants and custom role definitions with the D4 inventory and inherited access with the committed baseline below. Follow pagination. Extra, missing or changed grants block ordinary approval even with an empty Terraform plan. A failed or incomplete read at subscription scope or below is inconclusive. Never automatically adopt or revoke an unexpected grant.

**Parent-scope grant baseline**: the baseline is a committed file, `infra/owner/parent-grants.json`, so the check runs from any clean clone.

- **Content (owner decision P2, 2026-12-23)**: one entry per inherited grant with the role, the principal type and a SHA-256 digest of the UTF-8 text `<tenant ID>/<object ID>` in lowercase. No names, addresses or object IDs. Object IDs are random, so a digest cannot be reversed by guessing; someone who already knows an ID could confirm it. That is acceptable in this public repository. The first version holds the two current subscription Owners, both users, confirmed by the owner (task 8.8).
- **Review**: a preview option of the `Grants` mode prints the live inherited grants with display names on the owner's private terminal, together with the proposed file content. The owner confirms the names and the file is committed by PR. The `Grants` and package checks need a clean clone on `main`, as in D4. The preview is exempt because it runs before the baseline is merged. It is read-only and runs only from tooling that passed the security review. An intended grant change follows the same path.
- **Comparison**: the baseline admits only user grants at subscription scope with a role pinned in code. A missing, extra or changed entry is a discrepancy, and so is any inherited group, service principal or grant from a higher scope, including the tenant root `/`. A missing, malformed or uncommitted baseline is incomplete, and live grants are never adopted in its place. No inherited group exists, so group membership resolution is removed. This is stricter than before.
- **Management groups (owner decision P1, 2026-12-23)**: the owner's account is denied `Microsoft.Management/managementGroups/read`. Azure documents the [`atScope()` filter](https://learn.microsoft.com/rest/api/authorization/role-assignments/list-for-scope) as returning assignments at or above the scope, so grants inherited from a management group are expected in the subscription listing. The documentation does not say whether that listing is reduced for a caller without management-group read. The check always prints one fixed limitation, "Management group and tenant root scopes were not read directly; inherited grants are those Azure lists at subscription scope", and can still pass. Reports list it under Outstanding verification.

Alternatives considered: committing object IDs exposes personal identifiers in a public repository. Committing only role, type and count misses one user being swapped for another. Keeping a private file repeats the problem this amendment removes. Granting the owner management-group read adds a standing privilege above the subscription for little evidence.

Use controlled mutations for readable and protected drift, failure handling and stale or missing deployment status. After approved rollout verify both no-op plans, state hygiene, actual bearer deployment and effective permissions. No offline result substitutes for live evidence. Verify idle scale using the free [InstanceCount metric](https://learn.microsoft.com/azure/azure-functions/monitor-functions-reference) after idle; missing samples are inconclusive. A scheduled first request measures latency but alone cannot prove prior scale-to-zero.

## Performance

- **Main-thread impact**: none. The Android app does not change and makes no calls to the backend. When `sync` starts calling it, calls run in WorkManager off the main thread, and the UI never waits on them (config.yaml).
- **Latency is reported, not gated**: backend health is not on a user-facing path. The app is offline-first and syncs in the background, so backend latency never blocks the UI. The gates check reachability only (dev, from a GitHub-hosted runner):
  - after deployment: 200 with `storage` `ok` and the exact SHA within a 180 s retry window, 30 s per request (assumed). The ten-call median, maximum and timeout count are reported. The health table query keeps its 2 s failure deadline.
  - first call after scale-to-zero: 200 within a 60 s reachability deadline (assumed); the time is reported.
- **Accepted deviation** (owner decision 2026-12-22): the earlier budget was a warm median of at most 1,000 ms and a cold start of at most 10 s. Run 51116766378 on `main` measured the deployed `/api/health` at 0.6 s to 15.7 s with 5 of 12 requests timing out at the 20 s limit, and the nightly probe fails above 10 s. The gates are relaxed to reachability rather than met by adding capacity: no new resources or cost (no always-ready instances, no App Insights). The later 2048 MB instance-memory change and three-instance scale cap (D5) are separately approved diagnostic steps, not a return to the earlier latency budget.
- **Diagnosis**: the timeouts are a reliability issue, not only latency, and the one-instance scale cap is the provisional cause. Confirm it stays resolved before `sync` depends on the backend. Any lever with a running cost (instance memory, instance count, always-ready instances) needs a new owner approval. The first lever, instance memory at 2048 MB (owner approved 2026-12-22), is **not supported**: platform diagnostics on 2026-12-22 still showed a front-end P90 of about 60 s in 11 of 15 five-minute windows at 2048 MB with memory at about 21%, and the stalls also hit routes that run no app code. The owner decided on 2026-12-23 to keep 2048 MB. The second lever, raising the HTTP scale cap from one to three instances (owner approved 2026-12-22, see D5 and Cost), is **supported, provisionally**: local probes and the detector counts after the deployment showed no stalls (task 7.2). The owner waived the hosted-runner probe and the 10-minute repeat on 2026-12-23. The nightly probe and the deploy latency report keep watching for a return of the stalls.
- **How measured**: the deploy smoke reports the ten-call latency and gates only on reachability. The nightly `backend-coldstart` job measures the first call after overnight idle against the 60 s deadline. Both write numbers to the job summary. No App Insights is used. Free platform metrics (execution count and units in Azure Monitor metrics) and the free `Microsoft.Web/sites/detectors` diagnostics (front-end request log) are available for ad-hoc checks.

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
- **Local state operations**: trust only reviewed tooling and pinned inputs. Bound and validate approval fields, state sizes and shapes, and histories. The guarded apply gives Terraform no input; the one expected prompt of plain state setup is a manual runbook control (P8). Keep recovery copies and records in private access-controlled local storage outside shared logs and artifacts. Exercise malformed, oversized, redirected and linked inputs, competing writers, replay, interrupted applies and stale versions. Assert refusal, redaction and preservation of recoverable bytes. A restore and the removal of local copies are manual: a wrong source, an overwritten newer state or a deleted last copy is prevented by the exact review, the conditional write, the private copies and the clean check in D4, with versioning as the fallback. Check that clearance covers the exact procedure and tooling used; shared sign-in alone proves neither clearance nor exclusivity.
- **Snapshot isolation and plan provenance**: treat authenticated state and private inspection files as untrusted sensitive inputs. Enforce owner-only access, direct paths, bounded reads, exact target and digest checks and removal in the same run. Test cross-target substitution, linked files, diagnostic redaction and copied or renamed inspection plans presented to both apply paths. Simulate loss or truncation after preflight and assert no unsafe native backend open, even with lease approval. Independently review the prevention mechanism before enabling any native remote planning; a successful snapshot check cannot clear it.
- **Established dev state at the CI boundary**: the deploy identity can recreate state during backend access. Accepted for dev: state is versioned with 30-day recovery of deleted data, writes hold Terraform's native lock, the owner approves each run in the GitHub UI and only the D11-checked saved plan is applied. Recovery from versions needs separate approval. No alternate credential or write path is introduced.
- **Historical evidence**: a substituted plan or incomplete journal could let an unreviewed or repeated apply through. Apply D4's private path, size, shape, ownership, clearance and exclusivity controls to all retained inputs and appended records. The D15 unknown-entry and interrupted-history cases must reject ambiguous links and disclose no private values. Store only verification metadata in the durable history. Existing owner permissions and tooling suffice; no new service, credential or cost.
- **Repeatable checks (2026-12-23)**: the bootstrap, protected and grant checks trust the repository and Azure instead of private records. D4 lists each dropped protection and why that is acceptable. Threats, mitigations and tests:
  - A changed applied record, grant baseline or script hides drift: changes reach `main` only by PR with the owner's confirmation, and an unclean clone or a checked-out commit outside `origin/main` is refused. Tests: uncommitted record, malformed record, unmerged checkout.
  - Unreviewed Terraform code runs with the owner's credentials: the recorded revision and any correction candidate must be ancestors of `origin/main` and are exported from Git objects. Tests: recorded revision and candidate not on `main`.
  - State or a plan is left on disk: owner-only temporary directory, deleted on every exit, a failed deletion reported. Tests: removal after each outcome and on failure.
  - Output leaks values: fixed verdicts and stage names, and resource addresses only. Test: synthetic sensitive errors at each stage.
  - The check changes state: only GET and HEAD to storage, local backend, no remote lock. Protected also sends the read-only POST that lists app settings. Tests: request and backend assertions.
  - The repository exposes identifiers: lineage and serial reveal nothing usable, and the baseline holds one-way digests only.
- **Data in transit**: HTTPS only on the function app and storage, minimum TLS 1.2 everywhere, HTTP redirected (function app) or refused (storage).
- **Data at rest**: Azure Storage service-side encryption with Microsoft-managed keys (default; customer-managed keys would need Key Vault, not needed now). State has versioning and soft delete.
- **Public network posture**: public Azure endpoints are required for hosted runners and Flex without private networking. D10–D13 test storage Entra-only access, private blobs, HTTPS/TLS, disabled publishing credentials, no CORS and the limits of any D11 exception. Anonymous health is intentionally public. Per-user authorization is not applicable: there are no user records or user endpoints.
- **Secret exposure**: prevent key reads with D2/D4, restrict state and logs per D12 and verify state field presence privately per D15. Test synthetic sensitive errors at every workflow stage, temporary-file cleanup, no raw artifacts and denial of credential operations. Do not treat disabled keys as safe state values.
- **Untrusted inputs**: host limits and routes bound request processing. Ignore query, body and headers for storage selection. Host tests cover malformed, oversized, replayed and unsupported requests, unknown routes, hidden documentation and safe failure bodies. Factory tests reject invalid identity modes, IDs and origins. Policy and workflow fixtures reject malformed plans, unknown fields, malicious instance keys, misleading refs, wrong token contexts, untrusted destinations and redirects.
- **Abuse and failure**: one bounded read per health request, scale cap of three instances, no mutable request input. Verify timeout, sustained request behaviour at expected dev load, duplicate deployments, lock contention, stale SHA and failed apply with no upload. No user data is logged. The cap limits concurrency to three instances; it does not cap transactions or cost. Raising it from one triples the worst-case concurrent capacity an abusive caller can trigger; on-demand billing is per execution, so cost follows request volume, not the cap.
- **Supply chain**: use the D8 dependencies only, verify locked graphs and provider checksums, pin actions by SHA and verify tool downloads. Include the generated worker graph in scans and test incompatible locks. Require Trivy on every PR, on pushes to `main` and weekly (blocks on high and critical findings that have a fix), dependency review on PRs (blocks on high and critical) and CodeQL Actions/C# with a build. Dependabot alerts are on in the repository settings, but Dependabot opens no pull requests: [PR 38](https://github.com/aronrohden/Denz/pull/38) removed `.github/dependabot.yml` at the owner's request (2026-12-22), and security update PRs are off. Dependencies are updated by hand, with lockfiles regenerated in the same PR. Residual risk: nothing proposes an update, so someone has to act on an alert or a failed weekly scan, and it is not verified that any of these controls reports advisories for Terraform providers. The Dependabot conditions in `infra.yml` stay, because the spec requires them. Until pinned Kotlin is supported, retain Detekt, Lint, Trivy and dependency review; enable Java/Kotlin when supported. Independent review records each mitigation, assertion, severity, disposition and remaining uncertainty before PR and merge.

## Cost

**Approval**: the owner (Aron) explicitly **APPROVED** this dev cost estimate (< $1/month) in the product-decisions session, recorded in the decisions brief section 0 on 2026-12-15. No other paid resource is added. **Amendment 2026-12-22**: the owner approved raising dev instance memory from 512 MB to 2048 MB as still under the existing < $1/month dev approval. No new approval threshold and no new paid resource. **Amendment 2026-12-22 (scale cap)**: the owner confirmed raising the dev HTTP scale cap from one to three instances as still under the existing < $1/month dev approval: on demand is billed per execution, so expected usage is unchanged, and three concurrent instances occur only under load.

| Resource | SKU / tier | Usage assumptions (dev) | Est. monthly cost (dev) | Pricing source |
|---|---|---|---|---|
| Function app on Flex Consumption (`asp-denz-dev-swc` / `func-denz-dev-swc`) | FC1, on demand, 2048 MB, no always-ready, maximum three instances | about 1,000 executions/month (smoke runs per merge, nightly probe, manual checks), each billed at the 1 s minimum: about 2,000 GB-s at 2 GB (versus 500 GB-s at 512 MB). Both are still inside the monthly free grant (100,000 GB-s). Without the grant: 2,000 × $0.000026 + 0.001 M × $0.40 ≈ $0.05. The three-instance cap does not change this: on demand is billed per execution, so the same ~2,000 GB-s/month stays inside the free grant; up to three concurrent instances run only under load, still under the < $1/month approval | $0.00 (≈ $0.05 if the free grant is used elsewhere in the subscription) | https://azure.microsoft.com/pricing/details/functions/ (Azure Functions pricing page; Sweden Central rates not yet checked) |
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

- [CI could delegate access, or publishing could fall back to credentials (earlier High findings)] → Closed: the owner's bootstrap root holds all grants (D4) and publishing uses a direct bearer upload only (D12). The security reviews recorded in `infra/verification.md` left no open High or Critical. Any new one still blocks a PR, bootstrap or deployment.
- [Azure permissions or ARM shape differ from the reviewed design] → Verify schema offline, then capture safe live error codes under owner authorization. Stop on missing operations, unstable plans or credential requirements. Never grant broad roles or silence drift to pass.
- [Hidden settings drift between owner checks] → D7 comparison before approval and after deployment; explicitly disclose the PR coverage gap. Verify actual deployment status and public health independently. Stop if upload cannot be correlated or requires host keys.
- [`func-denz-dev-swc` or `stdenzdevswc` is already taken globally] → Names are checked with `az` before the first apply. A collision is resolved by an `/opsx-update` naming exception, never by an ad-hoc suffix.
- [No logs without App Insights make backend failures hard to diagnose] → Health reports storage status. Platform metrics are free. Failures are reproduced locally with Azurite and the host. Exceptions are logged to the host console for local runs. Accepted by the cost constraint.
- [An agent approves its own `dev` deployment through the owner's account] → AGENTS.md rule, approval only in the GitHub UI by the owner, and the dev environment holds no user data. A dedicated bot account would make this technical. It is listed as an open question and not added now.
- [PR plan differs from the approved job's fresh plan] → D12 checks both, publishes safe action summaries and applies only the protected job's own saved plan. Approval is for the revision, not a byte-identical PR plan.
- [Established dev state disappears or is truncated during a deployment] → The run fails or plans creates against existing resources and uploads nothing. Recover from the retained blob versions under separate owner approval.
- [Scale cap affects latency or usage exceeds the estimate] → Dev runs 2048 MB on demand with a three-instance cap and no always-ready instances (owner approved 2026-12-22; cost unchanged at about $0.05/month without the free grant, because on demand is billed per execution). Up to three concurrent instances run only under load. Any further increase in size, instances or always-ready capacity needs a new owner approval.
- [Intermittent health timeouts return (seen in runs 51116766378 and 51122216934 and in platform diagnostics on 2026-12-22, see D5)] → The one-instance cap is the provisional cause and memory pressure is not supported (task 7.2). The hosted-runner and 10-minute repeat probes were waived by the owner on 2026-12-23, so stalls that cluster after restarts could still be missed. The reachability gate with retries tolerates them, and every deploy and nightly run reports latency and timeouts. Any fix that adds cost needs owner approval.
- [Local state or inspection copies remain after verification] → The repeatable checks delete their own files. Copies from state setup or a restore, and plans and exports from a guarded apply, are removed from an owner-approved exact list (D4). Leftovers of the legacy checkout follow the D4 legacy exception. `git status` alone cannot account for ignored or external files.
- [The applied record is wrong or stale] → A wrong revision shows as drift unless its configuration is identical. A newer serial prints a note. The record changes only by PR with the owner's confirmation, and the runbook makes that PR part of every bootstrap apply.
- [Bootstrap state cannot be changed today, because native remote planning is disabled] → Accepted until a separate change solves it before `sync` (P5).
- [State setup, restores and removal of local copies have no guard of their own] → They are rare, separately reviewed and approved, keep private copies, write only on condition and end in a clean drift check. A mistake leaves the earlier versions in place (P8, P9, P10, P13).
- [A grant inherited from a management group is not visible to the owner] → The grant check discloses that this scope was not read directly (P1).
- [`infra-plan` runs on every PR including Android-only ones] → Accepted, because required workflows must not use path filters. The plan is fast and free.
- Trade-off: the shared storage account for host and data means the backend identity has Blob Data Owner on the account that will hold user tables. Accepted for dev; revisited for prod.

## Migration Plan

Greenfield. Rollout:
1. Resolve the security findings and independently review fixes on the branch before publishing. Run offline checks for both roots and the backend. Obtain separate authorization for shared changes. Verify GitHub protections before enabling federation.
2. Under D4 the agent prepares the private plan, executes the separately approved bootstrap once, then sets up remote state under distinct approvals (D4, state setup). The first rollout did this under the D4 legacy exception. Verify it with the repeatable drift check from a clean clone. Never replay bootstrap, preparation or migration. Verify actual permissions, both state targets and hygiene. With separate authorization configure identifiers, exercise eligible and skipped PR checks, then add required checks once green. Confirm the full independent security review including hosted scans before merge.
3. Before merge test the exact ref guard and the D12 protected deploy offline, inspect the environment rules and require independent security review. [Manual dispatch requires the workflow on the default branch](https://docs.github.com/en/actions/reference/workflows-and-actions/events-that-trigger-workflows#workflow_dispatch). After merge, with owner authorization exercise refusal from a non-main ref containing the workflow, confirm no sign-in and record actual environment evidence. Reject a separate pending main run to test rejection.
4. The owner approves a main deployment in the UI. Verify compute, publish, smoke, owner checks, a clean dev plan and a fresh clean D4 bootstrap drift check, all from a clean clone. Set `DENZ_DEV_API_BASE_URL` from the verified output. Record idle, warm and cold evidence and refresh the security review before archive.

Rollback:
- Reject pending deployments and fix forward or revert through a checked PR and approved deployment. Preserve state and inspect a fresh plan after partial failure. Do not retry a failed publish or apply without its actual cause.
- State is restored only by the one-off operation in D4. Any other destructive recovery requires separate owner approval, retained definitions, verified backups and an owner-reviewed Terraform plan. Retire compute before its identity or storage. Keep state protected and preserve required checks; no automatic teardown or branch-protection changes.

## Open Questions

- A free Azure cost-management budget alert on the subscription (no running cost) would catch runaway spend. It needs an owner e-mail address and is not in the brief, so it is not added.
- A dedicated GitHub bot account for agents would make the approval control technical. This is deferred to the owner.

## Owner decisions (2026-12-23 amendment)
- **P1, approved**: the grant check may pass with a disclosed limitation while management groups cannot be read (D15, grant scenarios).
- **P2, approved**: the grant baseline is committed as role, principal type and one-way digest (D15).
- **P3, accepted**: the protections listed as dropped in D4 are acceptable for the read-only checks, including agents reading bootstrap state into a short-lived private copy without approval for each run, with the owner confirming each change to the two committed files before merge.
- **P4, approved**: leftover local files of the legacy checkout are removed by one plain owner-approved deletion (D4, task 6.15).
- **P5, approved**: the native planning procedure is designed in a separate change before `sync` (D4). Its other half, that recovery and cleanup keep refusing on the legacy journal, is replaced by P9.
- **P6, approved**: the temporary plan file needed for the D11 policy is acceptable because it is deleted in the same run and no guarded apply path accepts it (D4).
- **P7, changed by the owner**: the reconciliation, guarded first-use migration and guarded dev initialization procedures are removed now, in this change, instead of in a later amendment (D4, task 8.5).
- **P8, approved**: first-time state setup for a rebuilt or new environment is the plain runbook procedure in D4, with manual evidence, no attempt record and a plain approved deletion of the local copies.
- **P9, changed by the owner**: guarded bootstrap recovery and cleanup are removed now, in this change. Lost or damaged bootstrap state is restored by a separately reviewed, owner-approved one-off operation (D4, task 8.5).
- **P10, approved**: lost or truncated dev state is restored the same way, and the unused generic operation helper is removed (D4, task 8.5).
- **P11, not approved**: the `bootstrap remote verification` entry and the `PrepareLocal` and `Lock` modes of `verify.ps1` stay as they are (D4, task 8.5).
- **P12, approved**: the remote half of the guarded apply and the native remote planning entry that always refuses stay, for the native planning change (D4).
- **P13, approved**: restores and removal of local copies rely on manual evidence instead of automated tests. Task 6.10 rehearses a restore on disposable state, and tests prove that the owner tooling refuses to write or delete state (D15).

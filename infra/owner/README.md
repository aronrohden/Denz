# Azure foundation owner runbook

Run the offline commands in `AGENTS.md` without Azure or GitHub sign-in. Use PowerShell 7.4+ for owner tooling. Begin live work only after the independent security review clears it and the owner separately authorizes the rollout steps in tasks 6.9–6.10. Take approvals in the GitHub UI personally. Run the owner commands in a private terminal without trace, debug, transcripts, CI, or redirection of live responses to files. Keep Terraform/ARM authentication and execution overrides unset. Exit `0` means the requested check passed; `1` means incomplete; `2` means confirmed discrepancy. Do not include plans, state, diagnostics, tokens, or settings in PRs. Share the fixed result categories only.

## GitHub environment and identifiers

In `aronrohden/Denz` (owner ID `16116105`, repository ID `1496371755`), create Actions environment `dev` using the owner account. Set its only required reviewer to `aronrohden`. Allow that reviewer to approve their own runs. Disable administrator bypass. Under selected deployment branches and tags, add one **branch** rule `main`; add no tag rule, including for a tag named `main`. The deployment workflow uses both this gate and the exact `refs/heads/main` check before Azure sign-in. The plan identity uses the immutable repository subject with `pull_request`; the deployment identity uses the immutable subject with `environment:dev`. It can manage dev compute, attach the designated backend identity, publish, and write and lease dev state; it cannot administer the foundation or grant access.

There must be no repository or `dev` Actions secrets. Initially use `-BeforeIdentifiers`, which requires both sets of variables to be empty. After bootstrap, use the verified bootstrap outputs `plan_client_id` and `deploy_client_id` to set `AZURE_CLIENT_ID_PLAN` as a repository variable and `AZURE_CLIENT_ID_DEPLOY` **only** on the `dev` environment. Set repository variables `AZURE_TENANT_ID` and `AZURE_SUBSCRIPTION_ID` to the verified context below. Verify those identifiers with `-BeforeDeployment`. After deployment, set `DENZ_DEV_API_BASE_URL` to the verified Azure HTTPS origin (no trailing slash, path, query, or token). Run `GitHub` without a phase flag for final verification: the URL must exactly match the hostname read from the deployed ARM site. Required status-check changes are separately authorized under 6.11.

The documented environment REST response may omit the administrator-bypass toggle. If it is absent, on the signed-in `dev` environment settings page inspect the actual checkbox and export only its control evidence to a private JSON file, with the origin, settings path, label, type, and checked state. For example, in the browser's developer console while on that page:

```javascript
const label = 'Allow administrators to bypass configured protection rules';
const matches = [...document.querySelectorAll('label')].filter(item => item.textContent.trim() === label);
if (matches.length !== 1 || matches[0].control?.type !== 'checkbox') throw Error('Bypass control unavailable');
copy(JSON.stringify({ origin: location.origin, path: location.pathname, label: matches[0].textContent.trim(),
  type: matches[0].control.type, checked: matches[0].control.checked }));
```

Save the copied bytes locally (no full HTML, headers, or cookies). The verifier matches the UI URL to the REST environment ID and rejects absent, ambiguous, mistargeted or enabled controls. If GitHub changes its settings markup and the control cannot be identified, verification is incomplete. Repeat the UI observation when checking protection; do not reuse an old snapshot.

```powershell
pwsh -NoProfile -File infra/owner/verify.ps1 GitHub -BeforeIdentifiers -BypassEvidence $bypassEvidencePath
pwsh -NoProfile -File infra/owner/verify.ps1 GitHub -BeforeDeployment -BypassEvidence $bypassEvidencePath
pwsh -NoProfile -File infra/owner/verify.ps1 GitHub -BypassEvidence $bypassEvidencePath
```

## Local Terraform authority

Shared sign-in and the local attempt journal cannot establish owner consent or exclude unrelated writers. Before each live operation, independently verify the owner's current instruction and that unrelated writers are excluded from the local and remote scope. Maintain that exclusion through final readback.

The owner personally signs in, privately reviews the proposed operation and recovery path, and explicitly authorizes one attempt at each state-changing action in the current conversation. The local agent runs Terraform, answers only the expected prompts and verifies results. The owner can give or withdraw approval without running a command or answering a prompt. For example: “I approve one bootstrap apply of the exact native plan and execution context we just reviewed, under this attempt UUID.” That approval covers only that saved-plan apply; migration, initialization, leases, recovery and cleanup each need their own approval.

Independently clear the exact procedure and tooling revision before using it. Start a fresh private `pwsh -NoProfile` shell, dot-source the cleared `infra/owner/local-apply.ps1` by absolute path, and keep the tooling checkout unchanged. The entry point binds the loaded scripts and policy files to that revision. If the checkout revision changes or a dependency is replaced, stop and load the reviewed revision in a fresh shell. Verify the original owner instruction and any withdrawal before execution. The reviewed context includes the pinned checkout, revision, root, environment, `default` workspace, backend, owner, public cloud, tenant and subscription, exact source and destination, and the source digest, reviewed target version and ETag or confirmed absence, and exact file inventory as applicable. Verify exclusive access to the tooling and Terraform checkouts, profile and state, including exclusion of CI and other writers. Use the same private attempt record across operations and checkouts. It records claims and outcomes; it cannot supply owner consent. On failure or uncertainty preserve the evidence and stop. Reconcile the actual result privately before any newly reviewed and authorized attempt.

### First bootstrap and state migration

1. The owner selects the `rohdenfamily.onmicrosoft.com` Azure context in the reviewed subscription. Before the first bootstrap, the agent verifies the required provider registrations (`Microsoft.Storage`, `Microsoft.ManagedIdentity`, `Microsoft.Web`), absence of both resource groups and all three available global names. Any registration needs separate approval. Resolve a collision through `/opsx-update`.
2. The agent prepares and initializes the explicit local backend under the cleared procedure for the ignored `backend_override.tf`. Preserve the already prepared checkout and its successful apply record; do not replay either step. The local planning entry below needs the recognized override and initialized default workspace. Review and approve the exact resulting plan separately before apply. Wait for grant propagation after apply.
3. Establish the applied source from a verified local apply outcome or [reconcile the legacy prepared checkout](#prepared-bootstrap-source-reconciliation). Keep the checkout and all copies intact. Source verification does not authorize migration.
4. Use the [guarded first-use migration](#guarded-first-use-bootstrap-migration) after independent task 4.15 clearance and a separate one-attempt owner approval. Require the verified current destination at exactly the source serial plus one and a fresh clean D11 check before accepting migration.
5. Use [guarded first-use dev initialization](#guarded-first-use-dev-initialization) under separate clearance and one-attempt authority. Require a verified empty state and durable receipt before CI may read the target. A missing established blob requires separate recovery.

The old `verify.ps1` preparation, migration verification, cleanup, initialization and lease modes refuse before transport or Terraform. Use the operation-specific entry point only after its tooling is available and independently cleared. In particular, do not run Terraform in the already prepared checkout to try these procedures out.

### Prepared bootstrap source reconciliation

Use `Invoke-BootstrapProvenanceReconciliation` from the cleared `local-apply.ps1` only after independent clearance of `bootstrap provenance reconciliation`. Verify custody of the original evidence privately. The helper accepts the following original machine-readable evidence through a `Files` map of distinct canonical absolute paths. If the retained evidence lacks an independently verifiable link, or its format cannot be verified by the cleared tooling, report incomplete verification and preserve it. Do not write new records to stand in for contemporaneous records.

| `Files` key | Required evidence |
|---|---|
| `Review` | `Attempt`, `Context`, SHA-256 `ExportDigest`, and `ReviewedAt` |
| `Execution` | `Attempt`, `Context`, `StartedAt`, `ExitedAt`, numeric `ExitCode`, `ReadbackDigest`, `Lineage`, and numeric `Serial` |
| `Preparation` | `Attempt`, `Context`, `PreparedAt`, `PrimaryDigest`, `MetadataDigest`, `WorkspaceDigest`, `Override` (`present` or `removed`), `BackupDigest`, and `ExternalCopies` (absolute path to SHA-256) |
| `Export` | The originally reviewed Terraform plan JSON export |

`Attempt` is the original claimed apply UUID. Each evidence record's `Context` identifies the exact checkout, root, applied Git revision, `shared/dev` environment, `default` workspace, `local` backend, owner, cloud, tenant and subscription. Its `Source` and `SourceEvidence` are the retained executed plan's absolute path and SHA-256; its `Target` and `TargetEvidence` are the local primary path and `absent` before first apply. Timestamps use round-trip ISO 8601 (`o`); the review precedes the claim, execution falls within the recorded claim and result, and preparation follows the result. Only use `absent` for verified absence of a workspace selection file or local backup. Verify the inventory of retained external copies even when empty.

For the reconciliation call, copy that reviewed context and set `Target` to the existing canonical attempt journal path, `TargetEvidence` to the SHA-256 of its original bytes and `FileInventoryDigest` to `(Read-BootstrapReconciliationRecords $retainedFiles).Digest` from the independently reviewed files. Keep all values private. Use the same procedure name, tooling revision, context and conversation in the clearance and exclusivity attestations. Before recording, omit `-Approval` and use the private evidence reference to review the proposed binding. Preview leaves the journal unchanged. Pass `-Approval` only for a separate explicit current-conversation instruction to record that exact binding, with its own lowercase UUID. The agent checks the owner instruction and any withdrawal, then runs:

```powershell
$binding = $null
Invoke-BootstrapProvenanceReconciliation -Context $reconciliationContext -Files $retainedFiles `
    -Clearance $reconciliationClearance -Exclusivity $reconciliationExclusivity -CurrentConversation $currentConversation `
    -Approval $recordingApproval -Evidence ([ref]$binding)
```

Before appending, the helper requires room for both the claim and the binding in the locked journal. After restart use the same independently verified context (including the **original history** digest) and records, omitting `-Approval`. The helper revalidates the appended binding and original history without replaying the approval. A changed record, changed prepared state, competing writer or incomplete append stops verification. Keep all copies for diagnosis. A verified binding establishes the original applied revision for the prepared source; it neither authorizes migration nor establishes a clean remote snapshot result.

### Guarded first-use bootstrap migration

Use `Invoke-BootstrapMigration` from the cleared `local-apply.ps1`. After grant propagation, verify first use of the exact bootstrap key from the original rollout history and authenticate as the reviewed owner. Keep the checkout, Azure CLI profile and key exclusive, including exclusion of CI and other writers, through the durable readback. The helper requires an authenticated `BlobNotFound` and complete empty history, validates the pinned Entra backend with automatic blob snapshots disabled, and checks the applied revision, local backend, `default` workspace, primary and retained copies. An established or uninspectable target requires separate diagnosis.

Use the operation context from [Local Terraform authority](#local-terraform-authority) with `Backend = 'local'`, `Environment = 'shared/dev'`, `Source` the canonical bootstrap `terraform.tfstate`, `SourceEvidence` its exact SHA-256, `Target = 'https://stdenzsharedswc.blob.core.windows.net/tfstate-bootstrap/bootstrap.tfstate'`, and `TargetEvidence = 'absent'`. Inventory all external recovery copies as absolute paths to exact SHA-256; include the retained inventory from reconciliation, or use an empty map only when verified. For a reconciled source pass the original verified `-ReconciliationContext` and `-Files` again. For a guarded first-run apply, omit those parameters.

Choose a fresh lowercase attempt UUID with the owner. Use the still-absent `migration-<uuid>.tfstate` next to the private attempt record, outside both checkouts. Preview with `-Approval` omitted and keep `ReviewDigest`, the original apply identity, the expected serial and the override disposition private. Bind `Context.FileInventoryDigest` to that `ReviewDigest`, and rebuild `Exclusivity.Context` and `Approval.Context` from that exact context. Use `bootstrap migration` in the clearance, exclusivity and approval. Independently verify the original owner instruction covers the first-use target, the exact recovery copy, removal of the exact recognized override if present, Terraform's local source lock and initialized backend metadata, zero-byte creation, empty-state initialization, Terraform's own lease acquisition, normal release and associated metadata writes before and during confirmation, and the one confirmed copy with expected current serial **source serial + 1**. Check for withdrawal, then pass the attestation directly in the private shell:

```powershell
$evidence = $snapshotDirectory = $null
$migration = @{
    Context = $migrationContext; Clearance = $migrationClearance; Exclusivity = $migrationExclusivity
    CurrentConversation = $currentConversation; RecoveryCopies = $externalRecoveryCopies; RecoveryPath = $privateRecoveryPath
}
# For a reconciled source, also supply ReconciliationContext and Files in $migration.
Invoke-BootstrapMigration @migration -Approval @{
    Status = 'explicit'; Source = 'owner'; Procedure = 'bootstrap migration'; Conversation = $currentConversation
    Id = $ownerAttemptUuid; Context = $migrationContext.Clone()
    MigrationEffects = @{ FirstUse = $true; SourceLock = $true; ZeroByteCreation = $true; EmptyStateInitialization = $true
        LeaseAcquisition = $true; LeaseRelease = $true; LeaseMetadataWrites = $true; ConfirmedCopy = $true }
} -Evidence ([ref]$evidence) -PrivateDirectory ([ref]$snapshotDirectory)
```

The helper checks journal capacity for the claim and its verified result before recording the claim. It then writes and verifies the protected copy, removes only the reviewed override if present, and rechecks both ends. Terraform 1.14.9 runs with native locking; the helper answers the complete empty-destination prompt once after verifying the migration lease and separate history versions for the original zero-byte creation and the empty-state write under the initialization lease. It verifies the current backend, workspace, lineage, serial, inventories, explained history, released lease and surviving copies. A fresh isolated D11 check pins the migrated version and ETag before and after planning and after policy. The helper reports `Bootstrap migration: verified.` only after rereading the result that links the exact migration to the original apply attempt and revision. Keep the evidence and snapshot directory private.

If confirmation evidence fails, the helper closes Terraform's input without answering and allows a bounded normal shutdown. If the result is unresolved, preserve the source, copies, journal and remote versions. The helper rereads the local files and uses a fresh, bounded read-only transport for the remote diagnosis. `Read-only diagnosis incomplete` means at least one inspection could not be verified. A zero-byte or initialized empty blob, an unexpected or missing prompt, or even CLI exit `0` does not establish success. Do not retry, overwrite, delete, unlock, clean up or roll out on that evidence. Diagnose privately and obtain separate review and authority for any recovery action. Dev initialization remains separately authorized. See the [verification record](../verification.md#prepared-bootstrap-reconciliation-and-migration-411) for offline coverage and outstanding live checks.

### Guarded first-use dev initialization

Use `Invoke-DevStateInitialization` from cleared `local-apply.ps1`. Keep CI from opening the state backend during the procedure. The agent verifies exclusive access to the tooling checkout, pinned dev checkout, Azure CLI profile and state targets through readback and checks the original rollout record independently. Pass `-RolloutHistory 'verified first use'` only when that record establishes the dev key was never initialized, restored, used by CI or otherwise established. For an established target use `established`; if the evidence is incomplete, use `unverified`. An empty Azure listing alone cannot prove first use after deletion or expiry. The journal is held exclusively across checkouts and detects any prior dev operation, even old generic records without a verified outcome. This procedure requires the verified bootstrap migration receipt produced after its fresh clean D11 check, linked to the proven apply, and rereads the exact current bootstrap state.

Use the [operation context](#local-terraform-authority) with the clean pinned dev checkout, its `infra` root, `Environment = 'dev'`, `Backend = 'remote'`, `Workspace = 'default'`, the designated `https://stdenzsharedswc.blob.core.windows.net/tfstate-dev/dev.tfstate` target and `TargetEvidence = 'absent'`. Omit `Source` and `SourceEvidence`. Use `dev initialization` in the clearance and exclusivity records. Choose a fresh lowercase attempt UUID. The private `dev-init-<uuid>` beside the journal must be absent. Preview without `-Approval`, inspect `-Evidence` privately, set `Context.FileInventoryDigest` to `ReviewDigest`, then bind `Exclusivity.Context` and `Approval.Context` to that exact context. A read-only preview does not claim the attempt or create the directory.

Run the read-only preview first:

```powershell
$evidence = $workingRoot = $null
$initialization = @{
    Context = $devContext; Clearance = $devClearance; Exclusivity = $devExclusivity
    CurrentConversation = $currentConversation; AttemptId = $ownerAttemptUuid
}
Invoke-DevStateInitialization @initialization -RolloutHistory 'verified first use' -Evidence ([ref]$evidence)
```

Review the returned evidence privately with the owner. The approval must cover one initialization of the reviewed key and isolated root under the exact UUID, including creation of the working root and backend metadata, Terraform's zero-byte creation and empty-state persistence, its own lease acquisition, associated metadata writes and normal lease release. Run the next block only after the owner explicitly approves those effects in the current conversation and you confirm no withdrawal. The approval record below represents that instruction; the script does not supply consent.

```powershell
if ($evidence.ReviewDigest -cnotmatch '\A[A-F0-9]{64}\z') { throw 'No verified dev initialization preview.' }
$devContext.FileInventoryDigest = $evidence.ReviewDigest
$devExclusivity.Context = $devContext.Clone()
$initialization.Context = $devContext
$initialization.Exclusivity = $devExclusivity
$devApproval = @{
    Status = 'explicit'; Source = 'owner'; Procedure = 'dev initialization'; Conversation = $currentConversation
    Id = $ownerAttemptUuid; Context = $devContext.Clone()
    InitializationEffects = @{ FirstUse = $true; ZeroByteCreation = $true; EmptyStateInitialization = $true
        LeaseAcquisition = $true; LeaseRelease = $true; LeaseMetadataWrites = $true; PrivateWorkingRoot = $true }
}
Invoke-DevStateInitialization @initialization -RolloutHistory 'verified first use' -Approval $devApproval `
    -Evidence ([ref]$evidence) -PrivateDirectory ([ref]$workingRoot)
```

The helper checks authenticated `BlobNotFound` on either side of complete version, deletion, snapshot and uncommitted history, and repeats absence before launching Terraform. It runs a single Terraform 1.14.9 `init` with input closed and locking enabled, in the private root containing only the reviewed Entra backend. `init` itself opens the Azure state manager. There is no owner prompt, plan, compute configuration, independent blob write or extra lease. Check the effective backend and default workspace, then require the exact current, unlocked version: valid empty state with serial 1 and the explained zero-byte, lease-metadata, empty-write and metadata-clear versions. A success result requires durable journal readback binding that state to the migration and approved context.

Before enabling CI reads, rerun `Invoke-DevStateInitialization @initialization -VerifyForCi` without `-Approval`, under fresh exclusive inspection using that approved context and the original attempt UUID. It requires the durable receipt and fresh matching storage, history and backend readback; it runs no Terraform and grants no approval. Keep the working root and journal for that check and separate cleanup. Only `Dev initialization: verified empty state for CI handoff.` clears this check. Verify grants, storage and GitHub configuration separately; the agent never approves a deployment. If the state exists, preserve it even if empty or zero-byte. If earlier state or an earlier attempt is known and the blob is missing, require recovery even when no history remains visible. The helper accepts only the expected Terraform 1.14.9 success transcript in this isolated root. For interruption, stale evidence or unexpected output, the agent gives no input, preserves the directory, journal and remote evidence, and diagnoses privately using read-only requests. No retry, unlock, cleanup or rollout follows from an unresolved attempt. See [4.12 verification](../verification.md#guarded-first-dev-initialization-412).

Malformed listings or request echoes that do not match the requested container, prefix or page cannot establish absence. The empty readback requires a resource array and an output map with no entries. After an unresolved attempt, a direct read and a listing must agree on whether there is a current version and, if present, its version ID, ETag and byte length. Missing or contradictory evidence leaves the read-only diagnosis incomplete.

### Protected dev deployment

`deploy-dev` runs only from `main` after the owner approves the `dev` environment in the GitHub UI. It uses Terraform's native locking on the versioned dev state and applies only the saved plan that passed the D11 policy in that run; a snapshot or inspection plan is never applied. The initialization receipt and a passing read-only PR plan do not approve a deployment. A missing or zero-byte target requires diagnosis and separately approved recovery even if no history is visible. No deployment approval authorizes initialization, recovery or manual unlock.

Deployment approval does not authorize state recovery or initialization. If dev state is lost or truncated during a run, the run fails or plans creates against existing resources and uploads nothing; recover from the retained blob versions under separate approval. See [4.12 verification](../verification.md#guarded-first-dev-initialization-412) for initialization evidence.

### Planning, inspection and native plan provenance

For read-only local planning, privately verify the context and pass matching `-Clearance` and `-Exclusivity` to `Invoke-OwnerStateInspection -Procedure 'bootstrap local plan' -Context $inspectionContext -CurrentConversation $currentConversation -PlanName $planName`. `Context.Target` is the canonical local primary state path, `TargetEvidence` its verified SHA-256 digest or `absent`, and `Source` the canonical ignored output plan path in the root. For resuming after a failed local apply, report the previous diagnosis privately and pass `-DiagnosedAttempt` only for that exact recorded attempt and state target. The agent writes a private plan with input disabled and without taking a write lock; it checks the exact plan against policy and rechecks persisted state and backend metadata. It records native provenance only after a complete, successful plan with changes. Inspection confers no apply authority.

To record the exact JSON export in the private review, initialize `$exportPath = $null` in the private shell and pass `-PrivateExportPath ([ref]$exportPath)`. The export is retained in the verified private attempt directory when a bounded export is available, including after policy refusal. Keep both the plan and export for separately authorized cleanup. Do not print the reference or its contents in shared output; the inspection verdict contains neither.

For established remote state, `bootstrap remote verification` is a preliminary capture-only procedure under its own clearance and exclusivity attestation. Omit `Context.TargetEvidence`; the procedure refuses any supplied reviewed value. This operation reads Azure state and local backend metadata without invoking Terraform. A stable read does not establish a drift verdict or authorize cleanup, correction or rollout. The separately cleared drift procedure must use an isolated private snapshot and verify the current version and ETag before and after refresh.

Native remote saved-plan creation is disabled. An authenticated preflight and `-lock=false` cannot prevent the Azure backend from initializing a blob that disappears or becomes empty before Terraform opens it. `Invoke-OwnerStateInspection -Procedure 'bootstrap native remote plan'` requires matching clearance and a current-conversation one-attempt approval that explicitly includes the lease. Even with those and a successful read-only preflight, it refuses until there is an independently cleared mechanism preventing initialization throughout backend access. It opens no Terraform backend and does not substitute a snapshot plan. Any future native plan still needs private policy review and separate apply approval.

### Repeatable bootstrap drift check

One command checks established remote bootstrap state against the applied revision. Run it from any clone, in a Windows PowerShell 7.4+ shell without Terraform, ARM, Azure or Git overrides, under the owner's `az` sign-in:

```powershell
pwsh -NoProfile -File infra/owner/verify.ps1 Bootstrap
```

It needs no approval, clearance, exclusivity statement, attempt record, migration receipt or retained copy, because it changes nothing. The agent may run it. Its code gets the security review of task 8.7, and later changes arrive by PR.

The clone must have no modified or untracked files, and its checked-out commit must be on `origin/main`; the command fetches `main` itself. It reads the committed [applied record](bootstrap-applied.json) from that commit: the `revision` on `main` whose `infra/bootstrap` sources were applied, the state `lineage` and the `minimumSerial`. It reads the state blob with GET and HEAD only, copies the recorded revision's sources and provider lock from Git into a new temporary directory with a local backend, plans with refresh there using Terraform 1.14.9, and applies the D11 policy. The blob's version and ETag must be unchanged immediately before planning, after planning and after policy. The command does not open the remote backend, take a lease, change state or keep a plan.

| Exit | Verdict | Meaning |
|---|---|---|
| `0` | `clean` | Live resources match the recorded revision |
| `2` | `drift` | The listed resource addresses (or `outputs`) differ. It blocks unrelated changes and grants no authority to repair |
| `1` | `incomplete (<stage>)` | No result and no sign-off |

A note after `clean` or `drift` says that the state serial is above `minimumSerial`, so the applied record may be out of date. An `incomplete` verdict names one stage:

| Stage | Check |
|---|---|
| `checkout` | Shell overrides, fetch, clean clone, commit on `main` |
| `applied record` | Committed record with exactly its three fields, and a revision on `main` |
| `sign-in` | Tenant, subscription and user sign-in |
| `state capture` | A current, unleased, non-empty, readable state blob with a complete version listing. Credential material in it is reported as such: stop and notify the owner privately without copying values |
| `state identity` | Recorded lineage, serial at least the minimum, expected resources, grants and outputs for the signed-in owner |
| `source export` | Bootstrap sources of the recorded revision |
| `initialization` | Terraform version, local backend, default workspace |
| `planning` | Refresh and plan from the unchanged captured copy |
| `freshness` | Unchanged version and ETag, and no lease. Run again |
| `policy` | Plan export, plan consistency and D11 |
| `temporary files` | The temporary directory could not be created privately or removed. The verdict prints its path if it still exists: delete it |

A process killed from outside can leave a `denz-bootstrap-check-*` directory in `%TEMP%`. It holds a copy of bootstrap state: delete it.

A clean verdict does not resolve a failed or uncertain guarded apply. Sign-off still needs its reviewed diagnosis, and the next guarded apply stays blocked.

**After every bootstrap apply**, update the applied record by PR: `revision` is a commit on `main` whose `infra/bootstrap` tree equals the applied one, `lineage` is the state lineage and `minimumSerial` the serial read back after the apply. Agents ask the owner to confirm the exact change in the conversation before merging it. The merge queues a `deploy-dev` run, which the owner may approve or reject.

## Owner authority for a single saved plan

1. Before delegating, require independent security clearance of the procedure and the exact helper being loaded. The owner personally signs in and, in a private terminal, checks the intended profile, Azure cloud, tenant, subscription, bootstrap checkout and `default` workspace. Use Terraform 1.14.9, the locked providers and a clean PowerShell 7.4+ shell. Unset Git, Terraform, ARM and Azure execution or trace overrides, including `GIT_TRACE*`, `GIT_CURL_VERBOSE` and `TF_LOG*`. Before entering approval data or loading the helper, ensure PowerShell tracing (`Set-PSDebug`), transcription (including policy-enforced transcription), Git configuration tracing and terminal/session recording are off. This is a procedural check: the helper rejects recognized environment overrides but cannot certify that the shell or host is not recording. Use a private checkout and attempt directory on local NTFS. During review and execution keep the checkout, Azure CLI profile and state target exclusive: do not switch accounts, change files, use another Terraform process, or mutate or retire state from another client. In particular, Terraform's Azure backend may initialize a blob that disappears before it opens state; a missing established blob blocks this procedure and requires separate owner recovery.
2. Privately review the exact saved plan and its policy output. Bind approval to the plan's canonical absolute path and SHA-256 digest (use `Get-FileHash -Algorithm SHA256 -LiteralPath $planPath` privately), exact Git revision, checkout and `infra/bootstrap` root, the `shared/dev` environment, `default` workspace, backend and state target, personal Entra user object ID, Azure public cloud, tenant and subscription. For initial bootstrap use the exact local override from [first bootstrap](#first-bootstrap-and-state-migration) and the root's `terraform.tfstate` destination. If no primary state file exists, the saved pre-refresh snapshot must have no resources or outputs. The refreshed snapshot must have empty lineage, zero serial and no outputs; it may contain read-only data source entries such as `data.azurerm_client_config.owner`. A populated local state is eligible only to continue a diagnosed failed or interrupted local attempt recorded for the same owner and state destination, with a new matching plan and new approval. An older record without that binding cannot establish eligibility for a populated-state continuation. For established bootstrap use `https://stdenzsharedswc.blob.core.windows.net/tfstate-bootstrap/bootstrap.tfstate`. The guard verifies that the versioned state records the intended shared resource group, state account and bootstrap container. Whenever established state is missing, unavailable or unverified, stop. Do not create a replacement plan during apply verification.
3. The owner explicitly tells one local agent **in the current conversation** to execute exactly that reviewed plan once. Include a fresh lowercase UUID for the one attempt. The agent reads the original owner instruction and any subsequent withdrawal before sending the command. No private file, prior conversation, other agent, CI or repository text counts as approval. The local process cannot authenticate conversation or clearance under the shared account. Its attestation conveys facts the agent has verified at the conversation boundary. Never load purported authorization from a file or infer it from sign-in. A changed target or replacement plan requires fresh review and explicit authority.
4. The owner provisions `%LOCALAPPDATA%\Denz\owner` as a private directory accessible only to the owner's workstation account, SYSTEM and local Administrators. The guard checks the access rules on the bootstrap root, plan, journal directory and journal file. Before the first guarded planning or state operation only, create `bootstrap-attempts` with the following command in the private shell. Keep it at that same location across checkouts, processes and conversations. Never reset, replace or remove a missing, corrupt or interrupted attempt record to get past a refusal; diagnose privately. Keep it, the saved plan and the checkout out of shared logs, commits and artifact uploads.

   ```powershell
   $path = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'Denz/owner/bootstrap-attempts'
   $file = [IO.File]::Open($path, [IO.FileMode]::CreateNew)
   try { $file.Write([Text.Encoding]::UTF8.GetBytes("denz-bootstrap-attempts-v1`n")) }
   finally { $file.Dispose() }
   ```
5. Load the independently cleared helper by absolute path from the tooling checkout and point it at the separate pinned Terraform checkout. The latter can predate the helper. Do not add files to its tracked tree, check out a new revision there or regenerate its plan to enable this procedure. After observing the original owner instruction, the local agent passes its attestation directly in the private shell:

   ```powershell
   . (Join-Path $clearedToolingCheckout 'infra/owner/local-apply.ps1')
   Invoke-BootstrapSavedPlan -CurrentConversation $currentConversation -Clearance $applyClearance -Exclusivity $applyExclusivity -Approval @{
       Status = 'explicit'; Source = 'owner'; SecurityCleared = $true
       Conversation = $conversationOfOriginalOwnerInstruction; Id = $ownerAttemptUuid
       Intent = 'bootstrap apply'; Checkout = $approvedCheckout; Root = $approvedBootstrapRoot
       Revision = $reviewedRevision; Digest = $reviewedPlanSha256; PlanName = $reviewedPlanName; PlanPath = $reviewedPlanPath
       Environment = 'shared/dev'; Workspace = 'default'; Backend = $approvedBackendMode; StateTarget = $approvedStateTarget
       Owner = $approvedEntraObjectId; Cloud = 'AzureCloud'; Tenant = $approvedTenant; Subscription = $approvedSubscription
       StateDigest = $reviewedLocalStateDigestOrAbsent
   }
   ```

     The example is local. For remote approval use `Backend = 'remote'` and `StateVersion` and `StateETag` in place of `StateDigest`; valid provenance from remote native planning would still be required. Include `DiagnosedAttempt` only for the actual diagnosed attempt. For both modes, clearance names the exact `bootstrap apply` procedure, status `independently cleared` and clean tooling revision. Exclusivity names the same procedure and conversation with status `verified exclusive` and a matching context: `Target` is `StateTarget`, `Source` is `PlanPath`, `SourceEvidence` is the plan digest, and `TargetEvidence` is the local digest or `absent`, or the reviewed remote ETag followed by a space and version ID.

     `PlanName` is the basename of an ignored `.tfplan` directly in the bootstrap root. The guard requires a private native planning record bound to the file digest, path, exact checkout, owner and state evidence. A snapshot plan cannot be used for local or remote apply, even if copied, renamed, policy-checked or selected by the owner. The guard also checks embedded sources, locks, workspace, backend and prior state, reruns policy and verifies the signed-in owner and state again. It claims before invoking only `terraform -chdir=<approved bootstrap root> apply -input=false <approved saved plan>`. Report its fixed one-line action and outcome. `succeeded` requires successful Terraform exit and state readback. A failed or uncertain apply may have made changes; retain all recovery material, the plan and the record. Diagnose privately before a fresh plan, policy review and new approval. Reuse of the same plan or approval is refused.

     If the guard reports `local backup destination`, stop. Terraform can overwrite `terraform.tfstate.backup`, and the guard refuses an occupied destination even after diagnosis. Privately establish the provenance, lineage, serial and integrity of the primary and recovery material. Under separate recovery authority, the agent protects and verifies surviving copies before any approved change. Treat links, ambiguous entries and unreadable recovery material as unresolved. Keep the primary unless a separately reviewed recovery action requires changing it.

The helper ends after one bootstrap apply attempt. The owner separately decides when to migrate state, initialize dev state, recover or clean up. CI checks bootstrap offline. Local bootstrap approval cannot apply dev compute or approve a protected GitHub deployment; `deploy-dev` still waits for the owner in the UI.

## Storage posture, isolation, and recovery

- Run `pwsh -NoProfile -File infra/owner/verify.ps1 StateStorage` after migration and dev initialization. It checks ARM policy, HTTPS, version and retention settings, authenticated state readability, specific anonymous denials for both container listing and ranged state reads, and the complete shared resource and diagnostic settings inventory. Use an OpenSSL-backed `curl` capable of offering TLS 1.0 and 1.1, as for the dev verifier. A local protocol or connection error is not peer refusal. The shared-key check establishes explicit ARM policy only; key- and SAS-denial handling is exercised with synthetic responses. Do not retrieve real keys or send signed probes. `deploy-dev` independently checks dev storage and inventory.
- For roleless authentication evidence, use a separately authorized personal Entra test user with no state data role, signed in under a different private `AZURE_CONFIG_DIR` on the same tenant and subscription. From the owner's normal configuration run `pwsh -NoProfile -File infra/owner/verify.ps1 NoStateRole -RolelessConfig $rolelessConfig`. The target must be readable and stable for the owner before and after the test; the other identity must receive `AuthorizationPermissionMismatch`. The grants check verifies the plan and deployment scopes. An eligible live PR verifies the plan identity's reads after the CI handoff. A separately approved run verifies deployment writes only after a protected deployment runs. Evaluate prohibited writes and deletes as grant boundaries without exercising them on established state.
- Disposable recovery and lease verification use only a separately approved fresh `owner-proof-<32 lowercase hex>.tfstate` key in the dev state container. Creating a proof blob, writing a successor, acquiring a test lease and cleaning up each require the matching cleared procedure and separate authority. Keep the proof state resource-free. `Recovery -DisposableBlob $proofName` in `verify.ps1` is a read-only comparison of that disposable blob's previous and current versions, not permission to restore. A contention check must verify `LeaseAlreadyPresent` and unchanged ETag and size while releasing only its own lease. Never break an established lock or overwrite established state to demonstrate recovery.

### Guarded bootstrap recovery

Use `Invoke-BootstrapRecovery` from the cleared `local-apply.ps1` to restore one readable historical version of the established bootstrap key. This entry requires independent clearance for both `state recovery` and `bootstrap snapshot check` at the loaded tooling revision. Verify the diagnosis, source provenance, the original owner's Entra sign-in and exclusion of other writers, including CI. Use a clean private checkout of the last proven bootstrap apply revision with its effective Entra backend and `default` workspace. Restore changes state only; deployed resources still reflect their actual configuration.

Use the [operation context](#local-terraform-authority) with `Environment = 'shared/dev'`, `Backend = 'remote'`, and the exact bootstrap blob URL as `Target`. Put the reviewed ETag, one space and the current version ID in `TargetEvidence`, or use `absent` only for independently verified `BlobNotFound`. Set `Source` to that same blob URL followed by `?versionid=` and the reviewed version encoded with `[uri]::EscapeDataString($sourceVersion)`. Use the verified source SHA-256 as `SourceEvidence`. Supply `ExpectedState` with the reviewed `Lineage` and `[long]` `Serial`, a SHA-256 of the private diagnosis, and all applicable external retained copies as absolute paths to exact digests. Choose a fresh lowercase attempt UUID; the private `rollback-<uuid>.tfstate` beside the journal must be absent. If a predecessor is unresolved, review the exact failed or interrupted attempt for that target; approval must include its `DiagnosedAttempt` and a post-attempt `ReviewedAt` in round-trip format (`o`).

```powershell
$recovery = @{
    Context = $recoveryContext; Clearance = $recoveryClearance; SnapshotClearance = $snapshotClearance
    Exclusivity = $recoveryExclusivity; CurrentConversation = $currentConversation; AttemptId = $ownerAttemptUuid
    ExpectedState = $reviewedState; DiagnosisDigest = $privateDiagnosisSha256; RecoveryCopies = $externalRecoveryCopies
}
$review = $receipt = $snapshotDirectory = $null
Invoke-BootstrapRecovery @recovery -Evidence ([ref]$review)
```

Privately review the returned evidence, including the exact historical version, last applied attempt and original serial, surviving destination and rollback path and digest (or verified absence). Set `Context.FileInventoryDigest` to the preview's `ReviewDigest`; set `Exclusivity.Context` and `Approval.Context` to clones of that exact context. Require explicit current-conversation approval for the one conditional restore and creation of the exact rollback copy when applicable. Check for withdrawal. The normal authority attestation has `Status = 'explicit'`, `Source = 'owner'`, `Procedure = 'state recovery'`, the current `Conversation`, and `Id = $ownerAttemptUuid`. Only after that separate instruction, run:

```powershell
Invoke-BootstrapRecovery @recovery -Approval $recoveryApproval -Evidence ([ref]$receipt) `
    -PrivateDirectory ([ref]$snapshotDirectory)
```

The agent claims the operation before creating the rollback copy. It flushes and independently verifies the surviving destination's exact bytes, including a zero-byte destination. It rechecks the source, destination, history, backend and local copies, then sends one Entra `Put Blob` with `If-Match` on a surviving ETag or `If-None-Match: *` on verified absence. No Terraform backend write, lease action or owner prompt is used. Readback uses a fresh session and requires the new current version and ETag, the approved bytes and inventories, and preservation of the historical versions and the original apply record. The durable readback names the exact original apply attempt, revision and serial. It admits a lower serial only for those restored bytes at that exact current version and ETag. A later apply of the same revision and serial, a superseding restore or even identical bytes at another version cannot reuse the proof.

Require `Bootstrap recovery: verified.` after a fresh clean isolated D11 snapshot against the last applied revision and reread of the recorded result. On drift or incomplete evidence, stop and preserve all files, versions and records. A conditional refusal or lost response may leave an unresolved attempt; use the private read-only diagnosis and never replay it. When the exact pending readback exists, `Invoke-BootstrapRecovery @recovery -Verify` under fresh inspection authority and matching exclusive context runs only a new snapshot, with no write or use of the old approval. An interrupted write without verified readback cannot be resolved by `-Verify`. Keep recovery material for a separate cleanup decision. A verified recovery does not authorize corrective changes or a deployment approval. See [4.13 verification](../verification.md#guarded-bootstrap-recovery-413).

### Separately approved bootstrap cleanup

Use `Invoke-BootstrapCleanup` from cleared `local-apply.ps1`. Independently clear both `state cleanup` and `bootstrap snapshot check` at the loaded tooling revision. Verify the original owner's personal Entra sign-in and exclusive access to the pinned checkout, private evidence, external directories, CLI profile and storage target. Include exclusion of CI and any other writers. The agent runs the isolated Terraform check with input closed. Only the owner approves GitHub deployments, in the GitHub UI.

Use a `shared/dev`, `remote`, `default` context pinned to the last proven applied checkout and exact bootstrap key. Set `SourceEvidence` to the independently reviewed current state SHA-256 and `TargetEvidence` to the exact current ETag, one space and version ID. Omit `Source` and `FileInventoryDigest` for preview. Supply the independently expected lineage and `[long]` serial. Inventory every retained state, backup, plan, plan export and crash artifact privately, including historical and external copies. Review each historical file individually and verify its custody. Use an exact canonical path to `@{ Digest = $sha256; Provenance = $specificPrivateProvenance }` map in `Files`. Include the verified migration copy and recovery rollback when present. `RecoveryCopies` is the exact externally retained state path-to-digest map used for current recovery or ordinary snapshot verification, or an empty map when verified. The helper compares it with `Files`.

The helper visits every file and directory under the bootstrap root, the private journal directory (including snapshot and other adjacent work directories), and all listed `ExternalDirectories`. Its retained-file allowlist is limited to the pinned bootstrap source, lock, and test files, the two private journals, and validated backend and workspace metadata in their designated locations. Every other file must have an exact path, digest, and provenance in the deletion inventory, regardless of its name. Include copied Terraform inputs and installed provider files from previous inspections in that review. Unexpected `.git` metadata, case-only sibling names, names with trailing dots or spaces, and named NTFS streams on files or directories stop inspection. Bootstrap inspection state must match the bootstrap lineage and resource inventory. Dev inspection state requires the private `inspection-source.json` binding written at capture with its exact path, dev target and digest. The private `inspection-sources` journal records the binding's digest at capture. Older copies without verifiable evidence block cleanup until independently diagnosed. Include retained `inspection-source.json` files in the reviewed inventory; cleanup removes each only after its state is gone. Establish coverage of all the owner's known copy locations privately.

In the same cleared private shell, choose a fresh lowercase one-attempt UUID, then run the read-only preview:

```powershell
$cleanup = @{
    Context = $cleanupContext; Clearance = $cleanupClearance; SnapshotClearance = $snapshotClearance
    Exclusivity = $cleanupExclusivity; CurrentConversation = $currentConversation; AttemptId = $ownerAttemptUuid
    ExpectedState = $reviewedState; Files = $exactFiles; RecoveryCopies = $externalRecoveryCopies
    ExternalDirectories = $reviewedExternalDirectories
}
$review = $cleanupSnapshotDirectory = $null
Invoke-BootstrapCleanup @cleanup -Evidence ([ref]$review) -PrivateDirectory ([ref]$cleanupSnapshotDirectory)
```

Require `Bootstrap cleanup: verified review. Separate approval required.` The helper runs a new isolated D11 snapshot, rejects drift and incomplete results, and adds that run's snapshot, plan, export, source record, copied inputs, and identified provider files from initialization to the inventory. Privately review the result and all exact paths, provenance, digests, and deletion order. Retain `$review.Record` privately for diagnosis if interrupted; it contains review evidence only. In the same shell, within 15 minutes, bind the full inventory and `ReviewDigest` and use the owner's explicit approval for precisely this one deletion attempt. Confirm the original instruction and any withdrawal. Another preview, a different shell, changes to the evidence or expiry require a fresh review and approval.

```powershell
$cleanup.Files = @{}
foreach ($file in $review.Files) {
    $cleanup.Files[$file.Path] = @{ Digest = $file.Digest; Provenance = $file.Provenance }
}
$cleanupContext.FileInventoryDigest = $review.ReviewDigest
$cleanupExclusivity.Context = $cleanupContext.Clone()
# Populate this attestation only after the owner explicitly approves the exact review in this conversation.
$cleanupApproval = @{
    Status = 'explicit'; Source = 'owner'; Procedure = 'state cleanup'; Conversation = $currentConversation
    Id = $ownerAttemptUuid; Context = $cleanupContext.Clone()
}
Invoke-BootstrapCleanup @cleanup -Approval $cleanupApproval
```

Execution rereads Azure through GET and HEAD only, checks the exact reviewed pair, bytes and history, and claims the approval before deletion. Before each removal it rechecks the surviving inventory, the remote version, ETag, contents and history, clearances, exclusivity and approval. Each file is opened once with exclusive, transactional NTFS delete-on-close access. The helper verifies the digest and streams on that handle, closes it, and commits deletion only after those checks pass. If the volume cannot provide transactional NTFS access, removal stops. It deletes duplicates and private inspection artifacts before the local primary; the protected migration copy, or the reviewed rollback copy where present, is last. Require `Bootstrap cleanup: verified.` only after final remote readback, a subsequent local inventory scan and durable outcome readback. Private work directories may retain verified backend metadata. A subsequent ordinary snapshot can establish the original applied revision from the preserved journal; that new run creates new private files for a later separately approved cleanup.

If the attempt becomes unresolved, stop. Reread the survivors, exact remote state, private journal and original private review. Require a privately verified diagnosis, a fresh inventory and snapshot, and a new UUID and approval. Keep every previously reviewed external location in scope and confirm that each omitted prior file is absent. For that preview supply `-PriorReview` with the exact saved review record and `-DiagnosisDigest` with the SHA-256 of the private diagnosis. Add `DiagnosedAttempt` (the pending cleanup UUID) and `ReviewedAt` (round-trip `o` timestamp after that claim) to the new approval. Missing or changed evidence blocks further removal. Do not retry the old deletion or use its approval for repair or rollout. See [4.14 verification](../verification.md#separately-approved-bootstrap-cleanup-414).

## Effective grants

Run from a clean clone on `main`, under the same conditions as the [repeatable drift check](#repeatable-bootstrap-drift-check), before approval and after repair:

```powershell
pwsh -NoProfile -File infra/owner/verify.ps1 Grants
```

For the first check immediately after bootstrap, before dev compute exists, add `-FoundationOnly`. The check reads only and needs no private file. It verifies the five custom role identities and their permissions and assignable scopes against the reviewed `infra/bootstrap/rbac.tf` matrix, the built-in roles against their published IDs and permissions, all eleven direct assignments at both groups and every managed child scope, CI and backend assignments elsewhere in the subscription, and the two federation subjects, with no federation credential on the backend identity.

Inherited grants are compared with the committed baseline `infra/owner/parent-grants.json`, read from the checked-out commit:

```json
{
  "grants": [
    { "role": "Owner", "principalType": "User", "digest": "<64 lowercase hex characters>" }
  ]
}
```

`digest` is the SHA-256 of the UTF-8 text `<tenant ID>/<object ID>` in lowercase. The file holds no name, address or object ID. Only a user with `Owner` at subscription scope, without a condition, can be admitted. A missing, extra or changed entry is a discrepancy, and so is any inherited group, service principal or managed identity and any grant from a management group or the tenant root `/`.

| Exit | Output | Meaning |
|---|---|---|
| `0` | `Verified: Grants.` | Direct and inherited grants match |
| `2` | `Confirmed inventory discrepancy; block ordinary approval.` | Unexpected, missing or changed grant or role, even when the bootstrap plan is clean. Investigate the source; never adopt or revoke it automatically |
| `1` | `Incomplete verification: Grants.` | Unclean clone, commit not on `main`, missing or malformed baseline, wrong sign-in, failed or partial read, or unverified federation. No sign-off |

Every result also prints this limitation; list it under Outstanding verification: "Management group and tenant root scopes were not read directly; inherited grants are those Azure lists at subscription scope".

### Creating or changing the baseline

Do this for the first baseline and for an intended change to the inherited grants, never to clear an unexplained discrepancy.

1. From tooling that passed the security review, on the owner's private terminal, run `pwsh -NoProfile -File infra/owner/verify.ps1 Grants -Preview`. It only reads. It needs no baseline and no clean clone on `main`. It prints each inherited grant with the person's name and the proposed file content. Do not copy the names into the repository, a pull request or a log.
2. The owner confirms every principal by name and the exact proposed content. A grant marked not admissible is never committed; resolve it instead.
3. Commit the content unchanged as `infra/owner/parent-grants.json` through a pull request. Agents ask the owner to confirm the exact change in the conversation before merging it.
4. After the merge, run `Grants` from a clean clone on `main`.

## Post-deploy and pre-approval verification

After a protected deployment, identify the last successful protected Terraform apply in `deploy-dev` on `main` and its exact applied SHA after deployment and before each later approval. A publish or smoke failure after a successful apply does not make an older green run authoritative. The verifier reads apply start and finish across relevant runs and attempts. Overlapping or ambiguous intervals, malformed evidence, and later applies that succeeded or may have changed dev block verification. The apply step also validates Terraform outputs; a failure in that combined step leaves the applied revision inconclusive and blocks diagnosis and sign-off. Use the last applied revisions and verified default workspaces. For bootstrap refresh use an isolated local snapshot; never initialize or plan against the established native bootstrap backend for drift inspection. For the first deployment, complete the owner bootstrap and initial CI state checks before approval and do the comparison immediately afterward.

```powershell
pwsh -NoProfile -File infra/owner/verify.ps1 Package -Revision $appliedSha -RunId $appliedRunId
```

Run protected verification from any clone, under the same conditions as the [repeatable drift check](#repeatable-bootstrap-drift-check) and with `gh` signed in. Its only inputs are the deployed revision and its `deploy-dev` run ID:

```powershell
pwsh -NoProfile -File infra/owner/verify.ps1 Protected -Revision $appliedSha -RunId $appliedRunId
```

It needs no approval, clearance, attempt record, receipt, retained copy or prepared checkout, and approves nothing. The agent may run it. It confirms that the run is the latest successful apply on `main`: a newer run that is still waiting, or that was rejected, cancelled or expired before any step ran, does not count; one whose apply started without verified success does. It then runs the repeatable bootstrap drift check, plans the dev root exported from Git at that revision against a temporary copy of dev state with a local backend (GET and HEAD only, same version and ETag checks), and compares the app and ordinary site settings in memory (one read-only POST lists the app settings). The temporary directory is removed on every exit. A process killed from outside can leave a `denz-protected-check-*` directory in `%TEMP%`: delete it.

A correctly shaped health response with a stale running SHA after a publish failure, or a correctly shaped degraded `503`, still permits drift diagnosis and evaluation of a restricted correction. Clean sign-off requires a healthy `200` for the exact applied SHA, and `Package` also requires that exact healthy SHA. Malformed health evidence blocks verification.

| Exit | Verdict | Meaning |
|---|---|---|
| `0` | `Clean` | Both plans and the protected comparison match the deployed revision |
| `2` | `Confirmed drift` or `Correction plan limited to confirmed drift` | Drift is unresolved. Only resource addresses and fixed setting categories are listed. It blocks unrelated changes and grants no authority to repair |
| `1` | `Protected verification: incomplete (<stage>)` | No result and no sign-off |

The stages are `checkout`, `applied record`, `deployment` (run history and the revision on `main`), `correction` (candidate revision), `sign-in`, `health`, `settings`, `freshness` and `temporary files`, plus the [drift check stages](#repeatable-bootstrap-drift-check) prefixed with `bootstrap`, `dev` or `correction` for the root concerned. `correction drift` means there is no drift to correct, `correction scope` that the candidate plan changes more than the confirmed drift and `correction settings` that the drift changed during the review.

To review a correction while it waits at the `dev` approval, add `-CorrectionRevision $candidateSha`. The candidate must be on `main`, descend from the applied revision and differ from it, among the paths `deploy-dev` acts on, only in `infra/*.tf`. `infra/owner/**`, Markdown files and everything outside those paths are ignored. A passing review returns `2`; it never approves a deployment. With bootstrap drift the candidate is not planned.

Only **confirmed drift** permits a narrowly reviewed correction based on the last applied revision. The candidate must be a clean descendant and its effects limited to confirmed drift. For hidden settings, require an in-place site update with the complete intended settings; reject a no-op, replacement or new settings intent. Ordinary approvals remain blocked. Bootstrap correction remains blocked while native remote planning is disabled. Never change settings in the portal to clear drift. Only the owner can approve the exact corrective `main` run in the protected GitHub `dev` environment. After it applies, verify the job for that SHA and rerun Protected verification with the new revision and run ID. Sign-off needs a fresh clean bootstrap drift check, clean dev plan and successful protected comparison against the newly applied revision.

`Package` needs a clean clone on `main`. It runs the [effective grant check](#effective-grants) against the committed baseline, with the same exit codes for a discrepancy and the same printed limitation, then checks the private container, correlates the single current release package's deployment interval and assembly revision with the successful run and health SHA, and uses Entra blob properties to pin the target and ETag. It requests a byte of the exact same URL anonymously without bearer token, SAS, cookies or redirects and requires a specific Azure Storage denial. It rechecks the authenticated properties and running revision. A missing or ambiguous package, unauthenticated content, unrelated denial, or changing target prevents sign-off. The package is inspected in memory without loading its assembly for execution. Report outcome only.

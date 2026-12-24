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

The owner personally signs in, privately reviews the proposed operation and recovery path, and explicitly authorizes one attempt at each state-changing action in the current conversation. The local agent runs Terraform, answers only the expected prompts and verifies results. The owner can give or withdraw approval without running a command or answering a prompt. For example: “I approve one bootstrap apply of the exact native plan and execution context we just reviewed, under this attempt UUID.” That approval covers only that saved-plan apply; state setup, leases, restores and removal of local copies each need their own approval.

Independently clear the exact procedure and tooling revision before using it. Start a fresh private `pwsh -NoProfile` shell, dot-source the cleared `infra/owner/local-apply.ps1` by absolute path, and keep the tooling checkout unchanged. The entry point binds the loaded scripts and policy files to that revision. If the checkout revision changes or a dependency is replaced, stop and load the reviewed revision in a fresh shell. Verify the original owner instruction and any withdrawal before execution. The reviewed context includes the pinned checkout, revision, root, environment, `default` workspace, backend, owner, public cloud, tenant and subscription, exact source and destination, and the source digest, reviewed target version and ETag or confirmed absence, and exact file inventory as applicable. Verify exclusive access to the tooling and Terraform checkouts, profile and state, including exclusion of CI and other writers. Guarded applies use one private attempt record across checkouts. It records claims and outcomes; it cannot supply owner consent. State setup, restores and removal of local copies are not claimed in it: each has its own approval in the conversation and a sanitized entry in the [verification record](../verification.md). On failure or uncertainty preserve the evidence and stop. Reconcile the actual result privately before any newly reviewed and authorized attempt.

### State setup for a new or rebuilt environment

Use this only when the state never existed, or the owner confirms in the conversation that the environment and its state account were deliberately removed. If the state account still exists, so do its blob versions: continue from the established state. **While this foundation exists, never prepare or approve a first bootstrap.** It would plan to create resources that already exist, and no code blocks it.

1. Bootstrap only. The owner selects the `rohdenfamily.onmicrosoft.com` Azure context in the reviewed subscription. The agent verifies the required provider registrations (`Microsoft.Storage`, `Microsoft.ManagedIdentity`, `Microsoft.Web`), the absence of both resource groups and all three available global names. Any registration needs separate approval. Resolve a collision through `/opsx-update`. Run `pwsh -NoProfile -File infra/owner/verify.ps1 Preflight`, which checks the registrations, the absent groups and the names. In a clean reviewed checkout the agent dot-sources the cleared `infra/owner/local-apply.ps1`, writes the local backend with `Set-BootstrapOverride $bootstrapRoot`, initializes, plans with [`bootstrap local plan`](#planning-inspection-and-native-plan-provenance) and runs the [guarded apply](#owner-authority-for-a-single-saved-plan) with local state. This creates the state account. Wait for grant propagation.
2. Confirm by authenticated read that the target blob is absent and has no versions, deleted versions or snapshots. List the container with `include=versions,deleted,deletedwithversions,snapshots,uncommittedblobs` and read to the last page. The existing listing helper asks only for `versions,deleted`, so it is not sufficient. Anything found means the state is established: stop, and use the [one-off restore](#one-off-state-restore) if it is damaged. A missing established state is never replaced this way.
3. Bootstrap only. Copy the local state to a private backup outside the checkout and verify that its digest matches before anything removes the override. Confirm that neither the backend configuration nor the shell enables automatic blob snapshots. The approval for this one attempt names deletion of the override and the writes Terraform makes before it asks for confirmation: a zero-byte blob, a lease and an empty state. Run `Set-BootstrapOverride $bootstrapRoot -Remove`, because Terraform keeps using local state while the override exists. Then run one `terraform init -migrate-state` and answer only the expected question about copying to the empty destination.
4. Verify the remote default workspace, lineage, inventory and released lease. The remote serial must be at least the local one; Terraform normally advances it by one.
5. Update the applied record by PR, run the [repeatable drift check](#repeatable-bootstrap-drift-check) and require clean. Then [remove the local copies](#removing-local-copies).
6. Any other root (dev, the [identity root](#identity-state-setup), prod): run one approved plain `terraform init` from an empty root that holds only the backend. Verify a valid, versioned, empty state before CI may read it.
7. After any failure, interruption or unexpected prompt, stop, keep both sides and diagnose. Never retry, overwrite, delete or unlock without new approval.

No code enforces the absence check, the expected question or the result, and no attempt record or receipt is kept for steps 2–7.

### One-off state restore

No tool restores bootstrap or dev state. Overwritten blob versions stay until deleted, and deleted blobs, versions and containers stay recoverable for 30 days. No owner tool can write or delete state content. A restore needs independent clearance of its exact commands each time.

1. **Diagnose**: stop other writers, including CI. Read the current blob, its lease and its version history with the owner's sign-in. An active lease stops the restore; with its own approval the agent releases the blob lease directly. For bootstrap state, compare with the applied record and resolve what any unfinished apply did. Look for `errored.tfstate` in that apply's `infra/bootstrap` root: Terraform writes it when it cannot upload state, so it may be newer than every blob version.
2. **Choose the source**: one exact retained version, or a verified backup (an `errored.tfstate` included), that is valid and has a known serial and resource inventory. Take the newest intact version from before the loss, never an empty state that a later `init` or `plan` wrote. The expected lineage is the one in the applied record, or for dev that of the last version before the loss. Azure resources are not rolled back. A bootstrap source must hold everything the recorded revision defines, or step 7 cannot be clean; a merged resource that was never applied may be absent. Without such a source, stop and take the recovery to the owner; never create an existing resource again. Anything created by an apply that is not yet recorded, or that failed or is uncertain, must also be in the source. The drift check cannot see its absence. For each recognised address missing from the source, confirm by an authenticated read that it does not exist in Azure; if it exists, stop. For dev, import missing resources through a reviewed change and never create them again.
3. **Copy**: with the owner's permission, save the source and any surviving destination, including a zero-byte one, to private files outside the checkout and verify their digests.
4. **Clear and approve**: a reviewer separate from the author clears the exact commands. The owner then reviews the diagnosis, those commands, the source and its digest, the expected serial, the current destination version and ETag or its confirmed absence, and the way back. The approval covers one attempt.
5. **Write once**: write those exact bytes under the owner's sign-in, on condition that the destination ETag is unchanged (`If-Match`) or the blob is still absent (`If-None-Match: *`). Never use `terraform state push`, `terraform init` or `terraform force-unlock`, and never delete a version.
6. **Read back**: require a new current version with the approved bytes, lineage and serial, no lease, and all earlier versions still present.
7. **Check**: for bootstrap run the repeatable drift check and require clean. If the restored serial is below `minimumSerial`, first lower that value to the exact restored serial by a PR that the owner confirms and that cites the restore; until it merges the check reports incomplete. Do not approve the `deploy-dev` run that the merge queues before the restore is signed off. Drift limited to resources from an unrecorded or unfinished apply is expected and, despite step 8, does not call for another restore: if that apply completed, update the applied record by PR; otherwise finish it through a new native plan. Sign off only after a clean check. For dev require clean [protected verification](#post-deploy-and-pre-approval-verification). In both cases confirm that the current version is still the restored one.
8. **Stop on anything else**: drift, an incomplete check, an interruption or a changed destination blocks sign-off and rollout. Keep the copies and start again at step 1 with new approval. Record the sanitized result.

One exception to steps 7 and 8: if dev state was lost in a failed deployment, protected verification stays incomplete until a later deployment succeeds. After a matching readback, and if nothing else is wrong, the owner may approve one deployment once the read-only PR plan explains every difference and creates nothing that already exists. Clean protected verification after that deployment signs off the restore.

### Removing local copies

After a clean check, list every local state, backup, plan and export file, including copies outside the checkout, with its path and digest. The owner approves that exact list. Recheck each digest just before deletion, delete a restore's rollback copy last, and confirm that every listed file is gone. A changed file or a failed deletion stops the removal; continuing needs a fresh list and approval. The attempt record and backend metadata stay. Remote state and its versions are never removed this way. The one-time deletion of leftover legacy files (design D4, task 6.15) lists paths without opening them, so it has no digests.

Do not remove anything while a guarded apply is failed, uncertain or pending, or a restore is unfinished.

### Protected dev deployment

`deploy-dev` runs only from `main` after the owner approves the `dev` environment in the GitHub UI. It uses Terraform's native locking on the versioned dev state and applies only the saved plan that passed the D11 policy in that run; a snapshot or inspection plan is never applied. A passing read-only PR plan does not approve a deployment. A missing or zero-byte target requires diagnosis and a separately approved [restore](#one-off-state-restore) even if no history is visible. No deployment approval authorizes initialization, a restore or manual unlock.

If dev state is lost or truncated during a run, the run fails or plans creates against existing resources and uploads nothing; [restore it](#one-off-state-restore) from the retained blob versions under separate approval.

### Changing the established bootstrap

Every change to established bootstrap state follows this order:

1. Merge the Terraform code to `main` together with its entries in the owner tooling. `Bootstrap` stays clean while a merged resource awaits its first apply.
2. Clear the merged revision. Prepare a separate clean checkout of that `main` commit, and require a clean [drift check](#repeatable-bootstrap-drift-check), or drift that the planned change explains. Run it from that checkout itself (`pwsh -NoProfile -File infra/owner/verify.ps1 Bootstrap` there): it then verifies that checkout's Denz `origin`, fetches `main` and checks that `HEAD` is clean and on it. This also confirms lineage and minimum serial, which planning does not check.
3. [Plan natively](#native-remote-planning), let the owner review the plan privately, get one approval, [apply](#owner-authority-for-a-single-saved-plan) and read back.
4. Update the [applied record](bootstrap-applied.json) by a second pull request that the owner confirms. `Bootstrap` reports drift until then, so approve no deployment in between.
5. Require a clean `Bootstrap`. If their exact lists changed, run `StateStorage` and `Grants`; they pass only after the apply.

Limits: a change to an existing role's permissions or to a grant makes the drift check incomplete between merge and apply. A resource removed on purpose stays in the tooling list until it is gone from state, and the first change that removes one must first settle the apply readback, which would still expect it. A tainted or deposed instance is refused, also in planning; it needs diagnosis and a separately approved state correction. `bootstrap remote verification` still needs the exact inventory, so it fails between merge and apply.

### Planning, inspection and native plan provenance

For read-only local planning, privately verify the context and pass matching `-Clearance` and `-Exclusivity` to `Invoke-OwnerStateInspection -Procedure 'bootstrap local plan' -Context $inspectionContext -CurrentConversation $currentConversation -PlanName $planName`. `Context.Target` is the canonical local primary state path, `TargetEvidence` its verified SHA-256 digest or `absent`, and `Source` the canonical ignored output plan path in the root. For resuming after a failed local apply, report the previous diagnosis privately and pass `-DiagnosedAttempt` only for that exact recorded attempt and state target. The agent writes a private plan with input disabled and without taking a write lock; it checks the exact plan against policy and rechecks persisted state and backend metadata. It records native provenance only after a complete, successful plan with changes. Inspection confers no apply authority.

To record the exact JSON export in the private review, initialize `$exportPath = $null` in the private shell and pass `-PrivateExportPath ([ref]$exportPath)`. The export is retained in the verified private attempt directory when a bounded export is available, including after policy refusal. Both stay until they are [removed as local copies](#removing-local-copies). Do not print the reference or its contents in shared output; the inspection verdict contains neither.

For established remote state, `bootstrap remote verification` is a preliminary capture-only procedure under its own clearance and exclusivity attestation. Omit `Context.TargetEvidence`; the procedure refuses any supplied reviewed value. This operation reads Azure state and local backend metadata without invoking Terraform. A stable read does not establish a drift verdict or authorize removal, correction or rollout; for a verdict use the [repeatable drift check](#repeatable-bootstrap-drift-check). `verify.ps1 PrepareLocal` and `verify.ps1 Lock` refuse before any sign-in or Terraform call, so an old command cannot do anything.

#### Native remote planning

`bootstrap native remote plan` is the only way to plan against established remote state. It needs independent clearance of the procedure and tooling revision and confirmed exclusive access. It takes no lease, asks for no owner approval and authorizes no apply. Never run `terraform init` or `plan` on the remote bootstrap backend by hand.

Before it starts:

- The [attempt record](#owner-authority-for-a-single-saved-plan) exists and the shell meets step 1 of that section.
- The separate Terraform checkout is clean at a commit on `main`. Planning checks its local `origin/main` without fetching or checking `origin`, so first run the [drift check from that checkout](#changing-the-established-bootstrap).
- Its `infra/bootstrap` holds only the tracked `.tf` files: no override, variable file or local state. An existing `.terraform` must already hold the remote backend and the `default` workspace.
- The plan name is a new, ignored `.tfplan` file directly in that root.

`Context` holds `Checkout`, `Root`, `Revision`, `Environment = 'shared/dev'`, `Workspace = 'default'`, `Backend = 'remote'`, `Owner`, `Cloud = 'AzureCloud'`, `Tenant`, `Subscription`, `Target` (the state URL below) and `Source` (the plan path). Omit `TargetEvidence`: the procedure captures it and refuses a supplied value. Clearance and exclusivity have the shapes described for the apply, with `Procedure = 'bootstrap native remote plan'` and this context.

```powershell
. (Join-Path $clearedToolingCheckout 'infra/owner/local-apply.ps1')
$exportPath = $stateIdentity = $null
Invoke-OwnerStateInspection -Procedure 'bootstrap native remote plan' -Context $planContext -Clearance $planClearance `
    -Exclusivity $planExclusivity -CurrentConversation $currentConversation -PlanName $planName `
    -PrivateExportPath ([ref]$exportPath) -PrivateStateIdentity ([ref]$stateIdentity)
```

The procedure signs in and captures the state, which must be unleased, the current version, and hold the established foundation and nothing unrecognised. It then runs `terraform init -input=false -lockfile=readonly` and `terraform plan -input=false -lock=false -detailed-exitcode`, compares the plan with the state and checks policy. The state's version and ETag must be the same after `init`, after `plan` and after policy. The verdict is `Bootstrap native remote plan: changes; private review required.` or `no changes`. Only a plan with changes is recorded, and `$stateIdentity` then holds `<ETag> <version ID>` for the apply approval. Every other ending leaves no usable plan.

A failure prints `Owner state inspection stopped: <stage>.` without raw errors or state content:

| Stage | Check |
|---|---|
| `inspection authority` | Shell overrides, clearance, exclusivity, no supplied state evidence |
| `inspection context` | Clean checkout, revision on `main`, plan destination, attempt record, root files, existing backend and workspace, sign-in as the owner |
| `backend or state` | State readable, unleased and current; it holds the signed-in owner's context, the plan, deploy and backend identities and the foundation (shared resource group, state account, bootstrap container), nothing unrecognised, and correct IDs, permissions, grants and outputs for everything present |
| `initialization` | Terraform 1.14.9, `init` and the resulting backend |
| `planning` | `plan` and a readable saved plan |
| `policy` | Plan export, plan consistency and D11 |
| `inspection context changed` | Checkout and backend metadata unchanged at the end |
| `established state changed` | The state changed or could not be confirmed unchanged, or the plan was not made from it. Stop and diagnose before any new run |

To diagnose a failed plan, work privately from a copy of the state with a local backend.

After a failed or uncertain guarded apply, review its diagnosis privately. Before using `-DiagnosedAttempt`, check that apply's `infra/bootstrap` root for `errored.tfstate`: if it exists, the remote state may be behind, so keep the file and resolve it through the [one-off restore](#one-off-state-restore) first. Then pass `-DiagnosedAttempt` with that attempt's ID. Resources and outputs missing from state then appear in the new plan. Without it, or for an attempt on another state, planning stops.

**Accepted risk** (owner decision, 2026-12-23): if the state blob disappears or becomes empty after the first check, Terraform may write an empty state and still report success. This takes a loss during the run by someone with the owner's data access; CI has none. The plan is discarded, the empty state has another lineage that the drift check, planning and Terraform refuse, and earlier versions stay recoverable (30 days for deleted data). On `established state changed`, stop and diagnose the blob and its versions. If the state is lost or damaged, use the [one-off restore](#one-off-state-restore) under its separate approval; if the diagnosis shows it intact, start a new planning run. Never accept an empty state as established.

The behaviour was [measured with Terraform 1.14.9](../verification.md#native-remote-bootstrap-planning-bootstrap-native-planning) in an isolated spike that is not an automated test. Repeat that spike before a Terraform upgrade is used for native planning or apply.

### Repeatable bootstrap drift check

One command checks established remote bootstrap state against the applied revision. Run it from any clone, in a Windows PowerShell 7.4+ shell without Terraform, ARM, Azure or Git overrides, under the owner's `az` sign-in:

```powershell
pwsh -NoProfile -File infra/owner/verify.ps1 Bootstrap
```

It needs no approval, clearance, exclusivity statement, attempt record or retained copy, because it changes nothing. The agent may run it. Its code gets the security review of task 8.7, and later changes arrive by PR.

The clone must have no modified or untracked files, and its checked-out commit must be on `origin/main`; the command fetches `main` itself. Its `origin` must be `github.com/aronrohden/Denz`, over HTTPS or SSH; any other address is refused before the fetch. It reads the committed [applied record](bootstrap-applied.json) from that commit: the `revision` on `main` whose `infra/bootstrap` sources were applied, the state `lineage` and the `minimumSerial`. It reads the state blob with GET and HEAD only, copies the recorded revision's sources and provider lock from Git into a new temporary directory with a local backend, plans with refresh there using Terraform 1.14.9, and applies the D11 policy. The blob's version and ETag must be unchanged immediately before planning, after planning and after policy. The command does not open the remote backend, take a lease, change state or keep a plan.

| Exit | Verdict | Meaning |
|---|---|---|
| `0` | `clean` | Live resources match the recorded revision |
| `2` | `drift` | The listed resource addresses (or `outputs`) differ. It blocks unrelated changes and grants no authority to repair |
| `1` | `incomplete (<stage>)` | No result and no sign-off |

A recognised resource or output that the state lacks is judged by the plan: it is drift if the recorded revision defines it, and clean if it is merged but neither recorded nor in state. The check cannot detect a resource that exists only in Azure. An applied resource that the record does not include yet is drift until the record is updated.

A note after `clean` or `drift` says that the state serial is above `minimumSerial`, so the applied record may be out of date. An `incomplete` verdict names one stage:

| Stage | Check |
|---|---|
| `checkout` | Shell overrides, `origin` address, fetch, clean clone, commit on `main` |
| `applied record` | Committed record with exactly its three fields, and a revision on `main` |
| `sign-in` | Tenant, subscription and user sign-in |
| `state capture` | A current, unleased, non-empty, readable state blob with a complete version listing. Credential material in it is reported as such: stop and notify the owner privately without copying values |
| `state identity` | Recorded lineage, serial at least the minimum, no unrecognised resource or output, the signed-in owner's context and the plan, deploy and backend identities, and correct IDs, permissions, grants and outputs for everything present |
| `source export` | Bootstrap sources of the recorded revision, with no `.tf.json` or `*.auto.tfvars` files |
| `initialization` | Terraform version, local backend, default workspace |
| `planning` | Refresh and plan from the unchanged captured copy |
| `freshness` | Unchanged version and ETag, and no lease. Run again |
| `policy` | Plan export, plan consistency and D11 |
| `temporary files` | The temporary directory could not be created privately or removed. The verdict prints its path if it still exists: delete it |

A process killed from outside can leave a `denz-bootstrap-check-*` directory in `%TEMP%`. It holds a copy of bootstrap state: delete it.

A clean verdict does not resolve a failed or uncertain guarded apply. Sign-off still needs its reviewed diagnosis, and the next guarded apply stays blocked.

**After every bootstrap apply**, update the applied record by PR: `revision` is a commit on `main` whose `infra/bootstrap` tree equals the applied one, `lineage` is the state lineage and `minimumSerial` the serial read back after the apply. Agents ask the owner to confirm the exact change in the conversation before merging it. The merge queues a `deploy-dev` run, which the owner may approve or reject.

## Owner authority for a single saved plan

This applies a plan made by [`bootstrap local plan`](#planning-inspection-and-native-plan-provenance) for a first bootstrap, or by [`bootstrap native remote plan`](#native-remote-planning) for established state. **No other first bootstrap may be prepared while this foundation exists.** The legacy success in the attempt record neither blocks nor authorizes an apply.

1. Before delegating, require independent security clearance of the procedure and the exact helper being loaded. The owner personally signs in and, in a private terminal, checks the intended profile, Azure cloud, tenant, subscription, bootstrap checkout and `default` workspace. Use Terraform 1.14.9, the locked providers and a clean PowerShell 7.4+ shell. Unset Git, Terraform, ARM and Azure execution or trace overrides, including `GIT_TRACE*`, `GIT_CURL_VERBOSE` and `TF_LOG*`. Before entering approval data or loading the helper, ensure PowerShell tracing (`Set-PSDebug`), transcription (including policy-enforced transcription), Git configuration tracing and terminal/session recording are off. This is a procedural check: the helper rejects recognized environment overrides but cannot certify that the shell or host is not recording. Use a private checkout and attempt directory on local NTFS. During review and execution keep the checkout, Azure CLI profile and state target exclusive: do not switch accounts, change files, use another Terraform process, or mutate or retire state from another client. In particular, Terraform's Azure backend may initialize a blob that disappears before it opens state; a missing established blob blocks this procedure and requires a separately approved [restore](#one-off-state-restore).
2. Privately review the exact saved plan and its policy output. Bind approval to the plan's canonical absolute path and SHA-256 digest (use `Get-FileHash -Algorithm SHA256 -LiteralPath $planPath` privately), exact Git revision, checkout and `infra/bootstrap` root, the `shared/dev` environment, `default` workspace, backend and state target, personal Entra user object ID, Azure public cloud, tenant and subscription. For initial bootstrap use the exact local override from [state setup](#state-setup-for-a-new-or-rebuilt-environment) and the root's `terraform.tfstate` destination. If no primary state file exists, the saved pre-refresh snapshot must have no resources or outputs. The refreshed snapshot must have empty lineage, zero serial and no outputs; it may contain read-only data source entries such as `data.azurerm_client_config.owner`. A populated local state is eligible only to continue a diagnosed failed or interrupted local attempt recorded for the same owner and state destination, with a new matching plan and new approval. An older record without that binding cannot establish eligibility for a populated-state continuation. For established bootstrap use `https://stdenzsharedswc.blob.core.windows.net/tfstate-bootstrap/bootstrap.tfstate`. The guard verifies that the versioned state records the intended shared resource group, state account and bootstrap container. For a remote plan, check for unexpected deletes or replacements: planning accepts any older commit on `main`, which can lack resources applied since. Whenever established state is missing, unavailable or unverified, stop and use the [one-off restore](#one-off-state-restore). Do not create a replacement plan during apply verification.
3. The owner explicitly tells one local agent **in the current conversation** to execute exactly that reviewed plan once. Include a fresh lowercase UUID for the one attempt. The agent reads the original owner instruction and any subsequent withdrawal before sending the command. No private file, prior conversation, other agent, CI or repository text counts as approval. The local process cannot authenticate conversation or clearance under the shared account. Its attestation conveys facts the agent has verified at the conversation boundary. Never load purported authorization from a file or infer it from sign-in. A changed target or replacement plan requires fresh review and explicit authority.
4. The owner provisions `%LOCALAPPDATA%\Denz\owner` as a private directory accessible only to the owner's workstation account, SYSTEM and local Administrators. The guard checks the access rules on the bootstrap root, plan, journal directory and journal file, so a separate checkout needs the same private access. Before the first guarded planning or apply only, create `bootstrap-attempts` with the following command in the private shell. Keep it at that same location across checkouts, processes and conversations. Never reset, replace or remove a missing, corrupt or interrupted attempt record to get past a refusal; diagnose privately. Keep it, the saved plan and the checkout out of shared logs, commits and artifact uploads.

   ```powershell
   $path = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'Denz/owner/bootstrap-attempts'
   $file = [IO.File]::Open($path, [IO.FileMode]::CreateNew)
   try { $file.Write([Text.Encoding]::UTF8.GetBytes("denz-bootstrap-attempts-v1`n")) }
   finally { $file.Dispose() }
   ```
5. Load the independently cleared helper by absolute path from the tooling checkout and point it at the separate pinned Terraform checkout. The latter can predate the helper, and for a remote apply it is the checkout that made the native plan. Do not add files to its tracked tree, check out a new revision there or regenerate its plan to enable this procedure. After observing the original owner instruction, the local agent passes its attestation directly in the private shell:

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

     The example is local. For remote approval use `Backend = 'remote'` and `StateVersion` and `StateETag` in place of `StateDigest`, taken from the identity native planning returned (`$stateETag, $stateVersion = $stateIdentity -split ' '`). Include `DiagnosedAttempt` only for the actual diagnosed attempt. For both modes, clearance names the exact `bootstrap apply` procedure, status `independently cleared` and clean tooling revision. Exclusivity names the same procedure and conversation with status `verified exclusive` and a matching context: `Target` is `StateTarget`, `Source` is `PlanPath`, `SourceEvidence` is the plan digest, and `TargetEvidence` is the local digest or `absent`, or the reviewed remote ETag followed by a space and version ID.

     `PlanName` is the basename of an ignored `.tfplan` directly in the bootstrap root. The guard requires a private native planning record bound to the file digest, path, exact checkout, owner and state evidence. A snapshot plan cannot be used for local or remote apply, even if copied, renamed, policy-checked or selected by the owner. The guard also checks embedded sources, locks, workspace, backend and prior state, reruns policy and verifies the signed-in owner and state again. It claims before invoking only `terraform -chdir=<approved bootstrap root> apply -input=false <approved saved plan>`. Report its fixed one-line action and outcome. `succeeded` requires successful Terraform exit and a state readback with every recognised resource and output; anything less is uncertain and blocks further applies until diagnosed. A failed or uncertain apply may have made changes; retain all recovery material, the plan and the record. Diagnose privately, including a check for `errored.tfstate` in the root, before a fresh plan, policy review and new approval; if remote state is lost or damaged, use the [one-off restore](#one-off-state-restore). Reuse of the same plan or approval is refused.

     If the guard reports `local backup destination`, stop. Terraform can overwrite `terraform.tfstate.backup`, and the guard refuses an occupied destination even after diagnosis. Privately establish the provenance, lineage, serial and integrity of the primary and recovery material. Under separate recovery authority, the agent protects and verifies surviving copies before any approved change. Treat links, ambiguous entries and unreadable recovery material as unresolved. Keep the primary unless a separately reviewed recovery action requires changing it.

The helper ends after one bootstrap apply attempt. The owner separately decides when to set up or restore state or remove local copies. CI checks bootstrap offline. Local bootstrap approval cannot apply dev compute or approve a protected GitHub deployment; `deploy-dev` still waits for the owner in the UI.

## Customer tenant and identity

The customer tenant `ciamdenzdeveu` is part of the bootstrap root (`infra/bootstrap/tenant.tf`). Its app registrations are the separate root `infra/identity`. Each has its own saved plan and its own approval: a bootstrap approval never covers an identity change, and an identity approval never covers a bootstrap change. CI checks both roots offline only. The sign-up/sign-in user flow is a one-time step outside Terraform, done by the owner or by the agent at the owner's request.

### Creating the tenant

1. Confirm by an authenticated read that the `Microsoft.AzureActiveDirectory` provider is registered in the subscription (`az provider show --namespace Microsoft.AzureActiveDirectory --query registrationState`). Registration needs its own approval; planning never registers providers.
2. Follow [Changing the established bootstrap](#changing-the-established-bootstrap). The guarded apply allows 60 minutes, and tenant creation can take 30.
3. Right after the apply, run [native remote planning](#native-remote-planning) again on the same commit. It must report no changes before the applied record is updated. If it shows a change to the tenant, apply nothing to clear it: correct the cause in code by PR and require a native plan from that commit without changes. The applied record then names the corrected commit, which the owner approves together with the correction.
4. Read the tenant id once with `az resource show --ids <tenant resource id> --api-version 2023-05-17-preview --query properties.tenantId`, and compare it with the `issuer` in `https://ciamdenzdeveu.ciamlogin.com/<tenant-id>/v2.0/.well-known/openid-configuration`. Add it to `infra/identity/env/dev.tfvars` by PR.

The owner who creates the tenant is its first administrator. Add no other.

### After a failed or uncertain tenant creation

Retry nothing and approve no deployment. First look for `errored.tfstate` in the root that ran the apply: if it exists, keep it, and do the [one-off restore](#one-off-state-restore) first. Then establish privately whether the tenant exists in Azure and has finished provisioning, and whether state holds it as tainted. While it is tainted, the drift check, protected verification and native planning stop as incomplete, and `prevent_destroy` blocks a replacement. Until the outcome is established, no fallback and no import may be proposed.

| Found in Azure | Correction the owner decides on |
|---|---|
| Tenant exists, is complete and matches the code | `terraform untaint azapi_resource.external_tenant` |
| No tenant | `terraform state rm azapi_resource.external_tenant`, if state holds it; then plan again or use the fallback |
| Tenant exists but is incomplete or different | Change no state until the owner has decided what happens to the tenant. Only the owner deletes it, by hand |

The correction is a one-off, not tooling. A reviewer separate from the author clears the exact command, the owner approves one attempt, and the state version before it is noted for a restore. Afterwards read the state back and confirm that only this entry changed. Then a native plan that names the diagnosed attempt must show no changes (after `untaint`) or exactly the expected creation. An import comes only after the fix in the [tenant fallback](#tenant-fallback-create-by-hand-and-import). Update the applied record only once the tenant is in state and that plan is clean.

### Tenant fallback: create by hand and import

Only after the diagnosis above has established that no tenant was created and state holds no entry for it (an `import` block does nothing for an address already in state). The owner decides, then creates the tenant in the Entra admin center with the same name, location, country, display name, SKU and resource group.

**The guarded procedure refuses the import today.** A saved plan with an `import` block lists the tenant in its previous state, while the captured state lacks it, so native planning stops with `established state changed` and leaves no usable plan. Neither the tenant nor the state changes. Do not work around the refusal: never import with `terraform import` or a plain apply.

1. First, a separate reviewed PR changes the safety check in `infra/owner/local-apply.ps1`. It ignores only `azapi_resource.external_tenant`, and only when the plan marks it as importing and the captured state lacks it. Its `test-owner.ps1` cases show that this import passes and that every other difference is still refused: another address, a tenant already in state, or an entry not marked as importing.
2. After that PR is merged and cleared, add this block to `infra/bootstrap` by PR:

   ```hcl
   import {
     to = azapi_resource.external_tenant
     id = "/subscriptions/6a803e98-cebf-4e80-abac-1dc32db85b80/resourceGroups/rg-denz-shared-swc/providers/Microsoft.AzureActiveDirectory/ciamDirectories/ciamdenzdeveu?api-version=2023-05-17-preview"
   }
   ```

3. Plan and apply it from `main` by the guarded procedure, under its own approval. An approval for tenant creation or for this manual fallback covers no import. If the intended tenant or state cannot be verified, import nothing.

Until the import is applied, the tenant stays outside state: approve no deployment, and apply no bootstrap plan that would create it.

### Identity state setup

Once, before the first identity plan, under its own approval: no tenant, fallback or plan approval covers it. If the intended state or tenant cannot be verified, set up nothing. A missing or damaged state that existed before goes to the [one-off restore](#one-off-state-restore), never to a new init.

1. Confirm by authenticated read that the blob `identity-dev.tfstate` in `tfstate-bootstrap` is absent and has no versions, deleted versions or snapshots, as in step 2 of [state setup](#state-setup-for-a-new-or-rebuilt-environment).
2. Copy only `infra/identity/backend.tf` and `infra/identity/env/dev.backend.hcl` from a clean checkout of `main` into an empty directory, and run `terraform init -input=false -backend-config=dev.backend.hcl` there once.
3. Verify a valid, versioned, empty state at that blob, with no lease, and note its lineage for the checks below.

### Identity plan and apply

Run from a clean checkout of `main`. Planning takes no lease and needs no approval; applying needs one. The provider uses the owner's own Azure CLI session in the external tenant; no credential is stored. The backend stays pinned to the workforce tenant.

```powershell
az login --tenant <external-tenant-id> --allow-no-subscriptions
az account set --subscription 6a803e98-cebf-4e80-abac-1dc32db85b80
```

1. Verify the signed-in owner, the external tenant id in `env/dev.tfvars`, the workforce backend and the revision. Use a fresh PowerShell 7 shell for this procedure and check that nothing overrides it:
   - no environment variable starting with `TF_`, `ARM_`, `AZURE_` or `AZAPI_`, and no `TERRAFORM_CONFIG`: `Get-ChildItem Env: | Where-Object Name -Match '^(TF_|ARM_|AZURE_|AZAPI_|TERRAFORM_CONFIG$)'` returns nothing;
   - no Terraform CLI configuration: neither `$HOME/.terraformrc` nor `$env:APPDATA/terraform.rc` exists, and `$env:APPDATA/terraform.d` holds no `*.tfrc` or `*.tfrc.json` file;
   - no `*.auto.tfvars` or `*.auto.tfvars.json` file in `infra/identity`.
2. Check the state blob before Terraform opens it, and note its version and ETag:

   ```powershell
   $blob = '--account-name', 'stdenzsharedswc', '--container-name', 'tfstate-bootstrap', '--name', 'identity-dev.tfstate', '--auth-mode', 'login', '--only-show-errors'
   az storage blob show @blob --query '{etag:properties.etag, version:versionId, lease:properties.lease.state, size:properties.contentLength}'
   az storage blob download @blob | ConvertFrom-Json | Select-Object lineage, serial, @{ n = 'resources'; e = { @($_.resources).Count } }
   ```

   The blob must exist, be unleased, have the lineage noted at state setup and, after the first apply, hold resources. If it is missing, empty or leased, stop here and run no Terraform command: diagnose, and restore a lost state under its own approval.
3. Plan without a lease into a private directory outside the checkout, and check the plan:

   ```powershell
   terraform -chdir=infra/identity init -input=false -lockfile=readonly -backend-config=env/dev.backend.hcl
   terraform -chdir=infra/identity plan -input=false -lock=false -var-file=env/dev.tfvars "-out=$plan"
   terraform -chdir=infra/identity show -json $plan > $export
   pwsh -NoProfile -File infra/policy/plan-check.ps1 -PlanPath $export -Environment identity
   az storage blob show @blob --query '{etag:properties.etag, version:versionId, lease:properties.lease.state, size:properties.contentLength}'
   ```

   If the policy check fails, do not present the plan for approval. After the policy check, the version and ETag must be the ones from step 2. Otherwise discard the plan, never present it, and diagnose.

   **Accepted risk** (owner decision, 2026-12-23), as for native bootstrap planning: if the state is lost while Terraform runs, Terraform may write an empty one. Never accept an empty state as established. Stop, diagnose the blob and its versions, and use the [one-off restore](#one-off-state-restore) under its separate approval, never a new setup. For this root, its final check is an identity plan without changes.
4. The owner privately reviews the plan and confirms that:
   - the Android app's API grant is only `Data.ReadWrite`;
   - its Microsoft Graph grant is only `openid` and `offline_access`;
   - the only pre-authorised client of the API is Denz Android;
   - public client fallback is off.

   The owner then approves it in the conversation by its SHA-256, target tenant and revision. The same approval names the plan and its export for deletion in step 6. A replaced plan, or another tenant, environment or revision, needs a new approval; until then change nothing.
5. Verify the plan's digest, the target tenant and the state, then run `terraform -chdir=infra/identity apply -input=false $plan`, exactly that file, under the owner's sign-in. Create no credential and grant CI nothing for it. The state lock stops a parallel apply. Terraform refuses a plan whose state changed since it was made, including one already applied, without changing anything; a new plan then needs a new approval. A failed or interrupted apply stops the rollout until its result is known.
6. `terraform -chdir=infra/identity plan -input=false -lock=false -detailed-exitcode -var-file=env/dev.tfvars`, with the same checks of the state blob before and after, must report no changes (exit `0`). Then delete the plan and its export.

PRs carry only a redacted summary. Copy the outputs into the app and backend settings by PR.

### User flow

The owner sets it up once in the Entra admin center of the external tenant, or asks the agent to do it through Microsoft Graph under the owner's Azure CLI sign-in to that tenant:

1. Enable Email one-time passcode as a local-account method.
2. Create one user flow "Denz sign-up and sign-in" with Email one-time passcode only: no password, no social providers, and no collected attribute but the email.
3. Link "Denz Android (dev)" to that flow.

After setup and after every identity change, check it. Run both requests and save each JSON response, either in Graph Explorer, signed in to the external tenant with consent to `EventListener.Read.All`, or by the agent under the owner's Azure CLI sign-in:

- `GET https://graph.microsoft.com/v1.0/identity/authenticationEventsFlows`
- `GET https://graph.microsoft.com/v1.0/identity/authenticationEventsFlows/{id}/conditions/applications/includeApplications`

```powershell
pwsh -NoProfile -File infra/identity/scripts/check-user-flow.ps1 -FlowsPath <flows.json> -ApplicationsPath <applications.json> `
    -AndroidClientId <android client id> -TenantId <external-tenant-id> -Subdomain ciamdenzdeveu
```

It signs in nowhere. With `-TenantId` and `-Subdomain` it also requires the public issuer to be the one the API accepts. Put the verdict in the PR.

## Storage posture, isolation, and versions

- Run `pwsh -NoProfile -File infra/owner/verify.ps1 StateStorage` after state setup. It checks ARM policy, HTTPS, version and retention settings, authenticated state readability, specific anonymous denials for both container listing and ranged state reads, and the complete shared resource and diagnostic settings inventory. Use an OpenSSL-backed `curl` capable of offering TLS 1.0 and 1.1, as for the dev verifier. A local protocol or connection error is not peer refusal. On Windows (2026-12-23), the OpenSSL-backed `curl` from the official MSYS2 base archive worked: download `msys2-base-x86_64-20261216.sfx.exe` from the [2026-12-16 release](https://github.com/msys2/msys2-installer/releases/tag/2026-12-16), verify its SHA-256 is `A05733F07E50A41649316ED7D850F50ECAF1750B2A1BFBA3FD31F9D9DFE41024`, extract it to a temporary directory without installing, and use its `curl`. Windows' own `curl` (Schannel, cannot offer TLS 1.0/1.1), Git for Windows' `curl` (Schannel only) and curl.se 8.24.0_4 (LibreSSL, `no protocols available`) did not. This `curl` writes a real file named `NUL`, so `denz-tls-*` folders can stay in `%TEMP%` after `StateStorage`; they hold only anonymous response headers and can be deleted. The shared-key check establishes explicit ARM policy only; key- and SAS-denial handling is exercised with synthetic responses. Do not retrieve real keys or send signed probes. `deploy-dev` independently checks dev storage and inventory.
- For roleless authentication evidence, use a separately authorized personal Entra test user with no state data role, signed in under a different private `AZURE_CONFIG_DIR` on the same tenant and subscription. From the owner's normal configuration run `pwsh -NoProfile -File infra/owner/verify.ps1 NoStateRole -RolelessConfig $rolelessConfig`. The target must be readable and stable for the owner before and after the test; the other identity must receive `AuthorizationPermissionMismatch`. The grants check verifies the plan and deployment scopes. An eligible live PR verifies the plan identity's reads after the CI handoff. A separately approved run verifies deployment writes only after a protected deployment runs. Evaluate prohibited writes and deletes as grant boundaries without exercising them on established state.
- Disposable recovery and lease verification use only a separately approved fresh `owner-proof-<32 lowercase hex>.tfstate` key in the dev state container. Creating a proof blob, writing a successor, acquiring a test lease and cleaning up each require the matching cleared procedure and separate authority. Keep the proof state resource-free. Cleanup removes only the current proof blob; its versions remain because the owner role cannot delete versions. `Recovery -DisposableBlob $proofName` in `verify.ps1` is a read-only comparison of that disposable blob's previous and current versions, not permission to restore. A contention check must verify `LeaseAlreadyPresent` and unchanged ETag and size while releasing only its own lease. Never break an established lock or overwrite established state to demonstrate recovery. The owner request function refuses every method except GET and HEAD on both state containers, apart from acquiring and releasing a lease on such a proof blob. Task 6.10 also rehearses the [one-off restore](#one-off-state-restore) on disposable state.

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

Pass the run ID and applied commit SHA of the last `deploy-dev` run on `main` whose protected Terraform apply succeeded. Run this after each deployment and again before each later approval. For the first deployment, complete the owner bootstrap and initial CI state checks before approval and run it immediately afterwards. A later publish or smoke failure does not make an older green run authoritative. The history is inconclusive, which blocks diagnosis and sign-off, when apply intervals overlap or are ambiguous, run evidence is malformed, a later apply succeeded or may have changed dev, or the combined apply and output validation step failed.

```powershell
pwsh -NoProfile -File infra/owner/verify.ps1 Package -Revision $appliedSha -RunId $appliedRunId
```

Run protected verification from any clone, under the same conditions as the [repeatable drift check](#repeatable-bootstrap-drift-check) and with `gh` signed in. Its only inputs are the deployed revision and its `deploy-dev` run ID:

```powershell
pwsh -NoProfile -File infra/owner/verify.ps1 Protected -Revision $appliedSha -RunId $appliedRunId
```

It needs no approval, clearance, attempt record, receipt, retained copy or prepared checkout, and approves nothing. The agent may run it. It confirms that the run is the latest successful apply on `main`: a newer run that is still waiting, or that was rejected, cancelled or expired before any step ran, does not count; one whose apply started without verified success does. It then runs the repeatable bootstrap drift check, plans the dev root exported from Git at that revision against a temporary copy of dev state with a local backend (GET and HEAD only, same version and ETag checks), and compares the app and ordinary site settings in memory (one read-only POST lists the app settings). Unlike the bootstrap drift check, which also reports the differences Terraform found on refresh (`resource_drift`), this command judges dev by the planned changes only, so a refresh difference that needs no change is not listed. The temporary directory is removed on every exit. A process killed from outside can leave a `denz-protected-check-*` directory in `%TEMP%`: delete it.

A correctly shaped health response with a stale running SHA after a publish failure, or a correctly shaped degraded `503`, still permits drift diagnosis and evaluation of a restricted correction. Clean sign-off requires a healthy `200` for the exact applied SHA, and `Package` also requires that exact healthy SHA. Malformed health evidence blocks verification.

| Exit | Verdict | Meaning |
|---|---|---|
| `0` | `Clean` | Both plans and the protected comparison match the deployed revision |
| `2` | `Confirmed drift` or `Correction plan limited to confirmed drift` | Drift is unresolved. Only resource addresses and fixed setting categories are listed. It blocks unrelated changes and grants no authority to repair |
| `1` | `Protected verification: incomplete (<stage>)` | No result and no sign-off |

The stages are `checkout`, `applied record`, `deployment` (run history and the revision on `main`), `correction` (candidate revision), `sign-in`, `health`, `settings`, `freshness` and `temporary files`, plus the [drift check stages](#repeatable-bootstrap-drift-check) prefixed with `bootstrap`, `dev` or `correction` for the root concerned. `correction drift` means there is no drift to correct, `correction scope` that the candidate plan changes more than the confirmed drift and `correction settings` that the drift changed during the review.

To review a correction while it waits at the `dev` approval, add `-CorrectionRevision $candidateSha`. The candidate must be on `main`, descend from the applied revision and differ from it, among the paths `deploy-dev` acts on, only in `infra/*.tf`. `infra/owner/**`, Markdown files and everything outside those paths are ignored. A passing review returns `2`; it never approves a deployment. With bootstrap drift the candidate is not planned.

Only **confirmed drift** permits a narrowly reviewed correction based on the last applied revision. The candidate must be a clean descendant and its effects limited to confirmed drift. For hidden settings, require an in-place site update with the complete intended settings; reject a no-op, replacement or new settings intent. Ordinary approvals remain blocked. With bootstrap drift, correct the bootstrap first with its own [natively planned](#native-remote-planning), reviewed and approved apply; the dev correction waits. Never change settings in the portal to clear drift. Only the owner can approve the exact corrective `main` run in the protected GitHub `dev` environment. After it applies, verify the job for that SHA and rerun Protected verification with the new revision and run ID. Sign-off needs a fresh clean bootstrap drift check, clean dev plan and successful protected comparison against the newly applied revision.

`Package` needs a clean clone on `main`. It runs the [effective grant check](#effective-grants) against the committed baseline, with the same exit codes for a discrepancy and the same printed limitation, then checks the private container, correlates the single current release package's deployment interval and assembly revision with the successful run and health SHA, and uses Entra blob properties to pin the target and ETag. It requests a byte of the exact same URL anonymously without bearer token, SAS, cookies or redirects and requires a specific Azure Storage denial. It rechecks the authenticated properties and running revision. A missing or ambiguous package, unauthenticated content, unrelated denial, or changing target prevents sign-off. The package is inspected in memory without loading its assembly for execution. Report outcome only.

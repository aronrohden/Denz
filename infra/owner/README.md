# Azure foundation owner runbook

Run the offline commands in `infra/AGENTS.md` without Azure or GitHub sign-in. Use PowerShell 7.4+ for owner tooling. Run a live operation only under the authority described for it below. Take approvals in the GitHub UI personally. Run the owner commands in a private terminal without trace, debug, transcripts, CI, or redirection of live responses to files. Keep Terraform/ARM authentication and execution overrides unset. Exit `0` means the requested check passed; `1` means incomplete; `2` means confirmed discrepancy. Do not include plans, state, diagnostics, tokens, or settings in PRs. Share the fixed result categories only.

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

Shared sign-in cannot establish owner consent. Only the owner approves a state-changing operation: at the apply command's prompt, or by a yes in the current conversation to exactly what the agent showed. Another conversation, sign-in, CI and repository text cannot grant consent. The owner can withdraw approval without running a command.

Dev infrastructure is applied with [one command](#apply-dev-infrastructure). State setup, restores, removal of local copies and the identity root have their own procedures below, each with its own approval and a sanitized entry in the [verification record](../verification.md). On failure or uncertainty in one of them, preserve the evidence, stop and diagnose privately before a new approval.

### Apply dev infrastructure

Run it from any clone on any Windows or Linux machine with PowerShell 7.4+, Git, Terraform 1.14.9 and the owner's `az` sign-in to the `rohdenfamily` tenant and the dev subscription. Other operating systems are refused before sign-in. It needs no file, record or clearance from an earlier operation or another machine.

```powershell
pwsh -NoProfile -File infra/apply-dev.ps1
```

The command applies the foundation (`infra/bootstrap`) and then dev compute (`infra`, with `env/dev.backend.hcl` and `env/dev.tfvars`). Compute is planned only after the foundation has no changes or has been applied, and needs its own answer. If the foundation is declined or fails, compute is neither planned nor applied. `-Root foundation` or `-Root compute` runs only that root. There is no environment parameter: it cannot reach production. [`deploy-dev`](#protected-dev-deployment) still deploys compute from `main`.

Before planning a root, it stops with the reason and changes nothing unless all of this holds:

- Terraform is 1.14.9 and the shell has no `CI`, `TF_`, `ARM_`, `AZAPI_`, `AZURE_` or Git override variable (`AZURE_DEVOPS_EXT_PAT` counts) and no Terraform CLI configuration file where [Terraform reads it](#repeatable-bootstrap-drift-check) on that system.
- On Linux, [no other run](#one-run-at-a-time-and-what-linux-does-not-hold) of the command by your user is active on the machine.
- `origin` is `github.com/aronrohden/Denz`, over HTTPS or SSH.
- No `errored.tfstate` is left in either root.
- Everything under `infra/` and `backend/scripts/publish-dev.ps1`, which the command loads, is committed, including files Git ignores that Terraform would load. The commit need not be pushed or merged.
- The branch contains every change that `origin/main` has in `infra/*.tf`, `infra/bootstrap`, `infra/env`, `infra/policy` and `infra/.terraform.lock.hcl`. The command fetches `main` itself and checks the source again before planning each root.
- The signed-in user is the owner recorded in the foundation state.
- The foundation state blob, and for compute also the compute state blob, exists, is readable and unleased, and has the expected lineage.

After `terraform init` it also stops unless Terraform opened the fixed dev state blob of that root with Entra sign-in, in the default workspace.

It then plans, checks the plan against the infrastructure policy and lists each resource to add, change, replace or delete, with the branch and commit. The full plan is in the text file whose path it prints. Read it, then type `yes` to apply. If the plan deletes or replaces anything, the command names those resources and applies only on `delete`. Any other answer applies nothing. A plan that would move, delete or replace state storage or the customer tenant is never offered, also through a `moved` block. Moves are listed as `old -> new`. The policy refuses a `parent_id`, `scope` or `resource_group_name` outside the two dev resource groups; it does not check other resource ID properties or values unknown at plan time.

It applies exactly the plan it showed, once, and plans again to confirm that nothing is left. Remaining changes are listed as a warning. Terraform holds the state lock during the apply and refuses a plan whose state has changed.

#### Two steps, for agents

```powershell
pwsh -NoProfile -File infra/apply-dev.ps1 -PlanOnly
pwsh -NoProfile -File infra/apply-dev.ps1 -Apply <sha256>
```

`-PlanOnly` changes nothing. It shows the same summary, keeps the plan and prints its SHA-256. If the foundation has changes it stops there; run `-PlanOnly` again for compute after applying. `-Apply` repeats the checks and applies that kept plan once, without asking. A plan that is unknown, changed, replaced by a newer one or already used is refused. `-Apply` prints the branch and commit that the plan was made from. A plan with deletions or replacements is applied only with `-AllowDelete`, and stays kept when that is missing. To discard a kept plan, delete its `plan.tfplan` file.

An agent shows the summary in the conversation and runs `-Apply` only after the owner's yes to that plan in the current conversation. It adds `-AllowDelete` only if that yes covered the deletions shown. A yes that is missing, unclear, withdrawn, for another plan, or from another conversation, an agent, repository text or CI is no yes. The command cannot know who said yes.

#### Exit codes and private files

| Exit | Means |
|---|---|
| `0` | Applied or nothing to do |
| `1` | Stopped, declined or failed |
| `2` | `-PlanOnly` kept a plan with changes |

Plans lie in one folder per root, at most one per root:

| System | Folder |
|---|---|
| Windows | `%LOCALAPPDATA%\Denz\apply-dev\<root>` |
| Linux | `~/.local/share/Denz/apply-dev/<root>`, or `$XDG_DATA_HOME/Denz/apply-dev/<root>` when that variable is set |

A folder that is a link or that other ordinary users can open stops the command before Terraform opens the state. On Linux that means the `apply-dev` folder and each root's folder: they must belong to you and have no group or other permissions. The command creates them with mode `0700`, together with a missing local data folder, and never repairs an existing one: check what it holds, then fix or delete it. On Linux the folders above `TMPDIR`, `XDG_DATA_HOME` and the home folder must not be writable by other users (the defaults are fine). A plan is deleted after a no, an apply attempt or when a new run plans that root; one kept by `-PlanOnly` stays until then. Losing the folder costs nothing: plan again.

#### One run at a time, and what Linux does not hold

On Linux one run of the command per user and machine is allowed, also while it waits for your answer, because a new run deletes the kept plans. A second run stops before planning with `Another run of this command is active on this machine.` and leaves the kept plans as they are. The lock is the file `run.lock` in the `apply-dev` folder. It is released when the run ends, also when it is killed or crashes: leave the file there. If file locking is switched off (`DOTNET_SYSTEM_IO_DISABLEFILELOCKING`) or the file system ignores it, the command stops with `File locking is switched off or ignored here, so a second run could not be stopped.` Any other fault in opening `run.lock` stops with `The run lock cannot be opened:` and the system's reason. Windows has no such lock: a plan that a second run deletes or replaces makes the first stop with `The plan is gone` or `The plan file differs from the one shown`, and a plan being applied cannot be deleted.

The plan is compared with the one shown immediately before the apply. On Windows the file then stays locked until the apply ends. A file hold on Linux stops no other program: a change that another program of your own user makes after that comparison is not prevented. That account can already change Azure directly.

On Linux, also:

- Keep the clone inside a home folder that other users cannot open. Terraform writes `errored.tfstate` into the clone with your umask.
- Over SSH, run the command inside `tmux` or `screen`. A dropped session ends Terraform during an apply, which can leave a lease on the state and partial changes, as closing the console window does on Windows.

### After a failed or stopped apply

| The command says | Do |
|---|---|
| `foundation apply failed` or `compute apply failed` with Terraform's error | Fix the cause and run the command again. Terraform kept what it created, and the new plan holds only what is left. Nothing has to be cleared first |
| `Terraform could not save the state to Azure` or `Unsaved state exists` | Keep `errored.tfstate`. It may be the only record of what was created. [Restore it](#one-off-state-restore) on that machine before anything else is applied. Other machines cannot see the file, so nothing stops them |
| `state is in use` | Wait until the other apply or deployment has finished, then run again. Do not break the lock |
| `Another run of this command is active on this machine` | Finish or stop that run, then run again. Do not delete `run.lock` |
| `Saved plan is stale` | The state changed after planning. Run again and read the new plan |
| `The <name> state in Azure is not usable` | Never create a new state. Diagnose the blob and its versions and [restore it](#one-off-state-restore) |
| `main has infrastructure changes that this branch lacks` | Merge `origin/main` and run again |

Errors stay on the local terminal. Pull requests carry only a redacted summary, without plans, state, diagnostics or identifiers, because the repository is public.

### State setup for a new or rebuilt environment

Use this only when the state never existed, or the owner confirms in the conversation that the environment and its state account were deliberately removed. If the state account still exists, so do its blob versions: continue from the established state. **While this foundation exists, never prepare or approve a first bootstrap.** It would plan to create resources that already exist, and no code blocks it.

1. Bootstrap only. The owner selects the `rohdenfamily.onmicrosoft.com` Azure context in the reviewed subscription. The agent verifies the required provider registrations (`Microsoft.Storage`, `Microsoft.ManagedIdentity`, `Microsoft.Web`), the absence of both resource groups and all three available global names. Any registration needs separate approval. Resolve a collision through `/opsx-update`. Run `pwsh -NoProfile -File infra/owner/verify.ps1 Preflight`, which checks the registrations, the absent groups and the names. In a clean checkout of `main`, apply with local state by plain Terraform, with the plan and its export in a private directory outside the checkout:

   ```powershell
   Set-Content infra/bootstrap/backend_override.tf "terraform {`n  backend `"local`" {}`n}"
   terraform -chdir=infra/bootstrap init -input=false -lockfile=readonly
   terraform -chdir=infra/bootstrap plan -input=false "-out=$plan"
   terraform -chdir=infra/bootstrap show -json $plan > $export
   pwsh -NoProfile -File infra/policy/plan-check.ps1 -PlanPath $export -Environment bootstrap
   terraform -chdir=infra/bootstrap apply -input=false $plan
   ```

   Run the last line only after the policy check passed and the owner approved that exact plan. This creates the state account. Wait for grant propagation.
2. Confirm by authenticated read that the target blob is absent and has no versions, deleted versions or snapshots. List the container with `include=versions,deleted,deletedwithversions,snapshots,uncommittedblobs` and read to the last page. The existing listing helper asks only for `versions,deleted`, so it is not sufficient. Anything found means the state is established: stop, and use the [one-off restore](#one-off-state-restore) if it is damaged. A missing established state is never replaced this way.
3. Bootstrap only. Copy the local state to a private backup outside the checkout and verify that its digest matches before anything removes the override. Confirm that neither the backend configuration nor the shell enables automatic blob snapshots. The approval for this one attempt names deletion of the override and the writes Terraform makes before it asks for confirmation: a zero-byte blob, a lease and an empty state. Run `Remove-Item infra/bootstrap/backend_override.tf`, because Terraform keeps using local state while the override exists. Then run one `terraform init -migrate-state` and answer only the expected question about copying to the empty destination.
4. Verify the remote default workspace, lineage, inventory and released lease. The remote serial must be at least the local one; Terraform normally advances it by one.
5. Put the new lineage in `$foundationStateLineage` in `infra/owner/check-common.ps1`, and after rebuilding dev compute state put its new lineage in the `compute` entry of `$devRoots` in `infra/apply-dev.ps1`, by PR, run the [repeatable drift check](#repeatable-bootstrap-drift-check) and require clean. Then [remove the local copies](#removing-local-copies).
6. Any other root (dev, the [identity root](#identity-state-setup), prod): run one approved plain `terraform init` from an empty root that holds only the backend. Verify a valid, versioned, empty state before CI may read it.
7. After any failure, interruption or unexpected prompt, stop, keep both sides and diagnose. Never retry, overwrite, delete or unlock without new approval.

No code enforces the absence check, the expected question or the result, and no attempt record or receipt is kept for steps 2–7.

### One-off state restore

No tool restores bootstrap or dev state. Overwritten blob versions stay until deleted, and deleted blobs, versions and containers stay recoverable for 30 days. No owner tool can write or delete state content. A restore needs independent clearance of its exact commands each time.

1. **Diagnose**: stop other writers, including CI. Read the current blob, its lease and its version history with the owner's sign-in. An active lease stops the restore; with its own approval the agent releases the blob lease directly. For bootstrap state, compare with `main` and resolve what any unfinished apply did. Look for `errored.tfstate` in the `infra/bootstrap` root that ran that apply: Terraform writes it when it cannot upload state, so it may be newer than every blob version.
2. **Choose the source**: one exact retained version, or a verified backup (an `errored.tfstate` included), that is valid and has a known serial and resource inventory. Take the newest intact version from before the loss, never an empty state that a later `init` or `plan` wrote. The expected lineage is the one fixed for that root (`$foundationStateLineage` in `infra/owner/check-common.ps1`, and for dev the one in `infra/apply-dev.ps1`). Azure resources are not rolled back. A bootstrap source must hold every resource that was applied, or step 7 cannot be clean; a merged resource that was never applied may be absent. Without such a source, stop and take the recovery to the owner; never create an existing resource again. Anything applied from a branch that is not merged, or created by a failed or uncertain apply, must also be in the source. The drift check cannot see the absence of what `main` does not define. For each recognised address missing from the source, confirm by an authenticated read that it does not exist in Azure; if it exists, stop. For dev, import missing resources through a reviewed change and never create them again.
3. **Copy**: with the owner's permission, save the source and any surviving destination, including a zero-byte one, to private files outside the checkout and verify their digests.
4. **Clear and approve**: a reviewer separate from the author clears the exact commands. The owner then reviews the diagnosis, those commands, the source and its digest, the expected serial, the current destination version and ETag or its confirmed absence, and the way back. The approval covers one attempt.
5. **Write once**: write those exact bytes under the owner's sign-in, on condition that the destination ETag is unchanged (`If-Match`) or the blob is still absent (`If-None-Match: *`). Never use `terraform state push`, `terraform init` or `terraform force-unlock`, and never delete a version.
6. **Read back**: require a new current version with the approved bytes, lineage and serial, no lease, and all earlier versions still present.
7. **Check**: for bootstrap run the [repeatable drift check](#repeatable-bootstrap-drift-check) from `main` and require clean. Drift limited to resources that `main` defines but were never applied, or that were applied from a branch that is not merged, is expected and, despite step 8, does not call for another restore: finish with the [apply command](#apply-dev-infrastructure) or merge the branch. Sign off only after a clean check. For dev require clean [protected verification](#post-deploy-and-pre-approval-verification). In both cases confirm that the current version is still the restored one.
8. **Stop on anything else**: drift, an incomplete check, an interruption or a changed destination blocks sign-off and rollout. Keep the copies and start again at step 1 with new approval. Record the sanitized result. After a matching readback, move a restored `errored.tfstate` out of the root to the private copies; the apply command stops while it is there.

One exception to steps 7 and 8: if dev state was lost in a failed deployment, protected verification stays incomplete until a later deployment succeeds. After a matching readback, and if nothing else is wrong, the owner may approve one deployment once the read-only PR plan explains every difference and creates nothing that already exists. Clean protected verification after that deployment signs off the restore.

### Removing local copies

After a clean check, list every local state, backup, plan and export file, including copies outside the checkout, with its path and digest. The owner approves that exact list. Recheck each digest just before deletion, delete a restore's rollback copy last, and confirm that every listed file is gone. A changed file or a failed deletion stops the removal; continuing needs a fresh list and approval. Backend metadata stays. The attempt records of the removed guarded procedure are deleted with the owner's approval. Remote state and its versions are never removed this way. The one-time deletion of leftover legacy files (design D4, task 6.15) lists paths without opening them, so it has no digests.

Do not remove anything while unsaved state from an apply is unresolved or a restore is unfinished.

### Protected dev deployment

`deploy-dev` runs only from `main` after the owner approves the `dev` environment in the GitHub UI. It uses Terraform's native locking on the versioned dev state and applies only the saved plan that passed the D11 policy in that run; a snapshot plan is never applied. A passing read-only PR plan does not approve a deployment. A missing or zero-byte target requires diagnosis and a separately approved [restore](#one-off-state-restore) even if no history is visible. No deployment approval authorizes initialization, a restore or manual unlock.

If dev state is lost or truncated during a run, the run fails or plans creates against existing resources and uploads nothing; [restore it](#one-off-state-restore) from the retained blob versions under separate approval.

### Changing the established bootstrap

1. Commit the Terraform code together with its entries in the owner tooling. The read-only checks need those entries.
2. Check for unexplained differences with the [drift check](#repeatable-bootstrap-drift-check).
3. [Apply](#apply-dev-infrastructure) the commit. It can be a branch that is not merged yet; merge it soon, because a plan from another branch shows its new resources as deletions.
4. `Bootstrap` compares dev with `main`, so it reports drift from a merge until the apply, and from an apply until the merge. Approve no deployment in between.
5. Require a clean `Bootstrap`. If their exact lists changed, run `StateStorage` and `Grants`; they pass only after the apply.

Limits: a change to an existing role's permissions or to a grant makes the drift check incomplete until it is both applied and merged. A resource removed on purpose stays in the tooling list until it is gone from state. A tainted or deposed instance makes the drift check incomplete; it needs diagnosis and a separately approved state correction.

### Repeatable bootstrap drift check

One command checks whether dev matches `main`: it compares established remote bootstrap state and the live resources with the checked-out commit. Run it from any clone on Windows or Linux, in a PowerShell 7.4+ shell without Terraform, ARM, Azure or Git overrides, under the owner's `az` sign-in. Other operating systems are refused, as by every `verify.ps1` check. There must be no Terraform CLI configuration file where Terraform reads it; a settings folder without one is accepted:

| System | Must not exist |
|---|---|
| Windows | `$HOME/.terraformrc`, `%APPDATA%\terraform.rc`, and `*.tfrc` or `*.tfrc.json` files in `%APPDATA%\terraform.d` |
| Linux | `$HOME/.terraformrc`, and `*.tfrc` or `*.tfrc.json` files in `$HOME/.terraform.d` |

On Linux an unset or empty `HOME` is refused, because Terraform would still find a home folder.

```powershell
pwsh -NoProfile -File infra/owner/verify.ps1 Bootstrap
```

It needs no approval, clearance, exclusivity statement, attempt record or retained copy, because it changes nothing. The agent may run it. Its code gets the security review of task 8.7, and later changes arrive by PR.

The clone must have no modified or untracked files, and its checked-out commit must be on `origin/main`; the command fetches `main` itself. Its `origin` must be `github.com/aronrohden/Denz`, over HTTPS or SSH; any other address is refused before the fetch. It reads the state blob with GET and HEAD only, requires the lineage in `$foundationStateLineage` (`infra/owner/check-common.ps1`), copies the checked-out commit's `infra/bootstrap` sources and provider lock from Git into a new temporary directory with a local backend, plans with refresh there using Terraform 1.14.9, and applies the D11 policy. The blob's version and ETag must be unchanged immediately before planning, after planning and after policy. The command does not open the remote backend, take a lease, change state or keep a plan.

| Exit | Verdict | Meaning |
|---|---|---|
| `0` | `clean` | Live resources match the checked-out commit |
| `2` | `drift` | The listed resource addresses (or `outputs`) differ. It blocks unrelated changes and grants no authority to repair |
| `1` | `incomplete (<stage>)` | No result and no sign-off |

| Dev | Verdict |
|---|---|
| Applied and merged | `clean` |
| Merged, not applied | `drift` |
| Applied from a branch, not merged | `drift` |
| Changed by hand in Azure | `drift` |
| A role definition or grant change that is applied or merged, but not both | `incomplete (state identity)` |

A resource or output that the state lacks or holds beyond what the checked-out commit defines is listed as drift. The check cannot detect a resource that exists only in Azure. An older state shows up as drift if it lacks resources that `main` defines. An `incomplete` verdict names one stage:

| Stage | Check |
|---|---|
| `checkout` | Shell overrides, `origin` address, fetch, clean clone, commit on `main` |
| `sign-in` | Tenant, subscription and user sign-in |
| `state capture` | A current, unleased, non-empty, readable state blob with a complete version listing. Credential material in it is reported as such: stop and notify the owner privately without copying values |
| `state identity` | Established lineage, the signed-in owner's context and the plan, deploy and backend identities, and correct IDs, permissions, grants and outputs for every recognised item present |
| `source export` | Bootstrap sources of the checked-out commit, with no `.tf.json` or `*.auto.tfvars` files |
| `initialization` | Terraform version, local backend, default workspace |
| `planning` | Refresh and plan from the unchanged captured copy |
| `freshness` | Unchanged version and ETag, and no lease. Run again |
| `policy` | Plan export, plan consistency and D11 |
| `temporary files` | The temporary directory could not be created privately outside the clone, or could not be removed. The verdict prints its path if it still exists: delete it |

The temporary directory is a new folder in `%TEMP%` on Windows, and in `$TMPDIR`, or `/tmp` without it, on Linux. On Linux it has mode `0700`. On both systems a temporary folder reached through a link is refused. A process killed from outside can leave a `denz-bootstrap-check-*` directory there. It holds a copy of bootstrap state: delete it.

On Windows the check holds the copied state, the plan and the policy scripts so that no program can write them while they are read. A file hold on Linux stops no other program. The state copy, sources and backend metadata are compared again after planning and after policy, which finds a lasting change. On Linux, a file that another program of your own user changes and puts back between two comparisons, or a plan file it changes while the plan is evaluated, is not detected.

## Customer tenant and identity

The customer tenant `ciamdenzdeveu` is part of the bootstrap root (`infra/bootstrap/tenant.tf`). Its app registrations are the separate root `infra/identity`. Each has its own saved plan and its own approval: a bootstrap approval never covers an identity change, and an identity approval never covers a bootstrap change. CI checks both roots offline only. The sign-up/sign-in user flow is a one-time step outside Terraform, done by the owner or by the agent at the owner's request.

### Creating the tenant

1. Confirm by an authenticated read that the `Microsoft.AzureActiveDirectory` provider is registered in the subscription (`az provider show --namespace Microsoft.AzureActiveDirectory --query registrationState`). Registration needs its own approval; planning never registers providers.
2. Follow [Changing the established bootstrap](#changing-the-established-bootstrap). The apply command sets no time limit; tenant creation can take 30 minutes.
3. The command's confirming plan must report that nothing is left. If it shows a change to the tenant, apply nothing to clear it: correct the cause in code by PR and require a run of the command on that commit without changes.
4. Read the tenant id once with `az resource show --ids <tenant resource id> --api-version 2023-05-17-preview --query properties.tenantId`, and compare it with the `issuer` in `https://ciamdenzdeveu.ciamlogin.com/<tenant-id>/v2.0/.well-known/openid-configuration`. Add it to `infra/identity/env/dev.tfvars` by PR.

The owner who creates the tenant is its first administrator. Add no other.

### After a failed or uncertain tenant creation

Retry nothing and approve no deployment. First look for `errored.tfstate` in the root that ran the apply: if it exists, keep it, and do the [one-off restore](#one-off-state-restore) first. Then establish privately whether the tenant exists in Azure and has finished provisioning, and whether state holds it as tainted. While it is tainted, the drift check and protected verification stop as incomplete, and `prevent_destroy` blocks a replacement, so the apply command offers nothing. Until the outcome is established, no fallback and no import may be proposed.

| Found in Azure | Correction the owner decides on |
|---|---|
| Tenant exists, is complete and matches the code | `terraform untaint azapi_resource.external_tenant` |
| No tenant | `terraform state rm azapi_resource.external_tenant`, if state holds it; then plan again or use the fallback |
| Tenant exists but is incomplete or different | Change no state until the owner has decided what happens to the tenant. Only the owner deletes it, by hand |

The correction is a one-off, not tooling. A reviewer separate from the author clears the exact command, the owner approves one attempt, and the state version before it is noted for a restore. Afterwards read the state back and confirm that only this entry changed. Then the [apply command](#apply-dev-infrastructure) must report no changes (after `untaint`) or offer exactly the expected creation. An import follows the [tenant fallback](#tenant-fallback-create-by-hand-and-import). The correction is finished only once the tenant is in state and the command reports no changes.

### Tenant fallback: create by hand and import

Only after the diagnosis above has established that no tenant was created and state holds no entry for it (an `import` block does nothing for an address already in state). The owner decides, then creates the tenant in the Entra admin center with the same name, location, country, display name, SKU and resource group.

1. Add this block to `infra/bootstrap` and commit it:

   ```hcl
   import {
     to = azapi_resource.external_tenant
     id = "/subscriptions/6a803e98-cebf-4e80-abac-1dc32db85b80/resourceGroups/rg-denz-shared-swc/providers/Microsoft.AzureActiveDirectory/ciamDirectories/ciamdenzdeveu?api-version=2023-05-17-preview"
   }
   ```

2. Run the [apply command](#apply-dev-infrastructure). The plan must list the tenant as `import` and no other change to it. An approval for tenant creation or for this manual fallback covers no import. If the intended tenant or state cannot be verified, import nothing. Never import with `terraform import`.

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
   - no Terraform CLI configuration file, as listed for the [drift check](#repeatable-bootstrap-drift-check) on your system;
   - no `*.auto.tfvars` or `*.auto.tfvars.json` file in `infra/identity`.
2. Check the state blob before Terraform opens it, and note its version and ETag:

   ```powershell
   $blob = '--account-name', 'stdenzsharedswc', '--container-name', 'tfstate-bootstrap', '--name', 'identity-dev.tfstate', '--auth-mode', 'login', '--only-show-errors'
   az storage blob show @blob --query '{etag:properties.etag, version:versionId, lease:properties.lease.state, size:properties.contentLength}'
   az storage blob download @blob | ConvertFrom-Json | Select-Object lineage, serial, @{ n = 'resources'; e = { @($_.resources).Count } }
   ```

   The blob must exist, be unleased, have the lineage noted at state setup and, after the first apply, hold resources. If it is missing, empty or leased, stop here and run no Terraform command: diagnose, and restore a lost state under its own approval.
3. Plan without a lease into a private directory outside the checkout, and check the plan. On Linux, create that directory with `mkdir -m 700`, so that no other user can open it:

   ```powershell
   terraform -chdir=infra/identity init -input=false -lockfile=readonly -backend-config=env/dev.backend.hcl
   terraform -chdir=infra/identity plan -input=false -lock=false -var-file=env/dev.tfvars "-out=$plan"
   terraform -chdir=infra/identity show -json $plan > $export
   pwsh -NoProfile -File infra/policy/plan-check.ps1 -PlanPath $export -Environment identity
   az storage blob show @blob --query '{etag:properties.etag, version:versionId, lease:properties.lease.state, size:properties.contentLength}'
   ```

   If the policy check fails, do not present the plan for approval. After the policy check, the version and ETag must be the ones from step 2. Otherwise discard the plan, never present it, and diagnose.

   **Accepted risk** (owner decision, 2026-12-23), as for the dev foundation: if the state is lost while Terraform runs, Terraform may write an empty one. Never accept an empty state as established. Stop, diagnose the blob and its versions, and use the [one-off restore](#one-off-state-restore) under its separate approval, never a new setup. For this root, its final check is an identity plan without changes.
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

- Run `pwsh -NoProfile -File infra/owner/verify.ps1 StateStorage` after state setup. It checks ARM policy, HTTPS, version and retention settings, authenticated state readability, specific anonymous denials for both container listing and ranged state reads, and the complete shared resource and diagnostic settings inventory. Use an OpenSSL-backed `curl` capable of offering TLS 1.0 and 1.1, as for the dev verifier; the first `curl` on `PATH` is used. A local protocol or connection error is not peer refusal. On Linux, the `curl` of Ubuntu 26.04 (8.18.0 with OpenSSL 3.5.5) offered both versions against a local server (2027-01-01). On Windows (2026-12-23), the OpenSSL-backed `curl` from the official MSYS2 base archive worked: download `msys2-base-x86_64-20261216.sfx.exe` from the [2026-12-16 release](https://github.com/msys2/msys2-installer/releases/tag/2026-12-16), verify its SHA-256 is `A05733F07E50A41649316ED7D850F50ECAF1750B2A1BFBA3FD31F9D9DFE41024`, extract it to a temporary directory without installing, and use its `curl`. Windows' own `curl` (Schannel, cannot offer TLS 1.0/1.1), Git for Windows' `curl` (Schannel only) and curl.se 8.24.0_4 (LibreSSL, `no protocols available`) did not. This `curl` writes a real file named `NUL`, so `denz-tls-*` folders can stay in `%TEMP%` after `StateStorage`; they hold only anonymous response headers and can be deleted. The shared-key check establishes explicit ARM policy only; key- and SAS-denial handling is exercised with synthetic responses. Do not retrieve real keys or send signed probes. `deploy-dev` independently checks dev storage and inventory.
- For roleless authentication evidence, use a separately authorized personal Entra test user with no state data role, signed in under a different private `AZURE_CONFIG_DIR` on the same tenant and subscription. From the owner's normal configuration run `pwsh -NoProfile -File infra/owner/verify.ps1 NoStateRole -RolelessConfig $rolelessConfig`. The target must be readable and stable for the owner before and after the test; the other identity must receive `AuthorizationPermissionMismatch`. The grants check verifies the plan and deployment scopes. An eligible live PR verifies the plan identity's reads after the CI handoff. A separately approved run verifies deployment writes only after a protected deployment runs. Evaluate prohibited writes and deletes as grant boundaries without exercising them on established state.
- Disposable recovery and lease verification use only a separately approved fresh `owner-proof-<32 lowercase hex>.tfstate` key in the dev state container. Creating a proof blob, writing a successor, acquiring a test lease and cleaning up each require the matching cleared procedure and separate authority. Keep the proof state resource-free. Cleanup removes only the current proof blob; its versions remain because the owner role cannot delete versions. `Recovery -DisposableBlob $proofName` in `verify.ps1` is a read-only comparison of that disposable blob's previous and current versions, not permission to restore. A contention check must verify `LeaseAlreadyPresent` and unchanged ETag and size while releasing only its own lease. Never break an established lock or overwrite established state to demonstrate recovery. The owner request function refuses every method except GET and HEAD on both state containers, apart from acquiring and releasing a lease on such a proof blob. Task 6.10 also rehearses the [one-off restore](#one-off-state-restore) on disposable state.

## Effective grants

Run from a clean clone on `main` on Windows or Linux, under the same conditions as the [repeatable drift check](#repeatable-bootstrap-drift-check), before approval and after repair:

```powershell
pwsh -NoProfile -File infra/owner/verify.ps1 Grants
```

For the first check immediately after bootstrap, before dev compute exists, add `-FoundationOnly`. The check reads only and needs no private file. It verifies the five custom role identities and their permissions and assignable scopes against the reviewed `infra/bootstrap/rbac.tf` matrix, the built-in roles against their published IDs and permissions, all twelve direct assignments at both groups and every managed child scope, CI and backend assignments elsewhere in the subscription, and the two federation subjects, with no federation credential on the backend identity.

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

It needs no approval, clearance, attempt record, receipt, retained copy or prepared checkout, and approves nothing. The agent may run it. It confirms that the run is the latest successful apply on `main`: a newer run that is still waiting, or that was rejected, cancelled or expired before any step ran, does not count; one whose apply started without verified success does. It then runs the repeatable bootstrap drift check against the checked-out commit on `main`, plans the dev root exported from Git at that revision against a temporary copy of dev state with a local backend (GET and HEAD only, same version and ETag checks), and compares the app and ordinary site settings in memory (one read-only POST lists the app settings). Unlike the bootstrap drift check, which also reports the differences Terraform found on refresh (`resource_drift`), this command judges dev by the planned changes only, so a refresh difference that needs no change is not listed. The temporary directory is removed on every exit. The directory lies in the same [temporary folder](#repeatable-bootstrap-drift-check) as the drift check's, with the same privacy rules and the same limit of file holds on Linux. A process killed from outside can leave a `denz-protected-check-*` directory there: delete it.

A correctly shaped health response with a stale running SHA after a publish failure, or a correctly shaped degraded `503`, still permits drift diagnosis and evaluation of a restricted correction. Clean sign-off requires a healthy `200` for the exact applied SHA, and `Package` also requires that exact healthy SHA. Malformed health evidence blocks verification.

| Exit | Verdict | Meaning |
|---|---|---|
| `0` | `Clean` | The bootstrap plan matches the checked-out commit, and the dev plan and protected comparison match the deployed revision |
| `2` | `Confirmed drift` or `Correction plan limited to confirmed drift` | Drift is unresolved. Only resource addresses and fixed setting categories are listed. It blocks unrelated changes and grants no authority to repair |
| `1` | `Protected verification: incomplete (<stage>)` | No result and no sign-off |

The stages are `checkout`, `deployment` (run history and the revision on `main`), `correction` (candidate revision), `sign-in`, `health`, `settings`, `freshness` and `temporary files`, plus the [drift check stages](#repeatable-bootstrap-drift-check) prefixed with `bootstrap`, `dev` or `correction` for the root concerned. `correction drift` means there is no drift to correct, `correction scope` that the candidate plan changes more than the confirmed drift and `correction settings` that the drift changed during the review.

To review a correction while it waits at the `dev` approval, add `-CorrectionRevision $candidateSha`. The candidate must be on `main`, descend from the applied revision and differ from it, among the paths `deploy-dev` acts on, only in `infra/*.tf`. `infra/owner/**`, Markdown files and everything outside those paths are ignored. A passing review returns `2`; it never approves a deployment. With bootstrap drift the candidate is not planned.

Only **confirmed drift** permits a narrowly reviewed correction based on the last applied revision. The candidate must be a clean descendant and its effects limited to confirmed drift. For hidden settings, require an in-place site update with the complete intended settings; reject a no-op, replacement or new settings intent. Ordinary approvals remain blocked. With bootstrap drift, correct the bootstrap first with its own [apply](#apply-dev-infrastructure) and approval; the dev correction waits. Never change settings in the portal to clear drift. Only the owner can approve the exact corrective `main` run in the protected GitHub `dev` environment. After it applies, verify the job for that SHA and rerun Protected verification with the new revision and run ID. Sign-off needs a fresh clean bootstrap drift check, clean dev plan and successful protected comparison against the newly applied revision.

`Package` needs a clean clone on `main`. It runs the [effective grant check](#effective-grants) against the committed baseline, with the same exit codes for a discrepancy and the same printed limitation, then checks the private container, correlates the single current release package's deployment interval and assembly revision with the successful run and health SHA, and uses Entra blob properties to pin the target and ETag. It requests a byte of the exact same URL anonymously without bearer token, SAS, cookies or redirects and requires a specific Azure Storage denial. It rechecks the authenticated properties and running revision. A missing or ambiguous package, unauthenticated content, unrelated denial, or changing target prevents sign-off. The package is inspected in memory without loading its assembly for execution. Report outcome only.

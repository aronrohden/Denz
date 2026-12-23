# Design

## Context

This change unblocks applies to the established bootstrap state in `stdenzsharedswc/tfstate-bootstrap/bootstrap.tfstate`. See proposal.md (Why) for motivation and `specs/cloud-infrastructure/spec.md` for the requirements. It builds on the archived `azure-foundation` design (`openspec/changes/archive/2026-12-23-azure-foundation/design.md`): D4 (guarded apply, drift check, applied record), D12 (the same risk accepted for dev deployments) and P12 (the refusing planning entry was kept for this change).

**Current state**

- `Invoke-OwnerStateInspection -Procedure 'bootstrap native remote plan'` checks clearance, a lease approval and the state, then always refuses. The local first-bootstrap path in the same function plans normally.
- `Invoke-BootstrapSavedPlan` already supports a remote apply, but only for a plan whose fingerprint the planning step recorded in the private attempt record.
- The two disagree: planning compares `TargetEvidence` with a hash of the ETag, version, content and history, while the apply expects `"<ETag> <Version>"`. A remote plan could never have been accepted.
- `Assert-BootstrapStateInventory` requires the state to hold exactly the addresses in `Get-BootstrapResourceTarget`. The drift check and the planning preflight both use it, so merging a new address breaks both until it is applied.

**Terraform 1.14.9 source**

- The azurerm backend's `StateMgr` writes an empty state when the blob is missing or zero-byte, before `-lock` has any effect. With valid state it writes nothing.
- `init` opens the state the same way (`init_run.go`), so it carries the same risk as `plan`.
- `show -json <plan>` and `workspace show` do not open the backend (`show.go`, `workspace_show.go`).

**Measured on 2026-12-23** with Terraform 1.14.9 against Azurite 3.38.0. Both ran in one container without a network adapter, with a random key and the built-in `terraform_data` resource. Azurite listened on 127.0.0.1 inside the container, so the planned separate Docker network was not needed. Nothing was committed, and the container is gone.

| Case | Result |
|---|---|
| Healthy state: `init`, then `plan -lock=false`, with and without changes | Only GET requests. ETag, size and lease state unchanged |
| Blob missing: `init`, and separately `plan -lock=false` after an earlier `init` | Terraform created the blob, took and released a lease and wrote an empty state with a new lineage. `init` exited 0 and `plan` exited 2: **both look successful** |
| Blob zero-byte: `init`, and separately `plan -lock=false` | Same: an empty state with a new lineage and a new ETag |
| Applying a good saved plan after the state was re-created, was missing or was zero-byte | Refused each time: "Saved plan does not match the given state" (different lineage). With missing or zero-byte state, `apply` first wrote an empty state |
| Control: the same saved plan on the restored healthy state | Applied |
| `Read-BootstrapPlanSnapshot` on the real plans | Accepted the healthy plan with matching lineage, serial and resources. It also read the plan made after the loss, whose lineage and resources did not match. Reading alone therefore does not detect a loss; the comparison does |

Azurite has no blob versioning, so version ids are first exercised against real storage in the live proof (D5).

## Goals / Non-Goals

**Goals:**
- One native procedure that plans against established remote state and yields a plan the existing guarded apply accepts.
- Every loss or change of state during planning is noticed, and its plan cannot be applied.
- New bootstrap resources can be merged before they are applied without breaking the drift check.
- Less owner tooling than before where the relaxed rule allows it.

**Non-Goals:** see proposal.md. In particular no lease, no change to the apply step, no tenant-specific support and no new command.

## Decisions

### D1. Verify, plan without a lock, verify again

Owner decision 2026-12-23. The existing `bootstrap native remote plan` procedure gets a body instead of its refusal. It follows the local path in the same function and reuses its plan, policy and record steps:

1. Check clearance and exclusivity (unchanged functions). Refuse a supplied `TargetEvidence`: the procedure captures it itself.
2. Check the checkout, the plan name and its destination, and that the revision is an ancestor of the checkout's `origin/main`.
3. Read the attempt record. After a failed or uncertain attempt, continue only if `-DiagnosedAttempt` names it and it concerned this remote state.
4. Check the files in the root before `init` or `plan`: exactly the tracked `.tf` files, no override, variable file or local state. An existing `.terraform` must already hold the expected backend and the `default` workspace.
5. Sign in, then capture the state with `Read-CurrentStateSnapshot` and check it (D2). It must be unleased, current in the version listing and complete.
6. Run `terraform version`, `init -input=false -lockfile=readonly` and `plan -input=false -lock=false -detailed-exitcode -out=<plan>`. Check the backend metadata after `init`. Call `Assert-CurrentStateSnapshot` between the two and after `plan`, also when Terraform failed.
7. Read the plan, and compare its lineage, serial, resources and outputs with the current state through `Get-BootstrapApplyState`. The identity it returns must equal the captured one.
8. Export and check policy, then call `Assert-CurrentStateSnapshot` a last time.
9. With changes: record the fingerprint in the attempt record. `TargetEvidence` is `"<ETag> <Version>"`, the form the apply uses. Return that identity through a `[ref]` for the private approval, as the export path is returned today. Without changes: record nothing.

- **The plan is removed** whenever the run ends without a recorded fingerprint. The private export stays when one was written, so a policy refusal can be reviewed. If removal fails the plan is still unusable, because no fingerprint exists.
- **A distinct stage** `established state changed` tells the agent to stop and go to the restore procedure instead of retrying. The other stages stay fixed words, among them `initialization`, `planning` and `policy`.
- Terraform runs through the existing `Invoke-SnapshotTerraform`, which closes input, limits time and output and hides raw errors. The request deadline is renewed before planning, as the drift check does.

**Accepted risk** (owner, 2026-12-23): if the blob is lost after step 5, Terraform may write an empty state.
- It needs a loss while the procedure runs, by someone with the owner's data access, because CI has no access to this container.
- The old content stays recoverable through versioning and soft delete (30 days for deleted data).
- The empty state has another lineage, so the drift check, this procedure and Terraform itself refuse to work with it.
- The remaining harm is that an empty blob hides a loss until the next check. A restore was needed anyway.

**Alternatives considered**

| Alternative | Why not |
|---|---|
| Hold a blob lease during `init` and `plan` | Keeps the old rule, but needs one more approval per plan and permission for the tooling to lease real state. A crash leaves the state locked. The apply that follows stays uncovered |
| Drop the remote guard and use plain commands | Loses the tested exact-plan, policy and one-attempt checks (P12) |
| Plan from a private copy, apply that plan | Snapshot plans are banned from apply, and the result would need a state upload path |
| A read-only SAS for the backend | SAS is forbidden, and the backend settings are embedded in the plan |

### D2. Missing resources are judged by the plan

`Assert-BootstrapStateInventory` gets a switch that allows recognised addresses and outputs to be missing. Everything present is still checked in full.

| Caller | Missing allowed |
|---|---|
| Drift check (and through it protected verification) | Yes |
| Native planning, before Terraform | Yes |
| Readback after an apply, recovery copies, `bootstrap remote verification` | No, unchanged |

- **Always required**: `data.azurerm_client_config.owner` and the plan, deploy and backend identities, because grants are checked against them. An empty state therefore never passes. A state without one of these is incomplete, not drift.
- A present grant whose role definition is missing is still refused, because it cannot be verified.
- `-CompleteInventory` is removed from the plan check. It compared the recorded revision's plan with the current list and would fail in the same way. Unknown addresses are still refused through `resource_changes`, and the plan is still compared with the captured state.
- Results: applied but missing gives drift, merged but not applied gives clean, applied but not recorded gives drift (the recorded revision would delete it).

**Limits**
- Changing an existing role's permissions or a grant still makes the check incomplete between merge and apply.
- A resource that is removed on purpose must stay in the list until it is gone from state. The exact readback after such an apply would still expect it, so the first change that removes a resource must settle that case.
- A tainted or deposed instance is still refused, in planning too. It needs diagnosis and a separately approved correction of the state.
- `StateStorage` and `Grants` compare live Azure with exact lists. After a merge that adds to those lists, they pass only after the apply.

### D3. Code that goes away

- `Assert-OwnerOperationAuthority` with its lease approval, and the `Approval` and `InitializationPreventionClearance` parameters of `Invoke-OwnerStateInspection`.
- `Get-OwnerRemoteOperationEvidence`, replaced by the drift check's `Read-CurrentStateSnapshot` and `Assert-CurrentStateSnapshot`.
- The message "Bootstrap correction remains blocked while native remote planning is disabled" becomes one that says to correct the bootstrap first with its own reviewed plan and approval. A dev correction is still not planned while bootstrap has drift.

The request function keeps refusing every write to state. No tool gains the right to lease or write it.

### D4. Merge first, then plan, apply and record

Owner decision 2026-12-23. The order for every later bootstrap change, written into the runbook:

1. Merge the Terraform code together with its entries in the owner tooling. `Bootstrap` stays clean, apart from the limits in D2.
2. Obtain clearance for the merged revision. Prepare a separate clean checkout of that `main` commit, and require a clean `Bootstrap` result, or a drift result that the planned change explains. This also confirms lineage and minimum serial, which planning does not repeat.
3. Plan natively, let the owner review the plan privately, get one approval, apply, read back.
4. Update `infra/owner/bootstrap-applied.json` in a second pull request that the owner confirms. `Bootstrap` reports drift until then, so no deployment is approved in between.
5. Require clean `Bootstrap`, then run the exact-list checks if their lists changed.

Planning from an unmerged branch is refused. That keeps the applied revision on `main`, which the applied record requires.

### D5. Tests and live proof

- **Offline fixtures** (`infra/owner/test-owner.ps1`) replace the `native remote plan *` cases. Stand-ins for storage and Terraform simulate a loss before `init`, between `init` and `plan`, during `plan` and after policy, with Terraform reporting success as measured above. One case hands the recorded plan to the real `Invoke-BootstrapSavedPlan`, which proves that both sides use the same evidence.
- **Pinned Terraform** covers the three drift results in D2 with the built-in resource and local state, next to the existing `bootstrap drift check pinned Terraform *` cases.
- The spike is not turned into a permanent test. It needs a trusted certificate and a redirected host name for a real storage address, which does not belong on a workstation. A Terraform upgrade must repeat it, and the runbook says so.
- **Live proof** after merge and clearance (owner decision 2026-12-23): one native plan of the unchanged bootstrap must report no changes with the same version and ETag before and after. It needs no apply approval because it applies nothing.
- The first live remote apply happens in `sign-in` and is listed under Outstanding verification until then.

### D6. What dependent changes must adjust

`sign-in` is being amended separately. For the others, to be done with `/opsx-update` when they are next worked on:

| Change | Adjustment |
|---|---|
| `sync`, design.md Migration Plan | Rollout order becomes: merge a small bootstrap pull request (`userdata` in `infra/bootstrap/storage.tf`, its mock test and its address and ARM id in `Get-BootstrapResourceTarget`), plan and apply from that `main` commit, merge the applied record, then merge the implementing pull request and approve `deploy-dev`. The Infrastructure bullet refers to D4 of this change |
| `sync`, proposal.md Impact | "before backend deployment" stays true; add that the bootstrap code is merged first |
| `sync`, tasks.md | 1.1 adds the tooling entry with an owner fixture and is delivered as its own pull request. 7.6 moves ahead of the implementing pull request's merge and starts from the merged bootstrap commit; it ends with the applied record and a clean `Bootstrap`. 7.3 states the new order |
| `account-deletion`, design.md rollout steps 2-3 and tasks 3.2 and 8.7 | The same order for its table and grant. `Grants` fails between merge and apply, because its list includes the new grant |

## Performance

No impact on the app or the API: no Android or backend code changes, and nothing runs on a main thread. A native plan adds one state download, one version listing and a few small HEAD and GET requests. Terraform calls keep their existing 10-minute limit. No benchmark is needed.

## Security

| Item | Answer |
|---|---|
| Assets | Bootstrap state (it describes identities, grants and storage), the right to change them, and the saved plan |
| Trust boundaries | Owner workstation to Azure Storage, and planning to apply through the private attempt record |
| Untrusted inputs | State blob, version listing, response headers, saved plan, attempt record, checkout. All keep their existing bounded and strict readers |
| Data at rest | Plan and export stay in private, git-ignored locations with checked access rules. Unusable plans are removed |
| Data in transit | HTTPS to Azure Storage with the owner's Entra token |
| Authn / authz | The owner's interactive sign-in. CI has no access to this container. No role or grant changes |
| Abuse and failure | See the threats below |
| Secrets | None. No key, SAS or stored credential |
| Supply chain | No new dependency or action. Providers come from the committed lock file, read-only |

| Threat | Mitigation | Proof |
|---|---|---|
| State is lost during planning and an empty state is treated as real | Version and ETag checks around `init`, `plan` and policy, comparison of the plan with the state, required owner context and identities | `native remote plan` fixtures for a loss at each point and for an empty state of another lineage |
| A plan made from lost or changed state is applied | No recorded fingerprint, plan removed, the apply compares state identity again, Terraform refuses another lineage | Loss fixtures check the record and the file; existing apply cases for changed state; spike |
| A snapshot plan or replaced plan passes as native | Fingerprint over the file digest, path, checkout, revision, owner and state identity | Existing `local apply refuses * snapshot *` cases and the new hand-over case |
| Planning is mistaken for approval | The apply still needs the exact approval | New refusal case for a native plan without approval; existing `local apply` authority cases |
| The looser inventory hides an unknown resource or a widened grant | Only absence is tolerated; everything present is checked as before | Inventory cases for unknown addresses, wrong ids, wrong permissions and a grant without its role |
| A missing resource is reported as clean | Clean only if the recorded revision does not define it either | Pinned Terraform cases for the three results |
| Unmerged code is planned and applied | Revision must be on `origin/main` | Fixture with an unmerged revision |
| Raw Terraform errors or state content leak | Fixed stage words only, output discarded | Redaction assertions in the `native remote plan` fixtures |

Secretless access is unchanged. The one relaxed protection is the accepted risk in D1.

## Cost

No cost impact. No Azure resource, tier or paid service changes.

## Risks / Trade-offs

- [State is lost during planning and Terraform writes an empty one] → Accepted by the owner (D1). Detected before the plan can be used, and recoverable from retained versions.
- [Azure's version ids or ETags behave differently from the fixtures and Azurite] → The live proof shows it before `sign-in` depends on it. A difference makes planning refuse, not pass.
- [A failed plan gives only a stage, not Terraform's message] → Same as the local path and the drift check. The agent diagnoses privately with a snapshot copy and a local backend, never by running `plan` on the remote backend by hand.
- [Someone runs `terraform init` or `plan` by hand in the root] → Outside the tooling, as today. The runbook forbids it.
- [An apply fails halfway and leaves a tainted resource] → Planning refuses it. The owner decides on a separately approved state correction. `sign-in` should expect this for its slow tenant creation.
- [The drift check is clean although a merged resource was never applied] → Intended. The change that merged it owns the apply and the record.

## Migration Plan

1. Implement, run the offline suites once, and pass the security review.
2. Merge. Nothing in Azure changes.
3. The reviewer confirms that the merged owner tooling equals what was reviewed and clears planning and apply for that revision.
4. Run the live proof, record the result in `infra/verification.md` through a small documentation pull request, then archive.

**Rollback**: revert the pull request. Planning refuses again, and no state or resource has to be restored. If a new bootstrap resource has been merged or applied by then, keep the D2 part, or the drift check becomes incomplete.

## Open Questions

None. The owner decided the mechanism, the inventory rule, the merge order, the live proof and the spike on 2026-12-23.

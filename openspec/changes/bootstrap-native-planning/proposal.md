# Proposal

## Why

The bootstrap foundation (state storage, identities, access grants) cannot be changed today. Its state is stored remotely, and the owner tooling refuses to plan against it: if the state disappeared at the wrong moment, Terraform would write an empty one in its place. That blocks `sign-in`, which needs a customer tenant, and later `sync`, which needs a table.

The refusal is stricter than the rest of the system. The apply that follows a plan, and every dev deployment, already accept the same small risk. A spike with the pinned Terraform version also showed that such a loss always changes the state's version tag, and that Terraform refuses to apply an earlier plan afterwards. So the loss can be detected, and it cannot lead to a wrong apply.

## What Changes

- **Planning works again.** The agent can plan a bootstrap change against the established remote state. The tooling verifies the state, runs Terraform without a lock and verifies that the state's version and ETag are unchanged. On any difference it removes the plan and the agent turns to the existing restore procedure.
- **The rule is relaxed, with a recorded risk.** The spec no longer demands that an empty state can never be written during planning. It demands that a loss is always noticed and never leads to a usable plan. The owner accepted this on 2026-12-23.
- **One approval, not two.** Planning needs security clearance of the tooling and exclusive access, as before, but no owner approval and no lease. The owner approves the apply of the exact plan, as today.
- **New resources no longer break the checks before they exist.** Today the drift check fails as soon as a new resource is merged, until it is applied. From now on the plan judges what is missing from the state:
  - missing although it was applied: drift.
  - merged but not applied yet: clean.
  - unknown resources, wrong identifiers and wrong grants still stop the check.
- **Merge first, then apply.** A bootstrap change is merged, then planned and applied from that `main` commit. A second pull request updates the applied record. Between the apply and that pull request, the drift check reports drift.
- **Tooling defects fixed.** The planning step recorded its evidence in another form than the apply step expects, so no remote plan could ever have been applied. The separate "initialization prevention" clearance and the lease approval disappear, together with their code.
- **Documentation** no longer says that the next bootstrap apply and bootstrap corrections are blocked.
- **One live proof.** After the merge, one native plan of the unchanged bootstrap must report no changes. It applies nothing.

**Non-goals:**
- Any new or changed Azure resource, and any live apply. The first remote apply happens in `sign-in`.
- Everything specific to the customer tenant, which stays in `sign-in`: the resource, its policy entry and naming and region exception, its entries in the target list and in `monitoring-inventory.ps1`, and a longer apply time limit.
- Protecting the apply itself with a lease. It keeps the risk the runbook already accepts.
- Changing or automating the restore procedure.
- Changing an existing role's permissions or an existing grant without blocking the drift check until the apply.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `cloud-infrastructure`: native remote bootstrap planning is allowed and discards its plan when state changes; the drift check leaves missing resources to the plan; the rules on local Terraform, first-time setup and state lifecycle refer to the accepted risk.

## Impact

- **Code**: PowerShell in `infra/owner/` (planning entry, state inventory, drift check, one message of protected verification) and its offline fixtures. Terraform code, workflows, backend and Android are untouched.
- **Documentation**: `infra/owner/README.md`, `infra/verification.md`, `docs/foundation/testing.md`, `AGENTS.md`.
- **Dependent changes**:
  - `sign-in` can start its live steps once this is on `main`. It already plans to merge before applying.
  - `sync` and `account-deletion` still say that the bootstrap apply happens before the merge. Both plans need the amendments listed in design.md D6. This change does not edit them.
- **Offline behaviour and sync**: no impact. No app or backend code changes, so signed-out and offline use are unaffected.
- **Performance**: no impact on the app or API. A plan gains a few extra state checks.
- **Security**: a small, accepted availability risk for bootstrap state. No new access, secret, role or dependency. The security review judges the new planning procedure and the remote apply for live use.
- **Cost**: none.

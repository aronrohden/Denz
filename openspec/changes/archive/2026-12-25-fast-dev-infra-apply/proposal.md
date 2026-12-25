# Proposal

## Why

Changing dev infrastructure is slow and tied to one PC. An apply needs a private record file that exists on a single machine and may never be recreated, a security clearance of the exact tooling version, several written statements and a second pull request to record the result. The `sync` change is ready but waits for one new table because of this.

Dev holds only test data, so that effort protects little. Production is where strict control matters, and there the owner wants infrastructure to change only through a pipeline. That should be settled before production is built.

## What Changes

- **One local command applies dev infrastructure.** It works from any Windows PC with the owner's sign-in and a clone of the repository. It checks the target, shows what will change, applies exactly that plan after the owner's yes and confirms that nothing is left to change.
- **It covers the dev foundation and dev compute.** The foundation is storage, tables, identities, access rights and the customer tenant. Compute can now also be applied locally; the pipeline still applies it on merge and publishes the backend.
- **Dev may be applied from a branch before merging**, so a change can be tried first. Dev can therefore be ahead of `main` for a while, and the drift check says so.
- **Deleting or replacing a resource needs its own explicit yes.**
- **BREAKING (procedure): the old apply procedure is removed.** This covers the private attempt record, the clearance per tooling version, the exclusivity statements, the separate planning procedure and the committed record of the last apply.
- **The drift check compares dev with `main`** instead of with a recorded revision.
- **Production infrastructure changes only through a pipeline.** The local command has no production target. The pipeline itself is built later, in `play-readiness`.

### Not in scope

- The production pipeline, its identity and its state storage (`play-readiness`).
- The app registrations in the customer tenant (`infra/identity`). Their procedure already works from any PC and changes rarely.
- State restore, first-time state setup and manual unlock. They stay separate operations with their own approval.
- How the pipeline deploys the backend, and any change to Azure resources or access rights.
- The `userdata` table for `sync`. It is applied once more with the old procedure before this change is merged.

### Effect on key qualities

- **Offline behaviour and sync:** no impact. Nothing in the app or backend changes.
- **Performance:** no impact on the app. Applying to dev takes fewer steps.
- **Security:** fewer automatic checks against a mistaken apply to dev, which the owner accepts. No access right, identity or secret is added. Production becomes stricter than planned, because local applies are ruled out.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `cloud-infrastructure`: how dev infrastructure is planned, approved and applied locally, what the drift check compares with, which operations still need a separate procedure, and the rule that production changes only through a pipeline.

## Impact

- **Code:** a new dev apply command under `infra/`. The guarded apply, the attempt record and the native planning code in `infra/owner/` are removed with their tests. The read-only checks stay, and the drift check and protected verification stop using the applied record.
- **Files removed:** `infra/owner/bootstrap-applied.json`. The private attempt records on the owner's PCs can be deleted afterwards.
- **Docs:** `infra/owner/README.md`, `infra/README.md`, `infra/verification.md`, `docs/foundation/testing.md`, `docs/foundation/tech-stack.md` and the Azure rules in `AGENTS.md`.
- **CI, dependencies and cost:** no workflow, new dependency or running cost.
- **Other changes:** `sync` finishes its table first (tasks 7.6 and 7.7). `play-readiness` plans local production applies and must be updated to use a pipeline. `account-deletion` refers to the old procedure and must point to the new command.

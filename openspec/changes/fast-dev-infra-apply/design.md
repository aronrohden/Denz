# Design

## Context

See proposal.md for the motivation. What exists today:

| Root | State blob (`stdenzsharedswc`) | Applied by |
|---|---|---|
| `infra/bootstrap` (foundation) | `tfstate-bootstrap/bootstrap.tfstate` | Owner, through the guarded procedure |
| `infra` (compute) | `tfstate-dev/dev.tfstate` | `deploy-dev` on `main`, after approval |
| `infra/identity` | `tfstate-bootstrap/identity-dev.tfstate` | Owner, with plain Terraform and a short procedure |

- State, locking and versioning are already shared in Azure. Only `%LOCALAPPDATA%\Denz\owner\bootstrap-attempts` ties an apply to one PC.
- The guard lives in `infra/owner/local-apply.ps1` and `operation-guard.ps1`. The read-only checks (`bootstrap-check.ps1`, `bootstrap-snapshot.ps1`, `protected-settings.ps1`) reuse some of its functions.
- `infra/identity` has already been applied with plain Terraform: an exact saved plan, the owner's yes and the state lock. This design brings the other two roots to the same level, in one command.
- Terraform refuses a saved plan when the state changed after planning, and locks state while applying.
- The provider configuration of both roots already works with the owner's Azure CLI sign-in. The drift check and protected verification plan them that way today.

## Goals / Non-Goals

**Goals:**

- One command for both dev roots, with no file carried between PCs.
- Less code than today: reuse the sign-in, state-reading and policy functions and delete the guard.
- Keep the read-only checks and their results.

**Non-Goals:**

- A general deployment tool. The command knows only dev.
- Running on macOS or Linux. The existing helpers are Windows-only, and the owner's PCs run Windows.
- Protecting against someone who already controls the owner's Azure sign-in. They can run Terraform directly, with or without this command.

## Decisions

### D1. One script, `infra/apply-dev.ps1`

| Call | Does |
|---|---|
| `apply-dev.ps1` | Foundation, then compute. For each: plan, show, ask, apply, confirm |
| `-Root foundation` or `-Root compute` | Only that root |
| `-PlanOnly` | Plans, shows the result, keeps the plan and prints its SHA-256. Changes nothing |
| `-Apply <sha256>` | Applies that kept plan once, without asking |
| `-AllowDelete` | With `-Apply`: the owner's yes included the deletions shown |

- The two-step form is for agents. An agent runs `-PlanOnly`, shows the summary in the conversation, gets the owner's yes and runs `-Apply`. The script can't know who said yes, so `AGENTS.md` keeps the rule that only the owner can, in the current conversation.
- If the foundation has changes, `-PlanOnly` stops after it, because the compute plan may depend on them. In the interactive form, compute is planned only after the foundation is applied or has no changes.
- There is no environment parameter. Subscription, tenant, backends and variable file are fixed to dev.

*Alternatives:* plain Terraform commands in the runbook, as for `infra/identity`: no code, but about eight commands per root and easy to get wrong. Keeping the guard with one attempt record per PC: portable, but still slow. A pipeline for dev: works from anywhere, but every try needs a push and an approval, and it needs an identity that can grant access rights.

### D2. Flow for one root

```
 checks ----> plan ----> policy ----> show ----> yes? ----> apply ----> plan again
   |            |           |                     |           |             |
 stop with   Terraform    stop                 no: delete   Terraform    "no changes"
 the reason  error shown                       the plan     error shown  or a warning
```

1. **Checks** (D3).
2. **Init and plan** with `-input=false -lock=false -out`. `TF_DATA_DIR` points to the private folder and is set only for the child process, so the clone stays untouched.
3. **Policy:** the existing `infra/policy/plan-check.ps1` on the exported plan (`bootstrap` or `dev`).
4. **Show:** one line per resource with its address and action, and the totals. The full `terraform show` text goes to a file in the private folder and its path is printed.
5. **Yes:** typing `yes` applies. With a deletion or replacement, the prompt lists those addresses and needs `delete` instead.
6. **Apply** the saved file with `-input=false`. Terraform takes the state lock and refuses an outdated plan.
7. **Confirm** with a second plan. Remaining changes are printed as a warning, not hidden.
8. **Clean up:** the plan and its exports are deleted after a no, an apply attempt or an empty plan.

The private folder is `%LOCALAPPDATA%\Denz\apply-dev\<root>`, readable only by the user, SYSTEM and Administrators. It holds at most one plan per root, and a new plan replaces it. Losing the folder costs nothing: plan again. The plan file is opened without write sharing from the hash check until Terraform has finished.

Exit codes: `0` done or nothing to do, `1` stopped or failed, `2` a kept plan with changes (`-PlanOnly`).

### D3. Checks before planning

| Check | Stops when |
|---|---|
| Tools | Terraform is not 1.14.9, or an environment override is set (the existing `Assert-OwnerShell`) |
| Source | Files under `infra/` are changed but not committed, or `origin/main` has `infra/*.tf`, `infra/bootstrap` or `infra/env` changes that the branch lacks |
| Sign-in | Wrong tenant or subscription, not a user, or not the owner whose ID is in the foundation state |
| State | The blob is missing, empty, unreadable or leased, or has another lineage than the one fixed for that root in the script |
| Earlier failure | `errored.tfstate` exists in the root |

- **Committed, not pushed or merged.** A commit makes it possible to say later what was applied. The summary prints the branch and commit.
- **Up to date with `main`.** Otherwise a plan from an older branch would undo what was applied since.
- **Owner ID.** `data.azurerm_client_config.owner` turns the signed-in user into the holder of the owner grants. Another user would silently take them over.
- **Lineage.** Terraform creates an empty state if the blob is missing. Checking the lineage first keeps an accidental "create everything" plan from ever being shown. If the blob disappears in the seconds between check and plan, the plan shows every resource as new and the owner says no. This is the state-loss risk already accepted on 2026-12-23.

### D4. After a failure

- Terraform's own error is shown on the terminal. The old procedure hid it, which made failures hard to solve. Pull requests still get only a short, redacted summary, because the repository is public.
- Terraform saves what it did manage to create. Running the command again plans the rest. No diagnosis record blocks it.
- If Terraform could not upload the state, it writes `errored.tfstate`. The next run stops until that file is dealt with through the existing restore procedure. On another PC the file is not visible, so the script prints a clear warning when it happens, and the runbook says to resolve it on that PC first.

### D5. The drift check compares with `main`

`verify.ps1 Bootstrap` and the foundation part of `verify.ps1 Protected` plan the bootstrap sources of the checked-out commit, which must be on `main` as today, instead of the revision in `bootstrap-applied.json`. That file is deleted. The state lineage moves into the script as a fixed value, shared with D3. The minimum serial is dropped: an older state shows up as drift, because it lacks resources that `main` defines.

| Situation | Before | After |
|---|---|---|
| Applied and merged | clean | clean |
| Merged, not applied | clean | drift |
| Applied from a branch, not merged | incomplete | drift |
| Manual change in Azure | drift | drift |

A resource that is in state but not on `main` no longer makes the check incomplete. The plan already shows it as a deletion, so it is listed as drift. Malformed or foreign state is still incomplete.

*Alternative:* let the command store the applied commit in Azure. More exact, but it adds a write path and a second source of truth for something `main` should answer.

### D6. What is removed and what stays

| Removed | Stays |
|---|---|
| `Invoke-BootstrapSavedPlan`, `Invoke-OwnerStateInspection` and everything only they use: approval, clearance, exclusivity, attempt record, provenance, recovery-copy checks | Functions the read-only checks use, moved to `infra/owner/check-common.ps1` |
| `verify.ps1` modes `PrepareLocal` and `Lock`, which only refuse | Modes `Bootstrap`, `Protected`, `StateStorage`, `Grants`, `GitHub`, `Package`, `Preflight`, `Recovery`, `NoStateRole` |
| `bootstrap-applied.json` | `parent-grants.json` |
| Fixtures of the removed code | Fixtures of the checks, adjusted for D5 |

- First-time state setup used the guarded apply with local state. The runbook replaces that step with plain, separately approved Terraform commands. It matters only if the dev environment is ever rebuilt.
- New foundation resources keep their entry in the owner tooling (`Get-BootstrapResourceTarget`, grant scopes, authority test). The apply command doesn't need it; the checks do.

### D7. Production boundary

- The command has no production target, and the `dev` and `bootstrap` policies refuse resources tagged or named for another environment.
- `play-readiness` builds the production pipeline and its own state storage, where the owner's normal sign-in has no data role. Today the owner can write to all state in `stdenzsharedswc`, so production state must not be placed there.
- As subscription owner, the owner could still give himself access in an emergency. The rule is about the normal way of working.

### D8. Tests

| Subject | Level |
|---|---|
| Checks, prompts, exit codes, two-step flow, deletions, clean-up, order of roots | `infra/owner/fixtures-apply-dev.ps1`, run by `test-owner.ps1`, with stand-ins for Azure and Terraform and disposable Git clones |
| Outdated plan refused, plan applied once, retry after a partial failure, unsaved state | Same suite, real Terraform 1.14.9 with built-in resources and local state |
| Policy refuses production resources | `infra/policy/test-policy.ps1` |
| Drift check against `main` (D5) | Existing `bootstrap drift check*` and `protected*` cases, adjusted |
| Rules for agents and rare state operations | Runbook and `AGENTS.md`, reviewed at the end of the change |
| Real Azure | `-PlanOnly` for both roots, which changes nothing |

No emulator or app test is involved.

## Performance

Main thread and app latency: not applicable, because no app or backend code changes. The command's duration is that of Terraform: up to two plans and one apply per root. No limit is promised. The duration of the live `-PlanOnly` run is recorded in `infra/verification.md`.

## Security

| Item | Answer |
|---|---|
| Assets | Dev storage, identities, access rights, the dev customer tenant and Terraform state. Dev has only test data |
| Trust boundaries | Owner's PC to Azure and to the state blob; the repository to the owner's PC |
| Untrusted inputs | The state blob (size, shape and lineage checked by the existing reader), the saved plan (SHA-256 checked), branch content (policy, summary and the owner's yes), command arguments (fixed sets and a 64-character hash) |
| Data at rest | One plan per root in a private folder, deleted after use. It holds resource identifiers and no credentials |
| Data in transit | HTTPS to Azure, with Entra sign-in only. Errors stay on the local terminal |
| Authn / authz | The owner's interactive Entra sign-in. No new role, identity or federation. CI rights are unchanged |
| Abuse and failure | See the table below |
| Secrets | None. No exception requested |
| Supply chain | No new dependency or action. Terraform and its providers stay pinned and locked |

| Threat | Mitigation | Proven by |
|---|---|---|
| An agent applies without the owner's yes | Two-step flow, rule in `AGENTS.md`; the default form needs a typed answer | Fixture: without an answer nothing is applied. The rule itself is procedural |
| Another plan than the one shown is applied | SHA-256 match, file held open, plan used once | Fixtures: changed, replaced and reused plan |
| Two applies at once, or state changed in between | State lock and Terraform's outdated-plan refusal | Real-Terraform fixture |
| Something important is deleted | Separate yes for deletions; `prevent_destroy` on state storage and tenant; 30-day recovery | Fixtures and the existing authority test |
| An old branch undoes newer changes | Stop when the branch lacks infra changes from `main` | Fixture |
| Wrong account or environment | Tenant, subscription, owner and lineage checks; fixed targets; policy | Fixtures and policy tests |
| Malicious code in a branch runs with owner rights | Only the owner's own branches; CI static checks on the pull request. **Accepted:** a branch can be applied before those checks have run | Procedural |

**Accepted loss compared with today:** no independent clearance before each apply, no proof of how a plan was made, no memory of failed attempts across PCs. These mainly protected against agent mistakes, and dev can be rebuilt or restored.

## Cost

No cost impact. No Azure resource or paid service is added.

## Risks / Trade-offs

- [Dev is ahead of `main` after a branch apply, and the next `deploy-dev` run from `main` reverts unmerged compute changes] → Accepted by the owner (2026-12-25). The drift check shows the difference. Merge soon, or apply again.
- [An unmerged foundation resource shows as a deletion in the next plan from another branch] → A deletion needs its own yes.
- [Local compute applies and `deploy-dev` compete] → Both use the same state lock. A waiting run plans again when it starts.
- [Removing the guard breaks a check that shares its code] → Shared functions are moved first, and the checks' own suites must pass before anything is deleted.
- [The owner approves without reading] → The summary is short and deletions stand out.

## Migration Plan

1. `sync` applies and records `userdata` with the old procedure (its tasks 7.6 and 7.7), using the attempt record from the owner's desktop. This change is not merged before that.
2. Merge this change. It changes nothing in Azure. The merge starts a `deploy-dev` run, which waits for the owner as usual.
3. Run `-PlanOnly` for both roots from a PC that has never applied. Both should show no changes.
4. With the owner's approval, delete the old attempt records on both PCs.
5. Update `play-readiness` and `account-deletion`.

**Rollback:** revert the pull request. State and resources are unaffected. The old procedure needs the attempt record, so step 4 waits for a successful step 3. After later applies, a rollback must also restore a correct applied record.

The first real apply with the command happens with the next infrastructure change. Until then it is listed under Outstanding verification.

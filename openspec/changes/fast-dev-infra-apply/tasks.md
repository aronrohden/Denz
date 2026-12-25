# Tasks

## 1. The owner can plan and apply a dev foundation change with one command from any PC

- [x] 1.1 Add the checks that run before planning to `infra/apply-dev.ps1` per design D3 (requirement "The dev command checks its source and target first"). Move the shared sign-in, state-reading and policy functions to `infra/owner/check-common.ps1` first, without changing behaviour. Verify with new `apply dev*` cases in `infra/owner/fixtures-apply-dev.ps1`, and with the existing `bootstrap drift check*` and `protected*` cases for the move
- [x] 1.2 Plan, check the policy, show the summary and apply after a typed yes, per design D2 (requirements "One local command applies dev infrastructure" and "Only the plan that was shown is applied"). Verify with fixture cases, including real-Terraform cases for an outdated plan and for a second use of the same plan
- [x] 1.3 Require a separate answer for deletions and replacements (requirement "Deletions need their own approval"). Verify with fixture cases for a wrong answer, a right answer and a protected resource
- [x] 1.4 Show Terraform's error on failure, plan the remainder on the next run and stop while unsaved state exists, per design D4 (requirement "A failed dev apply can be continued"). Verify with real-Terraform cases for a partial failure and a leftover state file
- [x] 1.5 Replace the planning and apply sections of `infra/owner/README.md` with the new command, including what to do after a failure and the plain Terraform steps for first-time state setup. Verify each documented command against the script's parameters, and run the `apply dev*` cases

## 2. The same command applies dev compute, and an agent can use it after the owner's yes

- [x] 2.1 Add the compute root and the order of the two roots per design D1. Verify with fixture cases for changes in one root, in both and in neither, and for a declined or failed foundation
- [x] 2.2 Add the two-step form for agents, which keeps a plan and applies it by its SHA-256. Verify with fixture cases for a matching, unknown, changed and used plan, and for deletions without the owner's explicit yes
- [x] 2.3 Prove that the command has no production target and that policy refuses production resources (requirement "Production infrastructure changes only through a pipeline"). Verify with fixture cases and `infra/policy/test-policy.ps1`

## 3. The drift check tells whether dev matches `main`, without a record of the last apply

- [x] 3.1 Compare the foundation with the checked-out `main` commit in the `Bootstrap` and `Protected` modes per design D5, and delete `infra/owner/bootstrap-applied.json`. Verify with adjusted `bootstrap drift check*` and `protected*` cases for all four rows of the table in D5
- [x] 3.2 Update the drift check, protected verification and restore sections of `infra/owner/README.md`, including the removed minimum serial. Verify that no file outside `openspec/changes/` mentions the applied record, apart from history in `infra/verification.md` and `openspec/specs/`, which changes at archive

## 4. The old apply procedure is gone and the documentation describes only the new way

- [x] 4.1 Remove the code, `verify.ps1` modes and fixtures listed as removed in design D6. Verify that the remaining `test-owner.ps1` cases pass and that a search finds no reference to a removed function or mode
- [x] 4.2 Rewrite the Azure section of `AGENTS.md`: the new command, who may say yes, production only through a pipeline, and the operations that still need their own procedure. Align `infra/README.md`, `docs/foundation/testing.md` and `docs/foundation/tech-stack.md`. Verify that every command named there exists
- [x] 4.3 Update `infra/verification.md`: map every changed scenario to its test and assertion, mark the procedural ones, and shorten the evidence for removed code to a short historical note with the last commit that contains it

## 5. The change is reviewed, tested as a whole and proven against real Azure without changing it

- [x] 5.1 Security review per `docs/foundation/security.md` by a reviewer separate from the implementer: map each threat in the design to its mitigation and test, check inputs, private files, output and the removed controls against the accepted loss, and confirm that no role or dependency was added and CI scanning is green. Verify with the findings table in the PR; an open HIGH or CRITICAL finding blocks it
- [x] 5.2 Run the full offline suites once: `infra/owner/test-owner.ps1`, the policy and posture tests, `terraform test` for all three roots and `backend/scripts/test-deploy-workflow.sh`. Verify that all pass and that the required PR checks are green
- [ ] 5.3 After `sync` tasks 7.6 and 7.7 are done, run `-PlanOnly` for both roots from a PC without an attempt record, and a drift check from `main` after the merge. Verify no changes and a clean result, and record the outcome and duration in `infra/verification.md`. The first real apply stays under Outstanding verification

## Workflow follow-up

- After 5.3 passes, delete the old attempt records on both PCs with the owner's approval.
- Update `play-readiness` so that production infrastructure, including access rights, its state storage and app registrations, is applied only by a pipeline.
- Update `account-deletion` to use the new command.
- Archive the change.

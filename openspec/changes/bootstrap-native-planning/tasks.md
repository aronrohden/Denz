# Tasks

Slices 1-3 are one pull request and need nothing from Azure. Slice 4 runs after the merge. Slices run targeted `test-owner.ps1 -CaseFilter` cases only, from a disposable source-only copy; the full suites run once in slice 3. No slice touches Android or a performance-sensitive path. Ask the owner before any live step.

## 1. A merged but unapplied bootstrap resource no longer breaks the drift check

- [x] 1.1 Let the state inventory accept missing recognised resources and outputs for the drift check per design D2, with the owner context and the three identities always required (scenario "No trustworthy snapshot is available"). Cover it with `bootstrap state inventory` cases: missing resource, role, grant and output accepted; unknown address, wrong id, wrong permission, grant without its role, missing identity and empty state refused; exact inventory still required without the switch
- [x] 1.2 Remove `-CompleteInventory` from the plan check and deliver the scenarios "An applied resource is missing from state", "A merged resource awaits its first apply" and "An apply is not recorded yet". Cover them with `bootstrap drift check` cases, including one pinned-Terraform case for each result
- [x] 1.3 Replace the "correction remains blocked" message of protected verification per design D3. Cover it with the updated `bootstrap drift` case and a case where protected verification stays clean while a merged resource awaits its apply
- [x] 1.4 Run `test-owner.ps1` with `-CaseFilter 'bootstrap state inventory*'`, `'bootstrap drift check*'` and `'protected*'`, and confirm they pass

## 2. The agent can plan a bootstrap change against remote state, and a loss of state never yields a usable plan

- [x] 2.1 Implement native planning per design D1 for the scenarios "A plan with changes is ready for review" and "Nothing to change". Cover them with `native remote plan` cases that check the exact Terraform arguments, GET and HEAD requests only, an unchanged state, the recorded fingerprint, the returned state identity and the removed plan after no changes
- [x] 2.2 Deliver "State is unusable before planning" and "Planning preconditions are not met", including the root file check before `init` and the `origin/main` check. Cover each condition with a `native remote plan` case that requires zero `init` and `plan` calls
- [x] 2.3 Deliver "State is lost or changed during planning" with the stage `established state changed`. Cover a missing, zero-byte and re-created blob before `init`, between `init` and `plan`, during `plan` and after policy, with Terraform reporting success, plus a loss combined with a Terraform failure
- [x] 2.4 Deliver "Planning or policy fails" and "Planning again after an unfinished apply". Cover a failed `init`, `plan` and policy, a wrong Terraform version, and a replan with the right, a missing and a foreign diagnosis
- [x] 2.5 Prove the hand-over to the guarded apply (scenarios "A native plan is not an approval" and "Apply leaves state incomplete"). Cover it with a case that plans natively and applies that plan once through `Invoke-BootstrapSavedPlan`, a refusal without approval, and a readback that lacks a resource and ends uncertain
- [x] 2.6 Remove the code listed in design D3 and the fixtures that only tested it. Verify that no script, fixture or current document still names the removed functions, parameters or clearance, and that the `state request*` cases still refuse every state write
- [x] 2.7 Run `test-owner.ps1` with `-CaseFilter 'native remote*'`, `'owner inspection*'`, `'local apply*'` and `'state request*'`, and confirm they pass

## 3. The runbook describes the new way of working, and the change is reviewed and verified

- [x] 3.1 Update `infra/owner/README.md`: the planning section, the saved-plan section without its "blocked" notice, the order in design D4, the accepted risk with its way to the restore, the `state identity` row, restore step 2, the correction text and the note to repeat the spike on a Terraform upgrade. Keep the warning against another first bootstrap. Check the text against every scenario of the native planning requirement
- [x] 3.2 Update the bootstrap rules in `AGENTS.md` and `docs/foundation/testing.md` to match 3.1. Update the scenario mapping, the spike result and the outstanding table in `infra/verification.md`. Verify that no document outside `openspec/changes/` still says that bootstrap planning, applies or corrections are blocked
- [ ] 3.3 Run the full offline suites once: `pwsh -NoProfile -File infra/owner/test-owner.ps1`, `pwsh -NoProfile -File infra/policy/test-dev-posture.ps1`, `pwsh -NoProfile -File infra/policy/test-tls-posture.ps1` and `terraform -chdir=infra/bootstrap test`. Confirm all pass and map every changed scenario to its test and assertion
- [ ] 3.4 Security review per `docs/foundation/security.md`, by a reviewer separate from the implementer: map each threat in design.md to its mitigation and test, check inputs, output, temporary files, secrets, permissions and dependencies, and judge the native planning procedure and the remote apply for live use. CodeQL already covers `csharp`; `java-kotlin` stays unsupported, and this change has no Kotlin. An open HIGH or CRITICAL finding blocks the pull request
- [ ] 3.5 Open the pull request with `create-pr`, list the live proof and the first remote apply under Outstanding verification, confirm that every required check including `security-scan`, `dependency-review` and `codeql` is green, and merge

## 4. A live plan of the unchanged bootstrap proves the procedure

- [ ] 4.1 Have the security reviewer confirm that the merged owner tooling equals the reviewed one, and record the clearance for `bootstrap native remote plan` and `bootstrap apply` at that `main` revision
- [ ] 4.2 With the owner's sign-in and exclusive access confirmed, require a clean `verify.ps1 Bootstrap`, then run one native plan from a separate clean checkout of `main`. It must report no changes, with the same state version and ETag before and after and no plan left behind. On any other result stop and diagnose; apply nothing
- [ ] 4.3 Final verification: run `verify.ps1 Bootstrap` again and require clean, record the sanitized result in `infra/verification.md` through a documentation pull request, and list the first live remote apply (`sign-in`) as the remaining gap

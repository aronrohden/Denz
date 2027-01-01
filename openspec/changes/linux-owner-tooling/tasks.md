# Tasks

Rules for every task:

- **No task applies anything to Azure.** Until slice 5, run no `infra/apply-dev.ps1` and no `infra/owner/verify.ps1` check outside the test suite. Live runs are only tasks 5.5, 5.6 and 6.1.
- Until 1.1 and 1.2 are proven, run `test-owner.ps1` on Linux only with the `-CaseFilter` named there.
- Run owner cases from a disposable source-only copy, and only the cases you touched. The full suites run once, in 5.2.
- No emulator, `connectedCheck` or Maestro run: no app code changes.
- No Windows assertion changes, and no case is skipped on Linux (design D5).

## 1. Owner tests can never reach the real Azure or GitHub sign-in, on either system

- [x] 1.1 Rebase onto `main`. Then make the suite refuse the real `az` and `gh` per design D1, while the shell check still refuses Linux. Verify with new `stand-in*` cases on Linux: a call without a stand-in hits the refusal, in the suite's process and in a new one, and makes the suite fail
- [x] 1.2 Replace every hand-written stand-in in the dispatcher, apply, bootstrap, protected and grant fixtures with the helper of design D1, which fails when a new process would run another command. Verify with `stand-in*` cases for a working stand-in, one that is not executable and one that another folder hides, and with a search that finds no other `.cmd` stand-in or `;`-joined `PATH` in `infra/owner`

## 2. Every read-only owner check gives the same verdict on Linux as on Windows, offline

- [x] 2.1 Accept Linux, refuse other systems and check Terraform's Linux configuration paths per design D2 (requirement "Read-only owner checks run on Windows and Linux", scenarios "A check on an unsupported operating system" and "Settings that change how Terraform runs"). Verify with the `guarded shell*` cases and a case per unsupported start of `verify.ps1`
- [x] 2.2 Verify private folders and files on Linux, and the link and inside-the-clone checks, per design D3 (scenario "Temporary copies cannot be kept private"). Verify with new `private path*` cases, the `local path*` cases and the temporary folder cases of `bootstrap drift check*`
- [x] 2.3 Make the drift, protected and grant check fixtures prove their Linux behaviour per the table in design D5 (scenarios "A check on Linux" and "A working copy changes during a check"). Verify that `bootstrap drift check*`, `protected verification*`, `grant*` and `dispatcher*` pass on Linux, and that the temporary-files assertions fail when a file is left behind on purpose
- [x] 2.4 Describe both systems in the drift check, identity plan, storage posture, grant and protected verification sections of `infra/owner/README.md`: shell, Terraform configuration paths, temporary folder, `curl`, and what a file hold does not guarantee on Linux. Verify each named path and command against the code

## 3. The dev apply command plans and applies on Linux, and a plan shown there cannot be replaced by a second run

- [x] 3.1 Create and verify the apply folder on Linux per design D3 (requirement "Only the plan that was shown is applied", scenario "Plan files cannot be kept private"). Verify with `apply dev refuses a private folder*` for a linked folder, an open one and a missing local data folder
- [x] 3.2 Allow one run per user and machine on Linux per design D4 (scenarios "A second run on the same machine" and "A run ended without cleaning up"). Verify with `apply dev second run*` cases that use a second process: while planning, asking and applying, after a kill, and with locking switched off
- [x] 3.3 Prove that a plan changed after it was checked is not applied on Linux (scenario "The plan is changed after it was checked"). Verify with the changed-plan cases of `apply dev*`, with the change made by a program outside .NET
- [x] 3.4 Make the remaining `apply dev*` cases pass on Linux (requirement "One local command applies dev infrastructure", scenarios "The same command on Linux" and "Unsupported operating system"). Verify with `-CaseFilter 'apply dev*'`, including the script cases that run in their own process
- [x] 3.5 Describe both systems in the apply section of `infra/owner/README.md`: requirements, plan folder, second run, the accepted last-moment risk, a clone inside a private home folder, and `tmux` or `screen` over SSH. Verify each named path and message against the code

## 4. Someone starting on either machine finds instructions that match it

- [x] 4.1 Remove the Windows-only statements from root `AGENTS.md`, `infra/AGENTS.md`, `infra/README.md`, `docs/dev/setup.md`, `docs/foundation/testing.md` and `docs/foundation/tech-stack.md`, and say that a change to the owner tooling needs its suite on both systems until CI runs it. Verify with a search for `Windows`, `this PC`, `%TEMP%` and `APPDATA` in those files that leaves only statements that are true
- [x] 4.2 Map every new and changed scenario to its case and assertion in `infra/verification.md`, with the manual and live ones marked. Verify that each named case exists

## 5. The whole change is proven on both systems and reviewed

- [ ] 5.1 Run the quick checks: every changed script parses, `terraform -chdir=infra fmt -check -recursive`, `git diff --check` and `openspec validate --all --strict`
- [ ] 5.2 Run the full local tests once on Linux, from a disposable copy and at the same time as 5.3: `infra/owner/test-owner.ps1`, the suites and Terraform tests in `infra/AGENTS.md` and `infra/README.md`, and `backend/scripts/test-deploy-workflow.sh`. Verify that all pass and that no owner case was skipped for the system
- [ ] 5.3 Security review per `docs/foundation/security.md` by a reviewer separate from the implementer, next to the review of spec compliance and code quality. Map each risk in the design to its mitigation and test, compare each Windows branch with `main`, and run `trivy fs --config trivy.yaml .` and `.github/scripts/security.test.sh` without a new suppression. An open HIGH or CRITICAL finding blocks the PR
- [ ] 5.4 **Owner, Windows PC**: run the full `infra/owner/test-owner.ps1` once on the final commit of the pushed branch, from a disposable source-only copy. Verify that it ends without an error. A later fix to shared owner code needs it again
- [ ] 5.5 **Live, read-only, after the owner's yes**: run `infra/owner/verify.ps1 StateStorage` on Linux under the owner's sign-in. Verify `Verified: StateStorage.` and exit `0`, and record the sanitized result in `infra/verification.md`
- [ ] 5.6 **Live, plan only, after the owner's yes**: run `infra/apply-dev.ps1 -PlanOnly` on Linux from the committed branch. Verify `no changes` for both roots and exit `0`, and record the sanitized result. If it shows changes, apply nothing, report them and delete the kept plan
- [ ] 5.7 Draft the PR text with the accepted Linux difference, the results of 5.2 to 5.6 and **Outstanding verification**: the tasks in slice 6, `Protected` and `Package` on Linux, and a first real apply from Linux

## 6. After the merge: dev is checked from Linux against `main`

These can only follow the merge, because both checks require the checked-out commit to be on `main`.

- [ ] 6.1 **Live, read-only, under the owner's sign-in**: from a clean clone on `main` on Linux, run `infra/owner/verify.ps1 Bootstrap` and then `Grants`. Verify `clean` and `Verified: Grants.` with exit `0`, and record the sanitized results in `infra/verification.md`

## Workflow follow-up

- Run the owner suite in GitHub CI, in its own PR.
- Run `Protected` and `Package` on Linux after the next deployment.
- Archive the change after 6.1.

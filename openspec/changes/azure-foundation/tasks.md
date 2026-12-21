# Tasks

## 1. The backend answers health locally and tests run without Azure

- [x] 1.1 Install the .NET 10 SDK and Azurite and record their Windows install steps in `AGENTS.md`, replacing "not yet installed" for the .NET 10 SDK. Verify `dotnet --version` reports 10.x and Azurite starts as documented
- [x] 1.2 Deliver the isolated .NET 10 backend and test solution (D8). Verify warning-free locked builds, local-only emulator configuration and exact local and published versions with build tests
- [x] 1.3 Enforce managed-identity selection and local-only emulator access. Unit tests assert the actual client GUID, expected Table origin and safe failures for missing, conflicting or invalid settings without fallback
- [x] 1.4 Prove empty-table availability, missing table, denied access, network failure and the D6 deadline with Azurite and Azure-shaped non-loopback transport tests; verify no data was written
- [x] 1.5 Deliver the anonymous health response contract. Unit tests assert both status/body pairs, exact version, headers and absence of internal details on exceptions and timeouts
- [x] 1.6 Gate merges with `backend-test`. Exercise passing and failing tests in controlled workflow cases; record hosted evidence in 6.8
- [x] 1.7 Document the backend test command and emulator lifecycle. Exercise overlapping local runs and external emulator reuse to prove isolated data and safe teardown
- [x] 1.8 Enforce dependency locks including the generated worker graph (D8). Test clean build, test and publish with correct, missing and mismatched child locks and verify scanner discovery
- [x] 1.9 Run `dotnet test backend` without Azure sign-in and record the assertions for each backend scenario

## 2. The committed OpenAPI description matches the backend and unmarked breaking changes fail

- [x] 2.1 Carry the existing owner approval for the OpenAPI extension into the PR evidence. Verify the pinned version against D8 and include the real-host compatibility results
- [x] 2.2 Install Azure Functions Core Tools v4, Spectral CLI and oasdiff and record their Windows install steps in `AGENTS.md`. Verify each tool's version command works as documented
- [x] 2.3 Generate the committed health description from the running host. Verify two identical regenerations, both response schemas and anonymous access
- [x] 2.4 Gate merges with `backend-contract`. Exercise clean and missing baselines, drift, lint, comparison errors and breaking changes with label addition and removal in controlled workflow tests
- [x] 2.5 Keep all seven documentation routes local. Real-host tests cover local visibility, hidden flags, non-development defaults, repeated healthy and degraded requests, unsupported methods, unknown paths and malformed or oversized input
- [x] 2.6 Document generation and lint in `AGENTS.md` and verify both commands from a clean checkout
- [x] 2.7 Run `dotnet test backend`, `pwsh -File backend/scripts/update-openapi.ps1` and the documented Spectral lint command; require no contract diff

## 3. Owner-managed resources and access controls pass offline checks

- [x] 3.1 Install tflint with the azurerm ruleset and Trivy, and record their Windows install steps in `AGENTS.md`. Verify `tflint --version` and `trivy --version` work as documented
- [x] 3.2 Replace CI delegation and broad grants with D4 owner-controlled roles, assignments and immutable federation. Mock tests and mutations cover exact subjects, every action/scope pair, forbidden reads and writes, third grants through both providers and wrong principals
- [x] 3.3 Enforce D11 policy in both roots. Run fixtures on both PowerShell versions for forbidden resources and keys, computed names, nested templates, benign nested heredocs and `zipmap` values, malformed plans and safe diagnostics
- [x] 3.4 Deliver `infra-static` without Azure credentials. Verify both roots with format, validation, mock tests, TFLint, Trivy and policy gates, including deliberate format, tag, region, storage and monitoring violations
- [x] 3.5 Document and test scanner coverage including both ARM account bodies. Exercise repository and dedicated scans, fixture compatibility, and the expiry, scope and weakened-control tests for any D11 exception. Record each justification for independent review
- [x] 3.6 Run `terraform -chdir=infra/bootstrap fmt -check -recursive`, `terraform -chdir=infra/bootstrap validate` and `terraform -chdir=infra/bootstrap test` and confirm all pass
- [x] 3.7 Move dev storage, its children, the backend identity and both grants to bootstrap. Verify both accounts and the protected state lifecycle, isolation, private package container and health table with D10 offline tests and mutations
- [x] 3.8 Verify the amended bootstrap independently of the earlier 3.6 result: run `terraform -chdir=infra/bootstrap fmt -check -recursive`, backend-free initialization, `terraform -chdir=infra/bootstrap validate` and `terraform -chdir=infra/bootstrap test` plus both integrated scans

## 4. The agent can operate Terraform safely with separate owner approvals

- [x] 4.1 Document D4 in `AGENTS.md`. Test tenant, subscription and name preconditions, override handling, migration verification, empty dev state initialization, existing-state preservation, interrupted migration and ignored-file cleanup with isolated fixtures
- [x] 4.2 Deliver owner verification of version recovery, locking, state access isolation and credential-free state. Automated fixtures reject missing evidence, unrelated denials and unexpected credential fields without printing values
- [x] 4.3 Compare all direct and inherited grants against the reviewed inventory. Test an unrelated principal, changed role definition, group inheritance, missing pages and insufficient visibility even when the bootstrap plan is clean
- [x] 4.4 Deliver the owner-run storage posture and shared inventory checks. Test explicit shared-key policy, synthetic key/SAS denials, anonymous access, HTTPS, TLS and incomplete inventory. Separate policy evidence from direct signed requests
- [x] 4.5 Verify D13 package privacy with an owner-only container reader grant. Test exact scope, no write or CI access, authenticated existence, stable target across anonymous denial, and rejection of a missing, changed, ambiguous or readable blob
- [x] 4.6 Document the `dev` environment, repository identifiers, restricted deployment identity, main-only branch rule, bypass controls and owner-only UI approval. Test the configuration verifier against missing or broadened protections and forbidden secret configuration
- [x] 4.7 Verify the owner workflow offline with `terraform -chdir=infra/bootstrap test` and all owner-check fixtures. Reserve shared actions for 6.9–6.10 after independent security clearance
- [x] 4.8 Implement the D4 local apply checks and document them in `AGENTS.md`, `infra/owner/README.md` and `docs/foundation/testing.md`. Isolated fixtures must prove one matching saved plan runs once; reject missing, withdrawn, ambiguous, cross-conversation, concurrent or reused authority and changed or unverifiable plans or targets. Verify failures and uncertain outcomes preserve recovery material, block retries without a fresh plan and approval, and expose only redacted results. Assert no automatic state operations, live CI bootstrap plan or apply, local compute deployment or agent deployment approval. Map the new scenarios to assertions in `infra/verification.md`. Require independent security clearance before delegation. Run `pwsh -NoProfile -File infra/owner/test-owner.ps1` and `terraform -chdir=infra/bootstrap test`

- [ ] 4.9 Extend D4 one-attempt checks across local operations. Offline fixtures prove the agent can plan and verify without mutations and refuses missing or mismatched clearance, invalid or reused authority, malformed or oversized evidence, indirect paths, changed targets, competing writers, implicit initialization and cross-operation consent. Preserve prior claims and test redaction
- [ ] 4.10 Implement approved migration from both first-run and already prepared checkouts. Test the pinned CLI with disposable local state and Azure-shaped fixtures for recovery-copy preservation, exactly one expected confirmation, missing or unexpected prompts, first-use evidence, source and destination refusal, interruption, exact remote readback and a clean re-plan
- [ ] 4.11 Guard agent initialization of empty dev state. Test first use, existing or missing established state, history, incomplete listings, concurrent access and verified empty readback before CI
- [ ] 4.12 Implement separately approved recovery. Test a verified restore and backup preservation with disposable fixtures, and reject stale, ambiguous, unauthorized or interrupted operations without automatic retries
- [ ] 4.13 Implement separately approved cleanup. Test exact file inventory, version and ETag changes, historical and external copies, partial deletion, final hygiene and retention of backend metadata and attempt records
- [ ] 4.14 Update `infra/owner/README.md`, `AGENTS.md` and `docs/foundation/testing.md` for agent execution through ongoing operations. Exercise the runbook with isolated fixtures, including resume after preparation without replay, no owner Terraform input and no agent deployment approval. Map each scenario to its test and assertion in `infra/verification.md`
- [ ] 4.15 Security review before live use: independently verify the revised D4 procedure and exact helpers against each threat and refusal case. Record severity, disposition and evidence. Require clearance before migration or other live use. Run `pwsh -NoProfile -File infra/owner/test-owner.ps1` and `terraform -chdir=infra/bootstrap test`

## 5. Eligible pull requests show a safe read-only plan and the owner can detect protected drift

- [x] 5.1 Deliver dev compute using existing foundation metadata (D2, D5, D7). Offline tests assert Flex runtime, memory, scale cap, identity, deployment origin, HTTPS/TLS, both publishing policies and the expected settings; mutations reject additional writers and roles through either provider
- [x] 5.2 Enforce plan policy on both providers and both roots. Fixtures verify naming and child exemptions, tags, location, monitoring, unknown fields and complete plan status on PowerShell 5.1 and pwsh
- [x] 5.3 Deliver `infra-plan`. Controlled workflow tests prove eligible and Android-only plans, sticky comment updates, safe failure reporting, no credentials on fork or Dependabot runs and failure on missing configuration
- [x] 5.4 Deliver and document the D7 owner comparison after deployment and before each later approval. Test missing, duplicate, unexpected, changed or inaccessible settings and unknown revisions. Verify only confirmed drift permits a narrowly reviewed repair, sign-off requires clean rechecks and no live values enter logs or state
- [x] 5.5 Verify read-only planning and limits of coverage. Test private plan handling, redacted summaries, hostile keys, missing state, readable drift and rejection of credential or subscription permissions
- [x] 5.6 Run `terraform -chdir=infra fmt -check -recursive`, `terraform -chdir=infra validate` and `terraform -chdir=infra test` and confirm all pass
- [x] 5.7 Recheck the amended root after 5.6: run `terraform -chdir=infra fmt -check -recursive`, backend-free initialization, `terraform -chdir=infra validate`, `terraform -chdir=infra test` and both policy suites

## 6. The reviewed branch can reach an owner-gated deployment from main

- [x] 6.1 Deliver D13 health and dev posture verification. Host and synthetic tests cover retry expiry, SHA, ten-call warm median, hidden routes, peer rejection versus client incapability on both services, HTTP, private container policy, explicit shared-key policy, both publishing controls and dev inventory
- [x] 6.2 Gate `deploy-dev` on the approved environment and exact main branch. Workflow tests prove path selection, branch and tag refusal before sign-in, rejection, serialization, policy enforcement, same-plan apply and safe diagnostics. Simulate partial apply; verify preserved state, no upload and a subsequent plan showing remaining changes
- [x] 6.3 Add `.github/workflows/backend-nightly.yml` with the `backend-coldstart` job per design D12 (scheduled and manual, no Azure sign-in, timed anonymous health call against `vars.DENZ_DEV_API_BASE_URL`, failing above 10 s, time written to the job summary). This covers the "Performance criteria" requirement's cold-start scenario. Verify that a run without the variable set fails with a clear message rather than passing silently
- [x] 6.4 Map offline assertions and controlled workflow cases to backend, contract, static and plan scenarios. Check Android offline and signed-out behaviour with existing tests and a check for backend coupling. Reserve hosted results for 6.8 and 6.10
- [x] 6.5 Publish the locked SHA package through D12 direct bearer upload. Test wrong targets, unsafe FTP/SCM posture before and after, redirects, ambiguous deployment status, timeouts, stale SHA and failure redaction. Assert no wrapper, key lookup or Basic fallback
- [x] 6.6 Extend supply-chain gates with built C# CodeQL, NuGet and both Terraform Dependabot scopes, reviewed locks and scanner checks. Verify Kotlin support or document the limitation and require Detekt, Lint, Trivy and dependency review
- [x] 6.7 Security review before publication: a separate reviewer must recheck the open High findings on delegation and deployment, map D4–D15 threats to mitigations and tests, and review inputs, logs, privileges, dependencies and exceptions. Record severity, status and evidence. No PR or shared changes with an open High or Critical
- [x] 6.8 After clearance and authorization, open the PR through `create-pr`. Verify hosted backend, contract, infrastructure static and security checks and the controlled negative cases. Record the approved cost, dependency and scanner decisions, security findings and outstanding verification
- [ ] 6.9 Retain evidence of GitHub protections before federation, the single approved bootstrap apply and local preparation. After 4.15 the agent resumes at migration preflight. Obtain distinct approvals for migration, cleanup and dev initialization. Verify remote state, a no-op agent re-plan, cleanup, empty initial dev state, live roles and subjects and posture. Record sanitized evidence without repeating the apply
- [ ] 6.10 With owner authorization configure the verified non-secret identifiers and exercise the first read-only live CI plan. Record safe comment updates, failure and skip evidence, state isolation, effective denials and absence of sensitive fields. The local agent verifies lock contention and version recovery only on disposable state with separate owner approvals
- [ ] 6.11 (owner) Once green, add `infra-static`, `infra-plan`, `backend-test` and `backend-contract` to existing required checks with authorization. Verify protection with `gh`, update testing.md and check the D14 commands and owner rules in `AGENTS.md`
- [ ] 6.12 Security review before merge: independently reconcile hosted evidence with 6.7, verify environment controls and green `security-scan`, `dependency-review` and `codeql`. Record all findings and remaining live checks in the PR through `create-pr`; open High or Critical findings block merge
- [ ] 6.13 Run `terraform -chdir=infra test`, `terraform -chdir=infra/bootstrap test`, `dotnet test backend` and documented lint, contract and scan gates. Confirm all required PR checks are green and the pre-merge ref guard and branch policy are verified

## 7. After owner approval the deployed revision passes live checks and both roots converge

- [ ] 7.1 (owner) Merge after clearance. Once the workflow is on the default branch, exercise an authorized non-main dispatch and confirm environment refusal before sign-in. Reject a pending main run and verify unchanged infrastructure and code
- [ ] 7.2 (owner) Approve the intended main deployment in the GitHub UI. Verify the wait, successful plan and apply, direct bearer upload, exact health SHA, safe output and D13 dev checks. Record the warm median and, with separate authorization, a bounded repeated-request check at expected dev load under the one-instance cap
- [ ] 7.3 The agent verifies the fresh local bootstrap plan, protected CI compute plan and D7 comparison against the deployed revision. Run the D13 package privacy check against the deployed ZIP under the owner's sign-in. Confirm state hygiene, all-principal grant inventory and inheritance, exactly two backend grants, shared inventory, only the two intended groups, tags, region and no Azure secrets. Report sanitized results
- [ ] 7.4 (owner) Set `DENZ_DEV_API_BASE_URL` from verified output after authorization. Verify the variable, idle metric and first-call latency after idle with the nightly probe. Record missing idle evidence as inconclusive
- [ ] 7.5 Security review: a reviewer separate from the implementer verifies live evidence against D4–D15 and the pre-merge findings. Update the evidence, dispositions and outstanding risks; any open High or Critical blocks completion
- [ ] 7.6 Run `terraform -chdir=infra test`, `terraform -chdir=infra/bootstrap test` and `dotnet test backend` on `main`. Confirm the scenario-to-test map and all required live results before archive

## Workflow follow-up

- Dependent plans follow D4: `sign-in` inherits AzAPI in both roots; `sync` and `account-deletion` provision tables through approved local bootstrap before compute deployment. `sync` reuses the storage client factory.
- Archive only after the approved deployment and verification are complete.

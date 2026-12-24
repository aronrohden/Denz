# Denz - Automated Test Harness

Goal: fast, deterministic, machine-readable feedback so every feature behavior is covered by automated tests and nothing reaches `main` untested.
Principle: most checks run on the JVM in seconds with no emulator. Emulator and cloud checks are kept small.

## Layers

| Layer | Tool | Runs on | CI gate |
|---|---|---|---|
| Format / static | Spotless + ktlint, Detekt (+ compose-rules), Android Lint (warningsAsErrors + baseline) | JVM | Required when Android CI runs |
| Architecture rules | Konsist (layer boundaries, naming, no I/O on main, no Room in UI) | JVM | Required |
| Unit | JUnit 4 (Android modules), kotlinx-coroutines-test, Turbine, AssertK, hand-written fakes (MockK only at system edges), Kover coverage floor | JVM | Required |
| Room / WorkManager | Robolectric, in-memory Room, `work-testing` (TestDriver) | JVM | Required |
| Compose UI + screenshots | compose-ui-test on Robolectric + **Roborazzi** (light/dark, phone/tablet; a11y checks) | JVM | Required (`verifyRoborazziDebug`) |
| Instrumented (Room migrations, MSAL smoke) | Gradle Managed Devices (ATD) / `reactivecircus/android-emulator-runner` | Linux KVM emulator | Required, small suite |
| E2E user journeys | **Maestro** YAML flows (incl. airplane-mode offline flow) on the `e2e` build; fake auth via Hilt | Emulator | Smoke set required (every journey today); no nightly Maestro run |
| Performance | Baseline Profile generation; Compose stability report diff; Macrobenchmark (startup, frame timing) | GMD; real device / Firebase Test Lab | Stability + profile freshness on PR; benchmarks nightly on the CI emulator, monitoring deterioration against a baseline (10% alert, no absolute targets there); absolute targets on the reference device; local benchmarks once per change or direct PR, at the end, and only if it touches a performance-sensitive path |
| Backend unit / integration | xUnit + Azurite (service container) | Linux runner | Required |
<<<<<<< HEAD
| API contract | OpenAPI spec committed; Spectral lint; oasdiff breaking-change gate; JVM test of the app's `MeApi` against the committed spec (generated Kotlin client from the sync change) | Runner | Required |
=======
| API contract | OpenAPI spec committed; Spectral lint; oasdiff breaking-change gate; generated Kotlin client | Runner | Required |
>>>>>>> origin/main
| IaC static | `terraform fmt -check`, `validate`, tflint (azurerm), Trivy config scan; plan policy, forbidden-resource and user-flow checker fixtures | Runner | Required |
| IaC tests / plan | `terraform test` with `mock_provider`; redacted dev compute plan via GitHub OIDC posted to PR | Runner + Azure | Required; CI checks the bootstrap and identity roots offline only. Protected dev deployment runs from `main` after the owner approves the `dev` environment in the GitHub UI. |
| Owner bootstrap verification | `pwsh -NoProfile -File infra/owner/test-owner.ps1` and `terraform -chdir=infra/bootstrap test` after backend-free locked init | Local, isolated fixtures and mock providers | Targeted cases (`-CaseFilter`) while writing, the full suite once after the whole change; independent security clearance of the exact procedure and tooling revision before a state-changing operation; the read-only live checks need none |
| Security scan | Trivy (vulnerabilities, secrets, IaC misconfig), GitHub dependency review, CodeQL; detail in `security.md` | Runner | Required (`security-scan`, `dependency-review`, `codeql`) |
<<<<<<< HEAD
| Cloud smoke | Health probe (`backend-nightly`); `deploy-dev` smoke of health and anonymous `/api/me` (401). No Entra test user (it would need a stored password): the owner checks real sign-in on a device | Azure | Nightly; after each deployment |
=======
| Cloud smoke | Health probe (`backend-nightly`); `deploy-dev` smoke of health and anonymous `/api/me` (401). No Entra test user (it would need a stored password) | Azure | Nightly; after each deployment |
>>>>>>> origin/main

## Offline-first and sync scenarios (required test matrix)

- Create/edit/delete offline then sync on reconnect.
- Signed-out use is fully functional; sign-in later uploads local data.
- Edit-edit conflict resolved per the policy chosen in the sync change (ETag / `If-Match` on Table Storage).
- Delete tombstones, partial batch failure, idempotent retry (client-generated IDs).
- Injected `Clock` and `NetworkMonitor` fakes; property-based tests for merge logic.

## Agent workflow

1. Ensure every feature and every OpenSpec spec scenario has automated test coverage. Writing a test before the code is fine, but test ordering never blocks work.
2. Run the local fast loop (commands in `AGENTS.md`) and fix any failures.
3. Open a PR. CI runs all required checks, and branch protection blocks merge until they are green.
4. The human reviews the PR summary, screenshot diffs and Maestro recordings, not the code.

The hard testing requirement is that automated tests cover every feature and spec scenario and pass. The order in which tests and code were written is never checked.

The [D4 runbook](../../infra/owner/README.md#local-terraform-authority) keeps owner review, one-attempt authorization and the owner's GitHub UI approval separate from the agent's Terraform commands and expected prompt handling. Its fixtures use disposable checkouts, synthetic attestations, private attempt records and stand-ins for external calls. They check exact apply execution with closed input, policy-checked read-only planning, refused cross-operation consent, contention and restart, redaction and an unchanged pending dev deployment. The `native remote plan *` cases use stand-ins for storage and Terraform to check the exact arguments, GET and HEAD requests only, a loss or change of state before `init`, before `plan`, during `plan` and after policy (with Terraform reporting success), unusable state, unmet preconditions, failed steps and the hand-over to the guarded apply. The Terraform 1.14.9 behaviour behind them was measured in a spike that is not a test; repeat it on a Terraform upgrade. Copied and renamed snapshot plans are refused for both apply targets; the native planning record is required even after policy checks. A separate Terraform 1.14.9 archive fixture uses built-in resources only in an isolated local root. Run these checks without Azure or GitHub sign-in and never run them in the prepared checkout. The scenario assertions and remaining live evidence are in [`infra/verification.md`](../../infra/verification.md).

The [repeatable bootstrap drift check](../../infra/owner/README.md#repeatable-bootstrap-drift-check) cases use `-CaseFilter 'bootstrap drift check*'`. Run `pwsh -NoProfile -File infra/owner/test-owner.ps1` from a disposable source-only copy with Terraform 1.14.9, Bash (Git Bash on Windows) and `jq` available, and no `ARM_`, `AZURE_` or `TF_` overrides. The drift check cases drive `verify.ps1`'s `Bootstrap` mode from disposable clones with a synthetic applied record and no journal, receipt or retained copy. Azure reads and sign-in are simulated; the D11 policy is the production one, and pinned Terraform cases use built-in resources. The [protected verification](../../infra/owner/README.md#post-deploy-and-pre-approval-verification) cases use `-CaseFilter 'protected verification*'` in the same copy. They drive `verify.ps1`'s `Protected` mode from the same kind of clone, with simulated GitHub, health, settings, state reads and Terraform, and no private inputs. The Protected correction fixture passes the reviewed export to `backend/scripts/test-deploy-workflow.sh`, which checks the exact `main` ref, exercises its simulated owner gate, and executes the workflow's extracted plan, policy and apply commands with stand-ins. The fixture feeds the resulting simulated apply history through the production chronology verifier and requires fresh clean plans and a successful protected comparison. No owner Terraform input or agent deployment approval is used.

The [effective grant check](../../infra/owner/README.md#effective-grants) cases use `-CaseFilter 'RBAC*'` for the comparison and `-CaseFilter 'grant*'` for `verify.ps1`'s `Grants` and `Package` modes and the baseline preview. The latter run from disposable clones with a synthetic committed baseline, synthetic principals and simulated reads. The live baseline, live grants and directory name lookups are not covered.

The guarded apply cases use `-CaseFilter 'local apply*'`, and the planning entry cases `-CaseFilter 'owner inspection*'` and `-CaseFilter 'native remote*'`. The request limits on state are covered by `-CaseFilter 'state request*'`, and the inventory with its tolerated missing resources by `-CaseFilter 'bootstrap state inventory*'`.

**Live evidence is separate:** after state setup run the repeatable drift check and the effective grant check, and after each deployment run protected verification, all under the owner's sign-in. These read-only checks need no approval, clearance or retained copy. The drift check and protected verification read state with GET and HEAD only, require an unchanged version and ETag and no lease, and plan against temporary local copies that are removed on exit. Offline success does not certify Azure responses, live provider operations, access or sign-off.

Agent assist: Maestro MCP (`maestro mcp`) and mobile-mcp let agents inspect and drive the emulator while authoring flows. Explored flows are committed as Maestro YAML so they run deterministically in CI.

## Branch protection (main)

Status: enabled from the start (2026-12-14). Required status checks are added by the CI change as each check comes into existence.

- PR required, linear history, no force-push.
- Required status checks: all "Required" rows above.
- Plans for infra changes visible in the PR.

## Required checks now

Branch protection lists only the checks that exist. Current list on `main`:

- `security-scan`
- `dependency-review`
- `codeql (actions)`
- `codeql (csharp)`
- `android-quick`
- `android-assemble`
- `android-device`
- `infra-static`
- `infra-plan`
- `backend-test`
- `backend-contract`

In `.github/workflows/android.yml`, `android-quick` runs `quickCheck` (which includes `verifyNoFakeSignIn`), `android-assemble` builds debug and release, and `android-device` runs the instrumented tests on an emulator with gesture and 3-button navigation, then the Maestro smoke set on the `e2e` build (locally: `.\gradlew.bat installE2e`). The security checks are described in `security.md`. Add a check here in the same PR that adds it to branch protection.

## When Android CI runs

On pull requests and pushes to `main`, the `changes` job checks the full Git diff. It skips the three Android jobs only when every changed path is allowlisted in `.github/scripts/android-scope.sh`: root Markdown, documentation, agent instructions and configuration, OpenSpec artifacts, `backend/` (except `backend/openapi/`, which the app's contract test reads), `infra/`, or explicitly listed CI-only files. The classifier's own fixtures always run. Any Android file, Android workflow, or unknown path runs the full Android suite, even in a mixed PR. Both sides of a rename must qualify.

Changes to OpenSpec or `android.yml` also run `openspec validate --all --strict` using the checksum-pinned CLI in `android.yml`. If the diff is unavailable, both Android and OpenSpec checks run. A failure in `changes` fails the required `android-quick` check. The workflow itself always starts so required checks can report their status. Security checks and nightly benchmarks keep their existing triggers.

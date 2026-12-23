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
| E2E user journeys | **Maestro** YAML flows (incl. airplane-mode offline flow); fake auth via Hilt | Emulator | Smoke set required; full suite nightly |
| Performance | Baseline Profile generation; Compose stability report diff; Macrobenchmark (startup, frame timing) | GMD; real device / Firebase Test Lab | Stability + profile freshness on PR; benchmarks nightly on the CI emulator, monitoring deterioration against a baseline (10% alert, no absolute targets there); absolute targets on the reference device; local benchmarks only for slices touching performance-sensitive paths |
| Backend unit / integration | xUnit + Azurite (service container) | Linux runner | Required |
| API contract | OpenAPI spec committed; Spectral lint; oasdiff breaking-change gate; generated Kotlin client | Runner | Required |
| IaC static | `terraform fmt -check`, `validate`, tflint (azurerm), Trivy config scan | Runner | Required |
| IaC tests / plan | `terraform test` with `mock_provider`; redacted dev compute plan via GitHub OIDC posted to PR | Runner + Azure | Required; CI checks bootstrap offline only. Protected dev deployment runs from `main` after the owner approves the `dev` environment in the GitHub UI. |
| Owner bootstrap verification | `pwsh -NoProfile -File infra/owner/test-owner.ps1` and `terraform -chdir=infra/bootstrap test` after backend-free locked init | Local, isolated fixtures and mock providers | Targeted cases (`-CaseFilter`) while writing, the full suite once after the whole change; independent security clearance of each procedure and exact tooling revision before live use |
| Security scan | Trivy (vulnerabilities, secrets, IaC misconfig), GitHub dependency review, CodeQL; detail in `security.md` | Runner | Required (`security-scan`, `dependency-review`, `codeql`) |
| Cloud smoke | Ephemeral/dev Table Storage via managed identity; real Entra test user | Azure | Nightly |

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

The [D4 runbook](../../infra/owner/README.md#local-terraform-authority) keeps owner review, one-attempt authorization and the owner's GitHub UI approval separate from the agent's Terraform commands and expected prompt handling. Its fixtures use disposable checkouts, synthetic attestations, private attempt records and stand-ins for external calls. They check exact apply execution with closed input, policy-checked read-only planning, refused cross-operation consent, contention and restart, redaction and an unchanged pending dev deployment. The native remote planning cases end a successful read-only preflight with a vanished or truncated target and verify that lease approval still cannot start Terraform. Copied and renamed snapshot plans are refused for both apply targets; the native planning record is required even after policy checks. A separate Terraform 1.14.9 archive fixture uses built-in resources only in an isolated local root. Run these checks without Azure or GitHub sign-in and never run them in the prepared checkout. The scenario assertions and remaining live evidence are in [`infra/verification.md`](../../infra/verification.md).

The [repeatable bootstrap drift check](../../infra/owner/README.md#repeatable-bootstrap-drift-check) cases use `-CaseFilter 'bootstrap drift check*'`. Run `pwsh -NoProfile -File infra/owner/test-owner.ps1` from a disposable source-only copy with Terraform 1.14.9, Bash (Git Bash on Windows) and `jq` available, and no `ARM_`, `AZURE_` or `TF_` overrides. The drift check cases drive `verify.ps1`'s `Bootstrap` mode from disposable clones with a synthetic applied record and no journal, receipt or retained copy. Azure reads and sign-in are simulated; the D11 policy is the production one, and pinned Terraform cases use built-in resources. The [protected verification](../../infra/owner/README.md#post-deploy-and-pre-approval-verification) cases use `-CaseFilter 'protected verification*'` in the same copy. They drive `verify.ps1`'s `Protected` mode from the same kind of clone, with simulated GitHub, health, settings, state reads and Terraform, and no private inputs. The Protected correction fixture passes the reviewed export to `backend/scripts/test-deploy-workflow.sh`, which checks the exact `main` ref, exercises its simulated owner gate, and executes the workflow's extracted plan, policy and apply commands with stand-ins. The fixture feeds the resulting simulated apply history through the production chronology verifier and requires fresh clean plans and a successful protected comparison. No owner Terraform input or agent deployment approval is used.

The [effective grant check](../../infra/owner/README.md#effective-grants) cases use `-CaseFilter 'RBAC*'` for the comparison and `-CaseFilter 'grant*'` for `verify.ps1`'s `Grants` and `Package` modes and the baseline preview. The latter run from disposable clones with a synthetic committed baseline, synthetic principals and simulated reads. The live baseline, live grants and directory name lookups are not covered.

The same suite exercises [prepared-source reconciliation](../../infra/owner/README.md#prepared-bootstrap-source-reconciliation) with a synthetic historical apply, a second equivalent unclaimed plan, simulated sign-in and separate authority to append the binding. Disposable Azure-shaped responses distinguish the original data writes from lock metadata versions and exercise fresh read-only failure diagnosis, isolated D11 policy, and a durable receipt for both first-run and reconciled sources. Ordinary snapshot cases reject local apply provenance without a verified receipt. The pinned Terraform CLI fixtures use local backends and a Node loopback state simulator to exercise the exact one-time prompt, local serial preservation and the serial increment over an initialized remote state manager. Synthetic child processes also verify normal shutdown and termination of a hung child when confirmation evidence fails. See [4.11 verification](../../infra/verification.md#prepared-bootstrap-reconciliation-and-migration-411) for the scenario assertions and separate live evidence.

The [guarded first-use dev initialization](../../infra/owner/README.md#guarded-first-use-dev-initialization) cases use `-CaseFilter 'dev initialization*'` for the fast loop in the same disposable source-only copy. The normal owner entry runs against synthetic storage and a disposable journal: it refuses existing or unverified targets and replays, holds the journal through the native call, and independently rereads the versioned empty state and durable receipt before a read-only CI handoff. The Terraform 1.14.9 HTTP loopback case confirms `init` opens the missing backend and workspace display stays local; the Azure lease and version responses are modeled from pinned source and public documentation. The simulated deployment gate remains pending, and the process runner closes stdin before Terraform runs. Run `bash backend/scripts/test-deploy-workflow.sh` with Git Bash and `jq` to exercise the actual closed workflow gate after simulated owner approval and after loss, truncation or unverifiable state following successful synthetic preflight. The fixture rereads the files and requires no sign-in, Terraform or publish call. The existing downstream regressions (including the Protected correction fixture) execute only the extracted steps with stand-ins and run against the production workflow steps. See [4.12 verification](../../infra/verification.md#guarded-first-dev-initialization-412).

The dev-initialization fixtures also cover a deleted historical blob outside the listing's `Blobs` element, an output named `Count`, and disagreements between the current read and the history listing during failure diagnosis. They verify refusal, evidence preservation, and the absence of a CI handoff.

For [guarded bootstrap recovery](../../infra/owner/README.md#guarded-bootstrap-recovery), use `-CaseFilter 'bootstrap recovery*'` in the same source-only copy. File-backed versions model a conditional restore and separately authenticated readback. The fixtures require the reviewed rollback copy before the one write, reread the original apply and recorded restore, and run the D11 policy against a simulated Terraform export from the isolated last-applied sources. They exercise lower-serial refusal, changed history and inventories, a later apply at the same revision and serial, drift, stale evidence and interruption. The simulated deployment stays pending and snapshot planning uses closed input. These fixtures do not establish live service behavior or clearance. See [4.13 verification](../../infra/verification.md#guarded-bootstrap-recovery-413).

For [separately approved bootstrap cleanup](../../infra/owner/README.md#separately-approved-bootstrap-cleanup), use `-CaseFilter 'bootstrap cleanup*'` in the same disposable source-only copy. The fixtures exercise the read-only D11 preview and separately authorized removal of actual disposable files, including private plans and exports and historical and external copies. They pin the current blob version, ETag and bytes with simulated reads and check refusal of contradictory listings. A Windows file held open without delete sharing demonstrates partial removal: the protected copy and unresolved record survive, the old approval cannot be replayed, and fresh verification of the revised inventory needs new approval. They reread backend metadata and durable source, migration and recovery records after removal, verify the applied revision again, and assert closed Terraform input and a still-pending simulated deployment. See [4.14 verification](../../infra/verification.md#separately-approved-bootstrap-cleanup-414).

**Live evidence is separate:** after migration and again after deployment, require independently cleared authenticated capture and current-version/ETag checks around real provider refresh under the owner's verified inspection authority. Require a clean policy result, matching state and recovery evidence, and no writes or leases; separately verify effective grants and protected settings. Offline success does not certify Azure responses, live provider operations, access or sign-off. Retain private material until individually reviewed and separately approved for cleanup.

Agent assist: Maestro MCP (`maestro mcp`) and mobile-mcp let agents inspect and drive the emulator while authoring flows. Explored flows are committed as Maestro YAML so they run deterministically in CI.

## Branch protection (main)

Status: enabled from the start (2026-12-14). Required status checks are added by the CI change as each check comes into existence.

- PR required, linear history, no force-push.
- Required status checks: all "Required" rows above.
- Plans for infra changes visible in the PR.

## Required checks now

Branch protection lists only the checks that exist. Current list (workflow `.github/workflows/android.yml`; `android-quick` runs `quickCheck`, `android-assemble` builds debug and release, and `android-device` runs the instrumented tests on an emulator with gesture and 3-button navigation, then the Maestro smoke flow):

- `android-quick`
- `android-assemble`
- `android-device`

The security checks are listed in `security.md`. Add a check here in the same PR that adds it to branch protection.

## When Android CI runs

On pull requests and pushes to `main`, the `changes` job checks the full Git diff. It skips the three Android jobs only when every changed path is allowlisted in `.github/scripts/android-scope.sh`: root Markdown, documentation, agent instructions and configuration, OpenSpec artifacts, `backend/`, `infra/`, or explicitly listed CI-only files. The classifier's own fixtures always run. Any Android file, Android workflow, or unknown path runs the full Android suite, even in a mixed PR. Both sides of a rename must qualify.

Changes to OpenSpec or `android.yml` also run `openspec validate --all --strict` using the checksum-pinned CLI in `android.yml`. If the diff is unavailable, both Android and OpenSpec checks run. A failure in `changes` fails the required `android-quick` check. The workflow itself always starts so required checks can report their status. Security checks and nightly benchmarks keep their existing triggers.

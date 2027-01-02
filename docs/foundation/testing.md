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
| E2E user journeys | **Maestro** YAML flows (incl. airplane-mode offline flow) on the `e2e` build; fake auth via Hilt | Emulator | Every flow required, one CI job per section; no nightly Maestro run |
| Performance | Compose stability report diff, StrictMode and R8 release build on PRs; timing tests, profile coverage, Baseline Profile generation and Macrobenchmark (startup, frame timing) at the [release performance gate](#release-performance-gate) | JVM; CI emulator; real device | Guards on PRs; nothing is measured on PRs or on a schedule |
| Backend unit / integration | xUnit + Azurite (service container) | Linux runner | Required |
| API contract | OpenAPI spec committed; Spectral lint; oasdiff breaking-change gate; the app's Kotlin client generated from the committed spec; contract fixtures, merge vectors and the sync registry checked by both sides | Runner | Required |
| IaC static | `terraform fmt -check`, `validate`, tflint (azurerm), Trivy config scan; plan policy, forbidden-resource and user-flow checker fixtures | Runner | Required |
| IaC tests / plan | `terraform test` with `mock_provider`; redacted dev compute plan via GitHub OIDC posted to PR | Runner + Azure | Required; CI checks the bootstrap and identity roots offline only. Protected dev deployment runs from `main` after the owner approves the `dev` environment in the GitHub UI. |
| Owner bootstrap verification | `pwsh -NoProfile -File infra/owner/test-owner.ps1` and `terraform -chdir=infra/bootstrap test` after backend-free locked init | Local, isolated fixtures and mock providers | Targeted cases (`-CaseFilter`) while writing, the full suite once after the whole change; independent review of the exact commands before state setup, restore or unlock; the dev apply command and the read-only live checks need none |
| Security scan | Trivy (vulnerabilities, secrets, IaC misconfig), GitHub dependency review, CodeQL, workflow lint (actionlint, zizmor); detail in `security.md` | Runner | Required (`security-scan`, `dependency-review`, `codeql`, `workflow-lint`) |
| Cloud smoke | Health probe (`backend-nightly`); `deploy-dev` smoke of health and anonymous `/api/me` (401). No Entra test user (it would need a stored password): the owner checks real sign-in on a device | Azure | Nightly; after each deployment |

## Local verification

A change is verified on the development machine. Tasks, checkboxes and reports never wait for a GitHub run unless the task, the spec or the owner says so and why. Run the rows for the areas the change touched, once, at its end.

On Windows, run `.sh` scripts with Git Bash (`& 'C:\Program Files\Git\bin\bash.exe' <script>`); plain `bash` there is WSL. On Linux, use `bash`, and read `.\gradlew.bat` below as `./gradlew` and `\` in paths as `/`.

| CI check | Run locally |
|---|---|
| `changes` | `openspec validate --all --strict`; for CI path changes, `.github/scripts/android-scope.test.sh` |
| `android-quick` | `.\gradlew.bat quickCheck` from `android/` |
| `android-assemble` | `.\gradlew.bat assembleDebug assembleRelease`, plus any other command or assertion in the job |
| `android-device` | `.\gradlew.bat connectedCheck`, `node android/ci/maestro-local.mjs` (all flows and the workout log check), the Node script tests (`android/AGENTS.md`) and, from `android/`, `node ci/verify-install-replace.mjs` with `ANDROID_SERIAL` set (needs `assembleDebug` first and the API 31 AVD `denz_phone_api31`, see `docs/dev/setup.md`). CI uses 3-button navigation for Maestro. When the change touches insets, run `connectedCheck` with gesture navigation and rerun the two insets test classes with 3-button (commands and the `assert-every-test-ran.mjs` check are in `.github/workflows/android.yml`) |
| `backend-test` | `dotnet restore backend --locked-mode --warnaserror`, `dotnet test backend --warnaserror` and the script tests in `backend/AGENTS.md` |
| `backend-contract` | The contract commands in `backend/AGENTS.md` |
| `infra-static`, `infra-plan` | The offline checks in `infra/AGENTS.md` and `infra/README.md`; for dev changes `infra/apply-dev.ps1 -PlanOnly` |
| `security-scan` | From the repo root: `trivy fs --config trivy.yaml .` and `.github/scripts/security.test.sh` |
| `workflow-lint` | When workflows change: actionlint with ShellCheck (in WSL on Windows) and `zizmor .github/workflows` with `GH_TOKEN` set (`docs/dev/setup.md`) |
| `codeql`, `dependency-review` | GitHub only: merge gate, never a task |

Named exception: screenshot goldens are recorded on Linux by the `android-screenshots-record` workflow; `quickCheck` verifies them locally.

## Offline-first and sync scenarios (required test matrix)

- Create/edit/delete offline then sync on reconnect.
- Signed-out use is fully functional; sign-in later uploads local data.
- Edit-edit conflict resolved per the policy chosen in the sync change (ETag / `If-Match` on Table Storage).
- Delete tombstones, partial batch failure, idempotent retry (client-generated IDs).
- Injected `Clock` and `NetworkMonitor` fakes; property-based tests for merge logic.

## Agent workflow

1. Ensure every feature and every OpenSpec spec scenario has automated test coverage. Writing a test before the code is fine, but test ordering never blocks work.
2. Run the local fast loop (commands in `AGENTS.md` and the folder `AGENTS.md` files) and fix any failures.
3. Run the [local verification](#local-verification), and once every task is ticked open a PR. CI runs all required checks, and branch protection blocks merge until they are green; follow failures up until they pass.
4. The human reviews the PR summary, screenshot diffs and Maestro recordings, not the code.

The hard testing requirement is that automated tests cover every feature and spec scenario and pass. The order in which tests and code were written is never checked.

The [dev apply command](../../infra/owner/README.md#apply-dev-infrastructure) cases use `-CaseFilter 'apply dev*'`. They run `infra/apply-dev.ps1` against disposable Git clones with stand-ins for Azure, state and Terraform, and check its source, sign-in and state checks, the prompts, the two-step form, deletions, clean-up and the order of the roots. Pinned Terraform 1.14.9 cases with built-in resources and local state check an outdated plan, a single apply, a retry after a partial failure and unsaved state. No case touches Azure. The scenario assertions and remaining live evidence are in [`infra/verification.md`](../../infra/verification.md).

The [repeatable bootstrap drift check](../../infra/owner/README.md#repeatable-bootstrap-drift-check) cases use `-CaseFilter 'bootstrap drift check*'`. Run `pwsh -NoProfile -File infra/owner/test-owner.ps1` from a disposable source-only copy with Terraform 1.14.9, Bash (Git Bash on Windows) and `jq` available, and no `ARM_`, `AZURE_` or `TF_` overrides. A change to the owner tooling needs this suite on both Windows and Linux until CI runs it. The drift check cases drive `verify.ps1`'s `Bootstrap` mode from disposable clones with no record of an earlier apply and no retained copy. Azure reads and sign-in are simulated; the D11 policy is the production one, and pinned Terraform cases use built-in resources. The [protected verification](../../infra/owner/README.md#post-deploy-and-pre-approval-verification) cases use `-CaseFilter 'protected verification*'` in the same copy. They drive `verify.ps1`'s `Protected` mode from the same kind of clone, with simulated GitHub, health, settings, state reads and Terraform, and no private inputs. The Protected correction fixture passes the reviewed export to `backend/scripts/test-deploy-workflow.sh`, which checks the exact `main` ref, exercises its simulated owner gate, and executes the workflow's extracted plan, policy and apply commands with stand-ins. The fixture feeds the resulting simulated apply history through the production chronology verifier and requires fresh clean plans and a successful protected comparison. No owner Terraform input or agent deployment approval is used.

The [effective grant check](../../infra/owner/README.md#effective-grants) cases use `-CaseFilter 'RBAC*'` for the comparison and `-CaseFilter 'grant*'` for `verify.ps1`'s `Grants` and `Package` modes and the baseline preview. The latter run from disposable clones with a synthetic committed baseline, synthetic principals and simulated reads. The live baseline, live grants and directory name lookups are not covered.

The request limits on state are covered by `-CaseFilter 'state request*'`, and the inventory with its tolerated missing resources by `-CaseFilter 'bootstrap state inventory*'`.

**Live evidence is separate:** after state setup run the repeatable drift check and the effective grant check, and after each deployment run protected verification, all under the owner's sign-in. These read-only checks need no approval, clearance or retained copy. The drift check and protected verification read state with GET and HEAD only, require an unchanged version and ETag and no lease, and plan against temporary local copies that are removed on exit. Offline success does not certify Azure responses, live provider operations, access or sign-off.

Agent assist: Maestro MCP (`maestro mcp`) and mobile-mcp let agents inspect and drive the emulator while authoring flows. Explored flows are committed as Maestro YAML so they run deterministically in CI.

## Maestro sections

A section is a folder of flows under `android/maestro/flows/`. Each one is its own `android-device-flows` job, so sections run in parallel and a flow cannot rely on another section's flows.

| Section | Journeys |
|---|---|
| `account` | Sign-in and sign-out, sync, account deletion, offline sign-in |
| `programs` | Program editor, share and import |
| `records` | Personal records and the workout summary, offline |
| `recovery` | Recovery check |
| `gyms` | Gyms and equipment |
| `home` | Home's Current and Progress views: today's workout, the active card, a missed session, an empty workout, offline |
| `progress` | The Progress view, a record's trend, an edited log, All exercises and FUN, offline |
| `workout` | Planned and quick workouts, offline, in Danish; the job also checks the system log for workout content |
| `core` | Smoke journey; the job also verifies install-replace |

To extend a journey, edit its flow. To add a flow, put it in the section it belongs to. To add a section, create `flows/<name>/` (lowercase letters, digits and `-`) with a flow and add a row above: the job matrix comes from the folders (`android/ci/maestro-sections.mjs`), and branch protection only lists `android-device`, so no workflow or settings change is needed. `android/maestro/config.yaml` makes `maestro test android\maestro` select every section; CI does not read it, so keep other settings out of it. Commands are in `android/AGENTS.md`.

## Release performance gate

Performance is measured only here, before the first closed test and every release promoted to production: timing bounds and profile coverage, the benchmark journeys, and the targets on the S25 Ultra. The parts, order and blocking rules are in `play-readiness` [design D15](../../openspec/changes/play-readiness/design.md). Commands are in `android/AGENTS.md`.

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
- `workflow-lint`
- `android-quick`
- `android-assemble`
- `android-device`
- `infra-static`
- `infra-plan`
- `backend-test`
- `backend-contract`

In `.github/workflows/android.yml`, `android-quick` runs `quickCheck` (which includes `verifyNoFakeSignIn`), `android-assemble` builds debug and release, and `android-device` is the one required check over three parallel jobs: `android-device-instrumented` (the instrumented tests on an emulator with gesture and 3-button navigation), `android-device-build` (the `e2e` and debug APKs) and `android-device-flows` (all Maestro flows on the `e2e` build with 3-button navigation, one job and emulator for each [section](#maestro-sections)). Locally `node android/ci/maestro-local.mjs` splits all flows across up to four emulators. The security checks are described in `security.md`. Add a check here in the same PR that adds it to branch protection.

## When Android CI runs

On pull requests and pushes to `main`, the `changes` job checks the full Git diff. It skips the Android jobs only when every changed path is allowlisted in `.github/scripts/android-scope.sh`: root Markdown, documentation, agent instructions and configuration, OpenSpec artifacts, `backend/` (except `backend/openapi/`, which the app's API client is generated from, and `backend/contracts/`, which its sync tests read), `infra/`, or explicitly listed CI-only files. The classifier's own fixtures always run. Any Android file, Android workflow, or unknown path runs the full Android suite, even in a mixed PR. Both sides of a rename must qualify.

Changes to OpenSpec or `android.yml` also run `openspec validate --all --strict` using the checksum-pinned CLI in `android.yml`. If the diff is unavailable, both Android and OpenSpec checks run. A failure in `changes` fails the required `android-quick` check. The workflow itself always starts so required checks can report their status. Security checks keep their existing triggers. The nightly Android workflow runs only the sync property tests, and `android-performance` is started by hand.

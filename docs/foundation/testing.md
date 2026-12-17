# Denz - Automated Test Harness

Goal: fast, deterministic, machine-readable feedback so every feature behavior is covered by automated tests and nothing reaches `main` untested.
Principle: most checks run on the JVM in seconds with no emulator. Emulator and cloud checks are kept small.

## Layers

| Layer | Tool | Runs on | CI gate |
|---|---|---|---|
| Format / static | Spotless + ktlint, Detekt (+ compose-rules), Android Lint (warningsAsErrors + baseline) | JVM | Required on every PR |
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
| IaC tests / plan | `terraform test` with `mock_provider`; `terraform plan` via GitHub OIDC posted to PR | Runner + Azure | Required; `apply` only from `main` with environment approval |
| Security scan | Trivy (vulnerabilities, secrets, IaC misconfig), GitHub dependency review, CodeQL; detail in `security.md` | Runner | Required (`security-scan`, `dependency-review`, `codeql`) |
| Cloud smoke | Ephemeral/dev Table Storage via managed identity; real Entra test user | Azure | Nightly |

## Offline-first and sync scenarios (required test matrix)

- Create/edit/delete offline then sync on reconnect.
- Signed-out use is fully functional; sign-in later uploads local data.
- Edit-edit conflict resolved per the policy chosen in the sync change (ETag / `If-Match` on Table Storage).
- Delete tombstones, partial batch failure, idempotent retry (client-generated IDs).
- Injected `Clock` and `NetworkMonitor` fakes; property-based tests for merge logic.

## Agent workflow

1. Ensure every specified feature behavior and scenario has automated test coverage. Tests may be written before or after implementation; proving their order is not required.
2. Run the local fast loop (commands in `AGENTS.md`) and fix any failures.
3. Open a PR. CI runs all required checks, and branch protection blocks merge until they are green.
4. The human reviews the PR summary, screenshot diffs and Maestro recordings, not the code.

Test-first development is optional, not a merge or completion gate. Missing evidence of test/implementation chronology is not a defect and is not a reason to redo working code. The hard testing requirement is that automated tests cover every feature behavior and pass.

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

# Denz - Security Review Methodology

Security is reviewed at three points: planned in the design, checked during apply, and scanned in CI.
Binding rules live in `openspec/config.yaml`; this file holds the detail.

## 1. Threat review (design.md, "Security" section)

Every design answers each item, or writes "not applicable" with the reason:

| Item | Question |
|---|---|
| Assets | What data or capability is at stake (workouts, body metrics, identity, tokens, backups)? |
| Trust boundaries | Where does data cross between app, OS, other apps, network, backend, storage, CI? |
| Untrusted inputs | What does an attacker or a corrupt source control (user text, imported/restored files, intents, deep links, API bodies, headers, clock, locale)? How is each validated (length, range, type, schema)? |
| Data at rest | Where is it stored, is it backed up, who can read it (Room, DataStore, backups, logs, Table Storage)? |
| Data in transit | Which calls leave the device, over TLS only, with what content? Nothing sensitive in logs, URLs or notifications. |
| Authn / authz | Who may call each endpoint or component? Server-side checks on every request, per-user data isolation, exported Android components and permissions. |
| Abuse and failure | What happens with replayed, oversized, malformed, concurrent or out-of-order input? Does failure leak detail? |
| Secrets | None by default. Any secret or key is an approved exception recorded in the design. |
| Supply chain | New dependencies and actions: necessity, maintainer, pinned version, known advisories. |

Each risk found gets a mitigation and a spec scenario or test. A mitigation without a test is not done.

## 2. Security review (apply)

Every change ends with a security review slice before its last verification task, run by a reviewer separate from the implementer. It checks:

- Each threat in the design has its mitigation implemented and a test asserting it (name the test).
- Untrusted inputs are validated at the boundary; the negative cases are tested (malformed, oversized, unauthorised).
- No secrets, tokens or personal data in code, logs, crash output, notifications, test fixtures or the PR.
- Manifest/exported components, permissions, backup rules, network config and RBAC/Terraform roles are no wider than needed.
- New dependencies and workflow actions are justified, pinned and free of known HIGH/CRITICAL advisories.
- The local scans pass (`testing.md`, "Local verification"), with no suppression added without a stated reason. CodeQL and dependency review run only on GitHub, as part of the merge gate; no task waits for them.

The result goes in the apply report and PR body as findings with severity, status (fixed, accepted with reason, open) and evidence. An open HIGH or CRITICAL finding blocks the PR. Accepted risks are listed under **Outstanding verification**.

## 3. CI scanning (`.github/workflows/security.yml`)

All free, no secrets, `contents: read` by default.

| Check | Tool | Scope | Gate |
|---|---|---|---|
| `security-scan` | Trivy (`trivy.yaml`): vulnerabilities in manifests and lockfiles, committed secrets, IaC misconfiguration; HIGH and CRITICAL, unfixed ignored | Whole repo; also weekly | Required |
| `dependency-review` | GitHub dependency review | Dependencies a PR adds or changes | Required |
| `codeql` | CodeQL | `actions` and `csharp` (locked .NET 10 build); `java-kotlin` pending support for the pinned Kotlin version | Required |
| `workflow-lint` | actionlint with ShellCheck, and zizmor (default persona, online audits with the automatic read-only token), all pinned by checksum | `.github/workflows`; also weekly | Required |
| Secret scanning + push protection | GitHub (repository setting) | Pushes | Blocks the push |

Rules:
- Suppressions go in `.trivyignore` with an id, expiry and reason, and are called out in the PR. Never grow one to go green.
- `workflow-lint` ignores (`.github/actionlint.yaml` or inline `# zizmor: ignore[...]`) need a written reason next to them.
- Lockfiles are what Trivy reads: the Android change enables Gradle dependency locking and the backend change keeps NuGet lock files, so the scan sees real versions.
- The CodeQL CLI 2.27.7 bundle shipped with action v4.39.7 [rejects Kotlin 2.4.30 or later](https://github.com/github/codeql/blob/codeql-cli/v2.27.7/java/ql/integration-tests/kotlin/all-platforms/diagnostics/kotlin-version-too-new/diagnostics.expected). The Android build pins Kotlin 2.5.0. Enable `java-kotlin` with a Gradle build when CodeQL supports it. Until then, the required compensating checks are Detekt and Lint (`android-quick`), Trivy (`security-scan`) and `dependency-review`.
- Any paid scanner (e.g. GitHub Advanced Security on private repos, Snyk) needs a cost estimate and owner approval first.

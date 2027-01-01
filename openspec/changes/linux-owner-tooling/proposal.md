# Proposal

## Why

Development now happens on a Windows PC and an Ubuntu server, but dev infrastructure can be planned, applied and checked only from Windows. An agent working on the server cannot plan an infrastructure change, prove that dev matches `main` or run the tests of the owner tooling, so that work waits for the other machine.

## What Changes

- The command that plans and applies dev infrastructure runs on Linux as well as Windows, with the same checks, approvals, output and exit codes.
- All owner checks run on both systems: bootstrap drift, protected verification, grants, deployment package, state storage and the other read-only checks.
- On Linux, private plan and state files are protected by a folder that only the owner can open. At most one run of the apply command is active per user on a machine.
- The protection against a plan file that changes at the last moment is weaker on Linux than on Windows. This is accepted and stated: another program running under the owner's own account could still change the file after the final comparison, and that account can already change Azure directly.
- The tests of the owner tooling run completely on both systems and can no longer reach the real Azure or GitHub sign-in of the machine they run on.
- The runbook, agent instructions and foundation documents describe both systems.

**Goals**: the owner or an agent can do on either machine what until now needed Windows; no protection on Windows changes; no weaker protection on Linux stays unmentioned.

**Non-goals**:

- Production infrastructure: it still changes only through a pipeline.
- Approval rules: who may say yes, and to what, is unchanged.
- macOS and other systems: they are still refused.
- Running the owner tests in GitHub CI: a named follow-up.
- The Kotlin language server path in `opencode.json`: a separate tooling change.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `cloud-infrastructure`: the local dev command runs on any Windows or Linux machine instead of any Windows PC; what protects the shown plan on one machine is specified for both systems; the read-only owner checks are specified for both systems.

## Impact

- **Code**: the local apply command and the owner tooling with its tests, all under `infra/`.
- **Documents**: `infra/owner/README.md`, `infra/README.md`, `infra/verification.md`, `infra/AGENTS.md`, root `AGENTS.md`, `docs/dev/setup.md`, `docs/foundation/testing.md`, `docs/foundation/tech-stack.md`.
- **Offline behaviour, sync and app performance**: no impact. No app or backend code changes.
- **Security**: affected. The tooling handles state, plans and the owner's sign-in. Protection of private files on Linux is new, and the accepted difference from Windows is recorded in the design.
- **Azure resources, access rights, dependencies and cost**: none added or changed.
- **Other changes**: `play-readiness` also changes `cloud-infrastructure`, but other requirements. The two do not conflict in either order.

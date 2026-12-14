# Denz - Agent Instructions

Android app for gym sessions, goals and performance. All code is written by LLM agents.

## Non-negotiables
- Every change goes through OpenSpec + OpenSpec Plus (`/openspec-propose`, then `/openspec-apply-change`). Do not edit code outside an approved change.
- Binding constraints live in `openspec/config.yaml`. Read `docs/foundation/*.md` only when relevant: `tech-stack.md` (architecture/infra), `branding.md` (UI/theme), `testing.md` (tests/CI).
- Offline first, UI never blocks, secretless auth, Terraform-only Azure, no telemetry, tests first.
- Work on a branch and merge to `main` only through a PR with green required checks (branch protection is on). Use the `gh` CLI for GitHub.
- Every PR is created or updated with the `create-pr` skill. On Windows, use `$env:TEMP\pr-body.md` instead of `/tmp/pr-body.md`.
- `gh` must be signed in as `aronrohden` (`gh auth switch --user aronrohden`).

## Environment (Windows, PowerShell 5.1)
- JDK 21 (Microsoft OpenJDK), Node, gh, az (signed in to tenant rohdenfamily), terraform installed.
- Android SDK / adb, .NET 10 SDK, Maestro: not yet installed. The change that first needs them adds them here.

## Commands
Each change that adds a toolchain adds its commands here (fast local loop first).
- OpenSpec: `openspec list`, `openspec validate --all`, `openspec status --change <name>`

## Token efficiency
- Prefer LSP diagnostics and CLI checks over reading large files. Use the Task tool for broad searches.
- MCP servers that are off by default (terraform, maestro, mobile) are enabled only when a task needs them.

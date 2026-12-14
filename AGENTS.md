# Denz - Agent Instructions

Android app for gym sessions, goals and performance. All code is written by LLM agents.

## Non-negotiables
- Every change to the app, backend or infrastructure goes through OpenSpec + OpenSpec Plus (`/opsx-propose`, then `/opsx-apply`). OpenSpec documents how the app works. CI fixes, developer tooling and AI-agent setup (opencode config, skills, commands, editor/MCP setup) and local machine settings do not go through OpenSpec; they are still committed through a PR.
- Binding constraints live in `openspec/config.yaml`. Read `docs/foundation/*.md` only when relevant: `tech-stack.md` (architecture/infra), `branding.md` (UI/theme), `testing.md` (tests/CI).
- Offline first, UI never blocks, secretless auth, Terraform-only Azure, no Application Insights or Log Analytics, any resource with a running cost needs a cost estimate and your approval, tests first.
- Work on a branch and merge to `main` only through a PR with green required checks (branch protection is on). Use the `gh` CLI for GitHub.
- Every PR is created or updated with the `create-pr` skill. On Windows, use `$env:TEMP\pr-body.md` instead of `/tmp/pr-body.md`.
- `gh` must be signed in as `aronrohden` (`gh auth switch --user aronrohden`).

## Environment (Windows, PowerShell 5.1)
- JDK 21 (Microsoft OpenJDK), Node, gh, az (signed in to tenant rohdenfamily), terraform, Docker, .NET 10 SDK installed.
- Android SDK at `%LOCALAPPDATA%\Android\Sdk` (`ANDROID_HOME` set): platform-tools, build-tools 37.0.0, `platforms;android-37.0`, emulator, image `android-37.0;google_apis;x86_64`. AVD `denz_phone_api37` (Pixel 9 Pro XL profile, WHPX).
- Android CLI (`android`, in `cmdline-tools\latest\bin`) replaces `sdkmanager`/`avdmanager`. Usage metrics are off via `--no-metrics` in `%USERPROFILE%\.androidrc`; keep it there.
- Not yet installed: Maestro, Python (needed only for `android-profiler` trace analysis). The task that first needs them adds them here.

## Commands
Each change that adds a toolchain adds its commands here (fast local loop first).
- OpenSpec: `openspec list`, `openspec validate --all`, `openspec status --change <name>`
- OpenSpec in opencode (`.opencode/commands/`): `/opsx-propose`, `/opsx-explore`, `/opsx-apply`, `/opsx-update`, `/opsx-sync`, `/opsx-archive`. Each loads the matching `openspec-*` skill and passes on what you type after it.
- Android CLI: `android sdk list`, `android sdk install <pkg>`, `android emulator start denz_phone_api37`, `android emulator stop`, `android screen capture`, `android preview` (Compose previews without a device), `android docs <query>`, `android skills list --agent=opencode --project=.`.
- Scripts that boot an emulator must end with `adb kill-server`; a lingering adb daemon keeps the shell open and looks like a hang.
- Android skills in `.agents/skills/` come from `android skills add <id> --agent=opencode --project=.`; refresh with `android skills update`. Only stack-relevant skills are installed (no Wear/TV/XR/Auto/ML/billing).

## Token efficiency
- Prefer LSP diagnostics and CLI checks over reading large files. Use the Task tool for broad searches.
- MCP servers that are off by default (terraform, maestro, mobile) are enabled only when a task needs them.

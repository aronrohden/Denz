# Apply progress (handoff)

Temporary note to resume `/opsx-apply sign-in`. Delete it before PR 1 is opened.

Last updated: 2026-12-23/24, branch `sign-in` (pushed). 47 of 61 tasks done. Nothing live has been touched.

## State
- Tasks 1-9 done (tests, reviews, benchmarks). Slices 3-8 and the review fixes are on `sign-in`.
- PR 1 is https://github.com/aronrohden/Denz/pull/57, branch `sign-in-foundation`, worktree `C:\Repos\Denz-pr1`.

## Next
1. Task 10.1: green checks, merge PR 1, protected verification, owner approves `deploy-dev`.
2. Tasks 10.2-12.4 with the owner's approvals. Keep this file out of PR 2-4 and delete it before PR 4 merges.
3. Before `init` of `infra/identity`: no `override.tf` / `*_override.tf` files there (security finding 8).

## Follow-ups (for PR 4 or later)
- `AccountRepository` start uses `link()`: a failed read could let another account get the kept data without a prompt. Fix before `sync` (use `linkOrThrow()` in `FirstSignIn.apply`, `profileShown`, `removeUnlinked`).
- Identity-mode permission checks in `plan-check.ps1`; override files in the runbook; `opentelemetry-api` advisory.
- `SystemBarIconContrastTest` and `HomeFocusOrderTest` each failed once; not reproduced.
- PR 1 leaves out the test hang guard (`041f93d`) and the `AGENTS.md` script-test line; they arrive with PR 4.
## For the PR descriptions
- Extra pins and suppressions: `Microsoft.Bcl.Cryptography` 10.0.16 (advisory GHSA-jhxf-6qff-p2jg); `-dontwarn` for optional Tink classes; `tools:ignore="MissingClass"`; `@Suppress("CompositionLocalAllowlist")` on `LocalAppMessage`.
- Every install signed with a per-machine key must be uninstalled once (loses its local data).
- MSAL pulls in Play services and `googleid` (Android SDK License).
- Spoken label "Sign out now" on the dialog's confirm button (accessibility check).

## To verify later (from implementer reports)
- `apiBaseUrl` in `android/app/auth/dev.properties` is assumed; check the real hostname (task 12.1).
- `AllowWebApiToBeAuthorizedByACL` is on so a scopeless token gets 403; reviewers should check it.
- The `android-device` job gained about 2.5 minutes of flows; watch its 45-minute limit.
- The design D11 `unconfigured` startup warning has no automated test.
- The tenant import fallback is refused by the tooling; fix only if tenant creation fails (design D3).


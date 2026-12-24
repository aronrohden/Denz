# Apply progress (handoff)

Temporary note to resume `/opsx-apply sign-in`. Keep it out of PR 3 and delete it before PR 4 merges.

Last updated: 2026-12-24, branch `sign-in` (pushed). Tasks 1-9, 10.1-10.5 and 12.1 are done.

## State
- PR 1 (#57) and PR 2 (#59) are merged, with the corrections and records in #58, #60 and #61.
- Tenant `ciamdenzdeveu`, id f541e620-a16f-45ac-a1eb-a391a6bcd962. The identity plan is applied.
- User flow "Denz sign-up and sign-in" (30d26452-296f-485e-94bb-3ad06b2ca6dc) created by the agent at the owner's request; `check-user-flow.ps1` with the issuer check passed. The tenant-wide email passcode policy could not be read (403); 12.2 confirms it.
- The real values are in `dev.properties` (12.1).
- The owner removes their Global Administrator role on their own (asked not to be reminded).

## Next
1. PR 3 (11.1-11.2) on branch `sign-in-api-settings`.
2. Then 12.2-12.4 with PR 4.
3. Owner (2026-12-24): all steps and needed fixes approved; ask only for anything with a cost. Only the owner approves deployments in GitHub.
4. Before `init` of `infra/identity`: no `override.tf` / `*_override.tf` files there (security finding 8).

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
- `AllowWebApiToBeAuthorizedByACL` is on so a scopeless token gets 403; reviewers should check it.
- The `android-device` job gained about 2.5 minutes of flows; watch its 45-minute limit.
- The design D11 `unconfigured` startup warning has no automated test.
- The tenant import fallback is refused by the tooling; fix only if tenant creation fails (design D3).


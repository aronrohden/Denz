# Apply progress (handoff)

Temporary note to resume `/opsx-apply sign-in`. Delete it before PR 1 is opened.

Last updated: 2026-12-23/24, branch `sign-in` (pushed). 47 of 61 tasks done. Nothing live has been touched.

## Done
- Slices 1-8, task 6.5 and task 9.4: all code and docs that need no Azure values.
- Plan amendments recorded in the artifacts and approved by the owner in conversation.
- Quick static checks passed (Spotless, Detekt, Lint, dotnet format, terraform fmt, openspec validate) before the hang fix below.

## Since then (2026-12-24)
- Unit test hang guarded (commit `041f93d`); goldens from record run 51539019149 reviewed and committed.

## Next, in order
3. Start at the same time, changing no code while they run: full local suites (task 9.1) and two `openspec-final-reviewer` sessions (spec compliance + code quality; security, task 9.3). The security review must also clear the identity procedure (design D5) and the owner tooling edits (design D3).
4. One fix round, rerun only affected suites.
5. Task 9.2: benchmarks once (`DenzApplication`, `MainActivity` and `DenzScaffold` changed).
6. PR 1 (design D16), then tasks 10-12 with the owner's approvals.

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

## Unit test hang
- Not reproduced, root cause unproven. Guess: the Robolectric Android jar download inside the test process has no timeout.
- Guards added: 60 s network timeouts, a 15-minute Gradle test task limit, per-test logging in CI, bounded retry loops.
- Open: `HomeFocusOrderTest` failed once with `UncaughtExceptionsBeforeTest` (a `LocalUserEdits` query still running after its database closed). Look at it in the review fix round.

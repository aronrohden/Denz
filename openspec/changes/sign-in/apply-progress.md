# Apply progress (handoff)

Temporary note to resume `/opsx-apply sign-in`. Delete it before PR 1 is opened.

Last updated: 2026-12-23/24, branch `sign-in` (pushed). 47 of 61 tasks done. Nothing live has been touched.

## Done
- Slices 1-8, task 6.5 and task 9.4: all code and docs that need no Azure values.
- Plan amendments recorded in the artifacts and approved by the owner in conversation.
- Quick static checks passed (Spotless, Detekt, Lint, dotnet format, terraform fmt, openspec validate) before the hang fix below.

## In progress
- The `android-screenshots-record` run 51419822877 was cancelled at its 30-minute limit: `testDebugUnitTest` never finished (normal job time is 3-5 minutes).
- An implementer was finding the hang; see "Hang investigation" below. Any fix may be uncommitted in the working tree.

## Next, in order
1. Fix the unit test hang; rerun the unit tests and static checks; commit and push.
2. `gh workflow run android-screenshots-record --ref sign-in`; download `roborazzi-goldens`, review, commit.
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

## Hang investigation
Cause not found; no files changed by the investigation.

- Unfiltered `testDebugUnitTest` passes on Windows: 956 tests, 0 failures, 3m 13s (slowest: `AccountRepositorySignOutTest` 62 s, `LocalDataWiperTest` 28 s).
- The CI log shows only that `testDebugUnitTest` started and never ended.
- Suspects, unconfirmed:
  1. Screenshot capture (CI runs `recordRoborazziDebug`; the local run captured nothing), for example a never-settling animation in `AccountScreenshotTest`.
  2. Non-suspending `while` retry loops that `runTest`'s timeout cannot stop: `AccountRepositoryFirstSignInTest.kt:285`, `AccountRepositorySessionTest.kt:194`, `AccountRepositorySignInTest.kt:334` and `:339`, `AccountRepositorySignOutTest.kt:481`.
  3. Something Linux-specific.
- Next: run `.\gradlew.bat verifyRoborazziDebug` in the background with a log and a time limit (golden mismatches expected). If it stalls, add temporary test logging (`jcmd` was denied here). Otherwise reproduce on Linux, or push temporary per-test logging and a test timeout and rerun the workflow.
- Whatever the cause, bound those loops and consider a timeout on the Gradle test task.

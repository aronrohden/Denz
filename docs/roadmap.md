# Denz - Roadmap

The order to apply the OpenSpec changes, decisions waiting on the owner, approvals already given and the future backlog.
Detailed behaviour lives in each change under `openspec/changes/<name>/`. Update this file when a change is archived,
a decision is made or the backlog changes.

## Step 0 (before the first `/opsx-apply`)

Done as a tooling PR (not an OpenSpec change): security methodology in `docs/foundation/security.md`, matching rules in
`openspec/config.yaml` (threat review in design, negative scenarios in specs, a security review task and apply step), and
free CI scanning in `.github/workflows/security.yml` (Trivy, dependency review, CodeQL for `actions`). Dependabot update PRs were
later turned off; dependency updates are done by hand.
Each of the 21 planned `tasks.md` files has a "Security review" task just before its final verification task. The
`app-shell` task added lockfiles for Kotlin; CodeQL `java-kotlin` is not enabled because CodeQL does not support Kotlin 2.5 yet. `azure-foundation` adds C# and Terraform. Not yet done: audit each design's Security section against the threat-review checklist when that change
is applied. `security-scan`, `dependency-review` and `codeql (actions)` are required checks on `main`.

## Apply order

Each change is applied as its own change and PR, and depends only on changes above it.

| # | Change | Depends on | Owner input before or during apply |
|---|---|---|---|
| 1 | `app-shell` (done, archived 2026-12-17) | - | Owner checkpoint passed on the S25 Ultra. Tab S9 is still to do |
| 2 | `local-user-settings` (done, archived 2026-12-21) | 1 | - |
| 3 | `azure-foundation` (done, archived 2026-12-23) | 1 | Approve the OpenAPI extension; owner runs the bootstrap apply |
| 4 | `sign-in` (done, archived 2026-12-24) | 2, 3 | Approve the shared debug keystore; confirm tenant name `ciamdenzdeveu` |
| 5 | `sync` (done, archived 2026-12-25) | 2, 3, 4 | Approve the OpenAPI Generator Gradle plugin; owner checkpoint (phone + tablet) |
| 6 | `fast-dev-infra-apply` (done, archived 2026-12-25) | 5 | Live `-PlanOnly` on a second PC and the drift check from `main` are still to do (task 5.3) |
| 7 | `account-deletion` (done, archived 2026-12-25) | 3, 4, 5, 6 | Privacy contact email (blocking); identity-removal approach |
| 8 | `exercise-master-data` (done, archived 2026-12-26) | 2, 5 | Confirm fixed ids for default content; review starter content |
| 9 | `portable-format` (done, archived 2026-12-27) | 8 | - |
| 10 | `gyms` (done, archived 2026-12-27) | 8, 9 | Owner review of the assumed defaults and derived child ids is still to do |
| 11 | `program-editor` (done, archived 2026-12-28) | 8, 9, 10 | Owner checkpoint (build a real program) is still to do, before `recovery-validation`; demo program (non-blocking) |
| 12 | `recovery-validation` (done, archived 2026-12-29) | 8, 11 | - |
| 13 | `scheduling-calendar` (done, archived 2026-12-30) | 11, 12 | Real-device check, the da-DK and en-US screenshots and the missed-day recording (task 8.4) are still to do |
| 13a | `defer-performance-to-release` (done, archived 2026-12-30) | - | - |
| 14 | `workout-logging` (done, archived 2027-01-01) | 10, 12, 13 | Owner checkpoint (real gym session, local release build) |
| 15 | `timers-notifications` (done, archived 2027-01-01) | 14 | Owner check passed on the S25 Ultra |
| 16 | `records-summary` (done, archived 2027-01-01) | 14 | Owner review of the comparison catalogue and assumed record rules (listed in PR #110); real-device check of haptics, celebrations and TalkBack is still to do |
| 17 | `home-current` (done, archived 2027-01-02) | 13, 14, 15, 16 | Owner checkpoint (daily use for a week, S25 Ultra and Tab S9) and real-device checks 6.9 (smooth rest countdown) and 6.10 (record haptics, celebrations, TalkBack) are still to do; feedback goes in PR #113 |
| 18 | `progress-views` | 16, 17 | - |
| 19 | `goals-achievements` | 16, 18 | Update its plan first: it predates the records engine |
| 20 | `body-metrics` | 15, 16, 17, 18, 19 | - |
| 21 | `full-backup` | 4, 9, 20 | - |
| 22 | `play-readiness` | 7, 14, all above | Approve prod cost; final privacy text and developer name. Update its design first: prod changes only through a pipeline. **Before any Play upload:** pass the live account deletion test (see `infra/verification.md`). **Release performance gate** (its design D15) also covers the open speed checks: the `app-shell` reference-device benchmark, the large program in `program-editor`, the editor's frame targets with recovery checks, and the calendar measurement (`scheduling-calendar` task 8.3), all on the S25 Ultra |

## Decisions waiting on the owner

Blocking (needed before the named change is applied):

| Decision | Change |
|---|---|
| Prod Azure cost (estimate under $1/month) | play-readiness |
| Final privacy policy text and developer name | play-readiness |
| Release gate list (design D15): some targets marked as measured have only looser JVM tests (local write during sync, import preview and save, plan editor opening, other device bounds) and account deletion's 100 ms is missing. Measure them on the device, or accept the JVM tests | play-readiness |

Non-blocking (assumed defaults in place; listed in each design's Open Questions):

- Danish region: does "10.000" mean 10 (assumed) or is it rejected as ambiguous? (app-shell)
- Pinned workout card actions require unlock (assumed) (timers-notifications)
- Notification permission asked at the first workout start (assumed) (timers-notifications)
- "Programs affect each other" defaults to off (assumed) (recovery-validation)
- Rest countdown shown on the Home active workout card (assumed) (home-current)
- Mini workout bar stays visible when the bottom bar hides on scroll (assumed) (workout-logging)
- Achievements and machine notes made after a backup survive a restore (assumed) (full-backup)
- After prod exists, each device signs out (keeping data) and signs in to prod once (play-readiness)
- Optional: free Azure budget alert; bot account for agent-proof deployment approvals (azure-foundation)
- Content to come: default exercise library (agent drafts, owner reviews); demo program (owner). The comparison catalogue is drafted (`records-summary`) and awaits owner review

## Approvals already given

- Azure dev cost, estimated under $1/month (Functions Flex Consumption, StorageV2, Terraform state storage, managed identity, Entra External ID free tier)
- Google Play Console developer account, one-time $25
- Play upload key, stored on the owner's machine (Play requires one; no secretless option), 2026-12-31 (play-readiness)
- Libraries: Retrofit + OkHttp, kotlinx.serialization, Vico, Microsoft.Identity.Web
- KSP as part of the approved Room/Hilt toolchain (local-user-settings, 2026-12-18)
- Sync: server merges per field (last write wins) with ETag concurrency; delete wins
- Plan versioning: targets are snapshot into the log when a workout starts
- applicationId `dk.rohden.denz`
- Dev infrastructure is applied from the owner's PC; production changes only through a pipeline (fast-dev-infra-apply, 2026-12-25)

## Testing checkpoints

Automated tests run on every PR. The owner tests hands-on after app-shell, sync, program-editor, workout-logging and
home-current. The Play internal testing track and broader user testing start with play-readiness.

## Future backlog (out of scope for the 22 changes)

AI or automatic program generation, onboarding wizard, drop sets and supersets, RPE/RIR effort ratings, exercise
instructions and media, home screen widget, Galaxy Watch / Wear OS, Health Connect (body metrics and workouts),
marketplace, share codes, QR, social sharing and share-as-image, backend import endpoints, gyms publishing their setup,
mixed-unit gyms, password-encrypted backups, social identity providers.

## Parked (owner decides later)

- Remaining Home Current space: week strip, program progress, sync card
- Mixed-unit gyms (lb plates at a kg gym)

## Rejected

- Lock mode during workouts (focus mode plus mini workout bar instead)
- Separate left/right logging (the weaker side is recorded)

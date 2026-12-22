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
| 1 | `app-shell` (done, archived 2026-12-17) | - | Owner checkpoint passed on the S25 Ultra. Tab S9 and the S26 Ultra reference-device benchmark are still to do |
| 2 | `local-user-settings` | 1 | - |
| 3 | `azure-foundation` | 1 | Approve the OpenAPI extension; owner runs the bootstrap apply |
| 4 | `sign-in` | 2, 3 | Approve the shared debug keystore; confirm tenant name `ciamdenzdeveu` |
| 5 | `sync` | 2, 3, 4 | Approve the OpenAPI Generator Gradle plugin; owner checkpoint (phone + tablet) |
| 6 | `account-deletion` | 3, 4, 5 | Privacy contact email (blocking); identity-removal approach |
| 7 | `exercise-master-data` | 2, 5 | Confirm fixed ids for default content; review starter content |
| 8 | `portable-format` | 7 | - |
| 9 | `gyms` | 7, 8 | Confirm derived child ids (removal is a field) |
| 10 | `program-editor` | 7, 8, 9 | Owner checkpoint (build a real program); demo program (non-blocking) |
| 11 | `recovery-validation` | 7, 10 | - |
| 12 | `scheduling-calendar` | 10, 11 | Confirm Push / Skip / Pick up the slack split |
| 13 | `workout-logging` | 9, 11, 12 | Approve the upload key; owner checkpoint (real gym session); Play internal track starts |
| 14 | `timers-notifications` | 13 | Samsung Now Bar check on S26 Ultra |
| 15 | `records-summary` | 13 | - |
| 16 | `home-current` | 12, 13, 14, 15 | Owner checkpoint (daily use for a week) |
| 17 | `progress-views` | 15, 16 | - |
| 18 | `goals-achievements` | 15, 17 | - |
| 19 | `body-metrics` | 14, 15, 16, 17, 18 | - |
| 20 | `full-backup` | 4, 8, 19 | - |
| 21 | `play-readiness` | 6, 13, all above | Approve prod cost; final privacy text and developer name |

## Decisions waiting on the owner

Blocking (needed before the named change is applied):

| Decision | Change |
|---|---|
| Privacy contact email | account-deletion |
| Play upload key, stored on the owner's machine (Play requires one; no secretless option) | workout-logging, play-readiness |
| OpenAPI extension `Microsoft.Azure.Functions.Worker.Extensions.OpenApi` | azure-foundation |
| OpenAPI Generator Gradle plugin (build-time only) | sync |
| Commit the shared debug keystore (Android SDK public standard credentials) | sign-in |
| Prod Azure cost (estimate under $1/month) | play-readiness |
| Fixed ids for default content and derived rows (gym equipment, plates, machine notes) | exercise-master-data, gyms |
| Missed-session actions: Push only for yesterday's miss, Skip drops all pending misses, Pick up the slack re-anchors from today | scheduling-calendar |
| Sign-in identity removal: owner console tool within 30 days, or approve a secret plus the paid M2M add-on | account-deletion |
| Final privacy policy text and developer name | play-readiness |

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
- Content to come: default exercise library and comparison catalogue (agent drafts, owner reviews); demo program (owner)

## Approvals already given

- Azure dev cost, estimated under $1/month (Functions Flex Consumption, StorageV2, Terraform state storage, managed identity, Entra External ID free tier)
- Google Play Console developer account, one-time $25
- Libraries: Retrofit + OkHttp, kotlinx.serialization, Vico, Microsoft.Identity.Web
- KSP as part of the approved Room/Hilt toolchain (local-user-settings, 2026-12-18)
- Sync: server merges per field (last write wins) with ETag concurrency; delete wins
- Plan versioning: targets are snapshot into the log when a workout starts
- applicationId `dk.rohden.denz`

## Testing checkpoints

Automated tests run on every PR. The owner tests hands-on after app-shell, sync, program-editor, workout-logging and
home-current. A Play internal testing track starts with workout-logging; broader user testing starts with play-readiness.

## Future backlog (out of scope for the 21 changes)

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

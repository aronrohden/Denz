# Design

## Context

This change is the last in the plan. It builds on unarchived changes and reuses their decisions without redefining them:
- `app-shell`: the `:app` and `:benchmark` modules (D1), release build with R8 full mode, resource shrinking, baseline and startup profiles, interim signing with the debug keystore (D1), Konsist rules (D18), `quickCheck` (D19), the CI jobs `android-quick`, `android-assemble`, `android-device` and the Linux Roborazzi record workflow (D17, D20), macrobenchmarks and their targets (D23, Performance).
- `local-user-settings`: the `device_preferences` DataStore (D5), Settings sections with General first and About last, the About version row `versionName (versionCode)` (D10), Hilt modules (D9).
- `azure-foundation`: one environment root with per-environment `env/<env>.tfvars` and `env/<env>.backend.hcl` (D1, D3), the grant inventory (D4), the posture tests (D10), policy checks (D11), the workflow conventions and `deploy-dev` (D12), the smoke script (D13). Its plan to put `tfstate-prod` in `stdenzsharedswc` and the prod identities in the bootstrap root is superseded (D5).
- `fast-dev-infra-apply`: production changes only through a pipeline, and its state never goes into `stdenzsharedswc`, where the owner can write to all state (D7). `infra/apply-dev.ps1` has no production target, and the `dev` and `bootstrap` policies refuse production resources, so nothing for prod can be defined in `infra/bootstrap`.
- `sign-in`: the external tenant via `azapi` `ciamDirectories` (D3), the user-flow owner step and its check script (D4), the `infra/identity` root with `var.android_signature_hashes` (D5), `android/app/auth/dev.properties` generating the MSAL config and `BuildConfig` fields (D6), the committed shared debug keystore (D6), the release-class check that no `auth.fake` code ships (D15), and the open item "release signing hash is added by the change that introduces release signing".
- `account-deletion`: the privacy and account deletion pages served by the Function app with `privacy_contact_email` (D8), the draft privacy policy marked "Draft. Final text provided by the owner.", the privacy link in Settings > About built from the API base URL (D12), the owner `Denz.AccountTool` and its table role in the bootstrap root (D3).
- `sync`: `SyncRegistry` in `data.sync` (D4), the ordered list of synced entity types every later change appends to, mirrored by `backend/contracts/sync-types.json`, with its non-synced allowlist.
- `workout-logging`: the owner's devices hold real workouts from then on, on local release builds signed with app-shell's interim debug key (D2 covers the switch to Play).
- `home-current`: `HomeRoute`/`HomeScreen` with the fixed toggle header and the pager whose `CurrentView` is a `LazyColumn` (D3), `HomeViewModel`/`HomeUiState` with `current: CurrentState` (D4), the workout region and the other-cards region `otherCards` (D7). It expects the health notice above the active workout card, placed by this change, and reserves nothing for it.
- `program-editor`: the `SessionEditor(sessionId)` route and session screen with block summary lines (D12).
- `body-metrics`: its Play Data safety notes (Health info: bodyweight, body fat, body measurements; optional; app functionality; not shared; encrypted in transit; deletable) and the open item asking this change to confirm the Health apps declaration (its D14 and Open Questions).

See proposal.md (Why) and `specs/release-readiness`, `specs/onboarding-tips`, `specs/cloud-infrastructure` for the required behaviour. Constraints:

- **Facts checked on Google Play Console Help (2026-12-15):**
  - Target API level: from 31 August 2026 new apps and updates must target API 36 or higher (answer 11926878). The project targets 37.
  - Personal developer accounts created after 13 November 2023 must run a closed test with at least 12 testers opted in continuously for 14 days before applying for production access. Closed testing is available after app setup is complete. Internal testing has no requirement (answer 14151465).
  - Every app on a closed, open or production track must complete the Health apps declaration, which lists "Activity and Fitness" for apps that record workouts and measure body composition and weight (answer 14738291).
  - Account deletion: an in-app path plus a web link are required (recorded in account-deletion's design).
- **Facts known but not re-verified, so treated as assumed:** Play App Signing is mandatory for new apps published as app bundles, and Google can reset a lost upload key on request. An app bundle carries the R8 mapping file and baseline profile in its metadata, and Play uses the mapping to deobfuscate vitals stack traces. Data collected by Android vitals is collected by Google Play, not by the app, and is not declared in Data safety. Store screenshots may be at most 2:1 in aspect ratio with sides between 320 and 3,840 px.
- **Moved here from `workout-logging`** (owner decision, 2026-12-31): the internal testing track, Play App Signing, the upload key, release signing and versioning (D1–D3). Nothing of it exists before this change: the release build is signed with the shared debug key, its version is fixed in `app/build.gradle.kts`, and `android-assemble` builds only APKs.
- **Owner approvals:** dev cost and the $25 Play account are approved (brief section 0). The upload key (key material) was approved on 2026-12-31. CI signing and the prod running cost are **not** approved yet. Both are recorded here as **PENDING**.

## Goals / Non-Goals

**Goals:**
- Every release property that can be checked by a machine is checked on every PR, inside the existing required jobs, without the upload key: optimisation, profiles, mapping, manifest flags, test code, forbidden SDKs, target API, version, store listing limits, Data safety coverage.
- Prod has the dev shape. `infra` and `infra/identity` are the same Terraform code with prod values. The prod foundation is a root of its own that a test holds to dev's shape (D5). Dev keeps serving debug and test builds.
- Prod infrastructure, access rights, state storage and app registrations change only through the pipeline. No prod apply runs from a PC.
- One new key: the owner-held upload key. Google holds the app signing key.
- First-use guidance (health notice, tips) costs nothing at startup and never blocks.

**Non-Goals:**
- No automated Play upload, no Play Developer API credential, no Gradle Play Publisher or fastlane.
- No new Gradle modules besides `buildSrc` (D1). No new runtime library.
- No crash, analytics or attribution SDK, and no in-app feedback form. Testers use Play's private feedback and the contact email.
- No prod nightly probe, no prod budget alert, no prod backups (Risks).
- No migration of dev data or dev accounts to prod.

## Decisions

### D1. Dependencies and build logic

| Item | Scope | Why | Status |
|---|---|---|---|
| JDK `keytool` | owner machine | create the upload key and inspect its certificate | Part of JDK 21 (installed) |
| `java.util.zip`, `javax.imageio`, `java.security` | `buildSrc` and tests | read the bundle, check image sizes, read certificates | Part of the JDK |
| Roborazzi | test | render store screenshots, icon and feature graphic from real composables | Already approved (testing.md) |
| kotlinx.serialization | app | none new; reused by existing code | Approved |
| `android/buildSrc` (Kotlin, JUnit) | build | the version formula, monotonic check, keystore guards and release bundle checks, each a pure, unit-tested function | New in this change |

- `buildSrc` is introduced here because the version, keystore and release bundle checks (zip inspection, manifest parsing, certificate comparison, classpath denylist) need unit tests that Gradle scripts cannot have. It holds only these functions and the tasks that call them. No convention plugins.
- No new library needs owner approval. Deliberately not added: bundletool (a bundle is a zip, and the needed entries are read directly), Gradle Play Publisher (needs a Play service-account key), any screenshot framework beyond Roborazzi.

### D2. Release signing: Play App Signing and an owner-held upload key

Replaces app-shell's interim debug-key signing of `release`. The internal testing track uses it first, the closed track after it.

- **Play App Signing**: the app is enrolled with a Google-generated app signing key when the owner sets up the internal track. Google signs every APK delivered from Play. The repository and the owner never hold the app signing key.
- **Upload key** (key material, **APPROVED by the owner on 2026-12-31**):
  - created once by the owner with `keytool`: PKCS12 keystore, RSA 4096, alias `denz-upload`, validity 30 years (assumed; Play requires validity beyond 2033). The same key signs internal and closed testing releases.
  - stored outside the repository on the owner's machine (assumed path `%USERPROFILE%\.denz\upload.p12`). The store and key passwords and a backup copy of the keystore file live in the owner's password manager.
  - its SHA-1 and the app signing key's SHA-1 (Play Console > App integrity) are added to `android_signature_hashes` in `infra/identity/env/dev.tfvars` through an owner-approved dev identity plan, so Play-installed builds can sign in to dev until prod exists, and later to `infra/identity/env/prod.tfvars` (D5). They stay in dev. Fingerprints are public, not secrets.
- **Gradle signing config**: `release` reads `DENZ_UPLOAD_STORE_FILE`, `DENZ_UPLOAD_STORE_PASSWORD`, `DENZ_UPLOAD_KEY_ALIAS`, `DENZ_UPLOAD_KEY_PASSWORD` from environment variables or the Gradle user home `gradle.properties` (outside the repository). When any is missing, `bundleRelease` produces an unsigned bundle.
- **Debug key guard and repository guard**: a `buildSrc` guard fails signing when the configured certificate's SHA-256 equals the committed shared debug keystore's, never printing passwords. A `quickCheck` scan fails on any `*.jks`, `*.p12`, `*.pfx`, `*.keystore` or `*.pem` other than `android/keystores/debug.keystore`, with matching `.gitignore` patterns. A build-log test covers the "Release build output" scenario.
- **Internal testing track** (owner steps): create the app `dk.rohden.denz` in Play Console (account approved, $25), set up the track with the owner as the only tester, build `bundleRelease` locally with the key, upload it and install it from Play on the S25 Ultra. Any Console declaration required for internal testing is completed with draft content and recorded in the PR (assumed).
- **Moving the owner's devices to Play**: Android refuses to update a debug-key install with a Play-signed one, so the local build must be uninstalled once, which deletes its local data. Before that, the owner saves a full backup (`full-backup`) and, when signed in, checks that Profile shows "synced". After installing from Play he signs in to dev, or restores the backup when he uses Denz signed out.
- **Why owner-local signing is the recommended option**: uploads are manual and rare (a few per month), so CI signing saves little and would put the key into a GitHub secret on a public repository. No secretless alternative exists: Play requires uploads signed by an upload key, and cloud KMS signing would add a paid resource, a credential path and tooling for no present need.
- **Optional CI signing** (separate owner decision, **PENDING**; built only if approved): `android-release.yml`, `workflow_dispatch` from `main` only, one job with `environment: release` (required reviewer `aronrohden`, deployment branch policy `main`). Environment secrets `DENZ_UPLOAD_KEYSTORE_B64`, `DENZ_UPLOAD_STORE_PASSWORD`, `DENZ_UPLOAD_KEY_PASSWORD`. The keystore is decoded to the runner's temp directory and deleted in an `always()` step. The signed bundle is uploaded as an artifact with 1-day retention. Pull-request workflows never reference the `release` environment, so neither repository nor fork PRs can read its secrets. If not approved, the workflow file is not added.

### D3. Versioning

Replaces the fixed version in `app/build.gradle.kts` (0.1.0, version code 1):

- `android/version.properties` (committed) holds `versionName=MAJOR.MINOR.PATCH`, starting at `0.1.0` for the first internal-track upload. The first closed testing release is a bump PR above it (for example `0.2.0`, assumed); the version is never reset.
- `versionCode = MAJOR × 1,000,000 + MINOR × 1,000 + PATCH` (so `0.1.0` = 1000), with MAJOR 0–2,099 and MINOR, PATCH 0–999, so every code stays below Play's maximum of 2,100,000,000. Parsing and range checks are a pure `buildSrc` function. An invalid value fails configuration with the value named.
- Monotonic check: `android-assemble` compares `version.properties` with the merge base on `main`. If the version changed and is not greater, the job fails naming both versions. Unchanged versions pass, so ordinary PRs need no bump, and so does the PR that introduces the file.
- Traceability: every bundle uploaded to Play is built from a commit on `main` tagged `v<versionName>` (`v0.1.0` for the first upload). The owner (or the optional CI signing workflow) creates the tag when building for upload. Git refuses duplicate tags, so a version name maps to one commit.
- A bump PR is opened before each upload. The About row from local-user-settings shows `versionName (versionCode)` unchanged.

### D4. Build types and environment configuration

| Build type / variant | Signing | Environment config | Use |
|---|---|---|---|
| `debug` | shared debug key | `auth/dev.properties` | development, Robolectric, `connectedCheck` |
| `e2e` | shared debug key | `auth/dev.properties` + fakes | Maestro |
| `release` | upload key or unsigned (D2) | `auth/prod.properties` (new); dev until prod exists | Play uploads, release checks |
| `benchmarkRelease`, `nonMinifiedRelease` (baselineprofile plugin) | shared debug key | `auth/dev.properties` (assumed) | profile generation and macrobenchmarks |

- `android/app/auth/prod.properties` (committed, non-secret) has the same keys as dev: prod tenant subdomain, prod Android client id, prod API scope URI, prod API base URL, and the signature hash used in the MSAL redirect URI. MSAL's redirect URI must match the installed signature: Play-installed builds carry the app signing key, so `prod.properties` uses the app signing key hash. Owner-sideloaded upload-signed builds use a second redirect URI registered in prod (D5) but are not covered by the generated MSAL config (assumed: sideloaded release builds are for checking startup and screens; real sign-in checks use the Play-installed build. See Risks).
- **Until prod exists** (assumed), `release` keeps dev's environment values, so internal-track builds sign in to dev. Its MSAL redirect URI then already uses the app signing key hash instead of the debug one, because that is the signature of a Play-installed build. The switch to `prod.properties` comes after the prod rollout (tasks.md 6.1).
- The privacy and account deletion URLs come from the base URL as in account-deletion D12, so release builds open the prod pages.
- Benchmark variants share release's code, R8 and profiles, so their measurements represent the release bundle. They keep dev configuration because they are debug-signed and never sign in to prod.
- **Update of a dev-linked internal-track install** (spec scenario, assumed path, no change to `sign-in` or `sync`): the first prod-configured release replaces the MSAL configuration, so MSAL holds no account for the stored dev link and `AccountRepository` reports `SignInAgain` (sign-in D7). Room data is untouched and no token exists, so nothing syncs to either environment. Re-authenticating returns a different `oid` and sign-in refuses it ("Sign out first to use a different account", sign-in D8), so the user signs out keeping local data (the preselected choice) and signs in to prod. The prod account has no data, so the local user becomes the signed-in user, and sync's account binding (sync D12) uploads all local data. `closed-testing.md` (D12) tells the owner and internal testers to do this once.

### D5. Prod environment and its pipeline

**One way in.** Everything in prod is planned and applied by `deploy-prod.yml`, running from `main` after the owner's approval in the GitHub UI: foundation, access rights, state storage, app registrations, compute and backend. Agents refuse to apply prod from a PC. A yes to a dev plan or a `dev` deployment never covers prod.

```
 main ── deploy-prod (workflow_dispatch) ── owner approves `prod`
            │
            ├─ 1 foundation   infra/prod-foundation ─┐
            ├─ 2 identity     infra/identity         ├─ state: stdenzstateprodswc
            ├─ 3 compute      infra                 ─┘
            └─ 4 backend      publish, smoke, posture
```

| Root | Contents | State (in `stdenzstateprodswc`) |
|---|---|---|
| `infra/prod-foundation` (new, assumed name) | `rg-denz-prod-swc`; state account `stdenzstateprodswc` (assumed name) with its containers; `stdenzprodswc` with private package container and tables (`health`, `userdata`, `accountdeletion`); backend identity `id-denz-prod-swc`; plan and deploy identities, federation and all prod grants, including the owner's Storage Table Data Contributor on `stdenzprodswc` for `Denz.AccountTool`; prod external tenant `ciamdenzprodeu` (assumed name, display name "Denz", location `Europe`, `countryCode` `DK`, `prevent_destroy`) | `tfstate-foundation`, `foundation-prod.tfstate` |
| `infra/identity` | `env/prod.tfvars` (prod tenant id, `android_signature_hashes` = the app signing key SHA-1 and upload key SHA-1 already recorded for dev, D2) and `env/prod.backend.hcl`; display names per environment | `tfstate-foundation`, `identity-prod.tfstate` |
| `infra` (env root) | `env/prod.tfvars`, `env/prod.backend.hcl`: `asp-denz-prod-swc`, `func-denz-prod-swc`, publishing controls, `privacy_contact_email`, prod identity ids and references to foundation resources. `var.env` validation allows `dev` and `prod` | `tfstate-prod`, `prod.tfstate` |

- **Own foundation root** (assumed). Prod cannot be defined in `infra/bootstrap`: the dev command applies that root from a PC, and its policy refuses prod resources. Sharing a module with dev is not possible without moving dev's addresses, which the drift check does not accept in modules and which the dev command refuses for state storage and the tenant. A parity test compares storage posture, tables, role permissions and grants of the two roots, so they cannot drift apart unnoticed.
- **State storage.** `stdenzstateprodswc` has the posture of `stdenzsharedswc`: Entra only, shared key and anonymous access off, HTTPS and TLS 1.2, versioning, 30-day retention, `prevent_destroy`. The owner's normal sign-in, the dev identities and the prod backend identity get no data role on it. `owner_state` from the dev grants therefore has no prod counterpart. As subscription owner, the owner could still give himself access; this is about the normal way of working (`fast-dev-infra-apply` D7).
- **Routine identities.** Mirror `azure-foundation` D4's grant inventory at prod scopes. Verify the immutable repository subject prefix before federation. Bind `id-denz-plan-prod-swc` to `pull_request` with restricted metadata reads and read access to compute state only. Bind `id-denz-deploy-prod-swc` to `environment:prod` with the same scoped reads, compute and publish rights, assignment of the prod backend identity only and read/write/lease access to compute state. Neither receives RBAC administration, broad Contributor, storage management, backend data, or access to foundation, identity or dev state.
- **Foundation and app registrations need more rights** than the routine deploy identity may have: they create storage, grants and the tenant. Which identity holds those rights, how it first comes to exist and how it reaches the prod tenant are **not decided** (Open Questions P1–P3). Nothing live is built for steps 1 and 2 of the pipeline before that.

**The pipeline** `deploy-prod.yml`:
- `workflow_dispatch` only, from `main`, `environment: prod` (only `aronrohden` reviews in the GitHub UI, `main` branch only, no tags or administrator bypass), serialized without cancellation. The exact `main` check runs before any Azure sign-in, as in `deploy-dev`.
- OIDC only. For each root in order: check that the established state exists before Terraform opens it, plan, policy check, redacted summary, then apply exactly the saved plan from that run under Terraform's native lock. A missing or damaged state stops the run and is never replaced by a new one. A failure stops the later steps.
- The backend is published only after compute succeeded, followed by `smoke-health.ps1` with `-RequireFinalPrivacy` (D7) and the posture smoke.
- A root whose committed values do not exist yet (the tenant id for identity, the client ids for compute) is skipped and named in the summary (assumed). The first rollout therefore takes several runs with a PR in between (Migration Plan step 4).
- Raw plans, state and diagnostics never reach logs, comments or artifacts, because the repository is public. What the owner sees before approving is Open Question P4.
- Prod is deployed deliberately, not on every merge, so prod only changes when the owner chooses (assumed).

**Checks on PRs**:
- `infra-static` runs format, validation, lint, scans and mock tests for `infra/prod-foundation` too, and the tests of `infra` and `infra/identity` with both dev and prod values.
- `plan-check.ps1` gains a policy for prod compute and one for the prod foundation. Each accepts only prod names, tags and scopes and only the tenant name `ciamdenzprodeu`. The `dev` and `bootstrap` policies keep refusing prod.
- Extend the existing PR eligibility checks and read-only compute planning to prod using the verified `AZURE_CLIENT_ID_PLAN_PROD`. Keep `infra-plan` as the required check and post only bounded redacted summaries in one two-section comment. Until prod compute state is established, the prod section says so and the check judges dev only (assumed).

**Posture and separation**:
- Posture is identical to dev (shared key off, Entra only, HTTPS and TLS 1.2, no App Insights or Log Analytics, at most three instances, no always-ready). Instance memory is Open Question P5. Storage stays Standard_LRS (assumed).
- The prod identity root must never list the shared debug key hash. A `terraform test` run with `env/prod.tfvars` asserts the list excludes the debug hash recorded in `env/dev.tfvars`, and the identity root gains a variable `forbidden_signature_hashes` whose validation rejects overlap (assumed mechanism).
- An emergency restore of prod state keeps its own procedure and approval. How the owner gets access for it is Open Question P6.
- Dev stays as it is. Debug builds and nightly checks keep using it.
### D6. Release bundle checks

`android-assemble` (existing required job, which builds only APKs today) gains the unsigned `bundleRelease`, the version check (D3) and then `verifyReleaseBundle` (`buildSrc`). Each check is a pure function over a file or a model, with fixture-based unit tests in `buildSrc`:

| Check | Input | Fails when |
|---|---|---|
| Profiles | bundle zip | `BUNDLE-METADATA/com.android.tools.build.profiles/baseline.prof` (and `.profm`) missing or empty; release variant built without startup-profile DEX layout (assumed check on the variant's merged startup profile input) |
| Mapping | bundle zip | R8 mapping entry under `BUNDLE-METADATA/com.android.tools.build.obfuscation/` missing (assumed path) |
| Optimisation | variant model | minify or resource shrinking off |
| Manifest | merged release manifest | `debuggable="true"`, `testOnly`, `allowBackup` not `false`, cleartext allowed, `com.google.android.gms.permission.AD_ID` present, `targetSdkVersion` below `PLAY_MIN_TARGET_SDK = 36` |
| Test code | R8 mapping (original class names) | any class from `dk.rohden.denz.auth.fake`, the `e2e` source set, debug StrictMode installer or other debug-only source sets |
| Forbidden SDKs | `releaseRuntimeClasspath` | any module from the denylist: Firebase (`com.google.firebase`), Play services measurement and ads, Crashlytics, Sentry, Bugsnag, ACRA, Instabug, Embrace, Datadog, New Relic, AppsFlyer, Adjust, Branch, Mixpanel, Amplitude, Segment, Facebook SDK (assumed list, extendable) |
| Signing | bundle signature, when signed | signed with the shared debug certificate |

- The sign-in change's existing release-class check is folded into the test-code check.
- Personal data and token logging in release is already enforced by sign-in's Konsist rules and MSAL/OkHttp logging settings. No new mechanism.
- The version check (D3) runs in the same job.

### D7. Privacy policy final text

- The owner provides the final privacy policy text before the first prod deployment. The agent commits it into account-deletion's `Pages/privacy.html`, replacing every "Draft. Final text provided by the owner." mark. The policy states where data is stored (prod in Sweden Central, External ID in Europe), the Data safety answers (D9), the health disclaimer and the deletion page.
- `smoke-health.ps1 -RequireFinalPrivacy` (used by `deploy-prod` only) fails if the served privacy page contains the draft mark. `deploy-dev` keeps working with the draft.
- The store listing's privacy URL is in `android/play/listing/privacy-url.txt`. A listing test asserts it equals the prod base URL from `auth/prod.properties` plus `privacy`.

### D8. Health notice

- Package `dk.rohden.denz.onboarding` (`ui` and `data`) holds both the health notice and tips (assumed placement; shared first-use concern).
- `OnboardingStore` adds two keys to local-user-settings' `device_preferences` DataStore (the singleton from its `DataStoreModule`, D5/D9): `health_notice_acknowledged` (boolean) and `tips_shown` (string set, D10). Device-local, never synced (assumed: acknowledgement per device), and on sync's non-synced side by construction (DataStore, not a Room table). Kept by sign-in's `LocalDataWiper`, which keeps device preferences.
- Home (**adds to `home-current`**): `HomeViewModel` combines the acknowledgement flow into a new `HomeUiState.healthNotice` field, outside `current: CurrentState` so it does not wait for Home's card inputs and is not an `OtherCard`. `CurrentView` renders it as its first `LazyColumn` item, above the active workout card (home-current D7 expects exactly this and reserves nothing). The notice is hidden until the DataStore flow has emitted, so it never flashes for users who acknowledged. On tablets it sits at the top of the Current pane. It is not shown on the Progress page; Home opens on Current on first launch.
- Content: a `DenzCard` with an info icon, the text "Denz is not medical advice. Check with a doctor or qualified professional before starting a new training programme, and stop if you feel pain or unwell." (assumed wording, owner reviews) and a text button "I understand". Acknowledging writes the key on the application scope and the card leaves with the shared motion. It never opens a dialog and never gates a destination or workout start.
- Settings > About gains a "Health disclaimer" row opening a level-3 screen in the Profile graph with the full text from string resources. The same text is part of the store full description (D11).

### D9. Play declarations (drafts for the owner)

Files under `android/play/declarations/`, written by the agent, reviewed and submitted by the owner in Play Console:

`data-safety.md` holds a table that a JVM test parses:

| Play data type | Denz data | Collected | Shared | Optional | Purposes |
|---|---|---|---|---|---|
| Personal info: Email address | sign-in email (External ID) | yes, when signed in | no | yes (account optional) | Account management, App functionality |
| Personal info: Name | display name | yes, when signed in and set | no | yes | App functionality |
| Personal info: User IDs | account object id | yes, when signed in | no | yes | Account management, App functionality |
| Health and fitness: Fitness info | programs, workout logs, schedule decisions, goals, achievements | yes, when signed in | no | yes | App functionality |
| Health and fitness: Health info | bodyweight, body fat, body measurements (body-metrics) | yes, when signed in | no | yes | App functionality |
| App activity: Other user-generated content | custom exercises, muscle groups, equipment, gyms, notes, user preferences | yes, when signed in | no | yes | App functionality |

- Security practices: encrypted in transit (yes), deletion request (in-app and the prod account deletion page), no independent security review.
- Not collected by the app: crash logs and diagnostics (Android vitals is Google Play's collection, assumed and re-checked by the owner when submitting), location, contacts, files, advertising ID.
- Coverage test: every entry in sync's `SyncRegistry` (sync D4, the same list as `backend/contracts/sync-types.json`) must appear by its type code in a "Denz data" mapping of `data-safety.md`. An unmapped type code fails `quickCheck` with its name. Entries on sync's non-synced allowlist are ignored. Because every later change appends to `SyncRegistry`, the test catches each new synced type.
- Body metrics (answers body-metrics' open item): the Health info row uses body-metrics' recorded implications unchanged, and the Health apps declaration **applies** (Play requires it for every app on a closed, open or production track; Denz declares Activity and Fitness because it records workouts and body weight and measurements).

`app-content.md` (proposed answer and reason per App content section): Privacy policy (prod URL), App access (all functionality available without special access; sign-in is optional and self-service with any email address, assumed), Ads (no), Content rating questionnaire answers (no violence, no user interaction between users, no purchases), Target audience (18 and over, assumed), Health apps (Activity and Fitness; not a medical device), Data safety (above), Government, financial and news apps (no), Health Connect (not used), Foreground service and exact alarm permissions (none).

### D10. One-time tips

- `TipCatalogue` (pure Kotlin, in `onboarding.data`): an ordered list of `TipId` with its text and dismiss string resources and the screen it belongs to. Initial order: `CustomiseSet` (program-editor's session screen, `SessionEditor` route), `PillDetails` (any screen with a status pill), `HomeSwipe` (Home's Current view, compact width only).
- `TipHost`: one per screen visit (keyed by the navigation back stack entry id), provided by `DenzScaffold` through a composition local. Screens place `TipSlot(tipId, eligible)` where the tip belongs: before the first exercise block on the session screen, at the top of content for the pill tip. On Home (**adds to `home-current`**), every tip slot is one `CurrentView` item placed directly after the workout region (active, today's and next-up cards) and before the other-cards region `otherCards`; tips are not `OtherCard` entries and never push workout cards down. `PillRow`/`StatusPill` report pill eligibility to the host, so screens do not wire it themselves.
- Selection: on the first frame where any slot is eligible, the host picks the first eligible tip in catalogue order that is not in `tips_shown`. At most one tip is chosen per visit. The chosen tip is added to `tips_shown` as soon as it is displayed (write on the application scope). The host renders nothing until the DataStore flow has emitted.
- Suppression: the workout screen's scaffold disables its host. Home disables its host for a visit in which the health notice is shown.
- Rendering: `InlineTip` in `designsystem`: a tonal row with a lightbulb icon, the text, and a 48 dp dismiss icon button labelled "Dismiss tip". It is a normal list item, so it covers nothing, takes no focus and is read by TalkBack in order. Dismissing or a hinted action (the slot owner calls `host.onHintedActionPerformed(tipId)`; on the session screen, a tap on a block's set summary) removes it with the shared motion, and the list keeps its scroll anchor.
- Settings > General gains "Show tips again": clears `tips_shown` and shows the snackbar "Tips will show again" (no confirmation, the action is harmless).

### D11. Store listing assets

- `android/play/listing/en-US/`: `title.txt` ("Denz"), `short-description.txt` (≤ 80 characters), `full-description.txt` (≤ 4,000 characters, includes the health disclaimer and states that sign-in is optional), category Health & Fitness and contact email noted in `listing.md` for the owner.
- `android/play/listing/graphics/`: `icon.png` (512 × 512, 32-bit PNG, from the launcher icon's layers), `feature-graphic.png` (1024 × 500, 24-bit PNG without alpha, brand colours and the name), `phone/01..06.png` (1080 × 1920 px, 9:16: Home Current, workout logging, program editor, calendar, progress chart, workout summary), `tablet/01..04.png` (2560 × 1440 px, 16:9) (assumed sizes within Play limits).
- All graphics are rendered by Roborazzi tests in a `store` test class from the real screen composables with a fixed sample-data fixture (light theme, en-US, no personal data, a fixed clock) and committed like other goldens, recorded on Linux by the record workflow. `verifyRoborazziDebug` therefore fails if a screen changes until the assets are re-recorded.
- `StoreListingTest` (JVM, in `quickCheck`): text lengths, image dimensions, aspect ratio at most 2:1, alpha rules, counts (2 to 8 per type) and the privacy URL (D7).
- The placeholder launcher icon is used until the professional icon arrives (assumed).

### D12. Closed testing procedure

**Gate before any Play upload in this change** (owner decision, 2026-12-25): account deletion has only been tested with fakes, never live. `Denz.AccountTool` accepts a customer only with an identity issued by the customer tenant that is neither `federated` nor `userPrincipalName`; if real email one-time-passcode accounts look different, it refuses every customer and the 30-day deletion promise cannot be kept. The full journey is therefore proven once in dev with a real test account, up to signing up again with the same email (tasks.md 6.3a). A refusal is a bug, fixed in a direct PR and retested before the upload. It covers the first internal-track upload (tasks.md 2.5) too, now that this change makes it (assumed). The test needs only a debug build and dev, so it can run before slice 2's upload. A second live test, in prod, comes before the first external tester (D14, tasks.md 6.4a).

Documented in `android/play/closed-testing.md` and AGENTS.md (owner steps):
1. Upload the signed bundle to the internal track, check it on the S25 Ultra and the Tab S9 (sign-in against prod, startup feel, Play pre-launch report). Before updating, each device that was signed in to dev checks that Profile shows "synced"; after the update it signs out keeping local data and signs in to prod once (D4).
2. Promote the same release to the closed track "Denz testers" (tester list by email, owner-managed in Play Console, never in the repository). Countries: Denmark (assumed; the owner may add others).
3. Send testers the opt-in link and the tester note: what to test, that data is real and stored in prod, how to delete the account, and to stay opted in for 14 days. Feedback through Play's private testing feedback and the contact email.
4. Track the count of testers opted in continuously for 14 days in the PR or issue for the release. Applying for production access is out of scope.

### D13. Testing approach

| Area (spec requirement) | Test type | Runs in |
|---|---|---|
| Version formula, ranges, invalid values, monotonic comparison | JUnit in `buildSrc` | `android-quick` (buildSrc tests run as part of the build) |
| Debug key guard, bundle profile/mapping detection, manifest rules, mapping class scan, classpath denylist | JUnit in `buildSrc` with fixture zips, manifests, mapping files and keystores (the debug keystore and a throwaway test keystore generated in the test) | `android-quick` |
| Real release bundle passes all checks; version not decreased | `bundleRelease` + `verifyReleaseBundle` + version check | Local run of the `android-assemble` commands |
| Repository contains no keystore other than the debug one | JVM test scanning the tree | `quickCheck` |
| Release build uses prod config, debug uses dev; privacy URL per build type | JVM tests on generated `BuildConfig` values and MSAL config per variant | `quickCheck` (debug), local run of the release config assertion task |
| Update of a dev-linked install to a prod release keeps local data and uploads it after the prod sign-in | Robolectric test over sign-in's `AccountRepository` and sync's engine with fakes (dev link stored, prod config, no MSAL account) | `quickCheck`; owner check on the S25 Ultra (manual) |
| Health notice: first launch, not blocking, persists until acknowledged, restart, offline, TalkBack, 200%, tablet, light/dark; About row and screen | ViewModel tests with Turbine and temp DataStore; Compose on Robolectric + Roborazzi with ATF | `quickCheck` |
| Tips: eligibility, once only, one per visit and catalogue order, next visit, dismiss and hinted action, no jump, workout screen and health-notice suppression, offline, reset, TalkBack, 200% with pinned actions | Pure tests of the selection function; Compose tests with a fake store; screenshots | `quickCheck` |
| Notice and a tip in a journey (acknowledge, see the session tip, relaunch, both gone) | Maestro flow on the `e2e` build | Local emulator (`maestro test`) |
| Data safety coverage; store listing limits and privacy URL | JVM tests parsing `android/play/` | `quickCheck` |
| Store graphics from real screens | Roborazzi `store` tests | `quickCheck` (verify) |
| Prod roots: names, tags `env=prod`, posture, no debug hash; foundation identities, subjects and grants; no data role on prod state for the owner, dev or backend; parity with the dev foundation | `terraform test` with `mock_provider` | `infra-static` |
| Policy: prod plans accept only prod names, scopes and the reviewed tenant; dev and bootstrap plans keep refusing prod | `infra/policy/test-policy.ps1` | `infra-static` |
| Prod pipeline: `main` only, owner gate before sign-in, order of roots, saved plan only, missing state stops, failure stops later steps, redaction | Offline simulation of the workflow's own commands with stand-ins, as `test-deploy-workflow.sh` does for dev | `infra-static` |
| No local prod apply | Existing `apply dev has no production target*` cases stay green; the agent rule is procedural | `infra/owner/test-owner.ps1` |
| Prod live plan | `infra-plan` with `plan-check.ps1` | `infra-plan` |
| Prod health, pages with contact email, final privacy text, posture | `smoke-health.ps1 -RequireFinalPrivacy` and posture smoke | `deploy-prod` |
| Startup and frame timing on the release-equivalent build | Release performance gate (D15) | owner run, recorded in the release PR |
| Live account deletion in dev with a real email one-time-passcode account: accepted by `Denz.AccountTool`, identity gone, same email signs up to an empty account | Owner manual check, blocks every Play upload (D12) | manual |
| Deletion tool per environment: selection, refusal of anything else, prod not set up, sign-in for the other environment only, no connection, customer checks; pinned values match the committed tenant ids (D14) | xUnit with Azurite and the fake Graph | `dotnet test backend` |
| Backend accepts dev or prod storage, never a mix or another account (D14) | xUnit | `dotnet test backend` |
| The owner's prod table grant: exact role, scope and principal, no other owner data role | `terraform test` with `mock_provider`, policy tests | `infra-static` |
| Live account deletion in prod, in-app and by email request | Owner manual check, blocks the first external tester (D14) | manual |
| Play-installed sign-in, vitals readability (force a test crash from a hidden debug-only path is not possible in release, so the owner checks vitals after the first real crash or ANR, assumed) | Owner manual checks | manual |

### D14. Account deletion in prod: the owner tool and its access

`Denz.AccountTool` (account-deletion D3) pins dev's tenants, issuer and storage in code. That pinning matters: in a wrong tenant every user is "not found", which the tool records as removed. Prod support keeps it.

- **Environment selection.** The first argument is required and is exactly `dev` or `prod`: `dotnet run --project backend/tools/Denz.AccountTool -- prod pending`. There is no default, so the dev commands change too. No option, environment variable or file can set a tenant, issuer or storage account. Anything else shows the usage and exits `1` before a credential is created. Every run prints its environment first.
- **One definition per environment**, in code: external tenant id, issuer and storage account, always used together. The workforce tenant is the same for both. The commands and checks are shared and know no environment.

| | dev | prod |
|---|---|---|
| External tenant id | as pinned today | **does not exist yet**; committed after the foundation run that creates the tenant |
| Issuer | `ciamdenzdeveu.onmicrosoft.com` | `ciamdenzprodeu.onmicrosoft.com` (assumed name, D5), committed together with the id |
| Table storage | `stdenzdevswc` | `stdenzprodswc` (D5) |

- **Until the prod tenant exists**, `prod` has no definition and answers "prod is not set up". No placeholder id is committed. The definition comes in the same PR as the tenant id in `infra/identity/env/prod.tfvars` (Migration Plan step 4).
- **Tests of the pinned values** (xUnit): each environment's tenant id equals `external_tenant_id` in `infra/identity/env/<env>.tfvars`; a committed prod tenant id without a tool definition fails, so it cannot be forgotten; the two definitions share no tenant, issuer or storage account.
- **Safety checks unchanged** for both: only GUID record keys, never the operator, a directory-role holder or a user without a customer identity from the pinned issuer; stop at the first error; data before identity.
- **Backend storage check.** `TableServiceClientFactory` is shared with the tool and refuses every account except `stdenzdevswc`, so a prod backend could not start its storage. It accepts exactly the two known accounts, and the host storage must be the same one. The backend identities have no rights in the other environment (D5).
- **Owner's table access.** `Storage Table Data Contributor` on `stdenzprodswc`, defined in `infra/prod-foundation` and applied only by the pipeline. Dev takes the owner's object id from whoever is signed in; in the pipeline that is the pipeline's identity. The prod root therefore takes it as a required input from a protected GitHub environment variable, checked by the owner, and rejects an empty value or the pipeline's own identity. No grant is made by hand, also not for the live test.
- **Owner's directory access.** The owner needs at least User Administrator in the prod tenant. He has it as the tenant's creator if P3 is decided as recommended. Any other answer to P3 must say how he gets it.
- **Procedure** in `AGENTS.md`:
  - a separate Azure CLI profile per environment (`$HOME\.azure-denz-deletion` for dev, `$HOME\.azure-denz-deletion-prod` for prod), cleared after each run. `complete` and `request` for the wrong environment then fail at sign-in instead of running.
  - `prod` weekly from the first prod account on, besides dev.
  - an email request is run in `prod` first. If no account exists there, it is run in `dev` before the person is told that there is none. Verification by code stays as it is.
  - who runs what in prod (owner decision P7, the same rule as in dev):

    | Command | Who |
    |---|---|
    | `prod pending` | agents or the owner, no approval needed |
    | `prod complete`, `prod prune` | agents only after the owner's yes in the current conversation to that command, naming prod. One yes covers one run. Before asking for `complete`, the agent shows the `prod pending` output |
    | `request`, in either environment | only the owner, outside agent sessions |

    A yes for dev, to an infrastructure plan or to a deployment never covers these commands.
  - during `prod complete` an agent session uses the owner's administrator sign-in over real customers. That sign-in is therefore kept short: `pending` and `prune` need only the workforce sign-in, and the owner signs in to the prod tenant himself, in the prod profile, only after his yes to `complete`. The agent runs nothing but the approved command with it and signs out (`az account clear`) right after, also when the run failed.
- This procedure deletes account data and identities and changes no infrastructure, so the pipeline-only rule does not apply to it. That rule is unchanged: agents still refuse to apply prod infrastructure, access rights or app registrations from a PC, also while this sign-in is active.
- **Live test in prod** (tasks.md 6.4a): possible only with a Play-installed build (D4), so it follows the internal-track check and blocks the closed-track promotion. It covers both the in-app path and `request`, and leaves no test account behind.
- **Alternatives rejected**: tenant and storage as arguments or settings (a typo closes records without deleting anyone); reading the values from tfvars at run time (an edited file would redirect deletions); a second tool for prod (duplicate safety checks); `dev` as default (a forgotten argument would look like "nothing pending" while prod requests age).

### D15. Release performance gate

The gate has these parts, all against the release candidate:

| # | Part | How | Blocks the release when |
|---|---|---|---|
| 1 | Timing bounds and profile coverage | `android-performance` workflow, `timing` job | It fails |
| 2 | Journeys complete and the profile can be generated | Same workflow, `benchmarks` job | It fails. A trend difference alone does not block |
| 3 | Targets on the S25 Ultra | `:benchmark:connectedBenchmarkReleaseAndroidTest` with the phone attached, then `compare-benchmarks.mjs --results <json> --targets` | It fails or was not run |

Order: extend the journeys, regenerate and commit the profile, run parts 1 and 2, then part 3. Results go in the release PR. A result counts for a commit that differs from the measured one only in version number or documentation. After a fix, only the parts it affects run again. The owner may accept a missed target in the release PR; nobody else can.

When it is required: before the first closed testing release and before every release promoted to the production track (approved by the owner). Later closed testing updates and internal-track builds do not need it. No pipeline enforces it. It is a blocking task here, and a later production-launch change takes the same requirement over from the `release-readiness` spec.

What the gate measures ("Exists" means a journey or timing test is already in the repository):

| Capability | Targets | State |
|---|---|---|
| `ui-foundation`, `authentication`, `data-sync`, `default-content` | Cold start signed out, signed in with changes waiting, and on a fresh install; navigation frames; local write during sync | Exists, except a signed-out start of an install that is already set up |
| `plan-editor`, `recovery-validation` | Large program open, scroll and drag; edit and recovery check bounds | Exists |
| `calendar`, `scheduling` | First content, month swipe and list frames; projection bounds | Exists |
| `exercise-library`, `gyms`, `portable-format` | Filter, lookup and import bounds; Exercises list scrolling while searching | Exists |
| `workout-focus`, `rest-timers`, `notifications` | SET DONE to frame, rapid sets with the rest panel, list expand and drag at 120 Hz, restore after process death, card action latency | To write |
| `personal-records`, `workout-summary`, `goals`, `achievements` | Detection, recalculation and evaluation bounds; Finish to summary; celebration frames; archive | To write |
| `home-dashboard`, `progress-insights` | Cards after cold start, view swipe, Progress sections and trends with ten years of history | To write |
| `body-metrics`, `full-backup` | History with 1,000 entries; backup and restore of ten years, and frames meanwhile | To write |

## Performance

- **Main-thread impact**: the two new keys live in the existing `device_preferences` DataStore, which is already read in the background at start. The notice and tips render only after that flow emits. Tip selection is a list scan of at most a handful of entries. Writes run on the application scope. Release checks run at build time only.
- **Expected latency**: notice and tips appear in the same frame as Home's other cards once preferences are loaded (no extra I/O). Dismissing is one frame plus the shared exit motion (≤ 300 ms token).
- **Release targets** (from app-shell): median cold start at most 500 ms on the S25 Ultra; at least 95% of frames within the deadline and P99 at most 50 ms during navigation and scrolling.
- **How measured**: at the release performance gate (D15), on the release candidate. The baseline profile journey includes Home with the health notice visible and acknowledged (assumed addition). The owner also checks the Play-installed internal track build for feel, since Play compiles with the bundled profile at install time. StrictMode runs during the Maestro notice and tip flow.

## Security

- **Secretless**: runtime and CI stay secretless (MSAL public client, managed identities, OIDC), including the prod pipeline. If Open Question P3 shows that app registrations cannot be applied without a stored credential, that needs its own approval and is not assumed here. **Exception APPROVED by the owner on 2026-12-31**: the Play upload key (alias `denz-upload`), a signing key that cannot be avoided for Play uploads. Stored only on the owner's machine, outside the repository, CI and build output, with passwords in the owner's password manager (D2). **Second exception, separate owner decision PENDING**: storing the upload key as GitHub `release` environment secrets for CI signing (D2, optional). If not approved, no secret exists in GitHub.
- **Assets**: the upload key, the Play developer account, testers' and the owner's real personal and health data in prod, the prod external tenant, prod Terraform state, the prod pipeline's right to grant access, the integrity of uploaded bundles, tester email addresses.
- **Trust boundaries**: owner machine ↔ Play Console (bundle upload); Google Play ↔ testers' devices (Google-signed APKs); app ↔ prod backend and prod tenant; GitHub Actions ↔ Azure prod (OIDC, environment approval); GitHub Actions ↔ `release` environment secrets (only if approved).
- **Threats and mitigations**:

| Threat | Mitigation |
|---|---|
| Upload key stolen | Only the upload key is exposed, never the app signing key. Google can reset the upload key and reject uploads signed by the old one. Key never in the repository (guard test, `.gitignore`), passwords never logged. Owner account protected by Google 2-step verification (assumed) |
| Upload key lost | Backup in the password manager. Play upload key reset as fallback (assumed procedure) |
| CI secret exfiltration (only if approved) | Environment-scoped secrets, owner approval per run, `main` only, `workflow_dispatch` only, SHA-pinned actions, keystore deleted after use, no PR workflow references the environment |
| Look-alike app signed with the public debug key used against prod | Prod registration lists only the app signing and upload key hashes; redirect for any other signature is refused; Terraform validation and test reject the debug hash |
| Debug or test code shipped | Release checks (D6): debuggable, test fakes, debug source sets, cleartext, backup |
| Third-party SDK leaking health data | Denylist on the release classpath, no AD_ID permission, Data safety coverage test |
| Real data in dev | Release builds only talk to prod. Dev is for debug and test builds. No data copied between environments |
| Prod changed without review | One pipeline from `main`, owner approval per run in GitHub, saved plan only, no local prod target. Offline simulations reject other refs, missing approval and a plan from another run; verify actual grants and environment protections before rollout |
| The pipeline's foundation rights are misused | Rights only as far as Open Question P2 is decided, federation bound to a protected environment, no stored credential. PR runs and the routine deploy identity cannot grant access; the grant tests reject excess rights |
| Prod state read or altered from a PC or from dev | Own state account without a data role for the owner's normal sign-in or dev identities; grant tests. Accepted: the subscription owner can still give himself access |
| Deletion run against the wrong tenant closes records while the identities remain | Environment named on every run, tenant, issuer and storage pinned together, no overrides, separate CLI profiles (D14). Tests of selection and pinned values; live test in prod |
| Deletion tool removes the owner, an administrator or a non-customer in prod | The same refusals as in dev, tested for both environments (D14) |
| The owner's sign-in can read and change all prod account data | Accepted: needed to finish deletions. Table data only, granted through the pipeline, none on prod state; grant tests. Agents use it on prod only through the deletion tool (P7, procedural) |
| An agent session misuses the owner's administrator sign-in over real customers during `prod complete` | Accepted by the owner (P7). Owner's yes per run, separate prod CLI profile, prod tenant sign-in only after that yes and signed out right after, only the approved command (D14, procedural). The tool deletes only recorded requests and refuses non-customers (tested) |
| Personal data in store screenshots or the repository | Screenshots use a fixed sample-data fixture. Tester lists live only in Play Console |
| Tester confusion about data use | Tester note and privacy policy state real data, location, deletion |

- **Data at rest / in transit**: prod has dev's posture (Microsoft-managed encryption, shared key off, HTTPS and TLS 1.2). Tokens on the device as in sign-in.
- **Authn/authz**: unchanged from sign-in and account-deletion, applied to the prod tenant and API.
- **Step 0**: the security tooling PR's threat review should include this table and the release checks.

## Cost

**Approval status: PENDING.** Only the dev estimate and the $25 Play account are approved. The prod estimate below needs the owner's explicit approval before the prod slice is applied.

| Item | SKU / tier | Usage assumptions (prod, closed test) | Est. monthly cost (prod) | Pricing source |
|---|---|---|---|---|
| `func-denz-prod-swc` on `asp-denz-prod-swc` | Flex Consumption FC1, on demand, 512 MB, no always-ready | about 20 testers × 2 devices × 20 sync runs/day ≈ 24,000 executions/month plus pages and smoke, each billed at the 1 s minimum ≈ 12,000 GB-s. **Outdated basis**: dev runs 2048 MB since 2026-12-22 (Open Question P5). The monthly free grant (shared with dev in the subscription) covers this. Without the grant: 12,000 × $0.000026 + 0.024 M × $0.40 ≈ $0.32 | $0.00 (≤ $0.35 without the grant) | https://azure.microsoft.com/pricing/details/functions/ |
| `stdenzprodswc` | StorageV2 Standard_LRS, hot | < 100 MB of tables, one deployment package < 100 MB, ≈ 200,000 transactions/month | ≈ $0.02–0.05 | https://azure.microsoft.com/pricing/details/storage/tables/ |
| `stdenzstateprodswc` (prod state, own account) | StorageV2 Standard_LRS, hot, versioning | < 10 MB with versions, a few hundred transactions/month | ≈ $0.01 | as above |
| Prod external tenant `ciamdenzprodeu` | External ID core MAU | ≤ 50 monthly active users, email OTP only | $0.00 (free below 50,000 MAU) | https://learn.microsoft.com/entra/external-id/external-identities-pricing |
| Identities, federated credentials, role assignments, resource group | n/a | n/a | $0.00 | free |
| Pipeline sign-in to the prod tenant for app registrations | External ID M2M add-on, **if** it applies | a few sign-ins/month | **unknown** (Open Question P3) | https://aka.ms/ExternalIDPricing |
| Google Play developer account | one-time | already paid | $0 monthly ($25 one-time, **APPROVED**) | Play Console |
| Play closed testing, vitals, pre-launch reports | Play Console | included | $0.00 | Play Console |
| GitHub environments and secrets (`prod`, optional `release`) | public repository | free | $0.00 | GitHub Actions billing docs |
| **Total prod** | | | **< $0.10 expected, < $0.50 without the free grant, < $1 ceiling**, at 512 MB and without the M2M add-on; P3 and P5 must be answered before approval | |

Dev cost is unchanged.

**Cheaper or alternative options considered**:
- Testers on dev (no prod): $0, but mixes real tester data with dev experiments, and dev accepts the public debug key's signature. Rejected.
- One storage account shared by dev and prod: saves cents, breaks isolation. Rejected.
- Prod state in the existing `stdenzsharedswc`: saves about a cent, but the owner's normal sign-in can write to all state there. Rejected.
- ZRS or table backups for prod: more cost and resources with no present need. Users can export their data (`full-backup`). Rejected for now (Risks).
- Cloud KMS for signing: paid resource and extra credential path. Rejected.

## Risks / Trade-offs

- [Moving a device from the local debug-signed build to the Play build deletes its local data] → A full backup is saved and sync is checked before the uninstall (D2). The owner's step in tasks.md 2.5 verifies that the data is back.
- [Assumed bundle metadata paths for profiles and mapping are wrong for the pinned AGP] → The first `verifyReleaseBundle` run against a real bundle confirms them; paths are constants in one place.
- [Owner-sideloaded upload-signed release builds cannot complete MSAL sign-in, because the generated config uses the app signing hash] → Accepted. Sign-in on release is checked with the Play-installed build (internal track); sideloaded release builds are for screens and startup. Both hashes are registered in prod so a later switch is a config change only.
- [Prod has no backups and LRS storage] → Accepted for a closed test. Users can export a full backup. Revisit before production access.
- [Testers' real data and the owner-only deletion identity step] → Account deletion's owner procedure applies to prod too, with production support in `AccountTool` (D14). The weekly check covers both environments. If the owner is away for more than 30 days, the promise is missed; `pending` warns from day 21.
- [Store screenshots change with every UI change and fail verification] → Intended: the listing stays truthful. Re-recording is one CI workflow run.
- [The owner's real data since `workout-logging` lives in dev] → It stays on the devices and reaches prod through the D4 update path; the dev cloud copy is not migrated. Each device must sign out (keep local data) and sign in to prod once; the second device then gets the "use my cloud data" prompt, which is safe when its data had fully synced through dev before the update (the D12 note asks to check "synced" before updating).
- [A later change registers a synced type without a Data safety mapping] → The coverage test over `SyncRegistry` fails `quickCheck` and names it.
- [Fewer than 12 testers stay opted in for 14 days] → Only blocks production access, which is out of scope. The count is tracked per release.
- [Play policy details change (target API, declarations)] → The target API minimum is one constant; declarations are re-checked by the owner when submitting.
- Trade-off: health notice and tip state are per device, so a user with two devices sees them twice. Accepted as the conservative choice.
- Trade-off: a tip counts as shown as soon as it appears, even if the user leaves quickly. Accepted for "shown once"; "Show tips again" recovers it.

## Migration Plan

1. **Code with no keys or prod**: `buildSrc`, versioning, release signing (unsigned without the key), keystore guards, release bundle checks, prod build config placeholders, health notice, tips, store listing and declarations drafts, prod Terraform with mock tests. All local checks pass on unsigned bundles.
2. **Owner approvals**: CI signing (optional; the upload key was approved on 2026-12-31), the answers to P1–P6 and the prod cost estimate, recorded in this design before the matching slices merge. The `authentication` delta and any spec wording that an answer changes follow through `/opsx-update`.
3. **Owner: keys and Play**: create the upload key, create the app, enrol Play App Signing and set up the internal testing track. The agent adds both SHA-1 fingerprints to `infra/identity/env/dev.tfvars` and prepares the dev identity plan; it is applied after the owner's approval and verified with a clean re-plan. After the live account deletion test in dev (D12), the owner uploads `0.1.0` (tag `v0.1.0`) on dev configuration and moves his devices to it (D2).
4. **Prod infrastructure, through the pipeline only** (after step 2):
   1. Configure and verify the protected `prod` environment, with separate permission, before any federation exists.
   2. Create the pipeline's first identity and state storage as decided in P1.
   3. Run the pipeline for the foundation. Verify grants, tenant and a plan without changes. Commit the tenant id by PR, together with the deletion tool's prod definition (D14).
   4. Run it for the app registrations. The owner sets up the prod user flow and checks it with `check-user-flow.ps1`. Commit only verified public configuration into `infra/env/prod.tfvars` and `android/app/auth/prod.properties` by PR, and configure the verified GitHub identifiers with separate authorization.
   The owner approves every run. Established state is preserved; if it is missing, stop for recovery.
5. **Owner: privacy text**; the agent commits it. Then `deploy-prod` for compute and backend, approved by the owner, with the final-privacy smoke.
6. **Owner: release**, only after the live account deletion test has passed (D12): bump the version, build and sign locally, tag, upload to internal, verify on devices, pass the live account deletion test in prod (D14), pass the release performance gate (D15), submit declarations and listing, promote to closed testing, invite testers. Run the deletion procedure for prod weekly from here on.

Rollback: revert the PR. Release builds go back to dev configuration with signing and versioning unchanged, so Play-installed builds sign in to dev again (their fingerprints stay registered there). Prod resources are removed through the pipeline, after users are told; the prod tenant and state storage have `prevent_destroy`. Uploaded Play releases can be halted in Play Console.

## Open Questions

- **Upload key: APPROVED** by the owner on 2026-12-31 (owner-local storage as in D2).
- **Owner decision PENDING**: CI signing with GitHub `release` environment secrets (D2, optional; not built without approval).
- **Owner approval PENDING**: the prod cost estimate (Cost), after P3 and P5.
- **Prod pipeline, owner decisions PENDING.** Slice 5's live tasks wait for them; offline work does not, except where noted in tasks.md.
  - **P1. How do the pipeline's first identity and state storage come to exist?** The pipeline cannot create the identity it signs in with. The approved rule has no exception for this today. *Recommended:* a single, named exception. In one separately approved step under the owner's sign-in, create only `rg-denz-prod-swc`, the pipeline's foundation identity, its federation to the protected environment and its role assignments. The first pipeline run creates its own state storage, moves its state there and adopts these resources with `import` blocks. The owner never gets a data role on that storage.
  - **P2. Which rights, on which identity?** *Recommended:* a separate foundation identity, bound to its own GitHub environment `prod-foundation` with the same protections as `prod`, so an ordinary backend deployment never carries the right to grant access. Its rights: Contributor and User Access Administrator (needed for custom roles), both only on `rg-denz-prod-swc`, and data access to the foundation state only. Nothing at subscription scope. One identity for everything is simpler but gives every deployment those rights.
  - **P3. How do the prod tenant and its app registrations fit the pipeline?** Creating a tenant makes the creator its Global Administrator. For the older B2C tenants, a Microsoft Q&A answer says that a managed identity cannot create one; for external tenants this is not confirmed. To manage app registrations, the pipeline needs an identity inside the prod tenant. External tenants support federated credentials on app registrations (Learn), but app-only sign-in there is the M2M add-on, billed per transaction, and it is not confirmed whether calls to Microsoft Graph count. *Recommended:* the owner creates the tenant and one secretless pipeline app registration in it by hand, once; the pipeline adopts the tenant with an `import` block and applies all Denz app registrations. First run a small test in the dev tenant to confirm that this works and what it costs, and ask again if it is not free. This is a second named exception.
  - **P4. What does the owner see before approving?** GitHub asks for approval before the job starts, so a plan made inside the job comes too late. That matters now that runs can change access rights. *Recommended:* a read-only plan job on `main` shows the redacted summary first. After approval, the apply job plans again and stops if the changes differ. A plan that would delete or replace state storage, data storage or the tenant is always refused. The plan job needs its own read-only federation.
  - **P5. Instance memory.** This design assumed 512 MB; dev runs 2048 MB. *Recommended:* 2048 MB, the same as dev. Usage becomes about 48,000 GB-s a month, still inside the free grant of 100,000 GB-s, and about $1.26 without the grant, which is above the $1 ceiling in Cost.
  - **P6. How does the owner get access for an emergency restore of prod state?** *Recommended:* a temporary data role on the state storage, approved for one restore and removed afterwards, with a pipeline plan without changes as the final check.
- **P7. Who runs the deletion tool in prod? DECIDED** (owner, 2026-12-25: "agents should be able to run it with my approval"): dev's rule applies, with a yes that names prod; `request` stays owner-only (D14). The recommendation was owner-only, because an agent session then uses an administrator sign-in over real customers. D14 limits how long and for what.
- Final privacy policy text and developer name: owner-provided before the first prod deployment.
- Privacy contact email: still not provided (blocks account-deletion's apply and therefore prod).
- Assumed values the owner may change without spec changes: the root name `infra/prod-foundation`, the state account name `stdenzstateprodswc`, closed-test countries (Denmark), target audience 18+, the first closed testing version (`0.2.0`), the health notice wording, the tip wordings, screenshot sizes and screens, the placeholder icon in the listing. The prod tenant name `ciamdenzprodeu` is also assumed, but the `cloud-infrastructure` delta names it, so a change there needs a spec edit.
- Whether Android vitals data needs to be declared in Data safety: assumed not; the owner re-checks Play's guidance when submitting.

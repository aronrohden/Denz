# Proposal

## Why

By this point Denz has every planned feature, and the owner has used it on the Play internal testing track since `workout-logging`. It is not ready for testers outside the owner's own devices. Real testers mean real personal and health-related data, so the app needs a production environment separate from dev, a release build signed for Google Play and pointing at that environment, the policy declarations Google Play requires before a closed test (privacy policy, Data safety, Health apps declaration, account deletion), a health disclaimer, a store listing, and proof that the build testers get is as fast as the one that was measured. Testers who did not build the app also need light guidance to find the advanced features. Without this change, the app cannot move from the internal track to a closed test, and any tester data would land in the dev environment.

## What Changes

- **Release signing for Google Play (confirmed and kept)**: `workout-logging` already enrolled the app in Play App Signing (Google holds the app signing key) and introduced the owner-held upload key that signs uploaded bundles, with guards so release builds can never be signed with the shared debug key. This change keeps that setup unchanged (no new key, no rotation) and adds what the closed test needs: the upload and app signing fingerprints in the prod sign-in registration and the remaining release checks. The upload key's key-material approval is still **PENDING**. Whether CI may sign with the key is a separate owner decision (**PENDING**).
- **Versioning (confirmed and kept)**: the version scheme from `workout-logging` (version name MAJOR.MINOR.PATCH starting at 0.1.0, version code 1000, increasing, tagged to its source) stays as it is. The first closed testing release is a version bump.
- **Production environment**: a prod cloud environment with the same shape as dev (backend, storage, sign-in tenant, app registrations, public privacy and deletion pages). All of it, including access rights, state storage and app registrations, changes only through a pipeline that runs from `main` after the owner's approval. Nobody applies production from a PC. This change builds that pipeline, its identity and its own state storage, where the owner's normal sign-in has no data role. Release builds point at prod. Debug and test builds keep pointing at dev. The prod running cost is estimated and needs owner approval (**PENDING**; only the dev cost is approved).
- **Release build verified**: the release bundle is optimised and shrunk, ships the startup profiles, carries no debug or test code or flags, contains no crash-reporting, analytics or advertising SDK, and its startup and frame-timing targets are re-verified on the reference device.
- **Crash data from Google Play only**: crashes and ANRs are read from Play Console's built-in vitals. Stack traces are readable there because the bundle carries the mapping data. Nothing is added to the app for crash reporting.
- **Health disclaimer**: on first use the app shows a short "Denz is not medical advice" notice that does not block anything but stays until the user acknowledges it once. The disclaimer is also always available in Settings > About and in the store description.
- **Privacy policy everywhere it is required**: the in-app privacy link (from `account-deletion`) and the store listing both point at the prod privacy page. The owner's final privacy policy text replaces the draft before the closed test.
- **Google Play declarations drafted for the owner**: Data safety answers (email address, display name, user id, fitness and health data including body measurements; collected only when signed in; encrypted in transit; not shared; deletion available in-app and on the web), the Health apps declaration (Activity and Fitness), content rating, target audience, ads, and app access. The agent drafts them; the owner reviews and submits them in Play Console.
- **Store listing**: app name, short and full description, app icon, feature graphic, and phone and tablet screenshots taken from the app's real screens with sample data. Drafted by the agent, reviewed by the owner.
- **Closed testing**: builds move from the internal track to a closed testing track for invited testers, with a feedback channel. Google's rule for new personal developer accounts (at least 12 testers opted in for 14 continuous days before production access can be requested) is recorded so the closed test can satisfy it later.
- **One-time tips**: short contextual tips for advanced features (for example "Tip: tap a set to customise it"). Each tip is shown once, can be dismissed, never blocks, and at most one appears per screen visit. Tips can be reset from Settings.

### Non-goals

- Public production launch: applying for production access, open testing, marketing, pre-registration, staged rollouts and release notes for the public.
- Ads, in-app purchases, subscriptions, and any analytics, attribution or third-party crash-reporting SDK.
- An onboarding wizard or tutorial screens (FUTURE). Tips are inline hints only.
- The professional icon pack and a professionally designed app icon. The listing uses the current launcher icon (assumed).
- Translations of the app or the store listing (English only).
- Automated upload to Google Play from CI. The owner uploads bundles in Play Console.
- Health Connect, Wear OS and everything else on the brief's FUTURE list.
- Final legal wording of the privacy policy. The owner provides it. This change only requires it before the closed test.
- Changes to how sync, sign-in or account deletion behave. Prod reuses them unchanged.

## Capabilities

### New Capabilities
- `release-readiness`: release signing and Play App Signing, versioning, the release build's configuration and verification (optimisation, startup profiles, no debug or test code, no third-party crash/analytics/ads SDKs, prod endpoints), the prod environment as a release target, the health disclaimer and its acknowledgement, privacy policy links for release, the Google Play declarations content, store listing assets, crash data through Play vitals, and the closed testing release path.
- `onboarding-tips`: one-time contextual tips for advanced features: when a tip may appear, how it is dismissed, the one-tip-per-screen-visit limit, never blocking, accessibility, and resetting tips.

### Modified Capabilities
- `cloud-infrastructure`: a production environment exists next to dev, the pipeline that changes it, its separate state storage, and the name of the production customer tenant.
- `authentication`: its rules for tenant and identity changes describe local applies under the owner's sign-in, which stays true for dev only. The delta is written once the owner has decided how the production tenant and its app registrations are set up (design.md, Open Questions P3).

Behaviour owned by other changes (`app-shell`, `local-user-settings`, `sign-in`, `account-deletion`, `azure-foundation`, `home-current`, `program-editor`) is referenced by name, not modified.

## Impact

- **Code**: Android release build configuration (prod configuration and release bundle checks, on top of the signing and versioning kept from `workout-logging`), the health disclaimer and the tips in the app, the store listing source files, the prod infrastructure definitions, and one prod pipeline for infrastructure and backend. No new backend endpoints.
- **CI / repo**: the release bundle is built and verified on every PR inside the existing Android checks. A prod plan joins the infrastructure plan. A manually started, owner-approved prod pipeline is added. It applies infrastructure, access rights and app registrations and deploys the backend. A CI signing workflow is added only if the owner approves storing the upload key as a GitHub secret.
- **Dependencies**: none new expected. Any library the design needs beyond the binding stack is flagged for owner approval.
- **Dependencies on other changes**: requires `app-shell` (release build, optimisation, startup profiles, benchmarks), `local-user-settings` (Settings > About, device preferences), `azure-foundation` (environment shape for prod), `fast-dev-infra-apply` (production changes only through a pipeline), `sign-in` (external tenant and app registrations, signing certificate hashes), `account-deletion` (privacy and deletion pages, privacy link, contact email), `sync` (prod data path, and its register of synced data types for the Data safety check), `workout-logging` (internal testing track, Play App Signing, upload key, versioning and release build logic, all kept), `home-current` (Home's Current view hosting the health notice and the Home tip), `body-metrics` (the health data it records for the Data safety and Health apps declarations), `program-editor` and other feature screens hosting tips. It is the last change in the plan.
- **Offline behaviour**: no impact on offline use. The disclaimer, its acknowledgement and the tips work fully offline and signed out. Only store and cloud operations need network.
- **Sync**: no behaviour change. Release builds sync with the prod environment instead of dev. Dev data is not migrated to prod. An internal-track install that was signed in to dev keeps its local data after the update and reaches prod through the existing sign-out and sign-in flow, which uploads it to the new prod account (assumed). Disclaimer acknowledgement and tip state stay on the device and are not synced (assumed).
- **Performance**: no new work on app start beyond reading two small device preferences already loaded with the others. The release build's startup and frame-timing targets are re-verified on the reference device.
- **Security**: no new key material. The upload key introduced by `workout-logging` is kept, and its key-material approval is still **PENDING**. Optional CI signing would add it as a GitHub secret and needs a separate approval (**PENDING**). Prod is a second environment with real personal and health data, with the same secretless posture as dev and without the shared debug key's hash. The prod pipeline can grant access rights, so its identity is a new high-value target; its rights are an open owner decision (design.md, Open Questions). The release build is checked for debug flags and test code.
- **Cost**: a prod Azure environment with a small running cost (estimate in design, owner approval **PENDING**). The Google Play developer account ($25 one-time) is already approved.
- **Owner hands-on work**: approve the upload key handling (if not already approved for `workout-logging`), decide on CI signing and approve the prod cost; confirm the existing upload key and Play App Signing; decide the open questions about the prod pipeline (design.md, Open Questions); approve each run of the prod pipeline in GitHub; set up the prod sign-in user flow; provide the final privacy policy text; review and submit the Play declarations and the store listing; set up the closed testing track and invite testers; verify the Play-installed build on the S26 Ultra and the Tab S9.

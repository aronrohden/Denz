# Proposal

## Why

Denz has no app yet. All 20 later feature changes need the same things: an installable Android app with a branded look, top-level navigation, the way screens place actions and explain icons, region-aware number and date handling, and an automated test and performance harness that agents can run before every PR. If each feature invents these, the app ends up inconsistent, slow and untested. This first change sets those conventions once, so later changes copy them and the owner can judge the app's feel (navigation, transitions, tablet layout, system bars) before any real feature exists.

## What Changes

- An installable Denz app ("Denz", `dk.rohden.denz`) that opens from the launcher straight into Home. The splash screen hands over to content with no blank or white frame.
- Three top-level destinations, **Home**, **Plan** and **Profile**, each with a placeholder screen. Phones show a bottom navigation bar. Tablets and other expanded-width windows show a navigation rail. Switching destinations keeps each destination's state.
- **Settings** opens from a gear icon in Profile's top app bar. It is an empty placeholder screen with back navigation. Later changes fill it.
- Content never draws under the status bar or the navigation bar, with both 3-button and gesture navigation. Bars may hide while the user scrolls down and come back at once when the user scrolls up or interacts.
- One shared motion system: short fade/slide transitions between screens, and predictive back with a preview of the destination.
- The Denz theme from branding.md: light and dark schemes follow the system setting, dynamic colour is off, brand fonts with a bundled offline fallback, the brand shapes, and the fitness meaning colours (progress, personal record, goal achieved, missed).
- Shared UI patterns that every later screen reuses:
  - **Pinned actions**: primary actions sit in a bottom thumb-zone bar that never scrolls away. Secondary and rare actions sit in the top app bar and its overflow menu.
  - **Icon detail levels**: inline icon/pill (level 1), tap for a rich tooltip or bottom sheet with a short reason and actions (level 2), long-press for a plain tooltip with the icon's name. Every icon and pill has a TalkBack description.
  - **Undo snackbar** in place of "are you sure?" dialogs.
  - **Swappable icon set**: Material Symbols icons stored as app resources, so a professional icon pack can replace them later without touching screens.
- Regional formatting and input parsing: numbers, decimals, dates, times (12/24 h) and first day of week follow the system region. Decimal input accepts the region's separator. A region-neutral form is available for later export. Behaviour is verified for da-DK and en-US.
- All user-facing text lives in string resources (English only for now).
- An accessibility baseline checked automatically: TalkBack labels, touch targets of at least 48 dp, layouts that hold from 85% to 200% font scale, status never shown by colour alone, and brand contrast ratios.
- A performance baseline with measured targets for cold start and frame timing, plus startup optimisation profiles shipped in release builds.
- A developer and CI harness: a single fast local check command, CI jobs that become required checks on `main`, an end-to-end smoke flow, and architecture-boundary rules that later features must follow. AGENTS.md records the newly installed toolchains (Android SDK/adb, Maestro) and the fast-loop commands. testing.md and branch protection list the required checks as they come into existence.

### Non-goals

- Any real feature content on Home, Plan, Profile or Settings: no local user, settings sections, programs, exercises, workouts, sync, sign-in or charts. Each later change adds these.
- Any data storage, network access by the app, background work, notifications or Azure resources. The app does not declare the `INTERNET` permission; downloadable fonts are fetched by the Google Play services font provider, not by the app. The change that first calls a backend (`sync` or `sign-in`) adds the permission.
- Plan's sub-tabs (Calendar | Programs | Exercises | Gyms), the Home Current/Progress toggle, the mini workout bar and workout focus mode. Their own changes define these.
- A user-selectable theme. The theme setting (System | Light | Dark) comes in `local-user-settings`. This change always follows the system.
- Languages other than English. Text is ready for translation, but nothing is translated.
- The professional icon pack. Only the swap point is prepared.
- Release signing, Play Store listing and the internal testing track. These come in `workout-logging` and `play-readiness`.
- Security scanning tooling and threat review methodology. These are a separate tooling PR, not this change.
- Everything in the brief's FUTURE list (onboarding wizard, home screen widget, Wear OS and so on).

## Capabilities

### New Capabilities
- `app-navigation`: app launch and splash hand-off, the top-level destinations (Home, Plan, Profile) with adaptive bottom bar or rail, Settings entry from Profile, back and predictive-back behaviour, screen transitions, system bar and inset handling, and hide-on-scroll bars.
- `ui-foundation`: Denz theme (colour schemes, typography, shapes, fitness meaning colours), shared interaction patterns (pinned actions, icon detail levels and tooltips, undo snackbar), swappable icon resources, regional formatting and input parsing, string-resource discipline, the accessibility baseline, and performance targets.

### Modified Capabilities
- None. This is the first change and no specs exist yet.

## Impact

- **Code**: creates the Android project under `android/` (single app module, feature packages under `dk.rohden.denz`). No backend or infrastructure code.
- **CI / repo**: adds the Android CI workflow under `.github/workflows/`. Its jobs become required status checks in `main` branch protection. Updates `AGENTS.md` (toolchains, commands) and `docs/foundation/testing.md` (which checks are required now).
- **Dependencies**: only the project's binding stack and first-party Jetpack/AndroidX libraries, plus the test and quality tools named in testing.md. Any other dependency is flagged for owner approval in design.md.
- **Dependencies on other changes**: none. This is the first change. Every later change depends on it and reuses its conventions.
- **Offline behaviour**: the app works fully offline. Font downloads by the font provider are optional; bundled copies render immediately when the provider or network is unavailable. Nothing in this change needs network.
- **Sync**: no impact. No data is stored or synced.
- **Performance**: sets the baseline every later change must hold. Cold start, frame timing and startup profiles are measured, and no main-thread I/O is enforced by architecture rules and debug checks.
- **Security**: small surface. No accounts, secrets, network access by the app or stored user data. The app declares no `INTERNET` permission and requests no runtime permissions, and CI uses no repository secrets.
- **Cost**: no Azure or paid-service cost. CI runs on GitHub-hosted runners.
- **Owner hands-on checkpoint**: after this change is applied, the owner installs the app on the S26 Ultra and the Tab S9 and judges navigation feel, transitions, predictive back, the tablet rail, and system bar handling with 3-button and gesture navigation before `local-user-settings` starts.

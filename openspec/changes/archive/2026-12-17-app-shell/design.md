# Design

## Context

The repository has no Android, backend or infrastructure code yet. Only `docs/foundation/*`, OpenSpec config and agent tooling exist. See proposal.md (Why) for motivation, and `specs/app-navigation` and `specs/ui-foundation` for the required behaviour. Constraints that shape this design:

- **Binding stack** (tech-stack.md): Kotlin, Jetpack Compose, Material 3, a single `:app` module with feature packages, Gradle Kotlin DSL with a version catalog, JDK 21, compileSdk/targetSdk 37, minSdk 31, Baseline Profiles + R8, Compose stability reports, StrictMode in debug.
- **Harness** (testing.md): Spotless/ktlint, Detekt + compose-rules, Lint, Konsist, JUnit 4/Turbine/AssertK, Robolectric, Roborazzi (light/dark, phone/tablet, a11y), Kover, Maestro, Macrobenchmark. Branch protection is already on, and required checks are added as they come into existence.
- **Branding** (branding.md): exact colour roles, Fraunces/Inter via downloadable Google Fonts with bundled fallback, the brand shape scale, dynamic colour off.
- **Environment**: development runs on Windows with PowerShell 5.1. CI runs on GitHub-hosted Linux runners. The repo is public (checked with `gh repo view`), so standard runners are free. The Android SDK and adb are installed locally, with install notes already in AGENTS.md; task 1.1 verifies them. Maestro is not installed locally yet.
- **This change sets conventions**. All 20 later changes copy the patterns defined here: package layout, UiState shape, shared components, test types and local commands. Choices therefore favour obvious, well-documented first-party patterns over clever ones.

## Goals / Non-Goals

**Goals:**
- One place for each cross-cutting concern: theme, motion, insets, the scaffold with pinned actions, tooltips and pills, undo, icons, regional formatting. A later feature screen only composes these and never re-implements them.
- One fast local command (`quickCheck`) that runs every JVM-side check in CI's required set. An agent gets a green or red result in minutes without an emulator.
- Architecture rules (Konsist) that make the layering and conventions machine-checked from the first commit.
- Measured performance from day one: startup and frame-timing benchmarks, a committed baseline profile, and StrictMode on the smoke journey.

**Non-Goals:**
- No dependency injection framework yet. Hilt is part of the binding stack but has nothing to inject in this change. It is introduced by `local-user-settings`, the first change with real dependencies such as Room and DataStore (assumed). ViewModels here have no constructor dependencies and use the default factory.
- No Room, DataStore, WorkManager, networking or Clock abstraction. Formatting takes an explicit instant and zone.
- No extra Gradle modules beyond the benchmark test module that Macrobenchmark requires. No `build-logic` convention plugins: with one app module, shared build logic would be a speculative layer.
- No Navigation 3, no navigation drawer, and no deep links. No destination needs them yet.
- No Firebase Test Lab or physical-device farm in CI.
- No user-selectable theme. The theme follows the system until `local-user-settings`.

## Decisions

### D1. Gradle project shape

- `android/` is the Gradle root. It contains `settings.gradle.kts`, the root `build.gradle.kts`, `gradle.properties`, `gradle/libs.versions.toml`, the Gradle wrapper and `config/detekt/detekt.yml`. The CI workflows and AGENTS.md treat `android/` as the working directory.
- Modules:
  - `:app` is the application module, applicationId and namespace `dk.rohden.denz`.
  - `:benchmark` is a `com.android.test` module targeting `:app`. It holds the baseline-profile generator and the macrobenchmarks. Macrobenchmark and baseline-profile generation must run from a separate test module, so this module has a measured tooling need and is not a speculative boundary.
- SDK levels: compileSdk 37, targetSdk 37, minSdk 31. Java and Kotlin compile with a JDK 21 toolchain (local Microsoft OpenJDK 21; CI `actions/setup-java` with the `microsoft` distribution for parity).
- Plugins: the Android Gradle Plugin version that supports compileSdk 37, with its built-in Kotlin support. The Kotlin Compose compiler plugin and the kotlinx.serialization plugin (for type-safe routes). AndroidX `baselineprofile`, Spotless, Detekt, Kover and Roborazzi.
- Build types:
  - `debug` has StrictMode policies, the Compose UI test manifest and debuggable flags.
  - `release` has R8 (full mode, the AGP default), resource shrinking and the baseline profile and startup profile applied. Until `play-readiness` defines real signing, it is signed with the debug keystore (assumed), so the owner and benchmarks can install a release-optimised build without secrets.
  - The `baselineprofile` plugin adds its own `benchmarkRelease` and `nonMinifiedRelease` variants.
- `gradle.properties`: configuration cache, build cache, parallel execution, and a JVM heap large enough for R8 and Robolectric. Non-transitive R classes stay at the AGP default.
- Versions: the latest stable version of each library and plugin at apply time, pinned in the catalog. No dynamic (`+`) versions and no snapshot repositories. Compose library versions come from the newest stable Compose BOM whose artifacts' AAR metadata is satisfied by compileSdk 37 (a compatibility constraint on which stable release is picked, not a pre-release exception). Floors that the design relies on: Material 3 with tooltips and the adaptive navigation suite's show/hide state, and Navigation Compose 2.9+ with type-safe routes and predictive-back-aware transitions.
- One named exception to "latest stable": Detekt is pinned to the exact pre-release `2.0.0-alpha.8` (plugin id `dev.detekt`), with the compose-rules release built for the Detekt 2.0 line. The only stable Detekt, 1.23.8, is built on Kotlin 2.0 and does not support the Kotlin 2.5 compiler this project uses; Detekt 2.0 is the K2-based line. The pin moves to `2.0.0` stable when it ships. No other pre-release is allowed without the same kind of recorded exception.

Alternatives considered: a `build-logic` included build with convention plugins was rejected, because one app module makes it pure overhead and it can be added when a second Android module appears. Gradle Managed Devices for all emulator work was rejected for the PR job in favour of `reactivecircus/android-emulator-runner`, which testing.md names and which allows switching between 3-button and gesture navigation. GMD is still allowed inside `:benchmark` for local profile generation.

### D2. Dependencies and lean-architecture justification

Every dependency traces to a requirement or to the harness in testing.md. Approval status:

| Dependency | Scope | Why it is needed | Status |
|---|---|---|---|
| AndroidX core-ktx (incl. `LocalePreferences`) | app | platform helpers; user's first-day-of-week preference | Platform (Jetpack) |
| AndroidX activity-compose | app | edge-to-edge, predictive back dispatch | Platform |
| AndroidX lifecycle runtime/viewmodel compose | app | ViewModel + `StateFlow` collection with lifecycle | Platform |
| Compose BOM: ui, foundation, material3, ui-tooling-preview | app | UI toolkit (binding stack) | Platform |
| material3-adaptive + adaptive-navigation-suite | app | window size info, bar/rail switching, hide/show | Platform (listed in brief) |
| ui-text-google-fonts | app | downloadable Fraunces/Inter (branding.md) | Platform |
| Navigation Compose | app | destinations, back stacks, transitions | Platform |
| profileinstaller | app | installs baseline profile on sideloaded/non-Play installs | Platform |
| kotlinx.serialization (plugin + json runtime) | app | type-safe navigation route classes | Approved (brief) |
| Macrobenchmark, UiAutomator, baselineprofile plugin | `:benchmark` | startup/frame benchmarks, profile generation | Platform |
| JUnit 4, kotlinx-coroutines-test, Turbine, AssertK | test | unit tests | Approved (testing.md) |
| Robolectric, compose-ui-test(-junit4/-manifest), navigation-testing, androidx.test ext | test | JVM Compose UI and navigation tests | Approved (testing.md) / Platform |
| Roborazzi (gradle plugin, compose, junit rule, accessibility-check incl. Google ATF) | test | screenshots + automated a11y checks | Approved (testing.md) |
| Konsist | test | architecture rules | Approved (testing.md) |
| Spotless + ktlint, Detekt (2.0 pre-release, see D1) + compose-rules, Kover | build | format, static analysis, coverage floor | Approved (testing.md); Detekt pre-release approved by owner |
| Maestro CLI | CI/local tool | smoke E2E flow | Approved (testing.md) |
| GitHub Actions: `actions/checkout`, `actions/setup-java` (built-in Gradle cache), `actions/upload-artifact`, `reactivecircus/android-emulator-runner` | CI | run checks | GitHub first-party / named in testing.md |
| Material Symbols SVG sources (Apache 2.0), Fraunces + Inter font files (SIL OFL 1.1) | assets | icons and bundled fonts | Approved (brief, branding.md) |

No dependency needs new owner approval. Deliberately not added:
- `material-icons-extended`: it is large, and icons must be swappable resources.
- `kotlinx-collections-immutable`: Compose strong skipping plus `@Immutable` UiState classes are enough.
- `core-splashscreen`: with minSdk 31 the platform splash API covers the need through theme attributes (assumed).
- `gradle/actions/setup-gradle`: `setup-java`'s built-in cache avoids another third-party action.
- MockK: no system edges to mock yet.

The brand tones for colour roles that branding.md does not list are generated once from the Fjord `#606342` seed with Google's Material Color Utilities (the engine behind Material Theme Builder), run temporarily outside the build. The resulting values are committed as constants with a note recording the seed and tool. Nothing is added to the build (assumed).

### D3. Package layout and layering

```
dk.rohden.denz                     DenzApplication, MainActivity (single activity)
dk.rohden.denz.navigation          top-level destinations, routes, NavHost, app navigation scaffold
dk.rohden.denz.designsystem        theme (colour, type, shape, semantic colours, motion), shared components, icon registry
dk.rohden.denz.domain.format       pure-Kotlin regional formatting, input parsing, region-neutral form
dk.rohden.denz.<feature>.ui        screens, ViewModels, UiState     (features now: home, plan, profile, settings)
dk.rohden.denz.<feature>.data      repositories, Room, remote        (none in this change)
```

- `designsystem` and `navigation` are shared app infrastructure, not features. `domain.format` is the first `domain` package. The brief expects the unit and format helpers to be shared by 2+ features (programs, logging, goals, body metrics), and they are pure Kotlin with no Android dependencies.
- Dependency direction: `<feature>.ui` may use `designsystem`, `domain` and its own `<feature>.data`. `navigation` may use feature `ui` entry composables. `designsystem` must not depend on features. `domain` must not depend on Android, AndroidX, Compose or any feature. Konsist enforces these rules (D17).
- Android-side regional inputs (locale, 24-hour setting, first-day-of-week preference, zone) are read in `designsystem` (D13) and passed into pure `domain.format` functions as values.

### D4. Screen state convention

- Each screen with state has one `<Name>ViewModel` in `<feature>.ui`. It exposes a single read-only `uiState: StateFlow<<Name>UiState>` and takes user intents as plain functions. A `<Name>UiState` is an immutable data class with only `val` properties, annotated stable/immutable for Compose.
- One-off UI effects, such as showing an undo snackbar, are modelled as state, for example a pending undo prompt with an id. The ViewModel is told when the prompt is handled. There are no event channels, following Android's "state over events" guidance, so effects survive configuration changes and are testable with Turbine.
- Screen composables come in two parts. A stateful `<Name>Route` collects the ViewModel state with lifecycle awareness. A stateless `<Name>Screen(uiState, callbacks)` is the only part Roborazzi and Compose tests render. Stateless placeholder screens (Plan, Profile, Settings) have no ViewModel.

Alternatives considered: MVI reducers and event channels were rejected as ceremony beyond the "one immutable UiState as StateFlow" rule.

### D5. Theme

- `DenzTheme` wraps `MaterialTheme` and chooses the brand light or dark `ColorScheme` from `isSystemInDarkTheme()`. Exact branding.md values override the seed-generated tones (D2). Dynamic colour functions are never called, which Konsist enforces.
- Fitness meanings (progress fill/track, personal-record gold, goal achieved, missed) live in a small `DenzSemanticColors` set provided through a composition local and reached through `DenzTheme`. Each component that shows one of them also requires an icon and a content description in its signature, so "never colour alone" holds by construction.
- Typography: the M3 type scale is defined with Fraunces for display and headline, and Inter for title, body and label (assumed: title uses Inter). Each family is a font list in this order: the downloadable Google Font first, then the bundled font files (`res/font`, only the weights used) as fallback. A shared text-style helper adds tabular figures (`tnum`) for numeric text.
- Shapes: extraSmall 6, small 10, medium 16, large 24, extraLarge 32 dp. Buttons and chips use the fully rounded M3 shape.
- System bars: `enableEdgeToEdge` with automatic light/dark bar styles driven by the same dark-theme decision, so bar icons stay legible (D8). When the theme setting arrives in `local-user-settings`, that change re-evaluates the bar style from the chosen theme.

### D6. Navigation architecture

- Single activity. Navigation Compose with type-safe `@Serializable` route objects.
- One nested graph per top-level destination (Home graph, Plan graph, Profile graph). Settings is a destination inside the Profile graph. Later screens join the graph of the destination they belong to.
- A `TopLevelDestination` list (route, icon resource, label string resource) is the single source for the navigation items and their order: Home, Plan, Profile.
- Selecting a different top-level item navigates to its graph. It pops up to the Home graph's start with state saved, uses single-top, and restores state. This gives each destination its own back stack and scroll state, deduplicates rapid taps, and makes back from Plan or Profile root land on Home.
- Reselecting the selected item pops that graph back to its root, so Settings is removed when the user reselects Profile.
- Back from Home's root is not intercepted, so the platform back-to-home behaviour and its predictive animation apply.
- Navigation and scroll state are saveable, so they survive configuration changes and process death (restored by the NavController's saved state and saveable lazy-list states).

Alternative considered: Navigation 3 (developer-owned back stack, adaptive scenes) was rejected for now. Navigation Compose has more mature documentation and training coverage for agents, and it supports type-safe routes, multiple back stacks and predictive back. Migrating is possible later if multi-pane needs (for example the program editor's tablet panes) justify it.

### D7. Adaptive bar or rail

- The app-level `DenzNavigationScaffold` wraps the Material 3 adaptive `NavigationSuiteScaffold` around the NavHost. The layout type is computed explicitly from the current window adaptive info: width at or above the 600 dp breakpoint gives a navigation rail, otherwise a navigation bar. This pins the spec's breakpoint instead of relying on library defaults.
- The scaffold sits outside the NavHost, so it persists across screen transitions. Nested screens such as Settings keep it visible with Profile selected. Each screen owns its own top app bar, which therefore animates with the screen.
- Width changes recompute the layout type without recreating the NavHost, so the destination and scroll state are kept.

### D8. Edge-to-edge and insets

- The activity calls `enableEdgeToEdge`. Windows use `adjustResize` behaviour, and the theme's window background is the brand surface colour in both modes, so no white flash appears. In 3-button mode the platform's default translucent navigation-bar contrast scrim stays on (assumed).
- Inset ownership: the navigation scaffold consumes the insets its bar or rail covers (bottom navigation insets for the bar; start and cutout insets for the rail). Each screen's `DenzScaffold` applies the remaining safe-drawing insets (status bar, cutout, IME, and any navigation insets not yet consumed) to its top bar, content, pinned action area and snackbar host. Screens never read raw insets themselves.
- While the bottom bar is hidden on scroll, the navigation insets it consumed pass to the screen, so content and pinned actions are never under the system navigation bar.

### D9. Hide-on-scroll

- The top app bar uses the M3 "enter always" scroll behaviour. Its offset follows the scroll, it reappears on the first reverse scroll, and it snaps to shown or hidden when the scroll settles.
- The bottom navigation bar is driven by a shared nested-scroll observer installed by `DenzScaffold`. It reports scroll direction to the navigation scaffold, which hides the bar through the navigation suite's show/hide state once a downward scroll passes a small threshold, and shows it on any upward scroll, at the top of the content, or when the current destination entry changes. The rail and the pinned action area ignore the observer.
- Tap to show: `DenzScaffold` also watches pointer input on its content area in the initial pass, without consuming it. The content area is the region between the top app bar and the pinned action area; taps on the bars or the pinned action area do not count. A press that ends without moving past touch slop counts as a tap, including a long press. While either bar is hidden or partly hidden, a tap launches an animation of the top app bar's scroll state back to fully shown (height offset to zero, with the small-component motion token from D10) and tells the navigation scaffold to show the bottom bar. The animation starts on the next frame, after the tapped control has handled the same up event in the main pass. Because nothing is consumed, the tapped row, pill or button still performs its own action in the same tap. A drag past touch slop is a scroll and follows the rules above. A tap cancels any pending settle animation, so a tap always ends fully shown.
- When an accessibility service with spoken or switch feedback is enabled (TalkBack, Switch Access), hiding is turned off (assumed). The observer reads this from the platform accessibility manager and updates when services change. If such a service turns on while the bars are hidden, both bars are shown at once, because TalkBack's touch exploration does not deliver raw taps to the tap-to-show handler.
- Content that cannot scroll produces no nested-scroll deltas, so bars stay put.

Trade-off: the bottom bar animates out as a unit after a threshold instead of tracking the finger pixel by pixel. That is the supported behaviour of the navigation suite, and it avoids a custom bar implementation.

### D10. Motion system and predictive back

- `DenzMotion` (in `designsystem`) is the only source of durations and easings, aligned with M3 motion tokens:
  - Forward and back navigation: a shared-axis-style fade with a short horizontal slide, around 250 ms, with emphasised decelerate easing for entering and emphasised accelerate easing for leaving.
  - Top-level switches: a fade-through of around 200 ms with no slide.
  - Small component motion (pills, bars): around 150 ms.
  - Every token stays at or below 300 ms.
- NavHost enter, exit, pop-enter and pop-exit transitions come from `DenzMotion`. In Navigation Compose 2.10 the back gesture uses the separate `predictivePopEnterTransition` and `predictivePopExitTransition` parameters, which `DenzMotion` also defines: the leaving screen scales to 0.9 (`PREDICTIVE_BACK_SCALE`) and slides slightly towards the end with the emphasised accelerate easing, and the revealed screen stays in place with no enter animation. This previews Profile behind Settings, and cancelling the gesture restores Settings. Committing the gesture finishes within the 250 ms navigation token.
- The manifest opts in to the back-invoked callback, so the system back-to-home preview shows from Home's root.
- Compose animations follow the system animator duration scale, so "Remove animations" gives instant transitions without extra code. A test confirms this.

### D11. Launch, splash and launcher entry

- Platform splash (API 31+) is configured purely through the launch theme: brand background (Mist in light, `#1A1D12` in dark) and the app icon. No keep-on-screen condition is set, because Home's first frame needs no asynchronous work. The splash therefore ends at the first frame.
- `DenzApplication.onCreate` does nothing in release builds. In debug builds it installs StrictMode (D21). No startup initialisers are added beyond `profileinstaller`.
- Launcher: an adaptive icon with a monochrome layer (assumed placeholder: a Material Symbols fitness glyph on Fjord) and the label "Denz" from resources. A professional icon arrives later through the same resource names.
- Auto-backup is off in the manifest (`allowBackup=false`, with data-extraction rules that exclude everything) (assumed). This is the conservative default that `full-backup` confirms later. It keeps health data out of third-party backups from the first install.

### D12. Shared components (`designsystem`)

| Component | Responsibility | Used for |
|---|---|---|
| `DenzScaffold` | Screen frame: top app bar slot with scroll behaviour, content with insets, pinned action area, snackbar host above the action area, nested-scroll hookup for hide-on-scroll | every screen |
| `PinnedActionBar` | Bottom thumb-zone area for a screen's primary actions (buttons or FAB-style). Never hides, sits above the IME and the navigation insets, and adds bottom content padding so the last item can scroll fully clear | primary actions |
| `DenzTopAppBar` + `DenzIconButton` + overflow menu | Secondary actions. Every icon-only action takes a label resource that is used both as its content description and as its long-press plain tooltip. Actions beyond the visible slots (assumed: 2) go to the overflow menu with text labels | secondary and rare actions |
| `StatusPill` / `StatusIcon` | Level 1 indicator: icon (+ optional short text), semantic colour, TalkBack description. Tap opens `DetailPopup`; long-press shows a plain tooltip with the name | inline status |
| `DetailPopup` | Level 2: an M3 rich tooltip (title, reason, at most two actions) or, when there are more than two actions or long text, a modal bottom sheet (assumed rule). Dismissed by outside tap or back without triggering an action | pill and icon detail |
| `PillRow` | Lays out indicators and collapses the overflow into one "+N" pill that opens a sheet listing all of them (assumed) | aggregation per row |
| `UndoSnackbar` handling | Shows "<action> · Undo" with long (about 10 s) duration, extended by the platform's accessibility timeout. A new prompt dismisses the current one, which counts as "not undone". The result goes back to the ViewModel by prompt id | undo instead of dialogs |

- Level 3 (full screen) is a normal navigation destination and needs no component.
- Experimental Material 3 APIs (for example tooltips, floating toolbars, navigation suite state if still experimental) may be opted into only inside `designsystem`, which Konsist enforces. That confines API churn to one package. If the M3 Expressive floating toolbar is stable at apply time, `PinnedActionBar` may use it internally (assumed). Its contract stays the same either way.
- All interactive components rely on M3's minimum interactive size (48 dp) and never override it downwards.

### D13. Icons

- Icons are Material Symbols (Rounded style, weight 400, optical size 24, outlined; filled variant for the selected navigation item) (assumed style). They are converted from the official Apache 2.0 SVG sources into Android vector drawables under `res/drawable`, with meaning-based names (for example `ic_nav_home`, `ic_settings`, `ic_status_record`) rather than glyph names.
- A `DenzIcons` registry in `designsystem` maps each meaning to its drawable. It is the only place screens get icons from, so swapping the icon pack means replacing drawable files only.
- The Material Symbols licence notice is kept in the repository next to the sources' attribution, ready for the About screen in `local-user-settings`. Konsist forbids the Compose material-icons packages.

### D14. Regional formatting and input parsing

- **Inputs (Android side, `designsystem`)**: a `RegionalSettings` value holds the locale from the current configuration, the device 24-hour setting, the first day of week (from AndroidX `LocalePreferences`, which honours the Android 14+ regional preference override) and the current zone id. It also holds the localised date and time patterns, resolved through the platform's best-pattern API for the locale and the 12/24-hour skeleton. It is provided through a composition local. It is rebuilt on configuration change and on every activity resume, which catches 24-hour and time-zone changes made in system settings. Building it is cheap pattern lookup, with no I/O.
- **Pure functions (`domain.format`)**:
  - Number display uses the locale's separators and minus sign, a maximum number of fraction digits per value type (default 2) and trimmed trailing zeros.
  - Date and time display uses the supplied patterns and zone. The first-day-of-week answer is a plain value.
  - The decimal input parser returns a valid exact decimal or a typed rejection: empty, too long, malformed, out of range, or too precise. The length check runs first, on the raw input before trimming, against a fixed maximum of 32 characters, so no longer input is ever parsed. It then trims surrounding whitespace. It accepts the locale decimal separator, and also `.` when that separator is `,`. It rejects grouping separators, a second separator, signs the field does not allow, exponents and letters. Range and precision are per-field parameters. Input fields do not cap length themselves (no `maxLength` filter), so typed or pasted input always reaches the parser and gets the "too long" message.
  - The region-neutral form uses a plain dot decimal with no grouping, ISO-8601 dates and instants, and strict parsing. Exact decimals avoid binary floating-point drift in input and the neutral form. Conversion to the canonical storage type is decided by the first change that stores values (assumed).
- Error messages for rejected input are string resources chosen in the UI from the rejection type.

Alternatives considered: the platform's lenient `NumberFormat.parse` was rejected because it accepts partial input such as `1,2abc`. Pure JDK-only patterns were rejected because the JVM does not offer the Android best-pattern API for 12/24-hour skeletons. The Android-specific part is isolated in `RegionalSettings`, and everything else stays pure and JVM-testable.

### D15. Strings and accessibility enforcement

- All user-facing text, content descriptions, tooltip names and snackbar messages are string resources in `values/` (English, default). There are no other locale folders, so other device languages fall back to English. Plurals use quantity strings.
- Enforcement:
  - Android Lint runs with warnings as errors, including hard-coded text and missing translation checks for XML.
  - A Konsist text rule forbids string literals passed as user-facing text, content descriptions or labels in Compose code. Test tags and previews are excluded.
  - Roborazzi accessibility checks (Google ATF) run on every screen and shared-component screenshot test and fail on missing labels, touch targets under 48 dp and insufficient contrast.
- Font scale: the screenshot matrix includes 85% and 200% font scale for every screen and component. UI tests at both endpoints assert that key actions remain reachable without clipping, and accessibility semantics tests verify visual focus order.

### D16. Placeholder screens

- Each destination screen (Home, Plan, Profile, Settings) uses `DenzScaffold` with its title, an icon, and scrollable placeholder rows built from string resources. There are enough rows to exercise hide-on-scroll on a phone.
- The Home placeholder also demonstrates the shared patterns for the owner checkpoint (assumed): sample rows with a `StatusPill` (rich tooltip and sheet variants), a `PinnedActionBar` primary action, top-bar secondary actions with overflow, and swipe or overflow removal of a sample row with an undo snackbar.
- `HomeViewModel` keeps the sample rows in memory only, so a process restart shows them again.
- Every placeholder is visibly labelled as a placeholder and is replaced by the change that owns the destination (`local-user-settings` for Profile and Settings, the plan changes for Plan, `home-current` for Home).

### D17. Test harness for this change

| Area (spec requirement) | Test type | Runs in |
|---|---|---|
| Contrast pairs, motion tokens ≤ 300 ms, formatting/parsing/neutral form (da-DK, en-US, including input longer than 32 characters) | Pure JUnit unit tests (JDK CLDR locale data) | quickCheck |
| `RegionalSettings` resolution (patterns, first day of week incl. override, 24-hour) | Robolectric with locale qualifiers | quickCheck |
| Navigation: order, selection, reselect, rapid taps, back rules, state retention, process-death restore, bar vs rail at width breakpoints, Settings entry | Compose UI tests on Robolectric with the real NavHost (navigation-testing), state-restoration tester, window-size qualifiers | quickCheck |
| Predictive back progress and cancel | Compose UI tests dispatching back-event progress through the activity's back dispatcher | quickCheck |
| Hide-on-scroll, tap-to-show interaction, accessibility-service exception, pinned actions/IME, tooltips, sheets, PillRow, undo behaviour | Compose UI tests on Robolectric (+ Turbine for ViewModel state) | quickCheck |
| Visual theme, shapes, typography, light/dark, phone (411×891 dp, portrait and landscape) / tablet (1280×800 dp), 85% and 200% font, da-DK samples | Roborazzi screenshots + ATF accessibility checks | quickCheck (verify) |
| Focus order follows visual order | Compose accessibility-semantics tests on interactive screens | quickCheck |
| Architecture and conventions | Konsist (D18) | quickCheck |
| Merged release manifest: no `INTERNET`, backup off, only the expected exported components | JVM unit tests of the manifest policy function over fixture manifests and the real merged release manifest, run through `verifyReleaseManifest` (D19) | quickCheck |
| Insets under 3-button and gesture nav, portrait/landscape, cutout; system bar icon contrast; platform date/time patterns on a real Android runtime | Instrumented Compose tests on an emulator | `connectedCheck`, CI `android-device` |
| Launch to Home, top-level journey, Settings and back, airplane-mode launch, StrictMode-clean journey | Maestro smoke flow on the debug build | CI `android-device`, local when Maestro is installed |
| Startup and frame timing, baseline profile | Macrobenchmark + baseline-profile generator (`:benchmark`) | nightly CI, reference device on demand |

- The coverage floor (Kover) is 80% line coverage for `:app` debug unit tests, excluding generated code, previews, `MainActivity` and `DenzApplication` (assumed floor). Later changes may raise it but not lower it without a recorded decision.
- Roborazzi golden images live in `android/app/src/test/screenshots/`. They are recorded on Linux by a manual "record screenshots" CI workflow whose output the agent downloads and commits through a PR, so goldens never depend on the developer's OS (see Risks).

### D18. Konsist rules

| Rule | Purpose |
|---|---|
| All production classes live under `dk.rohden.denz`, in `navigation`, `designsystem`, `domain.*` or `<feature>.ui` / `<feature>.data`. The root package holds only `DenzApplication`, `MainActivity` and the debug-only StrictMode setup (D21) | package layout |
| `domain..` imports no `android.*`, `androidx.*` or Compose, and no feature package | pure business logic |
| `designsystem..` imports no feature package. `<feature>.data` imports no `ui` package. Features do not import other features' `ui` | layer direction |
| Classes named `*ViewModel` live in `..ui`, extend the AndroidX ViewModel, expose one public `StateFlow` named `uiState`, and expose no public mutable flows | UiState convention |
| Classes named `*UiState` are data classes with only `val` properties | immutable state |
| No `runBlocking`, no `java.io.File`/`java.net` use and no hard-coded `Dispatchers.IO` in `ui` packages. Room types are never imported in `ui` | no main-thread I/O, no Room in UI |
| No calls to dynamic colour scheme functions, no colour literals outside `designsystem` theme files, no `androidx.compose.material.icons` imports | branding and swappable icons |
| `@OptIn` for experimental Material 3 only in `designsystem` | contain API churn |
| No user-facing string literals in `Text`, content description or label arguments (previews and test tags excluded) | string resources |

### D19. `quickCheck` aggregate task

A root-level Gradle task `quickCheck` (run as `.\gradlew.bat quickCheck` from `android/`) depends on:
1. `spotlessCheck` (ktlint for Kotlin sources and Gradle Kotlin scripts)
2. `:app:detekt` (with compose-rules, zero tolerated issues, no baseline at start)
3. `:app:lintDebug` (warnings as errors, empty baseline)
4. `:app:verifyRoborazziDebug`, which runs the whole JVM unit test suite (unit, Konsist, Robolectric, Compose UI, screenshots in verify mode with ATF checks)
5. `:app:koverVerifyDebug` (coverage floor)
6. `composeStabilityCheck`, which compares the Compose compiler stability reports from the debug compile against a committed baseline. It fails if any `*UiState` or designsystem parameter type becomes unstable, or if the number of non-skippable named composables rises.
7. A baseline-profile coverage check (a unit test) that asserts the committed profile contains rules for the app's entry points and every top-level screen.
8. `:app:verifyReleaseManifest` (not `checkReleaseManifest`, a name AGP already registers), a lifecycle task in `app/build.gradle.kts` that depends on `testDebugUnitTest` and passes the merged release manifest (manifest merge only, no R8) to the unit tests as a task input. The check is a pure function, `releaseManifestViolations(xml)`, run by JVM unit tests over fixture manifests (one failing case per rule) and over the real merged release manifest. It fails if the manifest declares `INTERNET` or any permission outside a small allowlist, enables `allowBackup` or leaves it unset, enables cleartext traffic, or exports any component other than the launcher activity and the profile installer receiver, which must keep its `DUMP` permission guard. This keeps the Security section's manifest claims machine-checked, with a negative test per rule, when a dependency changes.

Helper commands recorded in AGENTS.md:
- `.\gradlew.bat spotlessApply` (auto-format)
- `.\gradlew.bat recordRoborazziDebug` (local preview only; committed goldens come from CI)
- `.\gradlew.bat connectedCheck` (instrumented tests, needs an emulator or device)
- `maestro test android\maestro` (smoke)
- `.\gradlew.bat :app:generateBaselineProfile` and `.\gradlew.bat :benchmark:connectedBenchmarkReleaseAndroidTest` (performance, device needed)

### D20. CI workflows and required checks

All workflows run on `ubuntu-latest` with `permissions: contents: read` by default, third-party actions pinned to commit SHAs, `concurrency` cancelling superseded runs per ref, and no path filters on required workflows. A path filter would leave required checks pending on PRs that do not touch `android/`.

| Workflow / job | Trigger | Content | Required check |
|---|---|---|---|
| `android.yml` / `android-quick` | pull_request, push to main | `quickCheck`; uploads reports and Roborazzi diff images on failure | Yes |
| `android.yml` / `android-assemble` | pull_request, push to main | assemble debug + release (R8, resource shrinking, baseline profile merged) | Yes |
| `android.yml` / `android-device` | pull_request, push to main | KVM emulator (newest available API image ≥ 35, assumed until an API 37 CI image exists): `connectedCheck` with gesture navigation, insets tests again with 3-button navigation, then the Maestro smoke flow (pinned Maestro version). Uploads Maestro recordings | Yes |
| `android-nightly.yml` / `android-benchmarks` | schedule (nightly) + manual | regenerate the baseline profile, run startup and frame-timing macrobenchmarks, compare medians with the committed `android/benchmark/baseline.json` (trend monitoring, no absolute targets), publish the measurements in the job summary, upload profile and results. When a regression is over the threshold, open or update a GitHub issue (job-scoped `issues: write` with the automatic token) | No (alerting) |
| `android-screenshots-record.yml` | manual | record Roborazzi goldens on Linux and upload them as an artifact | No |

The three required check names (`android-quick`, `android-assemble`, `android-device`) are added to `main` branch protection once each has reported green on the implementing PR, and are listed in testing.md. A refreshed baseline profile from the nightly run is committed through a normal PR.

### D21. StrictMode in debug

- The debug source set installs thread and VM policies detecting disk reads/writes, network, leaked closables and untagged sockets.
- A penalty listener classifies each violation. If any stack frame is from `dk.rohden.denz`, or the violation is network on the main thread, it crashes the app with a message naming the access, so the Maestro smoke flow fails visibly. Other violations from framework or library code are logged, and the allowlist is reviewed when it grows (assumed).
- The classification function is pure and unit-tested. An instrumented test proves that a main-thread file read in app code is reported.

### D22. Maestro smoke flow

- `android/maestro/smoke.yaml` (tagged `smoke`):
  1. Launch with cleared state.
  2. Assert Home is shown.
  3. Select Plan, then Profile, by their labels.
  4. Open Settings by the gear's accessibility label, then go back twice and assert Home.
  5. Relaunch with airplane mode enabled and assert Home, then restore network.
- Elements are selected by visible text or accessibility label, which doubles as a check that labels exist. The full suite (nightly) is the same set until more flows exist.

### D23. Macrobenchmark and baseline profiles

- `:benchmark` contains:
  - A baseline-profile generator journey (cold start, visit each destination, open and close Settings, scroll placeholder lists), with startup-profile output enabled for DEX layout optimisation.
  - A startup benchmark: cold start, at least 10 iterations, time to initial display, with the baseline profile required.
  - A frame-timing benchmark: the navigation and scroll journey with at least 5 iterations, reporting frame duration and overrun percentiles.
- `:app` applies the `baselineprofile` consumer plugin, so release builds embed the committed profile. `profileinstaller` installs it for sideloaded builds, which covers the owner checkpoint.
- Emulator runs set the benchmark library's emulator error suppression. The nightly job has no absolute targets: it compares startup median and frame P99 with the committed baseline (more than 10% worse), which is recorded from a successful nightly run because a local host-GPU emulator is not comparable, publishes all three measurements in the job summary, and raises the regression alert when the comparison fails. The comparison script checks the absolute targets only when run with `--targets`, which is how the reference-device run is checked. Reference-device targets are checked on the S26 Ultra with the local benchmark command at the owner checkpoint and recorded in the PR.

### D24. Developer documentation

- AGENTS.md has install notes for the Android SDK (command-line tools, platform 37, build tools, platform-tools/adb, emulator and system image, `ANDROID_HOME`, git-ignored `local.properties`), added before apply and verified by task 1.1. This change adds the Maestro notes (CLI on PATH, Java 21) and the fast-loop and helper commands from D19, and removes "not yet installed" for Maestro.
- testing.md gets a short "Required checks now" list naming the three CI jobs.

## Performance

- **Main-thread impact**:
  - Startup does no I/O on the main thread. Application `onCreate` is empty in release, there is no DI graph and no initialisers beyond `profileinstaller` (which works off the main thread).
  - The first frame composes the theme, the navigation scaffold and the Home placeholder only.
  - Bundled fallback fonts mean text never waits on a font download, and the downloadable-font request is asynchronous.
  - `RegionalSettings` is a handful of pattern lookups per configuration change or resume. Number and date formatters are created per locale and remembered, not rebuilt per row.
  - The hide-on-scroll observer does only arithmetic per scroll delta.
- **Expected latency**:
  - Cold start: at most 500 ms median on the S26 Ultra (assumed target); the CI emulator is monitored for trend only.
  - Transitions: at most 300 ms by token.
  - Frames: at least 95% within the deadline, P99 at most 50 ms during navigation and scrolling.
  - Input parsing and formatting: well under 1 ms per value.
- **How measured**:
  - Macrobenchmarks nightly with regression alerting at more than 10% against the committed baseline (D20, D23).
  - The reference-device run at the owner checkpoint.
  - The StrictMode-clean Maestro smoke flow on every PR.
  - The Compose stability check and baseline-profile coverage check in `quickCheck` on every PR.
  - Konsist bans on blocking calls in UI packages.

## Security

- **Secretless**: confirmed. The app has no accounts, tokens, keys, network access or backend calls in this change. Downloadable fonts are fetched by the Play services font provider in its own process; the app only queries the provider and sends no user data. CI uses no repository secrets. The nightly job's issue creation uses the automatic, job-scoped `GITHUB_TOKEN` with `issues: write` only on that job. Workflows use `pull_request` (not `pull_request_target`), so fork PRs never get write tokens. Release signing uses the debug keystore until `play-readiness`, so no signing secret exists yet. No secret or key exceptions are requested.
- **Assets**: there is no user data in this change. Placeholder data is in memory only. Auto-backup is disabled from the first install (D11). Build integrity relies on versions pinned in the catalog (no dynamic versions), actions pinned by SHA, and a pinned Maestro version.
- **Trust boundaries**:
  - (1) The device's Google Play services font provider. Downloadable fonts are verified against the provider's signing certificates declared in resources, and the bundled fonts cover any failure.
  - (2) The system region, settings and accessibility state read by the app, treated as untrusted configuration input.
  - (3) GitHub Actions runners and third-party actions (pinned).
- **Untrusted inputs**: numeric text entry is parsed strictly with a length cap, no exponents and bounded range and precision (D14). Locale and pattern data come from the platform and are only used for formatting.
- **Attack surface**:
  - Exported components: only the launcher activity, plus the library-provided profile installer receiver guarded by the platform `DUMP` permission.
  - The app requests no runtime permissions and does not declare `INTERNET`. Font downloads happen in the Play services font provider, outside the app. The change that first calls a backend adds the permission and its own threat review. A check on the merged release manifest (`verifyReleaseManifest`, D19) fails if any dependency adds `INTERNET` transitively.
  - Cleartext traffic stays disabled (platform default).
  - Release builds are minified. Debug-only StrictMode is not shipped.
- The separate security-methodology tooling PR (step 0) adds threat review and CI scanning. This design adds nothing that conflicts with it.

## Cost

No cost impact. No Azure resource or paid service is added. CI uses GitHub-hosted standard Linux runners, which are free for public repositories (the repository is public). Pricing source: https://docs.github.com/billing/managing-billing-for-github-actions/about-billing-for-github-actions. Cheaper alternatives are not applicable. A paid device farm (for example Firebase Test Lab) was deliberately not used. Reference-device numbers come from the owner's own S26 Ultra.

## Risks / Trade-offs

- [Robolectric screenshot rendering differs between Windows and Linux, so local `verifyRoborazziDebug` fails while CI passes] → Goldens are recorded only on Linux by the record workflow. Robolectric native graphics keeps differences small. If differences still appear locally, a small change threshold is configured for local runs only (assumed) and CI stays strict.
- [Emulator benchmark noise causes false regression alerts] → Medians of at least 10 iterations, a fixed emulator image and device profile, and alerts that open an issue rather than block merges. Absolute targets are verified on the reference device only; the nightly emulator monitors trends.
- [CI emulator numbers are far from a phone's] → The first nightly measured 2097 ms startup and 254 ms frame P99 on the headless software-rendered emulator, so absolute CI targets were dropped. The nightly monitors deterioration against a CI-recorded baseline, and the owner decides on further action from its reports.
- [Experimental Material 3 APIs (tooltips, navigation suite state, floating toolbar) change between releases] → Opt-in is confined to `designsystem` by Konsist, and the component contracts stay stable.
- [The navigation suite's show/hide API is missing or experimental in the pinned version] → `DenzNavigationScaffold` falls back to animating the bottom bar's visibility itself behind the same contract. Tests target behaviour, not the library API.
- [The downloadable-font swap after first composition causes a relayout or visible flash] → The bundled files are the same font versions as the downloadable ones, so the swap is metric-identical. The startup benchmark covers the first frame. See Open Questions.
- [JDK CLDR locale data used in JVM tests differs from Android ICU data on device] → A small instrumented test checks the da-DK and en-US outputs on a real Android runtime.
- [No API 37 emulator image is available for CI yet] → The newest available image (≥ 35) runs in CI. The S26 Ultra on Android 17 is checked at the owner checkpoint.
- [CodeQL's Kotlin extractor does not support the pinned Kotlin 2.5 (it supports versions below 2.4.30), so `java-kotlin` cannot be scanned by CodeQL] → Compensating checks are Detekt, Lint, Trivy, dependency-review and the independent security review. `java-kotlin` is enabled, with a Gradle build step, once CodeQL supports the pinned Kotlin. The first attempt failed with `Kotlin version 2.5.0 is too recent` in `codeql (java-kotlin)`.
- [Detekt or compose-rules lag behind the Kotlin version] → Detekt runs without type resolution and the versions are pinned. Detekt uses the 2.0 pre-release line (D1) because the stable 1.23 line does not support Kotlin 2.5. A pre-release may change rule names or config keys between alphas, so upgrades are deliberate pin bumps that keep `detekt.yml` valid, never a disabled check. If they become incompatible, the agent reports it rather than disabling the check.
- [The Konsist text rule for string literals gives false positives] → Narrow argument targets (`Text`, content description, label), with test tags and previews excluded.
- [Revealing the bars on a tap shifts content by the top bar's height while a tapped pill opens its tooltip] → The tap's own action is delivered on pointer up before the reveal animation starts, and tooltips and sheets are anchored to the pill's current bounds, so they follow the shift. Accepted for the simpler "any tap reveals" rule.
- [Disabling hide-on-scroll for every spoken or switch accessibility service also affects users of other accessibility-based apps] → Accepted. Bars simply stay visible, which is the safe direction.
- [Required checks are renamed by a later change, which blocks merges] → Job names are fixed in D20. Renaming requires updating branch protection in the same PR.
- [A newer stable Compose BOM may require a compile SDK beyond 37] → Pin the newest stable BOM whose AAR metadata is satisfied by compileSdk 37; do not raise compileSdk for this change.
- Trade-off: deferring Hilt means later changes add it to a working app. This is accepted because it keeps this change lean and `local-user-settings` has the first real injection need.

## Migration Plan

Greenfield, so there is nothing to migrate. Rollout:
1. The implementing PR adds `android/` and the workflows. The three Android jobs run on the PR.
2. Once each job has reported green, its name is added to `main` branch protection's required checks and testing.md is updated in the same PR.
3. The PR merges with all checks green.
4. Owner checkpoint: the owner installs the release-optimised build on the S26 Ultra and the Tab S9 (sideload with adb, using the AGENTS.md commands) and checks navigation feel, transitions, predictive back, the tablet rail, and system bars with 3-button and gesture navigation. The reference-device benchmark numbers are recorded in the PR.

Rollback: revert the PR and remove the three required check names from branch protection. No data or cloud state is involved.

## Open Questions

- Fonts: branding.md asks for downloadable fonts with a bundled fallback. Because the fallback must be bundled anyway, bundling only (no downloadable fonts) would be simpler and avoid any font swap. This change follows branding.md. The owner can choose bundle-only later without changing the specs.
- Placeholder launcher icon and the seed-generated tones for colour roles branding.md does not list: the owner reviews both at the checkpoint through screenshots. A professional icon replaces the placeholder later through the same resource names.
- Decimal input in comma regions: a dot is always read as the decimal separator (assumed), so a Danish user typing "10.000" meaning ten thousand gets 10. The owner may prefer rejecting a dot followed by exactly three digits as ambiguous. Changing this touches only the parser rule and its spec scenario.

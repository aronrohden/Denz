# Tasks

## 1. Denz builds, installs and launches into a Home placeholder, and the fast check loop is green locally and in CI

- [ ] 1.1 Install the Android SDK (command-line tools, platform 37, build tools, platform-tools/adb, emulator and a system image) and record the install steps, `ANDROID_HOME` and `local.properties` notes in `AGENTS.md`, replacing "not yet installed" for Android SDK/adb; verify `adb version` and an SDK-backed Gradle sync succeed as documented
- [ ] 1.2 Create the Gradle project under `android/` per design D1/D2 (`:app` with applicationId `dk.rohden.denz`, Kotlin DSL, version catalog `gradle/libs.versions.toml` with pinned versions, JDK 21 toolchain, compileSdk/targetSdk 37, minSdk 31, debug and R8-minified release build types, release signed with the debug keystore, auto-backup disabled) and verify debug and release both assemble
- [ ] 1.3 Deliver the Launch requirement (`app-navigation`): single activity, platform splash themed for light and dark with the launcher icon, no blank frame before Home, launcher entry "Denz" with an adaptive placeholder icon and a monochrome layer, and Home placeholder titled from string resources. Driven first by Robolectric/Compose tests for the launcher, cold-start and no-network launch scenarios, with the first Roborazzi screenshot of Home. The bundled-font part of the offline launch is completed in 2.2 and the warm start to the last destination in 3.4
- [ ] 1.4 Add the `quickCheck` aggregate task per design D19 (Spotless/ktlint, Detekt + compose-rules, Lint as errors, the unit test suite run through Roborazzi verify, Kover floor) and verify that a deliberate format, Detekt, Lint or test failure each makes `quickCheck` fail
- [ ] 1.5 Add the Konsist rule set from design D18 (package layout, layer direction, ViewModel/UiState shape, no blocking I/O or Room in `ui`, no dynamic colour, no colour literals outside the theme, no material-icons packages, experimental M3 opt-in only in `designsystem`, no user-facing string literals). Verify each rule with a test that a violating sample is detected, covering the "Hard-coded text is caught" scenario
- [ ] 1.6 Add `.github/workflows/android.yml` with the `android-quick` and `android-assemble` jobs per design D20 (read-only permissions, SHA-pinned actions, no path filters, failure artifacts) and the manual Linux screenshot-record workflow. Verify both jobs run green on the PR and the record workflow produces downloadable goldens
- [ ] 1.7 Add `android-quick` and `android-assemble` to `main` branch protection's required checks once green, list them in a "Required checks now" section of `docs/foundation/testing.md`, and add the fast-loop and helper commands from design D19 to `AGENTS.md`. Verify with `gh` that branch protection lists both checks
- [ ] 1.8 Run `.\gradlew.bat quickCheck` from `android/` and confirm it passes

## 2. Every screen renders in the Denz brand theme in light and dark, with brand fonts that work offline and verified contrast

- [ ] 2.1 Deliver the "Brand colour schemes follow the system theme" and "Colour pairs meet contrast thresholds" requirements (`ui-foundation`): exact branding.md roles, seed-generated tones for unlisted roles recorded with their source, dynamic colour never used, live switching with the system dark setting, and system bar icon style following the theme. Driven by unit tests for every on*/container pair and Compose tests for switching
- [ ] 2.2 Deliver the "Brand typography with offline fallback" requirement: Fraunces display/headline, Inter for other roles, downloadable fonts with bundled fallback files and provider certificates, and a tabular-figures style for numbers. Verified by tests that text renders with bundled fonts when the provider is unavailable and that numeric styles enable tabular figures
- [ ] 2.3 Deliver the "Brand shapes" and "Fitness meaning colours never stand alone" requirements: the shape scale, pill buttons/chips, and the semantic colour set exposed through the theme. Indicator components require an icon and description, verified by Compose tests and screenshots including greyscale distinguishability
- [ ] 2.4 Establish the Roborazzi screenshot matrix (phone and tablet, light and dark, 200% font scale, ATF accessibility checks failing on missing labels, small touch targets and low contrast) for theme samples and the Home placeholder. Record goldens through the CI record workflow, and verify a deliberate contrast or label regression fails verification
- [ ] 2.5 Run `.\gradlew.bat quickCheck` and confirm it passes

## 3. The user moves between Home, Plan, Profile and Settings with a bottom bar on phones and a rail on tablets, with correct back behaviour and kept state

- [ ] 3.1 Deliver the "Three top-level destinations" requirement (`app-navigation`): type-safe routes, one graph per destination, ordered items with icon and label resources, placeholder screens for Plan and Profile with scrollable rows, selection state, reselect-to-root, and deduplicated rapid taps. Driven by Robolectric Compose navigation tests for each scenario, including TalkBack labels and selected state on navigation items
- [ ] 3.2 Deliver the "Navigation adapts to window width" requirement: bar below 600 dp, rail at 600 dp and above, and switching across the breakpoint without losing the destination or scroll position. Verified by Compose tests at phone, tablet and resized widths and by phone/tablet screenshots
- [ ] 3.3 Deliver the "Settings is reached from Profile" and "System back follows the navigation hierarchy" requirements: gear action with "Settings" label and tooltip only on Profile, Settings placeholder with up action inside the Profile graph, Profile staying selected, and back rules for nested screens, non-start destinations and Home. Verified by Compose navigation tests for each scenario
- [ ] 3.4 Deliver the "Destination state is preserved" requirement: per-destination back stacks and scroll positions across switches, rotation, theme, font and locale changes, and process death, plus the Launch requirement's warm start returning to the last destination without a splash. Verified by state-restoration and activity-recreation tests
- [ ] 3.5 Run `.\gradlew.bat quickCheck` and confirm it passes

## 4. Screen changes use the shared motion system and back gestures preview the destination

- [ ] 4.1 Deliver the "Shared motion system for screen transitions" requirement (`app-navigation`): motion tokens per design D10 (all at most 300 ms), fade-and-slide for forward/back, fade-through for top-level switches, and instant transitions when system animations are removed. Driven by unit tests on the tokens and Compose tests with a controlled clock
- [ ] 4.2 Deliver the "Predictive back previews the destination" requirement: back-gesture progress drives the pop transition showing the previous screen, cancel restores the current screen and its state, and the manifest opts in to back-invoked callbacks for the system back-to-home preview. Verified by Compose tests dispatching back-event progress and cancel
- [ ] 4.3 Run `.\gradlew.bat quickCheck` and confirm it passes

## 5. Content never sits under system bars with 3-button or gesture navigation, and bars hide on scroll and come straight back

- [ ] 5.1 Deliver the "Content respects system bars and cutouts" requirement: edge-to-edge with inset ownership per design D8 through `DenzScaffold` and the navigation scaffold, covering portrait, landscape and cutout. Driven by instrumented Compose tests asserting that key nodes do not intersect status bar, navigation bar or cutout insets, plus system bar icon contrast in both themes
- [ ] 5.2 Deliver the "Bars hide on scroll and come back right away" requirement: enter-always top bar with settling, the bottom bar hidden on downward scroll and shown on reverse scroll, at the top of content and on navigation, rail and pinned actions never hiding, no hiding for non-scrolling content, and no hiding while spoken or switch accessibility services are on. Verified by Robolectric Compose scroll tests for each scenario
- [ ] 5.3 Add the `android-device` job per design D20 (KVM emulator, `connectedCheck` with gesture navigation, insets tests repeated with 3-button navigation), make it a required check once green, and list it in testing.md's "Required checks now". Verify the job is green on the PR and branch protection lists it
- [ ] 5.4 Run `.\gradlew.bat quickCheck` and `.\gradlew.bat connectedCheck` on a local emulator and confirm both pass

## 6. Numbers, dates, times, first day of week and decimal input follow the system region, with a region-neutral form for data leaving the device

- [ ] 6.1 Deliver the "Numbers are formatted for the system region" requirement in `domain.format` (pure Kotlin): locale separators and minus sign, a per-type maximum of fraction digits with trimmed zeros, driven by da-DK and en-US unit tests including negative and zero values
- [ ] 6.2 Deliver the "Decimal input accepts the region separator" requirement: a strict parser with typed rejections (empty, malformed, out of range, too precise), the dot accepted as decimal separator in comma regions, grouping/exponent/multiple separators rejected, a length cap, whitespace trimming, and inline error messages from string resources. Driven by unit tests for every scenario plus a Compose test showing the inline error without committing a value
- [ ] 6.3 Deliver the "Dates, times and first day of week follow the region" requirement: `RegionalSettings` resolved from configuration, the 24-hour setting, `LocalePreferences` and the zone, refreshed on configuration change and resume and provided to composition, with pure date/time formatting. Verified by unit tests, Robolectric tests with da-DK/en-US qualifiers and the first-day override, and an instrumented test checking platform patterns for both regions
- [ ] 6.4 Deliver the "Region-neutral value form" requirement: dot-decimal numbers without grouping, ISO-8601 dates and instants, strict reading, and round-trip identity across regions. Verified by unit tests for each scenario
- [ ] 6.5 Deliver the "All user-facing text comes from string resources" requirement for formatted output and messages: English default only, English shown on a Danish device. Verified by a Robolectric test under a Danish locale and the Konsist string rule
- [ ] 6.6 Run `.\gradlew.bat quickCheck` and `.\gradlew.bat connectedCheck` and confirm both pass

## 7. On the Home placeholder the owner can try pinned actions, top-bar overflow, tappable pills with tooltips or sheets, long-press names and undo

- [ ] 7.1 Deliver the "Icons are swappable resources" requirement: Material Symbols converted to vector drawables with meaning-based names, a single icon registry used by all screens, and the licence notice kept in the repository. Verified by a test that every registry entry resolves to a drawable and by the Konsist ban on material-icons packages
- [ ] 7.2 Deliver the "Primary actions are pinned in the thumb zone" requirement: `PinnedActionBar` and `DenzScaffold` keep primary actions visible while scrolling and above the keyboard, the last item can scroll clear, tablet placement is beside the rail, and `DenzTopAppBar`/`DenzIconButton` with overflow carry labels and long-press tooltips. Driven by Robolectric Compose tests for each scenario and screenshots in the matrix
- [ ] 7.3 Deliver the "Icon detail levels and tooltips" requirement: `StatusPill`/`StatusIcon`, `DetailPopup` choosing rich tooltip or bottom sheet, long-press plain tooltip, dismissal without triggering actions, `PillRow` "+N" aggregation, and TalkBack access to pill detail. Verified by Compose tests for each scenario and accessibility-checked screenshots
- [ ] 7.4 Deliver the "Undo replaces confirmation dialogs" requirement: undo prompts modelled as UiState per design D4, a long-duration snackbar with Undo above the pinned action area, exact restore, and replacement of an earlier prompt that keeps the earlier action. Verified by ViewModel tests with Turbine and Compose tests including timeout with a controlled clock
- [ ] 7.5 Deliver the "Placeholder screens demonstrate the shared patterns" requirement on Home: in-memory sample rows with pills, a pinned primary action, top-bar secondary actions with overflow, and removable rows with undo, labelled as placeholder and reset on restart. Verified by Compose tests and Home screenshots in the full matrix
- [ ] 7.6 Deliver the "Accessibility baseline" and "Layouts hold at 200 percent font scale" requirements across all screens and shared components: TalkBack labels, 48 dp targets, focus order, and no clipping or unreachable actions at 200% in portrait and landscape. Verified by ATF-checked screenshots and Compose tests asserting key actions are displayed at 200%
- [ ] 7.7 Run `.\gradlew.bat quickCheck` and confirm it passes

## 8. A Maestro smoke journey, including an offline launch, runs on every PR with zero main-thread disk or network violations

- [ ] 8.1 Install Maestro locally and record its install steps (CLI on PATH, Java 21) and the smoke command in `AGENTS.md`, replacing "not yet installed" for Maestro. Verify `maestro --version` works as documented
- [ ] 8.2 Deliver the "No disk or network work on the main thread" requirement: debug-only StrictMode with the violation classification per design D21. Driven by unit tests for the classification and an instrumented test proving that a main-thread file read in app code is reported with the access named
- [ ] 8.3 Add the Maestro smoke flow per design D22 (launch, Home, Plan, Profile, Settings by accessibility label, back twice, airplane-mode relaunch) and run it in the `android-device` job with a pinned Maestro version and uploaded recordings. Verify it passes on the PR and fails when a destination label is removed
- [ ] 8.4 Run `maestro test android\maestro` against a local emulator with the debug build installed, plus `.\gradlew.bat quickCheck`, and confirm both pass

## 9. Release builds ship a baseline profile, and startup and frame-timing benchmarks meet their targets with nightly regression alerts

- [ ] 9.1 Add the `:benchmark` module and baseline-profile setup per design D23: a generator journey with startup profile, startup benchmark and frame-timing benchmark, `:app` consuming the committed profile, and `profileinstaller`. Verify the generated profile is committed and the release build contains it
- [ ] 9.2 Add the baseline-profile coverage check and `composeStabilityCheck` to `quickCheck` per design D19. Verify each fails when a top-level screen is missing from the profile or when a `*UiState` becomes unstable
- [ ] 9.3 Deliver the "Startup time target" and "Smooth frames during navigation and scrolling" requirements: committed `android/benchmark/baseline.json` from the first emulator run, and the nightly `android-nightly.yml` workflow regenerating the profile, benchmarking, comparing medians with the CI-profile targets and the baseline, and opening or updating a regression issue when a target is missed or a result is more than 10% worse. Verify a manual run succeeds and a simulated regression opens an issue
- [ ] 9.4 Document the benchmark and profile commands in `AGENTS.md` and run the startup and frame-timing benchmarks on a locally available device or emulator. Verify the results are within the targets for that device class and record them in the PR description
- [ ] 9.5 Run `.\gradlew.bat quickCheck` and `.\gradlew.bat connectedCheck` and confirm both pass

## 10. The complete app shell passes every required check end to end and is ready for the owner checkpoint

- [ ] 10.1 Confirm the `main` branch protection lists exactly `android-quick`, `android-assemble` and `android-device` as required checks, that `docs/foundation/testing.md` "Required checks now" matches, and that `AGENTS.md` lists the installed toolchains and every command from design D19. Verify with `gh` and by running each documented command once
- [ ] 10.2 Add owner checkpoint instructions to the PR description: installing the release-optimised build on the S26 Ultra and the Tab S9, what to judge (navigation feel, transitions, predictive back, tablet rail, system bars with 3-button and gesture navigation, the Home pattern demo), and how to run the reference-device benchmark. Verify the steps work against a local emulator
- [ ] 10.3 Run `.\gradlew.bat quickCheck`, `.\gradlew.bat connectedCheck` and `maestro test android\maestro` and confirm all pass, and confirm all required CI checks are green on the PR

## Workflow follow-up

- Owner hands-on checkpoint on the S26 Ultra and the Tab S9 before `local-user-settings` starts. Record the reference-device benchmark numbers and any feedback in the PR.
- Archive the change after the PR is merged and the checkpoint feedback is resolved.

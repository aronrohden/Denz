# Design

## Context

`DenzNavigationScaffold` wraps Material 3's adaptive `NavigationSuiteScaffold`. It already picks a bottom bar below 600 dp and a rail at or above it, and passes the three destinations as suite items. The rail lays its items out from the top by default, which is the behaviour the owner wants changed (see proposal.md).

## Goals / Non-Goals

**Goals:**
- Centre the rail's destination group vertically, with no change to the bar or to navigation behaviour.

**Non-Goals:**
- A custom rail implementation, a rail header or any new component.

## Decisions

- **D1. Use separate stock navigation layouts for the bar and rail.** Render the existing bottom bar below 600 dp and a Material 3 navigation rail at 600 dp or wider. Keep the selected destination in shared navigation state and make the screen-content slot movable so its composition and scroll state survive moving between the two layout parents. This preserves the existing phone bar rendering while allowing the rail destinations to be centered. Custom navigation components remain out of scope.
- **D2. Test behavior and state at the layout level.** Robolectric Compose tests at 200% font scale and window widths of 600, 840 and 1200 dp verify that all three destinations are fully visible and selectable at 262 dp height. This is the supported minimum for the guarantee; visibility below 262 dp is not guaranteed, and no clipping threshold immediately below it is asserted. Tests also assert that the group centre is within 8 dp of the rail centre, remains centered after a height change, and that the selected destination and scroll position survive resizing across the bar/rail breakpoint. Phone screenshot tests must remain unchanged. Tablet Roborazzi goldens that show the rail are re-recorded through the `android-screenshots-record` workflow.
- **D3. Measure navigation performance once.** The separate layout paths and movable screen content add no I/O or network work, but their performance impact is not assumed. Generate the baseline profile and run the release benchmark once at the end of the slice on a cold-booted emulator, then compare the result with the committed baseline using the documented comparison. The nightly remains the ongoing monitor.

### Performance

The separate bar/rail paths and movable screen content add no I/O or network work. Their rendering impact is not assumed to be zero; generate the baseline profile and run/compare the release benchmark once at the end of this navigation slice on a cold-booted emulator. The existing `android-device` smoke journey and nightly monitor provide additional checks. Report unavailable measurements as outstanding verification.

### Security

Threat review per `docs/foundation/security.md`:

| Area | Review |
|---|---|
| Assets | Not applicable: this layout-only change neither reads nor changes workouts, body metrics, identity, tokens or backups. |
| Trust boundaries | Not applicable: no data crosses between the app, OS, other apps, network, backend, storage or CI because of this change. |
| Untrusted inputs | Not applicable: there is no new user text, import, intent, deep link, API data, or other attacker-controlled content. Window size and font scale only affect layout measurement. |
| Data at rest | Not applicable: no stored data, backup behavior, or access to Room, DataStore, logs or Table Storage changes. |
| Data in transit | Not applicable: no network calls or transmitted content are added. |
| Authn / authz | Not applicable: no endpoint, component exposure, permission, or access-control behavior changes. |
| Abuse and failure | No security abuse path is introduced. The documented short-window clipping boundary is a layout limitation and is covered by the font-scale visibility test at the supported minimum. |
| Secrets | Not applicable: no secrets or keys are introduced; secretless operation is unchanged. |
| Supply chain | No dependency or workflow action is added. |

The shared-state and movable-content approach is covered by the breakpoint-resize acceptance test, which asserts that Plan remains selected with its scroll position. There are no applicable security threats requiring new validation or security-specific negative tests.

### Cost

No cost impact: this change adds no Azure resource or paid service.

## Risks / Trade-offs

- [Centred items sit lower on a very tall tablet, away from the top bar] → Accepted by the owner's request; the group-centering acceptance test verifies the selected placement.
- [At 200% font scale, a rail shorter than 262 dp may clip destinations] → Full visibility and selection are guaranteed from the measured 262 dp minimum; the font-scale visibility test covers that boundary. Below it, this change adds no overflow or alternate-navigation behavior.
- [Separate bar and rail paths could lose screen state when the window crosses the breakpoint] → Keep selection in shared navigation state, move screen content between layout parents, and verify destination selection and scroll retention with the breakpoint-resize acceptance test.
- [The separate layout paths and movable screen content could affect rendering performance] → Measure once using the baseline profile and release benchmark described above, and report the result against the committed baseline.
- [Golden images change] → Only the tablet goldens that include the rail change; they are re-recorded by the CI workflow, never by hand.

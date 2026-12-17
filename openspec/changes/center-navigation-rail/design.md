# Design

## Context

`DenzNavigationScaffold` wraps Material 3's adaptive `NavigationSuiteScaffold`. It already picks a bottom bar below 600 dp and a rail at or above it, and passes the three destinations as suite items. The rail lays its items out from the top by default, which is the behaviour the owner wants changed (see proposal.md).

## Goals / Non-Goals

**Goals:**
- Centre the rail's destination group vertically, with no change to the bar or to navigation behaviour.

**Non-Goals:**
- A custom rail implementation, a rail header or any new component.

## Decisions

- **D1. Use the scaffold's own vertical-arrangement option.** Pass a centred vertical arrangement to the scaffold for its vertical navigation components. This is one parameter on a component already in use, so there is no new code path, dependency or layout. The bottom bar ignores it. If the pinned navigation-suite version (1.4.0) does not expose that option, the plan conflicts with the library: stop and revise this design through `/opsx-update` (for example, supply the rail through the scaffold's custom layout type) before implementing.
- **D2. Test at the layout level.** A Robolectric Compose test at tablet width measures the bounds of the three rail items against the rail and asserts the group's vertical centre is within 8 dp of the rail's centre. A second test repeats it after a height change, and a third at 200% font scale asserts that every item is fully visible. The Roborazzi tablet goldens that show the rail are re-recorded by the `android-screenshots-record` workflow.
- **D3. No performance or benchmark run.** The change is a static parameter, so per AGENTS.md no local benchmark or emulator run is needed. The nightly remains the monitor.

## Risks / Trade-offs

- [The pinned library may not expose the arrangement option] → D1 stops and revises the design instead of working around it silently; the layout test in D2 proves the final behaviour either way.
- [Centred items sit lower on a very tall tablet, away from the top bar] → Accepted by the owner's request; the rail is still reachable at the largest font size (D2).
- [Golden images change] → Only the tablet goldens that include the rail change; they are re-recorded by the CI workflow, never by hand.

## Performance

No main-thread impact: one static layout parameter, no extra composition or measure passes beyond what the rail already does. Verified by the existing `android-device` smoke journey, which fails on any StrictMode violation, and by the nightly monitor. No new benchmark is needed.

## Security

Threat review (docs/foundation/security.md): not applicable for assets, trust boundaries, untrusted input, data at rest, data in transit, authn/authz and abuse, because the change only alters layout and handles no data. Supply chain: no new dependency. Secretless: confirmed, no secrets involved.

## Cost

No cost impact.

# Tasks

## 1. The tablet rail is centered and navigation remains usable

- [ ] 1.1 Center Home, Plan and Profile as one ordered group in the tablet rail while keeping the phone bottom bar unchanged. Add layout tests proving the group centre stays within 8 dp of the rail centre, remains centered after a height change, and all destinations are fully visible and selectable at 200% font scale when the tablet window is at least 262 dp high; retain coverage that resizing across the rail/bar breakpoint preserves the current destination and its state.
- [ ] 1.2 Update the Roborazzi tablet goldens that show the rail through the `android-screenshots-record` workflow, and verify `verifyRoborazziDebug` passes on CI with the new images.
- [ ] 1.3 Complete the security review per `docs/foundation/security.md`: confirm the design's not-applicable threat review still holds (layout-only change, no new dependency, no inputs or data) and that CI scanning is green.
- [ ] 1.4 Run the final Android fast-loop and debug/release assembly checks, generate the baseline profile and run/compare the release benchmark once on a cold-booted emulator, confirm on the Tab S9 Ultra that the rail items are centered, and report any unavailable verification.

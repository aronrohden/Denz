## 1. The tablet navigation rail centres its destinations vertically

- [ ] 1.1 Deliver the "Navigation adapts to window width" requirement's vertical centring on the rail: Home, Plan and Profile stay in order as one group centred in the rail's height in portrait, landscape and after a height change, with the bottom bar unchanged. Verify with layout tests at tablet width that fail before the change (group centre within 8 dp of the rail centre, after a height change, and every item fully visible at 200% font scale), then `.\gradlew.bat quickCheck`
- [ ] 1.2 Update the Roborazzi tablet goldens that show the rail through the `android-screenshots-record` workflow, and verify `verifyRoborazziDebug` passes on CI with the new images

## 2. The change is reviewed and verified

- [ ] 2.1 Security review per `docs/foundation/security.md`: confirm the design's not-applicable threat review still holds (layout-only change, no new dependency, no inputs or data) and that CI scanning is green
- [ ] 2.2 Run the final verification: `.\gradlew.bat quickCheck assembleDebug assembleRelease`, then confirm on the Tab S9 Ultra that the rail items are centred, and report benchmarks as not run because the change has no performance-sensitive impact

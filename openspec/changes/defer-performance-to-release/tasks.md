# Tasks

## 1. A PR runs no timing bound or profile coverage check and loses no functional check, and one local command runs the deferred ones

- [ ] 1.1 Exclude the deferred tests from every normal unit test run and run only them with the gate property, per design D1, for "Performance is measured only at the release performance gate" (scenarios "New screen without startup-profile rules" and "Gate checks started by hand"). Verify with the test reports of one targeted run in each mode: no deferred class in the first, only deferred classes in the second
- [ ] 1.2 Split the mixed tests per the design D2 table, keeping every functional assertion on PRs and every bound unchanged at the gate. Verify by running the touched classes in both modes, and record the map from old assertion to new test for the PR
- [ ] 1.3 Add the architecture rule for the scenario "Timing bound added outside the gate". Verified by `ArchitectureRulesTest` with a violating sample, an allowed `*TimingTest` and an allowed hang guard
- [ ] 1.4 Run the targeted tests: `.\gradlew.bat :app:testDebugUnitTest --tests "*Architecture*"` and, once, `.\gradlew.bat :app:testDebugUnitTest -PperformanceGate`

## 2. Nights run only the sync property tests, and the performance checks start only by hand

- [ ] 2.1 Move the benchmark job to `android-performance.yml` with the `timing` job per design D3, for the scenario "Gate checks started by hand" and the two trend scenarios "Startup regression" and "Frame timing regression". Cover the named differences in the summary with a script test
- [ ] 2.2 Reduce `android-nightly.yml` to the sync property tests and their alert for the scenario "Nightly run", and delete the benchmark issue script and its test
- [ ] 2.3 Add `performance-gate.test.mjs` per design D3 and run it in `android-device-build`, covering the triggers, the exclusion and the scenario "Committed profile keeps shipping". Verify that it fails for a scheduled benchmark, a missing sync alert and a removed exclusion
- [ ] 2.4 Correct the reference-device comparison per design D4 for the scenario "Startup target missed". Verified by `compare-benchmarks.test.mjs`: 501 ms fails with exit 1, 500 ms passes, a trend run still exits 0
- [ ] 2.5 Confirm the requirement "Cheap performance guards stay on every pull request": `composeStabilityCheck`, `android-assemble` and the StrictMode journeys are still required and unchanged, asserted for the workflow and `quickCheck` wiring in `performance-gate.test.mjs`
- [ ] 2.6 Add the new workflow to `android-scope.test.sh`, then run it and the Node script tests in `android/ci`

## 3. Someone who applies any pending change finds no demand to measure performance, and finds one gate in play-readiness

- [ ] 3.1 Amend `play-readiness` (proposal, spec, design, tasks) per design D5 and D6. Verify that 9.2 waits for the gate and that no other file defines a second gate
- [ ] 3.2 Amend the eight feature changes per design D7. Verify that no target in their specs changed, and that a search for benchmark, baseline profile, timing test, micro-timing and nightly finds only references to the gate or unrelated uses
- [ ] 3.3 Update the project rules and docs per design D8. Verify with the same search over `AGENTS.md`, `android/AGENTS.md`, `openspec/config.yaml` and `docs/`
- [ ] 3.4 Run `openspec validate --all --strict`

## 4. The whole change passes every required check

- [ ] 4.1 Security review per `docs/foundation/security.md`, by a reviewer separate from the implementer: map the design's Security items to their proof, check workflow triggers, permissions and pinned actions, and confirm CI scanning is green with no new suppression. Record findings in the PR
- [ ] 4.2 Run `.\gradlew.bat quickCheck` once and confirm all required CI checks are green on the PR. No emulator, benchmark or profile run: no app code changes. List "first run of `android-performance`" under Outstanding verification
- [ ] 4.3 After the merge, close issue #25 with a link to this change

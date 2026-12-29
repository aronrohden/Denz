# Tasks

## 1. Settings > Planning shows "Recovery check" (Off | Warn | Refuse, default Warn) and "Programs affect each other" (off), stored offline and synced with the account

- [x] 1.1 Add `recovery_mode` and `cross_program_recovery` to `user_preferences` per design D11 (defaults `warn` and off, change time 0 for the existing row, unknown mode code preserved and read as Warn per D3), with the `DenzDatabase` version bump and migration. Verify with repository tests for defaults, per-field change times and the unknown code, the schema convention test, and a `MigrationTestHelper` test in `connectedCheck`
- [x] 1.2 Register both fields in `SyncRegistry` and `backend/contracts/sync-types.json` per design D11, delivering the "Recovery settings are synced user preferences" requirement. Verify with mapping round-trip tests, the schema ↔ registry ↔ contract checks, `dotnet test backend`, and two-device harness tests for different settings both kept, same setting latest wins, and a fresh device not overriding the account's choice
- [x] 1.3 Deliver the "Recovery check setting" and "Programs affect each other setting" rows in Settings > Planning per design D11: single-choice row with supporting text per option, switch with supporting text, optimistic writes, current value shown. Driven by ViewModel tests with Turbine (including offline and signed-out changes) and Compose tests plus Roborazzi screenshots (light/dark, phone/tablet, 200%) with ATF checks
- [x] 1.4 Run `.\gradlew.bat quickCheck`, `dotnet test backend` and `.\gradlew.bat connectedCheck` (migration test) and confirm they pass

## 2. A program that trains a muscle group again too soon shows "Chest 24h/48h" pills on its session and block rows and a warning count, which follow every edit at once and disappear when the check is Off

- [x] 2.1 Deliver `RecoveryInputsReader` in `data.recovery` per design D3: live muscle groups (archived included, deleted excluded), exercise muscle sets from all three tags, sanitised periods (invalid → 48 h, above 168 h → 168 h, 0 h skipped), mode and cross-program flag, and an inputs version. Driven by Robolectric + in-memory Room + Turbine tests, including the "Stored and synced data cannot break the check" scenarios for periods and the mode code
- [x] 2.2 Deliver the plan-sequence check in `domain.recovery` per design D4 for the "Sessions are checked against muscle group recovery periods", "Every muscle tag counts for recovery" and "Elapsed time follows the plan sequence" requirements: slot compilation, same-day ordering, elapsed with and without session times, rest days, in-phase conflicts with keys, unresolved and untagged exercises skipped, invalid times treated as untimed. Driven first by pure JUnit tests for every scenario of those requirements
- [x] 2.3 Deliver `RecoveryMemo` and `RecoveryEvaluator` per design D5 (session and phase caches, inputs-version invalidation, confined dispatcher), proving with seeded property tests that memoised results equal a cold evaluation and with JVM micro-timing tests that an incremental check on the typical program and a full check on the large reference program stay within the "Recovery checks keep the editor fast" budgets. Add the Konsist rules of design D13 (allowed recovery packages, pure `domain.recovery`, no Room in `recovery.ui`, `RecoveryEvaluator` never used from composables)
- [x] 2.4 Deliver the "Conflicts show as pills grouped per row" requirement per design D6: report combined into `ProgramEditorViewModel`'s row mapping in the same emission as the edit, `RecoveryPillMapper` (worst conflict, rounded-down hours, "+N"), session and block row pills, the header "N recovery warnings" pill beside gym support, no pills in Off mode and live mode switching. Driven by ViewModel tests with Turbine and Compose tests plus Roborazzi screenshots, including the "Recovery pills and messages are accessible" TalkBack descriptions, 48 dp targets and 200% font
- [x] 2.5 Run `.\gradlew.bat quickCheck` and confirm it passes

## 3. Repeating phases are flagged where the last day wraps back to Day 1, and the move into the next phase is checked with its gap

- [x] 3.1 Deliver the "Repeating phases wrap around to Day 1" and "Phase transitions and gaps are checked" requirements in `PlanRecoveryChecker` per design D4: wrap-around for repeat N and forever (including a single occurrence and one-day phases), transition carry from the last repetition, gap days, phases in between that do not train the muscle, and unknown lengths, invalid repeat counts and gaps sanitised. Driven first by pure JUnit tests for every scenario plus a property test against a brute-force reference that unrolls repetitions explicitly
- [x] 3.2 Extend the phase cache fingerprint and the transition pass in `RecoveryMemo` to cover length, repeat count and gap per design D5, and verify with memo property tests that changing any of them gives cold-evaluation results
- [x] 3.3 Run `.\gradlew.bat quickCheck` and confirm it passes

## 4. Tapping a recovery pill explains the conflict, and Move day, Swap exercise and Change recovery each lead to a fix

- [x] 4.1 Deliver the "A pill explains the conflict and offers fixes" requirement per design D6: `RecoveryDetailContent` in a rich tooltip for one conflict and a bottom sheet for several, reasons with day, phase and session labels and "previous repetition" or earlier-phase wording, per-group Change recovery, long-press name, dismiss without change, and `ConflictListSheet` from the header count opening the phase and scrolling to the session. Driven by Compose tests and screenshots, including TalkBack and 200% font
- [x] 4.2 Deliver the "Move day offers positions that clear the conflict" requirement per design D7: `MoveDaySheet` with per-position candidate evaluation (clears, still conflicts), placeholders until ready, the same `Reorder` edit and undo prompt as a drag, and no Move day for one-day phases, read-only previews or cross-program conflicts. Driven by ViewModel tests and Compose tests for each scenario
- [x] 4.3 Deliver the "Swap exercise leads to the block to change" and "Change recovery opens the muscle group editor" requirements per design D7: block pill to the editor's exercise swap, session pill to the session screen, `muscleGroupEditorDestination` included in the `ProgramEditor` graph with back returning to the editor, and pills updating when a period changes. Driven by Compose navigation tests and ViewModel tests with Turbine
- [x] 4.4 Deliver the "Default program previews show recovery conflicts" requirement: pills, count and reasons in the read-only preview with only Change recovery offered. Verified by Compose tests and a screenshot
- [x] 4.5 Run `.\gradlew.bat quickCheck` and confirm it passes

## 5. In Refuse mode, an edit that would add a new conflict is not saved and is explained, while existing, imported, copied and synced conflicts stay flagged and usable

- [x] 5.1 Deliver the "Refuse stops edits that add a new conflict" requirement per design D8: `NewConflicts` over within-program keys, the gate between normalise and the overlay for the gated edit types only, a dropped edit with no overlay, write or undo prompt, the drag's local order reset so the day moves back, and Move day positions marked unavailable. Driven first by pure JUnit tests for the key diff (including shorter-is-not-new and duplicates) and ViewModel tests asserting no `PlanWriter` call on refusal, plus Warn mode saving the same edit
- [x] 5.2 Deliver `RefusalSheet` per design D8: "Not saved" with muscle group, elapsed and required time and the earlier session, Change recovery, the inline Recovery check choice that does not retry the edit, and a polite live-region announcement. Verified by Compose tests, TalkBack announcement tests and screenshots at 200% font
- [x] 5.3 Deliver the "Existing conflicts stay usable" requirement: switching to Refuse leaves programs unchanged and startable, imports, copies, Start on a template and sync pulls bypass the gate, recovery period and tag changes are saved and flagged, and undo is always applied. Driven by ViewModel and repository tests for each path, with a two-device harness test for the synced edit
- [x] 5.4 Deliver the "Recovery checks work offline and signed out" requirement for flags and refusals in airplane mode and signed out, verified by a Robolectric test with a fake offline `NetworkMonitor` and no account, and extend the micro-timing tests to cover the gate within the 16 ms budget
- [x] 5.5 Extend the Maestro smoke flow per design D14 (offline → program with Chest on Day 1 and Day 2 → pill → tooltip → Move day → undo → Settings Refuse → conflicting exercise refused → Change recovery clears), with StrictMode reporting no main-thread disk access
- [ ] 5.6 Extend program-editor's frame-timing macrobenchmark journey with edits that trigger re-checks and refusals in the large reference program, and add the recovery screens to the baseline profile journey, so the editor's frame targets are shown to hold; record the results in the PR description
- [x] 5.7 Run `.\gradlew.bat quickCheck`, `.\gradlew.bat connectedCheck` and the Maestro smoke flows on a local emulator and confirm they pass

## 6. With a projected-sessions source bound, active programs warn about each other on calendar dates, and later features get warn-only execution-time results

- [x] 6.1 Deliver `Moment` and `TimedRecoveryChecker` in `domain.recovery` per design D9: timed moments with DST-correct real durations, untimed moments in whole days and 0 on the same date. Driven first by pure JUnit tests with fixed `Europe/Copenhagen` and `America/New_York` zones across DST changes
- [x] 6.2 Deliver the "Checks between programs use calendar dates" requirement per design D9: the optional `ProjectedSessionsSource` hook (no binding in this change; `scheduling-calendar` binds it later), `CrossProgramFindings` for active programs over 28 days when the setting is on and the mode is not Off, only different-program pairs, pills naming the other program and date with Swap exercise and Change recovery only, never refused. Driven by ViewModel tests with a fake source (conflict shown, drafts excluded, setting off, Refuse not refusing) and a test that with no binding only within-program conflicts appear
- [x] 6.3 Deliver the "Execution-time checks only warn" requirement per design D10: `RecoveryExecutionCheck` with earlier and later warnings, timed and date-only candidates and planned sessions, performed sessions from any program, other programs' planned sessions only with the setting on, empty results when Off, and no blocking result in any mode. Driven first by pure JUnit tests for every scenario, and document the call contract for `scheduling-calendar` and `workout-logging` (inputs, caller-chosen windows, date-only untimed sessions) in the function's KDoc
- [x] 6.4 Deliver the security review per `docs/foundation/security.md`, run by a reviewer separate from the implementer: map each threat in design.md's Security section to its mitigation and the test that proves it, check untrusted-input validation, secrets and personal data in code/logs/fixtures, permissions, exported components and RBAC, and new dependencies and actions, and confirm `security-scan`, `dependency-review` and `codeql` are green with no new suppression. Record findings with severity, status and evidence in the PR body; an open HIGH or CRITICAL finding blocks the PR. Verified by the findings table in the PR and the green scan checks
- [x] 6.5 Run `.\gradlew.bat quickCheck` and confirm it passes, and confirm all required CI checks are green on the PR

## Notes

### Implementer baseline: compare when this change is finished

This change is the first trial of `openrouter/openai/gpt-6-luna#xhigh` as `openspec-implementer`. The baseline is `program-editor` (27-28 Dec 2026) with `openrouter/anthropic/claude-sonnet-5.6#medium`. When the change is finished, report the same figures for Luna beside these.

| Measure | Sonnet baseline |
|---|---|
| Slice sessions (10 slices and benchmark code) | 11 |
| Slice cost, total / per session | $48.36 / $4.40 |
| Slice cost per task (54 tasks) | $0.90 |
| Model calls per slice session | 59 |
| Model time per slice session | 12 min |
| Foreground tool time per slice session | 38 min |
| Elapsed time per slice session | 54 min |
| Fix rounds after review and tests | 2 sessions, $5.35, 11 min model time, 67 min tool time |
| Code and spec review findings | 0 Critical, 5 Important (1 of them open gates), 8 Minor |
| Security review findings | 0 High or Critical, 1 Medium, 4 Low, 2 Info |

For context, the whole change cost $90.45 across 22 sessions, with Sonnet orchestrating and Opus reviewing.

- Slices differ in size and difficulty, so compare per task as well as per session, and treat the result as indicative.
- Also report escalations to Opus and any weakened or removed assertions.
- Check which model each implementer session actually ran on.
- Figures come from the apply session and its subagent sessions (`opencode api get /api/session`, and `/api/session/<id>/message` for times).

### Implementer results (29 Dec 2026)

| Measure | Luna (this change) |
|---|---|
| Slice sessions | 7 (6 slices, plus 1 that Luna spawned against its instructions) |
| Slice cost, total / per session | $3.14 / $0.45 |
| Slice cost per task (21 tasks) | about $0.15 |
| Model calls / model time per slice session | 194 / about 26 min |
| Foreground tool time / elapsed per slice session | about 32 min / about 55 min |
| Fix rounds | 1 Luna session ($1.01), then 1 Opus escalation ($15.44) |
| Code and spec review findings | 0 Critical, 11 Important, 10 Minor |
| Security review findings | 0 High or Critical, 1 Medium, 3 Low, 3 Info |

- The Luna fix round reported items as done that were not, and introduced a session-ordering bug; finishing it introduced a Critical lost-edit bug.
- Every implementer session ran on its configured model. Review found no weakened or removed assertions.
- Outcome: slices stay on Luna; fix rounds move to Claude Sonnet 5.6 (root `AGENTS.md`).
- Task 5.6 is left open: the benchmarks ran and are recorded in PR #94, but the editor's frame targets have not been shown to hold on the reference device.

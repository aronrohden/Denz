# Known recurring issues

Problems that agents have hit more than once, or that cost over 10 minutes. Read only the section for the work at hand;
the table in the root `AGENTS.md` says when.

Keeping it useful:
- Add an entry when a problem happens a second time or costs over 10 minutes, in the same PR as the work that hit it.
- One entry per problem: symptom, what to do, and "unconfirmed" where the cause or fix is not proven.
- Remove an entry when code or tooling makes it impossible.

## Shell

- **`-P` properties are split at the dot** ("Task '.incremental=false' not found"): quote them, `"-Pksp.incremental=false"`.
- **`rg` with a wildcard path fails with `os error 123`**: PowerShell passes globs through. Use `rg x docs -g '*.md'`.
- **`sed`, `grep` are not recognised**: use `rg` and `Select-String`.
- **"An empty pipe element"**: `foreach (...) {...}` cannot be piped. Assign it to a variable first.
- **Plain `bash` is WSL**: run `.sh` scripts with `& 'C:\Program Files\Git\bin\bash.exe' <script>`.

## Gradle and unit tests

- **`kspDebug(UnitTest)Kotlin` fails with "Number of loaded files in snapshots differs"** (cause unconfirmed, the most
  frequent build failure): run `.\gradlew.bat :app:clean`, or rerun with `"-Pksp.incremental=false"`.
- **All `lintAnalyze*` tasks fail with "Could not initialize class ...PluginEnabler"** (unconfirmed): `.\gradlew.bat --stop`,
  then rerun. Not while another agent is building: it stops their daemon too.
- **A test run hangs**: targeted runs stop after 4 minutes. Read the thread dump in
  `android/app/build/reports/hung-tests/` before rerunning.
- **`classes.jar ... used by another process`, or timing failures under load**: two builds are running. Run full suites
  one at a time.
- **Spotless or Detekt fails after a long run**: run `.\gradlew.bat spotlessApply detekt` first. `spotlessApply` cannot
  fix everything (e.g. line length).
- **DataStore `AccessDeniedException`, "Unable to rename" or "multiple instances" in Robolectric tests** (Windows): use
  `HookedDataStore` (`testing/AccountFixture.kt`), which retries refused reads and writes.

## Intermittent tests

Rerun once, then name the test in the report. Causes are unconfirmed.

- `FailedWriteTest` ("Dispatchers.Main is used concurrently")
- `AccountDeletionWorkerTest` (20 s timeout, e.g. `aFailureInFollowingTheWorkDoesNotStopLaterStatusUpdates`)
- `ImportCacheTest`, `LocalDataWiperTest`
- Maestro `recovery` section (failed with no error message, or "Element not found: Later")

## Screenshots

- **Many `*ScreenshotTest` failures after a UI change**: goldens are recorded on Linux. Run the
  `android-screenshots-record` workflow before the full local tests, and never commit locally recorded goldens.

## Emulator and adb

- **The command that starts the emulator hangs although the device is ready**: never pipe or redirect
  `android emulator start`; the emulator, or the `adb` daemon it starts, keeps the pipe open. This also applies when
  you only `cd android` inside the command. Run `adb start-server` first, then the start command on its own line.
- **`device offline` right after starting**: wait, with a time limit, until `adb shell getprop sys.boot_completed`
  prints `1`.
- **Offline for good, black screen, or tests hang after a snapshot restore**: `android emulator start <avd> --cold`.
- **A script seems to hang after it finished**: a lingering `adb` daemon. End with `adb emu kill` and `adb kill-server`,
  also on failure (`try`/`finally`).

## Maestro

- **"Element not found ... sled-push.denz.json"**: old or numbered copies sort above the fixture. Delete
  `/sdcard/Download/*.denz.json` (numbered copies such as `name (1).json` too), then push and `touch` as in
  `android/AGENTS.md`.
- **A flow fails locally but not in CI**: CI uses 3-button navigation. Switch to it first:
  `adb shell cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.threebutton`.

## Git and GitHub

- **`infra-plan` and `infra-static` stay "Expected" and block the merge** (unconfirmed): editing a PR right after a
  push starts a second `infra` run that cancels the first. Finish the PR body when creating the PR, and edit it only
  after checks have started and finished. If stuck, `gh run rerun` the cancelled run.
- **A temporary worktree cannot be deleted ("Filename too long")**: create it under a short path.

## Azure

- **`az` fails with `AADSTS70043`**: the sign-in expired. Only the owner can run `az login`; ask, and carry on with
  unblocked work.

# Known recurring issues

Problems that agents have hit more than once, or that cost over 10 minutes. Read only the section for the work at hand;
the table in the root `AGENTS.md` says when.

Keeping it useful:
- Add an entry when a problem happens a second time or costs over 10 minutes, in the same PR as the work that hit it.
- One entry per problem: symptom, what to do, and "unconfirmed" where the cause or fix is not proven.
- Remove an entry when code or tooling makes it impossible.

## Shell

- **`rg` with a wildcard path fails with `os error 123`**: PowerShell passes globs through. Use `rg x docs -g '*.md'`.
- **`sed`, `grep` are not recognised**: use `rg` and `Select-String`.
- **"An empty pipe element"**: `foreach (...) {...}` cannot be piped. Assign it to a variable first.
- **Plain `bash` is WSL**: run `.sh` scripts with `& 'C:\Program Files\Git\bin\bash.exe' <script>`.

The entries above are for Windows; on Linux the shell is bash.

## Gradle and unit tests

- **`-P` properties are split at the dot** ("Task '.incremental=false' not found"): quote them, `"-Pksp.incremental=false"`.
- **`kspDebug(UnitTest)Kotlin` fails with "Number of loaded files in snapshots differs"** (cause unconfirmed, the most
  frequent build failure): run `.\gradlew.bat :app:clean`, or rerun with `"-Pksp.incremental=false"`.
- **All `lintAnalyze*` tasks fail with "Could not initialize class ...PluginEnabler"** (unconfirmed): `.\gradlew.bat --stop`,
  then rerun. Not while another agent is building: it stops their daemon too.
- **`lintAnalyze*` fails in `quickCheck`** with a missing generated (release KSP) file or "Unexpected failure during lint
  analysis" (unconfirmed): `./gradlew --stop`, then rerun. Not while another agent is building.
- **CI `android-quick` fails in `JavaResCompressionTransform` with "Java heap space"** (seen once, on
  `nativeruntime-dist-compat`): rerun; if it recurs, raise `-Xmx` in `android/gradle.properties`.
- **A test run hangs**: targeted runs stop after 4 minutes, full runs after 15. Read the thread dump in
  `android/app/build/reports/hung-tests/` before rerunning.
- **A full run times out and its log holds `OutOfMemoryError: Java heap space`**: not a hang. Look for finished Robolectric
  applications that stay reachable (`jcmd <pid> GC.class_histogram`, count `DenzApplication`): work left running, or an
  observer on a process-wide object such as `ProcessLifecycleOwner`, keeps them all. `DenzApplication.onTerminate` cancels
  the application scope for this, so run app-lifetime work in that scope. Konsist's sources and coverage data need about
  1 GB by themselves (`maxHeapSize` in `app/build.gradle.kts`).
- **`classes.jar ... used by another process`, or timing failures under load**: check for a second build first. Run full
  suites one at a time.
- **Spotless or Detekt fails after a long run**: run `.\gradlew.bat spotlessApply detekt` first. `spotlessApply` cannot
  fix everything (e.g. line length).
- **DataStore "Unable to rename" or `FileNotFoundException` (access denied) in Robolectric tests** (Windows): wrap the
  store in `HookedDataStore` (`testing/AccountFixture.kt`), which retries these.
- **"Multiple DataStores active for the same file"** is a different problem: create one store per file, and cancel and
  join the old store's scope before reopening it.
- **A Hilt test passes alone but its stored state leaks or is undone in a larger run**: the app's DataStores outlive a
  test of the JVM, and applications that earlier Robolectric tests started still follow them. Give the test its own
  stores: `@UninstallModules(DataStoreModule::class)` with `@BindValue` `MemoryDataStore`s, as in `ReminderTapTest`.
- **A screen test passes alone but now and then misses a text, or a tap does nothing**: the screen state is put together on
  `Dispatchers.Default`, which `waitForIdle` does not wait for. Wait for the node (`awaitShown` in `WorkoutFlowBase`).
  To reproduce, add a temporary `onEach { delay(100) }` to the state flow.
- **An instrumented test sets a field and the old text is stored**: `performTextReplacement` takes the focus, and a
  keyboard that is still starting can write its stale text back. Set the text without focus, as `enter` in
  `WorkoutProcessKillOrchestratorTest` does.

## Intermittent tests

Read the error first. Only if it matches the symptom here and your change does not touch that code, rerun once and name
the test in the report. If it fails again, treat it as real. Causes are unconfirmed.

- `WorkoutRestoreTest.aRestThatEndedWhileTheProcessWasGone...`: a 5 s wait for stored state times out (seen once)
- `FailedWriteTest`: "Dispatchers.Main is used concurrently"
- `CalendarViewModelTest.extendingTheAgenda...` or `MasterDataSyncTest.differentFieldsOfAGroup...`:
  `ConcurrentModificationException`
- `AccountDeletionWorkerTest`: a 20 s wait times out (e.g. `aFailureInFollowingTheWorkDoesNotStopLaterStatusUpdates`)
- `AccountRepositorySignOutTest`: `UncaughtExceptionsBeforeTest` from another test's coroutine. To find it, register a
  temporary `CoroutineExceptionHandler` under `src/test/resources/META-INF/services` that writes each stack trace to a file.
- Maestro `recovery` section: fails with no error message, or "Element not found: Later"

## Screenshots

- **`*ScreenshotTest` failures after a UI change**: check the diff images first; an unintended difference is a bug.
  Goldens are recorded on Linux, so for intended changes push the branch, run
  `gh workflow run android-screenshots-record.yml --ref <branch>`, download the `roborazzi-goldens` artifact into
  `android/app/src/test/screenshots/`, review and commit it. Do this before the full local tests. Never commit locally
  recorded goldens.

## Emulator and adb

- **The command that starts the emulator hangs although the device is ready**: never pipe or redirect
  `android emulator start`; the emulator, or the `adb` daemon it starts, keeps the pipe open. Set the command's working
  directory instead of using `cd` in it. Running `adb start-server` on its own first may help (unconfirmed).
- **`device offline` right after starting**: wait, with a time limit, until `adb shell getprop sys.boot_completed`
  prints `1`.
- **Offline for good, black screen, or tests hang after a snapshot restore**: `android emulator start <avd> --cold`.
- **"Denz isn't responding" with `eglCreateWindowSurface` or `RenderProxy::setStopped` in the ANR trace**: the render
  thread is waiting on the emulator's GPU, not on app code. Cold-boot and rerun.
- **A script seems to hang after it finished**: a lingering `adb` daemon. End with `adb -s <serial> emu kill` and
  `adb kill-server`, also on failure (`try`/`finally`). Not while another agent uses a device: `kill-server` disconnects
  it.
- **Linux: the emulator aborts during or just after boot** ("Emulator process has exited early", `VK_TIMEOUT` or
  `VK_ERROR_DEVICE_LOST` in `emulator.log`, `GPU HANG` in `journalctl -k`): the Intel GPU hung (cause unconfirmed, 4 of
  18 starts on 2027-01-01). Start it again, up to three times. A run that lost the device this way did not fail on app
  code; rerun it. If it keeps crashing, start with the emulator binary and `-no-window -gpu lavapipe -feature
  -GuestAngle` (software, much slower).

## Maestro

- **Linux: the command is killed with "the process daemon stopped"** during `maestro-local.mjs` (`e2e` install and Maestro run)
  (cause unconfirmed): run them as a background command, which worked.
- **"Element not found ... sled-push.denz.json"**: old or numbered copies sort above the fixture. Run
  `adb shell rm -f '/sdcard/Download/*.denz*.json'`, then push and `touch` as in `android/AGENTS.md`.
- **The calendar or records flow fails around midnight** ("Selected: <date>" is wrong, or a workout is auto-finished
  mid-flow): the run crossed local midnight (UTC in CI). Rerun.
- **A flow fails locally but not in CI**: one known difference is that CI uses 3-button navigation. Switch with
  `adb shell cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.threebutton` and wait until
  `adb shell settings get secure navigation_mode` prints `0`. Afterwards switch back with the same command ending in
  `navbar.gestural`, which `connectedCheck` expects.
- **A tap on the back arrow does nothing after Enter in a text field**: the "Navigate up" tooltip appears and takes the
  tap. Use `back` in the flow.

## Git and GitHub

- **`infra-plan` and `infra-static` stay "Expected" and block the merge** (cause unconfirmed): `infra.yml` also runs on
  PR edits, and a new run cancels the one in progress. Finish the title and body when creating the PR; a later edit
  starts the checks again, so wait for them. If they stay "Expected" and no `infra` run is active for the head commit,
  `gh run rerun <id>` the cancelled run for that commit.
- **`git push` fails with `RPC failed; HTTP 401`** although `gh auth status` is fine: seen when the push held many
  screenshot goldens (over git's 1 MB default buffer). `git -c http.postBuffer=157286400 push` went through.
- **A workflow fails with "Received status code 429" from `repo.maven.apache.org`**: Maven Central rate-limited the
  runner. Rerun with `gh run rerun <id> --failed`.
- **A temporary worktree cannot be deleted ("Filename too long")**: create worktrees under a short path. For an existing
  one try `git -c core.longpaths=true worktree remove <path>` (untested).

## Azure

- **`az` fails with `AADSTS70043`**: the sign-in expired. Only the owner can run `az login`; ask, and carry on with
  unblocked work.

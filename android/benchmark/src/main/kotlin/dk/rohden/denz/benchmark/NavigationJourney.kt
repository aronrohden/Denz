package dk.rohden.denz.benchmark

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.io.File
import java.util.regex.Pattern

const val TARGET_PACKAGE = "dk.rohden.denz"

private const val UI_TIMEOUT_MS = 5_000L
private const val POLL_INTERVAL_MS = 100L
private const val TITLE_AND_NAVIGATION_LABEL = 2
private const val GRID_STEPS = 8
private const val STALE_RETRIES = 3

// The bars at the top, and those at the bottom, take less than a fifth of the height.
private const val BARS_PART = 5
private const val SHORT_SCROLL = 0.5f

// The debounce after an edit and the sync run that follows it.
private const val SYNC_TIMEOUT_MS = 30_000L

// The first of the default exercises, so on screen whenever the whole list is at its start.
private const val FIRST_EXERCISE = "Ab Wheel Rollout"
private const val DEFAULT_GYM_ACTIONS = "Actions for My gym"

// Sorts first after the default gym, so its row is on screen whenever the list is at its start. Created last, so that it
// also says that every gym is there.
private const val CONFIGURED_GYM = "Annex"
private const val OTHER_GYMS = 18
internal const val FILES_URI = "content://dk.rohden.denz.benchmark.files"
private const val SAMPLE_FILE_URI = "$FILES_URI/landmine-press.denz.json"

/** Removes what earlier runs, other tests or a person left in the app, such as an account or an edited program. */
fun clearApp() {
    UiDevice
        .getInstance(InstrumentationRegistry.getInstrumentation())
        .executeShellCommand("pm clear $TARGET_PACKAGE")
}

fun MacrobenchmarkScope.launchHome() {
    device.wakeUp()
    pressHome()
    startActivityAndWait()
}

/**
 * Leaves the app signed in to a fake account whose changes the fake cloud refuses, so a changed name stays unsynced and
 * every app start runs a sync over it. Does nothing when that is already so. An account that is signed in otherwise keeps
 * syncing, so start from [clearApp].
 */
fun MacrobenchmarkScope.signInWithUnsyncedChanges() {
    pressHome()
    // FakeAuthClient reads the argument from the intent of the activity it signs in from. Without an action the shell
    // sends ACTION_VIEW, which opens the import screen.
    startActivityAndWait(
        Intent(Intent.ACTION_MAIN)
            .setClassName(TARGET_PACKAGE, "$TARGET_PACKAGE.MainActivity")
            .putExtra("fakeRefuseChanges", true),
    )
    openTopLevel("Profile")
    // The account is read after the screen is shown.
    requireObject(By.text(Pattern.compile("Sign in|Signed in")))
    if (device.hasObject(By.text("Sign in"))) {
        retryWhenStale { requireObject(By.text("Sign in")).click() }
        requireObject(By.text("Signed in"))
        retryWhenStale { requireObject(By.text("Add your name")).click() }
        device.waitForIdle()
        device.executeShellCommand("input text Aron")
        device.pressEnter()
    }
    checkNotNull(device.wait(Until.findObject(By.text("Sync error")), SYNC_TIMEOUT_MS)) { "No unsynced change" }
    openTopLevel("Home")
}

fun MacrobenchmarkScope.navigationAndScrollJourney() {
    scrollContent()
    openTopLevel("Plan")
    // Without a started program. CalendarJourney.kt covers the calendar with programs.
    click(By.text("Calendar"))
    requireObject(By.text("Go to Programs"))
    exercisesJourney()
    managementJourney()
    gymsJourney()
    openTopLevel("Profile")
    click(By.desc("Settings"))
    requireObject(By.text("Settings"))
    scrollDownTo(By.text("Open-source licences"))
    click(By.text("Open-source licences"))
    click(By.text("Apache License 2.0"))
    device.wait(Until.hasObject(By.desc("Navigate up")), UI_TIMEOUT_MS)
    device.pressBack()
    device.waitForIdle()
    requireObject(By.text("Apache License 2.0"))
    device.pressBack()
    device.waitForIdle()
    requireObject(By.text("About"))
    device.pressBack()
    device.waitForIdle()
    openTopLevel("Home")
}

/** Sets Refuse through Settings without including the navigation in a measured journey. */
fun MacrobenchmarkScope.useRefuseRecoveryMode() {
    openTopLevel("Profile")
    click(By.desc("Settings"))
    requireObject(By.text("Settings"))
    scrollDownTo(By.text("Recovery check"))
    val refusalOption = By.desc("Recovery check, Refuse")
    if (device.hasObject(refusalOption)) {
        click(refusalOption)
    } else {
        click(By.desc(Pattern.compile("Recovery check, (Off|Warn|Refuse), Change")))
        click(By.desc("Recovery check, Refuse: Block new conflicts"))
    }
    device.waitForIdle()
    device.pressBack()
    device.waitForIdle()
    openTopLevel("Home")
}

// Scrolls and searches the list and opens the editor of a stored and of a new exercise, without changing anything.
private fun MacrobenchmarkScope.exercisesJourney() {
    click(By.text("Exercises"))
    requireObject(By.desc(FIRST_EXERCISE))
    scrollContent()
    click(By.text("Search exercises"))
    // One key at a time, so that every letter filters the list.
    "squat".forEach {
        device.executeShellCommand("input text $it")
        device.waitForIdle()
    }
    check(device.wait(Until.gone(By.desc(FIRST_EXERCISE)), UI_TIMEOUT_MS)) { "The search did not filter" }
    click(By.desc("Back Squat"))
    // The list is still there, and scrollable, while the editor comes in.
    check(device.wait(Until.gone(By.desc("Clear search")), UI_TIMEOUT_MS)) { "The editor did not open" }
    requireObject(By.text("Movement"))
    device.waitForIdle()
    openExerciseEditorParts()
    click(By.desc("Clear search"))
    requireObject(By.desc(FIRST_EXERCISE))
    click(By.text("New exercise"))
    requireObject(By.text("Movement"))
    navigateUp()
}

private fun MacrobenchmarkScope.openExerciseEditorParts() {
    scrollDownTo(By.text("Add equipment"))
    click(By.text("Add equipment"))
    requireObject(By.text("Pick equipment"))
    device.pressBack()
    check(device.wait(Until.gone(By.text("Pick equipment")), UI_TIMEOUT_MS)) { "The picker stayed open" }
    scrollDownTo(By.text("More"))
    click(By.text("More"))
    scrollContent()
    navigateUp()
}

private fun MacrobenchmarkScope.managementJourney() {
    visitManagementScreen("Manage muscle groups", By.descStartsWith("Abs, recovery"), "Muscle group", scroll = true)
    visitManagementScreen("Manage equipment", By.text("Barbell"), "Equipment type", scroll = true)
    // The default variations fit on the screen.
    visitManagementScreen("Manage variations", By.text("Close-Grip"), "Variation", scroll = false)
}

private fun MacrobenchmarkScope.visitManagementScreen(
    menuItem: String,
    firstRow: BySelector,
    editorTitle: String,
    scroll: Boolean,
) {
    click(By.desc("More options"))
    click(By.text(menuItem))
    requireObject(firstRow)
    // The exercise list is still there, and scrollable, while the management list comes in.
    check(device.wait(Until.gone(By.text("Search exercises")), UI_TIMEOUT_MS)) { "$menuItem did not open" }
    if (scroll) scrollContent()
    click(firstRow)
    requireObject(By.text(editorTitle))
    navigateUp()
    // The editor's name field shows the row's text too.
    check(device.wait(Until.gone(By.text(editorTitle)), UI_TIMEOUT_MS)) { "$editorTitle stayed open" }
    requireObject(firstRow)
    navigateUp()
    requireObject(By.desc(FIRST_EXERCISE))
}

internal fun MacrobenchmarkScope.navigateUp() {
    // A tap can miss while the screen is still coming in.
    device.waitForIdle()
    click(By.desc("Navigate up"))
    device.waitForIdle()
}

/**
 * Leaves the user with 20 gyms: the default one, one with its own equipment and plates, and others with everything
 * available. Does nothing when that is already so.
 */
fun MacrobenchmarkScope.ensureTwentyGyms() {
    openTopLevel("Plan")
    click(By.text("Gyms"))
    requireObject(By.descStartsWith("Actions for "))
    scrollUpTo(By.desc(DEFAULT_GYM_ACTIONS))
    if (!device.hasObject(By.desc("Actions for $CONFIGURED_GYM"))) {
        (1..OTHER_GYMS).forEach {
            startGym("Gym%02d".format(it))
            navigateUp()
            requireObject(By.desc(DEFAULT_GYM_ACTIONS))
        }
        createConfiguredGym()
    }
    openTopLevel("Home")
}

private fun MacrobenchmarkScope.startGym(name: String) {
    click(By.text("New gym"))
    requireObject(By.text("Name"))
    device.waitForIdle()
    device.executeShellCommand("input text $name")
    device.pressEnter()
    requireObject(By.text("Default gym"))
}

private fun MacrobenchmarkScope.createConfiguredGym() {
    startGym(CONFIGURED_GYM)
    click(By.text("Everything available"))
    requireObject(By.text("Equipment"))
    scrollDownTo(By.text("Unlimited plates"))
    click(By.text("Unlimited plates"))
    scrollDownTo(By.text("Add plate"))
    click(By.text("Add plate"))
    click(By.text("Plate weight"))
    device.waitForIdle()
    device.executeShellCommand("input text 20")
    device.pressEnter()
    click(By.text("Add"))
    check(device.wait(Until.gone(By.text("Plate weight")), UI_TIMEOUT_MS)) { "The plate was not added" }
    navigateUp()
    requireObject(By.desc("Actions for $CONFIGURED_GYM"))
}

// Scrolls the list of gyms and the editor of the configured one and opens its sheets, without changing anything.
private fun MacrobenchmarkScope.gymsJourney() {
    click(By.text("Gyms"))
    requireObject(By.descStartsWith("Actions for "))
    scrollContent()
    scrollUpTo(By.desc(DEFAULT_GYM_ACTIONS))
    click(By.text(CONFIGURED_GYM))
    requireObject(By.text("Default gym"))
    check(device.wait(Until.gone(By.desc(DEFAULT_GYM_ACTIONS)), UI_TIMEOUT_MS)) { "The gym editor did not open" }
    device.waitForIdle()
    openGymSheet(opener = By.text("Dumbbell"), content = By.text("Use default"))
    scrollContent()
    openGymSheet(opener = By.text("Add plate"), content = By.text("Plate weight"))
    navigateUp()
    requireObject(By.desc("Actions for $CONFIGURED_GYM"))
    // The bars are only surely back once the list is at its start.
    fling(Direction.UP)
}

private fun MacrobenchmarkScope.openGymSheet(
    opener: BySelector,
    content: BySelector,
) {
    scrollDownTo(opener)
    click(opener)
    requireObject(content)
    device.waitForIdle()
    device.pressBack()
    check(device.wait(Until.gone(content), UI_TIMEOUT_MS)) { "The sheet stayed open" }
}

// Needs a signed-in account. Opens the screen and leaves without deleting.
fun MacrobenchmarkScope.openAccountDeletion() {
    openTopLevel("Profile")
    retryWhenStale { requireObject(By.text("Delete account")).click() }
    requireObject(By.textStartsWith("I understand that my account"))
    device.pressBack()
    device.waitForIdle()
    openTopLevel("Home")
}

// Hides the default exercises and restores them, so it leaves them shown.
fun MacrobenchmarkScope.hideAndRestoreDefaults() {
    openTopLevel("Profile")
    click(By.desc("Settings"))
    scrollDownTo(By.text("Restore defaults"))
    click(By.text("Show default exercises"))
    val hidden = By.checkable(true).checked(false).hasDescendant(By.text("Show default exercises"))
    check(device.wait(Until.hasObject(hidden), UI_TIMEOUT_MS)) { "The default exercises stayed shown" }
    click(By.text("Restore defaults"))
    requireObject(By.text("Defaults restored"))
    device.pressBack()
    device.waitForIdle()
    openTopLevel("Home")
}

// Opens the preview of a file another app hands over, and leaves without importing.
fun MacrobenchmarkScope.openImportPreview() {
    openFileFromAnotherApp(SAMPLE_FILE_URI)
    requireObject(By.text("Landmine Press"))
    click(By.desc("Close import"))
    device.waitForIdle()
}

internal fun MacrobenchmarkScope.openFileFromAnotherApp(uri: String) {
    pressHome()
    // Started from here rather than by the shell, so that the app may see and read this package's file.
    InstrumentationRegistry.getInstrumentation().context.startActivity(
        Intent(Intent.ACTION_VIEW)
            .setClassName(TARGET_PACKAGE, "$TARGET_PACKAGE.MainActivity")
            .setDataAndType(Uri.parse(uri), "application/json")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
    )
}

// A top-level screen shows its label twice: as the top bar title and as the selected navigation item.
internal fun MacrobenchmarkScope.openTopLevel(label: String) {
    retryWhenStale { requireObject(By.text(label)).click() }
    val deadline = System.currentTimeMillis() + UI_TIMEOUT_MS
    while (device.findObjects(By.text(label)).size < TITLE_AND_NAVIGATION_LABEL) {
        check(System.currentTimeMillis() < deadline) { "Never reached $label" }
        Thread.sleep(POLL_INTERVAL_MS)
    }
}

// An emulator whose display is not rendering reports the app's view hierarchy but shows a black window and ignores
// taps, which would otherwise surface as confusing "not found" failures or meaningless frame timings. The app's own
// backgrounds (#EDF4F5, #1A1D12) are never pure black, so an all-black frame means the display is not rendering. Call it
// from setup, never from a measured block, because the capture is slow.
fun MacrobenchmarkScope.requireAppDrawn() {
    val screenshot = File(InstrumentationRegistry.getInstrumentation().context.cacheDir, "drawn-check.png")
    check(device.takeScreenshot(screenshot)) { "Could not capture the screen to check that the app has drawn" }
    val bitmap = checkNotNull(BitmapFactory.decodeFile(screenshot.path)) { "The screen capture is unreadable" }
    val drawn = bitmap.hasNonBlackPixel()
    bitmap.recycle()
    check(drawn) {
        "The app window is black: the emulator display is not rendering. Cold-boot the emulator without a snapshot."
    }
}

private fun Bitmap.hasNonBlackPixel(): Boolean =
    (1 until GRID_STEPS).any { row ->
        (1 until GRID_STEPS).any { column ->
            getPixel(width * column / GRID_STEPS, height * row / GRID_STEPS) != Color.BLACK
        }
    }

// A screen is not scrollable when its content fits the window, so the target may already be on screen.
internal fun MacrobenchmarkScope.scrollDownTo(target: BySelector) {
    scrollTo(target, Direction.DOWN)
    scrollClearOfBottomBars(target)
}

// The list also shows through behind the bottom bars, where a tap goes to the bar instead.
private fun MacrobenchmarkScope.scrollClearOfBottomBars(target: BySelector) {
    val lowest = device.displayHeight - device.displayHeight / BARS_PART
    if (requireObject(target).visibleBounds.bottom <= lowest || !device.hasObject(By.scrollable(true))) return
    retryWhenStale { contentList().scroll(Direction.DOWN, SHORT_SCROLL) }
    device.waitForIdle()
    requireObject(target)
}

internal fun MacrobenchmarkScope.scrollUpTo(target: BySelector) = scrollTo(target, Direction.UP)

private fun MacrobenchmarkScope.scrollTo(
    target: BySelector,
    direction: Direction,
) {
    repeat(GRID_STEPS) {
        if (device.hasObject(target)) return
        if (device.hasObject(By.scrollable(true))) fling(direction)
        device.waitForIdle()
    }
    requireObject(target)
}

internal fun MacrobenchmarkScope.scrollContent() {
    fling(Direction.DOWN)
    fling(Direction.UP)
}

private fun MacrobenchmarkScope.fling(direction: Direction) {
    retryWhenStale {
        contentList().fling(direction)
    }
    device.waitForIdle()
}

// The tallest scrollable is the content: the tabs and filter chips scroll sideways.
private fun MacrobenchmarkScope.contentList(): UiObject2 {
    requireObject(By.scrollable(true))
    val list = device.findObjects(By.scrollable(true)).maxBy { it.visibleBounds.height() }
    // The list goes on behind the bars, and a gesture that starts on a bar does not scroll it.
    val bars = device.displayHeight / BARS_PART
    val side = device.displayWidth / 5
    val top = maxOf(side, bars - list.visibleBounds.top)
    val bottom = maxOf(side, list.visibleBounds.bottom - (device.displayHeight - bars))
    list.setGestureMargins(side, top, side, bottom)
    return list
}

internal fun MacrobenchmarkScope.click(selector: BySelector) = retryWhenStale { requireObject(selector).click() }

internal fun MacrobenchmarkScope.requireObject(selector: BySelector): UiObject2 =
    checkNotNull(device.wait(Until.findObject(selector), UI_TIMEOUT_MS)) { "Not found on screen: $selector" }

// Compose recomposes the lists and bars while they are animating, which invalidates a found UiObject2 before it is used.
private fun retryWhenStale(action: () -> Unit) {
    repeat(STALE_RETRIES - 1) {
        try {
            return action()
        } catch (ignored: StaleObjectException) {
            // the next attempt finds the object again
        }
    }
    action()
}

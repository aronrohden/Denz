package dk.rohden.denz.benchmark

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.io.File

const val TARGET_PACKAGE = "dk.rohden.denz"

private const val UI_TIMEOUT_MS = 5_000L
private const val POLL_INTERVAL_MS = 100L
private const val TITLE_AND_NAVIGATION_LABEL = 2
private const val GRID_STEPS = 8
private const val STALE_RETRIES = 3

// The debounce after an edit and the sync run that follows it.
private const val SYNC_TIMEOUT_MS = 30_000L

fun MacrobenchmarkScope.launchHome() {
    device.wakeUp()
    pressHome()
    startActivityAndWait()
}

/**
 * Leaves the app signed in to a fake account whose changes the fake cloud refuses, so a changed name stays unsynced and
 * every app start runs a sync over it. Does nothing when that is already so.
 */
fun MacrobenchmarkScope.signInWithUnsyncedChanges() {
    pressHome()
    // FakeAuthClient reads the argument from the intent of the activity it signs in from.
    startActivityAndWait(
        Intent()
            .setClassName(TARGET_PACKAGE, "$TARGET_PACKAGE.MainActivity")
            .putExtra("fakeRefuseChanges", true),
    )
    openTopLevel("Profile")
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
    scrollPlaceholderContent()
    openTopLevel("Plan")
    // A Plan tab with rows to scroll.
    retryWhenStale { requireObject(By.text("Calendar")).click() }
    scrollPlaceholderContent()
    openTopLevel("Profile")
    retryWhenStale { requireObject(By.desc("Settings")).click() }
    requireObject(By.text("Settings"))
    scrollToAbout()
    retryWhenStale { requireObject(By.text("Open-source licences")).click() }
    retryWhenStale { requireObject(By.text("Apache License 2.0")).click() }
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

// Needs a signed-in account. Opens the screen and leaves without deleting.
fun MacrobenchmarkScope.openAccountDeletion() {
    openTopLevel("Profile")
    retryWhenStale { requireObject(By.text("Delete account")).click() }
    requireObject(By.textStartsWith("I understand that my account"))
    device.pressBack()
    device.waitForIdle()
    openTopLevel("Home")
}

// A top-level screen shows its label twice: as the top bar title and as the selected navigation item.
private fun MacrobenchmarkScope.openTopLevel(label: String) {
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

// Settings is not scrollable when its content fits the window, so About may already be on screen.
private fun MacrobenchmarkScope.scrollToAbout() {
    repeat(GRID_STEPS) {
        if (device.hasObject(By.text("About"))) return
        device.findObject(By.scrollable(true))?.let { list ->
            list.setGestureMargin(device.displayWidth / 5)
            list.fling(Direction.DOWN)
        }
        device.waitForIdle()
    }
    requireObject(By.text("About"))
}

private fun MacrobenchmarkScope.scrollPlaceholderContent() {
    flingPlaceholderContent(Direction.DOWN)
    flingPlaceholderContent(Direction.UP)
}

private fun MacrobenchmarkScope.flingPlaceholderContent(direction: Direction) {
    retryWhenStale {
        val list = requireObject(By.scrollable(true))
        list.setGestureMargin(device.displayWidth / 5)
        list.fling(direction)
    }
    device.waitForIdle()
}

private fun MacrobenchmarkScope.requireObject(selector: BySelector): UiObject2 =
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

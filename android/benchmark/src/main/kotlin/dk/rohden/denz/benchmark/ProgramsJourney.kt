package dk.rohden.denz.benchmark

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Until
import java.util.regex.Pattern
import kotlin.math.abs

private const val IMPORT_TIMEOUT_MS = 30_000L
private const val DRAG_STEPS = 100

// The part of a day's height that it is dragged further than needed.
private const val DRAG_MARGIN = 5
private const val EXERCISE = "Chest Press"

// Either what an empty tab offers or the heading of the drafts, so that the programs have been loaded.
private val PROGRAMS_SHOWN: BySelector = By.text(Pattern.compile("Start blank|Drafts"))
private val SESSION: BySelector = By.desc(Pattern.compile("P\\d D\\d S\\d, Day \\d.*"))
private val RECOVERY_COUNT: BySelector = By.text(Pattern.compile("\\d+ recovery warnings?"))
private val RECOVERY_PILL: BySelector = By.desc(Pattern.compile("Recovery warning: Chest.*"))

/** Imports the large program through the app's own import, unless it is there already. */
fun MacrobenchmarkScope.ensureLargeProgram() {
    openProgramsTab()
    requireObject(PROGRAMS_SHOWN)
    if (!device.hasObject(By.desc("Actions for $LARGE_PROGRAM"))) {
        openFileFromAnotherApp("$FILES_URI/$LARGE_PROGRAM_FILE_NAME")
        click(By.text("Import"))
        val imported = By.text("Imported $LARGE_PROGRAM")
        check(device.wait(Until.hasObject(imported), IMPORT_TIMEOUT_MS)) { "The large program was not imported" }
        click(By.text("Done"))
    }
    launchHome()
}

/** Opens, scrolls and drags in the large program, and opens one of its sessions and blocks. */
fun MacrobenchmarkScope.programsJourney() {
    openProgramsTab()
    click(By.text(LARGE_PROGRAM))
    requireObject(By.desc("Reorder Day 1"))
    openRecoveryWarningAndMoveDay()
    scrollUpTo(By.desc("Reorder Day 1"))
    refuseDraggedDay()
    // The later phases are folded until opened.
    openPhase("Phase 2")
    openPhase("Phase 3")
    scrollContent()
    openVisibleSession()
    val block = By.desc(Pattern.compile("Actions for .*$EXERCISE"))
    requireObject(block)
    check(device.wait(Until.gone(By.text("Program name")), IMPORT_TIMEOUT_MS)) { "The session did not open" }
    // Removing one repeated block is allowed, but passes through the gate and re-checks the recovery keys. Undone, so
    // that every iteration has the same program.
    click(block)
    click(By.text("Remove"))
    click(By.text("Undo"))
    check(device.wait(Until.gone(By.text("Undo")), IMPORT_TIMEOUT_MS)) { "The removal was not undone" }
    device.waitForIdle()
    scrollContent()
    // The title of a block is read as the exercise's full name.
    click(By.desc(Pattern.compile("(?!Actions|Reorder).*$EXERCISE")))
    requireObject(By.text("Edit exercise"))
    // The session is still there, and scrollable, while the editor comes in.
    check(device.wait(Until.gone(block), IMPORT_TIMEOUT_MS)) { "The block editor did not open" }
    device.waitForIdle()
    // Sets that are all the same fit on a tall screen.
    if (device.hasObject(By.scrollable(true))) scrollContent()
    navigateUp()
    requireObject(block)
    navigateUp()
    requireObject(SESSION)
    navigateUp()
    requireObject(By.desc("Actions for $LARGE_PROGRAM"))
    openTopLevel("Home")
}

private fun MacrobenchmarkScope.openProgramsTab() {
    openTopLevel("Plan")
    click(By.text("Programs"))
}

private fun MacrobenchmarkScope.openPhase(name: String) {
    scrollDownTo(By.text(name))
    click(By.text(name))
    device.waitForIdle()
}

// The session nearest the middle: one at an end of the list can be behind a bar, where a tap does not reach it.
private fun MacrobenchmarkScope.openVisibleSession() {
    requireObject(SESSION)
    device.waitForIdle()
    device.findObjects(SESSION).minBy { abs(it.visibleCenter.y - device.displayHeight / 2) }.click()
}

private fun MacrobenchmarkScope.openRecoveryWarningAndMoveDay() {
    click(RECOVERY_COUNT)
    requireObject(By.text("Recovery warnings"))
    click(By.text(Pattern.compile("P1 D.* · Day 1 · Phase 1")))
    requireObject(RECOVERY_PILL)
    click(RECOVERY_PILL)
    click(By.text("Move day"))
    requireObject(By.text(Pattern.compile("Move Day \\d+")))
    requireObject(By.textContains("Unavailable: would add a new conflict"))
    device.pressBack()
    device.waitForIdle()
}

private fun MacrobenchmarkScope.refuseDraggedDay() {
    device.waitForIdle()
    val handle = requireObject(By.desc("Reorder Day 1")).visibleCenter
    // Day 1 takes the place of Day 2 once it has moved by the height of Day 2, which grows with its recovery pills. The
    // days are equally tall. This also takes it to the end of the list, which then scrolls by itself.
    val dayHeight = requireObject(By.desc("Reorder Day 2")).visibleCenter.y - handle.y
    device.swipe(handle.x, handle.y, handle.x, handle.y + dayHeight + dayHeight / DRAG_MARGIN, DRAG_STEPS)
    requireObject(By.text("Not saved"))
    val modeOption = By.desc(Pattern.compile("Recovery check, Refuse(?:, Change)?"))
    if (device.hasObject(modeOption)) {
        click(modeOption)
        val detailedRefuseOption = By.desc("Recovery check, Refuse: Block new conflicts")
        if (device.hasObject(detailedRefuseOption)) click(detailedRefuseOption)
    }
    device.waitForIdle()
    device.pressBack()
    check(device.wait(Until.gone(By.text("Not saved")), IMPORT_TIMEOUT_MS)) { "The refusal sheet stayed open" }
}

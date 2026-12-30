package dk.rohden.denz.benchmark

import android.os.Trace
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.Until
import java.util.regex.Pattern

const val CALENDAR_FIRST_CONTENT_SECTION = "calendarFirstContent"

private const val MONTH_SWIPES = 12
private const val SWIPE_STEPS = 20
private const val IMPORT_TIMEOUT_MS = 30_000L
private const val CONTENT_TIMEOUT_MS = 5_000L

private val TODAYS_SESSION = "${calendarProgram(1)} · Session 1"

// The first sessions of all the programs are on the day they were started.
private val TODAY_CELL: BySelector =
    By.desc(Pattern.compile(".*, today, ${calendarProgram(1)}, Session 1, today.*"))

/** Imports the calendar programs and starts them today, unless they are there already. Start from [clearApp]. */
fun MacrobenchmarkScope.ensureCalendarPrograms() {
    openPrograms()
    requireObject(By.text(Pattern.compile("Start blank|Active")))
    if (device.hasObject(By.text("Active"))) return openTopLevel("Home")
    (1..CALENDAR_PROGRAMS).forEach { number ->
        openFileFromAnotherApp("$FILES_URI/${calendarProgramFileName(number)}")
        click(By.text("Import"))
        val imported = By.text("Imported ${calendarProgram(number)}")
        check(device.wait(Until.hasObject(imported), IMPORT_TIMEOUT_MS)) {
            "${calendarProgram(number)} was not imported"
        }
        click(By.text("Done"))
        launchHome()
        openPrograms()
        click(By.text(calendarProgram(number)))
        click(By.text("Start"))
        click(By.text("Start on this date"))
        check(device.wait(Until.gone(By.text("Start")), IMPORT_TIMEOUT_MS)) {
            "${calendarProgram(number)} was not started"
        }
        navigateUp()
        requireObject(By.desc("Actions for ${calendarProgram(number)}"))
    }
    openTopLevel("Home")
}

/** Swipes through a year of months, flings the list, and opens today's sheet and a session's preview. */
fun MacrobenchmarkScope.calendarJourney() {
    openTopLevel("Plan")
    // Plan comes back on the tab it was left on.
    click(By.text("Calendar"))
    requireObject(TODAY_CELL)
    repeat(MONTH_SWIPES) {
        val y = device.displayHeight / 2
        device.swipe(device.displayWidth * 4 / 5, y, device.displayWidth / 5, y, SWIPE_STEPS)
        device.waitForIdle()
    }
    check(!device.hasObject(TODAY_CELL)) { "The months did not turn" }
    click(By.text("Today"))
    requireObject(TODAY_CELL)
    click(By.text("List"))
    requireObject(By.text(TODAYS_SESSION))
    scrollContent()
    click(By.text("Month"))
    click(TODAY_CELL)
    click(By.text(TODAYS_SESSION))
    // The name alone is only on the preview.
    requireObject(By.text(calendarProgram(1)))
    navigateUp()
    requireObject(TODAY_CELL)
    openTopLevel("Home")
}

/**
 * Opens Plan, whose first tab is the calendar, and traces the time from the tap until today's sessions can be read. That
 * is later than the first content, and it includes reading the screen from this process, so it is an upper bound.
 */
fun MacrobenchmarkScope.openCalendar() {
    val plan = requireObject(By.text("Plan")).visibleCenter
    val configurator = Configurator.getInstance()
    val idleTimeout = configurator.waitForIdleTimeout
    // Every look at the screen would otherwise wait for half a second without a change.
    configurator.waitForIdleTimeout = 0
    try {
        device.click(plan.x, plan.y)
        val deadline = System.currentTimeMillis() + CONTENT_TIMEOUT_MS
        Trace.beginSection(CALENDAR_FIRST_CONTENT_SECTION)
        try {
            while (!device.hasObject(TODAY_CELL)) {
                check(System.currentTimeMillis() < deadline) { "The calendar did not show today's sessions" }
            }
        } finally {
            Trace.endSection()
        }
    } finally {
        configurator.waitForIdleTimeout = idleTimeout
    }
}

private fun MacrobenchmarkScope.openPrograms() {
    openTopLevel("Plan")
    click(By.text("Programs"))
}

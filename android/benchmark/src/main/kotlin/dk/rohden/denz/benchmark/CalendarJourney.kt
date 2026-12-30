package dk.rohden.denz.benchmark

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import java.util.regex.Pattern

private const val CALENDAR_PROGRAM_COUNT = 3
private const val MONTH_SWIPE_COUNT = 12
private const val IMPORT_TIMEOUT_MS = 30_000L
private const val CALENDAR_PROGRAM_FILE_PREFIX = "calendar-program-"
private const val CALENDAR_PROGRAM_FILE_SUFFIX = ".denz.json"
private const val FIRST_CALENDAR_SESSION = "Calendar Program 1 · Session 1"

/** Seeds three imported active programs with 60 planned sessions each. */
fun MacrobenchmarkScope.ensureCalendarPrograms() {
    openProgramsTab()
    for (programNumber in 1..CALENDAR_PROGRAM_COUNT) {
        val programName = "Calendar Program $programNumber"
        if (!device.hasObject(By.text(programName))) {
            openFileFromAnotherApp(
                "$FILES_URI/$CALENDAR_PROGRAM_FILE_PREFIX$programNumber$CALENDAR_PROGRAM_FILE_SUFFIX",
            )
            click(By.text("Import"))
            val imported = By.text("Imported $programName")
            check(device.wait(Until.hasObject(imported), IMPORT_TIMEOUT_MS)) {
                "$programName was not imported"
            }
            click(By.text("Done"))
        }

        openProgramsTab()
        click(By.text(programName))
        if (device.hasObject(By.text("Start"))) {
            click(By.text("Start"))
            requireObject(By.text("Choose a start date"))
            click(By.text("Start on this date"))
            check(device.wait(Until.gone(By.text("Choose a start date")), IMPORT_TIMEOUT_MS)) {
                "$programName did not start"
            }
        }
        navigateUp()
    }
    launchHome()
}

/** Exercises the three-program month, agenda, day sheet and session preview. */
fun MacrobenchmarkScope.calendarJourney() {
    openTopLevel("Plan")
    click(By.text("Calendar"))
    click(By.text("Month"))
    requireObject(By.text("Today"))

    val startX = device.displayWidth * 4 / 5
    val endX = device.displayWidth / 5
    val centerY = device.displayHeight / 2
    repeat(MONTH_SWIPE_COUNT) {
        device.swipe(startX, centerY, endX, centerY, 20)
        device.waitForIdle()
    }
    click(By.text("Today"))

    click(By.text("List"))
    requireObject(By.text(FIRST_CALENDAR_SESSION))
    scrollContent()

    click(By.text("Month"))
    val dayWithSession = By.desc(Pattern.compile(".*Calendar Program 1, Session 1.*"))
    click(dayWithSession)
    requireObject(By.text(FIRST_CALENDAR_SESSION))
    click(By.text(FIRST_CALENDAR_SESSION))
    requireObject(By.text("Calendar Program 1"))
    navigateUp()
    requireObject(By.text("Month"))
}

private fun MacrobenchmarkScope.openProgramsTab() {
    openTopLevel("Plan")
    click(By.text("Programs"))
}

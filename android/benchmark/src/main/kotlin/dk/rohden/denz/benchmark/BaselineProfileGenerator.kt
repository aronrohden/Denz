package dk.rohden.denz.benchmark

import androidx.benchmark.macro.junit4.BaselineProfileRule
import org.junit.Rule
import org.junit.Test

class BaselineProfileGenerator {
    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    @Test
    fun generate() {
        clearApp()
        baselineProfileRule.collect(packageName = TARGET_PACKAGE, includeInStartupProfile = true) {
            launchHome()
            requireAppDrawn()
            signInWithUnsyncedChanges()
            // The start of a signed-in app with a change to sync.
            killProcess()
            launchHome()
            ensureTwentyGyms()
            navigationAndScrollJourney()
            openAccountDeletion()
            hideAndRestoreDefaults()
            ensureLargeProgram()
            useRefuseRecoveryMode()
            programsJourney()
            openImportPreview()
        }
    }

    // On its own, because started programs change the lists that the journeys above expect.
    @Test
    fun generateCalendar() {
        clearApp()
        baselineProfileRule.collect(packageName = TARGET_PACKAGE) {
            launchHome()
            requireAppDrawn()
            ensureCalendarPrograms()
            calendarJourney()
        }
    }
}

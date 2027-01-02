package dk.rohden.denz.architecture

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEmpty
import com.lemonappdev.konsist.api.Konsist
import dk.rohden.denz.data.sync.SyncRegistry
import org.junit.Test

class ArchitectureTest {
    private val production = Konsist.scopeFromProduction(moduleName = "app")

    @Test
    fun productionScopeIncludesTheAppSources() {
        assertThat(production.files.map { it.name }).contains("HomeScreen")
        assertThat(production.files.map { it.name }).contains("MsalAuthClient")
        assertThat(production.files.map { it.name }).contains("FakeAuthClient")
    }

    @Test
    fun unitTestsMeasureElapsedTimeOnlyInTimingTests() {
        val unitTests =
            Konsist.scopeFromTest(moduleName = "app", sourceSetName = "test") +
                Konsist.scopeFromTest(moduleName = "app", sourceSetName = "testDebug")

        assertThat(unitTests.files.map { it.name }).contains("GymLookupTimingTest")
        assertThat(unitTests.files.map { it.name }).contains("StrictModeClassificationTest")
        assertThat(timingOutsideTimingTestViolations(unitTests)).isEmpty()
    }

    @Test
    fun productionCodeFollowsEveryArchitectureRule() {
        val rules =
            listOf(
                ::packageLayoutViolations,
                ::domainPurityViolations,
                ::recoveryArchitectureViolations,
                ::layerDirectionViolations,
                ::accountBoundaryViolations,
                ::dataPurityViolations,
                ::uiStorageViolations,
                ::directClockOrUuidViolations,
                ::loggingViolations,
                ::authLoggingViolations,
                ::signInPromptViolations,
                ::fakeSignInViolations,
                ::syncedQueryViolations,
                ::hiltModuleLocationViolations,
                ::entityColumnInfoViolations,
                ::viewModelViolations,
                ::uiStateViolations,
                ::blockingIoInUiViolations,
                ::dynamicColourViolations,
                ::colourLiteralViolations,
                ::materialIconsViolations,
                ::drawableReferenceViolations,
                ::experimentalOptInViolations,
                ::hardCodedTextViolations,
                ::syncApiViolations,
                ::deletionApiViolations,
                ::workManagerViolations,
                ::rawSqlViolations,
                ::syncLoggingViolations,
                ::nameBasedUuidViolations,
                ::defaultIdsCallerViolations,
                ::movementViolations,
                ::portableJsonViolations,
                ::portableFileViolations,
                ::streamOpeningViolations,
                ::portableDtoViolations,
                ::gymDomainViolations,
                ::timerDomainViolations,
                ::notificationApiViolations,
                ::notificationPosterViolations,
                ::pendingIntentViolations,
                ::notificationRuleViolations,
                ::gymChildDeletionViolations,
                ::programDomainViolations,
                ::bodyMapViolations,
                ::progressDomainViolations,
                ::progressDataViolations,
                ::chartLibraryViolations,
                ::programWriteViolations,
                ::scheduleWriteViolations,
                ::scheduleTimeSourceViolations,
                ::recordDomainViolations,
                ::recordEntityViolations,
            )

        assertThat(rules.flatMap { it(production) }).isEmpty()
        assertThat(recordSyncViolations(SyncRegistry().types)).isEmpty()
    }
}

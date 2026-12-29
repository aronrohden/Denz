package dk.rohden.denz.data.recovery

import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.testing.MasterDataFixture
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@OptIn(ExperimentalCoroutinesApi::class)
class RecoveryInputsReaderTest {
    private val data = MasterDataFixture()
    private val reader by lazy { RecoveryInputsReader(data.database, UnconfinedTestDispatcher()) }

    @After
    fun close() = data.close()

    @Test
    fun allThreeTagsCountAndArchivedGroupsRemainWhileDeletedGroupsAreDropped() =
        runBlocking {
            data.seed()
            val exerciseId = MasterDataFixture.exerciseId("incline_chest_press")
            val chestId = MasterDataFixture.defaultId("chest")
            val tricepsId = MasterDataFixture.defaultId("triceps")
            val neckId = MasterDataFixture.defaultId("neck")
            data.update(
                checkNotNull(data.exerciseRow(exerciseId)).copy(
                    primaryMuscleId = chestId,
                    secondaryMuscleId = tricepsId,
                    tertiaryMuscleId = neckId,
                ),
            )
            data.archive("Chest")
            data.delete("Neck")

            val inputs = reader.observe().first()

            assertThat(inputs.muscleIndex(chestId)).isNotNull()
            assertThat(inputs.exerciseWorks(exerciseId, chestId)).isEqualTo(true)
            assertThat(inputs.exerciseWorks(exerciseId, tricepsId)).isEqualTo(true)
            assertThat(inputs.exerciseWorks(exerciseId, neckId)).isEqualTo(false)
        }

    @Test
    fun deletedExercisesDoNotAppearInTheExerciseMuscleMap() =
        runBlocking {
            data.seed()
            val exerciseId = MasterDataFixture.exerciseId("incline_chest_press")
            data.deleteExercise(exerciseId)

            val inputs = reader.observe().first()

            assertThat(inputs.musclesForExercise(exerciseId).isEmpty).isEqualTo(true)
        }

    @Test
    fun invalidRecoveryPeriodsUseFortyEightHoursAndLargePeriodsClampAtOneHundredSixtyEight() =
        runBlocking {
            data.seed()
            val chestId = MasterDataFixture.defaultId("chest")
            val tricepsId = MasterDataFixture.defaultId("triceps")
            val frontDeltsId = MasterDataFixture.defaultId("front_delts")
            val calvesId = MasterDataFixture.defaultId("calves")
            data.update(checkNotNull(data.row(tricepsId)).copy(recoverySeconds = 500.0 * 3_600.0))
            data.update(checkNotNull(data.row(frontDeltsId)).copy(recoverySeconds = -3_600.0))
            data.update(checkNotNull(data.row(calvesId)).copy(recoverySeconds = 0.0))

            val inputs = reader.observe().first()

            assertThat(inputs.muscles.single { it.id == chestId }.recoveryHours).isEqualTo(48)
            assertThat(inputs.muscles.single { it.id == tricepsId }.recoveryHours).isEqualTo(168)
            assertThat(inputs.muscles.single { it.id == frontDeltsId }.recoveryHours).isEqualTo(48)
            assertThat(inputs.muscleIndex(calvesId)).isNull()
            assertThat(sanitizedRecoveryHours(Double.NaN)).isEqualTo(48)
            assertThat(sanitizedRecoveryHours(Double.POSITIVE_INFINITY)).isEqualTo(48)
        }

    @Test
    fun unknownModeActsAsWarnWithoutOverwritingItsStoredCode() =
        runBlocking {
            data.seed()
            data.preferences.setRecoveryMode(RecoveryMode.REFUSE)
            data.preferences.setCrossProgramRecovery(true)
            data.awaitWrites()
            val preferences = checkNotNull(data.preferencesRow())
            data.database.userPreferencesDao().update(preferences.copy(recoveryMode = "future-mode"))

            val inputs = reader.observe().first()

            assertThat(inputs.mode).isEqualTo(RecoveryMode.WARN)
            assertThat(inputs.crossProgramRecovery).isEqualTo(true)
            assertThat(checkNotNull(data.preferencesRow()).recoveryMode).isEqualTo("future-mode")
        }

    @Test
    fun inputVersionsIncreaseWhenLiveRecoveryDataChanges() =
        runBlocking {
            data.seed()
            val chestId = MasterDataFixture.defaultId("chest")
            val firstRead = reader.observe().first()
            val sameInputsReadAgain = reader.observe().first()
            assertThat(sameInputsReadAgain.version).isEqualTo(firstRead.version)

            reader.observe().test {
                val initial = awaitItem()
                assertThat(initial.version).isEqualTo(firstRead.version)
                data.repository.setRecoveryHours(chestId, 24)
                data.awaitWrites()
                val changed = awaitItem()

                assertThat(changed.version).isGreaterThan(initial.version)
                assertThat(changed.muscles.single { it.id == chestId }.recoveryHours).isEqualTo(24)
                cancelAndIgnoreRemainingEvents()
            }
        }
}

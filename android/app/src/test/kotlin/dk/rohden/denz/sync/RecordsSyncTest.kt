package dk.rohden.denz.sync

import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.isEqualTo
import dk.rohden.denz.data.masterdata.NewExercise
import dk.rohden.denz.data.records.RecordsRepository
import dk.rohden.denz.data.sync.SyncRegistry
import dk.rohden.denz.data.workout.WorkoutWriter
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.records.RecordKey
import dk.rohden.denz.domain.records.RecordTimeline
import dk.rohden.denz.domain.records.RecordType
import dk.rohden.denz.domain.records.RecordValue
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutState
import dk.rohden.denz.domain.workout.activeWorkout
import dk.rohden.denz.domain.workout.workoutExercise
import dk.rohden.denz.domain.workout.workoutSet
import dk.rohden.denz.testing.MasterDataFixture.Companion.defaultId
import dk.rohden.denz.testing.SyncDevice
import dk.rohden.denz.testing.SyncedLibrary
import dk.rohden.denz.testing.later
import dk.rohden.denz.testing.syncAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.UUID

private fun newId() = UUID.randomUUID().toString()

/** Each device works out its own records from the synced logs; none of them is uploaded. */
@RunWith(RobolectricTestRunner::class)
internal class RecordsSyncTest : TwoDeviceSyncFixture() {
    private val squat = newId()
    private val key = RecordKey(squat, null)

    private fun records(device: SyncDevice) =
        RecordsRepository(device.fixture.database, SyncedLibrary(device).exercises, Dispatchers.Default)

    private suspend fun log(kilograms: Double) {
        val set =
            workoutSet(newId(), status = SetStatus.Known.COMPLETED, values = SetValues(5, kilograms))
        val entry =
            workoutExercise(newId(), 0, set).copy(
                exerciseId = squat,
                optionId = null,
                plannedOptionId = null,
                trackingType = TrackingType.Known.REPS_WEIGHT,
                convention = WeightConvention.fromCode(WorkoutExercise.NO_CODE),
            )
        val workout =
            activeWorkout(entry).copy(
                id = newId(),
                state = WorkoutState.Known.COMPLETED,
                startedAt = phone.clock.instant(),
                ownerInstallId = newId(),
            )
        val writer = WorkoutWriter(phone.fixture.database, phone.fixture.queue, phone.clock)
        check(writer.insert(workout, writer.nextSequence()).await())
    }

    private fun RecordTimeline.shown() = current().all.map { Triple(it.type, it.value, it.source.setId) }

    @Test
    fun bothDevicesShowTheSameRecordAndNoRecordIsUploaded() =
        runTest {
            val phoneLibrary = SyncedLibrary(phone)
            phoneLibrary.seed()
            SyncedLibrary(tablet).seed()
            signInBoth()
            phoneLibrary.exercises.saveMovement(
                squat,
                "Barbell Squat",
                NewExercise(muscleIds = listOf(defaultId("chest"))),
            )
            phoneLibrary.await()
            later(serverClock, phone, tablet)
            log(100.0)
            syncAll(phone, tablet)

            records(tablet).observeTimelines(setOf(key)).test {
                assertThat(
                    awaitItem()
                        .getValue(key)
                        .current()
                        .main
                        ?.value,
                ).isEqualTo(RecordValue(100.0, 5))
                later(serverClock, phone, tablet)
                val pushesBefore = server.pushes.size

                log(120.0)
                syncAll(phone, tablet)

                var shown = awaitItem().getValue(key)
                while (shown.current().main?.value != RecordValue(120.0, 5)) shown = awaitItem().getValue(key)
                val onPhone =
                    records(phone)
                        .observeTimelines(setOf(key))
                        .first()
                        .getValue(key)
                assertThat(shown.shown()).isEqualTo(onPhone.shown())
                assertThat(shown.current()[RecordType.HEAVIEST]?.value).isEqualTo(RecordValue(120.0, 5))

                // The upload of the record set holds the logged facts, field for field, and nothing worked out.
                val uploaded = server.pushes.drop(pushesBefore).flatten()
                assertThat(uploaded.map { it.type }.distinct())
                    .containsExactlyInAnyOrder("workout_log", "workout_exercise", "workout_set")
                val declared = SyncRegistry().types.associate { type -> type.code to type.fields.map { it.name } }
                uploaded.forEach { row ->
                    assertThat((row.fields.keys - declared.getValue(row.type).toSet()).toList())
                        .isEqualTo(emptyList<String>())
                }
                cancelAndIgnoreRemainingEvents()
            }
        }
}

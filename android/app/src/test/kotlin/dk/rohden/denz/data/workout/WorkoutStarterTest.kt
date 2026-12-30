package dk.rohden.denz.data.workout

import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.TargetField
import dk.rohden.denz.domain.schedule.PerformedState
import dk.rohden.denz.domain.workout.AddExercise
import dk.rohden.denz.domain.workout.CompleteSet
import dk.rohden.denz.domain.workout.Discard
import dk.rohden.denz.domain.workout.Finish
import dk.rohden.denz.domain.workout.Reorder
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.SkipExercise
import dk.rohden.denz.domain.workout.SwitchOption
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.NOW
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.WorkoutFixture
import dk.rohden.denz.testing.sessionRow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class WorkoutStarterTest {
    private val data = MasterDataFixture()
    private val harness = ViewModelHarness(data)
    private val workouts = WorkoutFixture(data, harness)
    private val store = workouts.store
    private val bridge = workouts.bridge

    @After
    fun close() {
        harness.close()
        data.close()
    }

    private fun startPush(): String {
        val occurrence = workouts.startStrength()
        val id = checkNotNull(workouts.await { bridge.start(occurrence) })
        harness.awaitTrue { workouts.stored(id)?.sets?.size == 3 }
        return id
    }

    private fun plan() = workouts.first(data.programRepository.observeTree("strength"))

    @Test
    fun startingCopiesTheSessionWithItsInstantZoneAndGym() {
        val occurrence = workouts.startStrength()

        val id = checkNotNull(workouts.await { bridge.start(occurrence) })

        val workout = checkNotNull(store.workout.value)
        assertThat(workout.id).isEqualTo(id)
        assertThat(workout.occurrence).isEqualTo(occurrence)
        assertThat(workout.startedAt).isEqualTo(NOW)
        assertThat(workout.zoneId).isEqualTo("Europe/Copenhagen")
        assertThat(listOf(workout.name, workout.programName, workout.phaseName, workout.dayLabel))
            .isEqualTo(listOf("Push", "Strength", "Base", "Day 1"))
        assertThat(workout.gymName).isNotNull()
        assertThat(workout.exercises.map { it.exerciseId }).isEqualTo(listOf("press", "fly"))
        val press = workout.exercises.first()
        assertThat(press.planNote).isEqualTo("Slow")
        assertThat(press.optionId).isNotNull()
        assertThat(press.plannedOptionId).isEqualTo(press.optionId)
        assertThat(press.trackingType).isEqualTo(TrackingType.Known.REPS_WEIGHT)
        assertThat(press.sets.map { it.targets }).isEqualTo(List(2) { SetValues(8, 60.0) })
        harness.awaitTrue { workouts.stored(id)?.sets?.size == 3 }
        assertThat(workouts.stored(id)?.log?.ownerInstallId).isEqualTo(workouts.await { workouts.installId.get() })
    }

    @Test
    fun aSecondStartIsRefusedAndTheWorkoutReadsAsActive() {
        val occurrence = workouts.startStrength()
        assertThat(workouts.first(bridge.activeWorkout)).isFalse()
        assertThat(bridge.canStart).isTrue()
        val id = checkNotNull(workouts.await { bridge.start(occurrence) })

        assertThat(workouts.await { bridge.start(occurrence) }).isNull()
        assertThat(workouts.await { workouts.starter.startQuick() }).isNull()
        assertThat(store.workout.value?.id).isEqualTo(id)
        assertThat(workouts.first(bridge.activeWorkout)).isTrue()
    }

    @Test
    fun aSessionWithoutExercisesStartsEmpty() {
        val occurrence = workouts.startStrength()
        data.insertSessions(sessionRow("mobility", "strength", "push-day", position = 1, name = "Mobility"))

        workouts.await { bridge.start(occurrence.copy(sessionId = "mobility")) }

        assertThat(store.workout.value?.name).isEqualTo("Mobility")
        assertThat(
            store.workout.value
                ?.exercises
                .orEmpty(),
        ).isEmpty()
    }

    @Test
    fun aQuickWorkoutBelongsToNoPlan() {
        workouts.await { workouts.starter.startQuick() }

        val workout = checkNotNull(store.workout.value)
        assertThat(workout.name).isEqualTo("Quick workout")
        assertThat(workout.occurrence).isNull()
        assertThat(workout.exercises).isEmpty()
    }

    @Test
    fun aPlanEditedDuringAWorkoutLeavesTheWorkoutAsStarted() {
        val id = startPush()

        check(
            workouts.await {
                data.planWriter
                    .write("strength", PlanEdit.SetTargets("press-block", TargetField.REPS, mapOf("press-1" to 10.0)))
                    .await()
            },
        )

        assertThat(
            store.workout.value
                ?.exercises
                ?.first()
                ?.sets
                ?.map { it.targets.reps },
        ).isEqualTo(listOf<Int?>(8, 8))
        assertThat(checkNotNull(workouts.stored(id)).sets.map { it.targetReps }).isEqualTo(listOf<Int?>(8, 8, 8))
    }

    @Test
    fun aDeletedPlanLeavesThePastWorkoutWithItsNamesSetsAndTargets() {
        val id = startPush()
        store.apply(Finish())
        harness.awaitTrue { workouts.stored(id)?.log?.state == "completed" }

        checkNotNull(workouts.await { data.planWriter.delete("strength").await() })

        val kept = checkNotNull(workouts.stored(id)).toWorkout()
        assertThat(kept.discardedAt).isNull()
        assertThat(listOf(kept.name, kept.programName)).isEqualTo(listOf("Push", "Strength"))
        assertThat(kept.exercises.map { it.exerciseId }).isEqualTo(listOf("press", "fly"))
        assertThat(kept.exercises.flatMap { it.sets }.map { it.targets }).isEqualTo(List(3) { SetValues(8, 60.0) })
    }

    @Test
    fun whatIsDoneInAWorkoutNeverReachesThePlan() {
        startPush()
        val planned = plan()
        val (press, fly) = checkNotNull(store.workout.value).exercises

        store.apply(SwitchOption(press.id, "other", WeightConvention.Known.STACK))
        store.apply(AddExercise(added()))
        store.apply(Reorder.of(listOf(fly.id, press.id, "added")))
        store.apply(SkipExercise(fly.id))
        harness.awaitTrue {
            store.workout.value
                ?.let { workouts.stored(it.id) }
                ?.exercises
                ?.size == 3
        }

        assertThat(plan()).isEqualTo(planned)
    }

    private fun added() =
        WorkoutExercise(
            id = "added",
            position = 2,
            exerciseId = "press",
            optionId = null,
            plannedOptionId = null,
            blockId = null,
            trackingType = TrackingType.Known.REPS_WEIGHT,
            convention = WeightConvention.Known.STACK,
        )

    @Test
    fun aPerformedSessionCarriesWhatSchedulingReadsAndADiscardRemovesIt() {
        val occurrence = workouts.startStrength()
        val id = checkNotNull(workouts.await { bridge.start(occurrence) })
        harness.awaitTrue { workouts.stored(id) != null }
        val performed = { workouts.first(bridge.observePerformed(setOf(occurrence.runId))) }

        with(performed().single()) {
            assertThat(this.occurrence).isEqualTo(occurrence)
            assertThat(programId).isEqualTo("strength")
            assertThat(logId).isEqualTo(id)
            assertThat(startedAt).isEqualTo(NOW)
            assertThat(zoneId).isEqualTo("Europe/Copenhagen")
            assertThat(state).isEqualTo(PerformedState.STARTED)
            assertThat(displayName).isEqualTo("Push")
            assertThat(programName).isEqualTo("Strength")
            assertThat(exerciseIds).isEmpty()
        }

        val set =
            checkNotNull(store.workout.value)
                .exercises
                .first()
                .sets
                .first()
        store.apply(CompleteSet(set.id, SetValues(8, 60.0)))
        store.apply(Finish())
        harness.awaitTrue { workouts.stored(id)?.log?.state == "completed" }
        assertThat(performed().single().state).isEqualTo(PerformedState.COMPLETED)
        assertThat(performed().single().exerciseIds).isEqualTo(setOf("press"))

        store.apply(Discard())
        harness.awaitTrue { workouts.stored(id)?.log?.deletedAt != null }
        assertThat(performed()).isEmpty()
    }

    @Test
    fun aWorkoutCountsOnTheDateItHadWhereItWasStarted() {
        // 23:30 on 4 January in Copenhagen is 17:30 in New York.
        val day = LocalDate.of(2027, 1, 4).toEpochDay()
        workouts.await { workouts.starter.startQuick() }
        val id = checkNotNull(store.workout.value).id
        harness.awaitTrue { workouts.stored(id) != null }
        val lateEvening = java.time.Instant.parse("2027-01-04T22:30:00Z")
        val log = checkNotNull(workouts.stored(id)).log
        runBlocking { data.database.workoutDao().update(log.copy(startedAt = lateEvening)) }

        assertThat(workouts.first(bridge.observePerformedInRange(day, day)).map { it.logId }).isEqualTo(listOf(id))
        assertThat(workouts.first(bridge.observePerformedInRange(day + 1, day + 1))).isEmpty()
        assertThat(
            workouts.first(bridge.observePerformedInRange(LocalDate.MIN.toEpochDay(), LocalDate.MAX.toEpochDay())),
        ).isEqualTo(workouts.first(bridge.observePerformedInRange(day, day)))
    }
}

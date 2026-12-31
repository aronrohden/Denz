package dk.rohden.denz.domain.workout

import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.Block
import dk.rohden.denz.domain.program.PlanExercise
import dk.rohden.denz.domain.program.PlanOption
import dk.rohden.denz.domain.program.PlanSet
import dk.rohden.denz.domain.program.Session
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.SlotKey
import org.junit.Test

class SnapshotBuilderTest {
    private var nextId = 0
    private val newId = { "id${nextId++}" }
    private val start =
        WorkoutStart(
            name = "Push",
            startedAt = WORKOUT_START,
            zoneId = "Europe/Copenhagen",
            ownerInstallId = "install",
            gymId = "gym",
            gymName = "Central",
        )
    private val occurrence = OccurrenceKey("run", SlotKey("phase", 2, "day"), "session")

    private fun source(vararg blocks: Block) =
        PlannedSource(
            occurrence = occurrence,
            programId = "program",
            programName = "Strength",
            phaseName = "Base",
            dayLabel = "Day 1",
            session = Session("session", "Push", null, blocks.toList()),
        )

    private fun block(
        id: String,
        notes: String?,
        vararg sets: PlanSet,
    ) = Block(
        id = id,
        exerciseId = "exercise-$id",
        exercise =
            PlanExercise(
                id = "exercise-$id",
                cooldownSeconds = 90.0,
                options = listOf(option("first"), option("planned")),
                trackingType = TrackingType.Known.REPS_WEIGHT,
                name = ExerciseName("", "Press", "Press"),
            ),
        optionId = "planned",
        effectiveOptionId = "planned",
        notes = notes,
        customised = false,
        sets = sets.toList(),
    )

    private fun option(id: String) =
        PlanOption(id, WeightConvention.Known.PER_HAND, ExerciseName("", "Press $id", "Press $id"), incrementKg = 2.0)

    private fun planSet(
        id: String,
        kind: SetKind,
        weight: Double,
    ) = PlanSet(id, kind, 8, weight, null, null, cooldownSeconds = null, effectiveCooldownSeconds = 90.0)

    @Test
    fun aPlannedStartCopiesNamesBlocksOptionsNotesKindsTargetsAndCooldowns() {
        val workout =
            SnapshotBuilder.planned(
                start,
                source(
                    block(
                        "a",
                        "Slow",
                        planSet("s1", SetKind.Known.WORKING, 60.0),
                        planSet("s2", SetKind.Known.WARMUP, 20.0),
                    ),
                    block("b", null, planSet("s3", SetKind.Known.WORKING, 30.0)),
                ),
                newId,
            )

        assertThat(listOf(workout.name, workout.programName, workout.phaseName, workout.dayLabel))
            .isEqualTo(listOf("Push", "Strength", "Base", "Day 1"))
        assertThat(workout.occurrence).isEqualTo(occurrence)
        assertThat(workout.programId).isEqualTo("program")
        assertThat(workout.state).isEqualTo(WorkoutState.Known.ACTIVE)
        assertThat(workout.zoneId).isEqualTo("Europe/Copenhagen")
        assertThat(workout.startedAt).isEqualTo(WORKOUT_START)
        assertThat(workout.gymName).isEqualTo("Central")
        assertThat(workout.exercises.map { it.exerciseId }).isEqualTo(listOf("exercise-a", "exercise-b"))
        val first = workout.exercises.first()
        assertThat(first.optionId).isEqualTo("planned")
        assertThat(first.plannedOptionId).isEqualTo("planned")
        assertThat(first.blockId).isEqualTo("a")
        assertThat(first.planNote).isEqualTo("Slow")
        assertThat(first.trackingType).isEqualTo(TrackingType.Known.REPS_WEIGHT)
        assertThat(first.convention).isEqualTo(WeightConvention.Known.PER_HAND)
        assertThat(first.sets.map { it.kind }).isEqualTo(listOf(SetKind.Known.WARMUP, SetKind.Known.WORKING))
        assertThat(first.sets.map { it.targets })
            .isEqualTo(listOf(SetValues(8, 20.0), SetValues(8, 60.0)))
        assertThat(first.sets.map { it.cooldownSeconds }).isEqualTo(listOf(90.0, 90.0))
        assertThat(first.sets.map { it.status }.toSet()).isEqualTo(setOf(SetStatus.Known.PENDING))
        assertThat(first.sets.map { it.values }.toSet()).isEqualTo(setOf(SetValues()))
        assertThat(workout.currentExerciseId).isEqualTo(first.id)
    }

    @Test
    fun aQuickWorkoutBelongsToNoPlan() {
        val workout = SnapshotBuilder.quick(start.copy(name = "Quick workout"), newId)

        assertThat(workout.occurrence).isNull()
        assertThat(workout.programId).isNull()
        assertThat(workout.programName).isNull()
        assertThat(workout.name).isEqualTo("Quick workout")
        assertThat(workout.exercises).isEmpty()
        assertThat(workout.currentExerciseId).isNull()
    }
}

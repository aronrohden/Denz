package dk.rohden.denz.domain.records

import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutRules

/** The records with the workout in progress, which its finished history does not hold yet. */
object LiveRecords {
    /** For each exercise and option of [workout] that has a timeline, its records with the sets done in it. */
    fun evaluate(
        timelines: Map<RecordKey, RecordTimeline>,
        workout: Workout,
    ): Map<RecordKey, CurrentRecords> =
        workout.exercises
            .groupBy { it.recordKey }
            .mapNotNull { (key, entries) ->
                timelines[key]?.let { key to it.current().including(entries.flatMap { e -> done(workout, e) }) }
            }.toMap()

    private fun done(
        workout: Workout,
        entry: WorkoutExercise,
    ): List<RecordSet> =
        entry.sets
            .filter {
                it.kind == SetKind.Known.WORKING &&
                    it.status == SetStatus.Known.COMPLETED &&
                    WorkoutRules.isValid(it.values)
            }.map {
                RecordSet(
                    setId = it.id,
                    workoutId = workout.id,
                    startedAt = workout.startedAt,
                    completedAt = it.completedAt,
                    entryPosition = entry.position,
                    setPosition = it.position,
                    trackingType = entry.trackingType,
                    convention = entry.convention,
                    reps = it.values.reps,
                    weightKg = it.values.weightKg,
                    durationSeconds = it.values.durationSeconds,
                    distanceM = it.values.distanceM,
                )
            }
}

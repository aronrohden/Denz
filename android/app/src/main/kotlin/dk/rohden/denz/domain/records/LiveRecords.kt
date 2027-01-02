package dk.rohden.denz.domain.records

import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutRules

/** The records of an exercise and option during the workout in progress. */
data class LiveKeyRecords(
    /** With the sets done in the workout, which its finished history does not hold yet. */
    val records: CurrentRecords,
    /**
     * By set id, the records each set of the workout beat when it was done, in the order of [RecordType], so the first
     * is the one to name.
     */
    val beaten: Map<String, List<RecordEvent>>,
)

object LiveRecords {
    /** For each exercise and option of [workout] that has a timeline. */
    fun evaluate(
        timelines: Map<RecordKey, RecordTimeline>,
        workout: Workout,
    ): Map<RecordKey, LiveKeyRecords> =
        workout.exercises
            .groupBy { it.recordKey }
            .mapNotNull { (key, entries) ->
                timelines[key]?.let { timeline ->
                    val done = entries.flatMap { done(workout, it) }
                    // Against what there was before this workout, which an undone finish leaves stored for a moment.
                    val before = timeline.asOf(workout.startedAt, workout.id)
                    key to LiveKeyRecords(timeline.current().including(done), before.beatenBy(done))
                }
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

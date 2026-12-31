package dk.rohden.denz.domain.workout

/** The current exercise and set are derived from the stored pointer and the statuses. */
object CurrentRules {
    /**
     * The pointed-at exercise while it has pending sets, else the next one with pending sets, wrapping to the earlier
     * ones. Null when nothing is pending.
     */
    fun currentExercise(workout: Workout): WorkoutExercise? {
        val exercises = workout.exercises
        val start = exercises.indexOfFirst { it.id == workout.currentExerciseId }.coerceAtLeast(0)
        return exercises.indices
            .asSequence()
            .map { exercises[(start + it) % exercises.size] }
            .firstOrNull { it.hasPending }
    }

    /** The current exercise's first pending set in display order. */
    fun currentSet(workout: Workout): WorkoutSet? =
        currentExercise(workout)?.sets?.firstOrNull { it.status == SetStatus.Known.PENDING && !it.readOnly }
}

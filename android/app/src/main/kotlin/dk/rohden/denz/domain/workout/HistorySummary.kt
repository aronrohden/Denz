package dk.rohden.denz.domain.workout

/** What history is kept by: an exercise with the equipment it was done with. */
data class HistoryKey(
    val exerciseId: String,
    val optionId: String?,
)

val WorkoutExercise.historyKey: HistoryKey get() = HistoryKey(exerciseId, optionId)

/** A working set of a finished workout. */
data class PerformedSet(
    val workoutId: String,
    val status: SetStatus,
    val values: SetValues,
    /** The targets that applied to the equipment it was done with. */
    val targets: SetValues = SetValues(),
) {
    /** Values out of range are shown where they were logged, but count for nothing. */
    val counts: Boolean get() = status == SetStatus.Known.COMPLETED && WorkoutRules.isValid(values)
}

/** What the finished workouts tell about one [HistoryKey]. */
data class HistorySummary(
    /** Every working set, in order, of the workout the last result comes from. */
    val lastWorkout: List<PerformedSet> = emptyList(),
    /** The values of every completed set that counts, each once. */
    val completed: Set<SetValues> = emptySet(),
    val everDone: Boolean = false,
) {
    /** The completed sets of the last result, in order. */
    val lastResult: List<SetValues> get() = lastWorkout.filter { it.counts }.map { it.values }

    companion object {
        /** [history] is newest first, with each workout's sets together and in order. */
        fun of(history: List<PerformedSet>): HistorySummary =
            HistorySummary(
                lastWorkout = LastResultRule.lastWorkout(history),
                completed = history.filter { it.counts }.mapTo(mutableSetOf()) { it.values },
                everDone = history.any { it.status == SetStatus.Known.COMPLETED },
            )
    }
}

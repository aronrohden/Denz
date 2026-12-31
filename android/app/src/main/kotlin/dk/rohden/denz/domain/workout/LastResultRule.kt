package dk.rohden.denz.domain.workout

object LastResultRule {
    /** The sets of the most recent workout with a completed one that counts; [history] is newest first. */
    fun lastWorkout(history: List<PerformedSet>): List<PerformedSet> {
        val workoutId = history.firstOrNull { it.counts }?.workoutId ?: return emptyList()
        return history.filter { it.workoutId == workoutId }
    }

    /** The set at the same [position], or the last one when there were fewer. */
    fun at(
        lastResult: List<SetValues>,
        position: Int,
    ): SetValues? = lastResult.getOrNull(position) ?: lastResult.lastOrNull()
}

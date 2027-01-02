package dk.rohden.denz.domain.progress

/** A muscle group that an exercise is tagged with. */
data class MuscleRef(
    val id: String,
    val name: String,
    val defaultKey: String?,
)

/** How much of a set's volume each tag role gets: primary, secondary and tertiary. */
object MuscleShares {
    private val byRole = listOf(1.0, 0.5, 0.25)

    fun of(role: Int): Double = byRole.getOrElse(role) { 0.0 }

    val roles: Int get() = byRole.size
}

data class MuscleVolume(
    val muscle: MuscleRef,
    val volumeKg: Double,
    val sets: Int,
)

/** The muscle groups trained in some workouts, the most volume first. */
data class MuscleTotals(
    val muscles: List<MuscleVolume> = emptyList(),
    /** Some sets are left out of the volume until a bodyweight is known. */
    val needsBodyweight: Boolean = false,
) {
    companion object {
        /**
         * [tags] holds each exercise's muscle groups in role order, without missing, deleted or repeated ones, and
         * [bodyweightAt] tells the bodyweight in effect for a workout.
         */
        fun of(
            workouts: List<WorkoutAggregate>,
            tags: Map<String, List<MuscleRef>>,
            bodyweightAt: (WorkoutAggregate) -> Double?,
        ): MuscleTotals {
            val totals = linkedMapOf<String, MuscleVolume>()
            var needsBodyweight = false
            workouts.forEach { workout ->
                val volumes = workout.volumeByExercise(bodyweightAt(workout))
                needsBodyweight = needsBodyweight || volumes.values.any { it.bodyweightReps > 0 }
                workout.perExercise.forEach { (exerciseId, work) ->
                    val volume = volumes[exerciseId]?.kilograms ?: 0.0
                    tags[exerciseId].orEmpty().take(MuscleShares.roles).forEachIndexed { role, muscle ->
                        val so = totals[muscle.id] ?: MuscleVolume(muscle, 0.0, 0)
                        totals[muscle.id] =
                            MuscleVolume(muscle, so.volumeKg + volume * MuscleShares.of(role), so.sets + work.sets)
                    }
                }
            }
            val order =
                compareByDescending<MuscleVolume> { it.volumeKg }
                    .thenByDescending { it.sets }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.muscle.name }
                    .thenBy { it.muscle.id }
            return MuscleTotals(totals.values.sortedWith(order), needsBodyweight)
        }
    }
}

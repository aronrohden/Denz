package dk.rohden.denz.domain.workout

import dk.rohden.denz.domain.exercise.LoadRules
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import java.time.Instant

/** What a workout moved: reps times load, and the reps of the sets whose load is not known. */
data class Volume(
    val kilograms: Double = 0.0,
    /** Reps of sets that need a bodyweight that is not known. */
    val bodyweightReps: Int = 0,
)

object VolumeRules {
    /** Every completed set counts, warm-ups too. */
    fun volume(
        workout: Workout,
        bodyweightAt: (Instant) -> Double?,
    ): Volume {
        val bodyweight = bodyweightAt(workout.startedAt)
        var kilograms = 0.0
        var bodyweightReps = 0
        workout.exercises
            .filter { it.trackingType == TrackingType.Known.REPS_WEIGHT }
            .forEach { exercise ->
                val convention = exercise.convention as? WeightConvention.Known ?: return@forEach
                exercise.sets
                    .filter { it.status == SetStatus.Known.COMPLETED && WorkoutRules.isValid(it.values) }
                    .forEach sets@{ set ->
                        val reps = set.values.reps ?: return@sets
                        val entered = set.values.weightKg.takeIf { LoadRules.weightEntered(convention) }
                        if (LoadRules.weightEntered(convention) && entered == null) return@sets
                        val load = LoadRules.load(convention, entered ?: 0.0, bodyweight)
                        if (load == null) {
                            bodyweightReps += reps
                        } else {
                            // Assistance beyond the bodyweight never takes volume away.
                            kilograms += reps * load.coerceAtLeast(0.0)
                        }
                    }
            }
        return Volume(kilograms, bodyweightReps)
    }
}

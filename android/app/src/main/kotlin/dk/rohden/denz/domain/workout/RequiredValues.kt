package dk.rohden.denz.domain.workout

import dk.rohden.denz.domain.exercise.LoadRules
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention

/** A value of a set, in the order the fields are shown. */
enum class SetField { REPS, WEIGHT, DISTANCE, DURATION }

/** Which values a set needs to be completed. An unknown tracking type has none, and its sets cannot be completed. */
object RequiredValues {
    fun fields(
        trackingType: TrackingType,
        convention: WeightConvention,
    ): List<SetField> {
        val metrics = (trackingType as? TrackingType.Known)?.metrics ?: return emptyList()
        val entersWeight = (convention as? WeightConvention.Known)?.let(LoadRules::weightEntered) != false
        return listOfNotNull(
            SetField.REPS.takeIf { metrics.reps },
            SetField.WEIGHT.takeIf { metrics.weight && entersWeight },
            SetField.DISTANCE.takeIf { metrics.distance },
            SetField.DURATION.takeIf { metrics.time },
        )
    }

    fun fields(exercise: WorkoutExercise): List<SetField> = fields(exercise.trackingType, exercise.convention)

    fun missing(
        exercise: WorkoutExercise,
        values: SetValues,
    ): List<SetField> = fields(exercise).filter { values[it] == null }

    /** Only what the exercise records. */
    fun recorded(
        exercise: WorkoutExercise,
        values: SetValues,
    ): SetValues = fields(exercise).fold(SetValues()) { recorded, field -> recorded.with(field, values[field]) }
}

operator fun SetValues.get(field: SetField): Double? =
    when (field) {
        SetField.REPS -> reps?.toDouble()
        SetField.WEIGHT -> weightKg
        SetField.DISTANCE -> distanceM
        SetField.DURATION -> durationSeconds
    }

fun SetValues.with(
    field: SetField,
    value: Double?,
): SetValues =
    when (field) {
        SetField.REPS -> copy(reps = value?.toInt())
        SetField.WEIGHT -> copy(weightKg = value)
        SetField.DISTANCE -> copy(distanceM = value)
        SetField.DURATION -> copy(durationSeconds = value)
    }

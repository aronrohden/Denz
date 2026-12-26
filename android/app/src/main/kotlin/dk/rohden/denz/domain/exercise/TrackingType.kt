package dk.rohden.denz.domain.exercise

/** The values one set records. */
data class MetricSet(
    val reps: Boolean = false,
    val weight: Boolean = false,
    val time: Boolean = false,
    val distance: Boolean = false,
)

/** What a set must reach to count towards a personal record. */
enum class PbThresholdKind {
    MIN_REPS,
    MIN_DISTANCE,
    NONE,
}

/** The icon of an exercise. The [code] is what is stored and synced. */
enum class ExerciseIcon(
    val code: String,
) {
    REPS_WEIGHT("reps_weight"),
    REPS("reps"),
    DURATION("duration"),
    DISTANCE("distance"),
    DISTANCE_DURATION("distance_duration"),
    WEIGHT_DISTANCE("weight_distance"),
    CYCLING("cycling"),
    ROWING("rowing"),
    GYMNASTICS("gymnastics"),
    BODY("body"),
    STRETCHING("stretching"),
    KETTLEBELL("kettlebell"),
    ;

    companion object {
        fun fromCode(code: String?): ExerciseIcon? = entries.firstOrNull { it.code == code }
    }
}

/** How an exercise is tracked. The [code] is what is stored and synced. */
sealed interface TrackingType {
    val code: String

    enum class Known(
        override val code: String,
        val metrics: MetricSet,
        val defaultIcon: ExerciseIcon,
        val pbThreshold: PbThresholdKind,
    ) : TrackingType {
        REPS_WEIGHT(
            "reps_weight",
            MetricSet(reps = true, weight = true),
            ExerciseIcon.REPS_WEIGHT,
            PbThresholdKind.MIN_REPS,
        ),
        REPS("reps", MetricSet(reps = true), ExerciseIcon.REPS, PbThresholdKind.NONE),
        DURATION("duration", MetricSet(time = true), ExerciseIcon.DURATION, PbThresholdKind.NONE),
        DISTANCE("distance", MetricSet(distance = true), ExerciseIcon.DISTANCE, PbThresholdKind.NONE),
        DISTANCE_DURATION(
            "distance_duration",
            MetricSet(time = true, distance = true),
            ExerciseIcon.DISTANCE_DURATION,
            PbThresholdKind.MIN_DISTANCE,
        ),
        WEIGHT_DISTANCE(
            "weight_distance",
            MetricSet(weight = true, distance = true),
            ExerciseIcon.WEIGHT_DISTANCE,
            PbThresholdKind.MIN_DISTANCE,
        ),
    }

    /** A code from another app version, kept as it is so that logged numbers never change meaning. */
    data class Unknown(
        override val code: String,
    ) : TrackingType

    companion object {
        fun fromCode(code: String): TrackingType = Known.entries.firstOrNull { it.code == code } ?: Unknown(code)
    }
}

val TrackingType.hasPbThreshold: Boolean
    get() = this is TrackingType.Known && pbThreshold != PbThresholdKind.NONE

/** Also decides whether weight-entry conventions are shown and have any effect. */
val TrackingType.recordsWeight: Boolean
    get() = this is TrackingType.Known && metrics.weight

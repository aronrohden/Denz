package dk.rohden.denz.domain.progress

import dk.rohden.denz.domain.records.RecordKey

/** Where something on the Progress view leads. */
sealed interface ProgressLink {
    /** The trend of [key], with [metric] chosen and the point of [focusWorkoutId] marked where they are given. */
    data class Trend(
        val key: RecordKey,
        val metric: TrendMetric? = null,
        val focusWorkoutId: String? = null,
    ) : ProgressLink

    data class LogDetail(
        val workoutId: String,
    ) : ProgressLink

    /** A type-safe route that the feature giving the link has added to Home's graph. */
    data class Destination(
        val route: Any,
    ) : ProgressLink
}

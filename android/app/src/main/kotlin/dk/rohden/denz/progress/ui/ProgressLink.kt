package dk.rohden.denz.progress.ui

import dk.rohden.denz.domain.progress.TrendMetric
import dk.rohden.denz.domain.records.RecordKey

/** Where something on the Progress view leads. */
sealed interface ProgressLink {
    /** The trend of [key], with [metric] chosen and the point of [focusWorkoutId] marked where they are given. */
    data class Trend(
        val key: RecordKey,
        val metric: TrendMetric? = null,
        val focusWorkoutId: String? = null,
    ) : ProgressLink
}

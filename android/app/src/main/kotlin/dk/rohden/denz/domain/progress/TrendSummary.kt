package dk.rohden.denz.domain.progress

import dk.rohden.denz.domain.records.RecordEvent
import dk.rohden.denz.domain.records.RecordTimeline

/** What a trend adds up to, from the points of its range, which are not downsampled. */
data class TrendSummary(
    val count: Int,
    val first: Double?,
    val latest: Double?,
    val highest: Double?,
    val lowest: Double?,
    val records: Int,
    /** The record of the metric as it stands, or the main record where the metric has none. */
    val currentRecord: RecordEvent?,
) {
    /** From the first to the latest value; null with less than two points. */
    val change: Double? get() = if (count < 2) null else checkNotNull(latest) - checkNotNull(first)

    companion object {
        /** [points] are oldest first, and [timeline] is that of their exercise and option. */
        fun of(
            points: List<TrendPoint>,
            metric: TrendMetric,
            timeline: RecordTimeline,
        ): TrendSummary {
            val current = timeline.current()
            return TrendSummary(
                count = points.size,
                first = points.firstOrNull()?.value,
                latest = points.lastOrNull()?.value,
                highest = points.maxOfOrNull { it.value },
                lowest = points.minOfOrNull { it.value },
                records = points.count { it.isRecord },
                currentRecord = metric.recordType?.let(current::get) ?: current.main,
            )
        }
    }
}

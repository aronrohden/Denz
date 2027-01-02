package dk.rohden.denz.domain.progress

import dk.rohden.denz.domain.records.RecordEvent
import dk.rohden.denz.domain.records.RecordKey
import dk.rohden.denz.domain.records.RecordTimeline
import dk.rohden.denz.domain.records.RecordType
import java.time.Instant
import java.time.LocalDate

private const val DAYS = 30L

/** Something earned, which highlights list beside the records. */
interface Earned {
    val achievedAt: Instant
}

sealed interface Highlight<out A : Earned> {
    val at: Instant

    data class Record(
        val key: RecordKey,
        val event: RecordEvent,
        /** The date in the zone the workout was logged in. */
        val date: LocalDate,
        /** The trend metric the record marks; null when the trend has none for it. */
        val metric: TrendMetric?,
    ) : Highlight<Nothing> {
        override val at: Instant get() = event.source.completedAt ?: event.source.startedAt
    }

    data class Achievement<A : Earned>(
        val achievement: A,
    ) : Highlight<A> {
        override val at: Instant get() = achievement.achievedAt
    }
}

object Highlights {
    const val SHOWN = 5

    /** The dates that are recent when it is [today]. */
    fun window(today: LocalDate) = PeriodWindow(today.minusDays(DAYS - 1), today.plusDays(1))

    /**
     * The new records of the recent workouts, the latest of each exercise, option and type, and [achievements], newest
     * first. [workoutDates] gives the date of a workout by its id.
     */
    fun <A : Earned> select(
        timelines: Collection<RecordTimeline>,
        workoutDates: Map<String, LocalDate>,
        today: LocalDate,
        achievements: List<A>,
    ): List<Highlight<A>> {
        val window = window(today)
        val records =
            timelines.flatMap { timeline ->
                timeline.events
                    // A first value beats nothing, and most reps at a weight would crowd out the rest.
                    .filter { it.previous != null && it.type != RecordType.REPS_AT_WEIGHT }
                    .associateBy { it.type }
                    .values
                    .mapNotNull { event ->
                        val date = workoutDates[event.source.workoutId]?.takeIf { it in window }
                        date?.let { Highlight.Record(timeline.key, event, it, metricOf(event.type, timeline)) }
                    }
            }
        return (records + achievements.map { Highlight.Achievement(it) })
            .sortedWith(
                compareByDescending<Highlight<A>> { it.at }
                    .thenBy { (it as? Highlight.Record)?.event?.type }
                    .thenBy { (it as? Highlight.Record)?.key?.exerciseId },
            )
    }

    private fun metricOf(
        type: RecordType,
        timeline: RecordTimeline,
    ): TrendMetric? =
        timeline.setup?.let { setup ->
            TrendMetric.forKey(setup.trackingType, setup.convention).firstOrNull { it.recordType == type }
        }
}

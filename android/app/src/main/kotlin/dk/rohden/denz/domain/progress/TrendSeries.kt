package dk.rohden.denz.domain.progress

import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.records.Pace
import dk.rohden.denz.domain.records.RecordRules
import dk.rohden.denz.domain.records.RecordSet
import dk.rohden.denz.domain.records.RecordSetup
import dk.rohden.denz.domain.records.RecordTimeline
import dk.rohden.denz.domain.records.RecordType
import dk.rohden.denz.domain.records.RecordValue
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.WorkoutRules
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A completed set, warm-ups included, of one exercise and option in a finished workout. */
data class TrendSet(
    val set: RecordSet,
    val kind: SetKind,
    val zoneId: String,
)

data class TrendPoint(
    val workoutId: String,
    val startedAt: Instant,
    /** The date in the zone the workout was logged in. */
    val date: LocalDate,
    /** In the canonical unit of the metric's kind. */
    val value: Double,
    val isRecord: Boolean = false,
)

object TrendSeries {
    /**
     * One point per workout, oldest first. Only sets logged the way [setup] is now count, and a workout without a value
     * for [metric] has no point. [timeline] is that of the same exercise and option.
     */
    fun of(
        metric: TrendMetric,
        setup: RecordSetup,
        sets: List<TrendSet>,
        timeline: RecordTimeline,
        bodyweightAt: (Instant, ZoneId) -> Double?,
    ): List<TrendPoint> {
        val records =
            timeline.events
                .filter { it.type == metric.recordType && it.previous != null }
                .mapTo(mutableSetOf()) { it.source.workoutId }
        return sets
            .filter { setup.matches(it.set) && WorkoutRules.isValid(it.set.values) }
            .groupBy { it.set.workoutId }
            .mapNotNull { (workoutId, ofWorkout) ->
                val first = ofWorkout.first()
                val workout =
                    WorkoutAggregate.of(
                        workoutId,
                        first.set.startedAt,
                        first.zoneId,
                        ofWorkout.map { it.completed(timeline.key.exerciseId, timeline.key.optionId) },
                    )
                val value =
                    if (metric.isTotal) {
                        total(metric, workout, ofWorkout, bodyweightAt)
                    } else {
                        best(checkNotNull(metric.recordType), setup, ofWorkout)
                    }
                value?.let {
                    TrendPoint(workoutId, workout.startedAt, workout.localDate, it, workoutId in records)
                }
            }.sortedWith(compareBy<TrendPoint> { it.startedAt }.thenBy { it.workoutId })
    }

    // The same qualification as for records, so that a marker and its point always agree.
    private fun best(
        type: RecordType,
        setup: RecordSetup,
        sets: List<TrendSet>,
    ): Double? =
        sets
            .filter { it.kind != SetKind.Known.WARMUP }
            .mapNotNull { RecordRules.qualifying(it.set, setup.threshold)[type] }
            .reduceOrNull { best, value ->
                if (RecordRules.isBetter(type, value, best, setup.convention)) value else best
            }?.let { scalar(type, it) }

    private fun scalar(
        type: RecordType,
        value: RecordValue,
    ): Double? =
        when (type) {
            RecordType.E1RM -> {
                value.estimatedKg
            }

            RecordType.HEAVIEST, RecordType.LEAST_ASSISTANCE, RecordType.HEAVIEST_AT_DISTANCE -> {
                value.weightKg
            }

            RecordType.REPS_AT_WEIGHT, RecordType.MOST_REPS -> {
                value.reps?.toDouble()
            }

            RecordType.LONGEST_DURATION -> {
                value.durationSeconds
            }

            RecordType.LONGEST_DISTANCE -> {
                value.distanceM
            }

            RecordType.FASTEST_PACE -> {
                Pace.secondsPerMetre(checkNotNull(value.durationSeconds), checkNotNull(value.distanceM))
            }
        }

    private fun total(
        metric: TrendMetric,
        workout: WorkoutAggregate,
        sets: List<TrendSet>,
        bodyweightAt: (Instant, ZoneId) -> Double?,
    ): Double? {
        if (metric == TrendMetric.VOLUME) {
            val volume = workout.volume(bodyweightAt(workout.startedAt, workout.zone))
            // Without a bodyweight there is nothing to show, not a volume of zero.
            return volume.kilograms.takeIf { it > 0 || volume.bodyweightReps == 0 }
        }
        val values =
            sets.mapNotNull {
                when (metric) {
                    TrendMetric.TOTAL_REPS -> it.set.reps?.toDouble()
                    TrendMetric.TOTAL_DURATION -> it.set.durationSeconds
                    else -> it.set.distanceM
                }
            }
        return values.takeIf { it.isNotEmpty() }?.sum()
    }

    private val RecordSet.values: SetValues get() = SetValues(reps, weightKg, durationSeconds, distanceM)

    private fun TrendSet.completed(
        exerciseId: String,
        optionId: String?,
    ) = CompletedSet(exerciseId, optionId, set.trackingType, set.convention, kind, set.values)
}

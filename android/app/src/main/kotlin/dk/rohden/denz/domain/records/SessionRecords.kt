package dk.rohden.denz.domain.records

import dk.rohden.denz.domain.exercise.BetterDirection
import dk.rohden.denz.domain.exercise.LoadRules
import dk.rohden.denz.domain.exercise.WeightConvention

/** The new records of a workout for one exercise and option, in the order of [RecordType]. */
data class ExerciseNewRecords(
    val key: RecordKey,
    val convention: WeightConvention,
    /** The best new value of each type, each with what there was to beat before the workout. */
    val records: List<RecordEvent>,
)

/** What a workout set new records for, in the order of the timelines it is read from. */
data class SessionRecords(
    val exercises: List<ExerciseNewRecords>,
) {
    companion object {
        fun of(
            workoutId: String,
            timelines: Collection<RecordTimeline>,
        ) = SessionRecords(timelines.mapNotNull { newRecords(it, workoutId) })

        private fun newRecords(
            timeline: RecordTimeline,
            workoutId: String,
        ): ExerciseNewRecords? {
            val convention = timeline.setup?.convention ?: return null
            // Each record is better than the one before it, so the last one of a slot is the best.
            val best =
                timeline
                    .eventsOf(workoutId)
                    .filter { it.previous != null }
                    .associateBy { RecordSlot.of(it.type, it.value.weightKg) }
                    .values
            val (repsAtWeights, others) = best.partition { it.type == RecordType.REPS_AT_WEIGHT }
            val load = others.firstOrNull { it.type == RecordType.HEAVIEST || it.type == RecordType.LEAST_ASSISTANCE }
            // One rep record only, and not one of the set that is already named by its weight.
            val reps = hardest(repsAtWeights, convention)?.takeUnless { it.source.setId == load?.source?.setId }
            val records = (others + listOfNotNull(reps)).sortedBy { it.type }
            return ExerciseNewRecords(timeline.key, convention, records).takeIf { records.isNotEmpty() }
        }

        private fun hardest(
            events: List<RecordEvent>,
            convention: WeightConvention,
        ): RecordEvent? {
            val known = convention as? WeightConvention.Known
            return if (known != null && LoadRules.betterDirection(known) == BetterDirection.LOWER) {
                events.minByOrNull { checkNotNull(it.value.weightKg) }
            } else {
                events.maxByOrNull { checkNotNull(it.value.weightKg) }
            }
        }
    }
}

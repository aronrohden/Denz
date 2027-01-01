package dk.rohden.denz.notifications.pinned

import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.timer.RestClock
import dk.rohden.denz.domain.timer.RestTimer
import dk.rohden.denz.domain.workout.CurrentRules
import dk.rohden.denz.domain.workout.ExerciseStatus
import dk.rohden.denz.domain.workout.FirstTimeRule
import dk.rohden.denz.domain.workout.HistoryKey
import dk.rohden.denz.domain.workout.HistorySummary
import dk.rohden.denz.domain.workout.PrefillRules
import dk.rohden.denz.domain.workout.RequiredValues
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.StatusRules
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutSet
import dk.rohden.denz.domain.workout.historyKey
import java.time.Instant

/** Everything the card is made from, as it is at [now]. */
data class PinnedCardInputs(
    /** The active workout of this install. */
    val workout: Workout?,
    val rest: RestTimer?,
    val history: Map<HistoryKey, HistorySummary>,
    /** The category is on and Denz may post it. */
    val enabled: Boolean,
    /** The workout whose card the user swiped away. */
    val dismissedWorkoutId: String?,
    val now: Instant,
)

object PinnedCardRules {
    /** More segments than this are drawn by Android as one bar without statuses. */
    const val MAX_SEGMENTS = 10

    /** Null while there is to be no card. */
    fun model(
        inputs: PinnedCardInputs,
        nameOf: (WorkoutExercise) -> String?,
    ): PinnedCardModel? {
        val workout = inputs.workout
        if (workout == null || !inputs.enabled || workout.id == inputs.dismissedWorkoutId) return null
        val entry = CurrentRules.currentExercise(workout)
        val set = CurrentRules.currentSet(workout)
        val rest =
            inputs.rest?.takeIf { it.workoutId == workout.id && !RestClock.isOver(it, inputs.now) }
        val statuses = workout.exercises.map { StatusRules.exercise(it, entry?.id) }
        val (segments, currentSegment) =
            capped(
                workout.exercises.zip(statuses) { exercise, status ->
                    CardSegment(exercise.sets.size.coerceAtLeast(1), status)
                },
            )
        val sets = workout.exercises.flatMap { it.sets }
        return PinnedCardModel(
            workoutId = workout.id,
            title = workout.name,
            set = if (entry != null && set != null) cardSet(entry, set, nameOf(entry)) else null,
            rest = rest?.let { CardRest(it.id, it.endsAt) },
            counts =
                ExerciseCounts(
                    completed = statuses.count { it == ExerciseStatus.COMPLETED },
                    skipped = statuses.count { it == ExerciseStatus.SKIPPED },
                    total = statuses.size,
                ),
            segments = segments,
            currentSegment = currentSegment,
            resolvedSets =
                sets.count { it.status == SetStatus.Known.COMPLETED || it.status == SetStatus.Known.SKIPPED },
            totalSets = sets.size,
            startedAt = workout.startedAt,
            actions =
                CardActions(
                    setDone = setDoneValues(workout, inputs.history) != null,
                    skip =
                        when {
                            rest != null -> CardSkip.REST
                            set != null -> CardSkip.SET
                            else -> null
                        },
                ),
        )
    }

    /**
     * What SET DONE on the workout screen would record for the current set, or null when it cannot: there is no set to
     * complete or a value it needs cannot be prefilled.
     */
    fun setDoneValues(
        workout: Workout,
        history: Map<HistoryKey, HistorySummary>,
    ): SetValues? {
        val entry = CurrentRules.currentExercise(workout)?.takeUnless { it.readOnly }
        val set = CurrentRules.currentSet(workout)
        // Not read yet counts as not ready.
        val known = entry?.let { history[it.historyKey] }
        if (entry == null || set == null || known == null) return null
        val prefill = PrefillRules.prefill(entry, known.lastResult, FirstTimeRule.applies(known))
        val values = RequiredValues.recorded(entry, prefill.getValue(set.id))
        return values.takeIf { RequiredValues.missing(entry, it).isEmpty() }
    }

    private fun cardSet(
        entry: WorkoutExercise,
        set: WorkoutSet,
        name: String?,
    ): CardSet {
        val working = entry.sets.filter { it.kind != SetKind.Known.WARMUP }
        val number = working.indexOfFirst { it.id == set.id }.takeIf { it >= 0 }?.plus(1)
        return CardSet(set.id, entry.id, name, number, working.size)
    }

    /** Merges until the bar can hold them, and says where the current one ended up. */
    private fun capped(segments: List<CardSegment>): Pair<List<CardSegment>, Int?> {
        val merged = segments.toMutableList()
        while (merged.size > MAX_SEGMENTS) {
            val at = pairToMerge(merged)
            val first = merged[at]
            val second = merged.removeAt(at + 1)
            val status =
                when {
                    first.status == second.status -> first.status
                    ExerciseStatus.CURRENT in listOf(first.status, second.status) -> ExerciseStatus.CURRENT
                    else -> ExerciseStatus.PARTIAL
                }
            merged[at] = CardSegment(first.length + second.length, status)
        }
        return merged to merged.indexOfFirst { it.status == ExerciseStatus.CURRENT }.takeIf { it >= 0 }
    }

    /** The last two pending ones first, then the first two of one status, then the first two beside the current one. */
    private fun pairToMerge(segments: List<CardSegment>): Int {
        val pairs = 0 until segments.lastIndex
        return pairs.lastOrNull { i ->
            segments[i].status == ExerciseStatus.PENDING && segments[i + 1].status == ExerciseStatus.PENDING
        } ?: pairs.firstOrNull { segments[it].status == segments[it + 1].status }
            ?: pairs.first { i ->
                segments[i].status != ExerciseStatus.CURRENT && segments[i + 1].status != ExerciseStatus.CURRENT
            }
    }
}

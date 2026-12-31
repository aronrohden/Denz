package dk.rohden.denz.domain.workout

import dk.rohden.denz.domain.exercise.NameResult
import java.time.Instant

sealed interface NoteTarget {
    data object WholeWorkout : NoteTarget

    data class Exercise(
        val exerciseEntryId: String,
    ) : NoteTarget

    data class OfSet(
        val setId: String,
    ) : NoteTarget
}

data class EditNote(
    val target: NoteTarget,
    val note: String?,
) : WorkoutEdit() {
    override fun applies(workout: Workout) =
        WorkoutRules.isValidNote(note) &&
            when (target) {
                NoteTarget.WholeWorkout -> true
                is NoteTarget.Exercise -> workout.editableExercise(target.exerciseEntryId) != null
                is NoteTarget.OfSet -> workout.editableSet(target.setId) != null
            }

    override fun change(
        workout: Workout,
        now: Instant,
    ) = when (target) {
        NoteTarget.WholeWorkout -> workout.copy(note = note)
        is NoteTarget.Exercise -> workout.updateExercise(target.exerciseEntryId) { it.copy(note = note) }
        is NoteTarget.OfSet -> workout.updateSets(setOf(target.setId)) { it.copy(note = note) }
    }

    override fun revert(before: Workout) =
        EditNote(
            target,
            when (target) {
                NoteTarget.WholeWorkout -> before.note
                is NoteTarget.Exercise -> before.exercise(target.exerciseEntryId)?.note
                is NoteTarget.OfSet -> before.set(target.setId)?.note
            },
        )
}

data class SetGym(
    val gymId: String?,
    val gymName: String?,
) : WorkoutEdit() {
    override fun applies(workout: Workout) = true

    override fun change(
        workout: Workout,
        now: Instant,
    ) = workout.copy(gymId = gymId, gymName = gymName)

    override fun revert(before: Workout) = SetGym(before.gymId, before.gymName)
}

/** Only a quick workout is renamable; a planned one keeps the name of its session. */
data class Rename(
    val name: String,
) : WorkoutEdit() {
    override fun applies(workout: Workout): Boolean {
        val result = WorkoutRules.validateName(name)
        return workout.isQuick && result is NameResult.Valid
    }

    override fun change(
        workout: Workout,
        now: Instant,
    ) = workout.copy(name = (WorkoutRules.validateName(name) as NameResult.Valid).name)

    override fun revert(before: Workout) = Rename(before.name)
}

data class Finish(
    val finishedAt: Instant? = null,
) : WorkoutEdit() {
    override val isActivity get() = false

    override fun applies(workout: Workout) = workout.state == WorkoutState.Known.ACTIVE

    override fun change(
        workout: Workout,
        now: Instant,
    ) = workout.updateSets(workout.pendingSetIds()) { it.copy(status = SetStatus.Known.SKIPPED) }.copy(
        state = WorkoutState.Known.COMPLETED,
        finishedAt = finishedAt ?: now,
    )

    override fun revert(before: Workout) = Unfinish(before.pendingSetIds(), before.finishState)
}

data class AutoFinish(
    val at: Instant,
    val reason: AutoFinishReason,
) : WorkoutEdit() {
    override val isActivity get() = false

    override fun applies(workout: Workout) = workout.state == WorkoutState.Known.ACTIVE

    override fun change(
        workout: Workout,
        now: Instant,
    ): Workout {
        val skipped = workout.pendingSetIds()
        val exercises = workout.exercises.count { entry -> entry.sets.any { it.id in skipped } }
        return workout.updateSets(skipped) { it.copy(status = SetStatus.Known.SKIPPED) }.copy(
            state = WorkoutState.Known.AUTO_FINISHED,
            finishedAt = at,
            autoFinishReason = reason,
            // A synced workout can hold more exercises than the field may count.
            reviewCount = exercises.coerceAtMost(WorkoutRules.MAX_EXERCISES),
            reviewPending = exercises > 0,
        )
    }

    override fun revert(before: Workout) = Unfinish(before.pendingSetIds(), before.finishState)
}

/** What finishing sets on a workout. */
data class FinishState(
    val state: WorkoutState = WorkoutState.Known.ACTIVE,
    val finishedAt: Instant? = null,
    val autoFinishReason: AutoFinishReason? = null,
    val reviewPending: Boolean = false,
    val reviewCount: Int = 0,
)

/** Takes back a finish: the sets it skipped are pending again. */
data class Unfinish(
    val reopenSetIds: Set<String>,
    val restored: FinishState = FinishState(),
) : WorkoutEdit() {
    override fun applies(workout: Workout) = workout.state != WorkoutState.Known.ACTIVE

    override fun change(
        workout: Workout,
        now: Instant,
    ) = workout
        .updateSets(skippedOf(workout)) { it.copy(status = SetStatus.Known.PENDING) }
        .finishedAs(restored)

    override fun revert(before: Workout) = Refinish(skippedOf(before), before.finishState)

    private fun skippedOf(workout: Workout): Set<String> =
        reopenSetIds.filterTo(mutableSetOf()) { workout.set(it)?.status == SetStatus.Known.SKIPPED }
}

/** Takes back an [Unfinish]. */
data class Refinish(
    val skipSetIds: Set<String>,
    val finish: FinishState,
) : WorkoutEdit() {
    override val isActivity get() = false

    override fun applies(workout: Workout) = workout.state == WorkoutState.Known.ACTIVE

    override fun change(
        workout: Workout,
        now: Instant,
    ) = workout.updateSets(skipSetIds) { it.copy(status = SetStatus.Known.SKIPPED) }.finishedAs(finish)

    override fun revert(before: Workout) = Unfinish(skipSetIds, before.finishState)
}

data class Discard(
    val at: Instant? = null,
) : WorkoutEdit() {
    override val isActivity get() = false

    override val changesAnyWorkout get() = true

    override fun applies(workout: Workout) = workout.discardedAt == null

    override fun change(
        workout: Workout,
        now: Instant,
    ) = workout.copy(discardedAt = at ?: now)

    override fun revert(before: Workout) = Restore
}

data object Restore : WorkoutEdit() {
    override val isActivity get() = false

    override val changesAnyWorkout get() = true

    override fun applies(workout: Workout) = workout.discardedAt != null

    override fun change(
        workout: Workout,
        now: Instant,
    ) = workout.copy(discardedAt = null)

    override fun revert(before: Workout) = Discard(before.discardedAt)
}

/** Makes another install's active workout the one of [installId]. */
data class ContinueHere(
    val installId: String,
) : WorkoutEdit() {
    override fun applies(workout: Workout) =
        workout.state == WorkoutState.Known.ACTIVE && workout.ownerInstallId != installId

    override fun change(
        workout: Workout,
        now: Instant,
    ) = workout.copy(ownerInstallId = installId, continuedAt = now)

    override fun revert(before: Workout) = ContinueHere(before.ownerInstallId)
}

data class MarkReviewed(
    val reviewPending: Boolean = false,
) : WorkoutEdit() {
    override val isActivity get() = false

    override fun applies(workout: Workout) = workout.reviewPending != reviewPending

    override fun change(
        workout: Workout,
        now: Instant,
    ) = workout.copy(reviewPending = reviewPending)

    override fun revert(before: Workout) = MarkReviewed(before.reviewPending)
}

private fun Workout.pendingSetIds(): Set<String> =
    exercises.flatMapTo(mutableSetOf()) { entry ->
        entry.sets.filter { it.status == SetStatus.Known.PENDING }.map { it.id }
    }

private val Workout.finishState: FinishState
    get() = FinishState(state, finishedAt, autoFinishReason, reviewPending, reviewCount)

private fun Workout.finishedAs(finish: FinishState): Workout =
    copy(
        state = finish.state,
        finishedAt = finish.finishedAt,
        autoFinishReason = finish.autoFinishReason,
        reviewPending = finish.reviewPending,
        reviewCount = finish.reviewCount,
    )

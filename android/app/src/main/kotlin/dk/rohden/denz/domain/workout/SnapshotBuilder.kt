package dk.rohden.denz.domain.workout

import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.Block
import dk.rohden.denz.domain.program.NOTES_MAX_CODE_POINTS
import dk.rohden.denz.domain.program.PLAN_NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.program.PROGRAM_NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.program.PlanSet
import dk.rohden.denz.domain.program.Session
import dk.rohden.denz.domain.program.effectiveOption
import dk.rohden.denz.domain.schedule.OccurrenceKey
import java.time.Instant

/** What a workout records about its start, besides its exercises. */
data class WorkoutStart(
    val name: String,
    val startedAt: Instant,
    val zoneId: String,
    val ownerInstallId: String,
    val gymId: String? = null,
    val gymName: String? = null,
)

/** The planned session a workout is started from, with the names as they are shown now. */
data class PlannedSource(
    val occurrence: OccurrenceKey,
    val programId: String,
    val programName: String,
    val phaseName: String,
    val dayLabel: String,
    val session: Session,
)

/** Copies everything a workout needs from the plan, so that later plan edits never reach it. */
object SnapshotBuilder {
    fun quick(
        start: WorkoutStart,
        newId: () -> String,
    ): Workout = empty(newId(), start)

    fun planned(
        start: WorkoutStart,
        source: PlannedSource,
        newId: () -> String,
    ): Workout {
        val workout =
            empty(newId(), start).copy(
                occurrence = source.occurrence,
                programId = source.programId,
                programName = source.programName.cut(PROGRAM_NAME_MAX_CODE_POINTS),
                phaseName = source.phaseName.cut(PLAN_NAME_MAX_CODE_POINTS),
                dayLabel = source.dayLabel.cut(PLAN_NAME_MAX_CODE_POINTS),
                exercises =
                    source.session.blocks
                        .take(WorkoutRules.MAX_EXERCISES)
                        .mapIndexed { position, block -> exercise(block, position, newId) },
            )
        return workout.copy(currentExerciseId = CurrentRules.currentExercise(workout)?.id)
    }

    private fun empty(
        id: String,
        start: WorkoutStart,
    ) = Workout(
        id = id,
        occurrence = null,
        programId = null,
        name = start.name.cut(PROGRAM_NAME_MAX_CODE_POINTS),
        programName = null,
        phaseName = null,
        dayLabel = null,
        startedAt = start.startedAt,
        zoneId = start.zoneId,
        state = WorkoutState.Known.ACTIVE,
        lastActivityAt = start.startedAt,
        ownerInstallId = start.ownerInstallId,
        gymId = start.gymId,
        gymName = start.gymName?.cut(PLAN_NAME_MAX_CODE_POINTS),
    )

    private fun exercise(
        block: Block,
        position: Int,
        newId: () -> String,
    ): WorkoutExercise {
        val option = block.effectiveOption
        return WorkoutExercise(
            id = newId(),
            position = position,
            exerciseId = block.exerciseId,
            optionId = block.effectiveOptionId,
            plannedOptionId = block.effectiveOptionId,
            blockId = block.id,
            trackingType = block.exercise?.trackingType ?: TrackingType.fromCode(WorkoutExercise.NO_CODE),
            convention = option?.convention ?: WeightConvention.fromCode(WorkoutExercise.NO_CODE),
            planNote = block.notes?.cut(NOTES_MAX_CODE_POINTS),
            sets =
                block.sets
                    .take(WorkoutRules.MAX_SETS)
                    .mapIndexed { index, set -> set(set, index, newId) }
                    .sortedWith(setDisplayOrder),
        )
    }

    private fun set(
        planned: PlanSet,
        position: Int,
        newId: () -> String,
    ) = WorkoutSet(
        id = newId(),
        position = position,
        kind = planned.kind,
        targets = SetValues(planned.reps, planned.weightKg, planned.durationSeconds, planned.distanceM),
        cooldownSeconds = planned.effectiveCooldownSeconds,
    )

    private fun String.cut(maxCodePoints: Int): String =
        if (codePointCount(0, length) <= maxCodePoints) this else substring(0, offsetByCodePoints(0, maxCodePoints))
}

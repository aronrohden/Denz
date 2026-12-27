package dk.rohden.denz.data.program

import dk.rohden.denz.data.masterdata.ExerciseEntity
import dk.rohden.denz.data.masterdata.OptionWithEquipment
import dk.rohden.denz.domain.program.BlockRow
import dk.rohden.denz.domain.program.DayRow
import dk.rohden.denz.domain.program.PhaseRow
import dk.rohden.denz.domain.program.PlanExercise
import dk.rohden.denz.domain.program.ProgramRow
import dk.rohden.denz.domain.program.SessionRow
import dk.rohden.denz.domain.program.SetRow

internal fun ProgramEntity.toRow() = ProgramRow(id, name, lifecycle, creditName, defaultKey)

internal fun ProgramPhaseEntity.toRow() = PhaseRow(id, position, name, lengthKind, repeatCount, gapDays)

internal fun ProgramDayEntity.toRow() = DayRow(id, phaseId, position, rest)

internal fun ProgramSessionEntity.toRow() = SessionRow(id, dayId, position, name, timeOfDayMinutes)

internal fun ProgramBlockEntity.toRow() = BlockRow(id, sessionId, position, exerciseId, optionId, notes, customised)

internal fun ProgramSetEntity.toRow() =
    SetRow(id, blockId, position, kind, reps, weightKg, durationSeconds, distanceM, cooldownSeconds)

/** The exercises with their options that can be planned, which archived ones cannot. */
internal fun planExercises(
    exercises: List<ExerciseEntity>,
    options: List<OptionWithEquipment>,
): List<PlanExercise> {
    val byExercise =
        options
            .map { it.option }
            .filterNot { it.archived }
            .sortedWith(compareBy({ it.position }, { it.id }))
            .groupBy({ it.exerciseId }, { it.id })
    return exercises.map { PlanExercise(it.id, it.cooldownSeconds, byExercise[it.id].orEmpty()) }
}

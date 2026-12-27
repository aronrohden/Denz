package dk.rohden.denz.data.program

import dk.rohden.denz.data.masterdata.ExerciseLibrary
import dk.rohden.denz.domain.program.BlockRow
import dk.rohden.denz.domain.program.DayRow
import dk.rohden.denz.domain.program.PhaseRow
import dk.rohden.denz.domain.program.PlanExercise
import dk.rohden.denz.domain.program.PlanOption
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

/** What plans need of the exercises in [library]. [increments] are the default increments by equipment id. */
internal fun planExercises(
    library: ExerciseLibrary,
    increments: Map<String, Double?>,
): List<PlanExercise> =
    library.exercises.map { exercise ->
        PlanExercise(
            id = exercise.id,
            cooldownSeconds = exercise.cooldownSeconds.toDouble(),
            options =
                exercise.options.map {
                    PlanOption(
                        id = it.id,
                        convention = it.convention,
                        name = it.name,
                        incrementKg = increments[it.equipmentId],
                        equipmentId = it.equipmentId,
                        equipment = it.equipmentName,
                    )
                },
            trackingType = exercise.trackingType,
            name = exercise.name,
        )
    }

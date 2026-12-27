package dk.rohden.denz.domain.portable

import dk.rohden.denz.domain.exercise.MetricSet
import dk.rohden.denz.domain.program.Block
import dk.rohden.denz.domain.program.Day
import dk.rohden.denz.domain.program.Phase
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.PlanSet
import dk.rohden.denz.domain.program.Session
import dk.rohden.denz.domain.program.SetKind as PlanSetKind

/** What a block of a file stands for on this device. [metrics] are those of the exercise as the user has it. */
data class ImportedExercise(
    val exerciseId: String,
    val optionId: String?,
    val metrics: MetricSet,
)

/** The plan items of a checked file as new items of the app, each under a new id. */
class ImportedPlan(
    file: PortableFileV3,
    private val exercises: Map<String, ImportedExercise>,
    private val newId: () -> String,
) {
    private val routines = file.routines.associateBy { it.ref }
    private val sessions = file.sessions.associateBy { it.ref }
    private val blocks = file.exerciseBlocks.associateBy { it.ref }

    fun phase(ref: String): Phase {
        val routine = routines.getValue(ref)
        return Phase(
            id = newId(),
            name = routine.name?.trim()?.ifEmpty { null },
            length = PhaseLength.fromStored(routine.length, routine.repeatCount),
            gapDays = routine.gapDays,
            days = routine.days.map { day -> Day(newId(), day.rest, day.sessions.map(::session)) },
        )
    }

    fun session(ref: String): Session {
        val session = sessions.getValue(ref)
        return Session(
            id = newId(),
            name = session.name?.trim()?.ifEmpty { null },
            timeOfDayMinutes = session.timeOfDayMinutes,
            blocks = session.blocks.map(::block),
        )
    }

    fun block(ref: String): Block {
        val block = blocks.getValue(ref)
        val exercise = exercises.getValue(ref)
        val sets = block.sets.map { it.imported(exercise.metrics) }
        val working = sets.filter { it.kind == PlanSetKind.Known.WORKING }
        return Block(
            id = newId(),
            exerciseId = exercise.exerciseId,
            exercise = null,
            optionId = exercise.optionId,
            effectiveOptionId = exercise.optionId,
            notes = block.notes?.takeIf { it.isNotBlank() },
            customised = working.map { it.copy(id = "") }.distinct().size > 1,
            sets = sets,
        )
    }

    private fun SetV1.imported(metrics: MetricSet) =
        PlanSet(
            id = newId(),
            kind = PlanSetKind.fromCode(kind),
            reps = reps.takeIf { metrics.reps },
            weightKg = weightKg.takeIf { metrics.weight },
            durationSeconds = durationSeconds?.toDouble().takeIf { metrics.time },
            distanceM = distanceM.takeIf { metrics.distance },
            cooldownSeconds = cooldownSeconds?.toDouble(),
            effectiveCooldownSeconds = null,
        )
}

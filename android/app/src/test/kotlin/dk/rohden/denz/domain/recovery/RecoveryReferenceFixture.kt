package dk.rohden.denz.domain.recovery

import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.program.Block
import dk.rohden.denz.domain.program.Day
import dk.rohden.denz.domain.program.Lifecycle
import dk.rohden.denz.domain.program.Phase
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.PlanExercise
import dk.rohden.denz.domain.program.PlanSet
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.Session
import dk.rohden.denz.domain.program.SetKind

internal fun referenceProgram(
    phases: Int,
    days: Int,
    sessionsPerDay: Int,
    blocksPerSession: Int,
): Program =
    Program(
        id = "reference",
        name = "Reference",
        lifecycle = Lifecycle.Known.DRAFT,
        creditName = null,
        defaultKey = null,
        phases =
            List(phases) { phaseAt ->
                Phase(
                    "phase-$phaseAt",
                    null,
                    PhaseLength.Once,
                    0,
                    List(days) { dayAt ->
                        Day(
                            "phase-$phaseAt-day-$dayAt",
                            false,
                            List(sessionsPerDay) { sessionAt ->
                                val sessionId = "$phaseAt-$dayAt-$sessionAt"
                                Session(
                                    sessionId,
                                    null,
                                    7 * 60,
                                    List(blocksPerSession) { blockAt ->
                                        referenceBlock(sessionId, blockAt)
                                    },
                                )
                            },
                        )
                    },
                )
            },
    )

private fun referenceBlock(
    sessionId: String,
    blockAt: Int,
): Block {
    val exerciseId = "exercise-${blockAt % 4}"
    return Block(
        id = "$sessionId-$blockAt",
        exerciseId = exerciseId,
        exercise =
            PlanExercise(
                id = exerciseId,
                cooldownSeconds = 0.0,
                options = emptyList(),
                trackingType = TrackingType.Known.REPS_WEIGHT,
                name = ExerciseName("", exerciseId, exerciseId),
            ),
        optionId = null,
        effectiveOptionId = null,
        notes = null,
        customised = false,
        sets =
            List(6) { setAt ->
                PlanSet(
                    id = "$sessionId-$blockAt-set-$setAt",
                    kind = SetKind.Known.WORKING,
                    reps = 8,
                    weightKg = 60.0,
                    durationSeconds = null,
                    distanceM = null,
                    cooldownSeconds = null,
                    effectiveCooldownSeconds = null,
                )
            },
    )
}

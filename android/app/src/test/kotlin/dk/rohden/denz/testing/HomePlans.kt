package dk.rohden.denz.testing

import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.program.Block
import dk.rohden.denz.domain.program.PlanExercise
import dk.rohden.denz.domain.program.PlanSet
import dk.rohden.denz.domain.program.Session
import dk.rohden.denz.domain.program.SetKind

/** A session of one exercise, whose sets take [minutes] without any rest. */
internal fun plannedPlan(
    id: String,
    minutes: Int,
): Session =
    Session(
        id = id,
        name = id,
        timeOfDayMinutes = null,
        blocks =
            listOf(
                Block(
                    id = "block-$id",
                    exerciseId = "press",
                    exercise =
                        PlanExercise(
                            "press",
                            0.0,
                            emptyList(),
                            TrackingType.Known.DURATION,
                            ExerciseName("", "Press", "Press"),
                        ),
                    optionId = null,
                    effectiveOptionId = null,
                    notes = null,
                    customised = false,
                    sets =
                        listOf(
                            PlanSet("set-$id", SetKind.Known.WORKING, null, null, minutes * 60.0, null, 0.0, 0.0),
                        ),
                ),
            ),
    )

internal fun emptyPlan(id: String) = Session(id, id, null, emptyList())

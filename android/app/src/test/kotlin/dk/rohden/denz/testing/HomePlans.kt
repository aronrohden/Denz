package dk.rohden.denz.testing

import dk.rohden.denz.data.masterdata.Exercise
import dk.rohden.denz.data.masterdata.MuscleGroup
import dk.rohden.denz.domain.exercise.ExerciseIcon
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

/** A block of the exercise [exerciseId], with no sets. */
internal fun taggedBlock(exerciseId: String): Block =
    Block("block-$exerciseId", exerciseId, null, null, null, null, false, emptyList())

/** The default group of [slug], or one of the user's own without it. */
internal fun muscle(
    slug: String?,
    name: String,
) = MuscleGroup(
    id = slug ?: name,
    name = name,
    recoveryHours = 48,
    archived = false,
    defaultKey = slug?.let { "muscle.$it" },
)

/** An exercise with [muscles] as its tags, primary first. */
internal fun taggedExercise(
    id: String,
    vararg muscles: MuscleGroup,
) = Exercise(
    id = id,
    movement = id,
    variations = emptyList(),
    alternateNames = emptyList(),
    icon = ExerciseIcon.REPS_WEIGHT,
    pickedIcon = null,
    trackingType = TrackingType.Known.REPS_WEIGHT,
    muscles = muscles.toList(),
    cooldownSeconds = 90,
    archived = false,
    options = emptyList(),
    name = ExerciseName("", id, id),
)

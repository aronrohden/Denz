package dk.rohden.denz.portable.data

import dk.rohden.denz.data.masterdata.NewExercise
import dk.rohden.denz.data.masterdata.NewOption
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.exercise.AlternateNamesResult
import dk.rohden.denz.domain.exercise.ExerciseIcon
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.exercise.parseAlternateNames
import dk.rohden.denz.domain.portable.ExerciseV1
import dk.rohden.denz.domain.portable.OptionV1

/** An exercise of a file that an import adds. */
internal class NewExerciseRow(
    val id: String,
    val movement: String,
    val exercise: NewExercise,
)

/** [item] has passed the checks of the format, and [planned] holds the rows of what it refers to. */
internal fun newExerciseRow(
    item: ExerciseV1,
    planned: Map<String, PlannedRow>,
    ids: IdGenerator,
): NewExerciseRow =
    NewExerciseRow(
        id = ids.newId(),
        movement = item.movement.trim(),
        exercise = item.newExercise(idOf = { planned.getValue(it).id }, optionId = { ids.newId() }),
    )

/**
 * The values of a checked exercise. [idOf] gives the id of the item behind a reference, and [optionId] that of a new
 * option. Only the bundled default content gives its options an [optionKey].
 */
internal fun ExerciseV1.newExercise(
    idOf: (String) -> String,
    optionId: (OptionV1) -> String,
    optionKey: (OptionV1) -> String? = { null },
): NewExercise {
    val alternateNames = parseAlternateNames(alsoKnownAs.orEmpty()) as AlternateNamesResult.Valid
    return NewExercise(
        variationIds = variations.map(idOf).distinct(),
        alternateNames = alternateNames.names,
        muscleIds = muscles.map(idOf).distinct(),
        trackingType = TrackingType.fromCode(trackingType) as TrackingType.Known,
        icon = ExerciseIcon.fromCode(icon),
        cooldownSeconds = cooldownSeconds,
        // Two items of a file can stand for one of the user's, which must then be used once.
        options =
            options
                .distinctBy { idOf(it.equipment) to it.convention }
                .mapIndexed { position, option ->
                    NewOption(
                        id = optionId(option),
                        equipmentId = idOf(option.equipment),
                        convention = WeightConvention.fromCode(option.convention) as WeightConvention.Known,
                        position = position,
                        pbMinReps = option.pbMinReps,
                        pbMinDistanceM = option.pbMinDistanceM,
                        defaultKey = optionKey(option),
                    )
                },
    )
}

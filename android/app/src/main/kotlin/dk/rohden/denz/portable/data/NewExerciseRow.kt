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
): NewExerciseRow {
    val alternateNames = parseAlternateNames(item.alsoKnownAs.orEmpty()) as AlternateNamesResult.Valid
    // Two items of a file can stand for one of the user's, which must then be used once.
    val options =
        item.options
            .distinctBy { planned.getValue(it.equipment).id to it.convention }
            .mapIndexed { position, option ->
                NewOption(
                    id = ids.newId(),
                    equipmentId = planned.getValue(option.equipment).id,
                    convention = WeightConvention.fromCode(option.convention) as WeightConvention.Known,
                    position = position,
                    pbMinReps = option.pbMinReps,
                    pbMinDistanceM = option.pbMinDistanceM,
                )
            }
    return NewExerciseRow(
        id = ids.newId(),
        movement = item.movement.trim(),
        exercise =
            NewExercise(
                variationIds = item.variations.map { planned.getValue(it).id }.distinct(),
                alternateNames = alternateNames.names,
                muscleIds = item.muscles.map { planned.getValue(it).id }.distinct(),
                trackingType = TrackingType.fromCode(item.trackingType) as TrackingType.Known,
                icon = ExerciseIcon.fromCode(item.icon),
                cooldownSeconds = item.cooldownSeconds,
                options = options,
            ),
    )
}

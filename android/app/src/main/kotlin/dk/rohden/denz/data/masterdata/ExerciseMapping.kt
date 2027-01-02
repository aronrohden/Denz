package dk.rohden.denz.data.masterdata

import dk.rohden.denz.domain.exercise.ExerciseIcon
import dk.rohden.denz.domain.exercise.ExerciseNames
import dk.rohden.denz.domain.exercise.MOVEMENT_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.NameWords
import dk.rohden.denz.domain.exercise.NamedOption
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.exercise.cooldownSeconds
import dk.rohden.denz.domain.exercise.cutForDisplay
import dk.rohden.denz.domain.exercise.effectivePbThreshold
import dk.rohden.denz.domain.exercise.recoveryHours
import dk.rohden.denz.domain.exercise.resolveReferences

// How the stored rows are shown.

internal fun exerciseLibrary(
    exercises: List<ExerciseEntity>,
    options: List<OptionWithEquipment>,
    muscleGroups: List<MuscleGroupEntity>,
    variations: List<VariationEntity>,
    words: NameWords,
    pbMinRepsDefault: Int,
): ExerciseLibrary {
    val groups =
        muscleGroups.map {
            MuscleGroup(
                it.id,
                it.name.cutForDisplay(NAME_MAX_CODE_POINTS),
                recoveryHours(it.recoverySeconds),
                it.archived,
                it.defaultKey,
            )
        }
    val liveVariations = variations.map { Variation(it.id, it.name.cutForDisplay(NAME_MAX_CODE_POINTS), it.archived) }
    val groupsById = groups.associateBy { it.id }
    val variationsById = liveVariations.associateBy { it.id }
    val archivedByExercise =
        options
            .filter { it.option.archived }
            .groupBy({ it.option.exerciseId }) {
                ArchivedOption(
                    it.option.id,
                    it.option.equipmentId,
                    WeightConvention.fromCode(it.option.convention),
                    it.option.position,
                    it.option.pbMinReps,
                    it.option.pbMinDistanceM,
                )
            }
    val optionsByExercise =
        options
            .filterNot { it.option.archived }
            .sortedWith(compareBy({ it.option.position }, { it.option.id }))
            .groupBy { it.option.exerciseId }
    val exerciseIds = exercises.mapTo(mutableSetOf()) { it.id }
    return ExerciseLibrary(
        exercises =
            exercises.map {
                exercise(it, optionsByExercise[it.id].orEmpty(), groupsById, variationsById, words, pbMinRepsDefault)
                    .copy(archivedOptions = archivedByExercise[it.id].orEmpty())
            },
        muscleGroups = groups,
        variations = liveVariations,
        equipment =
            options
                // An option can arrive by sync before its exercise.
                .filter { it.option.exerciseId in exerciseIds }
                .distinctBy { it.option.equipmentId }
                .map { EquipmentInUse(it.option.equipmentId, it.shownName(), it.equipmentArchived) },
        pbMinRepsDefault = pbMinRepsDefault,
    )
}

private fun exercise(
    stored: ExerciseEntity,
    options: List<OptionWithEquipment>,
    groups: Map<String, MuscleGroup>,
    variations: Map<String, Variation>,
    words: NameWords,
    pbMinRepsDefault: Int,
): Exercise {
    val trackingType = TrackingType.fromCode(stored.trackingType)
    val chosenVariations = resolveReferences(listOf(stored.variation1Id, stored.variation2Id), variations)
    val variationNames = chosenVariations.map { it.name }
    val movement = stored.movement.cutForDisplay(MOVEMENT_MAX_CODE_POINTS)
    val named =
        options.map {
            NamedOption(
                id = it.option.id,
                equipment = it.shownName(),
                showInName = it.equipmentShowInName,
                convention = WeightConvention.fromCode(it.option.convention),
            )
        }
    val pickedIcon = ExerciseIcon.fromCode(stored.icon)
    return Exercise(
        id = stored.id,
        movement = movement,
        variations = chosenVariations,
        alternateNames =
            stored.alsoKnownAs
                ?.split(',')
                .orEmpty()
                .map { it.trim().cutForDisplay(MOVEMENT_MAX_CODE_POINTS) }
                .filter { it.isNotEmpty() },
        icon = pickedIcon ?: (trackingType as? TrackingType.Known)?.defaultIcon ?: ExerciseIcon.REPS_WEIGHT,
        pickedIcon = pickedIcon,
        trackingType = trackingType,
        muscles =
            resolveReferences(
                listOf(stored.primaryMuscleId, stored.secondaryMuscleId, stored.tertiaryMuscleId),
                groups,
            ),
        cooldownSeconds = cooldownSeconds(stored.cooldownSeconds),
        archived = stored.archived,
        options =
            named.zip(options) { option, row ->
                ExerciseOption(
                    id = option.id,
                    equipmentId = row.option.equipmentId,
                    convention = option.convention,
                    position = row.option.position,
                    name = ExerciseNames.name(variationNames, movement, trackingType, words, option, named),
                    equipmentName = option.equipment,
                    pbThreshold =
                        effectivePbThreshold(
                            trackingType,
                            row.option.pbMinReps,
                            row.option.pbMinDistanceM,
                            pbMinRepsDefault,
                        ),
                    ownPbMinReps = row.option.pbMinReps,
                    ownPbMinDistanceM = row.option.pbMinDistanceM,
                )
            },
        name = ExerciseNames.name(variationNames, movement, trackingType, words),
        defaultKey = stored.defaultKey,
    )
}

private fun OptionWithEquipment.shownName() = equipmentName.cutForDisplay(NAME_MAX_CODE_POINTS)

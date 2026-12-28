package dk.rohden.denz.domain.portable

import dk.rohden.denz.domain.exercise.ALTERNATE_NAMES_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.ALTERNATE_NAMES_MAX_COUNT
import dk.rohden.denz.domain.exercise.ALTERNATE_NAMES_SEPARATOR
import dk.rohden.denz.domain.exercise.COOLDOWN_SECONDS
import dk.rohden.denz.domain.exercise.COOLDOWN_STEP_SECONDS
import dk.rohden.denz.domain.exercise.ExerciseIcon
import dk.rohden.denz.domain.exercise.MOVEMENT_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.PB_MIN_REPS
import dk.rohden.denz.domain.exercise.ignoringCase
import dk.rohden.denz.domain.exercise.isValidPbDistanceM
import dk.rohden.denz.domain.exercise.recoveryHours
import dk.rohden.denz.domain.exercise.recoverySeconds
import kotlin.math.roundToInt

/** The exercises of a file with everything they use. */
internal class ExerciseSections(
    val muscleGroups: List<MuscleGroupV1>,
    val equipment: List<EquipmentV1>,
    val variations: List<VariationV1>,
    val exercises: List<ExerciseV1>,
    /** The reference of each exercise by its id. */
    val refs: Map<String, String>,
    /** The place of each option in its exercise's options, by the option's id. */
    val optionPlaces: Map<String, Int>,
)

/** [byId] is in the order the exercises have in the file. */
internal fun exerciseSections(byId: Map<String, StoredExercise>): ExerciseSections {
    val (muscles, variations, equipment) = dependenciesOf(byId.values)
    val options = usableOptions(byId, equipment)
    val used =
        options.values
            .flatten()
            .distinctBy { it.equipment.id }
            .associateBy { it.equipment.id }

    val muscleRefs = muscles.referenced("m")
    val equipmentRefs = equipment.filter { it.item.id in used }.referenced("q")
    val variationRefs = variations.referenced("v")
    val muscleRefById = muscleRefs.entries.associate { (dependency, ref) -> dependency.item.id to ref }
    val variationRefById = variationRefs.entries.associate { (dependency, ref) -> dependency.item.id to ref }
    val equipmentRefById = equipmentRefs.entries.associate { (dependency, ref) -> dependency.item.id to ref }
    val refs = byId.keys.withIndex().associate { (index, id) -> id to "x${index + 1}" }

    return ExerciseSections(
        muscleGroups =
            muscleRefs.map { (group, ref) ->
                MuscleGroupV1(
                    ref = ref,
                    defaultKey = group.defaultKey.ifValid(DefaultKeyPrefix.MUSCLE),
                    name = group.name,
                    recoverySeconds = recoverySeconds(recoveryHours(group.item.recoverySeconds)).toInt(),
                )
            },
        equipment =
            equipmentRefs.map { (dependency, ref) ->
                equipmentItem(ref, dependency, used.getValue(dependency.item.id).convention)
            },
        variations =
            variationRefs.map { (variation, ref) ->
                VariationV1(ref, variation.defaultKey.ifValid(DefaultKeyPrefix.VARIATION), variation.name)
            },
        exercises =
            byId.map { (id, exercise) ->
                exercise.item(
                    ref = refs.getValue(id),
                    muscles = exercise.muscles.mapNotNull { muscleRefById[it.id] },
                    variations = exercise.variations.mapNotNull { variationRefById[it.id] },
                    options = options.getValue(id).map { option(it, equipmentRefById.getValue(it.equipment.id)) },
                )
            },
        refs = refs,
        optionPlaces =
            options.values
                .flatMap { it.withIndex() }
                .associate { (place, option) -> option.id to place },
    )
}

private data class UsedDependencies(
    val muscles: List<Dependency<StoredMuscleGroup>>,
    val variations: List<Dependency<StoredVariation>>,
    val equipment: List<Dependency<StoredEquipment>>,
)

private fun dependenciesOf(all: Collection<StoredExercise>) =
    UsedDependencies(
        muscles =
            dependencies(
                all.flatMap { it.muscles }.distinctBy { it.id },
                StoredMuscleGroup::name,
                StoredMuscleGroup::defaultKey,
            ),
        variations =
            dependencies(
                all.flatMap { it.variations }.distinctBy { it.id },
                StoredVariation::name,
                StoredVariation::defaultKey,
            ),
        equipment =
            dependencies(
                all.flatMap { exercise -> exercise.options.map { it.equipment } }.distinctBy { it.id },
                StoredEquipment::name,
                StoredEquipment::defaultKey,
            ),
    )

// The options of each exercise that the file can hold.
private fun usableOptions(
    byId: Map<String, StoredExercise>,
    equipment: List<Dependency<StoredEquipment>>,
): Map<String, List<StoredOption>> {
    val usable = equipment.mapTo(mutableSetOf()) { it.item.id }
    return byId.mapValues { (_, exercise) ->
        exercise.options
            .filter { it.equipment.id in usable }
            .distinctBy { it.equipment.id to it.convention }
            .take(Limits.OPTIONS_PER_EXERCISE)
    }
}

private fun StoredExercise.item(
    ref: String,
    muscles: List<String>,
    variations: List<String>,
    options: List<OptionV1>,
) = ExerciseV1(
    ref = ref,
    defaultKey = defaultKey.ifValid(DefaultKeyPrefix.EXERCISE),
    movement = cleanedName(movement, MOVEMENT_MAX_CODE_POINTS),
    variations = variations,
    alsoKnownAs = alternateNames(alsoKnownAs),
    icon = ExerciseIcon.fromCode(icon)?.code,
    trackingType = trackingType,
    muscles = muscles,
    cooldownSeconds = cooldown(cooldownSeconds),
    options = options,
)

private fun option(
    option: StoredOption,
    equipmentRef: String,
) = OptionV1(
    equipment = equipmentRef,
    convention = option.convention,
    pbMinReps = option.pbMinReps?.takeIf { it in PB_MIN_REPS },
    pbMinDistanceM = option.pbMinDistanceM?.takeIf(::isValidPbDistanceM),
    defaultKey = option.defaultKey.ifValid(DefaultKeyPrefix.OPTION),
)

private fun alternateNames(stored: String?): String? =
    stored
        ?.split(',')
        .orEmpty()
        .map { cleanedName(it, MOVEMENT_MAX_CODE_POINTS) }
        .filter { it.isNotEmpty() }
        .distinctBy { it.ignoringCase() }
        .take(ALTERNATE_NAMES_MAX_COUNT)
        .runningReduce { joined, name -> joined + ALTERNATE_NAMES_SEPARATOR + name }
        .lastOrNull { it.codePointCount(0, it.length) <= ALTERNATE_NAMES_MAX_CODE_POINTS }

private fun cooldown(stored: Double): Int {
    val limited = stored.coerceIn(COOLDOWN_SECONDS.first.toDouble(), COOLDOWN_SECONDS.last.toDouble())
    return (limited / COOLDOWN_STEP_SECONDS).roundToInt() * COOLDOWN_STEP_SECONDS
}

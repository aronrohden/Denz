package dk.rohden.denz.domain.portable

import dk.rohden.denz.domain.exercise.ALTERNATE_NAMES_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.ALTERNATE_NAMES_MAX_COUNT
import dk.rohden.denz.domain.exercise.ALTERNATE_NAMES_SEPARATOR
import dk.rohden.denz.domain.exercise.COOLDOWN_SECONDS
import dk.rohden.denz.domain.exercise.COOLDOWN_STEP_SECONDS
import dk.rohden.denz.domain.exercise.ExerciseIcon
import dk.rohden.denz.domain.exercise.MOVEMENT_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.PB_MIN_REPS
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.exercise.ignoringCase
import dk.rohden.denz.domain.exercise.isValidIncrementKg
import dk.rohden.denz.domain.exercise.isValidPbDistanceM
import dk.rohden.denz.domain.exercise.recoveryHours
import dk.rohden.denz.domain.exercise.recoverySeconds
import kotlin.math.roundToInt

// The values of an exercise as they are stored, with what is deleted or missing already left out. The ids only tell
// the items apart and never reach the file.

data class StoredMuscleGroup(
    val id: String,
    val name: String,
    val recoverySeconds: Double,
    val defaultKey: String?,
)

data class StoredEquipment(
    val id: String,
    val name: String,
    val defaultConvention: String,
    val defaultIncrementKg: Double?,
    val showInName: Boolean,
    val defaultKey: String?,
)

data class StoredVariation(
    val id: String,
    val name: String,
    val defaultKey: String?,
)

data class StoredOption(
    val equipment: StoredEquipment,
    val convention: String,
    val pbMinReps: Int?,
    val pbMinDistanceM: Double?,
    val defaultKey: String?,
)

/** [muscles] are in role order, [variations] and [options] in the user's order. */
data class StoredExercise(
    val movement: String,
    val variations: List<StoredVariation>,
    val alsoKnownAs: String?,
    val icon: String?,
    val trackingType: String,
    val muscles: List<StoredMuscleGroup>,
    val cooldownSeconds: Double,
    val defaultKey: String?,
    val options: List<StoredOption>,
)

/**
 * The file that shares [exercise]. Values that the app would not let in are shortened, rounded or left out, so that
 * the file can always be imported.
 */
fun exerciseShareFile(exercise: StoredExercise): PortableFileV2 {
    val muscles = dependencies(exercise.muscles, StoredMuscleGroup::name, StoredMuscleGroup::defaultKey)
    val variations = dependencies(exercise.variations, StoredVariation::name, StoredVariation::defaultKey)
    val equipment =
        dependencies(
            exercise.options.map { it.equipment }.distinctBy { it.id },
            StoredEquipment::name,
            StoredEquipment::defaultKey,
        )
    val usable = equipment.mapTo(mutableSetOf()) { it.item.id }
    val options =
        exercise.options
            .filter { it.equipment.id in usable }
            .distinctBy { it.equipment.id to it.convention }
            .take(Limits.OPTIONS_PER_EXERCISE)
    val used = options.mapTo(mutableSetOf()) { it.equipment.id }

    val muscleRefs = muscles.referenced("m")
    val equipmentRefs = equipment.filter { it.item.id in used }.referenced("q")
    val variationRefs = variations.referenced("v")
    val equipmentRefById = equipmentRefs.entries.associate { (dependency, ref) -> dependency.item.id to ref }
    val root = RootV1(UnitType.EXERCISE.code, "x1")

    return PortableFileV2(
        format = SHARE_FORMAT,
        schemaVersion = SCHEMA_VERSION,
        root = root,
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
                equipmentItem(ref, dependency, options.first { it.equipment.id == dependency.item.id }.convention)
            },
        variations =
            variationRefs.map { (variation, ref) ->
                VariationV1(ref, variation.defaultKey.ifValid(DefaultKeyPrefix.VARIATION), variation.name)
            },
        exercises =
            listOf(
                ExerciseV1(
                    ref = root.ref,
                    defaultKey = exercise.defaultKey.ifValid(DefaultKeyPrefix.EXERCISE),
                    movement = cleanedName(exercise.movement, MOVEMENT_MAX_CODE_POINTS),
                    variations = variations.map { variationRefs.getValue(it) },
                    alsoKnownAs = alternateNames(exercise.alsoKnownAs),
                    icon = ExerciseIcon.fromCode(exercise.icon)?.code,
                    trackingType = exercise.trackingType,
                    muscles = muscles.map { muscleRefs.getValue(it) },
                    cooldownSeconds = cooldown(exercise.cooldownSeconds),
                    options = options.map { option(it, equipmentRefById.getValue(it.equipment.id)) },
                ),
            ),
    )
}

/** An item the shared unit uses, under the name the file gives it. */
internal data class Dependency<T>(
    val item: T,
    val name: String,
    val defaultKey: String?,
)

// One without a usable name is left out, and with it what refers to it.
internal fun <T> dependencies(
    items: List<T>,
    name: (T) -> String,
    defaultKey: (T) -> String?,
): List<Dependency<T>> =
    items.mapNotNull { item ->
        cleanedName(name(item), NAME_MAX_CODE_POINTS)
            .takeIf { it.isNotEmpty() }
            ?.let { Dependency(item, it, defaultKey(item)) }
    }

// The order of the section, which does not depend on the device: by name, then by default key.
internal fun <T> List<Dependency<T>>.referenced(prefix: String): Map<Dependency<T>, String> =
    sortedWith(compareBy<Dependency<T>> { it.name }.thenBy { it.defaultKey.orEmpty() })
        .mapIndexed { index, dependency -> dependency to "$prefix${index + 1}" }
        .toMap()

internal fun String?.ifValid(prefix: DefaultKeyPrefix): String? = this?.takeIf { isValidDefaultKey(it, prefix) }

internal fun equipmentItem(
    ref: String,
    equipment: Dependency<StoredEquipment>,
    fallbackConvention: String,
): EquipmentV1 {
    val stored = equipment.item
    val known = WeightConvention.fromCode(stored.defaultConvention) is WeightConvention.Known
    return EquipmentV1(
        ref = ref,
        defaultKey = equipment.defaultKey.ifValid(DefaultKeyPrefix.EQUIPMENT),
        name = equipment.name,
        defaultConvention = if (known) stored.defaultConvention else fallbackConvention,
        defaultIncrementKg = stored.defaultIncrementKg?.takeIf(::isValidIncrementKg),
        showInName = stored.showInName,
    )
}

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

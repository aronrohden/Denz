package dk.rohden.denz.domain.portable

import dk.rohden.denz.domain.exercise.NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.exercise.isValidIncrementKg
import dk.rohden.denz.domain.exercise.recoverySeconds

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
    val id: String,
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
fun exerciseShareFile(exercise: StoredExercise): PortableFileV3 {
    val sections = exerciseSections(mapOf("" to exercise))
    return PortableFileV3(
        format = SHARE_FORMAT,
        schemaVersion = SCHEMA_VERSION,
        root = RootV1(UnitType.EXERCISE.code, sections.refs.getValue("")),
        muscleGroups = sections.muscleGroups,
        equipment = sections.equipment,
        variations = sections.variations,
        exercises = sections.exercises,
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

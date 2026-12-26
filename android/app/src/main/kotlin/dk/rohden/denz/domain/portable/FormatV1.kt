package dk.rohden.denz.domain.portable

import kotlinx.serialization.Serializable

// Version 1 of the Denz file format. Fields are written in the order they are declared.

const val SHARE_FORMAT = "denz.share"
const val DEFAULTS_FORMAT = "denz.defaults"
const val SCHEMA_VERSION = 1

enum class UnitType(
    val code: String,
) {
    EXERCISE("exercise"),
    EXERCISE_BLOCK("exercise_block"),
    SESSION("session"),
    ROUTINE("routine"),
    PROGRAM("program"),
    GYM("gym"),
    ;

    companion object {
        fun fromCode(code: String): UnitType? = entries.firstOrNull { it.code == code }
    }
}

enum class SetKind(
    val code: String,
) {
    WARMUP("warmup"),
    WORKING("working"),
}

@Serializable
data class PortableFileV1(
    val format: String,
    val schemaVersion: Int,
    val root: RootV1? = null,
    val credit: CreditV1? = null,
    val defaultsVersion: Int? = null,
    val muscleGroups: List<MuscleGroupV1> = emptyList(),
    val equipment: List<EquipmentV1> = emptyList(),
    val variations: List<VariationV1> = emptyList(),
    val exercises: List<ExerciseV1> = emptyList(),
    val exerciseBlocks: List<ExerciseBlockV1> = emptyList(),
)

@Serializable
data class RootV1(
    val type: String,
    val ref: String,
)

@Serializable
data class CreditV1(
    val authorName: String,
)

/** An item that is known by its name. */
interface NamedItemV1 {
    val ref: String
    val defaultKey: String?
    val name: String
}

@Serializable
data class MuscleGroupV1(
    override val ref: String,
    override val defaultKey: String? = null,
    override val name: String,
    val recoverySeconds: Int,
) : NamedItemV1

@Serializable
data class EquipmentV1(
    override val ref: String,
    override val defaultKey: String? = null,
    override val name: String,
    val defaultConvention: String,
    val defaultIncrementKg: Double? = null,
    val showInName: Boolean,
) : NamedItemV1

@Serializable
data class VariationV1(
    override val ref: String,
    override val defaultKey: String? = null,
    override val name: String,
) : NamedItemV1

@Serializable
data class ExerciseV1(
    val ref: String,
    val defaultKey: String? = null,
    val movement: String,
    val variations: List<String>,
    val alsoKnownAs: String? = null,
    val icon: String? = null,
    val trackingType: String,
    val muscles: List<String>,
    val cooldownSeconds: Int,
    val options: List<OptionV1>,
)

@Serializable
data class OptionV1(
    val equipment: String,
    val convention: String,
    val pbMinReps: Int? = null,
    val pbMinDistanceM: Double? = null,
    val defaultKey: String? = null,
)

/** [option] is the place of the planned option in the exercise's options. */
@Serializable
data class ExerciseBlockV1(
    val ref: String,
    val exercise: String,
    val option: Int? = null,
    val notes: String? = null,
    val sets: List<SetV1>,
)

@Serializable
data class SetV1(
    val kind: String,
    val reps: Int? = null,
    val weightKg: Double? = null,
    val durationSeconds: Int? = null,
    val distanceM: Double? = null,
    val cooldownSeconds: Int? = null,
)

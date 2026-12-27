package dk.rohden.denz.domain.portable

import kotlinx.serialization.Serializable

// Version 2 of the Denz file format, the current one. It adds the gyms to version 1, whose items it keeps unchanged.

const val SCHEMA_VERSION = 2

@Serializable
data class PortableFileV2(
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
    val gyms: List<GymV2> = emptyList(),
)

@Serializable
data class GymV2(
    override val ref: String,
    override val defaultKey: String? = null,
    override val name: String,
    val everythingAvailable: Boolean,
    val platesUnlimited: Boolean,
    val equipment: List<GymEquipmentV2> = emptyList(),
    val plates: List<PlateV2> = emptyList(),
) : NamedItemV1

/** [equipment] is the reference of an item of the file's equipment. The range is all three values or none. */
@Serializable
data class GymEquipmentV2(
    val equipment: String,
    val available: Boolean,
    val rangeFromKg: Double? = null,
    val rangeToKg: Double? = null,
    val rangeStepKg: Double? = null,
    val barWeightKg: Double? = null,
)

@Serializable
data class PlateV2(
    val weightKg: Double,
    val pairs: Int,
)

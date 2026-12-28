package dk.rohden.denz.domain.portable

import kotlinx.serialization.Serializable

// Version 3 of the Denz file format, the current one. It adds the plans to version 2, whose items it keeps unchanged.
// A plan item refers to the items below it, and each of those has that one parent only.

const val SCHEMA_VERSION = 3

@Serializable
data class PortableFileV3(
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
    val programs: List<ProgramV3> = emptyList(),
    val routines: List<RoutineV3> = emptyList(),
    val sessions: List<SessionV3> = emptyList(),
)

/** [phases] are references of routines, in order. */
@Serializable
data class ProgramV3(
    val ref: String,
    val name: String,
    val phases: List<String>,
    /** Only the programs of the default content have one. */
    val defaultKey: String? = null,
)

/** A phase of a program. [length] is `once`, `repeat` with a [repeatCount], or `forever`. */
@Serializable
data class RoutineV3(
    val ref: String,
    val name: String? = null,
    val length: String,
    val repeatCount: Int? = null,
    val gapDays: Int,
    val days: List<RoutineDayV3>,
)

@Serializable
data class RoutineDayV3(
    val rest: Boolean,
    val sessions: List<String> = emptyList(),
)

/** [blocks] are references of exercise blocks, in order. */
@Serializable
data class SessionV3(
    val ref: String,
    val name: String? = null,
    val timeOfDayMinutes: Int? = null,
    val blocks: List<String> = emptyList(),
)

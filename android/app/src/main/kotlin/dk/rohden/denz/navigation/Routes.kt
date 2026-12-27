package dk.rohden.denz.navigation

import kotlinx.serialization.Serializable

/** A nested navigation graph that backs one top-level destination. */
sealed interface TopLevelGraph

/** The root screen of a top-level graph. */
sealed interface TopLevelRoot

@Serializable
data object HomeGraph : TopLevelGraph

@Serializable
data object HomeRoute : TopLevelRoot

@Serializable
data object PlanGraph : TopLevelGraph

@Serializable
data object PlanRoute : TopLevelRoot

/** A null id adds an exercise, which can start with a movement. */
@Serializable
data class ExerciseEditorRoute(
    val exerciseId: String? = null,
    val initialMovement: String? = null,
)

@Serializable
data object MuscleGroupsRoute

/** A null id adds a muscle group. */
@Serializable
data class MuscleGroupEditorRoute(
    val muscleGroupId: String? = null,
)

/** A null id adds an equipment type. */
@Serializable
data class EquipmentEditorRoute(
    val equipmentId: String? = null,
)

@Serializable
data object EquipmentListRoute

@Serializable
data object VariationsRoute

/** A null id adds a variation. */
@Serializable
data class VariationEditorRoute(
    val variationId: String? = null,
)

/** A null id adds a gym. */
@Serializable
data class GymEditorRoute(
    val gymId: String? = null,
)

/** The graph of the editor of one program. */
@Serializable
data class ProgramEditorRoute(
    val programId: String,
)

@Serializable
data object ProgramHomeRoute

@Serializable
data class SessionEditorRoute(
    val sessionId: String,
)

@Serializable
data class BlockEditorRoute(
    val blockId: String,
)

/** The import of the file behind [source]; null stands for a file that cannot be opened. */
@Serializable
data class ImportRoute(
    val source: String? = null,
)

@Serializable
data object ProfileGraph : TopLevelGraph

@Serializable
data object ProfileRoute : TopLevelRoot

@Serializable
data object SettingsRoute

@Serializable
data object AccountDeletionRoute

@Serializable
data object LicencesRoute

@Serializable
data class LicenceRoute(
    val identifier: String,
)

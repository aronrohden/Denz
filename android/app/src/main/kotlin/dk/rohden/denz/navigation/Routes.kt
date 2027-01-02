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

/** Read-only preview for one projected occurrence in the current run. */
@Serializable
data class SessionPreviewDestination(
    val runId: String,
    val phaseId: String,
    val iteration: Int,
    val dayId: String,
    val sessionId: String,
)

/** The trend of an exercise and option. [metric] and [focusWorkoutId] choose what it opens with. */
@Serializable
data class TrendDestination(
    val exerciseId: String,
    val optionId: String? = null,
    val metric: String? = null,
    val focusWorkoutId: String? = null,
)

@Serializable
data object AllExercisesRoute

/** The focus screen of a workout, outside the navigation bar. */
@Serializable
data class WorkoutRoute(
    val workoutId: String,
)

/** How a finished workout went. [fromFinish] is true when finishing it opened the summary. */
@Serializable
data class WorkoutSummaryRoute(
    val workoutId: String,
    val fromFinish: Boolean,
)

/** A performed workout. */
@Serializable
data class LogDetailRoute(
    val workoutId: String,
)

@Serializable
data object ProgramHomeRoute

/**
 * The import of the file behind [source]; null stands for a file that cannot be opened. The target is the place of a
 * plan that the file is added to: the name of a TargetKind and the id of the item.
 */
@Serializable
data class ImportRoute(
    val source: String? = null,
    val targetKind: String? = null,
    val targetId: String? = null,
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

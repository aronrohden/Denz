package dk.rohden.denz.domain.workout

import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.schedule.OccurrenceKey
import java.time.Instant

/** A performed or running session. Exercises and sets are in the order they are shown. */
data class Workout(
    val id: String,
    /** Null for a quick workout. */
    val occurrence: OccurrenceKey?,
    val programId: String?,
    val name: String,
    val programName: String?,
    val phaseName: String?,
    val dayLabel: String?,
    val startedAt: Instant,
    val zoneId: String,
    val state: WorkoutState,
    val finishedAt: Instant? = null,
    val autoFinishReason: AutoFinishReason? = null,
    val reviewPending: Boolean = false,
    val reviewCount: Int = 0,
    val lastActivityAt: Instant,
    val ownerInstallId: String,
    val currentExerciseId: String? = null,
    val gymId: String? = null,
    val gymName: String? = null,
    val note: String? = null,
    val exercises: List<WorkoutExercise> = emptyList(),
    val discardedAt: Instant? = null,
    /** When the workout was last continued on another install. */
    val continuedAt: Instant? = null,
) {
    /** What the midnight and new-start auto-finish rules count from. */
    val countFrom: Instant get() = continuedAt ?: startedAt
    val isQuick: Boolean get() = occurrence == null

    val readOnly: Boolean get() = state is WorkoutState.Unknown

    fun exercise(entryId: String): WorkoutExercise? = exercises.firstOrNull { it.id == entryId }

    fun entryOfSet(setId: String): WorkoutExercise? =
        exercises.firstOrNull { entry -> entry.sets.any { it.id == setId } }

    fun set(setId: String): WorkoutSet? = entryOfSet(setId)?.sets?.first { it.id == setId }
}

/** One exercise of a workout with the copies that keep its meaning. */
data class WorkoutExercise(
    val id: String,
    val position: Int,
    val exerciseId: String,
    val optionId: String?,
    val plannedOptionId: String?,
    val blockId: String?,
    val trackingType: TrackingType,
    val convention: WeightConvention,
    val planNote: String? = null,
    val note: String? = null,
    val sets: List<WorkoutSet> = emptyList(),
) {
    /** [NO_CODE] as convention means the exercise has no equipment, which is not an unknown one. */
    val readOnly: Boolean
        get() =
            trackingType is TrackingType.Unknown ||
                (convention is WeightConvention.Unknown && convention.code != NO_CODE)

    val hasPending: Boolean get() = sets.any { it.status == SetStatus.Known.PENDING && !it.readOnly }

    val hasCompleted: Boolean get() = sets.any { it.status == SetStatus.Known.COMPLETED }

    /** A target belongs to the planned equipment only. */
    val showsTargets: Boolean get() = optionId == plannedOptionId

    companion object {
        /** Stored where there is no code to copy, since a synced code cannot be empty. */
        const val NO_CODE = "none"
    }
}

data class WorkoutSet(
    val id: String,
    val position: Int,
    val kind: SetKind,
    val status: SetStatus = SetStatus.Known.PENDING,
    /** Actuals when completed. While pending, only what the user entered. */
    val values: SetValues = SetValues(),
    val targets: SetValues = SetValues(),
    val cooldownSeconds: Double? = null,
    val completedAt: Instant? = null,
    val note: String? = null,
) {
    val readOnly: Boolean get() = status is SetStatus.Unknown || kind is SetKind.Unknown
}

data class SetValues(
    val reps: Int? = null,
    val weightKg: Double? = null,
    val durationSeconds: Double? = null,
    val distanceM: Double? = null,
)

/** Warm-ups first, then by position and id. */
val setDisplayOrder: Comparator<WorkoutSet> =
    compareBy<WorkoutSet> { it.kind != SetKind.Known.WARMUP }.thenBy { it.position }.thenBy { it.id }

val exerciseDisplayOrder: Comparator<WorkoutExercise> =
    compareBy<WorkoutExercise> { it.position }.thenBy { it.id }

sealed interface WorkoutState {
    val code: String

    enum class Known(
        override val code: String,
    ) : WorkoutState {
        ACTIVE("active"),
        COMPLETED("completed"),
        AUTO_FINISHED("auto_finished"),
    }

    data class Unknown(
        override val code: String,
    ) : WorkoutState

    companion object {
        fun fromCode(code: String): WorkoutState = Known.entries.firstOrNull { it.code == code } ?: Unknown(code)
    }
}

sealed interface SetStatus {
    val code: String

    enum class Known(
        override val code: String,
    ) : SetStatus {
        PENDING("pending"),
        COMPLETED("completed"),
        SKIPPED("skipped"),
    }

    data class Unknown(
        override val code: String,
    ) : SetStatus

    companion object {
        fun fromCode(code: String): SetStatus = Known.entries.firstOrNull { it.code == code } ?: Unknown(code)
    }
}

sealed interface AutoFinishReason {
    val code: String

    enum class Known(
        override val code: String,
    ) : AutoFinishReason {
        INACTIVITY("inactivity"),
        MIDNIGHT("midnight"),
        NEW_START("new_start"),
    }

    data class Unknown(
        override val code: String,
    ) : AutoFinishReason

    companion object {
        fun fromCode(code: String): AutoFinishReason = Known.entries.firstOrNull { it.code == code } ?: Unknown(code)
    }
}

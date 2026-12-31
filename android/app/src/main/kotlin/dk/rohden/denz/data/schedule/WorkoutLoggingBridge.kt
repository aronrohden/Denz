package dk.rohden.denz.data.schedule

import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.Performed
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import javax.inject.Inject
import javax.inject.Singleton

/** The schedule-facing seam to workout logging. */
interface WorkoutLoggingBridge {
    fun observePerformed(runIds: Set<String>): Flow<List<Performed>>

    fun observePerformedInRange(
        fromEpochDay: Long,
        throughEpochDay: Long,
    ): Flow<List<Performed>>

    val activeWorkout: Flow<Boolean>

    val canStart: Boolean

    /** The id of the started workout, or null when none was started. */
    suspend fun start(occurrence: OccurrenceKey): String?

    fun logDestination(logId: String): WorkoutLogDestination?
}

/** A future workout-log detail destination without a dependency on navigation from data.schedule. */
data class WorkoutLogDestination(
    val logId: String,
)

/** Nothing logged and nothing to start, for a schedule without workout logging. */
@Singleton
class NoWorkoutLogging
    @Inject
    constructor() : WorkoutLoggingBridge {
        override fun observePerformed(runIds: Set<String>): Flow<List<Performed>> = flowOf(emptyList())

        override fun observePerformedInRange(
            fromEpochDay: Long,
            throughEpochDay: Long,
        ): Flow<List<Performed>> = flowOf(emptyList())

        override val activeWorkout: Flow<Boolean> = flowOf(false)

        override val canStart: Boolean = false

        override suspend fun start(occurrence: OccurrenceKey): String? = null

        override fun logDestination(logId: String): WorkoutLogDestination? = null
    }

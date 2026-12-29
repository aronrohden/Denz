package dk.rohden.denz.data.schedule

import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.Performed
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import javax.inject.Inject
import javax.inject.Singleton

/** The schedule-facing seam to workout logging, which is not part of the app yet. */
interface WorkoutLoggingBridge {
    fun observePerformed(runIds: Set<String>): Flow<List<Performed>>

    fun observePerformedInRange(
        fromEpochDay: Long,
        throughEpochDay: Long,
    ): Flow<List<Performed>>

    val activeWorkout: Flow<Boolean>

    val canStart: Boolean

    suspend fun start(occurrence: OccurrenceKey)

    fun logDestination(logId: String): WorkoutLogDestination?
}

/** A future workout-log detail destination without a dependency on navigation from data.schedule. */
data class WorkoutLogDestination(
    val logId: String,
)

/** Used until workout logging replaces it with its implementation. */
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

        override suspend fun start(occurrence: OccurrenceKey) = Unit

        override fun logDestination(logId: String): WorkoutLogDestination? = null
    }

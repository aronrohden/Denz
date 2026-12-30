package dk.rohden.denz.data.workout

import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.schedule.WorkoutLogDestination
import dk.rohden.denz.data.schedule.WorkoutLoggingBridge
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.Performed
import dk.rohden.denz.domain.schedule.PerformedState
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.WorkoutState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.DateTimeException
import java.time.ZoneId
import java.time.ZoneOffset
import javax.inject.Inject
import javax.inject.Singleton

/** What scheduling sees of the logged workouts. */
@Singleton
class WorkoutLoggingBridgeImpl
    @Inject
    constructor(
        private val database: DenzDatabase,
        private val store: ActiveWorkoutStore,
        private val starter: WorkoutStarter,
    ) : WorkoutLoggingBridge {
        override fun observePerformed(runIds: Set<String>): Flow<List<Performed>> =
            if (runIds.isEmpty()) {
                flowOf(emptyList())
            } else {
                database
                    .workoutDao()
                    .observeForRuns(runIds)
                    .map { workouts -> workouts.map { it.toPerformed() } }
                    .distinctUntilChanged()
            }

        /** A workout counts on the date it had where it was started. */
        override fun observePerformedInRange(
            fromEpochDay: Long,
            throughEpochDay: Long,
        ): Flow<List<Performed>> {
            // The calendar asks for every day there is, so the days are kept within what milliseconds can count.
            val from = fromEpochDay.coerceIn(-DAY_LIMIT, DAY_LIMIT) * MILLIS_PER_DAY - ZONE_MARGIN_MILLIS
            val through = (throughEpochDay.coerceIn(-DAY_LIMIT, DAY_LIMIT) + 1) * MILLIS_PER_DAY + ZONE_MARGIN_MILLIS
            return database
                .workoutDao()
                .observeStartedBetween(from, through)
                .map { workouts ->
                    workouts
                        .map { it.toPerformed() }
                        .filter {
                            val day =
                                it.startedAt
                                    .atZone(zoneOf(it.zoneId))
                                    .toLocalDate()
                                    .toEpochDay()
                            day in fromEpochDay..throughEpochDay
                        }
                }.distinctUntilChanged()
        }

        override val activeWorkout: Flow<Boolean> =
            flow {
                store.ensureLoaded()
                store.workout.map { it != null }.collect { emit(it) }
            }.distinctUntilChanged()

        override val canStart: Boolean = true

        override suspend fun start(occurrence: OccurrenceKey): String? = starter.startPlanned(occurrence)

        override fun logDestination(logId: String) = WorkoutLogDestination(logId)

        /** A synced zone that this device does not know counts as UTC. */
        private fun zoneOf(id: String): ZoneId =
            try {
                ZoneId.of(id)
            } catch (_: DateTimeException) {
                ZoneOffset.UTC
            }

        private fun WorkoutRows.toPerformed(): Performed {
            val workout = toWorkout()
            return Performed(
                occurrence = workout.occurrence,
                programId = workout.programId.orEmpty(),
                logId = workout.id,
                startedAt = workout.startedAt,
                zoneId = zoneOf(workout.zoneId).id,
                state =
                    when (workout.state) {
                        WorkoutState.Known.COMPLETED -> PerformedState.COMPLETED
                        WorkoutState.Known.AUTO_FINISHED -> PerformedState.AUTO_FINISHED
                        else -> PerformedState.STARTED
                    },
                displayName = workout.name,
                programName = workout.programName.orEmpty(),
                exerciseIds =
                    workout.exercises
                        .filter { entry -> entry.sets.any { it.status == SetStatus.Known.COMPLETED } }
                        .mapTo(mutableSetOf()) { it.exerciseId },
            )
        }

        private companion object {
            const val ZONE_MARGIN_MILLIS = 14 * 60 * 60 * 1_000L
            const val MILLIS_PER_DAY = 24 * 60 * 60 * 1_000L
            const val DAY_LIMIT = 100_000_000L
        }
    }

package dk.rohden.denz.testing

import dk.rohden.denz.data.schedule.WorkoutLogDestination
import dk.rohden.denz.data.schedule.WorkoutLoggingBridge
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.Performed
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import java.time.ZoneId

internal const val STARTED_WORKOUT_ID = "started-workout"

internal class FakeWorkoutLoggingBridge(
    initialPerformed: List<Performed> = emptyList(),
    private val destinationForLog: (String) -> WorkoutLogDestination? = { null },
) : WorkoutLoggingBridge {
    val performedRecords = MutableStateFlow(initialPerformed)
    val starts = mutableListOf<OccurrenceKey>()
    override val activeWorkout = MutableStateFlow(false)
    override val canStart = true

    override fun observePerformed(runIds: Set<String>): Flow<List<Performed>> =
        performedRecords.map { records ->
            records.filter { record -> record.occurrence?.runId?.let { it in runIds } == true }
        }

    override fun observePerformedInRange(
        fromEpochDay: Long,
        throughEpochDay: Long,
    ): Flow<List<Performed>> =
        performedRecords.map { records ->
            records.filter { record ->
                runCatching {
                    record.startedAt
                        .atZone(ZoneId.of(record.zoneId))
                        .toLocalDate()
                        .toEpochDay()
                }.getOrNull()
                    ?.let { it in fromEpochDay..throughEpochDay } == true
            }
        }

    override suspend fun start(occurrence: OccurrenceKey): String {
        starts += occurrence
        return STARTED_WORKOUT_ID
    }

    override fun logDestination(logId: String): WorkoutLogDestination? = destinationForLog(logId)
}

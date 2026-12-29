package dk.rohden.denz.data.recovery

import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

data class ProjectedSession(
    val programId: String,
    val programName: String,
    val sessionId: String,
    val date: LocalDate,
    val timeOfDayMinutes: Int?,
)

interface ProjectedSessionsSource {
    fun observeUpcoming(
        from: LocalDate,
        days: Int,
    ): Flow<List<ProjectedSession>>
}

package dk.rohden.denz.data.schedule

import dk.rohden.denz.data.recovery.ProjectedSession
import dk.rohden.denz.data.recovery.ProjectedSessionsSource
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ProjectionEntry
import dk.rohden.denz.domain.schedule.SessionStatus
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ScheduleProjectedSessionsSource
    @Inject
    constructor(
        private val schedules: ScheduleSource,
        private val clock: Clock,
        @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
    ) : ProjectedSessionsSource {
        override fun observeUpcoming(
            from: LocalDate,
            days: Int,
        ): Flow<List<ProjectedSession>> {
            if (days <= 0) return kotlinx.coroutines.flow.flowOf(emptyList())
            val endExclusive = runCatching { from.plusDays(days.toLong()) }.getOrDefault(LocalDate.MAX)
            val today = LocalDate.now(clock)
            val horizonDays =
                ChronoUnit.DAYS
                    .between(today, endExclusive)
                    .coerceAtLeast(DEFAULT_SCHEDULE_HORIZON_DAYS)
                    .coerceAtMost(MAX_HORIZON_DAYS)
            return schedules
                .observeProjections(horizonDays)
                .map { snapshot -> snapshot.projectedSessions(from, endExclusive) }
                .distinctUntilChanged()
                .flowOn(dispatcher)
        }
    }

private fun ScheduleSnapshot.projectedSessions(
    from: LocalDate,
    endExclusive: LocalDate,
): List<ProjectedSession> =
    projections
        .flatMapIndexed { programOrder, projection ->
            projection.sessions
                .asSequence()
                .filter { it.status == SessionStatus.TODAY || it.status == SessionStatus.PLANNED }
                .filter { !it.date.isBefore(from) && it.date.isBefore(endExclusive) }
                .map { ProjectedEntry(it, programOrder) }
                .toList()
        }.sortedWith(
            compareBy<ProjectedEntry> { it.session.date }
                .thenBy { it.session.timeOfDayMinutes == null }
                .thenBy { it.session.timeOfDayMinutes ?: Int.MAX_VALUE }
                .thenBy(ProjectedEntry::programOrder)
                .thenBy { it.session.planOrder },
        ).map { entry ->
            entry.session.toProjectedSession()
        }

private data class ProjectedEntry(
    val session: ProjectionEntry.Session,
    val programOrder: Int,
)

private fun ProjectionEntry.Session.toProjectedSession() =
    ProjectedSession(
        programId = programId,
        programName = programName,
        sessionId = sessionId,
        date = date,
        timeOfDayMinutes = timeOfDayMinutes,
    )

private const val MAX_HORIZON_DAYS = 3_652L

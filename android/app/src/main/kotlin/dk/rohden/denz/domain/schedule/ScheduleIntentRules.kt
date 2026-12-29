package dk.rohden.denz.domain.schedule

import java.time.Instant
import java.time.LocalDate

internal object ScheduleIntentRules {
    fun canPush(
        target: ProjectionEntry.Session,
        projection: Projection,
        today: LocalDate,
    ): Boolean =
        when (target.status) {
            SessionStatus.TODAY, SessionStatus.PLANNED -> {
                true
            }

            SessionStatus.MISSED -> {
                target.date == today.minusDays(1) && projection.pendingMissed.firstOrNull()?.date == today.minusDays(1)
            }

            SessionStatus.DONE, SessionStatus.SKIPPED -> {
                false
            }
        }

    fun isUnresolved(target: ProjectionEntry.Session): Boolean =
        target.status == SessionStatus.MISSED ||
            target.status == SessionStatus.TODAY ||
            target.status == SessionStatus.PLANNED

    fun skipDecision(
        occurrence: OccurrenceKey,
        createdAt: Instant,
        today: LocalDate,
        newId: () -> String,
    ) = Decision.SkipSession(
        id = newId(),
        createdAt = createdAt,
        occurrence = occurrence,
        decidedDay = today,
    )
}

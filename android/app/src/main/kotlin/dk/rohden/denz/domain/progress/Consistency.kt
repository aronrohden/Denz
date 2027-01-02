package dk.rohden.denz.domain.progress

import dk.rohden.denz.domain.schedule.Performed
import dk.rohden.denz.domain.schedule.PerformedState
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ProjectionEntry
import dk.rohden.denz.domain.schedule.SessionStatus
import java.time.LocalDate

/** Sessions done versus planned in one week. */
sealed interface Consistency {
    data class Sessions(
        val done: Int,
        /** The week's sessions less the skipped ones. */
        val planned: Int,
        val segments: List<Segment>,
        /** Finished workouts that were no planned session. */
        val extra: Int,
    ) : Consistency

    /** No program is active, so there is nothing to hold the workouts against. */
    data class WorkoutsOnly(
        val count: Int,
    ) : Consistency

    data object Empty : Consistency

    data class Segment(
        val date: LocalDate,
        val status: SessionStatus,
    )

    companion object {
        /**
         * [projections] are those of the active programs and [performedInWeek] the workouts started in [week], among
         * which one still in progress does not count yet.
         */
        fun of(
            projections: List<Projection>,
            week: WeekWindow,
            performedInWeek: List<Performed>,
        ): Consistency {
            val finished = performedInWeek.filter { it.state != PerformedState.STARTED }
            return if (projections.isEmpty()) {
                if (finished.isEmpty()) Empty else WorkoutsOnly(finished.size)
            } else {
                sessionsOf(projections, week, finished)
            }
        }

        private fun sessionsOf(
            projections: List<Projection>,
            week: WeekWindow,
            finished: List<Performed>,
        ): Consistency {
            val segments =
                projections
                    .flatMap { projection -> projection.sessions.map { projection.run.startDay to it } }
                    .filter { (_, session) -> session.date in week }
                    .sortedWith(calendarOrder)
                    .map { (_, session) -> Segment(session.date, session.status) }
            val occurrences = projections.flatMapTo(mutableSetOf()) { p -> p.sessions.map { it.occurrence } }
            val extra = finished.count { it.occurrence == null || it.occurrence !in occurrences }
            if (segments.isEmpty() && extra == 0) return Empty
            return Sessions(
                done = segments.count { it.status == SessionStatus.DONE },
                planned = segments.count { it.status != SessionStatus.SKIPPED },
                segments = segments,
                extra = extra,
            )
        }

        // By date, and within a day in the calendar's order. Each session comes with its run's start day.
        private val calendarOrder =
            compareBy<Pair<LocalDate, ProjectionEntry.Session>> { it.second.date }
                .thenBy { it.second.timeOfDayMinutes == null }
                .thenBy { it.second.timeOfDayMinutes ?: Int.MAX_VALUE }
                .thenBy { it.first }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.second.programName }
                .thenBy { it.second.planOrder }
    }
}

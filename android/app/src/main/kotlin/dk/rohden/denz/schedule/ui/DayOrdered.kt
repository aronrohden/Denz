package dk.rohden.denz.schedule.ui

import java.time.LocalDate

/** What places a session among the others of its day. */
interface DayOrdered {
    val timeOfDayMinutes: Int?
    val programStartDay: LocalDate

    /** Null for a session outside the active programs. */
    val programName: String?
    val planOrder: Int
}

/** A day's sessions: the timed ones by time, then by program and plan order. */
val scheduleDayOrder: Comparator<DayOrdered> =
    compareBy<DayOrdered> { it.timeOfDayMinutes == null }
        .thenBy { it.timeOfDayMinutes ?: Int.MAX_VALUE }
        .thenBy { it.programStartDay }
        .thenBy { it.programName == null }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.programName.orEmpty() }
        .thenBy { it.planOrder }

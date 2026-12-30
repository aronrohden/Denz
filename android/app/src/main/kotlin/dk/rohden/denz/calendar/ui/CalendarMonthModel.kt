package dk.rohden.denz.calendar.ui

import androidx.compose.runtime.Immutable
import dk.rohden.denz.data.schedule.ScheduleSnapshot
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.schedule.ui.ScheduleStatus
import dk.rohden.denz.schedule.ui.asScheduleStatus
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

@Immutable
data class CalendarMonthModel(
    val month: YearMonth,
    val weekdays: List<DayOfWeek>,
    val days: List<CalendarMonthDay>,
)

@Immutable
data class CalendarMonthDay(
    val date: LocalDate,
    val belongsToMonth: Boolean,
    val isToday: Boolean,
    val programs: List<CalendarProgramDay>,
) {
    val sessions: List<CalendarSessionRow>
        get() = programs.flatMap(CalendarProgramDay::sessions)
}

@Immutable
data class CalendarProgramDay(
    val programId: String,
    val programName: String,
    val sessions: List<CalendarSessionRow>,
    val status: ScheduleStatus,
    val isOther: Boolean = false,
) {
    val firstSession: CalendarSessionRow?
        get() = sessions.firstOrNull()
}

/** The grid of [month] with no programs, shown until the schedule has loaded. */
internal fun emptyMonthModel(
    month: YearMonth,
    firstDayOfWeek: DayOfWeek,
    today: LocalDate?,
): CalendarMonthModel {
    val firstVisibleDate = month.atDay(1).with(TemporalAdjusters.previousOrSame(firstDayOfWeek))
    return CalendarMonthModel(
        month = month,
        weekdays = (0..6).map { firstDayOfWeek.plus(it.toLong()) },
        days =
            (0 until DAYS_IN_MONTH_GRID).map { offset ->
                val date = firstVisibleDate.plusDays(offset.toLong())
                CalendarMonthDay(date, YearMonth.from(date) == month, date == today, emptyList())
            },
    )
}

private const val DAYS_IN_MONTH_GRID = 42

internal class CalendarMonthModelCache(
    private val capacity: Int = CACHE_CAPACITY,
) {
    private val models =
        object : LinkedHashMap<YearMonth, CalendarMonthModel>(capacity, LOAD_FACTOR, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<YearMonth, CalendarMonthModel>?): Boolean =
                size > capacity
        }
    private var lastSnapshot: ScheduleSnapshot? = null
    private var lastFirstDay: DayOfWeek? = null
    private var lastSessionRows: List<CalendarSessionRow>? = null

    val cachedMonths: List<YearMonth>
        get() = models.keys.toList()

    fun visibleModels(
        snapshot: ScheduleSnapshot,
        visibleMonth: YearMonth,
        firstDayOfWeek: DayOfWeek,
        sessionRows: List<CalendarSessionRow> = snapshot.calendarSessionRows(),
    ): List<CalendarMonthModel> {
        if (lastSnapshot !== snapshot || lastFirstDay != firstDayOfWeek || lastSessionRows != sessionRows) {
            models.clear()
            lastSnapshot = snapshot
            lastFirstDay = firstDayOfWeek
            lastSessionRows = sessionRows
        }
        listOf(visibleMonth.minusMonths(1), visibleMonth, visibleMonth.plusMonths(1)).forEach { month ->
            if (models[month] == null) models[month] = buildMonthModel(snapshot, month, firstDayOfWeek, sessionRows)
        }
        return models.values.toList()
    }

    private fun buildMonthModel(
        snapshot: ScheduleSnapshot,
        month: YearMonth,
        firstDayOfWeek: DayOfWeek,
        sessionRows: List<CalendarSessionRow>,
    ): CalendarMonthModel {
        val firstVisibleDate = month.atDay(1).with(TemporalAdjusters.previousOrSame(firstDayOfWeek))
        val programs = snapshot.projections.sortedWith(programOrder)
        val sessionsByDate = sessionRows.groupBy(CalendarSessionRow::date)
        return CalendarMonthModel(
            month = month,
            weekdays = (0..6).map { firstDayOfWeek.plus(it.toLong()) },
            days =
                (0 until DAYS_IN_MONTH_GRID).map { offset ->
                    val date = firstVisibleDate.plusDays(offset.toLong())
                    val sessions = sessionsByDate[date].orEmpty()
                    val otherSessions = sessions.filter { it.programId == OTHER_PROGRAM_ROW_ID }
                    CalendarMonthDay(
                        date = date,
                        belongsToMonth = YearMonth.from(date) == month,
                        isToday = date == snapshot.today.date,
                        programs =
                            programs.mapNotNull { projection ->
                                val programSessions =
                                    sessions
                                        .filter { it.programId == projection.programId }
                                        .sortedWith(sessionOrder)
                                if (programSessions.isEmpty() && !projection.covers(date)) return@mapNotNull null
                                CalendarProgramDay(
                                    programId = projection.programId,
                                    programName = projection.programName,
                                    sessions = programSessions,
                                    status =
                                        programSessions.firstOrNull()?.status?.asScheduleStatus()
                                            ?: ScheduleStatus.REST,
                                )
                            } +
                                listOfNotNull(
                                    otherSessions.takeIf { it.isNotEmpty() }?.let { rows ->
                                        CalendarProgramDay(
                                            programId = OTHER_PROGRAM_ROW_ID,
                                            programName = OTHER_PROGRAM_ROW_NAME,
                                            sessions = rows.sortedWith(sessionOrder),
                                            status = rows.first().status.asScheduleStatus(),
                                            isOther = true,
                                        )
                                    },
                                ),
                    )
                },
        )
    }

    private companion object {
        const val CACHE_CAPACITY = 5
        const val LOAD_FACTOR = 0.75f

        val programOrder =
            compareBy<Projection> { it.run.startDay }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.programName }
                .thenBy { it.programId }

        val sessionOrder =
            compareBy<CalendarSessionRow> { it.timeOfDayMinutes == null }
                .thenBy { it.timeOfDayMinutes ?: Int.MAX_VALUE }
                .thenBy { it.planOrder }
                .thenBy { it.occurrenceKey }
    }
}

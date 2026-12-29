package dk.rohden.denz.calendar.ui

import androidx.compose.runtime.Immutable
import dk.rohden.denz.data.schedule.ScheduleSnapshot
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ProjectionEntry
import dk.rohden.denz.schedule.ui.ScheduleStatus
import dk.rohden.denz.schedule.ui.asScheduleStatus
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

@Immutable
internal data class CalendarMonthModel(
    val month: YearMonth,
    val weekdays: List<DayOfWeek>,
    val days: List<CalendarMonthDay>,
)

@Immutable
internal data class CalendarMonthDay(
    val date: LocalDate,
    val belongsToMonth: Boolean,
    val isToday: Boolean,
    val programs: List<CalendarProgramDay>,
) {
    val sessions: List<CalendarSessionRow>
        get() = programs.flatMap(CalendarProgramDay::sessions)
}

@Immutable
internal data class CalendarProgramDay(
    val programId: String,
    val programName: String,
    val sessions: List<CalendarSessionRow>,
    val status: ScheduleStatus,
) {
    val firstSession: CalendarSessionRow?
        get() = sessions.firstOrNull()
}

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

    val cachedMonths: List<YearMonth>
        get() = models.keys.toList()

    fun visibleModels(
        snapshot: ScheduleSnapshot,
        visibleMonth: YearMonth,
        firstDayOfWeek: DayOfWeek,
    ): List<CalendarMonthModel> {
        if (lastSnapshot !== snapshot || lastFirstDay != firstDayOfWeek) {
            models.clear()
            lastSnapshot = snapshot
            lastFirstDay = firstDayOfWeek
        }
        listOf(visibleMonth.minusMonths(1), visibleMonth, visibleMonth.plusMonths(1)).forEach { month ->
            if (models[month] == null) models[month] = buildMonthModel(snapshot, month, firstDayOfWeek)
        }
        return models.values.toList()
    }

    private fun buildMonthModel(
        snapshot: ScheduleSnapshot,
        month: YearMonth,
        firstDayOfWeek: DayOfWeek,
    ): CalendarMonthModel {
        val firstVisibleDate = month.atDay(1).with(TemporalAdjusters.previousOrSame(firstDayOfWeek))
        val programs = snapshot.projections.sortedWith(programOrder)
        val entriesByDate = snapshot.projections.flatMap(Projection::entries).groupBy(ProjectionEntry::date)
        return CalendarMonthModel(
            month = month,
            weekdays = (0..6).map { firstDayOfWeek.plus(it.toLong()) },
            days =
                (0 until DAYS_IN_MONTH_GRID).map { offset ->
                    val date = firstVisibleDate.plusDays(offset.toLong())
                    val entries = entriesByDate[date].orEmpty()
                    CalendarMonthDay(
                        date = date,
                        belongsToMonth = YearMonth.from(date) == month,
                        isToday = date == snapshot.today.date,
                        programs =
                            programs.map { projection ->
                                val sessions =
                                    entries
                                        .filterIsInstance<ProjectionEntry.Session>()
                                        .filter { it.programId == projection.programId }
                                        .sortedWith(sessionOrder)
                                        .map { it.toRow(projection) }
                                CalendarProgramDay(
                                    programId = projection.programId,
                                    programName = projection.programName,
                                    sessions = sessions,
                                    status = sessions.firstOrNull()?.status?.asScheduleStatus() ?: ScheduleStatus.REST,
                                )
                            },
                    )
                },
        )
    }

    private companion object {
        const val CACHE_CAPACITY = 5
        const val DAYS_IN_MONTH_GRID = 42
        const val LOAD_FACTOR = 0.75f

        val programOrder =
            compareBy<Projection> { it.run.startDay }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.programName }
                .thenBy { it.programId }

        val sessionOrder =
            compareBy<ProjectionEntry.Session> { it.timeOfDayMinutes == null }
                .thenBy { it.timeOfDayMinutes ?: Int.MAX_VALUE }
                .thenBy { it.planOrder }
                .thenBy { it.sessionId }
    }
}

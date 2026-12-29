package dk.rohden.denz.schedule.ui

import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.ScheduleScope
import java.time.LocalDate

data class MissedPromptModel(
    val programId: String,
    val programName: String,
    val missedCount: Int,
    val earliestDate: LocalDate,
    val pushOccurrence: OccurrenceKey?,
    val pushScopes: List<ScheduleScope>,
)

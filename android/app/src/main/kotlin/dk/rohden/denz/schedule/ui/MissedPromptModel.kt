package dk.rohden.denz.schedule.ui

import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ScheduleIntents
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

/** One prompt for each program with pending missed sessions, by program name. */
fun missedPrompts(
    projections: List<Projection>,
    today: LocalDate,
): List<MissedPromptModel> =
    projections
        .mapNotNull { projection ->
            val missed = projection.pendingMissed
            val earliest = missed.firstOrNull() ?: return@mapNotNull null
            val pushScopes = ScheduleIntents.pushScopes(projection, earliest.occurrence, today)
            MissedPromptModel(
                programId = projection.programId,
                programName = projection.programName,
                missedCount = missed.size,
                earliestDate = earliest.date,
                pushOccurrence = earliest.occurrence.takeIf { pushScopes.isNotEmpty() },
                pushScopes = pushScopes,
            )
        }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.programName })

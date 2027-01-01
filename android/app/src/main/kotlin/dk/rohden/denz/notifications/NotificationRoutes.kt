package dk.rohden.denz.notifications

import dk.rohden.denz.domain.schedule.MAX_SCHEDULE_ITERATION_INDEX
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.SlotKey

private val uuid = Regex("""[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}""")
private const val SESSION_PARTS = 5

/** Where a tapped notification opens Denz, as given to [DenzPendingIntents.content]. */
object NotificationRoutes {
    const val WORKOUT_PREFIX = "workout/"
    const val SESSION_PREFIX = "session/"
    const val CALENDAR_PREFIX = "calendar/"
    const val CALENDAR_TODAY = "${CALENDAR_PREFIX}today"

    fun workout(workoutId: String): String = "$WORKOUT_PREFIX$workoutId"

    fun session(occurrence: OccurrenceKey): String =
        with(occurrence) { "$SESSION_PREFIX$runId/${slot.phaseId}/${slot.iteration}/${slot.dayId}/$sessionId" }

    fun missed(programId: String): String = "${CALENDAR_PREFIX}missed/$programId"

    /** The session of [route], or null when it is not a well-formed one. */
    fun occurrenceOf(route: String): OccurrenceKey? {
        val parts =
            route
                .takeIf { it.startsWith(SESSION_PREFIX) }
                ?.removePrefix(SESSION_PREFIX)
                ?.split('/')
                ?.takeIf { it.size == SESSION_PARTS }
                ?: return null
        val (runId, phaseId, iterationText, dayId, sessionId) = parts
        val iteration =
            iterationText
                .toIntOrNull()
                ?.takeIf {
                    it in 0..MAX_SCHEDULE_ITERATION_INDEX &&
                        listOf(runId, phaseId, dayId, sessionId).all(uuid::matches)
                }
        return iteration?.let { OccurrenceKey(runId, SlotKey(phaseId, it, dayId), sessionId) }
    }
}

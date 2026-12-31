package dk.rohden.denz.domain.workout

import java.time.Duration
import java.time.Instant
import java.time.ZoneId

val AUTO_FINISH_TIMEOUT_STEP: Duration = Duration.ofMinutes(30)

val AUTO_FINISH_TIMEOUTS: ClosedRange<Duration> = AUTO_FINISH_TIMEOUT_STEP..Duration.ofHours(12)

val DEFAULT_AUTO_FINISH_TIMEOUT: Duration = Duration.ofHours(3)

/** The user's choice of when an abandoned workout finishes itself. */
data class AutoFinishSettings(
    val afterInactivity: Boolean = true,
    val timeout: Duration = DEFAULT_AUTO_FINISH_TIMEOUT,
    val atMidnight: Boolean = true,
    val onNewStart: Boolean = true,
)

data class AutoFinishDue(
    val at: Instant,
    val reason: AutoFinishReason,
)

object AutoFinishRules {
    /**
     * When the first enabled rule applies to [workout], which may be in the future, or null when none ever will.
     * [zone] is the one the workout started in, and [laterStarts] are the starts of other workouts.
     */
    fun due(
        workout: Workout,
        settings: AutoFinishSettings,
        laterStarts: Collection<Instant>,
        zone: ZoneId,
    ): AutoFinishDue? {
        val inactivity =
            AutoFinishDue(workout.lastActivityAt.plus(settings.timeout), AutoFinishReason.Known.INACTIVITY)
                .takeIf { settings.afterInactivity }
        val midnight =
            AutoFinishDue(midnightAfter(workout.countFrom, zone), AutoFinishReason.Known.MIDNIGHT)
                .takeIf { settings.atMidnight }
        val newStart =
            laterStarts
                .filter { it > workout.countFrom }
                .minOrNull()
                ?.let { AutoFinishDue(it, AutoFinishReason.Known.NEW_START) }
                ?.takeIf { settings.onNewStart }
        return listOfNotNull(inactivity, midnight, newStart).minByOrNull { it.at }
    }

    /** The start of the next day, which is later than 00:00 where the clocks skip midnight. */
    private fun midnightAfter(
        start: Instant,
        zone: ZoneId,
    ): Instant =
        start
            .atZone(zone)
            .toLocalDate()
            .plusDays(1)
            .atStartOfDay(zone)
            .toInstant()
}

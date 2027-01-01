package dk.rohden.denz.notifications.reminders

import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.notifications.NotificationCategory
import dk.rohden.denz.notifications.NotificationRoutes
import dk.rohden.denz.notifications.NotificationSettings
import dk.rohden.denz.notifications.ReminderStyle
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

private const val REMINDERS_PER_DAY = 3
private const val MINUTES_PER_HOUR = 60

/** A reminder later than this is dropped. */
private val LATEST = Duration.ofMinutes(60)

/** How long before a timed session it is pinned. */
private val PIN_LEAD = Duration.ofMinutes(60)

/** A session of today that is neither started nor skipped. */
data class ReminderSession(
    val occurrence: OccurrenceKey,
    val name: String?,
    val number: Int,
    val timeMinutes: Int?,
) {
    val key: String = NotificationRoutes.session(occurrence)
}

/** A missed session that can still be pushed, skipped or picked up. */
data class MissedSession(
    val occurrence: OccurrenceKey,
    val programId: String,
    val name: String?,
    val number: Int,
    val date: LocalDate,
) {
    val key: String = NotificationRoutes.session(occurrence)
}

/** What is planned and done on this device, and what may be posted. */
data class ReminderFacts(
    val today: LocalDate,
    val zone: ZoneId,
    val settings: NotificationSettings,
    /** The categories that are on, allowed and not turned off in Android. */
    val allowed: Set<NotificationCategory>,
    val sessions: List<ReminderSession>,
    val startedToday: Boolean,
    val workoutActive: Boolean,
    val missed: List<MissedSession>,
)

/** [timeMinutes] is null for the once-a-day nudge. */
data class ReminderPost(
    val sessions: List<ReminderSession>,
    val timeMinutes: Int?,
)

data class ReminderPlan(
    val reminder: ReminderPost?,
    /** The sessions that get no further reminder today, besides those of [reminder]. */
    val reminded: Set<String>,
    val missed: List<MissedSession>,
    /** The session to keep pinned, or null for none. */
    val pin: ReminderSession?,
    val withdraw: Set<NotificationCategory>,
    val nextWakeAt: Instant?,
)

/** What is due now and when to look again. */
object ReminderRules {
    fun evaluate(
        facts: ReminderFacts,
        ledger: ReminderLedger,
        now: Instant,
    ): ReminderPlan {
        val day = Day(facts, ledger, now)
        val pin = day.pin()
        val onSchedule = facts.settings.style == ReminderStyle.ON_SCHEDULE
        val due = if (onSchedule) day.dueOnSchedule() else emptyList()
        val latest = due.lastOrNull()
        return ReminderPlan(
            reminder = if (onSchedule) latest?.let { ReminderPost(it.second, it.first) } else day.nudge(pin),
            reminded = due.dropLast(1).flatMap { it.second }.mapTo(mutableSetOf()) { it.key } + day.coveredByPin(pin),
            missed = day.newlyMissed(),
            pin = pin,
            withdraw = day.withdrawn(),
            nextWakeAt = day.nextWake(pin),
        )
    }

    private fun isDue(
        due: Instant,
        now: Instant,
    ) = !now.isBefore(due) && !now.isAfter(due + LATEST)

    private fun ReminderFacts.instant(
        date: LocalDate,
        time: LocalTime,
    ): Instant = ZonedDateTime.of(date, time, zone).toInstant()

    private class Day(
        val facts: ReminderFacts,
        val ledger: ReminderLedger,
        val now: Instant,
    ) {
        private val epochDay = facts.today.toEpochDay()

        private val reminderAt = at(facts.settings.reminderMinutes)
        private val mayRemind =
            NotificationCategory.WORKOUT_REMINDERS in facts.allowed &&
                !facts.workoutActive &&
                (ledger.posts[epochDay] ?: 0) < REMINDERS_PER_DAY

        private val unreminded = facts.sessions.filter { ledger.reminded[it.key] != epochDay }

        fun at(minutes: Int): Instant =
            facts.instant(facts.today, LocalTime.of(minutes / MINUTES_PER_HOUR, minutes % MINUTES_PER_HOUR))

        private fun gentleDue() =
            facts.settings.style == ReminderStyle.GENTLE &&
                NotificationCategory.WORKOUT_REMINDERS in facts.allowed &&
                !facts.workoutActive &&
                !facts.startedToday &&
                isDue(reminderAt, now)

        fun nudge(pin: ReminderSession?): ReminderPost? {
            if (!gentleDue() || (ledger.posts[epochDay] ?: 0) > 0) return null
            val sessions = unreminded.filterNot { it.key == pin?.key }
            return sessions.takeIf { it.isNotEmpty() }?.let { ReminderPost(it, null) }
        }

        /** The pin stands for the nudge of its session, so that taking the pin away brings no nudge after all. */
        fun coveredByPin(pin: ReminderSession?): Set<String> = setOfNotNull(pin?.key?.takeIf { gentleDue() })

        /** The sessions due now by their time, the latest time last. */
        fun dueOnSchedule(): List<Pair<Int, List<ReminderSession>>> {
            if (!mayRemind) return emptyList()
            return unreminded
                .filter { session -> session.timeMinutes?.let { isDue(at(it), now) } == true }
                .groupBy { checkNotNull(it.timeMinutes) }
                .toList()
                .sortedBy { it.first }
        }

        fun newlyMissed(): List<MissedSession> {
            val due =
                NotificationCategory.MISSED_SESSIONS in facts.allowed &&
                    ledger.missedPostDay != epochDay &&
                    !now.isBefore(reminderAt)
            return if (due) facts.missed.filterNot { it.key in ledger.missedNotified } else emptyList()
        }

        fun pin(): ReminderSession? {
            if (NotificationCategory.PIN_BEFORE_START !in facts.allowed || facts.workoutActive) return null
            return pinCandidate()?.takeIf { !now.isBefore(pinnedFrom(it)) }
        }

        private fun pinCandidate(): ReminderSession? {
            val open = facts.sessions.filterNot { ledger.pinDismissed[it.key] == epochDay }
            return open.filter { it.timeMinutes != null }.minByOrNull { checkNotNull(it.timeMinutes) }
                ?: open.firstOrNull()
        }

        private fun pinnedFrom(session: ReminderSession): Instant {
            val time = session.timeMinutes ?: return reminderAt
            return maxOf(at(time) - PIN_LEAD, facts.instant(facts.today, LocalTime.MIDNIGHT))
        }

        fun withdrawn(): Set<NotificationCategory> {
            val open = facts.sessions.mapTo(mutableSetOf()) { it.key }
            val pending = facts.missed.mapTo(mutableSetOf()) { it.key }
            return setOfNotNull(
                NotificationCategory.WORKOUT_REMINDERS.takeIf {
                    ledger.reminderShown.isNotEmpty() &&
                        (facts.settings.style == ReminderStyle.OFF || !open.containsAll(ledger.reminderShown))
                },
                NotificationCategory.MISSED_SESSIONS.takeIf {
                    ledger.missedShown.isNotEmpty() && ledger.missedShown.none(pending::contains)
                },
            )
        }

        /** The next time something can fall due today, and else the start of the next day's checks. */
        fun nextWake(pin: ReminderSession?): Instant? {
            val settings = facts.settings
            val onSchedule = settings.style == ReminderStyle.ON_SCHEDULE
            val daily =
                settings.style == ReminderStyle.GENTLE || settings.isOn(NotificationCategory.MISSED_SESSIONS)
            val pins = settings.isOn(NotificationCategory.PIN_BEFORE_START)
            val today =
                buildList {
                    if (daily) add(reminderAt)
                    if (onSchedule) facts.sessions.mapNotNull { it.timeMinutes }.forEach { add(at(it)) }
                    if (pins && pin == null) pinCandidate()?.let { add(pinnedFrom(it)) }
                }
            val tomorrow =
                when {
                    onSchedule || pins -> {
                        facts.instant(facts.today.plusDays(1), LocalTime.MIDNIGHT)
                    }

                    daily -> {
                        facts.instant(
                            facts.today.plusDays(1),
                            LocalTime.ofSecondOfDay(settings.reminderMinutes * 60L),
                        )
                    }

                    else -> {
                        return null
                    }
                }
            return (today + tomorrow).filter { it.isAfter(now) }.minOrNull()
        }
    }
}

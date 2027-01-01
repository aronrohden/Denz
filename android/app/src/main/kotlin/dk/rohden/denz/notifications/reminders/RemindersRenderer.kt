package dk.rohden.denz.notifications.reminders

import android.content.Context
import android.icu.text.ListFormatter
import dagger.hilt.android.qualifiers.ApplicationContext
import dk.rohden.denz.R
import dk.rohden.denz.data.program.ProgramRepository
import dk.rohden.denz.designsystem.RegionalSettings
import dk.rohden.denz.notifications.DenzPendingIntents
import dk.rohden.denz.notifications.NotificationCategory
import dk.rohden.denz.notifications.NotificationDraft
import dk.rohden.denz.notifications.NotificationPoster
import dk.rohden.denz.notifications.NotificationRoutes
import dk.rohden.denz.notifications.notificationName
import dk.rohden.denz.notifications.pinned.PinnedDismissReceiver
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

private const val MINUTES_PER_HOUR = 60

/** Where and when the notifications of one evaluation are posted. */
data class ReminderMoment(
    val now: Instant,
    val facts: ReminderFacts,
) {
    private val midnight =
        facts.today
            .plusDays(1)
            .atStartOfDay(facts.zone)
            .toInstant()

    /** Each notification goes at the end of its day without anything having to run then. */
    val millisLeftToday: Long = Duration.between(now, midnight).toMillis().coerceAtLeast(1)
}

/** Workout reminders, missed sessions and the pin before start, as Android shows them. */
@Singleton
class RemindersRenderer
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val poster: NotificationPoster,
        private val pendingIntents: DenzPendingIntents,
        private val programs: ProgramRepository,
    ) {
        private var pinned: Pair<String, String>? = null

        suspend fun anyShown(): Boolean =
            poster.isShown(NotificationCategory.WORKOUT_REMINDERS) ||
                poster.isShown(NotificationCategory.PIN_BEFORE_START) ||
                poster.isShown(NotificationCategory.MISSED_SESSIONS)

        suspend fun withdraw(category: NotificationCategory) = poster.cancel(category)

        suspend fun remind(
            post: ReminderPost,
            moment: ReminderMoment,
        ): Boolean {
            val names = joined(post.sessions.map { name(it.name, it.number) })
            val line =
                post.timeMinutes?.let { separated(names, time(it)) }
                    ?: context.resources.getQuantityString(
                        R.plurals.reminder_planned_today,
                        post.sessions.size,
                        names,
                    )
            val route =
                post.sessions
                    .singleOrNull()
                    ?.key ?: NotificationRoutes.CALENDAR_TODAY
            return poster.post(NotificationCategory.WORKOUT_REMINDERS) {
                title = line
                opening(route, moment)
            }
        }

        suspend fun missed(
            sessions: List<MissedSession>,
            moment: ReminderMoment,
        ): Boolean {
            val named =
                sessions.map {
                    context.getString(
                        R.string.reminder_missed_session,
                        name(it.name, it.number),
                        day(it.date, moment.facts.today),
                    )
                }
            return poster.post(NotificationCategory.MISSED_SESSIONS) {
                title = context.getString(R.string.reminder_missed, joined(named))
                text = context.getString(R.string.reminder_missed_choices)
                opening(NotificationRoutes.missed(sessions.first().programId), moment)
            }
        }

        /** Shows [session], or removes the pin for null. Posted again only when what it says changes. */
        suspend fun pin(
            session: ReminderSession?,
            moment: ReminderMoment,
        ) {
            if (session == null) {
                pinned = null
                poster.cancel(NotificationCategory.PIN_BEFORE_START)
                return
            }
            val exercises =
                programs
                    .observeSession(session.occurrence.sessionId)
                    .first()
                    ?.blocks
                    ?.size
            val parts =
                listOfNotNull(
                    name(session.name, session.number),
                    session.timeMinutes?.let(::time),
                    exercises?.let { context.resources.getQuantityString(R.plurals.program_exercises, it, it) },
                )
            val line = context.getString(R.string.notification_pinned_next, separated(*parts.toTypedArray()))
            if (pinned == session.key to line) return
            val posted =
                poster.post(NotificationCategory.PIN_BEFORE_START) {
                    title = line
                    contentIntent = pendingIntents.content(session.key)
                    configure {
                        setOngoing(true)
                        setOnlyAlertOnce(true)
                        setTimeoutAfter(moment.millisLeftToday)
                        setDeleteIntent(
                            pendingIntents.broadcast(
                                PinnedDismissReceiver::class.java,
                                NotificationCategory.PIN_BEFORE_START.notificationId,
                            ) {
                                putExtra(PinnedDismissReceiver.EXTRA_PIN_KEY, session.key)
                                putExtra(PinnedDismissReceiver.EXTRA_PIN_DAY, moment.facts.today.toEpochDay())
                            },
                        )
                    }
                }
            pinned = (session.key to line).takeIf { posted }
        }

        private fun NotificationDraft.opening(
            route: String,
            moment: ReminderMoment,
        ) {
            contentIntent = pendingIntents.content(route)
            configure {
                setAutoCancel(true)
                setTimeoutAfter(moment.millisLeftToday)
            }
        }

        private fun name(
            name: String?,
            number: Int,
        ): String = name?.let(::notificationName) ?: context.getString(R.string.program_session, number)

        // The texts are English, whatever the locale of the device is.
        private fun joined(names: List<String>): String = ListFormatter.getInstance(Locale.ENGLISH).format(names)

        private fun separated(vararg parts: String): String =
            parts.joinToString(context.getString(R.string.workout_value_separator))

        private fun time(minutes: Int): String {
            val regional = RegionalSettings.from(context)
            return LocalTime
                .of(minutes / MINUTES_PER_HOUR, minutes % MINUTES_PER_HOUR)
                .format(DateTimeFormatter.ofPattern(regional.timePattern, regional.locale))
        }

        private fun day(
            date: LocalDate,
            today: LocalDate,
        ): String =
            if (date == today.minusDays(1)) {
                context.getString(R.string.reminder_yesterday)
            } else {
                date.format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH))
            }
    }

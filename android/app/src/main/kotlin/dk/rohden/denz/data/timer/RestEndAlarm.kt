package dk.rohden.denz.data.timer

import android.app.AlarmManager
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dk.rohden.denz.domain.timer.RestClock
import dk.rohden.denz.domain.timer.RestTimer
import dk.rohden.denz.notifications.DenzPendingIntents
import java.time.Clock
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/** The one system alarm that wakes Denz when the running rest ends. It is inexact: it can be late, never early. */
@Singleton
class RestEndAlarm
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val pendingIntents: DenzPendingIntents,
        private val clock: Clock,
    ) {
        private val alarms get() = context.getSystemService(AlarmManager::class.java)

        /** An alarm of a rest that is over is left alone, as it may still be on its way. */
        fun follow(rest: RestTimer?) {
            when {
                rest == null -> cancel()
                !RestClock.isOver(rest, clock.instant()) -> set(rest.endsAt, rest.id)
            }
        }

        fun set(
            endsAt: Instant,
            timerId: String,
        ) = alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endsAt.toEpochMilli(), wakeUp(timerId))

        fun cancel() = alarms.cancel(wakeUp(""))

        private fun wakeUp(timerId: String) =
            pendingIntents.broadcast(RestEndReceiver::class.java) { putExtra(RestEndReceiver.EXTRA_TIMER_ID, timerId) }
    }

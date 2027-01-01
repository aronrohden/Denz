package dk.rohden.denz.data.timer

import dk.rohden.denz.domain.timer.RestLimits
import dk.rohden.denz.domain.timer.RestTimer
import dk.rohden.denz.notifications.CooldownFinishedRenderer
import dk.rohden.denz.notifications.pinned.PinnedSessionPublisher
import java.time.Clock
import java.time.Duration
import javax.inject.Inject
import javax.inject.Singleton

/** What happens when the alarm of a rest fires. */
@Singleton
class RestEndHandler
    @Inject
    constructor(
        private val rest: RestTimerController,
        private val notice: CooldownFinishedRenderer,
        private val pinnedSession: PinnedSessionPublisher,
        private val clock: Clock,
    ) {
        suspend fun handle(timerId: String) {
            rest.takeEndedAway(timerId)?.let { tell(it) }
            // Also when there is nothing to tell: the card can still count down a rest that is over.
            pinnedSession.refresh()
        }

        private suspend fun tell(ended: RestTimer) {
            val late = Duration.between(ended.endsAt, clock.instant())
            if (late <= Duration.ofSeconds(RestLimits.LATEST_NOTICE_SECONDS.toLong())) notice.post(ended.workoutId)
        }
    }

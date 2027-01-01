package dk.rohden.denz.domain.timer

import java.time.Duration
import java.time.Instant

object RestClock {
    /** Never more than the rest's length, so that a clock moved back cannot make a rest longer. */
    fun remaining(
        timer: RestTimer,
        now: Instant,
    ): Duration =
        Duration
            .between(now, timer.endsAt)
            .coerceIn(Duration.ZERO, Duration.ofSeconds(timer.lengthSeconds.toLong()))

    /** The part of the rest that is left, from 1 down to 0. */
    fun fraction(
        timer: RestTimer,
        now: Instant,
    ): Float = remaining(timer, now).toMillis() / (timer.lengthSeconds * MILLIS_PER_SECOND).toFloat()

    fun isOver(
        timer: RestTimer,
        now: Instant,
    ): Boolean = remaining(timer, now).isZero

    /** 30 s more, up to 10:00 remaining. The length grows with it, so that the ring never overflows. */
    fun extend(
        timer: RestTimer,
        now: Instant,
    ): RestTimer {
        val extended =
            remaining(timer, now)
                .plusSeconds(RestLimits.EXTEND_STEP_SECONDS.toLong())
                .coerceAtMost(Duration.ofSeconds(RestLimits.MAX_SECONDS.toLong()))
        return timer.copy(
            endsAt = now + extended,
            lengthSeconds = maxOf(timer.lengthSeconds, wholeSeconds(extended)),
        )
    }

    /** Rounded up, so that a countdown shows 0:00 only when the rest is over. */
    fun wholeSeconds(left: Duration): Int = ((left.toMillis() + MILLIS_PER_SECOND - 1) / MILLIS_PER_SECOND).toInt()
}

private const val MILLIS_PER_SECOND = 1_000L

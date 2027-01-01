package dk.rohden.denz.domain.timer

import java.time.Instant

/** The rest after the set [setId]. A set that is completed again gets another [id]. */
data class RestTimer(
    val id: String,
    val workoutId: String,
    val setId: String,
    val startedAt: Instant,
    val endsAt: Instant,
    val lengthSeconds: Int,
    /** Whether the end of this rest was signalled. */
    val alerted: Boolean = false,
)

object RestLimits {
    const val MAX_SECONDS = 600
    const val EXTEND_STEP_SECONDS = 30

    /** How long after its end a rest is still worth telling about. */
    const val LATEST_NOTICE_SECONDS = 300
}

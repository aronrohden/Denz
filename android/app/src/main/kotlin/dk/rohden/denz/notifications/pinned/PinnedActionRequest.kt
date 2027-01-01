package dk.rohden.denz.notifications.pinned

import android.content.Intent

private const val UUID_PATTERN = """[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}"""

internal val uuid = Regex(UUID_PATTERN)

/** A set's id and the instant it was completed at, as the rest timer names itself. */
private val timerName = Regex("""$UUID_PATTERN:[0-9]{1,19}""")

enum class PinnedAction(
    val code: String,
) {
    SET_DONE("set_done"),
    SKIP_SET("skip_set"),
    SKIP_REST("skip_rest"),
}

/** What a button of the card asks for, and what the card showed when it was built. */
data class PinnedActionRequest(
    val action: PinnedAction,
    val workoutId: String,
    /** The set Set done and Skip set are about. */
    val setId: String? = null,
    /** The rest Skip rest is about. */
    val timerId: String? = null,
) {
    fun writeTo(intent: Intent) {
        intent
            .putExtra(EXTRA_ACTION, action.code)
            .putExtra(EXTRA_WORKOUT_ID, workoutId)
            .putExtra(EXTRA_SET_ID, setId)
            .putExtra(EXTRA_TIMER_ID, timerId)
    }

    companion object {
        const val EXTRA_ACTION = "dk.rohden.denz.extra.ACTION"
        const val EXTRA_WORKOUT_ID = "dk.rohden.denz.extra.WORKOUT_ID"
        const val EXTRA_SET_ID = "dk.rohden.denz.extra.SET_ID"
        const val EXTRA_TIMER_ID = "dk.rohden.denz.extra.TIMER_ID"

        /** Null for anything the card cannot have sent. */
        fun from(intent: Intent): PinnedActionRequest? {
            val code = intent.getStringExtra(EXTRA_ACTION)
            val action = PinnedAction.entries.firstOrNull { it.code == code }
            val workoutId = intent.getStringExtra(EXTRA_WORKOUT_ID)?.takeIf(uuid::matches)
            if (action == null || workoutId == null) return null
            val request =
                PinnedActionRequest(
                    action = action,
                    workoutId = workoutId,
                    setId = intent.getStringExtra(EXTRA_SET_ID)?.takeIf(uuid::matches),
                    timerId = intent.getStringExtra(EXTRA_TIMER_ID)?.takeIf(timerName::matches),
                )
            val target = if (action == PinnedAction.SKIP_REST) request.timerId else request.setId
            return request.takeIf { target != null }
        }
    }
}

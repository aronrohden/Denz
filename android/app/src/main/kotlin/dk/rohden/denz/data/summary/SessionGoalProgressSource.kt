package dk.rohden.denz.data.summary

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import javax.inject.Inject

/**
 * How far a session moved an active goal. [before] and [after] are fractions of the goal, and the texts say the same in
 * the goal's own values.
 */
data class SessionGoalProgress(
    val goalId: String,
    val title: String,
    val before: Float,
    val after: Float,
    val achieved: Boolean,
    val beforeText: String? = null,
    val afterText: String? = null,
)

interface SessionGoalProgressSource {
    fun observe(workoutId: String): Flow<List<SessionGoalProgress>>
}

class NoSessionGoalProgress
    @Inject
    constructor() : SessionGoalProgressSource {
        override fun observe(workoutId: String): Flow<List<SessionGoalProgress>> = flowOf(emptyList())
    }

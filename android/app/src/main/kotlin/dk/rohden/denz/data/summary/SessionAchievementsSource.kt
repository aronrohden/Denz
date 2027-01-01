package dk.rohden.denz.data.summary

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import javax.inject.Inject

data class SessionAchievement(
    val id: String,
    val title: String,
    val iconCode: String,
)

/** What the session of a workout achieved. */
interface SessionAchievementsSource {
    fun observe(workoutId: String): Flow<List<SessionAchievement>>
}

class NoSessionAchievements
    @Inject
    constructor() : SessionAchievementsSource {
        override fun observe(workoutId: String): Flow<List<SessionAchievement>> = flowOf(emptyList())
    }

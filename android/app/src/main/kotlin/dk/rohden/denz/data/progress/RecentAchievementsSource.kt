package dk.rohden.denz.data.progress

import dk.rohden.denz.domain.progress.Earned
import dk.rohden.denz.domain.progress.ProgressLink
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject

data class RecentAchievement(
    val id: String,
    val title: String,
    val iconKey: String,
    override val achievedAt: Instant,
    val link: ProgressLink,
) : Earned

/** The achievements that HIGHLIGHTS lists beside the records. */
interface RecentAchievementsSource {
    /** Those earned on [date] or later. */
    fun observeSince(date: LocalDate): Flow<List<RecentAchievement>>
}

/** No feature earns achievements yet. */
class NoRecentAchievements
    @Inject
    constructor() : RecentAchievementsSource {
        override fun observeSince(date: LocalDate): Flow<List<RecentAchievement>> = flowOf(emptyList())
    }

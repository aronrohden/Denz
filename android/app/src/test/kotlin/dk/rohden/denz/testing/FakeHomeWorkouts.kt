package dk.rohden.denz.testing

import dk.rohden.denz.home.ui.HomeWorkouts
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull

/** Whether a workout is live, which [live] tells once it is not null, and the quick starts of Home. */
internal class FakeHomeWorkouts(
    live: Boolean? = false,
) : HomeWorkouts {
    val live = MutableStateFlow(live)
    var quickStarts = 0
        private set

    override fun observeLive(): Flow<Boolean> = live.filterNotNull()

    override suspend fun startQuick(): String? {
        if (live.value == true) return null
        quickStarts++
        live.value = true
        return "quick-$quickStarts"
    }
}

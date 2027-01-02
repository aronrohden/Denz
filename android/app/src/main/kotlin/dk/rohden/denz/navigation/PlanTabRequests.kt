package dk.rohden.denz.navigation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dk.rohden.denz.plan.ui.PlanTab

/** A tab that Plan is to open on, held until it has been shown. */
internal class PlanTabRequests {
    var requested by mutableStateOf<PlanTab?>(null)
        private set

    fun request(tab: PlanTab) {
        requested = tab
    }

    fun shown() {
        requested = null
    }
}

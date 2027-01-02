package dk.rohden.denz.progress.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import dk.rohden.denz.domain.progress.ProgressLink
import kotlinx.coroutines.flow.Flow

/** A section that another feature fills, with its own header. */
@Immutable
class ProgressSlot(
    /** The section waits for the first value, and those below it wait with it. */
    val isShown: Flow<Boolean>,
    val content: @Composable (onLink: (ProgressLink) -> Unit) -> Unit,
)

/** The sections that other features provide; a missing one is hidden. */
@Immutable
data class ProgressSlots(
    val goals: ProgressSlot? = null,
    val body: ProgressSlot? = null,
    val achievementsEntry: ProgressSlot? = null,
) {
    operator fun get(section: ProgressSection): ProgressSlot? =
        when (section) {
            ProgressSection.GOALS -> goals
            ProgressSection.BODY -> body
            ProgressSection.ACHIEVEMENTS -> achievementsEntry
            else -> null
        }
}

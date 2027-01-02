package dk.rohden.denz.home.ui

import androidx.compose.runtime.Immutable
import dk.rohden.denz.data.user.DisplayNameResult
import dk.rohden.denz.data.workout.PendingReview
import dk.rohden.denz.domain.timer.RestTimer
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import java.time.Instant

/** The views of Home, in the order of the toggle and the pages. */
enum class HomeView {
    CURRENT,
    PROGRESS,
}

/** A card that another feature places on Home. They are shown in the order of declaration. */
sealed interface OtherCard {
    data object Welcome : OtherCard
}

@Immutable
data class WelcomeUiState(
    val cardVisible: Boolean = false,
    val displayName: String? = null,
    val weightUnit: WeightUnit = WeightUnit.KG,
    val distanceUnit: DistanceUnit = DistanceUnit.KM,
)

@Immutable
class WelcomeActions(
    val onNameChange: (String) -> DisplayNameResult,
    val onWeightUnitSelect: (WeightUnit) -> Unit,
    val onDistanceUnitSelect: (DistanceUnit) -> Unit,
    val onHandled: () -> Unit,
)

@Immutable
class HomeWorkoutActions(
    val onOpenWorkout: (String) -> Unit,
    val onReview: (String) -> Unit,
    val onDismissReview: (String) -> Unit,
    val elapsedMillis: (Instant) -> Long,
    val restMillisLeft: (RestTimer) -> Long,
)

@Immutable
data class HomeUiState(
    val selectedView: HomeView = HomeView.CURRENT,
    /** Null until it is known whether a workout is live. */
    val workoutLive: Boolean? = null,
    /** Set from a start until its workout screen is opened. */
    val startedWorkoutId: String? = null,
    val activeWorkout: ActiveWorkoutModel? = null,
    /** Auto-finished workouts whose note is to be reviewed, newest first. */
    val reviewNotes: List<PendingReview> = emptyList(),
    /** True from a rejected write until its message is gone. */
    val writeFailed: Boolean = false,
    val welcome: WelcomeUiState = WelcomeUiState(),
) {
    val otherCards: List<OtherCard>
        get() = listOfNotNull(OtherCard.Welcome.takeIf { welcome.cardVisible })
}

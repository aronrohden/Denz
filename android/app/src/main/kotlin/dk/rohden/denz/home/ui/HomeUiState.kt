package dk.rohden.denz.home.ui

import androidx.compose.runtime.Immutable
import dk.rohden.denz.data.user.DisplayNameResult
import dk.rohden.denz.data.workout.PendingReview
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.StartAheadChoice
import dk.rohden.denz.domain.timer.RestTimer
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.schedule.ui.StartAheadSheetModel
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
    val onOpenCard: (WorkoutCardModel) -> Unit,
    val onStart: (OccurrenceKey) -> Unit,
    val onStartAhead: (StartAheadChoice) -> Unit,
    val onStartAheadDismiss: () -> Unit,
    val onGoToPrograms: () -> Unit,
    val onOpenMuscleGroup: (String) -> Unit,
    val elapsedMillis: (Instant) -> Long,
    val restMillisLeft: (RestTimer) -> Long,
)

/** What the Current view shows. */
@Immutable
sealed interface CurrentState {
    /** Until the stored data has been read: no cards and no empty message. */
    data object NotLoaded : CurrentState

    @Immutable
    data class Loaded(
        val activeWorkout: ActiveWorkoutModel? = null,
        /** Auto-finished workouts whose note is to be reviewed, newest first. */
        val reviewNotes: List<PendingReview> = emptyList(),
        val todayCards: List<WorkoutCardModel> = emptyList(),
        val nextUp: WorkoutCardModel? = null,
        val noActiveProgram: Boolean = false,
        val otherCards: List<OtherCard> = emptyList(),
    ) : CurrentState
}

@Immutable
data class HomeUiState(
    val selectedView: HomeView = HomeView.CURRENT,
    /** Null until it is known whether a workout is live. */
    val workoutLive: Boolean? = null,
    /** Set from a start until its workout screen is opened. */
    val startedWorkoutId: String? = null,
    val current: CurrentState = CurrentState.NotLoaded,
    /** True from a tap on Start until the workout is live or it is known that none was started. */
    val starting: Boolean = false,
    /** Asks what to do with the sessions that a start ahead passes over. */
    val startAheadSheet: StartAheadSheetModel? = null,
    /** True from a rejected write until its message is gone. */
    val writeFailed: Boolean = false,
    val welcome: WelcomeUiState = WelcomeUiState(),
)

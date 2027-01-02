package dk.rohden.denz.testing

import androidx.lifecycle.SavedStateHandle
import dk.rohden.denz.data.user.DisplayNameResult
import dk.rohden.denz.home.ui.HomeSchedule
import dk.rohden.denz.home.ui.HomeScheduleActions
import dk.rohden.denz.home.ui.HomeStores
import dk.rohden.denz.home.ui.HomeViewModel
import dk.rohden.denz.home.ui.HomeWorkoutActions
import dk.rohden.denz.home.ui.HomeWorkouts
import dk.rohden.denz.home.ui.WelcomeActions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

internal fun newHomeViewModel(
    stores: HomeStores = FakeHomeStores(welcomeHandled = true),
    scope: CoroutineScope,
    workouts: HomeWorkouts = FakeHomeWorkouts(),
    savedState: SavedStateHandle = SavedStateHandle(),
    schedule: HomeSchedule = FakeHomeSchedule(),
    computation: CoroutineContext = EmptyCoroutineContext,
): HomeViewModel =
    HomeViewModel(
        stores,
        scope,
        workouts,
        schedule,
        savedState,
        observationScope = scope,
        computation = computation,
    )

internal val NoWelcomeActions =
    WelcomeActions(
        onNameChange = { DisplayNameResult.Accepted(null) },
        onWeightUnitSelect = {},
        onDistanceUnitSelect = {},
        onHandled = {},
    )

internal val NoScheduleActions =
    HomeScheduleActions(
        onMissedPush = { _, _ -> },
        onMissedSkip = {},
        onPickUpTheSlack = {},
        onPushScope = {},
        onPushScopeDismiss = {},
        onUndo = {},
        onUndoPromptDismiss = {},
    )

internal val NoWorkoutActions =
    HomeWorkoutActions(
        onOpenWorkout = {},
        onReview = {},
        onDismissReview = {},
        onOpenCard = {},
        onStart = {},
        onStartAhead = {},
        onStartAheadDismiss = {},
        onGoToPrograms = {},
        onOpenMuscleGroup = {},
        elapsedMillis = { 0 },
        restMillisLeft = { 0 },
        schedule = NoScheduleActions,
    )

internal fun newTestScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

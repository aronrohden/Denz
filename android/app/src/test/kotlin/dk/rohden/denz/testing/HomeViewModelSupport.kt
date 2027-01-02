package dk.rohden.denz.testing

import androidx.lifecycle.SavedStateHandle
import dk.rohden.denz.data.user.DisplayNameResult
import dk.rohden.denz.home.ui.HomeStores
import dk.rohden.denz.home.ui.HomeViewModel
import dk.rohden.denz.home.ui.HomeWorkoutActions
import dk.rohden.denz.home.ui.HomeWorkouts
import dk.rohden.denz.home.ui.WelcomeActions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

internal fun newHomeViewModel(
    stores: HomeStores = FakeHomeStores(welcomeHandled = true),
    scope: CoroutineScope,
    workouts: HomeWorkouts = FakeHomeWorkouts(),
    savedState: SavedStateHandle = SavedStateHandle(),
): HomeViewModel = HomeViewModel(stores, scope, workouts, savedState, observationScope = scope)

internal val NoWelcomeActions =
    WelcomeActions(
        onNameChange = { DisplayNameResult.Accepted(null) },
        onWeightUnitSelect = {},
        onDistanceUnitSelect = {},
        onHandled = {},
    )

internal val NoWorkoutActions =
    HomeWorkoutActions(
        onOpenWorkout = {},
        onReview = {},
        onDismissReview = {},
        elapsedMillis = { 0 },
        restMillisLeft = { 0 },
    )

internal fun newTestScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

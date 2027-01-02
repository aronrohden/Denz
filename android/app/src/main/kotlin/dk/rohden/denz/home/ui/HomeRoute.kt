package dk.rohden.denz.home.ui

import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.core.layout.WindowSizeClass

@Composable
fun HomeRoute(
    viewModel: HomeViewModel,
    onOpenWorkout: (String) -> Unit,
    onOpenLog: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val welcomeActions =
        remember(viewModel) {
            WelcomeActions(
                onNameChange = viewModel::saveDisplayName,
                onWeightUnitSelect = viewModel::selectWeightUnit,
                onDistanceUnitSelect = viewModel::selectDistanceUnit,
                onHandled = viewModel::markWelcomeHandled,
            )
        }
    val expanded =
        currentWindowAdaptiveInfoV2()
            .windowSizeClass
            .isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND)
    // Both views are shown, so that narrowing the window again starts on Current.
    LaunchedEffect(expanded) { if (expanded) viewModel.selectView(HomeView.CURRENT) }
    val openWorkout by rememberUpdatedState(onOpenWorkout)
    val openLog by rememberUpdatedState(onOpenLog)
    val workoutActions =
        remember(viewModel) {
            HomeWorkoutActions(
                onOpenWorkout = { openWorkout(it) },
                onReview = {
                    viewModel.reviews.markReviewed(it)
                    openLog(it)
                },
                onDismissReview = viewModel.reviews::markReviewed,
                elapsedMillis = viewModel.elapsedMillis,
                restMillisLeft = viewModel.restMillisLeft,
            )
        }
    LaunchedEffect(uiState.startedWorkoutId) {
        uiState.startedWorkoutId?.let {
            viewModel.startedWorkoutOpened()
            openWorkout(it)
        }
    }
    HomeScreen(
        uiState = uiState,
        expanded = expanded,
        onSelectView = viewModel::selectView,
        onStartEmpty = viewModel::startEmpty,
        welcomeActions = welcomeActions,
        workoutActions = workoutActions,
        modifier = modifier,
        onWriteFailureDismiss = viewModel.reviews::writeFailureShown,
    )
}

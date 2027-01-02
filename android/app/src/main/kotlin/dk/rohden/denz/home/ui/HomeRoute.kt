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
    modifier: Modifier = Modifier,
    workoutEntry: (@Composable () -> Unit)? = null,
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
        modifier = modifier,
        workoutEntry = workoutEntry,
    )
}

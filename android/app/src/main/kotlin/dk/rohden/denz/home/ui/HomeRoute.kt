package dk.rohden.denz.home.ui

import android.text.format.DateFormat
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.core.layout.WindowSizeClass
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.RegionalSettings
import dk.rohden.denz.domain.schedule.OccurrenceKey

private const val WEEKDAY_DATE_SKELETON = "yMMMEd"

@Composable
fun HomeRoute(
    viewModel: HomeViewModel,
    onOpenWorkout: (String) -> Unit,
    onOpenLog: (String) -> Unit,
    onOpenPreview: (OccurrenceKey) -> Unit,
    onGoToPrograms: () -> Unit,
    onOpenMuscleGroup: (String) -> Unit,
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
    val workoutActions =
        rememberWorkoutActions(viewModel, onOpenWorkout, onOpenLog, onOpenPreview, onGoToPrograms, onOpenMuscleGroup)
    val regional = LocalRegionalSettings.current
    LaunchedEffect(viewModel, regional) { viewModel.formatIn(homeFormats(regional)) }
    LaunchedEffect(uiState.startedWorkoutId) {
        uiState.startedWorkoutId?.let {
            viewModel.startedWorkoutOpened()
            workoutActions.onOpenWorkout(it)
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
        onWriteFailureDismiss = viewModel::writeFailureShown,
    )
}

@Composable
private fun rememberWorkoutActions(
    viewModel: HomeViewModel,
    onOpenWorkout: (String) -> Unit,
    onOpenLog: (String) -> Unit,
    onOpenPreview: (OccurrenceKey) -> Unit,
    onGoToPrograms: () -> Unit,
    onOpenMuscleGroup: (String) -> Unit,
): HomeWorkoutActions {
    val openWorkout by rememberUpdatedState(onOpenWorkout)
    val openLog by rememberUpdatedState(onOpenLog)
    val openPreview by rememberUpdatedState(onOpenPreview)
    val goToPrograms by rememberUpdatedState(onGoToPrograms)
    val openMuscleGroup by rememberUpdatedState(onOpenMuscleGroup)
    return remember(viewModel) {
        HomeWorkoutActions(
            onOpenWorkout = { openWorkout(it) },
            onReview = {
                viewModel.reviews.markReviewed(it)
                openLog(it)
            },
            onDismissReview = viewModel.reviews::markReviewed,
            onOpenCard = { card ->
                val log = card.logId?.let { viewModel.logDestination(it) }
                if (log == null) openPreview(card.occurrence) else openLog(log)
            },
            onStart = viewModel.starts::start,
            onStartAhead = viewModel.starts::confirm,
            onStartAheadDismiss = viewModel.starts::dismiss,
            onGoToPrograms = { goToPrograms() },
            onOpenMuscleGroup = { openMuscleGroup(it) },
            elapsedMillis = viewModel.elapsedMillis,
            restMillisLeft = viewModel.restMillisLeft,
            schedule =
                HomeScheduleActions(
                    onMissedPush = viewModel.missed::push,
                    onMissedSkip = viewModel.missed::skip,
                    onPickUpTheSlack = viewModel.missed::pickUpTheSlack,
                    onPushScope = viewModel.missed::pushWith,
                    onPushScopeDismiss = viewModel.missed::dismissScopes,
                    onUndo = viewModel.missed::undo,
                    onUndoPromptDismiss = viewModel.missed::dismissUndo,
                ),
        )
    }
}

private fun homeFormats(regional: RegionalSettings) =
    HomeFormats(
        locale = regional.locale,
        datePattern = DateFormat.getBestDateTimePattern(regional.locale, WEEKDAY_DATE_SKELETON),
        timePattern = regional.timePattern,
    )

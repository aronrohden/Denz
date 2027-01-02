package dk.rohden.denz.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import dk.rohden.denz.calendar.ui.CalendarRoute
import dk.rohden.denz.calendar.ui.CalendarSessionRow
import dk.rohden.denz.calendar.ui.CalendarViewModel
import dk.rohden.denz.calendar.ui.SessionPreviewViewModel
import dk.rohden.denz.data.schedule.WorkoutLogDestination
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.exercises.ui.ExerciseTitle
import dk.rohden.denz.exercises.ui.ExercisesRoute
import dk.rohden.denz.exercises.ui.ExercisesViewModel
import dk.rohden.denz.gyms.ui.GymsRoute
import dk.rohden.denz.gyms.ui.GymsViewModel
import dk.rohden.denz.plan.ui.PlanScreen
import dk.rohden.denz.portable.ui.rememberShareSheet
import dk.rohden.denz.programs.ui.ProgramsRoute
import dk.rohden.denz.programs.ui.ProgramsViewModel
import dk.rohden.denz.programs.ui.ReadOnlyBlockSummaryLine
import dk.rohden.denz.calendar.ui.SessionPreviewRoute as SessionPreviewScreenRoute

internal fun NavGraphBuilder.planHomeRoute(
    navController: NavHostController,
    exercisesViewModelProvider: @Composable () -> ExercisesViewModel,
    gymsViewModelProvider: @Composable () -> GymsViewModel,
    programsViewModelProvider: @Composable () -> ProgramsViewModel,
    calendarViewModelProvider: @Composable (NavBackStackEntry) -> CalendarViewModel,
    onOpenWorkoutLog: ((WorkoutLogDestination) -> Unit)?,
    tabRequests: PlanTabRequests,
) {
    composable<PlanRoute> { entry ->
        val gyms = gymsViewModelProvider()
        val gymPrompts = gymPrompts(gyms)
        DeleteFromGymEditor(entry, gyms::delete)
        val programs = programsViewModelProvider()
        val programPrompts = programPrompts(entry, programs)
        val importPlan = rememberImportNavigation(navController)
        val exercises = exercisesViewModelProvider()
        val calendar = calendarViewModelProvider(entry)
        PlanScreen(
            requestedTab = tabRequests.requested,
            onRequestedTabShow = tabRequests::shown,
            calendarPrompts = calendarPrompts(calendar),
            prompts = exercisePrompts(exercises),
            onManageMuscleGroups = { navController.navigate(MuscleGroupsRoute) { launchSingleTop = true } },
            onManageEquipment = { navController.navigate(EquipmentListRoute) { launchSingleTop = true } },
            onManageVariations = { navController.navigate(VariationsRoute) { launchSingleTop = true } },
            onNewExercise = { navController.navigate(ExerciseEditorRoute()) { launchSingleTop = true } },
            exercisesContent = { padding ->
                ExercisesRoute(
                    viewModel = exercises,
                    contentPadding = padding,
                    onOpen = { navController.navigate(ExerciseEditorRoute(it)) { launchSingleTop = true } },
                    onShare = rememberShareSheet(),
                )
            },
            onNewProgram = programs::startNewProgram,
            programsContent = {
                ProgramsRoute(
                    viewModel = programs,
                    contentPadding = it,
                    onOpen = navController::openProgram,
                    onShare = rememberShareSheet(),
                    onImportFile = importPlan,
                )
            },
            calendarContent = { padding, onGoToPrograms ->
                CalendarRoute(
                    viewModel = calendar,
                    contentPadding = padding,
                    onGoToPrograms = onGoToPrograms,
                    onSessionSelect = navController::openSessionPreview,
                    onOpenWorkoutLog = onOpenWorkoutLog,
                )
            },
            onNewGym = { navController.navigate(GymEditorRoute()) { launchSingleTop = true } },
            gymsContent = { padding ->
                GymsRoute(
                    viewModel = gyms,
                    contentPadding = padding,
                    onOpen = { navController.navigate(GymEditorRoute(it)) { launchSingleTop = true } },
                    onShare = rememberShareSheet(),
                )
            },
            programPrompts = programPrompts,
            gymPrompts = gymPrompts,
        )
    }
}

internal fun NavGraphBuilder.sessionPreviewRoute(
    navController: NavHostController,
    viewModelProvider: @Composable (NavBackStackEntry) -> SessionPreviewViewModel,
) {
    composable<SessionPreviewDestination> { entry ->
        SessionPreviewScreenRoute(
            viewModel = viewModelProvider(entry),
            onNavigateUp = { navController.popBackStack() },
            onOpenInProgram = navController::openProgram,
            // Back from the workout returns to what the preview was opened from.
            onOpenWorkout = { id ->
                navController.openWorkout(id) {
                    popUpTo<SessionPreviewDestination> {
                        inclusive =
                            true
                    }
                }
            },
            blockTitleContent = { ExerciseTitle(it) },
            blockSummaryContent = { ReadOnlyBlockSummaryLine(it) },
        )
    }
}

private fun NavHostController.openSessionPreview(row: CalendarSessionRow) {
    row.occurrence?.let(::openSessionPreview)
}

internal fun NavHostController.openSessionPreview(occurrence: OccurrenceKey) {
    navigate(
        SessionPreviewDestination(
            runId = occurrence.runId,
            phaseId = occurrence.slot.phaseId,
            iteration = occurrence.slot.iteration,
            dayId = occurrence.slot.dayId,
            sessionId = occurrence.sessionId,
        ),
    ) { launchSingleTop = true }
}

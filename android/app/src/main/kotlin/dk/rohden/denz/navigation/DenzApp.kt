package dk.rohden.denz.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.navigation
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import dk.rohden.denz.R
import dk.rohden.denz.account.ui.AccountDeletionViewModel
import dk.rohden.denz.calendar.ui.CalendarViewModel
import dk.rohden.denz.calendar.ui.SessionPreviewViewModel
import dk.rohden.denz.data.schedule.WorkoutLogDestination
import dk.rohden.denz.exercises.ui.EquipmentEditorViewModel
import dk.rohden.denz.exercises.ui.EquipmentListViewModel
import dk.rohden.denz.exercises.ui.ExerciseEditorViewModel
import dk.rohden.denz.exercises.ui.ExercisePickerViewModel
import dk.rohden.denz.exercises.ui.ExercisesViewModel
import dk.rohden.denz.exercises.ui.MuscleGroupEditorViewModel
import dk.rohden.denz.exercises.ui.MuscleGroupsViewModel
import dk.rohden.denz.exercises.ui.VariationEditorViewModel
import dk.rohden.denz.exercises.ui.VariationsViewModel
import dk.rohden.denz.gyms.ui.GymEditorViewModel
import dk.rohden.denz.gyms.ui.GymsViewModel
import dk.rohden.denz.home.ui.HomeViewModel
import dk.rohden.denz.logdetail.ui.LogDetailViewModel
import dk.rohden.denz.plan.ui.PlanPrompts
import dk.rohden.denz.plan.ui.PlanTab
import dk.rohden.denz.portable.ui.ImportRequest
import dk.rohden.denz.portable.ui.ImportViewModel
import dk.rohden.denz.portable.ui.rememberImportPicker
import dk.rohden.denz.profile.ui.ProfileViewModel
import dk.rohden.denz.programs.ui.ProgramEditorViewModel
import dk.rohden.denz.programs.ui.ProgramsViewModel
import dk.rohden.denz.progress.ui.ProgressViewModel
import dk.rohden.denz.progress.ui.TrendViewModel
import dk.rohden.denz.settings.ui.LicenceViewModel
import dk.rohden.denz.settings.ui.LicencesViewModel
import dk.rohden.denz.settings.ui.SettingsViewModel
import dk.rohden.denz.summary.ui.WorkoutSummaryViewModel
import dk.rohden.denz.workout.ui.MiniBarViewModel
import dk.rohden.denz.workout.ui.WorkoutViewModel
import dk.rohden.denz.account.ui.AccountDeletionRoute as AccountDeletionScreenRoute
import dk.rohden.denz.profile.ui.ProfileRoute as ProfileScreenRoute
import dk.rohden.denz.settings.ui.LicenceRoute as LicenceScreenRoute
import dk.rohden.denz.settings.ui.LicencesRoute as LicencesScreenRoute
import dk.rohden.denz.settings.ui.SettingsRoute as SettingsScreenRoute

@Composable
fun DenzApp(
    navController: NavHostController = rememberNavController(),
    syncNeedsAttention: Boolean = false,
    homeViewModelProvider: @Composable () -> HomeViewModel = { hiltViewModel() },
    progressViewModelProvider: @Composable () -> ProgressViewModel = { hiltViewModel() },
    profileViewModelProvider: @Composable () -> ProfileViewModel = { hiltViewModel() },
    settingsViewModelProvider: @Composable () -> SettingsViewModel = { hiltViewModel() },
    accountDeletionViewModelProvider: @Composable () -> AccountDeletionViewModel = { hiltViewModel() },
    licencesViewModelProvider: @Composable () -> LicencesViewModel = { hiltViewModel() },
    licenceViewModelProvider: @Composable (String) -> LicenceViewModel = { identifier ->
        hiltViewModel<LicenceViewModel, LicenceViewModel.Factory> { it.create(identifier) }
    },
    exercisesViewModelProvider: @Composable () -> ExercisesViewModel = { hiltViewModel() },
    muscleGroupsViewModelProvider: @Composable () -> MuscleGroupsViewModel = { hiltViewModel() },
    muscleGroupEditorViewModelProvider: @Composable () -> MuscleGroupEditorViewModel = { hiltViewModel() },
    equipmentListViewModelProvider: @Composable () -> EquipmentListViewModel = { hiltViewModel() },
    equipmentEditorViewModelProvider: @Composable () -> EquipmentEditorViewModel = { hiltViewModel() },
    variationsViewModelProvider: @Composable () -> VariationsViewModel = { hiltViewModel() },
    variationEditorViewModelProvider: @Composable () -> VariationEditorViewModel = { hiltViewModel() },
    exerciseEditorViewModelProvider: @Composable () -> ExerciseEditorViewModel = { hiltViewModel() },
    gymsViewModelProvider: @Composable () -> GymsViewModel = { hiltViewModel() },
    gymEditorViewModelProvider: @Composable () -> GymEditorViewModel = { hiltViewModel() },
    importViewModelProvider: @Composable () -> ImportViewModel = { hiltViewModel() },
    programsViewModelProvider: @Composable () -> ProgramsViewModel = { hiltViewModel() },
    programEditorViewModelProvider: @Composable (NavBackStackEntry) -> ProgramEditorViewModel = { hiltViewModel(it) },
    calendarViewModelProvider: @Composable (NavBackStackEntry) -> CalendarViewModel = { hiltViewModel(it) },
    sessionPreviewViewModelProvider: @Composable (NavBackStackEntry) -> SessionPreviewViewModel = { hiltViewModel(it) },
    onOpenWorkoutLog: ((WorkoutLogDestination) -> Unit)? = null,
    exercisePickerViewModelProvider: @Composable () -> ExercisePickerViewModel = { hiltViewModel() },
    importRequest: ImportRequest? = null,
    workoutViewModelProvider: @Composable (NavBackStackEntry) -> WorkoutViewModel = { hiltViewModel(it) },
    logDetailViewModelProvider: @Composable (NavBackStackEntry) -> LogDetailViewModel = { hiltViewModel(it) },
    miniBarViewModelProvider: (@Composable () -> MiniBarViewModel)? = null,
    summaryViewModelProvider: @Composable (NavBackStackEntry) -> WorkoutSummaryViewModel = { hiltViewModel(it) },
    routeRequest: RouteRequest? = null,
    trendViewModelProvider: @Composable (NavBackStackEntry) -> TrendViewModel = { hiltViewModel(it) },
) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val selected = backStackEntry?.destination?.topLevelDestination()
    val showsImport = backStackEntry?.destination?.hasRoute<ImportRoute>() ?: (importRequest != null)
    val planTabRequests = remember { PlanTabRequests() }
    DenzNavigationScaffold(
        selected = selected,
        onSelect = { navController.open(it, selected) },
        badges = syncBadges(syncNeedsAttention),
        showsNavigation = !showsImport && backStackEntry?.destination?.isFocused != true,
        bottomAccessory = miniWorkoutBar(navController, backStackEntry?.destination, miniBarViewModelProvider),
    ) {
        DenzNavHost(
            navController = navController,
            // A screen opened for another app's file holds only its import.
            startDestination = importRequest?.let { ImportRoute(it.source) } ?: HomeGraph,
        ) {
            val muscleGroups =
                muscleGroupGraph(navController, muscleGroupsViewModelProvider, muscleGroupEditorViewModelProvider)
            val homeProviders = homeProviders(homeViewModelProvider, progressViewModelProvider, trendViewModelProvider)
            home(navController, homeProviders, sessionPreviewViewModelProvider, muscleGroups) {
                navController.openPrograms(planTabRequests)
            }
            plan(
                navController,
                exercisesViewModelProvider,
                gymsViewModelProvider,
                programsViewModelProvider,
                calendarViewModelProvider,
                sessionPreviewViewModelProvider,
                onOpenWorkoutLog ?: { navController.navigate(LogDetailRoute(it.logId)) { launchSingleTop = true } },
                planTabRequests,
            ) {
                programEditorDestination(navController, programEditorViewModelProvider, exercisePickerViewModelProvider)
                exerciseEditorDestination(navController, exerciseEditorViewModelProvider)
                muscleGroups()
                equipmentDestinations(navController, equipmentListViewModelProvider, equipmentEditorViewModelProvider)
                variationDestinations(navController, variationsViewModelProvider, variationEditorViewModelProvider)
                gymEditorDestination(navController, gymEditorViewModelProvider)
            }
            importDestination(navController, importViewModelProvider)
            workoutDestination(
                navController,
                workoutViewModelProvider,
                logDetailViewModelProvider,
                summaryViewModelProvider,
                exercisePickerViewModelProvider,
            )
            profile(
                navController,
                profileViewModelProvider,
                settingsViewModelProvider,
                accountDeletionViewModelProvider,
                licencesViewModelProvider,
                licenceViewModelProvider,
            )
        }
        OpenRequestedRoute(navController, routeRequest)
    }
}

/** Opens the system file picker, and the import of what is picked. Outlives a sheet that asks for it. */
@Composable
internal fun rememberImportNavigation(navController: NavHostController) =
    rememberImportPicker { navController.navigate(ImportRoute(it)) { launchSingleTop = true } }

@Composable
internal fun gymPrompts(gyms: GymsViewModel): PlanPrompts {
    val state = gyms.uiState.collectAsStateWithLifecycle()
    val undo by remember { derivedStateOf { state.value.undo } }
    val message by remember { derivedStateOf { state.value.message } }
    return PlanPrompts(
        undo = undo,
        onUndo = gyms::undoDelete,
        onUndoPromptDismiss = gyms::dismissUndo,
        message = message,
        onMessageDismiss = gyms::dismissMessage,
    )
}

@Composable
internal fun exercisePrompts(exercises: ExercisesViewModel): PlanPrompts {
    val state = exercises.uiState.collectAsStateWithLifecycle()
    // Only a changed prompt recomposes the screen, not every change of the list.
    val prompts by remember { derivedStateOf { state.value.prompts } }
    return PlanPrompts(
        undo = prompts.undo,
        onUndo = exercises.callbacks.onUndo,
        onUndoPromptDismiss = exercises.callbacks.onUndoPromptDismiss,
        message = prompts.refused,
        onMessageAction = exercises.callbacks.onArchiveInstead,
        onMessageDismiss = exercises.callbacks.onRefusalDismiss,
    )
}

private fun NavHostController.openPrograms(planTabRequests: PlanTabRequests) {
    planTabRequests.request(PlanTab.PROGRAMS)
    open(TopLevelDestination.Plan, TopLevelDestination.Home)
    // The saved Plan screens may end deeper than its tabs.
    popBackStack<PlanRoute>(inclusive = false)
}

private fun NavGraphBuilder.plan(
    navController: NavHostController,
    exercisesViewModelProvider: @Composable () -> ExercisesViewModel,
    gymsViewModelProvider: @Composable () -> GymsViewModel,
    programsViewModelProvider: @Composable () -> ProgramsViewModel,
    calendarViewModelProvider: @Composable (NavBackStackEntry) -> CalendarViewModel,
    sessionPreviewViewModelProvider: @Composable (NavBackStackEntry) -> SessionPreviewViewModel,
    onOpenWorkoutLog: ((WorkoutLogDestination) -> Unit)?,
    planTabRequests: PlanTabRequests,
    managementDestinations: NavGraphBuilder.() -> Unit,
) {
    navigation<PlanGraph>(startDestination = PlanRoute) {
        planHomeRoute(
            navController,
            exercisesViewModelProvider,
            gymsViewModelProvider,
            programsViewModelProvider,
            calendarViewModelProvider,
            onOpenWorkoutLog,
            planTabRequests,
        )
        sessionPreviewRoute(navController, sessionPreviewViewModelProvider)
        managementDestinations()
    }
}

private fun NavGraphBuilder.profile(
    navController: NavHostController,
    profileViewModelProvider: @Composable () -> ProfileViewModel,
    settingsViewModelProvider: @Composable () -> SettingsViewModel,
    accountDeletionViewModelProvider: @Composable () -> AccountDeletionViewModel,
    licencesViewModelProvider: @Composable () -> LicencesViewModel,
    licenceViewModelProvider: @Composable (String) -> LicenceViewModel,
) {
    navigation<ProfileGraph>(startDestination = ProfileRoute) {
        composable<ProfileRoute> {
            val importFile = rememberImportNavigation(navController)
            ProfileScreenRoute(
                onImportFile = importFile,
                viewModel = profileViewModelProvider(),
                onOpenSettings = { navController.navigate(SettingsRoute) { launchSingleTop = true } },
                onDeleteAccount = { navController.navigate(AccountDeletionRoute) { launchSingleTop = true } },
            )
        }
        composable<AccountDeletionRoute> {
            AccountDeletionScreenRoute(
                viewModel = accountDeletionViewModelProvider(),
                // By route, so that leaving twice never leaves Profile too.
                onNavigateUp = { navController.popBackStack(AccountDeletionRoute, inclusive = true) },
            )
        }
        composable<SettingsRoute> {
            SettingsScreenRoute(
                viewModel = settingsViewModelProvider(),
                onNavigateUp = { navController.popBackStack() },
                onOpenLicences = { navController.navigate(LicencesRoute) { launchSingleTop = true } },
            )
        }
        licences(navController, licencesViewModelProvider, licenceViewModelProvider)
    }
}

private fun NavGraphBuilder.licences(
    navController: NavHostController,
    listViewModelProvider: @Composable () -> LicencesViewModel,
    licenceViewModelProvider: @Composable (String) -> LicenceViewModel,
) {
    composable<LicencesRoute> {
        LicencesScreenRoute(
            viewModel = listViewModelProvider(),
            onNavigateUp = { navController.popBackStack() },
            onOpenLicence = { navController.navigate(LicenceRoute(it)) { launchSingleTop = true } },
        )
    }
    composable<LicenceRoute> { entry ->
        LicenceScreenRoute(
            viewModel = licenceViewModelProvider(entry.toRoute<LicenceRoute>().identifier),
            onNavigateUp = { navController.popBackStack() },
        )
    }
}

@Composable
private fun syncBadges(needsAttention: Boolean): Map<TopLevelDestination, String> =
    if (needsAttention) {
        mapOf(TopLevelDestination.Profile to stringResource(R.string.profile_sync_attention))
    } else {
        emptyMap()
    }

/** A screen without the navigation around it. */
private val NavDestination.isFocused: Boolean
    get() = hasRoute<WorkoutRoute>() || hasRoute<LogDetailRoute>() || hasRoute<WorkoutSummaryRoute>()

internal fun NavDestination.topLevelDestination(): TopLevelDestination? =
    TopLevelDestination.entries.firstOrNull { destination ->
        hierarchy.any { it.hasRoute(destination.graph::class) }
    }

private fun NavHostController.open(
    destination: TopLevelDestination,
    selected: TopLevelDestination?,
) {
    when (destination) {
        selected -> {
            popBackStack(destination.root, inclusive = false)
        }

        // Home is the base of the stack, not the graph's start, which is the import when another app opened the file.
        // It is popped to, as restoring it would bring back what was saved when popping to it.
        TopLevelDestination.Home -> {
            popBackStack<HomeRoute>(inclusive = false, saveState = true)
        }

        else -> {
            navigate(destination.graph) {
                popUpTo<HomeRoute> { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }
}

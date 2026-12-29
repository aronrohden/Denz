package dk.rohden.denz.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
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
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.navigation
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import dk.rohden.denz.R
import dk.rohden.denz.account.ui.AccountDeletionViewModel
import dk.rohden.denz.calendar.ui.CalendarRoute
import dk.rohden.denz.calendar.ui.CalendarViewModel
import dk.rohden.denz.data.schedule.WorkoutLogDestination
import dk.rohden.denz.designsystem.theme.DenzMotion
import dk.rohden.denz.exercises.ui.EquipmentEditorViewModel
import dk.rohden.denz.exercises.ui.EquipmentListViewModel
import dk.rohden.denz.exercises.ui.ExerciseEditorViewModel
import dk.rohden.denz.exercises.ui.ExercisePickerViewModel
import dk.rohden.denz.exercises.ui.ExercisesRoute
import dk.rohden.denz.exercises.ui.ExercisesViewModel
import dk.rohden.denz.exercises.ui.MuscleGroupEditorViewModel
import dk.rohden.denz.exercises.ui.MuscleGroupsViewModel
import dk.rohden.denz.exercises.ui.VariationEditorViewModel
import dk.rohden.denz.exercises.ui.VariationsViewModel
import dk.rohden.denz.gyms.ui.GymEditorViewModel
import dk.rohden.denz.gyms.ui.GymsRoute
import dk.rohden.denz.gyms.ui.GymsViewModel
import dk.rohden.denz.home.ui.HomeViewModel
import dk.rohden.denz.plan.ui.PlanPrompts
import dk.rohden.denz.plan.ui.PlanScreen
import dk.rohden.denz.portable.ui.ImportRequest
import dk.rohden.denz.portable.ui.ImportViewModel
import dk.rohden.denz.portable.ui.rememberImportPicker
import dk.rohden.denz.portable.ui.rememberShareSheet
import dk.rohden.denz.profile.ui.ProfileViewModel
import dk.rohden.denz.programs.ui.ProgramEditorViewModel
import dk.rohden.denz.programs.ui.ProgramsRoute
import dk.rohden.denz.programs.ui.ProgramsViewModel
import dk.rohden.denz.settings.ui.LicenceViewModel
import dk.rohden.denz.settings.ui.LicencesViewModel
import dk.rohden.denz.settings.ui.SettingsViewModel
import dk.rohden.denz.account.ui.AccountDeletionRoute as AccountDeletionScreenRoute
import dk.rohden.denz.home.ui.HomeRoute as HomeScreenRoute
import dk.rohden.denz.profile.ui.ProfileRoute as ProfileScreenRoute
import dk.rohden.denz.settings.ui.LicenceRoute as LicenceScreenRoute
import dk.rohden.denz.settings.ui.LicencesRoute as LicencesScreenRoute
import dk.rohden.denz.settings.ui.SettingsRoute as SettingsScreenRoute

@Composable
fun DenzApp(
    navController: NavHostController = rememberNavController(),
    syncNeedsAttention: Boolean = false,
    homeViewModelProvider: @Composable () -> HomeViewModel = { hiltViewModel() },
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
    onOpenWorkoutLog: ((WorkoutLogDestination) -> Unit)? = null,
    exercisePickerViewModelProvider: @Composable () -> ExercisePickerViewModel = { hiltViewModel() },
    importRequest: ImportRequest? = null,
) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val selected = backStackEntry?.destination?.topLevelDestination()
    val showsImport = backStackEntry?.destination?.hasRoute<ImportRoute>() ?: (importRequest != null)
    DenzNavigationScaffold(
        selected = selected,
        onSelect = { navController.open(it, selected) },
        badges = syncBadges(syncNeedsAttention),
        showsNavigation = !showsImport,
    ) {
        NavHost(
            navController = navController,
            // A screen opened for another app's file holds only its import.
            startDestination = importRequest?.let { ImportRoute(it.source) } ?: HomeGraph,
            enterTransition = { if (switchesTopLevel()) DenzMotion.TopLevelEnter else DenzMotion.ForwardEnter },
            exitTransition = { if (switchesTopLevel()) DenzMotion.TopLevelExit else DenzMotion.ForwardExit },
            popEnterTransition = { if (switchesTopLevel()) DenzMotion.TopLevelEnter else DenzMotion.BackEnter },
            popExitTransition = { if (switchesTopLevel()) DenzMotion.TopLevelExit else DenzMotion.BackExit },
            predictivePopEnterTransition = { DenzMotion.PredictiveBackEnter },
            predictivePopExitTransition = { DenzMotion.PredictiveBackExit },
        ) {
            navigation<HomeGraph>(startDestination = HomeRoute) {
                composable<HomeRoute> { HomeScreenRoute(viewModel = homeViewModelProvider()) }
            }
            plan(
                navController,
                exercisesViewModelProvider,
                gymsViewModelProvider,
                programsViewModelProvider,
                calendarViewModelProvider,
                onOpenWorkoutLog,
            ) {
                programEditorDestination(navController, programEditorViewModelProvider, exercisePickerViewModelProvider)
                exerciseEditorDestination(navController, exerciseEditorViewModelProvider)
                muscleGroupEditorDestination(
                    navController,
                    muscleGroupsViewModelProvider,
                    muscleGroupEditorViewModelProvider,
                )
                equipmentDestinations(navController, equipmentListViewModelProvider, equipmentEditorViewModelProvider)
                variationDestinations(navController, variationsViewModelProvider, variationEditorViewModelProvider)
                gymEditorDestination(navController, gymEditorViewModelProvider)
            }
            importDestination(navController, importViewModelProvider)
            profile(
                navController,
                profileViewModelProvider,
                settingsViewModelProvider,
                accountDeletionViewModelProvider,
                licencesViewModelProvider,
                licenceViewModelProvider,
            )
        }
    }
}

/** Opens the system file picker, and the import of what is picked. Outlives a sheet that asks for it. */
@Composable
private fun rememberImportNavigation(navController: NavHostController) =
    rememberImportPicker { navController.navigate(ImportRoute(it)) { launchSingleTop = true } }

@Composable
private fun gymPrompts(gyms: GymsViewModel): PlanPrompts {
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
private fun exercisePrompts(exercises: ExercisesViewModel): PlanPrompts {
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

private fun NavGraphBuilder.plan(
    navController: NavHostController,
    exercisesViewModelProvider: @Composable () -> ExercisesViewModel,
    gymsViewModelProvider: @Composable () -> GymsViewModel,
    programsViewModelProvider: @Composable () -> ProgramsViewModel,
    calendarViewModelProvider: @Composable (NavBackStackEntry) -> CalendarViewModel,
    onOpenWorkoutLog: ((WorkoutLogDestination) -> Unit)?,
    managementDestinations: NavGraphBuilder.() -> Unit,
) {
    navigation<PlanGraph>(startDestination = PlanRoute) {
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

private fun NavDestination.topLevelDestination(): TopLevelDestination? =
    TopLevelDestination.entries.firstOrNull { destination ->
        hierarchy.any { it.hasRoute(destination.graph::class) }
    }

private fun AnimatedContentTransitionScope<NavBackStackEntry>.switchesTopLevel(): Boolean =
    initialState.destination.topLevelDestination() != targetState.destination.topLevelDestination()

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

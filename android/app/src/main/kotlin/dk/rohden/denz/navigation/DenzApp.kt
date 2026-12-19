package dk.rohden.denz.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.navigation
import androidx.navigation.compose.rememberNavController
import dk.rohden.denz.designsystem.theme.DenzMotion
import dk.rohden.denz.home.ui.HomeViewModel
import dk.rohden.denz.plan.ui.PlanScreen
import dk.rohden.denz.profile.ui.ProfileScreen
import dk.rohden.denz.settings.ui.SettingsViewModel
import androidx.lifecycle.viewmodel.compose.viewModel as defaultViewModel
import dk.rohden.denz.home.ui.HomeRoute as HomeScreenRoute
import dk.rohden.denz.settings.ui.SettingsRoute as SettingsScreenRoute

@Composable
fun DenzApp(
    navController: NavHostController = rememberNavController(),
    homeViewModelProvider: @Composable () -> HomeViewModel = { defaultViewModel() },
    settingsViewModelProvider: @Composable () -> SettingsViewModel = { hiltViewModel() },
) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val selected = backStackEntry?.destination?.topLevelDestination()
    DenzNavigationScaffold(selected = selected, onSelect = { navController.open(it, selected) }) {
        NavHost(
            navController = navController,
            startDestination = HomeGraph,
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
            navigation<PlanGraph>(startDestination = PlanRoute) {
                composable<PlanRoute> { PlanScreen() }
            }
            navigation<ProfileGraph>(startDestination = ProfileRoute) {
                composable<ProfileRoute> {
                    ProfileScreen(onOpenSettings = {
                        navController.navigate(SettingsRoute) {
                            launchSingleTop =
                                true
                        }
                    })
                }
                composable<SettingsRoute> {
                    SettingsScreenRoute(
                        viewModel = settingsViewModelProvider(),
                        onNavigateUp = { navController.popBackStack() },
                    )
                }
            }
        }
    }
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
    if (destination == selected) {
        popBackStack(destination.root, inclusive = false)
    } else {
        navigate(destination.graph) {
            popUpTo(graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
}

package dk.rohden.denz.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.runtime.Composable
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import dk.rohden.denz.designsystem.theme.DenzMotion

/** The screens of the app with the motion between them. */
@Composable
internal fun DenzNavHost(
    navController: NavHostController,
    startDestination: Any,
    builder: NavGraphBuilder.() -> Unit,
) {
    NavHost(
        navController = navController,
        startDestination = startDestination,
        enterTransition = { if (switchesTopLevel()) DenzMotion.TopLevelEnter else DenzMotion.ForwardEnter },
        exitTransition = { if (switchesTopLevel()) DenzMotion.TopLevelExit else DenzMotion.ForwardExit },
        popEnterTransition = { if (switchesTopLevel()) DenzMotion.TopLevelEnter else DenzMotion.BackEnter },
        popExitTransition = { if (switchesTopLevel()) DenzMotion.TopLevelExit else DenzMotion.BackExit },
        predictivePopEnterTransition = { DenzMotion.PredictiveBackEnter },
        predictivePopExitTransition = { DenzMotion.PredictiveBackExit },
        builder = builder,
    )
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.switchesTopLevel(): Boolean =
    initialState.destination.topLevelDestination() != targetState.destination.topLevelDestination()

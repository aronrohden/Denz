package dk.rohden.denz.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavBackStackEntry
import dk.rohden.denz.home.ui.HomeViewModel
import dk.rohden.denz.progress.ui.ProgressViewModel
import dk.rohden.denz.progress.ui.TrendViewModel

/** What provides the view models of Home's two views and the trends they open. */
internal class HomeProviders(
    val current: @Composable () -> HomeViewModel,
    val progress: @Composable () -> ProgressViewModel,
    val trend: @Composable (NavBackStackEntry) -> TrendViewModel,
)

// A function, as the Compose rules take a constructor call for a composable that view models are forwarded to.
internal fun homeProviders(
    current: @Composable () -> HomeViewModel,
    progress: @Composable () -> ProgressViewModel,
    trend: @Composable (NavBackStackEntry) -> TrendViewModel,
) = HomeProviders(current, progress, trend)

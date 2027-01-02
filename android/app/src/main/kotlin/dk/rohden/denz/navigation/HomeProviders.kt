package dk.rohden.denz.navigation

import androidx.compose.runtime.Composable
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavBackStackEntry
import dk.rohden.denz.domain.records.RecordKey
import dk.rohden.denz.home.ui.HomeViewModel
import dk.rohden.denz.progress.ui.AllExercisesViewModel
import dk.rohden.denz.progress.ui.ProgressViewModel
import dk.rohden.denz.progress.ui.TrendViewModel

/** What provides the view models of the trend screens. */
class TrendViewModelProviders(
    val trend: @Composable (NavBackStackEntry) -> TrendViewModel = { hiltViewModel(it) },
    val allExercises: @Composable (NavBackStackEntry) -> AllExercisesViewModel = { hiltViewModel(it) },
    /** The trend picked in All exercises, which stays on that screen. */
    val selected: @Composable (NavBackStackEntry, RecordKey) -> TrendViewModel = { entry, key ->
        hiltViewModel(entry.forTrend(key), key = "trend/$key")
    },
)

/** What provides the view models of Home's two views and the trends they open. */
internal class HomeProviders(
    val current: @Composable () -> HomeViewModel,
    val progress: @Composable () -> ProgressViewModel,
    val trends: TrendViewModelProviders,
)

// A function, as the Compose rules take a constructor call for a composable that view models are forwarded to.
internal fun homeProviders(
    current: @Composable () -> HomeViewModel,
    progress: @Composable () -> ProgressViewModel,
    trends: TrendViewModelProviders,
) = HomeProviders(current, progress, trends)

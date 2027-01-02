package dk.rohden.denz.testing

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.home.ui.HomeRoute
import dk.rohden.denz.home.ui.HomeViewModel

/** Home's route with the regional settings that the app provides, for tests that open no other screen. */
@Composable
internal fun TestHomeRoute(
    viewModel: HomeViewModel,
    onOpenWorkout: (String) -> Unit = {},
    onOpenLog: (String) -> Unit = {},
    onOpenPreview: (OccurrenceKey) -> Unit = {},
    onGoToPrograms: () -> Unit = {},
    onOpenMuscleGroup: (String) -> Unit = {},
) = ProvideRegionalSettings {
    HomeRoute(
        viewModel,
        onOpenWorkout,
        onOpenLog,
        onOpenPreview,
        onGoToPrograms,
        onOpenMuscleGroup,
        progressContent = { Text(PROGRESS_STAND_IN) },
    )
}

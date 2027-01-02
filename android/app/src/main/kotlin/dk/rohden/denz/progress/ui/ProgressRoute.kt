package dk.rohden.denz.progress.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.designsystem.LocalRegionalSettings

@Composable
fun ProgressRoute(
    viewModel: ProgressViewModel,
    contentPadding: PaddingValues,
    onOpenMuscleGroup: (String) -> Unit,
    onOpenTrend: (ProgressLink) -> Unit,
    onOpenAllExercises: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val firstDayOfWeek = LocalRegionalSettings.current.firstDayOfWeek
    LaunchedEffect(viewModel, firstDayOfWeek) { viewModel.useFirstDayOfWeek(firstDayOfWeek) }
    ProgressView(uiState, contentPadding, onOpenMuscleGroup, modifier, onOpenTrend, onOpenAllExercises)
}

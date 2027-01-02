package dk.rohden.denz.progress.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.domain.progress.ProgressLink

@Composable
fun ProgressRoute(
    viewModel: ProgressViewModel,
    contentPadding: PaddingValues,
    onOpenMuscleGroup: (String) -> Unit,
    onOpenLink: (ProgressLink) -> Unit,
    onOpenAllExercises: () -> Unit,
    modifier: Modifier = Modifier,
    slots: ProgressSlots = ProgressSlots(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val firstDayOfWeek = LocalRegionalSettings.current.firstDayOfWeek
    // Before the week starts being read, so that no section is shown ahead of a slot above it.
    LaunchedEffect(viewModel, slots) { viewModel.useSlots(slots) }
    LaunchedEffect(viewModel, firstDayOfWeek) { viewModel.useFirstDayOfWeek(firstDayOfWeek) }
    ProgressView(
        uiState,
        contentPadding,
        onOpenMuscleGroup,
        modifier,
        onOpenLink,
        onOpenAllExercises,
        slots,
        viewModel::dismissMilestone,
    )
}

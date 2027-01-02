package dk.rohden.denz.progress.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.domain.progress.TrendMetric
import dk.rohden.denz.domain.progress.TrendRange

@Composable
fun TrendRoute(
    viewModel: TrendViewModel,
    onNavigateUp: () -> Unit,
    onOpenLog: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    TrendDetailScreen(state, onNavigateUp, viewModel::selectMetric, viewModel::selectRange, onOpenLog, modifier)
}

@Composable
internal fun TrendDetailScreen(
    state: TrendUiState,
    onNavigateUp: () -> Unit,
    onSelectMetric: (TrendMetric) -> Unit,
    onSelectRange: (TrendRange) -> Unit,
    onOpenLog: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = state.name ?: if (state.loaded) stringResource(R.string.progress_unknown_exercise) else ""
    DenzScaffold(
        title = title,
        modifier = modifier,
        navigationIcon = { NavigateUp(onNavigateUp) },
    ) { padding ->
        TrendDetailPane(state, onSelectMetric, onSelectRange, onOpenLog, padding)
    }
}

@Composable
internal fun NavigateUp(onNavigateUp: () -> Unit) {
    DenzIconButton(
        icon = DenzIcons.NavigateUp.drawable,
        label = stringResource(R.string.action_navigate_up),
        onClick = onNavigateUp,
    )
}

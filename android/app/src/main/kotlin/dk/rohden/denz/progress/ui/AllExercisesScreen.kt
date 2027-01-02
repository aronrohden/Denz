package dk.rohden.denz.progress.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzScaffold

/** Every exercise with a history. */
@Composable
fun AllExercisesScreen(
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    DenzScaffold(
        title = stringResource(R.string.progress_all_exercises),
        modifier = modifier,
        navigationIcon = { NavigateUp(onNavigateUp) },
    ) {}
}

package dk.rohden.denz.settings.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.ShowBarsAtContentTop
import dk.rohden.denz.designsystem.cappedContentWidth

@Composable
fun LicenceRoute(
    viewModel: LicenceViewModel,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LicenceScreen(uiState = uiState, onNavigateUp = onNavigateUp, modifier = modifier)
}

@Composable
fun LicenceScreen(
    uiState: LicenceUiState,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    DenzScaffold(
        title = uiState.componentName,
        modifier = modifier,
        navigationIcon = {
            DenzIconButton(
                icon = DenzIcons.NavigateUp.drawable,
                label = stringResource(R.string.action_navigate_up),
                onClick = onNavigateUp,
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            val listState = rememberLazyListState()
            ShowBarsAtContentTop(listState)
            LazyColumn(
                modifier = Modifier.cappedContentWidth().align(Alignment.TopCenter).testTag(LICENCE_CONTENT_TAG),
                state = listState,
                contentPadding = padding,
            ) {
                items(uiState.paragraphs) { paragraph ->
                    Text(
                        text = paragraph,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

const val LICENCE_CONTENT_TAG = "licence_content"

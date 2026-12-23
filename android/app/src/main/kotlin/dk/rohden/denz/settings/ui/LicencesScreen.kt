package dk.rohden.denz.settings.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.ShowBarsAtContentTop
import dk.rohden.denz.designsystem.cappedContentWidth
import dk.rohden.denz.settings.data.Licence

@Composable
fun LicencesRoute(
    viewModel: LicencesViewModel,
    onNavigateUp: () -> Unit,
    onOpenLicence: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LicencesScreen(uiState = uiState, onNavigateUp = onNavigateUp, onOpenLicence = onOpenLicence, modifier = modifier)
}

@Composable
fun LicencesScreen(
    uiState: LicencesUiState,
    onNavigateUp: () -> Unit,
    onOpenLicence: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    DenzScaffold(
        title = stringResource(R.string.licences_title),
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
                modifier = Modifier.cappedContentWidth().align(Alignment.TopCenter).testTag(LICENCES_CONTENT_TAG),
                state = listState,
                contentPadding = padding,
            ) {
                items(uiState.components, key = { it.identifier }) { component ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button) { onOpenLicence(component.identifier) }
                            .padding(horizontal = 24.dp, vertical = 12.dp),
                    ) {
                        Text(text = component.name, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = stringResource(component.licence.title),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

private val Licence.title: Int
    @StringRes get() =
        when (this) {
            Licence.APACHE_2_0 -> R.string.licence_apache_2_0
            Licence.OFL_1_1_FRAUNCES, Licence.OFL_1_1_INTER -> R.string.licence_ofl_1_1
            Licence.MIT_MICROSOFT, Licence.MIT_SLF4J -> R.string.licence_mit
            Licence.ANDROID_SDK -> R.string.licence_android_sdk
        }

const val LICENCES_CONTENT_TAG = "licences_content"

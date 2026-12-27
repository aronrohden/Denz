package dk.rohden.denz.gyms.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.FitnessMeaning
import dk.rohden.denz.designsystem.PillDetail
import dk.rohden.denz.designsystem.ShowBarsAtContentTop
import dk.rohden.denz.designsystem.StatusPill
import dk.rohden.denz.designsystem.cappedContentWidth

const val GYMS_LIST_TAG = "gyms_list"

@Composable
fun GymsRoute(
    viewModel: GymsViewModel,
    contentPadding: PaddingValues,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    GymsTab(uiState, contentPadding, onOpen, modifier)
}

/** The user's gyms. */
@Composable
fun GymsTab(
    uiState: GymsUiState,
    contentPadding: PaddingValues,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        // Neither is composed before the gyms are there, so that a restored scroll position is not lost.
        if (!uiState.loaded) return@Column
        if (uiState.rows.isEmpty()) {
            NoGyms(contentPadding, Modifier.weight(1f).cappedContentWidth())
        } else {
            GymList(uiState.rows, contentPadding, onOpen, Modifier.weight(1f).cappedContentWidth())
        }
    }
}

@Composable
private fun NoGyms(
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    Text(
        text = stringResource(R.string.gym_none),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.Center,
        modifier = modifier.verticalScroll(rememberScrollState()).padding(contentPadding).padding(24.dp),
    )
}

@Composable
private fun GymList(
    rows: List<GymRow>,
    contentPadding: PaddingValues,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state = rememberLazyListState()
    ShowBarsAtContentTop(state)
    LazyColumn(modifier = modifier.testTag(GYMS_LIST_TAG), state = state, contentPadding = contentPadding) {
        items(rows, key = GymRow::id, contentType = { "gym" }) { row ->
            GymListRow(row, onClick = { onOpen(row.id) })
        }
    }
}

@Composable
private fun GymListRow(
    row: GymRow,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(
            horizontal = 24.dp,
            vertical = 12.dp,
        ),
    ) {
        Text(
            text = row.name,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (row.isDefault) DefaultPill()
        Text(
            text =
                row.equipmentTypes?.let { pluralStringResource(R.plurals.gym_equipment_types, it, it) }
                    ?: stringResource(R.string.gym_everything_available),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DefaultPill() {
    val name = stringResource(R.string.gym_default)
    StatusPill(
        meaning = FitnessMeaning.ProgressOnTrack,
        icon = DenzIcons.DefaultGym,
        name = name,
        detail = PillDetail(name, stringResource(R.string.gym_default_reason)),
        text = name,
    )
}

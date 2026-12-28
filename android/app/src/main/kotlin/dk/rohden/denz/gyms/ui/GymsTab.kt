package dk.rohden.denz.gyms.ui

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.FitnessMeaning
import dk.rohden.denz.designsystem.HandOverSharedFile
import dk.rohden.denz.designsystem.KeepListItem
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
    onShare: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    HandOverSharedFile(uiState.sharedFile, onShare, viewModel::onShared)
    GymsTab(uiState, contentPadding, onOpen, modifier, viewModel::setDefault, viewModel::delete, viewModel::export)
}

/** The user's gyms. */
@Composable
fun GymsTab(
    uiState: GymsUiState,
    contentPadding: PaddingValues,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
    onSetDefault: (String) -> Unit = {},
    onDelete: (String) -> Unit = {},
    onExport: (String) -> Unit = {},
) {
    Column(modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        // Neither is composed before the gyms are there, so that a restored scroll position is not lost.
        if (!uiState.loaded) return@Column
        if (uiState.rows.isEmpty()) {
            NoGyms(contentPadding, Modifier.weight(1f).cappedContentWidth())
        } else {
            GymList(
                rows = uiState.rows,
                contentPadding = contentPadding,
                onOpen = onOpen,
                onSetDefault = onSetDefault,
                onDelete = onDelete,
                onExport = onExport,
                modifier = Modifier.weight(1f).cappedContentWidth(),
            )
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
    onSetDefault: (String) -> Unit,
    onDelete: (String) -> Unit,
    onExport: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state = rememberLazyListState()
    ShowBarsAtContentTop(state)
    LazyColumn(modifier = modifier.testTag(GYMS_LIST_TAG), state = state, contentPadding = contentPadding) {
        items(rows, key = GymRow::id, contentType = { "gym" }) { row ->
            GymListRow(
                row = row,
                onClick = { onOpen(row.id) },
                onSetDefault = { onSetDefault(row.id) },
                onDelete = { onDelete(row.id) },
                onExport = { onExport(row.id) },
            )
        }
    }
}

@Composable
private fun GymListRow(
    row: GymRow,
    onClick: () -> Unit,
    onSetDefault: () -> Unit,
    onDelete: () -> Unit,
    onExport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val actionsLabel = stringResource(R.string.item_actions, row.name)
    Row(modifier.fillMaxWidth().padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(
            Modifier
                .weight(1f)
                .combinedClickable(
                    role = Role.Button,
                    onLongClickLabel = actionsLabel,
                    onLongClick = { menuOpen = true },
                    onClick = onClick,
                ).padding(start = 24.dp, top = 12.dp, bottom = 12.dp),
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
        Box {
            DenzIconButton(
                icon = DenzIcons.MoreOptions.drawable,
                label = actionsLabel,
                onClick = { menuOpen = true },
            )
            GymActionsMenu(
                expanded = menuOpen,
                isDefault = row.isDefault,
                onDismiss = { menuOpen = false },
                onSetDefault = onSetDefault,
                onDelete = onDelete,
                onExport = onExport,
            )
        }
    }
}

/** The default gym cannot be deleted, and its menu says how to make that possible. */
@Composable
private fun GymActionsMenu(
    expanded: Boolean,
    isDefault: Boolean,
    onDismiss: () -> Unit,
    onSetDefault: () -> Unit,
    onDelete: () -> Unit,
    onExport: () -> Unit,
) {
    if (expanded) KeepListItem()
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        @Composable
        fun item(
            label: Int,
            onClick: () -> Unit,
        ) = DropdownMenuItem(
            text = { Text(stringResource(label)) },
            onClick = {
                onDismiss()
                onClick()
            },
        )
        if (isDefault) {
            item(R.string.gym_export, onExport)
            DropdownMenuItem(
                text = { Text(stringResource(R.string.gym_delete_unavailable)) },
                onClick = {},
                modifier = Modifier.widthIn(max = 280.dp),
                enabled = false,
                colors = MenuDefaults.itemColors(disabledTextColor = MaterialTheme.colorScheme.onSurfaceVariant),
            )
        } else {
            item(R.string.gym_set_default, onSetDefault)
            item(R.string.gym_export, onExport)
            item(R.string.action_delete, onDelete)
        }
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

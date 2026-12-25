package dk.rohden.denz.account.ui

import androidx.activity.compose.LocalActivity
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.account.data.LocalDataChoice
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.PinnedActionBar
import dk.rohden.denz.designsystem.ShowBarsAtContentTop
import dk.rohden.denz.designsystem.cappedContentWidth

@Composable
fun AccountDeletionRoute(
    viewModel: AccountDeletionViewModel,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    val leave by rememberUpdatedState(onNavigateUp)
    LaunchedEffect(uiState.done) { if (uiState.done) leave() }
    AccountDeletionScreen(
        uiState = uiState,
        onNavigateUp = onNavigateUp,
        onChoose = viewModel::choose,
        onAcknowledge = viewModel::acknowledge,
        onDelete = { activity?.let(viewModel::delete) },
        onMessageDismiss = viewModel::messageHandled,
        modifier = modifier,
    )
}

@Composable
fun AccountDeletionScreen(
    uiState: AccountDeletionUiState,
    onNavigateUp: () -> Unit,
    onChoose: (LocalDataChoice) -> Unit,
    onAcknowledge: (Boolean) -> Unit,
    onDelete: () -> Unit,
    onMessageDismiss: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    DenzScaffold(
        title = stringResource(R.string.account_delete),
        modifier = modifier,
        navigationIcon = {
            DenzIconButton(
                icon = DenzIcons.NavigateUp.drawable,
                label = stringResource(R.string.action_navigate_up),
                onClick = onNavigateUp,
            )
        },
        pinnedActions = { DeleteAction(enabled = uiState.canDelete, onClick = onDelete) },
        messagePrompt = uiState.message,
        onMessageDismiss = onMessageDismiss,
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            val listState = rememberLazyListState()
            ShowBarsAtContentTop(listState)
            LazyColumn(
                modifier =
                    Modifier
                        .cappedContentWidth()
                        .align(Alignment.TopCenter)
                        .testTag(ACCOUNT_DELETION_CONTENT_TAG),
                state = listState,
                contentPadding = padding,
            ) {
                item { Consequences(uiState.email) }
                item { LocalDataChoices(uiState.choice, onChoose) }
                item { Acknowledgement(uiState.acknowledged, onAcknowledge) }
            }
        }
    }
}

@Composable
private fun DeleteAction(
    enabled: Boolean,
    onClick: () -> Unit,
) {
    // The title reads "Delete account" too, so the button says more to a screen reader.
    val description = stringResource(R.string.account_delete_confirm_description)
    PinnedActionBar {
        Button(
            onClick = onClick,
            modifier = Modifier.semantics { contentDescription = description },
            enabled = enabled,
            colors =
                ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
        ) { Text(stringResource(R.string.account_delete)) }
    }
}

@Composable
private fun Consequences(email: String?) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)) {
        Icon(
            painter = painterResource(DenzIcons.Warning.drawable),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(bottom = 16.dp).size(48.dp).align(Alignment.CenterHorizontally),
        )
        Text(
            text = stringResource(R.string.account_deletion_consequences),
            style = MaterialTheme.typography.bodyLarge,
        )
        if (email != null) {
            Text(
                text = stringResource(R.string.account_deletion_email, email),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 16.dp),
            )
        }
    }
}

@Composable
private fun LocalDataChoices(
    selected: LocalDataChoice,
    onChoose: (LocalDataChoice) -> Unit,
) {
    Column(Modifier.selectableGroup()) {
        ChoiceRow(
            label = R.string.account_keep_data,
            selected = selected == LocalDataChoice.Keep,
            onSelect = { onChoose(LocalDataChoice.Keep) },
        ) {
            Text(
                text = stringResource(R.string.account_deletion_keep_text),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        ChoiceRow(
            label = R.string.account_remove_data,
            selected = selected == LocalDataChoice.Remove,
            onSelect = { onChoose(LocalDataChoice.Remove) },
        ) {
            if (selected == LocalDataChoice.Remove) {
                Text(
                    text = stringResource(R.string.account_deletion_remove_warning),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun ChoiceRow(
    @StringRes label: Int,
    selected: Boolean,
    onSelect: () -> Unit,
    supporting: @Composable () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
                .heightIn(min = 48.dp)
                .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
            supporting()
        }
    }
}

@Composable
private fun Acknowledgement(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheckedChange)
                .heightIn(min = 48.dp)
                .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Text(
            text = stringResource(R.string.account_deletion_acknowledgement),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f).padding(start = 16.dp),
        )
    }
}

const val ACCOUNT_DELETION_CONTENT_TAG = "account_deletion_content"

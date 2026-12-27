package dk.rohden.denz.profile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.auth.ui.AccountActions
import dk.rohden.denz.auth.ui.AccountPrompt
import dk.rohden.denz.auth.ui.AccountSection
import dk.rohden.denz.auth.ui.SignOutDialog
import dk.rohden.denz.auth.ui.toPrompt
import dk.rohden.denz.data.user.DisplayNameResult
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.NameEditorSheet
import dk.rohden.denz.designsystem.ShowBarsAtContentTop
import dk.rohden.denz.designsystem.TopBarAction
import dk.rohden.denz.designsystem.cappedContentWidth
import dk.rohden.denz.sync.data.SyncStatus
import dk.rohden.denz.sync.ui.SyncStatusLine

@Composable
fun ProfileScreen(
    uiState: ProfileUiState,
    onNameChange: (String) -> DisplayNameResult,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    accountActions: AccountActions = AccountActions(),
    syncStatus: SyncStatus = SyncStatus.Hidden,
    onSyncRetry: () -> Unit = {},
    onImportFile: () -> Unit = {},
) {
    var editingName by rememberSaveable { mutableStateOf(false) }
    DenzScaffold(
        title = stringResource(R.string.profile_title),
        modifier = modifier,
        actions =
            listOf(
                TopBarAction(
                    icon = DenzIcons.Settings,
                    label = stringResource(R.string.action_settings),
                    onClick = onOpenSettings,
                ),
            ),
        messagePrompt = uiState.message?.toPrompt(),
        onMessageAction = { id ->
            accountActions.messageHandled(id)
            accountActions.retry()
        },
        onMessageDismiss = accountActions.messageHandled,
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            val listState = rememberLazyListState()
            ShowBarsAtContentTop(listState)
            LazyColumn(
                modifier =
                    Modifier
                        .cappedContentWidth()
                        .align(Alignment.TopCenter)
                        .testTag(PROFILE_CONTENT_TAG),
                state = listState,
                contentPadding = padding,
            ) {
                item {
                    ProfileHeader(uiState, onEdit = { editingName = true }) {
                        SyncStatusLine(syncStatus, onSignInAgain = accountActions.signIn, onTryAgain = onSyncRetry)
                    }
                }
                item { SectionTitle(stringResource(R.string.profile_account_sync_title)) }
                item { AccountSection(uiState.account, accountActions) }
                item { SectionTitle(stringResource(R.string.profile_data_title)) }
                item { ImportFileRow(onImportFile) }
                item { DataPlaceholder() }
            }
        }
        AccountPrompt(uiState.account, accountActions)
        SignOutDialog(uiState.signOut, accountActions)
        if (editingName && uiState.nameReady) {
            NameEditorSheet(
                title = stringResource(R.string.profile_edit_name),
                initialName = uiState.displayName.orEmpty(),
                onNameChange = onNameChange,
                onDismiss = { editingName = false },
            )
        }
    }
}

@Composable
private fun ProfileHeader(
    uiState: ProfileUiState,
    onEdit: () -> Unit,
    status: @Composable () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag(PROFILE_HEADER_TAG)
                .clickable(
                    onClickLabel = stringResource(R.string.profile_edit_name),
                    role = Role.Button,
                    onClick = onEdit,
                ).heightIn(min = 72.dp)
                .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(uiState.avatarInitial)
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            Text(
                text = uiState.displayName ?: stringResource(R.string.profile_add_name),
                style = MaterialTheme.typography.titleLarge,
                color =
                    if (uiState.displayName == null) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
            )
            status()
        }
        Icon(painter = painterResource(DenzIcons.Edit.drawable), contentDescription = null)
    }
}

@Composable
private fun Avatar(initial: String?) {
    Box(
        modifier =
            Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary)
                .testTag(PROFILE_AVATAR_TAG)
                .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        if (initial != null) {
            Text(
                text = initial,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onPrimary,
            )
        } else {
            Icon(
                painter = painterResource(DenzIcons.Person.drawable),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag(PROFILE_AVATAR_ICON_TAG),
            )
        }
    }
}

@Composable
private fun ImportFileRow(onClick: () -> Unit) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onClick)
                .heightIn(min = 56.dp)
                .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painter = painterResource(DenzIcons.ImportFile.drawable), contentDescription = null)
        Text(
            text = stringResource(R.string.profile_import_file),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(start = 16.dp),
        )
    }
}

@Composable
private fun DataPlaceholder() {
    Text(
        text = stringResource(R.string.profile_data_placeholder),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
    )
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, top = 24.dp, end = 24.dp, bottom = 8.dp)
                .semantics { heading() },
    )
}

const val PROFILE_CONTENT_TAG = "profile_content"
const val PROFILE_HEADER_TAG = "profile_header"
const val PROFILE_AVATAR_TAG = "profile_avatar"
const val PROFILE_AVATAR_ICON_TAG = "profile_avatar_icon"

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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.data.user.DisplayNameResult
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.NameEditorSheet
import dk.rohden.denz.designsystem.ShowBarsAtContentTop
import dk.rohden.denz.designsystem.TopBarAction
import dk.rohden.denz.designsystem.cappedContentWidth

@Composable
fun ProfileScreen(
    uiState: ProfileUiState,
    onNameChange: (String) -> DisplayNameResult,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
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
                item { ProfileHeader(uiState, onEdit = { editingName = true }) }
                item { SectionTitle(stringResource(R.string.profile_account_sync_title)) }
                item { LocalOnlyStatus() }
                item { SignInButton() }
                item { SectionTitle(stringResource(R.string.profile_data_title)) }
                item { DataPlaceholder() }
            }
        }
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
        Text(
            text = uiState.displayName ?: stringResource(R.string.profile_add_name),
            style = MaterialTheme.typography.titleLarge,
            color =
                if (uiState.displayName == null) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
        )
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
private fun LocalOnlyStatus() {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) {}
                .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            painter = painterResource(DenzIcons.LocalOnly.drawable),
            contentDescription = null,
            modifier = Modifier.testTag(PROFILE_LOCAL_ONLY_ICON_TAG),
        )
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            Text(stringResource(R.string.profile_local_only_title), style = MaterialTheme.typography.titleMedium)
            Text(
                text = stringResource(R.string.profile_local_only_text),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SignInButton() {
    val supportingText = stringResource(R.string.profile_sign_in_unavailable)
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)) {
        Button(
            onClick = {},
            enabled = false,
            colors =
                ButtonDefaults.buttonColors(
                    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            modifier = Modifier.semantics { stateDescription = supportingText },
        ) {
            Text(stringResource(R.string.profile_sign_in))
        }
        Text(
            text = supportingText,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp).clearAndSetSemantics { testTag = PROFILE_SIGN_IN_SUPPORTING_TAG },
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
const val PROFILE_LOCAL_ONLY_ICON_TAG = "profile_local_only_icon"
const val PROFILE_SIGN_IN_SUPPORTING_TAG = "profile_sign_in_supporting"

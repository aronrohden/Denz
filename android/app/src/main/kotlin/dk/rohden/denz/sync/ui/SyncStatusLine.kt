package dk.rohden.denz.sync.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DetailPopup
import dk.rohden.denz.sync.data.SyncStatus

/** The sync status as icon and text; an error can be tapped for its reason and fix. Nothing while signed out. */
@Composable
fun SyncStatusLine(
    status: SyncStatus,
    onSignInAgain: () -> Unit,
    onTryAgain: () -> Unit,
    modifier: Modifier = Modifier,
) {
    when (status) {
        SyncStatus.Hidden -> {}

        is SyncStatus.Error -> {
            var detailsShown by rememberSaveable { mutableStateOf(false) }
            DetailPopup(
                detail = syncErrorDetails(status.reason, onSignInAgain, onTryAgain),
                visible = detailsShown,
                onDismiss = { detailsShown = false },
                modifier = modifier,
            ) {
                Line(
                    status,
                    MaterialTheme.colorScheme.error,
                    Modifier
                        .clickable(
                            onClickLabel = stringResource(R.string.sync_error_show_details),
                            role = Role.Button,
                        ) { detailsShown = true }
                        .heightIn(min = 48.dp),
                )
            }
        }

        else -> {
            Line(status, MaterialTheme.colorScheme.onSurfaceVariant, modifier)
        }
    }
}

@Composable
private fun Line(
    status: SyncStatus,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.testTag(SYNC_STATUS_TAG).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(syncIcon(status).drawable),
            contentDescription = null,
            modifier = Modifier.size(18.dp).testTag(syncIconTag(syncIcon(status))),
            tint = color,
        )
        Text(
            text = syncStatusText(status),
            modifier = Modifier.padding(start = 8.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = color,
        )
    }
}

private fun syncIcon(status: SyncStatus): DenzIcons =
    when (status) {
        is SyncStatus.Error -> DenzIcons.SignInAgain
        is SyncStatus.Offline -> DenzIcons.LocalOnly
        is SyncStatus.Synced -> DenzIcons.SignedIn
        is SyncStatus.Syncing, SyncStatus.NotSyncedYet, SyncStatus.Hidden -> DenzIcons.AccountBusy
    }

internal fun syncIconTag(icon: DenzIcons): String = "sync_icon_${icon.name}"

const val SYNC_STATUS_TAG = "sync_status"

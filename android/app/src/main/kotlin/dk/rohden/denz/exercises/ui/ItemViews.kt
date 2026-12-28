package dk.rohden.denz.exercises.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.FitnessMeaning
import dk.rohden.denz.designsystem.KeepListItem
import dk.rohden.denz.designsystem.PillDetail
import dk.rohden.denz.designsystem.StatusPill

/** The button that opens a row's menu. The menu shows once [actions] is known. */
@Composable
internal fun RowActionsMenu(
    name: String,
    actions: RowActions?,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier) {
        DenzIconButton(
            icon = DenzIcons.MoreOptions.drawable,
            label = stringResource(R.string.item_actions, name),
            onClick = onOpen,
        )
        if (actions != null) KeepListItem()
        DropdownMenu(expanded = actions != null, onDismissRequest = onDismiss) {
            if (actions == null) return@DropdownMenu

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
            actions.onShare?.let { item(R.string.action_share, it) }
            if (actions.archived) {
                item(R.string.action_restore, actions.onRestore)
            } else {
                item(R.string.action_archive, actions.onArchive)
            }
            if (actions.canDelete) {
                item(R.string.action_delete, actions.onDelete)
            } else {
                Text(
                    text = stringResource(R.string.item_delete_unavailable),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.widthIn(max = 240.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
    }
}

const val ARCHIVED_ICON_TAG = "archived_icon"

/** An archived item says so with an icon and a word, not only a colour. */
@Composable
internal fun ArchivedMarker() {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(DenzIcons.Archived.drawable),
            contentDescription = null,
            modifier = Modifier.size(18.dp).testTag(ARCHIVED_ICON_TAG),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(R.string.exercise_archived),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** How many exercises use the item; nothing until that is known. */
@Composable
internal fun UsageText(usedBy: Int?) {
    if (usedBy == null) return
    Text(
        text =
            if (usedBy == 0) {
                stringResource(R.string.item_unused)
            } else {
                pluralStringResource(R.plurals.item_used_by, usedBy, usedBy)
            },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** A lock that explains with a tap why the value next to it cannot be changed. */
@Composable
internal fun LockPill(reason: Int) {
    val locked = stringResource(R.string.exercise_locked)
    StatusPill(
        meaning = FitnessMeaning.ProgressOnTrack,
        icon = DenzIcons.Locked,
        name = locked,
        detail = PillDetail(locked, stringResource(reason)),
    )
}

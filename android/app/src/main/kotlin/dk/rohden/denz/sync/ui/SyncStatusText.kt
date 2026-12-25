package dk.rohden.denz.sync.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R
import dk.rohden.denz.sync.data.SyncStatus
import java.time.Duration

/** The text of the status line. Empty while there is no status. */
@Composable
internal fun syncStatusText(status: SyncStatus): String =
    when (status) {
        SyncStatus.Hidden -> {
            ""
        }

        is SyncStatus.Error -> {
            stringResource(R.string.sync_status_error)
        }

        is SyncStatus.Offline -> {
            if (status.waiting > 0 || status.sinceSuccess == null) {
                pluralStringResource(R.plurals.sync_status_offline_waiting, status.waiting, status.waiting)
            } else {
                stringResource(R.string.sync_status_offline_synced, timeAgo(status.sinceSuccess))
            }
        }

        is SyncStatus.Syncing -> {
            pluralStringResource(R.plurals.sync_status_syncing, status.remaining, status.remaining)
        }

        SyncStatus.NotSyncedYet -> {
            stringResource(R.string.sync_status_not_synced)
        }

        is SyncStatus.Synced -> {
            stringResource(R.string.sync_status_synced, timeAgo(status.sinceSuccess))
        }
    }

// A time in the future, as after the clock was set back, counts as just now.
@Composable
private fun timeAgo(since: Duration): String {
    val minutes = since.toMinutes().toInt()
    val hours = since.toHours().toInt()
    val days = since.toDays().toInt()
    return when {
        minutes < 1 -> stringResource(R.string.sync_ago_now)
        hours < 1 -> pluralStringResource(R.plurals.sync_ago_minutes, minutes, minutes)
        days < 1 -> pluralStringResource(R.plurals.sync_ago_hours, hours, hours)
        else -> pluralStringResource(R.plurals.sync_ago_days, days, days)
    }
}

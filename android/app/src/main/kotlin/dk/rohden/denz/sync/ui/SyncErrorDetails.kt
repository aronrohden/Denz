package dk.rohden.denz.sync.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DetailAction
import dk.rohden.denz.designsystem.PillDetail
import dk.rohden.denz.sync.data.SyncError

/** The short reason of a sync error and the one action that fixes it. */
@Composable
internal fun syncErrorDetails(
    error: SyncError,
    onSignInAgain: () -> Unit,
    onTryAgain: () -> Unit,
): PillDetail {
    val tryAgain = DetailAction(stringResource(R.string.account_try_again), onTryAgain)
    val (reason, action) =
        when (error) {
            SyncError.SessionEnded -> {
                stringResource(R.string.sync_error_session_ended) to
                    DetailAction(stringResource(R.string.account_sign_in_again), onSignInAgain)
            }

            is SyncError.Refused -> {
                pluralStringResource(R.plurals.sync_error_refused, error.count, error.count) to tryAgain
            }

            SyncError.RepeatedFailures -> {
                stringResource(R.string.sync_error_repeated_failures) to tryAgain
            }
        }
    return PillDetail(stringResource(R.string.sync_status_error), reason, listOf(action))
}

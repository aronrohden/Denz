package dk.rohden.denz.auth.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.designsystem.DenzIcons

@Composable
fun AccountSection(
    state: AccountState,
    actions: AccountActions,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        when (state) {
            // Keeps the height, so a signed-in user never sees a Sign in button flash.
            AccountState.Loading -> {
                Column(Modifier.alpha(0f).clearAndSetSemantics {}) { SignedOut(onSignIn = {}) }
            }

            AccountState.SignedOut -> {
                SignedOut(actions.signIn)
            }

            AccountState.SigningIn, is AccountState.Deciding -> {
                Busy(R.string.account_signing_in)
            }

            AccountState.SigningOut -> {
                Busy(R.string.account_signing_out)
            }

            is AccountState.Deleting -> {
                Deleting(state.waitingFor, actions)
            }

            is AccountState.SignedIn -> {
                Status(DenzIcons.SignedIn, stringResource(R.string.account_signed_in), state.username)
                Actions {
                    OutlinedButton(onClick = actions.signOut) { Text(stringResource(R.string.account_sign_out)) }
                    DeleteAccount(actions.deleteAccount)
                }
            }

            is AccountState.SignInAgain -> {
                Status(
                    DenzIcons.SignInAgain,
                    stringResource(R.string.account_sign_in_again),
                    stringResource(R.string.account_session_ended),
                )
                Actions {
                    Button(onClick = actions.signIn) { Text(stringResource(R.string.account_sign_in_again)) }
                    TextButton(onClick = actions.signOut) { Text(stringResource(R.string.account_sign_out)) }
                    DeleteAccount(actions.deleteAccount)
                }
            }
        }
    }
}

@Composable
private fun Deleting(
    waitingFor: AccountState.WaitingFor,
    actions: AccountActions,
) {
    when (waitingFor) {
        AccountState.WaitingFor.None -> {
            Busy(R.string.account_deleting)
        }

        AccountState.WaitingFor.Connection -> {
            DeletingStatus(R.string.account_deletion_waiting)
        }

        AccountState.WaitingFor.SignIn -> {
            DeletingStatus(null)
            Actions {
                Button(onClick = actions.continueDeletion) { Text(stringResource(R.string.account_deletion_sign_in)) }
            }
        }

        AccountState.WaitingFor.Error -> {
            DeletingStatus(R.string.account_deletion_error)
            Actions {
                Button(onClick = actions.retryDeletion) { Text(stringResource(R.string.account_try_again)) }
            }
        }
    }
}

@Composable
private fun DeletingStatus(
    @StringRes text: Int?,
) {
    Status(DenzIcons.AccountBusy, stringResource(R.string.account_deleting), text?.let { stringResource(it) })
}

@Composable
private fun DeleteAccount(onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
    ) { Text(stringResource(R.string.account_delete)) }
}

@Composable
private fun SignedOut(onSignIn: () -> Unit) {
    Column {
        Status(
            DenzIcons.LocalOnly,
            stringResource(R.string.profile_local_only_title),
            stringResource(R.string.profile_local_only_text),
        )
        Actions {
            Button(onClick = onSignIn) { Text(stringResource(R.string.profile_sign_in)) }
        }
    }
}

@Composable
private fun Busy(
    @StringRes title: Int,
) {
    Column {
        Status(DenzIcons.AccountBusy, stringResource(title), null)
        LinearProgressIndicator(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp).testTag(ACCOUNT_PROGRESS_TAG),
        )
    }
}

@Composable
private fun Status(
    icon: DenzIcons,
    title: String,
    text: String?,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag(ACCOUNT_STATUS_TAG)
                .semantics(mergeDescendants = true) {}
                .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            painter = painterResource(icon.drawable),
            contentDescription = null,
            modifier = Modifier.testTag(accountIconTag(icon)),
        )
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (text != null) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun Actions(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)) {
        content()
    }
}

internal fun accountIconTag(icon: DenzIcons): String = "account_icon_${icon.name}"

const val ACCOUNT_STATUS_TAG = "account_status"
const val ACCOUNT_PROGRESS_TAG = "account_progress"

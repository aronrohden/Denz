package dk.rohden.denz.auth.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import dk.rohden.denz.R
import dk.rohden.denz.auth.data.AccountState

/** The choice a first sign-in asks for. Dismissing it is staying signed out. */
@Composable
fun AccountPrompt(
    state: AccountState,
    actions: AccountActions,
    modifier: Modifier = Modifier,
) {
    val deciding = state as? AccountState.Deciding ?: return
    when (deciding.prompt) {
        AccountState.Prompt.CloudOrStay -> {
            ChoiceDialog(
                title = R.string.account_conflict_title,
                body = null,
                accept = R.string.account_use_cloud_data,
                onAccept = actions.useCloudData,
                onStaySignedOut = actions.staySignedOut,
                modifier = modifier,
            )
        }

        AccountState.Prompt.UseOtherAccountData -> {
            ChoiceDialog(
                title = R.string.account_other_data_title,
                body = R.string.account_other_data_text,
                accept = R.string.account_use_with_this_account,
                onAccept = actions.useWithThisAccount,
                onStaySignedOut = actions.staySignedOut,
                modifier = modifier,
            )
        }
    }
}

@Composable
private fun ChoiceDialog(
    @StringRes title: Int,
    @StringRes body: Int?,
    @StringRes accept: Int,
    onAccept: () -> Unit,
    onStaySignedOut: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AlertDialog(
        onDismissRequest = onStaySignedOut,
        modifier = modifier,
        title = { Text(stringResource(title)) },
        text = body?.let { { Text(stringResource(it)) } },
        // Stacked, so that long labels wrap at large font sizes.
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                TextButton(onClick = onAccept) { Text(stringResource(accept), textAlign = TextAlign.End) }
                TextButton(onClick = onStaySignedOut) {
                    Text(stringResource(R.string.account_stay_signed_out), textAlign = TextAlign.End)
                }
            }
        },
    )
}

package dk.rohden.denz.auth.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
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

/** Shown every time before signing out; null when it is closed. */
@Composable
fun SignOutDialog(
    choice: SignOutChoice?,
    actions: AccountActions,
    modifier: Modifier = Modifier,
) {
    if (choice == null) return
    AlertDialog(
        onDismissRequest = actions.cancelSignOut,
        modifier = modifier,
        title = { Text(stringResource(R.string.account_sign_out)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                SignOutOption(R.string.account_keep_data, choice == SignOutChoice.Keep) {
                    actions.chooseSignOut(SignOutChoice.Keep)
                }
                SignOutOption(R.string.account_remove_data, choice == SignOutChoice.Remove) {
                    actions.chooseSignOut(SignOutChoice.Remove)
                }
                if (choice == SignOutChoice.Remove) {
                    Text(
                        text = stringResource(R.string.account_remove_data_warning),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = {
            // The title reads "Sign out" too, so the button says more to a screen reader.
            val description = stringResource(R.string.account_sign_out_confirm_description)
            TextButton(
                onClick = actions.confirmSignOut,
                modifier = Modifier.semantics { contentDescription = description },
            ) { Text(stringResource(R.string.account_sign_out)) }
        },
        dismissButton = {
            TextButton(onClick = actions.cancelSignOut) { Text(stringResource(R.string.account_cancel)) }
        },
    )
}

@Composable
private fun SignOutOption(
    @StringRes label: Int,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
                .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(stringResource(label), modifier = Modifier.padding(start = 16.dp))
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

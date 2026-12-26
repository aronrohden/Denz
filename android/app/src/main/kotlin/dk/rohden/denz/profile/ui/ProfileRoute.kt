package dk.rohden.denz.profile.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.auth.ui.AccountActions

@Composable
fun ProfileRoute(
    viewModel: ProfileViewModel,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onDeleteAccount: () -> Unit = {},
    onImportFile: () -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val syncStatus by viewModel.syncStatus.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.RESUMED)
    val activity = LocalActivity.current
    val accountActions =
        remember(viewModel, activity, onDeleteAccount) {
            AccountActions(
                signIn = { activity?.let(viewModel::signIn) },
                signOut = viewModel::askSignOut,
                chooseSignOut = viewModel::chooseSignOut,
                confirmSignOut = viewModel::confirmSignOut,
                cancelSignOut = { viewModel.chooseSignOut(null) },
                retry = { activity?.let(viewModel::retry) },
                messageHandled = viewModel.account::messageHandled,
                useCloudData = viewModel.account::useCloudData,
                useWithThisAccount = viewModel.account::useWithThisAccount,
                staySignedOut = viewModel.account::staySignedOut,
                deleteAccount = onDeleteAccount,
                continueDeletion = { activity?.let(viewModel::signInToContinueDeletion) },
                retryDeletion = viewModel.account::retryDeletion,
            )
        }
    LifecycleStartEffect(viewModel) {
        viewModel.account.profileShown()
        onStopOrDispose {}
    }
    ProfileScreen(
        uiState = uiState,
        onNameChange = viewModel::saveDisplayName,
        onOpenSettings = onOpenSettings,
        modifier = modifier,
        accountActions = accountActions,
        syncStatus = syncStatus,
        onSyncRetry = viewModel::retrySync,
        onImportFile = onImportFile,
    )
}

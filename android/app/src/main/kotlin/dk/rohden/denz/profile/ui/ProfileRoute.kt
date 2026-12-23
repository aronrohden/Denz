package dk.rohden.denz.profile.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.auth.ui.AccountActions

@Composable
fun ProfileRoute(
    viewModel: ProfileViewModel,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    val accountActions =
        remember(viewModel, activity) {
            AccountActions(
                signIn = { activity?.let(viewModel::signIn) },
                retry = { activity?.let(viewModel::retry) },
                messageHandled = viewModel::messageHandled,
                useCloudData = viewModel::useCloudData,
                useWithThisAccount = viewModel::useWithThisAccount,
                staySignedOut = viewModel::staySignedOut,
            )
        }
    ProfileScreen(
        uiState = uiState,
        onNameChange = viewModel::saveDisplayName,
        onOpenSettings = onOpenSettings,
        modifier = modifier,
        accountActions = accountActions,
    )
}

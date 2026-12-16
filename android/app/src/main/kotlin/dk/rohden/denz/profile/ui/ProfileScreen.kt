package dk.rohden.denz.profile.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.PlaceholderList

@Composable
fun ProfileScreen(
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    DenzScaffold(
        title = stringResource(R.string.profile_title),
        modifier = modifier,
        actions = {
            DenzIconButton(
                icon = R.drawable.ic_settings,
                label = stringResource(R.string.action_settings),
                onClick = onOpenSettings,
            )
        },
    ) { padding ->
        PlaceholderList(notice = stringResource(R.string.profile_placeholder), contentPadding = padding)
    }
}

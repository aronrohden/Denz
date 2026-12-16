package dk.rohden.denz.home.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.PlaceholderList

@Composable
fun HomeScreen(modifier: Modifier = Modifier) {
    DenzScaffold(title = stringResource(R.string.home_title), modifier = modifier) { padding ->
        PlaceholderList(notice = stringResource(R.string.home_placeholder), contentPadding = padding)
    }
}

package dk.rohden.denz.plan.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.PlaceholderList

@Composable
fun PlanScreen(modifier: Modifier = Modifier) {
    DenzScaffold(title = stringResource(R.string.plan_title), modifier = modifier) { padding ->
        PlaceholderList(notice = stringResource(R.string.plan_placeholder), contentPadding = padding)
    }
}

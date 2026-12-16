package dk.rohden.denz.navigation

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.theme.DenzTheme

/** A screen frame with the real bars around [content], so tests can control what the content does. */
@Composable
fun BarsFixture(
    pinnedActions: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    DenzTheme {
        DenzNavigationScaffold(selected = TopLevelDestination.Plan, onSelect = {}) {
            DenzScaffold(title = stringResource(R.string.plan_title), pinnedActions = pinnedActions, content = content)
        }
    }
}

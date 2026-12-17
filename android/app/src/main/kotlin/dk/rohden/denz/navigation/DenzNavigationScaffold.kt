package dk.rohden.denz.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldValue
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.material3.adaptive.navigationsuite.rememberNavigationSuiteScaffoldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.window.core.layout.WindowSizeClass
import dk.rohden.denz.designsystem.BottomBarControl
import dk.rohden.denz.designsystem.LocalBottomBarControl
import kotlinx.coroutines.launch

@Composable
fun DenzNavigationScaffold(
    selected: TopLevelDestination?,
    onSelect: (TopLevelDestination) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val windowSizeClass = currentWindowAdaptiveInfoV2().windowSizeClass
    val layoutType =
        if (windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)) {
            NavigationSuiteType.NavigationRail
        } else {
            NavigationSuiteType.NavigationBar
        }
    val scaffoldState = rememberNavigationSuiteScaffoldState()
    val scope = rememberCoroutineScope()
    val movableContent = remember(content) { movableContentOf(content) }
    val isBottomBar by rememberUpdatedState(layoutType == NavigationSuiteType.NavigationBar)
    val bottomBar =
        remember(scaffoldState, scope) {
            object : BottomBarControl {
                override val hidden: Boolean get() = scaffoldState.targetValue == NavigationSuiteScaffoldValue.Hidden

                override fun hide() {
                    if (isBottomBar) scope.launch { scaffoldState.hide() }
                }

                override fun show() {
                    scope.launch { scaffoldState.snapTo(NavigationSuiteScaffoldValue.Visible) }
                }
            }
        }
    CompositionLocalProvider(LocalBottomBarControl provides bottomBar) {
        if (layoutType == NavigationSuiteType.NavigationBar) {
            NavigationSuiteScaffold(
                navigationSuiteItems = {
                    TopLevelDestination.entries.forEach { destination ->
                        val isSelected = destination == selected
                        item(
                            selected = isSelected,
                            onClick = { onSelect(destination) },
                            icon = { TopLevelNavigationIcon(destination, isSelected) },
                            label = { TopLevelNavigationLabel(destination) },
                        )
                    }
                },
                modifier = modifier,
                layoutType = layoutType,
                state = scaffoldState,
                content = { movableContent() },
            )
        } else {
            NavigationSuiteScaffold(
                navigationItems = {
                    TopLevelDestination.entries.forEach { destination ->
                        val isSelected = destination == selected
                        NavigationSuiteItem(
                            selected = isSelected,
                            onClick = { onSelect(destination) },
                            icon = { TopLevelNavigationIcon(destination, isSelected) },
                            label = { TopLevelNavigationLabel(destination) },
                            navigationSuiteType = layoutType,
                        )
                    }
                },
                modifier = modifier,
                navigationSuiteType = layoutType,
                navigationItemVerticalArrangement = Arrangement.Center,
                state = scaffoldState,
                content = { movableContent() },
            )
        }
    }
}

@Composable
private fun TopLevelNavigationIcon(
    destination: TopLevelDestination,
    selected: Boolean,
) {
    Icon(
        painter =
            painterResource(
                if (selected) destination.selectedIcon else destination.icon,
            ),
        contentDescription = null,
    )
}

// labelLarge keeps 12sp labels above ATF contrast at 85% font scale.
@Composable
private fun TopLevelNavigationLabel(destination: TopLevelDestination) {
    Text(
        stringResource(destination.label),
        style = MaterialTheme.typography.labelLarge,
    )
}

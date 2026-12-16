package dk.rohden.denz.navigation

import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldValue
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.material3.adaptive.navigationsuite.rememberNavigationSuiteScaffoldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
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
        NavigationSuiteScaffold(
            navigationSuiteItems = {
                TopLevelDestination.entries.forEach { destination ->
                    val isSelected = destination == selected
                    item(
                        selected = isSelected,
                        onClick = { onSelect(destination) },
                        icon = {
                            Icon(
                                painter =
                                    painterResource(
                                        if (isSelected) destination.selectedIcon else destination.icon,
                                    ),
                                contentDescription = null,
                            )
                        },
                        // labelLarge keeps 12sp labels above ATF contrast at 85% font scale.
                        label = {
                            Text(
                                stringResource(destination.label),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        },
                    )
                }
            },
            modifier = modifier,
            layoutType = layoutType,
            state = scaffoldState,
            content = content,
        )
    }
}

package dk.rohden.denz.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Badge
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldState
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldValue
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.material3.adaptive.navigationsuite.rememberNavigationSuiteScaffoldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.window.core.layout.WindowSizeClass
import dk.rohden.denz.designsystem.BottomBarControl
import dk.rohden.denz.designsystem.LocalBottomBarControl
import kotlinx.coroutines.launch

/**
 * [badges] puts a dot on a destination and names what its item is called while it has one. [bottomAccessory] sits
 * below the content: above the bottom bar, or beside the rail, and stays when the bottom bar hides.
 */
@Composable
fun DenzNavigationScaffold(
    selected: TopLevelDestination?,
    onSelect: (TopLevelDestination) -> Unit,
    modifier: Modifier = Modifier,
    badges: Map<TopLevelDestination, String> = emptyMap(),
    showsNavigation: Boolean = true,
    bottomAccessory: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val layoutType = currentWindowAdaptiveInfoV2().windowSizeClass.navigationType(showsNavigation)
    val scaffoldState = rememberNavigationSuiteScaffoldState()
    val movableContent = remember(content) { movableContentOf(content) }
    val bottomBar = rememberBottomBarControl(scaffoldState, layoutType == NavigationSuiteType.NavigationBar)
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
                            modifier = Modifier.describedAs(badges[destination]),
                            badge = dotIf(destination in badges),
                        )
                    }
                },
                modifier = modifier,
                layoutType = layoutType,
                state = scaffoldState,
                content = { WithBottomAccessory(bottomAccessory, movableContent) },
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
                            modifier = Modifier.describedAs(badges[destination]),
                            badge = dotIf(destination in badges),
                        )
                    }
                },
                modifier = modifier,
                navigationSuiteType = layoutType,
                navigationItemVerticalArrangement = Arrangement.Center,
                state = scaffoldState,
                content = { WithBottomAccessory(bottomAccessory, movableContent) },
            )
        }
    }
}

/** The content gets the room above the accessory, whose height counts as used of the insets below the content. */
@Composable
private fun WithBottomAccessory(
    accessory: (@Composable () -> Unit)?,
    content: @Composable () -> Unit,
) {
    var heightPx by remember { mutableIntStateOf(0) }
    val height = with(LocalDensity.current) { heightPx.toDp() }
    Column(Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier.fillMaxWidth().weight(1f).consumeWindowInsets(PaddingValues(bottom = height)),
            propagateMinConstraints = true,
        ) { content() }
        Box(Modifier.fillMaxWidth().onSizeChanged { heightPx = it.height }) { accessory?.invoke() }
    }
}

private fun WindowSizeClass.navigationType(shown: Boolean): NavigationSuiteType =
    when {
        !shown -> NavigationSuiteType.None
        isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND) -> NavigationSuiteType.NavigationRail
        else -> NavigationSuiteType.NavigationBar
    }

@Composable
private fun rememberBottomBarControl(
    scaffoldState: NavigationSuiteScaffoldState,
    shownAsBottomBar: Boolean,
): BottomBarControl {
    val scope = rememberCoroutineScope()
    val isBottomBar by rememberUpdatedState(shownAsBottomBar)
    return remember(scaffoldState, scope) {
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
}

// On the item itself: Material drops the semantics of the icon and its badge while there is a label.
private fun Modifier.describedAs(description: String?): Modifier =
    if (description == null) this else semantics { contentDescription = description }

private fun dotIf(shown: Boolean): (@Composable () -> Unit)? = if (shown) ({ Badge() }) else null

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

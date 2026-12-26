package dk.rohden.denz.designsystem

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp

const val DENZ_TAB_ROW_TAG = "tab_row"

// The space Material keeps at each side of a tab's text.
private val TabTextPadding = 16.dp

/** Tabs of equal width, or a scrollable row when a label would not fit in that width. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DenzTabRow(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.titleSmall
    BoxWithConstraints(modifier.testTag(DENZ_TAB_ROW_TAG)) {
        val tabWidth = constraints.maxWidth / labels.size
        val padding = with(LocalDensity.current) { 2 * TabTextPadding.roundToPx() }
        val fits = labels.all { measurer.measure(it, style, maxLines = 1).size.width + padding <= tabWidth }
        val tabs: @Composable () -> Unit = {
            labels.forEachIndexed { index, label ->
                Tab(
                    selected = index == selectedIndex,
                    onClick = { onSelect(index) },
                    text = { Text(label, maxLines = 1) },
                )
            }
        }
        if (fits) {
            PrimaryTabRow(selectedTabIndex = selectedIndex, tabs = tabs)
        } else {
            PrimaryScrollableTabRow(selectedTabIndex = selectedIndex, edgePadding = 0.dp, tabs = tabs)
        }
    }
}

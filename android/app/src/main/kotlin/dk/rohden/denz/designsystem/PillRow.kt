package dk.rohden.denz.designsystem

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.theme.PillShape

private const val ROW_GAP_DP = 8

private sealed interface PillSlot {
    data class Indicator(
        val index: Int,
    ) : PillSlot

    data object Overflow : PillSlot

    data object WidestOverflow : PillSlot
}

@Composable
fun PillRow(
    pills: List<PillSpec>,
    modifier: Modifier = Modifier,
) {
    var listVisible by remember { mutableStateOf(false) }
    SubcomposeLayout(modifier) { constraints ->
        val gap = ROW_GAP_DP.dp.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val indicators =
            pills.indices.map { index ->
                subcompose(PillSlot.Indicator(index)) {
                    val pill = pills[index]
                    StatusPill(
                        pill.meaning,
                        pill.icon,
                        pill.name,
                        pill.detail,
                        text = pill.text,
                        description = pill.description,
                        onClick = pill.onClick,
                    )
                }.first().measure(loose)
            }
        val widest =
            subcompose(
                PillSlot.WidestOverflow,
            ) { OverflowPill(pills.size, onClick = {}) }.first().measure(loose).width
        val shown = indicators.countFittingBeside(widest, gap, constraints.maxWidth)
        val overflow =
            if (shown < pills.size) {
                subcompose(PillSlot.Overflow) {
                    OverflowPill(pills.size - shown, onClick = { listVisible = true })
                }.first().measure(loose)
            } else {
                null
            }
        val placeables = indicators.take(shown) + listOfNotNull(overflow)
        val width = placeables.sumOf { it.width } + gap * (placeables.size - 1).coerceAtLeast(0)
        val height = placeables.maxOfOrNull { it.height } ?: 0
        layout(
            width.coerceIn(constraints.minWidth, constraints.maxWidth),
            height.coerceIn(constraints.minHeight, constraints.maxHeight),
        ) {
            var x = 0
            placeables.forEach { placeable ->
                placeable.placeRelative(x, (height - placeable.height) / 2)
                x += placeable.width + gap
            }
        }
    }
    if (listVisible) IndicatorListSheet(pills, onDismiss = { listVisible = false })
}

private fun List<Placeable>.countFittingBeside(
    overflowWidth: Int,
    gap: Int,
    maxWidth: Int,
): Int {
    if (maxWidth == Constraints.Infinity ||
        sumOf { it.width } + gap * (size - 1).coerceAtLeast(0) <= maxWidth
    ) {
        return size
    }
    var used = overflowWidth
    return count { placeable ->
        used += gap + placeable.width
        used <= maxWidth
    }
}

@Composable
private fun OverflowPill(
    count: Int,
    onClick: () -> Unit,
) {
    val description = pluralStringResource(R.plurals.pill_overflow_description, count, count)
    Surface(
        onClick = onClick,
        modifier =
            Modifier.minimumInteractiveComponentSize().semantics {
                contentDescription = description
                role = Role.Button
            },
        shape = PillShape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Text(
            text = stringResource(R.string.pill_overflow_label, count),
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IndicatorListSheet(
    pills: List<PillSpec>,
    onDismiss: () -> Unit,
) {
    KeepListItem()
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.pill_overflow_title), style = MaterialTheme.typography.titleLarge)
            pills.forEach { pill ->
                val open =
                    pill.onClick?.let { onClick ->
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) {
                            onDismiss()
                            onClick()
                        }
                    }
                Row(
                    modifier = open ?: Modifier,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusIcon(pill.meaning, pill.icon.drawable, pill.name, Modifier.size(24.dp))
                    Column {
                        Text(pill.name, style = MaterialTheme.typography.titleMedium)
                        Text(pill.detail.reason, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

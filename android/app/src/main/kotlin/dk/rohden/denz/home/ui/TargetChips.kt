package dk.rohden.denz.home.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DetailPopup
import dk.rohden.denz.designsystem.PillDetail
import dk.rohden.denz.designsystem.bodymap.BodyMap
import dk.rohden.denz.domain.bodymap.Emphasis

private const val MAX_CHIPS = 6
private val MAP_HEIGHT = 88.dp

/** The body map and the chips of a card, which has their place while [targets] are being read. */
@Composable
internal fun CardTargetsRow(
    targets: CardTargets?,
    onOpenMuscleGroup: (String) -> Unit,
) {
    if (targets != null && targets.muscles.isEmpty()) return
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = MAP_HEIGHT),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (targets != null) {
            BodyMap(targets.levels, targetsDescription(targets.muscles), Modifier.height(MAP_HEIGHT))
            TargetChips(targets.muscles, onOpenMuscleGroup, Modifier.weight(1f))
        }
    }
}

@Composable
private fun targetsDescription(muscles: List<TargetMuscle>): String {
    val (strong, light) = muscles.partition { it.emphasis == Emphasis.STRONG }
    val strongNames = strong.joinToString { it.name }
    return if (light.isEmpty()) {
        stringResource(R.string.home_targets, strongNames)
    } else {
        stringResource(R.string.home_targets_also, strongNames, light.joinToString { it.name })
    }
}

@Composable
private fun TargetChips(
    muscles: List<TargetMuscle>,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        muscles.take(MAX_CHIPS).forEach { TargetChip(it, onOpen) }
        if (muscles.size > MAX_CHIPS) MoreTargets(muscles, onOpen)
    }
}

/** Filled with a filled circle for a strong muscle, outlined with an open circle for a light one. */
@Composable
private fun TargetChip(
    muscle: TargetMuscle,
    onOpen: (String) -> Unit,
) {
    val strong = muscle.emphasis == Emphasis.STRONG
    val colors = MaterialTheme.colorScheme
    AssistChip(
        onClick = { onOpen(muscle.groupId) },
        label = { Text(muscle.name) },
        leadingIcon = {
            val icon = if (strong) DenzIcons.TargetStrong else DenzIcons.TargetLight
            Icon(painterResource(icon.drawable), null, Modifier.size(AssistChipDefaults.IconSize))
        },
        colors =
            if (strong) {
                AssistChipDefaults.assistChipColors(
                    containerColor = colors.primary,
                    labelColor = colors.onPrimary,
                    leadingIconContentColor = colors.onPrimary,
                )
            } else {
                AssistChipDefaults.assistChipColors()
            },
        border = if (strong) null else BorderStroke(1.dp, colors.outline),
    )
}

/** "+N", which lists all the target muscles. */
@Composable
private fun MoreTargets(
    muscles: List<TargetMuscle>,
    onOpen: (String) -> Unit,
) {
    var listed by rememberSaveable { mutableStateOf(false) }
    val more = muscles.size - MAX_CHIPS
    val description = pluralStringResource(R.plurals.home_targets_more_description, more, more)
    DetailPopup(
        detail = PillDetail(stringResource(R.string.home_targets_title), reason = ""),
        visible = listed,
        onDismiss = { listed = false },
        forceSheet = true,
        details = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                muscles.forEach { muscle ->
                    TargetChip(muscle) {
                        listed = false
                        onOpen(it)
                    }
                }
            }
        },
    ) {
        AssistChip(
            onClick = { listed = true },
            label = { Text(stringResource(R.string.pill_overflow_label, more)) },
            modifier = Modifier.semantics { contentDescription = description },
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        )
    }
}

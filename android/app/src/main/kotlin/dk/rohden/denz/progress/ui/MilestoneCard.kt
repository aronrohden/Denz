package dk.rohden.denz.progress.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.progress.MilestoneKind
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.records.ui.celebration
import dk.rohden.denz.records.ui.rememberCelebration

internal const val MILESTONE_CARD_TAG = "milestone_card"

private val CardCorner = 12.dp

/** A new milestone, which grows in once and stays until it is dismissed. */
@Composable
internal fun MilestoneCard(
    card: MilestoneCardModel,
    units: UnitDefaults,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Scrolling the card back into view does not celebrate again.
    var celebrated by rememberSaveable { mutableStateOf(false) }
    val celebrating = remember { !celebrated }
    LaunchedEffect(Unit) { celebrated = true }
    val title =
        when (card.kind) {
            MilestoneKind.VOLUME -> R.string.progress_milestone_card_volume
            MilestoneKind.DISTANCE -> R.string.progress_milestone_card_distance
        }
    Card(
        modifier =
            modifier
                .fillMaxWidth()
                .celebration(rememberCelebration(celebrating), DenzTheme.semanticColors.personalRecord, CardCorner)
                .testTag(MILESTONE_CARD_TAG),
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, top = 16.dp, end = 8.dp, bottom = 4.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(DenzIcons.Trophy.drawable),
                    contentDescription = null,
                    tint = DenzTheme.semanticColors.personalRecord,
                    modifier = Modifier.size(24.dp),
                )
                Text(
                    stringResource(title, milestoneText(card.kind, card.threshold, units)),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp)) {
                Text(stringResource(R.string.progress_milestone_dismiss))
            }
        }
    }
}

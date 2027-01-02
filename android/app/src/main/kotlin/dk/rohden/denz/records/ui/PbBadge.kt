package dk.rohden.denz.records.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.FitnessMeaning
import dk.rohden.denz.designsystem.StatusIcon
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.records.RecordType

private val CornerSize = 8.dp

/** "New PB" with the record it names. The trophy and the words carry the meaning, the gold only marks it. */
@Composable
fun PbBadge(
    type: RecordType,
    convention: WeightConvention,
    celebrating: Boolean,
    modifier: Modifier = Modifier,
) = PbBadge(type, convention, rememberCelebration(celebrating), modifier)

/** A badge that moves with [celebration], which several share. */
@Composable
fun PbBadge(
    type: RecordType,
    convention: WeightConvention,
    celebration: Celebration,
    modifier: Modifier = Modifier,
) {
    val gold = DenzTheme.semanticColors.personalRecord
    Row(
        modifier =
            modifier
                .celebration(celebration, gold, CornerSize)
                .border(1.dp, gold, RoundedCornerShape(CornerSize))
                .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusIcon(
            meaning = FitnessMeaning.PersonalRecord,
            icon = DenzIcons.Trophy.drawable,
            contentDescription = stringResource(R.string.record_new_personal_record),
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = stringResource(R.string.record_new_pb, stringResource(recordNameResourceId(type, convention))),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

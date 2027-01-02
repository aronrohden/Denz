package dk.rohden.denz.progress.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.domain.progress.ProgressLink
import dk.rohden.denz.records.ui.recordNamedText

@Composable
internal fun TrendsSection(
    trends: TrendsModel,
    onOpenTrend: (ProgressLink) -> Unit,
    onOpenAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(R.string.progress_trends),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() },
        )
        if (trends.rows.isEmpty()) {
            Text(stringResource(R.string.progress_trends_empty), style = MaterialTheme.typography.bodyLarge)
        }
        Column {
            trends.rows.forEach { TrendListRow(it, trends, onOpenTrend) }
        }
        TextButton(onClick = onOpenAll, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.progress_all_exercises))
        }
    }
}

@Composable
private fun TrendListRow(
    row: TrendsRow,
    trends: TrendsModel,
    onOpen: (ProgressLink) -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = stringResource(R.string.progress_open_trend), role = Role.Button) {
                onOpen(ProgressLink.Trend(row.key))
            }.heightIn(min = 48.dp)
            .padding(vertical = 8.dp),
    ) {
        Text(
            row.name ?: stringResource(R.string.progress_unknown_exercise),
            style = MaterialTheme.typography.titleMedium,
        )
        row.record?.let {
            Text(recordNamedText(it, row.convention, trends.units), style = MaterialTheme.typography.bodyMedium)
        }
        Text(
            stringResource(R.string.progress_last_trained, regionalDate(row.lastTrained)),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

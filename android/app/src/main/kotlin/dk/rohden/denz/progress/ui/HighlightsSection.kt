package dk.rohden.denz.progress.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DetailPopup
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.PillDetail
import dk.rohden.denz.domain.progress.Highlights
import dk.rohden.denz.domain.progress.ProgressLink
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.records.ui.PbBadge
import dk.rohden.denz.records.ui.conventionBehindName
import dk.rohden.denz.records.ui.recordText

@Composable
internal fun HighlightsSection(
    highlights: HighlightsModel,
    onOpenLink: (ProgressLink) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(R.string.progress_highlights),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() },
        )
        if (highlights.entries.isEmpty()) {
            Text(stringResource(R.string.progress_highlights_empty), style = MaterialTheme.typography.bodyLarge)
        }
        Column {
            highlights.entries.take(Highlights.SHOWN).forEach { HighlightRow(it, highlights.units, onOpenLink) }
        }
        if (highlights.entries.size > Highlights.SHOWN) ShowAllHighlights(highlights, onOpenLink)
    }
}

@Composable
private fun HighlightRow(
    entry: HighlightEntry,
    units: UnitDefaults,
    onOpen: (ProgressLink) -> Unit,
) {
    val click =
        stringResource(
            when (entry) {
                is HighlightEntry.Record -> R.string.progress_open_trend
                is HighlightEntry.Achievement -> R.string.progress_open_achievement
            },
        )
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = click, role = Role.Button) { onOpen(entry.link) }
            .heightIn(min = 48.dp)
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        when (entry) {
            is HighlightEntry.Record -> RecordHighlight(entry, units)
            is HighlightEntry.Achievement -> AchievementHighlight(entry)
        }
    }
}

@Composable
private fun ColumnScope.RecordHighlight(
    entry: HighlightEntry.Record,
    units: UnitDefaults,
) {
    val type = entry.record.type
    Text(
        entry.name ?: stringResource(R.string.progress_unknown_exercise),
        style = MaterialTheme.typography.titleMedium,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            recordText(entry.record, conventionBehindName(type, entry.convention), units),
            style = MaterialTheme.typography.bodyLarge,
        )
        HighlightDate(regionalDate(entry.date))
    }
    PbBadge(type, entry.convention, celebrating = false)
}

@Composable
private fun ColumnScope.AchievementHighlight(entry: HighlightEntry.Achievement) {
    Text(entry.title, style = MaterialTheme.typography.titleMedium)
    val zone = LocalRegionalSettings.current.zone
    HighlightDate(regionalDate(entry.achievedAt.atZone(zone).toLocalDate()))
}

@Composable
private fun HighlightDate(date: String) {
    Text(date, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ShowAllHighlights(
    highlights: HighlightsModel,
    onOpen: (ProgressLink) -> Unit,
) {
    var listed by rememberSaveable { mutableStateOf(false) }
    DetailPopup(
        detail = PillDetail(stringResource(R.string.progress_highlights_title), reason = ""),
        visible = listed,
        onDismiss = { listed = false },
        forceSheet = true,
        details = {
            highlights.entries.forEach { entry ->
                HighlightRow(entry, highlights.units) {
                    listed = false
                    onOpen(it)
                }
            }
        },
    ) {
        TextButton(onClick = { listed = true }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.progress_highlights_show_all, highlights.entries.size))
        }
    }
}

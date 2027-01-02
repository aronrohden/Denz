package dk.rohden.denz.progress.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.domain.progress.Consistency
import dk.rohden.denz.schedule.ui.ScheduleStatusIcon
import dk.rohden.denz.schedule.ui.asScheduleStatus
import java.time.format.TextStyle

/** The week's sessions done versus planned, one icon for each, or only the number of workouts without a program. */
@Composable
internal fun ConsistencyStrip(
    consistency: Consistency,
    modifier: Modifier = Modifier,
) {
    when (consistency) {
        is Consistency.Sessions -> {
            SessionsStrip(consistency, modifier)
        }

        is Consistency.WorkoutsOnly -> {
            Text(
                pluralStringResource(R.plurals.progress_workouts_this_week, consistency.count, consistency.count),
                modifier,
                style = MaterialTheme.typography.titleMedium,
            )
        }

        Consistency.Empty -> {}
    }
}

@Composable
private fun SessionsStrip(
    sessions: Consistency.Sessions,
    modifier: Modifier = Modifier,
) {
    val description = stripDescription(sessions)
    FlowRow(
        modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.progress_consistency_ratio, sessions.done, sessions.planned),
            style = MaterialTheme.typography.titleMedium,
        )
        if (sessions.segments.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                sessions.segments.forEach {
                    ScheduleStatusIcon(
                        it.status.asScheduleStatus(),
                        Modifier.size(24.dp).testTag("segment_${it.status.name}"),
                        contentDescription = null,
                    )
                }
            }
        }
        if (sessions.extra > 0) {
            Text(
                pluralStringResource(R.plurals.progress_consistency_extra, sessions.extra, sessions.extra),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

@Composable
private fun stripDescription(sessions: Consistency.Sessions): String {
    val locale = LocalRegionalSettings.current.locale
    val parts = mutableListOf<String>()
    parts +=
        pluralStringResource(
            R.plurals.progress_consistency_description,
            sessions.planned,
            sessions.done,
            sessions.planned,
        )
    sessions.segments.forEach {
        parts +=
            stringResource(
                R.string.progress_session_description,
                it.date.dayOfWeek.getDisplayName(TextStyle.FULL, locale),
                stringResource(it.status.asScheduleStatus().spokenLabel),
            )
    }
    if (sessions.extra > 0) {
        parts += pluralStringResource(R.plurals.progress_extra_description, sessions.extra, sessions.extra)
    }
    return parts.joinToString(" ")
}

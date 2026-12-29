package dk.rohden.denz.schedule.ui

import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.designsystem.NameTooltip
import dk.rohden.denz.designsystem.theme.DenzTheme

@Composable
internal fun ScheduleStatusIcon(
    status: ScheduleStatus,
    modifier: Modifier = Modifier,
    showTooltip: Boolean = false,
    contentDescription: String? = stringResource(status.spokenLabel),
) {
    val color = status.color()
    val icon: @Composable () -> Unit = {
        Icon(
            painter = painterResource(status.icon.drawable),
            contentDescription = contentDescription,
            tint = color,
            modifier = Modifier.then(modifier),
        )
    }
    if (showTooltip) {
        NameTooltip(stringResource(status.label), content = icon)
    } else {
        icon()
    }
}

@Composable
private fun ScheduleStatus.color(): Color =
    when (this) {
        ScheduleStatus.DONE -> DenzTheme.semanticColors.progressFill
        ScheduleStatus.MISSED -> DenzTheme.semanticColors.missed
        ScheduleStatus.SKIPPED, ScheduleStatus.REST -> MaterialTheme.colorScheme.onSurfaceVariant
        ScheduleStatus.TODAY -> MaterialTheme.colorScheme.primary
        ScheduleStatus.PLANNED -> MaterialTheme.colorScheme.outline
    }

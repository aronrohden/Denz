package dk.rohden.denz.summary.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.data.summary.SessionAchievement
import dk.rohden.denz.data.summary.SessionGoalProgress
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.FitnessMeaning
import dk.rohden.denz.designsystem.StatusIcon
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.records.ui.Celebration
import dk.rohden.denz.records.ui.celebration
import kotlin.math.roundToInt

private const val PERCENT = 100

@Composable
internal fun AchievementEntry(
    achievement: SessionAchievement,
    celebration: Celebration,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) {}
                .padding(horizontal = 16.dp)
                .celebration(celebration, DenzTheme.semanticColors.goalAchieved, 8.dp)
                .padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusIcon(
            meaning = FitnessMeaning.GoalAchieved,
            icon = DenzIcons.StatusGoalAchieved.drawable,
            contentDescription = stringResource(R.string.summary_achievement),
            modifier = Modifier.size(24.dp),
        )
        Text(achievement.title, style = MaterialTheme.typography.titleMedium)
    }
}

/** Where a goal came from and got to, in its own values or else in percent. */
@Composable
internal fun GoalProgressEntry(goal: SessionGoalProgress) {
    val own = goal.beforeText != null && goal.afterText != null
    val before = if (own) goal.beforeText.orEmpty() else percentText(goal.before)
    val after = if (own) goal.afterText.orEmpty() else percentText(goal.after)
    val spoken = stringResource(R.string.summary_goal_change_spoken, goal.title, before, after)
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) {}
                .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusIcon(
                meaning = if (goal.achieved) FitnessMeaning.GoalAchieved else FitnessMeaning.ProgressOnTrack,
                icon =
                    if (goal.achieved) {
                        DenzIcons.StatusGoalAchieved.drawable
                    } else {
                        DenzIcons.StatusProgress.drawable
                    },
                contentDescription =
                    stringResource(
                        if (goal.achieved) R.string.summary_goal_achieved else R.string.summary_goal_progress,
                    ),
                modifier = Modifier.size(24.dp),
            )
            Text(
                text = stringResource(R.string.summary_goal_change, goal.title, before, after),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { contentDescription = spoken },
            )
        }
        // The words above say what the bar shows.
        LinearProgressIndicator(
            progress = { goal.after.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
        )
    }
}

@Composable
private fun percentText(fraction: Float) =
    stringResource(R.string.summary_percent, (fraction.coerceIn(0f, 1f) * PERCENT).roundToInt())

package dk.rohden.denz.home.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DetailAction
import dk.rohden.denz.designsystem.FitnessMeaning
import dk.rohden.denz.designsystem.PillDetail
import dk.rohden.denz.designsystem.PillSpec

@Composable
internal fun SampleStatus.toPillSpec(rowNumber: Int): PillSpec =
    when (this) {
        SampleStatus.OnTrack -> {
            pill(
                rowNumber,
                FitnessMeaning.ProgressOnTrack,
                DenzIcons.StatusProgress,
                R.string.status_on_track,
                R.string.home_reason_on_track,
            )
        }

        SampleStatus.PersonalRecord -> {
            pill(
                rowNumber,
                FitnessMeaning.PersonalRecord,
                DenzIcons.StatusRecord,
                R.string.status_personal_record,
                R.string.home_reason_record,
                R.string.home_detail_view_record,
            )
        }

        SampleStatus.GoalAchieved -> {
            pill(
                rowNumber,
                FitnessMeaning.GoalAchieved,
                DenzIcons.StatusGoalAchieved,
                R.string.status_goal_achieved,
                R.string.home_reason_goal,
                R.string.home_detail_view_goal,
                R.string.home_detail_share,
            )
        }

        SampleStatus.Missed -> {
            pill(
                rowNumber,
                FitnessMeaning.Missed,
                DenzIcons.StatusMissed,
                R.string.status_missed,
                R.string.home_reason_missed,
                R.string.home_detail_reschedule,
                R.string.home_detail_skip,
                R.string.home_detail_swap_day,
            )
        }
    }

@Composable
private fun pill(
    rowNumber: Int,
    meaning: FitnessMeaning,
    icon: DenzIcons,
    nameRes: Int,
    reasonRes: Int,
    vararg actionRes: Int,
): PillSpec {
    val name = stringResource(nameRes)
    val actions = actionRes.map { DetailAction(stringResource(it)) {} }
    val description = stringResource(R.string.home_pill_description, name, rowNumber)
    return PillSpec(
        meaning,
        icon,
        name,
        PillDetail(name, stringResource(reasonRes), actions),
        description = description,
    )
}

package dk.rohden.denz.schedule.ui

import androidx.annotation.StringRes
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.domain.schedule.SessionStatus

internal enum class ScheduleStatus(
    val icon: DenzIcons,
    @StringRes val label: Int,
    @StringRes val spokenLabel: Int,
) {
    DONE(DenzIcons.StatusGoalAchieved, R.string.calendar_status_done, R.string.calendar_status_done_spoken),
    MISSED(DenzIcons.StatusMissed, R.string.calendar_status_missed, R.string.calendar_status_missed_spoken),
    SKIPPED(DenzIcons.ScheduleSkipped, R.string.calendar_status_skipped, R.string.calendar_status_skipped_spoken),
    TODAY(DenzIcons.ScheduleToday, R.string.calendar_status_today, R.string.calendar_status_today_spoken),
    PLANNED(DenzIcons.SchedulePlanned, R.string.calendar_status_planned, R.string.calendar_status_planned_spoken),
    REST(DenzIcons.ScheduleRest, R.string.calendar_status_rest, R.string.calendar_status_rest_spoken),
}

internal fun SessionStatus.asScheduleStatus(): ScheduleStatus =
    when (this) {
        SessionStatus.DONE -> ScheduleStatus.DONE
        SessionStatus.MISSED -> ScheduleStatus.MISSED
        SessionStatus.SKIPPED -> ScheduleStatus.SKIPPED
        SessionStatus.TODAY -> ScheduleStatus.TODAY
        SessionStatus.PLANNED -> ScheduleStatus.PLANNED
    }

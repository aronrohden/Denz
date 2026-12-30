package dk.rohden.denz.testing

import dk.rohden.denz.data.schedule.ScheduleDecisionDao
import kotlinx.coroutines.flow.map

/** A run's decisions without the tombstoned ones. */
internal fun ScheduleDecisionDao.observeForRun(runId: String) =
    observeForRunIncludingDeleted(runId).map { rows -> rows.filter { it.deletedAt == null } }

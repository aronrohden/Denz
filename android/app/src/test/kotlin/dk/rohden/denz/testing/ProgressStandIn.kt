package dk.rohden.denz.testing

import dk.rohden.denz.data.progress.MilestoneStore
import dk.rohden.denz.data.progress.ProgressData
import dk.rohden.denz.domain.progress.MuscleTotals
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.progress.ui.ProgressViewModel
import kotlinx.coroutines.flow.flowOf
import kotlin.coroutines.EmptyCoroutineContext

/** What stands in for the Progress view where a test shows Home's route without it. */
internal const val PROGRESS_STAND_IN = "Progress stand-in"

/** A Progress view with no workout ever, for tests of the whole app that have no storage. */
internal fun firstUseProgressViewModel() =
    ProgressViewModel(
        data = { flowOf(ProgressData(hasWorkouts = false, weekWorkouts = 0, weekMuscles = MuscleTotals())) },
        units = flowOf(UnitDefaults(WeightUnit.KG, DistanceUnit.KM)),
        timelines = { flowOf(emptyMap()) },
        schedule = flowOf(homeSchedule()),
        performedIn = { flowOf(emptyList()) },
        achievementsSince = { flowOf(emptyList()) },
        milestones = MilestoneStore(MemoryDataStore()),
        computation = EmptyCoroutineContext,
    )

package dk.rohden.denz.progress.ui

import dk.rohden.denz.data.progress.MilestoneMark
import dk.rohden.denz.data.progress.ProgressData
import dk.rohden.denz.domain.comparison.ComparisonKind
import dk.rohden.denz.domain.progress.FunTotals
import dk.rohden.denz.domain.progress.MilestoneKind
import dk.rohden.denz.domain.progress.Milestones
import dk.rohden.denz.domain.units.UnitDefaults

internal fun reachedMilestones(totals: FunTotals): Map<MilestoneKind, Int> =
    MilestoneKind.entries.associateWith { Milestones.reached(it, totals.allTime(it)) }

private fun FunTotals.allTime(kind: MilestoneKind): Double =
    when (kind) {
        MilestoneKind.VOLUME -> allTime.volume.kilograms
        MilestoneKind.DISTANCE -> allTime.distanceM
    }

internal fun funSection(
    data: ProgressData,
    units: UnitDefaults,
    marks: Map<MilestoneKind, MilestoneMark>,
): SectionState<SectionModel> {
    val totals = data.totals
    return when {
        !data.hasWorkouts -> SectionState.Hidden
        totals == null -> SectionState.Pending
        else -> SectionState.Ready(funModel(totals, units, marks))
    }
}

private fun funModel(
    totals: FunTotals,
    units: UnitDefaults,
    marks: Map<MilestoneKind, MilestoneMark>,
): FunModel {
    val kinds = MilestoneKind.entries.filter { it != MilestoneKind.DISTANCE || totals.hasDistance }
    val periods =
        totals.periods.map {
            FunPeriodModel(
                period = it.period,
                volume = it.volume,
                distanceM = it.distanceM,
                volumeComparison = it.comparison(ComparisonKind.MASS),
                distanceComparison = it.comparison(ComparisonKind.DISTANCE),
            )
        }
    val celebrations =
        kinds.mapNotNull { kind ->
            val mark = marks[kind]?.takeIf { it.isCelebrating && it.celebrated >= 0 } ?: return@mapNotNull null
            MilestoneCardModel(kind, mark.celebrated, Milestones.threshold(kind, mark.celebrated))
        }
    val milestones = kinds.map { Milestones.progress(it, totals.allTime(it)) }
    return FunModel(periods, totals.hasDistance, milestones, celebrations, units)
}

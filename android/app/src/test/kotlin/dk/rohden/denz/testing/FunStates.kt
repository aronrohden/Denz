package dk.rohden.denz.testing

import dk.rohden.denz.domain.comparison.ComparisonKind
import dk.rohden.denz.domain.progress.FunPeriod
import dk.rohden.denz.domain.progress.MilestoneKind
import dk.rohden.denz.domain.progress.Milestones
import dk.rohden.denz.domain.progress.PeriodTotal
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.workout.Volume
import dk.rohden.denz.progress.ui.FunModel
import dk.rohden.denz.progress.ui.FunPeriodModel
import dk.rohden.denz.progress.ui.MilestoneCardModel
import dk.rohden.denz.progress.ui.ProgressSection
import dk.rohden.denz.progress.ui.ProgressUiState
import dk.rohden.denz.progress.ui.SectionState
import java.time.LocalDate

internal val METRIC = UnitDefaults(WeightUnit.KG, DistanceUnit.KM)

/** A week, a month and all time with [volumes] kilograms and [distances] metres. */
internal fun funModel(
    volumes: List<Double> = listOf(19_200.0, 48_000.0, 152_000.0),
    distances: List<Double> = listOf(0.0, 0.0, 0.0),
    uncounted: Int = 0,
    celebrations: List<MilestoneCardModel> = emptyList(),
    units: UnitDefaults = METRIC,
): FunModel {
    val periods =
        FunPeriod.entries.mapIndexed { index, period ->
            val total =
                PeriodTotal(
                    period,
                    LocalDate.of(2027, 1, 4).takeIf { period != FunPeriod.ALL },
                    Volume(volumes[index], uncounted),
                    distances[index],
                )
            FunPeriodModel(
                period,
                total.volume,
                total.distanceM,
                total.comparison(ComparisonKind.MASS),
                total.comparison(ComparisonKind.DISTANCE),
            )
        }
    val hasDistance = distances.any { it > 0 }
    val milestones =
        listOfNotNull(
            Milestones.progress(MilestoneKind.VOLUME, volumes.last()),
            Milestones.progress(MilestoneKind.DISTANCE, distances.last()).takeIf { hasDistance },
        )
    return FunModel(periods, hasDistance, milestones, celebrations, units)
}

internal fun funState(model: FunModel = funModel()) =
    ProgressUiState(
        ProgressUiState.sections(
            SectionState.Hidden,
            slots = mapOf(ProgressSection.FUN to SectionState.Ready(model)),
        ),
    )

/** The 100 t milestone, which is the sixth of the ladder. */
internal fun hundredTonnes() = MilestoneCardModel(MilestoneKind.VOLUME, 5, 100_000.0)

package dk.rohden.denz.domain.progress

import dk.rohden.denz.domain.exercise.PbThreshold
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.records.PRESS
import dk.rohden.denz.domain.records.RecordSet
import dk.rohden.denz.domain.records.RecordSetup
import dk.rohden.denz.domain.records.RecordTimeline
import dk.rohden.denz.domain.records.recordSet
import dk.rohden.denz.domain.records.setup
import java.time.Instant
import java.time.ZoneId

internal fun working(set: RecordSet) = TrendSet(set, SetKind.Known.WORKING, "Europe/Copenhagen")

internal fun warmUp(set: RecordSet) = TrendSet(set, SetKind.Known.WARMUP, "Europe/Copenhagen")

internal fun pressSet(
    day: Int,
    reps: Int,
    weightKg: Double,
    position: Int = 0,
) = working(recordSet(day, reps, weightKg, position))

/** The points of [sets], with records from their working sets as the repository gives them. */
internal fun points(
    metric: TrendMetric,
    sets: List<TrendSet>,
    setup: RecordSetup = setup(),
    bodyweightAt: (Instant, ZoneId) -> Double? = { _, _ -> null },
) = TrendSeries.of(metric, setup, sets, timelineOf(sets, setup), bodyweightAt)

internal fun timelineOf(
    sets: List<TrendSet>,
    setup: RecordSetup = setup(),
) = RecordTimeline.fold(PRESS, sets.filter { it.kind != SetKind.Known.WARMUP }.map { it.set }, setup)

internal fun setupOf(
    trackingType: TrackingType,
    convention: WeightConvention = WeightConvention.Known.TOTAL_INCL_BAR,
    threshold: PbThreshold? = null,
) = RecordSetup(trackingType, convention, threshold)
